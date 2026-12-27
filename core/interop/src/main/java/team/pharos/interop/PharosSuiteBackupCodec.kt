package team.pharos.interop

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import team.pharos.crypto.CryptoVaultEngine
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream

data class SuiteModuleSnapshot(
    val appId: String,
    val schemaVersion: Int,
    val payload: ByteArray,
    val sha256Hex: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SuiteModuleSnapshot) return false
        return appId == other.appId &&
            schemaVersion == other.schemaVersion &&
            payload.contentEquals(other.payload) &&
            sha256Hex == other.sha256Hex
    }

    override fun hashCode(): Int {
        var result = appId.hashCode()
        result = 31 * result + schemaVersion
        result = 31 * result + payload.contentHashCode()
        result = 31 * result + sha256Hex.hashCode()
        return result
    }
}

data class PharosSuiteBackup(
    val createdAtEpochMillis: Long,
    val suiteVersion: String,
    val modules: List<SuiteModuleSnapshot>
)

/**
 * Pure-Kotlin binary codec for unified Pharos Suite backups (`PHSTE1`).
 *
 * Plaintext layout (big-endian):
 * - Header: `MAGIC("PHSTE1", 6B) | VERSION(2B) | FLAGS(2B) | CREATED_AT_MS(8B) |`
 *   `SUITE_VERSION_LEN(2B) | SUITE_VERSION_UTF8 | MODULE_COUNT(4B)`
 * - Repeated `MODULE_COUNT` times, sorted by `appId`:
 *   `APP_ID_LEN(2B) | APP_ID_UTF8 | SCHEMA_VERSION(4B) | PAYLOAD_LEN(4B) |`
 *   `SHA256_DIGEST(32B) | PAYLOAD`
 *
 * Encrypted vault containers wrap the `PHSTE1` payload inside a `PHAR02`
 * streaming AES-256-GCM envelope via [PharosVaultStream].
 */
object PharosSuiteBackupCodec {
    const val MAGIC_TEXT = "PHSTE1"
    const val FORMAT_VERSION = 1
    const val MAX_MODULES = 16
    const val MAX_TOTAL_PAYLOAD_BYTES = 64 * 1024 * 1024
    const val MIN_PASSPHRASE_LENGTH = 8

    val KNOWN_MODULE_IDS = setOf("contacts", "dialer", "messages", "calendar", "notes", "clock", "files")

    private const val EXPECTED_FLAGS = 0
    private const val SHA256_BYTES = 32
    private const val MAX_SUITE_VERSION_BYTES = 128
    private const val MAX_APP_ID_BYTES = 128
    private const val HEADER_FIXED_BYTES = 6 + 2 + 2 + 8 + 2 + 4
    private const val MODULE_FIXED_BYTES = 2 + 4 + 4 + SHA256_BYTES
    private const val UNSIGNED_SHORT_MAX = 0xFFFF
    private const val MAX_DECRYPTED_SUITE_BYTES = MAX_TOTAL_PAYLOAD_BYTES.toLong() + 1024L * 1024L
    // Theoretical worst-case PHAR02 overhead for MAX_DECRYPTED_SUITE_BYTES at MIN_CHUNK_SIZE (1024B)
    // is ceil(65 MiB / 1024) * 20B + 80B ~= 1.27 MiB; allow 2 MiB headroom.
    private const val MAX_SUITE_VAULT_BYTES = MAX_DECRYPTED_SUITE_BYTES + 2L * 1024L * 1024L

    private class WipeableByteArrayOutputStream : ByteArrayOutputStream() {
        override fun write(b: Int) {
            ensureZeroedCapacity(count.toLong() + 1L)
            buf[count] = b.toByte()
            count += 1
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (off < 0 || off > b.size || len < 0 || len > b.size - off) {
                throw IndexOutOfBoundsException()
            }
            if (len == 0) return
            ensureZeroedCapacity(count.toLong() + len.toLong())
            System.arraycopy(b, off, buf, count, len)
            count += len
        }

        private fun ensureZeroedCapacity(minCapacity: Long) {
            require(minCapacity <= Int.MAX_VALUE.toLong()) { "Buffer exceeds supported size" }
            val target = minCapacity.toInt()
            if (target <= buf.size) return
            val doubled = buf.size.toLong() * 2L
            val newSize = maxOf(doubled, minCapacity).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val next = ByteArray(newSize)
            System.arraycopy(buf, 0, next, 0, count)
            buf.fill(0)
            buf = next
        }

        fun wipe() {
            buf.fill(0)
            reset()
            buf = EMPTY_BYTES
        }
    }

    private val EMPTY_BYTES = ByteArray(0)

    private val MAGIC_BYTES = MAGIC_TEXT.toByteArray(Charsets.US_ASCII)
    private val HEX_DIGITS = "0123456789abcdef".toCharArray()

    private class PreparedModule(
        val appIdBytes: ByteArray,
        val schemaVersion: Int,
        val digest: ByteArray,
        val payload: ByteArray
    )

    fun sha256Hex(bytes: ByteArray): String = bytesToHex(sha256Bytes(bytes))

    fun encodePlain(backup: PharosSuiteBackup): ByteArray {
        require(backup.createdAtEpochMillis >= 0L) { "createdAtEpochMillis must be non-negative" }
        require(backup.modules.size <= MAX_MODULES) {
            "Module count ${backup.modules.size} exceeds max $MAX_MODULES"
        }

        requireNoControlChars(backup.suiteVersion, "suiteVersion")
        val suiteVersionBytes = encodeUtf8Strict(backup.suiteVersion, "suiteVersion")
        require(suiteVersionBytes.size <= MAX_SUITE_VERSION_BYTES) {
            "suiteVersion exceeds max length $MAX_SUITE_VERSION_BYTES bytes"
        }

        val sortedModules = backup.modules.sortedBy { it.appId }
        val seenIds = HashSet<String>(sortedModules.size)
        val prepared = ArrayList<PreparedModule>(sortedModules.size)
        var totalPayloadBytes = 0L
        var totalEncodedBytes = HEADER_FIXED_BYTES.toLong() + suiteVersionBytes.size.toLong()

        for (module in sortedModules) {
            validateAppId(module.appId)
            require(seenIds.add(module.appId)) { "Duplicate module appId: '${module.appId}'" }
            require(module.schemaVersion >= 0) {
                "Negative schemaVersion for module '${module.appId}': ${module.schemaVersion}"
            }

            val appIdBytes = encodeUtf8Strict(module.appId, "appId")
            require(appIdBytes.size in 1..MAX_APP_ID_BYTES) {
                "Module appId '${module.appId}' exceeds max length $MAX_APP_ID_BYTES bytes"
            }

            totalPayloadBytes += module.payload.size.toLong()
            require(totalPayloadBytes <= MAX_TOTAL_PAYLOAD_BYTES.toLong()) {
                "Total payload size exceeds max $MAX_TOTAL_PAYLOAD_BYTES bytes"
            }

            val digest = sha256Bytes(module.payload)
            if (module.sha256Hex.isNotEmpty()) {
                require(isValidSha256Hex(module.sha256Hex)) {
                    "Invalid SHA-256 hex for module '${module.appId}'"
                }
                val computedHex = bytesToHex(digest)
                val suppliedLower = module.sha256Hex.lowercase().toByteArray(Charsets.US_ASCII)
                val computedLower = computedHex.toByteArray(Charsets.US_ASCII)
                require(MessageDigest.isEqual(suppliedLower, computedLower)) {
                    "SHA-256 mismatch for module '${module.appId}'"
                }
            }

            totalEncodedBytes += MODULE_FIXED_BYTES.toLong() +
                appIdBytes.size.toLong() +
                module.payload.size.toLong()
            require(totalEncodedBytes <= Int.MAX_VALUE.toLong()) {
                "Encoded suite backup exceeds supported buffer size"
            }

            prepared.add(PreparedModule(appIdBytes, module.schemaVersion, digest, module.payload))
        }

        val buffer = ByteBuffer.allocate(totalEncodedBytes.toInt()).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MAGIC_BYTES)
        buffer.putShort(FORMAT_VERSION.toShort())
        buffer.putShort(EXPECTED_FLAGS.toShort())
        buffer.putLong(backup.createdAtEpochMillis)
        buffer.putShort(suiteVersionBytes.size.toShort())
        buffer.put(suiteVersionBytes)
        buffer.putInt(prepared.size)

        for (module in prepared) {
            buffer.putShort(module.appIdBytes.size.toShort())
            buffer.put(module.appIdBytes)
            buffer.putInt(module.schemaVersion)
            buffer.putInt(module.payload.size)
            buffer.put(module.digest)
            buffer.put(module.payload)
        }

        return buffer.array()
    }

    fun decodePlain(bytes: ByteArray): PharosSuiteBackup {
        require(bytes.size.toLong() <= MAX_DECRYPTED_SUITE_BYTES) {
            "Suite backup exceeds max supported size ($MAX_DECRYPTED_SUITE_BYTES bytes)"
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

        requireRemaining(buffer, MAGIC_BYTES.size, "magic")
        val magic = ByteArray(MAGIC_BYTES.size)
        buffer.get(magic)
        require(magic.contentEquals(MAGIC_BYTES)) { "Invalid suite backup magic" }

        requireRemaining(buffer, 2 + 2 + 8 + 2, "header")
        val version = buffer.short.toInt() and UNSIGNED_SHORT_MAX
        require(version == FORMAT_VERSION) { "Unsupported suite backup format version: $version" }

        val flags = buffer.short.toInt() and UNSIGNED_SHORT_MAX
        require(flags == EXPECTED_FLAGS) { "Unsupported suite backup flags: $flags" }

        val createdAtEpochMillis = buffer.long
        require(createdAtEpochMillis >= 0L) { "Negative createdAtEpochMillis in suite backup" }

        val suiteVersionLen = buffer.short.toInt() and UNSIGNED_SHORT_MAX
        require(suiteVersionLen <= MAX_SUITE_VERSION_BYTES) {
            "suiteVersion exceeds max length $MAX_SUITE_VERSION_BYTES bytes"
        }
        requireRemaining(buffer, suiteVersionLen, "suiteVersion")
        val suiteVersionBytes = ByteArray(suiteVersionLen)
        buffer.get(suiteVersionBytes)
        val suiteVersion = decodeUtf8Strict(suiteVersionBytes, "suiteVersion")
        requireNoControlChars(suiteVersion, "suiteVersion")

        requireRemaining(buffer, 4, "moduleCount")
        val moduleCount = buffer.int
        require(moduleCount in 0..MAX_MODULES) {
            "Invalid module count $moduleCount (expected 0..$MAX_MODULES)"
        }

        val modules = ArrayList<SuiteModuleSnapshot>(moduleCount)
        val seenIds = HashSet<String>(moduleCount)
        var totalPayloadBytes = 0L
        var currentPayload: ByteArray? = null

        try {
            for (index in 0 until moduleCount) {
                requireRemaining(buffer, 2, "module[$index].appIdLen")
                val appIdLen = buffer.short.toInt() and UNSIGNED_SHORT_MAX
                require(appIdLen in 1..MAX_APP_ID_BYTES) {
                    "Invalid module appId length: $appIdLen"
                }

                requireRemaining(buffer, appIdLen, "module[$index].appId")
                val appIdBytes = ByteArray(appIdLen)
                buffer.get(appIdBytes)
                val appId = decodeUtf8Strict(appIdBytes, "module[$index].appId")
                validateAppId(appId)
                require(seenIds.add(appId)) { "Duplicate module appId: '$appId'" }

                requireRemaining(buffer, 4 + 4 + SHA256_BYTES, "module[$index].metadata")
                val schemaVersion = buffer.int
                require(schemaVersion >= 0) {
                    "Negative schemaVersion for module '$appId': $schemaVersion"
                }

                val payloadLen = buffer.int
                require(payloadLen >= 0) { "Negative payload length for module '$appId'" }
                totalPayloadBytes += payloadLen.toLong()
                require(totalPayloadBytes <= MAX_TOTAL_PAYLOAD_BYTES.toLong()) {
                    "Total payload size exceeds max $MAX_TOTAL_PAYLOAD_BYTES bytes"
                }

                val expectedDigest = ByteArray(SHA256_BYTES)
                buffer.get(expectedDigest)

                requireRemaining(buffer, payloadLen, "module[$index].payload")
                val payload = ByteArray(payloadLen)
                currentPayload = payload
                buffer.get(payload)

                val actualDigest = sha256Bytes(payload)
                require(MessageDigest.isEqual(expectedDigest, actualDigest)) {
                    "SHA-256 integrity check failed for module '$appId'"
                }

                modules.add(
                    SuiteModuleSnapshot(
                        appId = appId,
                        schemaVersion = schemaVersion,
                        payload = payload,
                        sha256Hex = bytesToHex(actualDigest)
                    )
                )
                currentPayload = null
            }

            require(!buffer.hasRemaining()) {
                "Unexpected trailing bytes in suite backup (${buffer.remaining()} extra)"
            }
        } catch (error: Throwable) {
            currentPayload?.fill(0)
            for (module in modules) {
                module.payload.fill(0)
            }
            throw error
        }

        return PharosSuiteBackup(
            createdAtEpochMillis = createdAtEpochMillis,
            suiteVersion = suiteVersion,
            modules = modules
        )
    }

    /**
     * Encrypts [backup] into a `PHAR02` streaming AES-256-GCM vault container.
     *
     * Unlike lower-level [PharosVaultStream] APIs, this method copies [passphrase] internally
     * and leaves the caller's array intact.
     */
    fun encryptSuiteVault(backup: PharosSuiteBackup, passphrase: CharArray): ByteArray {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        return try {
            plainBytes = encodePlain(backup)
            PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
        } finally {
            passphraseCopy.fill('\u0000')
            plainBytes.fill(0)
        }
    }

    /**
     * Decrypts and validates a `PHAR02`-wrapped `PHSTE1` suite backup vault.
     *
     * Unlike lower-level [PharosVaultStream] APIs, this method copies [passphrase] internally
     * and leaves the caller's array intact.
     */
    fun decryptSuiteVault(vaultBytes: ByteArray, passphrase: CharArray): PharosSuiteBackup {
        val passphraseCopy = passphrase.copyOf()
        val output = WipeableByteArrayOutputStream()
        var plainBytes = ByteArray(0)
        return try {
            if (!CryptoVaultEngine.isPhar02(vaultBytes)) {
                throw DecryptionAuthException("Unsupported suite vault format")
            }
            if (vaultBytes.size.toLong() > MAX_SUITE_VAULT_BYTES) {
                throw DecryptionAuthException("Suite vault exceeds size limit")
            }
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(vaultBytes),
                output = output,
                password = passphraseCopy,
                maxPlaintextBytes = MAX_DECRYPTED_SUITE_BYTES
            )
            plainBytes = output.toByteArray()
            output.wipe()
            decodePlain(plainBytes)
        } finally {
            passphraseCopy.fill('\u0000')
            output.wipe()
            plainBytes.fill(0)
        }
    }

    private fun requireNoControlChars(value: String, field: String) {
        require(value.none { isControlOrBidiChar(it) }) {
            "$field must not contain control or bidi characters"
        }
    }

    private fun isControlOrBidiChar(ch: Char): Boolean {
        val code = ch.code
        return ch.isISOControl() ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069 ||
            code == 0x200E ||
            code == 0x200F
    }

    private fun isValidSha256Hex(value: String): Boolean {
        if (value.length != SHA256_BYTES * 2) return false
        return value.all { ch ->
            ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
        }
    }

    private fun validateAppId(appId: String) {
        require(appId.isNotBlank()) { "Module appId must not be blank" }
        requireNoControlChars(appId, "appId")
        require(
            appId == appId.trim() &&
                !appId.first().isWhitespace() &&
                !appId.last().isWhitespace()
        ) {
            "Module appId must not have leading or trailing whitespace"
        }
        require(
            !appId.contains('/') &&
                !appId.contains('\\') &&
                !appId.contains("..") &&
                appId != "."
        ) {
            "Module appId must not contain path separators or traversal segments"
        }
    }

    private fun requireRemaining(buffer: ByteBuffer, count: Int, field: String) {
        require(count >= 0 && buffer.remaining() >= count) {
            "Truncated suite backup while reading $field"
        }
    }

    private fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun bytesToHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_DIGITS[value ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(chars)
    }

    private fun encodeUtf8Strict(value: String, field: String): ByteArray {
        val encoder = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            val encoded = encoder.encode(CharBuffer.wrap(value))
            ByteArray(encoded.remaining()).also(encoded::get)
        } catch (error: CharacterCodingException) {
            throw IllegalArgumentException("Invalid UTF-8 in $field", error)
        }
    }

    private fun decodeUtf8Strict(bytes: ByteArray, field: String): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (error: CharacterCodingException) {
            throw IllegalArgumentException("Invalid UTF-8 in $field", error)
        }
    }
}
