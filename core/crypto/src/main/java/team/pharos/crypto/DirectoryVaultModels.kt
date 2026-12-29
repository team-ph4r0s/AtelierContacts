package team.pharos.crypto

import java.io.Closeable
import java.nio.charset.StandardCharsets
import java.util.Base64

data class DirectoryVaultConfig(
    val version: Int = 1,
    val vaultId: String,
    val displayName: String,
    val cipherSuite: VaultCipherSuite,
    val kdfIterations: Int,
    val saltBase64: String,
    val masterKeyNonceBase64: String,
    val wrappedMasterKeyBase64: String,
    val createdAtMillis: Long
)

class DirectoryVaultKeyHandle(
    masterKeyBytes: ByteArray,
    val vaultId: String,
    val cipherSuite: VaultCipherSuite
) : Closeable {
    private val lock = Any()
    private val masterKey: ByteArray

    @Volatile
    var isWiped: Boolean = false
        private set

    init {
        require(masterKeyBytes.size == MASTER_KEY_BYTES) {
            "Master key must be exactly $MASTER_KEY_BYTES bytes"
        }
        require(vaultId.isNotBlank()) { "Vault id must not be blank" }
        masterKey = masterKeyBytes.copyOf()
    }

    fun contentKeyCopy(): ByteArray = synchronized(lock) {
        check(!isWiped) { "Vault key handle has been wiped" }
        masterKey.copyOfRange(0, SUBKEY_BYTES)
    }

    fun nameKeyCopy(): ByteArray = synchronized(lock) {
        check(!isWiped) { "Vault key handle has been wiped" }
        masterKey.copyOfRange(SUBKEY_BYTES, MASTER_KEY_BYTES)
    }

    fun rawMasterKeyCopy(): ByteArray = synchronized(lock) {
        check(!isWiped) { "Vault key handle has been wiped" }
        masterKey.copyOf()
    }

    internal fun copySubkeys(): Pair<ByteArray, ByteArray> = synchronized(lock) {
        check(!isWiped) { "Vault key handle has been wiped" }
        val contentKey = masterKey.copyOfRange(0, SUBKEY_BYTES)
        try {
            val nameKey = masterKey.copyOfRange(SUBKEY_BYTES, MASTER_KEY_BYTES)
            contentKey to nameKey
        } catch (error: Throwable) {
            contentKey.fill(0)
            throw error
        }
    }

    fun wipe() {
        synchronized(lock) {
            if (!isWiped) {
                masterKey.fill(0)
                isWiped = true
            }
        }
    }

    override fun close() = wipe()

    override fun toString(): String =
        "DirectoryVaultKeyHandle(vaultId=$vaultId, cipherSuite=$cipherSuite, isWiped=$isWiped)"

    companion object {
        const val MASTER_KEY_BYTES = 64
        const val SUBKEY_BYTES = 32
    }
}

data class VaultNodeEntry(
    val nodeId: String,
    val parentDirId: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val childDirId: String? = null
)

object DirectoryVaultConfigCodec {
    const val CURRENT_VERSION = 1
    const val MAX_CONFIG_BYTES = 16 * 1024
    const val MIN_KDF_ITERATIONS = 10_000
    const val MAX_KDF_ITERATIONS = 2_000_000

    private const val MAX_VAULT_ID_LENGTH = 128
    private const val HEX_CHARS = "0123456789abcdef"

    private const val FIELD_VERSION = "version"
    private const val FIELD_VAULT_ID = "vaultId"
    private const val FIELD_DISPLAY_NAME = "displayName"
    private const val FIELD_CIPHER_SUITE = "cipherSuite"
    private const val FIELD_KDF_ITERATIONS = "kdfIterations"
    private const val FIELD_SALT_BASE64 = "saltBase64"
    private const val FIELD_MASTER_KEY_NONCE_BASE64 = "masterKeyNonceBase64"
    private const val FIELD_WRAPPED_MASTER_KEY_BASE64 = "wrappedMasterKeyBase64"
    private const val FIELD_CREATED_AT_MILLIS = "createdAtMillis"

    fun encode(config: DirectoryVaultConfig): String {
        val sb = StringBuilder(384)
        sb.append('{')
        appendIntField(sb, FIELD_VERSION, config.version, comma = false)
        appendStringField(sb, FIELD_VAULT_ID, config.vaultId, comma = true)
        appendStringField(sb, FIELD_DISPLAY_NAME, config.displayName, comma = true)
        appendStringField(sb, FIELD_CIPHER_SUITE, config.cipherSuite.name, comma = true)
        appendIntField(sb, FIELD_KDF_ITERATIONS, config.kdfIterations, comma = true)
        appendStringField(sb, FIELD_SALT_BASE64, config.saltBase64, comma = true)
        appendStringField(sb, FIELD_MASTER_KEY_NONCE_BASE64, config.masterKeyNonceBase64, comma = true)
        appendStringField(sb, FIELD_WRAPPED_MASTER_KEY_BASE64, config.wrappedMasterKeyBase64, comma = true)
        appendLongField(sb, FIELD_CREATED_AT_MILLIS, config.createdAtMillis, comma = true)
        sb.append('}')
        return sb.toString()
    }

    fun decode(json: String): DirectoryVaultConfig {
        require(json.isNotBlank()) { "Vault config JSON must not be blank" }
        require(json.length <= MAX_CONFIG_BYTES) {
            "Vault config JSON exceeds maximum size of $MAX_CONFIG_BYTES bytes"
        }
        val utf8Bytes = json.toByteArray(StandardCharsets.UTF_8)
        val utf8Size = utf8Bytes.size
        utf8Bytes.fill(0)
        require(utf8Size <= MAX_CONFIG_BYTES) {
            "Vault config JSON exceeds maximum size of $MAX_CONFIG_BYTES bytes"
        }

        val reader = StrictJsonReader(json)
        val parsed = reader.readConfigObject()
        reader.skipWhitespace()
        require(reader.isAtEnd()) {
            "Unexpected trailing content at position ${reader.pos}"
        }
        return validateConfig(parsed)
    }

    private fun validateConfig(raw: ParsedConfig): DirectoryVaultConfig {
        val version = requireNotNull(raw.version) { "Missing required field: $FIELD_VERSION" }
        require(version == CURRENT_VERSION) { "Unsupported directory vault version: $version" }

        val vaultId = requireNotNull(raw.vaultId) { "Missing required field: $FIELD_VAULT_ID" }
        validateVaultId(vaultId)

        val displayName = requireNotNull(raw.displayName) {
            "Missing required field: $FIELD_DISPLAY_NAME"
        }

        val cipherSuiteName = requireNotNull(raw.cipherSuite) {
            "Missing required field: $FIELD_CIPHER_SUITE"
        }
        val cipherSuite = VaultCipherSuite.values().firstOrNull { it.name == cipherSuiteName }
            ?: throw IllegalArgumentException("Unknown cipherSuite: $cipherSuiteName")

        val kdfIterations = requireNotNull(raw.kdfIterations) {
            "Missing required field: $FIELD_KDF_ITERATIONS"
        }
        require(kdfIterations in MIN_KDF_ITERATIONS..MAX_KDF_ITERATIONS) {
            "Invalid KDF iteration count: $kdfIterations"
        }

        val saltBase64 = requireNotNull(raw.saltBase64) {
            "Missing required field: $FIELD_SALT_BASE64"
        }
        validateBase64(saltBase64, FIELD_SALT_BASE64)

        val masterKeyNonceBase64 = requireNotNull(raw.masterKeyNonceBase64) {
            "Missing required field: $FIELD_MASTER_KEY_NONCE_BASE64"
        }
        validateBase64(masterKeyNonceBase64, FIELD_MASTER_KEY_NONCE_BASE64)

        val wrappedMasterKeyBase64 = requireNotNull(raw.wrappedMasterKeyBase64) {
            "Missing required field: $FIELD_WRAPPED_MASTER_KEY_BASE64"
        }
        validateBase64(wrappedMasterKeyBase64, FIELD_WRAPPED_MASTER_KEY_BASE64)

        val createdAtMillis = requireNotNull(raw.createdAtMillis) {
            "Missing required field: $FIELD_CREATED_AT_MILLIS"
        }
        require(createdAtMillis >= 0L) { "Invalid createdAtMillis: $createdAtMillis" }

        return DirectoryVaultConfig(
            version = version,
            vaultId = vaultId,
            displayName = displayName,
            cipherSuite = cipherSuite,
            kdfIterations = kdfIterations,
            saltBase64 = saltBase64,
            masterKeyNonceBase64 = masterKeyNonceBase64,
            wrappedMasterKeyBase64 = wrappedMasterKeyBase64,
            createdAtMillis = createdAtMillis
        )
    }

    private fun validateVaultId(vaultId: String) {
        require(vaultId.isNotBlank()) { "Field '$FIELD_VAULT_ID' must not be blank" }
        require(vaultId.length <= MAX_VAULT_ID_LENGTH) {
            "Field '$FIELD_VAULT_ID' exceeds maximum length of $MAX_VAULT_ID_LENGTH"
        }
        for (ch in vaultId) {
            require(ch.code >= 0x20 && ch != '/' && ch != '\\' && ch != '|') {
                "Field '$FIELD_VAULT_ID' contains disallowed character"
            }
        }
    }

    private fun validateBase64(value: String, fieldName: String) {
        if (value.isEmpty() || value.length % 4 != 0) {
            throw IllegalArgumentException("Invalid Base64 in field '$fieldName'")
        }
        val decoded = try {
            Base64.getDecoder().decode(value)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid Base64 in field '$fieldName'", error)
        }
        try {
            if (decoded.isEmpty()) {
                throw IllegalArgumentException("Empty Base64 payload in field '$fieldName'")
            }
            if (Base64.getEncoder().encodeToString(decoded) != value) {
                throw IllegalArgumentException("Non-canonical Base64 in field '$fieldName'")
            }
        } finally {
            decoded.fill(0)
        }
    }

    private fun appendIntField(sb: StringBuilder, name: String, value: Int, comma: Boolean) {
        if (comma) sb.append(',')
        appendQuotedString(sb, name)
        sb.append(':').append(value)
    }

    private fun appendLongField(sb: StringBuilder, name: String, value: Long, comma: Boolean) {
        if (comma) sb.append(',')
        appendQuotedString(sb, name)
        sb.append(':').append(value)
    }

    private fun appendStringField(sb: StringBuilder, name: String, value: String, comma: Boolean) {
        if (comma) sb.append(',')
        appendQuotedString(sb, name)
        sb.append(':')
        appendQuotedString(sb, value)
    }

    private fun appendQuotedString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u00")
                    sb.append(HEX_CHARS[(ch.code ushr 4) and 0x0F])
                    sb.append(HEX_CHARS[ch.code and 0x0F])
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    private class ParsedConfig(
        var version: Int? = null,
        var vaultId: String? = null,
        var displayName: String? = null,
        var cipherSuite: String? = null,
        var kdfIterations: Int? = null,
        var saltBase64: String? = null,
        var masterKeyNonceBase64: String? = null,
        var wrappedMasterKeyBase64: String? = null,
        var createdAtMillis: Long? = null
    )

    private class StrictJsonReader(private val input: String) {
        var pos: Int = 0
            private set

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length) {
                when (input[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }

        fun readConfigObject(): ParsedConfig {
            val result = ParsedConfig()
            val seenKeys = HashSet<String>(16)

            skipWhitespace()
            expect('{')
            skipWhitespace()
            if (peek('}')) {
                pos++
                return result
            }

            while (true) {
                skipWhitespace()
                val key = readString()
                if (!seenKeys.add(key)) {
                    throw IllegalArgumentException("Duplicate JSON field: $key")
                }
                skipWhitespace()
                expect(':')
                skipWhitespace()
                assignField(result, key)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> return result
                    else -> throw IllegalArgumentException(
                        "Expected ',' or '}' at position ${pos - 1}"
                    )
                }
            }
        }

        private fun assignField(target: ParsedConfig, key: String) {
            when (key) {
                FIELD_VERSION -> target.version = readInt()
                FIELD_VAULT_ID -> target.vaultId = readString()
                FIELD_DISPLAY_NAME -> target.displayName = readString()
                FIELD_CIPHER_SUITE -> target.cipherSuite = readString()
                FIELD_KDF_ITERATIONS -> target.kdfIterations = readInt()
                FIELD_SALT_BASE64 -> target.saltBase64 = readString()
                FIELD_MASTER_KEY_NONCE_BASE64 -> target.masterKeyNonceBase64 = readString()
                FIELD_WRAPPED_MASTER_KEY_BASE64 -> target.wrappedMasterKeyBase64 = readString()
                FIELD_CREATED_AT_MILLIS -> target.createdAtMillis = readLong()
                else -> throw IllegalArgumentException("Unknown JSON field: $key")
            }
        }

        private fun readString(): String {
            skipWhitespace()
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> throw IllegalArgumentException(
                        "Unescaped control character at position ${pos - 1}"
                    )
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string literal")
        }

        private fun readEscape(): Char {
            require(pos < input.length) { "Unterminated escape sequence" }
            return when (val esc = input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> readUnicodeEscape()
                else -> throw IllegalArgumentException(
                    "Invalid escape sequence '\\$esc' at position ${pos - 1}"
                )
            }
        }

        private fun readUnicodeEscape(): Char {
            require(pos + 4 <= input.length) { "Incomplete unicode escape at position $pos" }
            var code = 0
            for (i in 0 until 4) {
                val ch = input[pos + i]
                val nibble = when (ch) {
                    in '0'..'9' -> ch - '0'
                    in 'a'..'f' -> ch - 'a' + 10
                    in 'A'..'F' -> ch - 'A' + 10
                    else -> throw IllegalArgumentException(
                        "Invalid hex digit '$ch' in unicode escape at position ${pos + i}"
                    )
                }
                code = (code shl 4) or nibble
            }
            pos += 4
            return code.toChar()
        }

        private fun readInt(): Int {
            val start = pos
            val token = readIntegerToken()
            return token.toIntOrNull()
                ?: throw IllegalArgumentException("Invalid integer '$token' at position $start")
        }

        private fun readLong(): Long {
            val start = pos
            val token = readIntegerToken()
            return token.toLongOrNull()
                ?: throw IllegalArgumentException("Invalid long '$token' at position $start")
        }

        private fun readIntegerToken(): String {
            skipWhitespace()
            val start = pos
            if (pos < input.length && input[pos] == '-') {
                pos++
            }
            val digitsStart = pos
            if (pos >= input.length || input[pos] !in '0'..'9') {
                throw IllegalArgumentException("Expected integer at position $start")
            }
            if (input[pos] == '0') {
                pos++
                if (pos < input.length && input[pos] in '0'..'9') {
                    throw IllegalArgumentException(
                        "Leading zeros are not allowed in JSON numbers at position $start"
                    )
                }
            } else {
                while (pos < input.length && input[pos] in '0'..'9') {
                    pos++
                }
            }
            if (pos < input.length && (input[pos] == '.' || input[pos] == 'e' || input[pos] == 'E')) {
                throw IllegalArgumentException(
                    "Expected integer, not floating-point number at position $start"
                )
            }
            require(pos > digitsStart) { "Expected integer at position $start" }
            return input.substring(start, pos)
        }

        private fun expect(expected: Char) {
            require(pos < input.length && input[pos] == expected) {
                val found = if (pos < input.length) "'${input[pos]}'" else "EOF"
                "Expected '$expected' but found $found at position $pos"
            }
            pos++
        }

        private fun peek(expected: Char): Boolean = pos < input.length && input[pos] == expected

        private fun nextChar(): Char {
            require(pos < input.length) { "Unexpected end of JSON" }
            return input[pos++]
        }
    }
}
