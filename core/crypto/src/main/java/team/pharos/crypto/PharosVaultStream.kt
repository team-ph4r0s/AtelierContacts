package team.pharos.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal class WipableByteArrayOutputStream(
    initialCapacity: Int = 32
) : ByteArrayOutputStream(initialCapacity) {
    @Synchronized
    override fun write(b: Int) {
        ensureZeroedCapacity(count.toLong() + 1L)
        buf[count] = b.toByte()
        count += 1
    }

    @Synchronized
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

    @Synchronized
    internal fun bufferRefForTest(): ByteArray = buf

    @Synchronized
    fun wipe() {
        buf.fill(0)
        count = 0
    }
}

/**
 * RFC 5869 HKDF using HMAC-SHA256 for domain-separated key expansion.
 */
internal object HkdfSha256 {
    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val HASH_LEN = 32
    private const val MAX_EXPAND_BYTES = 255 * HASH_LEN

    fun extract(salt: ByteArray, ikm: ByteArray): ByteArray {
        val effectiveSalt = if (salt.isEmpty()) ByteArray(HASH_LEN) else salt
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(effectiveSalt, HMAC_ALGORITHM))
        return mac.doFinal(ikm)
    }

    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(prk.isNotEmpty()) { "HKDF PRK must not be empty" }
        require(length in 1..MAX_EXPAND_BYTES) { "HKDF output length out of range" }
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(prk, HMAC_ALGORITHM))

        val output = ByteArray(length)
        var previous = ByteArray(0)
        var generated = 0
        var counter = 1
        try {
            while (generated < length) {
                mac.reset()
                if (previous.isNotEmpty()) {
                    mac.update(previous)
                }
                mac.update(info)
                mac.update(counter.toByte())
                val block = mac.doFinal()
                previous.fill(0)
                previous = block
                val copyLen = minOf(block.size, length - generated)
                System.arraycopy(block, 0, output, generated, copyLen)
                generated += copyLen
                counter += 1
            }
            return output
        } catch (error: Throwable) {
            output.fill(0)
            throw error
        } finally {
            previous.fill(0)
        }
    }
}

/**
 * Streaming chunked authenticated vault containers:
 * - `PHAR02` (60-byte header): passphrase-derived AES-256-GCM.
 * - `PHAR03` (61-byte header): passphrase-derived multi-suite container supporting
 *   [VaultCipherSuite.AES_256_GCM], [VaultCipherSuite.KUZNYECHIK_256] (GOST R 34.12-2015
 *   CTR + HMAC-SHA256 Encrypt-then-MAC), and [VaultCipherSuite.CASCADE_AES_KUZNYECHIK]
 *   (inner Kuznyechik-CTR + HMAC-SHA256 wrapped in outer AES-256-GCM).
 * - `PHRK01` (55-byte header): raw master-key derived AES-256-GCM.
 * - `PHRK02` (56-byte header): raw master-key derived multi-suite container using HKDF-SHA256
 *   with domain-separated per-suite subkeys.
 * - Transparent read compatibility for legacy buffered `ATEL01` vaults on passphrase paths.
 *
 * `PHAR02` header layout (60 bytes):
 * `MAGIC("PHAR02", 6B) | VERSION(0x02, 1B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) |`
 * `CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)`.
 *
 * `PHAR03` header layout (61 bytes):
 * `MAGIC("PHAR03", 6B) | VERSION(0x03, 1B) | KDF_ID(0x01, 1B) | CIPHER_SUITE_ID(1B) |`
 * `ITERATIONS(4B BE) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)`.
 *
 * `PHRK01` header layout (55 bytes):
 * `MAGIC("PHRK01", 6B) | VERSION(0x01, 1B) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)`.
 *
 * `PHRK02` header layout (56 bytes):
 * `MAGIC("PHRK02", 6B) | VERSION(0x02, 1B) | CIPHER_SUITE_ID(1B) | CHUNK_SIZE(4B BE) |`
 * `SALT(32B) | BASE_NONCE(12B)`.
 */
object PharosVaultStream {
    internal val MAGIC = "PHAR02".toByteArray(Charsets.US_ASCII)
    internal const val VERSION: Byte = 0x02
    internal const val HEADER_BYTES = 60

    internal val PHAR03_MAGIC = "PHAR03".toByteArray(Charsets.US_ASCII)
    internal const val PHAR03_VERSION: Byte = 0x03
    internal const val PHAR03_HEADER_BYTES = 61
    internal const val KUZNYECHIK_MAC_BYTES = 32

    internal val PHRK01_MAGIC = "PHRK01".toByteArray(Charsets.US_ASCII)
    internal const val PHRK01_VERSION: Byte = 0x01
    internal const val PHRK01_HEADER_BYTES = 55

    internal val PHRK02_MAGIC = "PHRK02".toByteArray(Charsets.US_ASCII)
    internal const val PHRK02_VERSION: Byte = 0x02
    internal const val PHRK02_HEADER_BYTES = 56

    internal const val KEY_BYTES = CryptoVaultEngine.KEY_BITS / 8
    internal const val DEFAULT_CHUNK_SIZE = 65_536
    internal const val MIN_CHUNK_SIZE = 1_024
    internal const val MAX_CHUNK_SIZE = 4 * 1024 * 1024
    internal const val DEFAULT_ITERATIONS = CryptoVaultEngine.DEFAULT_ITERATIONS

    private const val HMAC_ALGORITHM = "HmacSHA256"
    private val PHRK01_KDF_INFO = "pharos-raw-v1".toByteArray(Charsets.US_ASCII)
    private val KUZ_ENC_INFO = "pharos-v3-kuz-ctr-enc".toByteArray(Charsets.US_ASCII)
    private val KUZ_MAC_INFO = "pharos-v3-kuz-ctr-mac".toByteArray(Charsets.US_ASCII)
    private val CASCADE_KUZ_ENC_INFO = "pharos-v3-cascade-kuz-enc".toByteArray(Charsets.US_ASCII)
    private val CASCADE_KUZ_MAC_INFO = "pharos-v3-cascade-kuz-mac".toByteArray(Charsets.US_ASCII)
    private val CASCADE_AES_GCM_INFO = "pharos-v3-cascade-aes-gcm".toByteArray(Charsets.US_ASCII)
    private val CASCADE_INNER_NONCE_INFO = "pharos-v3-cascade-inner-nonce".toByteArray(Charsets.US_ASCII)
    private val PHRK02_AES_GCM_INFO = "pharos-raw-v2-aes-gcm".toByteArray(Charsets.US_ASCII)
    private val PHRK02_KUZ_ENC_INFO = "pharos-raw-v2-kuz-ctr-enc".toByteArray(Charsets.US_ASCII)
    private val PHRK02_KUZ_MAC_INFO = "pharos-raw-v2-kuz-ctr-mac".toByteArray(Charsets.US_ASCII)
    private val PHRK02_CASCADE_KUZ_ENC_INFO = "pharos-raw-v2-cascade-kuz-enc".toByteArray(Charsets.US_ASCII)
    private val PHRK02_CASCADE_KUZ_MAC_INFO = "pharos-raw-v2-cascade-kuz-mac".toByteArray(Charsets.US_ASCII)
    private val PHRK02_CASCADE_AES_GCM_INFO = "pharos-raw-v2-cascade-aes-gcm".toByteArray(Charsets.US_ASCII)
    private val PHRK02_CASCADE_INNER_NONCE_INFO = "pharos-raw-v2-cascade-inner-nonce".toByteArray(Charsets.US_ASCII)
    private val INNER_LABEL = "inner".toByteArray(Charsets.US_ASCII)
    private val OUTER_LABEL = "outer".toByteArray(Charsets.US_ASCII)

    private class KuznyechikKdfInfo(
        val encInfo: ByteArray,
        val macInfo: ByteArray
    )

    private class CascadeKdfInfo(
        val kuzEncInfo: ByteArray,
        val kuzMacInfo: ByteArray,
        val aesGcmInfo: ByteArray,
        val innerNonceInfo: ByteArray
    )

    private val PHAR03_KUZ_KDF_INFO = KuznyechikKdfInfo(
        encInfo = KUZ_ENC_INFO,
        macInfo = KUZ_MAC_INFO
    )
    private val PHAR03_CASCADE_KDF_INFO = CascadeKdfInfo(
        kuzEncInfo = CASCADE_KUZ_ENC_INFO,
        kuzMacInfo = CASCADE_KUZ_MAC_INFO,
        aesGcmInfo = CASCADE_AES_GCM_INFO,
        innerNonceInfo = CASCADE_INNER_NONCE_INFO
    )
    private val PHRK02_KUZ_KDF_INFO = KuznyechikKdfInfo(
        encInfo = PHRK02_KUZ_ENC_INFO,
        macInfo = PHRK02_KUZ_MAC_INFO
    )
    private val PHRK02_CASCADE_KDF_INFO = CascadeKdfInfo(
        kuzEncInfo = PHRK02_CASCADE_KUZ_ENC_INFO,
        kuzMacInfo = PHRK02_CASCADE_KUZ_MAC_INFO,
        aesGcmInfo = PHRK02_CASCADE_AES_GCM_INFO,
        innerNonceInfo = PHRK02_CASCADE_INNER_NONCE_INFO
    )

    private const val MAX_LEGACY_ATEL01_BYTES = 64L * 1024L * 1024L
    private const val LEGACY_IO_BUFFER_BYTES = 8 * 1024
    private val random = SecureRandom()

    private class ParsedHeader(
        val rawHeader: ByteArray,
        val iterations: Int,
        val chunkSize: Int,
        val salt: ByteArray,
        val baseNonce: ByteArray
    )

    private class ParsedPhar03Header(
        val rawHeader: ByteArray,
        val suite: VaultCipherSuite,
        val iterations: Int,
        val chunkSize: Int,
        val salt: ByteArray,
        val baseNonce: ByteArray
    )

    private class ParsedPhrk01Header(
        val rawHeader: ByteArray,
        val chunkSize: Int,
        val salt: ByteArray,
        val baseNonce: ByteArray
    )

    private class ParsedPhrk02Header(
        val rawHeader: ByteArray,
        val suite: VaultCipherSuite,
        val chunkSize: Int,
        val salt: ByteArray,
        val baseNonce: ByteArray
    )

    fun isPhrk01(bytes: ByteArray): Boolean = CryptoVaultEngine.hasPrefix(bytes, PHRK01_MAGIC)

    fun isPhrk02(bytes: ByteArray): Boolean = CryptoVaultEngine.hasPrefix(bytes, PHRK02_MAGIC)

    fun isPhar03(bytes: ByteArray): Boolean = CryptoVaultEngine.hasPrefix(bytes, PHAR03_MAGIC)

    /**
     * Reads at most 61 bytes from [input] and returns the detected [VaultCipherSuite] for
     * passphrase-based vault containers (`PHAR03`, `PHAR02`, and legacy `ATEL01`), or `null` if
     * the header is unrecognized, truncated, malformed, or specifies an unknown suite.
     *
     * Raw master-key `PHRK01` and `PHRK02` streams intentionally return `null` because they
     * cannot be opened with a passphrase.
     */
    fun inspectCipherSuite(input: InputStream): VaultCipherSuite? {
        val header = ByteArray(PHAR03_HEADER_BYTES)
        return try {
            val read = readUpTo(input, header, 0, header.size)
            if (read < MAGIC.size) return null
            when {
                hasPrefix(header, read, PHAR03_MAGIC) -> {
                    if (read < PHAR03_HEADER_BYTES) return null
                    if (header[6] != PHAR03_VERSION) return null
                    if (header[7] != CryptoVaultEngine.KDF_ID_PBKDF2_SHA256) return null
                    val iterations = ByteBuffer.wrap(header, 9, 4).int
                    if (iterations !in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                        return null
                    }
                    val chunkSize = ByteBuffer.wrap(header, 13, 4).int
                    if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) return null
                    VaultCipherSuite.fromId(header[8])
                }
                hasPrefix(header, read, MAGIC) -> {
                    if (read < HEADER_BYTES) return null
                    if (header[6] != VERSION) return null
                    if (header[7] != CryptoVaultEngine.KDF_ID_PBKDF2_SHA256) return null
                    val iterations = ByteBuffer.wrap(header, 8, 4).int
                    if (iterations !in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                        return null
                    }
                    val chunkSize = ByteBuffer.wrap(header, 12, 4).int
                    if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) return null
                    VaultCipherSuite.AES_256_GCM
                }
                hasPrefix(header, read, CryptoVaultEngine.MAGIC) -> {
                    if (read < CryptoVaultEngine.HEADER_BYTES) return null
                    if (header[6] != CryptoVaultEngine.KDF_ID_PBKDF2_SHA256) return null
                    val iterations = ByteBuffer.wrap(header, 7, 4).int
                    if (iterations !in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                        return null
                    }
                    VaultCipherSuite.AES_256_GCM
                }
                else -> null
            }
        } finally {
            header.fill(0)
        }
    }

    fun inspectCipherSuite(bytes: ByteArray): VaultCipherSuite? =
        inspectCipherSuite(ByteArrayInputStream(bytes))

    fun inspectCipherSuite(file: File): VaultCipherSuite? {
        return try {
            if (!file.isFile) return null
            FileInputStream(file).use { inspectCipherSuite(it) }
        } catch (_: IOException) {
            null
        }
    }

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        password: CharArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        iterations: Int = DEFAULT_ITERATIONS,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM
    ) {
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES)
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES)
        var headerBytes = ByteArray(0)
        var pbkdf2Key = ByteArray(0)
        var plainBuf = ByteArray(0)
        try {
            require(chunkSize in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) { "Invalid chunk size" }
            require(iterations in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                "Invalid KDF cost"
            }
            random.nextBytes(salt)
            random.nextBytes(baseNonce)
            pbkdf2Key = CryptoVaultEngine.deriveKeyPbkdf2(password, salt, iterations)
            plainBuf = ByteArray(chunkSize)

            when (cipherSuite) {
                VaultCipherSuite.AES_256_GCM -> {
                    headerBytes = buildHeader(iterations, chunkSize, salt, baseNonce)
                    val keySpec = SecretKeySpec(pbkdf2Key, "AES")
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    output.write(headerBytes)
                    writeEncryptedChunks(input, output, cipher, keySpec, headerBytes, baseNonce, plainBuf, chunkSize)
                }
                VaultCipherSuite.KUZNYECHIK_256 -> {
                    headerBytes = buildPhar03Header(cipherSuite, iterations, chunkSize, salt, baseNonce)
                    output.write(headerBytes)
                    writeKuznyechikChunks(
                        input = input,
                        output = output,
                        keyMaterial = pbkdf2Key,
                        salt = salt,
                        kdfInfo = PHAR03_KUZ_KDF_INFO,
                        headerBytes = headerBytes,
                        baseNonce = baseNonce,
                        plainBuf = plainBuf,
                        chunkSize = chunkSize
                    )
                }
                VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> {
                    headerBytes = buildPhar03Header(cipherSuite, iterations, chunkSize, salt, baseNonce)
                    output.write(headerBytes)
                    writeCascadeChunks(
                        input = input,
                        output = output,
                        keyMaterial = pbkdf2Key,
                        salt = salt,
                        kdfInfo = PHAR03_CASCADE_KDF_INFO,
                        headerBytes = headerBytes,
                        baseNonce = baseNonce,
                        plainBuf = plainBuf,
                        chunkSize = chunkSize
                    )
                }
            }
            output.flush()
        } finally {
            password.fill('\u0000')
            pbkdf2Key.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            headerBytes.fill(0)
            plainBuf.fill(0)
        }
    }

    /**
     * Encrypts a stream using a caller-provided 32-byte raw master key in `PHRK01` format.
     *
     * A per-file subkey is derived via HMAC-SHA256 from [masterKey], a random 32-byte salt,
     * the domain label `pharos-raw-v1`, and optional [associatedContext]. The caller's
     * [masterKey] array is copied and not mutated.
     */
    fun encryptStreamWithKey(
        input: InputStream,
        output: OutputStream,
        masterKey: ByteArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        associatedContext: ByteArray? = null
    ) {
        require(masterKey.size == KEY_BYTES) { "Invalid master key length" }
        require(chunkSize in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) { "Invalid chunk size" }
        val keyCopy = masterKey.copyOf()
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES)
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES)
        var headerBytes = ByteArray(0)
        var subkey = ByteArray(0)
        var plainBuf = ByteArray(0)
        try {
            random.nextBytes(salt)
            random.nextBytes(baseNonce)
            headerBytes = buildPhrk01Header(chunkSize, salt, baseNonce)
            subkey = deriveRawSubkey(keyCopy, salt, associatedContext)
            val keySpec = SecretKeySpec(subkey, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            plainBuf = ByteArray(chunkSize)

            output.write(headerBytes)
            writeEncryptedChunks(input, output, cipher, keySpec, headerBytes, baseNonce, plainBuf, chunkSize)
            output.flush()
        } finally {
            keyCopy.fill(0)
            subkey.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            headerBytes.fill(0)
            plainBuf.fill(0)
        }
    }

    /**
     * Encrypts a stream using a caller-provided 32-byte raw master key in `PHRK02` format for
     * the requested [suite].
     *
     * Per-file subkeys are derived via HKDF-SHA256 from [masterKey] and a fresh random 32-byte
     * salt using suite-specific domain separation labels. The caller's [masterKey] array is
     * copied defensively and not mutated.
     */
    fun encryptStreamWithMasterKey(
        input: InputStream,
        output: OutputStream,
        masterKey: ByteArray,
        suite: VaultCipherSuite,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ) {
        require(masterKey.size == KEY_BYTES) { "Invalid master key length" }
        require(chunkSize in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) { "Invalid chunk size" }
        val keyCopy = masterKey.copyOf()
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES)
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES)
        var headerBytes = ByteArray(0)
        var prk = ByteArray(0)
        var derivedAesKey = ByteArray(0)
        var plainBuf = ByteArray(0)
        try {
            random.nextBytes(salt)
            random.nextBytes(baseNonce)
            headerBytes = buildPhrk02Header(suite, chunkSize, salt, baseNonce)
            plainBuf = ByteArray(chunkSize)
            output.write(headerBytes)

            when (suite) {
                VaultCipherSuite.AES_256_GCM -> {
                    prk = HkdfSha256.extract(salt, keyCopy)
                    derivedAesKey = HkdfSha256.expand(prk, PHRK02_AES_GCM_INFO, KEY_BYTES)
                    prk.fill(0)
                    val keySpec = SecretKeySpec(derivedAesKey, "AES")
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    writeEncryptedChunks(input, output, cipher, keySpec, headerBytes, baseNonce, plainBuf, chunkSize)
                }
                VaultCipherSuite.KUZNYECHIK_256 -> {
                    writeKuznyechikChunks(
                        input = input,
                        output = output,
                        keyMaterial = keyCopy,
                        salt = salt,
                        kdfInfo = PHRK02_KUZ_KDF_INFO,
                        headerBytes = headerBytes,
                        baseNonce = baseNonce,
                        plainBuf = plainBuf,
                        chunkSize = chunkSize
                    )
                }
                VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> {
                    writeCascadeChunks(
                        input = input,
                        output = output,
                        keyMaterial = keyCopy,
                        salt = salt,
                        kdfInfo = PHRK02_CASCADE_KDF_INFO,
                        headerBytes = headerBytes,
                        baseNonce = baseNonce,
                        plainBuf = plainBuf,
                        chunkSize = chunkSize
                    )
                }
            }
            output.flush()
        } finally {
            keyCopy.fill(0)
            derivedAesKey.fill(0)
            prk.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            headerBytes.fill(0)
            plainBuf.fill(0)
        }
    }

    /**
     * Decrypts a `PHRK01` or `PHRK02` stream using a caller-provided 32-byte raw master key and
     * returns the authenticated [VaultCipherSuite] (`AES_256_GCM` for `PHRK01`, or the header
     * suite for `PHRK02`). The caller's [masterKey] array is copied defensively and not mutated.
     *
     * Because chunks are authenticated incrementally as they are read, callers must write output
     * to a temporary sink and discard it if [DecryptionAuthException] or [IOException] is thrown.
     * Genuine [IOException] failures are propagated rather than wrapped in [DecryptionAuthException].
     */
    fun decryptStreamWithMasterKey(
        input: InputStream,
        output: OutputStream,
        masterKey: ByteArray,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ): VaultCipherSuite {
        require(masterKey.size == KEY_BYTES) { "Invalid master key length" }
        require(maxPlaintextBytes >= 0L) { "Invalid plaintext size limit" }
        val keyCopy = masterKey.copyOf()
        val magic = ByteArray(PHRK02_MAGIC.size)
        try {
            if (!readExact(input, magic, 0, magic.size)) {
                throw DecryptionAuthException("Vault is truncated")
            }
            val suite = when {
                CryptoVaultEngine.hasPrefix(magic, PHRK02_MAGIC) ->
                    decryptPhrk02(input, output, magic, keyCopy, maxPlaintextBytes)
                CryptoVaultEngine.hasPrefix(magic, PHRK01_MAGIC) -> {
                    decryptPhrk01(
                        input = input,
                        output = output,
                        magic = magic,
                        keyCopy = keyCopy,
                        associatedContext = null,
                        maxPlaintextBytes = maxPlaintextBytes
                    )
                    VaultCipherSuite.AES_256_GCM
                }
                else -> throw DecryptionAuthException("Unsupported vault format")
            }
            output.flush()
            return suite
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Vault cannot be opened", error)
        } finally {
            keyCopy.fill(0)
            magic.fill(0)
        }
    }

    /**
     * Decrypts a `PHRK01` stream using a caller-provided 32-byte raw master key and optional
     * [associatedContext]. The caller's [masterKey] array is copied and not mutated.
     *
     * Because chunks are authenticated incrementally as they are read, callers must write output
     * to a temporary sink and discard it if [DecryptionAuthException] or [IOException] is thrown.
     * Genuine [IOException] failures are propagated rather than wrapped in [DecryptionAuthException].
     */
    fun decryptStreamWithKey(
        input: InputStream,
        output: OutputStream,
        masterKey: ByteArray,
        associatedContext: ByteArray? = null,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ) {
        require(masterKey.size == KEY_BYTES) { "Invalid master key length" }
        require(maxPlaintextBytes >= 0L) { "Invalid plaintext size limit" }
        val keyCopy = masterKey.copyOf()
        val magic = ByteArray(PHRK01_MAGIC.size)
        try {
            if (!readExact(input, magic, 0, magic.size)) {
                throw DecryptionAuthException("Vault is truncated")
            }
            if (!CryptoVaultEngine.hasPrefix(magic, PHRK01_MAGIC)) {
                throw DecryptionAuthException("Unsupported vault format")
            }
            decryptPhrk01(
                input = input,
                output = output,
                magic = magic,
                keyCopy = keyCopy,
                associatedContext = associatedContext,
                maxPlaintextBytes = maxPlaintextBytes
            )
            output.flush()
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Vault cannot be opened", error)
        } finally {
            keyCopy.fill(0)
            magic.fill(0)
        }
    }

    /**
     * Decrypts a `PHAR03`, `PHAR02`, or legacy `ATEL01` stream.
     *
     * Because chunks are authenticated incrementally as they are read, callers must write output
     * to a temporary sink and discard it if [DecryptionAuthException] or [IOException] is thrown.
     * Genuine [IOException] failures are propagated rather than wrapped in [DecryptionAuthException].
     */
    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        password: CharArray,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ) {
        val magic = ByteArray(MAGIC.size)
        try {
            if (maxPlaintextBytes < 0L) {
                throw DecryptionAuthException("Invalid plaintext size limit")
            }
            if (!readExact(input, magic, 0, magic.size)) {
                throw DecryptionAuthException("Vault is truncated")
            }
            when {
                CryptoVaultEngine.hasPrefix(magic, PHAR03_MAGIC) ->
                    decryptPhar03(input, output, magic, password, maxPlaintextBytes)
                CryptoVaultEngine.hasPrefix(magic, MAGIC) ->
                    decryptPhar02(input, output, magic, password, maxPlaintextBytes)
                CryptoVaultEngine.hasPrefix(magic, CryptoVaultEngine.MAGIC) ->
                    decryptLegacyAtel01(input, output, magic, password, maxPlaintextBytes)
                else -> throw DecryptionAuthException("Unsupported vault format")
            }
            output.flush()
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Vault cannot be opened", error)
        } finally {
            password.fill('\u0000')
            magic.fill(0)
        }
    }

    fun encryptBytes(
        plaintext: ByteArray,
        password: CharArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        iterations: Int = DEFAULT_ITERATIONS,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM
    ): ByteArray {
        var output: WipableByteArrayOutputStream? = null
        return try {
            val headerEstimate = if (cipherSuite == VaultCipherSuite.AES_256_GCM) {
                HEADER_BYTES
            } else {
                PHAR03_HEADER_BYTES
            }
            val initialCapacity = (plaintext.size.toLong() + headerEstimate + 96L)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
            val sink = WipableByteArrayOutputStream(initialCapacity)
            output = sink
            encryptStream(
                input = ByteArrayInputStream(plaintext),
                output = sink,
                password = password,
                chunkSize = chunkSize,
                iterations = iterations,
                cipherSuite = cipherSuite
            )
            sink.toByteArray()
        } finally {
            password.fill('\u0000')
            output?.wipe()
        }
    }

    fun decryptBytes(envelopeBytes: ByteArray, password: CharArray): ByteArray {
        var output: WipableByteArrayOutputStream? = null
        return try {
            val sink = WipableByteArrayOutputStream()
            output = sink
            decryptStream(ByteArrayInputStream(envelopeBytes), sink, password)
            sink.toByteArray()
        } finally {
            password.fill('\u0000')
            output?.wipe()
        }
    }

    internal fun buildHeader(
        iterations: Int,
        chunkSize: Int,
        salt: ByteArray,
        baseNonce: ByteArray
    ): ByteArray {
        require(salt.size == CryptoVaultEngine.SALT_BYTES) { "Invalid salt length" }
        require(baseNonce.size == CryptoVaultEngine.IV_BYTES) { "Invalid base nonce length" }
        val buffer = ByteBuffer.allocate(HEADER_BYTES)
        buffer.put(MAGIC)
        buffer.put(VERSION)
        buffer.put(CryptoVaultEngine.KDF_ID_PBKDF2_SHA256)
        buffer.putInt(iterations)
        buffer.putInt(chunkSize)
        buffer.put(salt)
        buffer.put(baseNonce)
        return buffer.array()
    }

    internal fun buildPhar03Header(
        suite: VaultCipherSuite,
        iterations: Int,
        chunkSize: Int,
        salt: ByteArray,
        baseNonce: ByteArray
    ): ByteArray {
        require(salt.size == CryptoVaultEngine.SALT_BYTES) { "Invalid salt length" }
        require(baseNonce.size == CryptoVaultEngine.IV_BYTES) { "Invalid base nonce length" }
        val buffer = ByteBuffer.allocate(PHAR03_HEADER_BYTES)
        buffer.put(PHAR03_MAGIC)
        buffer.put(PHAR03_VERSION)
        buffer.put(CryptoVaultEngine.KDF_ID_PBKDF2_SHA256)
        buffer.put(suite.id)
        buffer.putInt(iterations)
        buffer.putInt(chunkSize)
        buffer.put(salt)
        buffer.put(baseNonce)
        return buffer.array()
    }

    internal fun buildPhrk01Header(
        chunkSize: Int,
        salt: ByteArray,
        baseNonce: ByteArray
    ): ByteArray {
        require(salt.size == CryptoVaultEngine.SALT_BYTES) { "Invalid salt length" }
        require(baseNonce.size == CryptoVaultEngine.IV_BYTES) { "Invalid base nonce length" }
        val buffer = ByteBuffer.allocate(PHRK01_HEADER_BYTES)
        buffer.put(PHRK01_MAGIC)
        buffer.put(PHRK01_VERSION)
        buffer.putInt(chunkSize)
        buffer.put(salt)
        buffer.put(baseNonce)
        return buffer.array()
    }

    internal fun buildPhrk02Header(
        suite: VaultCipherSuite,
        chunkSize: Int,
        salt: ByteArray,
        baseNonce: ByteArray
    ): ByteArray {
        require(salt.size == CryptoVaultEngine.SALT_BYTES) { "Invalid salt length" }
        require(baseNonce.size == CryptoVaultEngine.IV_BYTES) { "Invalid base nonce length" }
        val buffer = ByteBuffer.allocate(PHRK02_HEADER_BYTES)
        buffer.put(PHRK02_MAGIC)
        buffer.put(PHRK02_VERSION)
        buffer.put(suite.id)
        buffer.putInt(chunkSize)
        buffer.put(salt)
        buffer.put(baseNonce)
        return buffer.array()
    }

    private fun deriveRawSubkey(
        masterKey: ByteArray,
        salt: ByteArray,
        associatedContext: ByteArray?
    ): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        try {
            mac.init(SecretKeySpec(masterKey, HMAC_ALGORITHM))
            mac.update(salt)
            mac.update(PHRK01_KDF_INFO)
            if (associatedContext != null) {
                mac.update(0x01.toByte())
                ByteBuffer.wrap(lenBuf).putInt(associatedContext.size)
                mac.update(lenBuf)
                mac.update(associatedContext)
            } else {
                mac.update(0x00.toByte())
            }
            return mac.doFinal()
        } finally {
            lenBuf.fill(0)
        }
    }

    internal fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        require(baseNonce.size == CryptoVaultEngine.IV_BYTES) { "Invalid base nonce length" }
        val nonce = baseNonce.copyOf()
        for (i in 0 until Long.SIZE_BYTES) {
            val shift = (Long.SIZE_BYTES - 1 - i) * 8
            val indexByte = ((chunkIndex ushr shift) and 0xFFL).toInt()
            nonce[4 + i] = (nonce[4 + i].toInt() xor indexByte).toByte()
        }
        return nonce
    }

    internal fun buildChunkAad(headerBytes: ByteArray, chunkIndex: Long, isFinal: Boolean): ByteArray {
        val buffer = ByteBuffer.allocate(headerBytes.size + Long.SIZE_BYTES + 1)
        buffer.put(headerBytes)
        buffer.putLong(chunkIndex)
        buffer.put(if (isFinal) 0x01.toByte() else 0x00.toByte())
        return buffer.array()
    }

    private fun buildLabeledChunkAad(
        headerBytes: ByteArray,
        label: ByteArray,
        chunkIndex: Long,
        isFinal: Boolean
    ): ByteArray {
        val buffer = ByteBuffer.allocate(headerBytes.size + label.size + Long.SIZE_BYTES + 1)
        buffer.put(headerBytes)
        buffer.put(label)
        buffer.putLong(chunkIndex)
        buffer.put(if (isFinal) 0x01.toByte() else 0x00.toByte())
        return buffer.array()
    }

    private fun computeChunkMac(
        mac: Mac,
        rawHeader: ByteArray,
        label: ByteArray?,
        chunkIndex: Long,
        isFinal: Boolean,
        chunkNonce: ByteArray,
        ciphertext: ByteArray,
        ciphertextLen: Int
    ): ByteArray {
        val meta = ByteArray(9)
        try {
            mac.reset()
            mac.update(rawHeader)
            if (label != null) {
                mac.update(label)
            }
            for (i in 0 until Long.SIZE_BYTES) {
                val shift = (Long.SIZE_BYTES - 1 - i) * 8
                meta[i] = ((chunkIndex ushr shift) and 0xFFL).toByte()
            }
            meta[8] = if (isFinal) 0x01.toByte() else 0x00.toByte()
            mac.update(meta, 0, 9)
            mac.update(chunkNonce)
            meta[0] = ((ciphertextLen ushr 24) and 0xFF).toByte()
            meta[1] = ((ciphertextLen ushr 16) and 0xFF).toByte()
            meta[2] = ((ciphertextLen ushr 8) and 0xFF).toByte()
            meta[3] = (ciphertextLen and 0xFF).toByte()
            mac.update(meta, 0, 4)
            mac.update(ciphertext, 0, ciphertextLen)
            return mac.doFinal()
        } finally {
            meta.fill(0)
        }
    }

    private inline fun forEachStreamChunk(
        input: InputStream,
        plainBuf: ByteArray,
        chunkSize: Int,
        block: (filled: Int, isFinal: Boolean, chunkIndex: Long) -> Unit
    ) {
        var pendingByte = -1
        var hasPending = false
        var chunkIndex = 0L

        try {
            while (true) {
                val filled = if (hasPending) {
                    plainBuf[0] = pendingByte.toByte()
                    pendingByte = 0
                    hasPending = false
                    readUpTo(input, plainBuf, 1, chunkSize - 1)
                } else {
                    readUpTo(input, plainBuf, 0, chunkSize)
                }

                val isFinal: Boolean
                if (filled < chunkSize) {
                    isFinal = true
                } else {
                    val next = input.read()
                    if (next == -1) {
                        isFinal = true
                    } else {
                        pendingByte = next
                        hasPending = true
                        isFinal = false
                    }
                }

                try {
                    block(filled, isFinal, chunkIndex)
                } finally {
                    plainBuf.fill(0, 0, filled)
                }

                if (isFinal) break
                if (chunkIndex == Long.MAX_VALUE) {
                    throw IllegalStateException("Vault stream exceeds maximum chunk count")
                }
                chunkIndex += 1L
            }
        } finally {
            pendingByte = 0
            plainBuf.fill(0)
        }
    }

    private fun writeEncryptedChunks(
        input: InputStream,
        output: OutputStream,
        cipher: Cipher,
        keySpec: SecretKeySpec,
        headerBytes: ByteArray,
        baseNonce: ByteArray,
        plainBuf: ByteArray,
        chunkSize: Int
    ) {
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        try {
            forEachStreamChunk(input, plainBuf, chunkSize) { filled, isFinal, chunkIndex ->
                var nonce = ByteArray(0)
                var aad = ByteArray(0)
                var encrypted = ByteArray(0)
                try {
                    nonce = deriveChunkNonce(baseNonce, chunkIndex)
                    aad = buildChunkAad(headerBytes, chunkIndex, isFinal)
                    cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(CryptoVaultEngine.TAG_BITS, nonce))
                    cipher.updateAAD(aad)
                    encrypted = cipher.doFinal(plainBuf, 0, filled)
                    writeIntBE(output, lenBuf, encrypted.size)
                    output.write(encrypted)
                } finally {
                    encrypted.fill(0)
                    nonce.fill(0)
                    aad.fill(0)
                }
            }
        } finally {
            lenBuf.fill(0)
        }
    }

    private fun writeKuznyechikChunks(
        input: InputStream,
        output: OutputStream,
        keyMaterial: ByteArray,
        salt: ByteArray,
        kdfInfo: KuznyechikKdfInfo,
        headerBytes: ByteArray,
        baseNonce: ByteArray,
        plainBuf: ByteArray,
        chunkSize: Int
    ) {
        var prk = ByteArray(0)
        var kKuz = ByteArray(0)
        var kMac = ByteArray(0)
        var kuzEngine: KuznyechikEngine? = null
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        try {
            prk = HkdfSha256.extract(salt, keyMaterial)
            kKuz = HkdfSha256.expand(prk, kdfInfo.encInfo, KEY_BYTES)
            kMac = HkdfSha256.expand(prk, kdfInfo.macInfo, KEY_BYTES)
            prk.fill(0)
            val engine = KuznyechikEngine(kKuz)
            kuzEngine = engine
            kKuz.fill(0)
            val mac = Mac.getInstance(HMAC_ALGORITHM)
            mac.init(SecretKeySpec(kMac, HMAC_ALGORITHM))

            forEachStreamChunk(input, plainBuf, chunkSize) { filled, isFinal, chunkIndex ->
                var nonce = ByteArray(0)
                var ct = ByteArray(0)
                var tag = ByteArray(0)
                try {
                    nonce = deriveChunkNonce(baseNonce, chunkIndex)
                    ct = ByteArray(filled)
                    engine.ctrCrypt(nonce, plainBuf, 0, filled, ct, 0)
                    tag = computeChunkMac(
                        mac = mac,
                        rawHeader = headerBytes,
                        label = null,
                        chunkIndex = chunkIndex,
                        isFinal = isFinal,
                        chunkNonce = nonce,
                        ciphertext = ct,
                        ciphertextLen = ct.size
                    )
                    writeIntBE(output, lenBuf, ct.size + KUZNYECHIK_MAC_BYTES)
                    output.write(ct)
                    output.write(tag)
                } finally {
                    tag.fill(0)
                    ct.fill(0)
                    nonce.fill(0)
                }
            }
        } finally {
            kuzEngine?.wipe()
            kKuz.fill(0)
            kMac.fill(0)
            prk.fill(0)
            lenBuf.fill(0)
        }
    }

    private fun writeCascadeChunks(
        input: InputStream,
        output: OutputStream,
        keyMaterial: ByteArray,
        salt: ByteArray,
        kdfInfo: CascadeKdfInfo,
        headerBytes: ByteArray,
        baseNonce: ByteArray,
        plainBuf: ByteArray,
        chunkSize: Int
    ) {
        var prk = ByteArray(0)
        var kInnerKuz = ByteArray(0)
        var kInnerMac = ByteArray(0)
        var kOuterAes = ByteArray(0)
        var innerBaseNonce = ByteArray(0)
        var kuzEngine: KuznyechikEngine? = null
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        try {
            prk = HkdfSha256.extract(salt, keyMaterial)
            kInnerKuz = HkdfSha256.expand(prk, kdfInfo.kuzEncInfo, KEY_BYTES)
            kInnerMac = HkdfSha256.expand(prk, kdfInfo.kuzMacInfo, KEY_BYTES)
            kOuterAes = HkdfSha256.expand(prk, kdfInfo.aesGcmInfo, KEY_BYTES)
            innerBaseNonce = HkdfSha256.expand(prk, kdfInfo.innerNonceInfo, CryptoVaultEngine.IV_BYTES)
            prk.fill(0)
            val engine = KuznyechikEngine(kInnerKuz)
            kuzEngine = engine
            kInnerKuz.fill(0)
            val innerMac = Mac.getInstance(HMAC_ALGORITHM)
            innerMac.init(SecretKeySpec(kInnerMac, HMAC_ALGORITHM))
            val outerCipher = Cipher.getInstance("AES/GCM/NoPadding")
            val outerKeySpec = SecretKeySpec(kOuterAes, "AES")

            forEachStreamChunk(input, plainBuf, chunkSize) { filled, isFinal, chunkIndex ->
                var innerNonce = ByteArray(0)
                var innerPayload = ByteArray(0)
                var innerTag = ByteArray(0)
                var outerNonce = ByteArray(0)
                var outerAad = ByteArray(0)
                var outerEncrypted = ByteArray(0)
                try {
                    innerNonce = deriveChunkNonce(innerBaseNonce, chunkIndex)
                    innerPayload = ByteArray(filled + KUZNYECHIK_MAC_BYTES)
                    engine.ctrCrypt(innerNonce, plainBuf, 0, filled, innerPayload, 0)
                    innerTag = computeChunkMac(
                        mac = innerMac,
                        rawHeader = headerBytes,
                        label = INNER_LABEL,
                        chunkIndex = chunkIndex,
                        isFinal = isFinal,
                        chunkNonce = innerNonce,
                        ciphertext = innerPayload,
                        ciphertextLen = filled
                    )
                    System.arraycopy(innerTag, 0, innerPayload, filled, KUZNYECHIK_MAC_BYTES)

                    outerNonce = deriveChunkNonce(baseNonce, chunkIndex)
                    outerAad = buildLabeledChunkAad(headerBytes, OUTER_LABEL, chunkIndex, isFinal)
                    outerCipher.init(
                        Cipher.ENCRYPT_MODE,
                        outerKeySpec,
                        GCMParameterSpec(CryptoVaultEngine.TAG_BITS, outerNonce)
                    )
                    outerCipher.updateAAD(outerAad)
                    outerEncrypted = outerCipher.doFinal(innerPayload)
                    writeIntBE(output, lenBuf, outerEncrypted.size)
                    output.write(outerEncrypted)
                } finally {
                    outerEncrypted.fill(0)
                    outerAad.fill(0)
                    outerNonce.fill(0)
                    innerTag.fill(0)
                    innerPayload.fill(0)
                    innerNonce.fill(0)
                }
            }
        } finally {
            kuzEngine?.wipe()
            innerBaseNonce.fill(0)
            kOuterAes.fill(0)
            kInnerMac.fill(0)
            kInnerKuz.fill(0)
            prk.fill(0)
            lenBuf.fill(0)
        }
    }

    private fun decryptPhrk01(
        input: InputStream,
        output: OutputStream,
        magic: ByteArray,
        keyCopy: ByteArray,
        associatedContext: ByteArray?,
        maxPlaintextBytes: Long
    ) {
        val header = readAndValidatePhrk01Header(input, magic)
        var subkey = ByteArray(0)
        try {
            subkey = deriveRawSubkey(keyCopy, header.salt, associatedContext)
            val keySpec = SecretKeySpec(subkey, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            readAndDecryptChunks(
                input = input,
                output = output,
                cipher = cipher,
                keySpec = keySpec,
                rawHeader = header.rawHeader,
                baseNonce = header.baseNonce,
                chunkSize = header.chunkSize,
                maxPlaintextBytes = maxPlaintextBytes
            )
        } finally {
            subkey.fill(0)
            header.salt.fill(0)
            header.baseNonce.fill(0)
            header.rawHeader.fill(0)
        }
    }

    private fun decryptPhrk02(
        input: InputStream,
        output: OutputStream,
        magic: ByteArray,
        keyCopy: ByteArray,
        maxPlaintextBytes: Long
    ): VaultCipherSuite {
        val header = readAndValidatePhrk02Header(input, magic)
        var prk = ByteArray(0)
        var derivedAesKey = ByteArray(0)
        try {
            when (header.suite) {
                VaultCipherSuite.AES_256_GCM -> {
                    prk = HkdfSha256.extract(header.salt, keyCopy)
                    derivedAesKey = HkdfSha256.expand(prk, PHRK02_AES_GCM_INFO, KEY_BYTES)
                    prk.fill(0)
                    val keySpec = SecretKeySpec(derivedAesKey, "AES")
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    readAndDecryptChunks(
                        input = input,
                        output = output,
                        cipher = cipher,
                        keySpec = keySpec,
                        rawHeader = header.rawHeader,
                        baseNonce = header.baseNonce,
                        chunkSize = header.chunkSize,
                        maxPlaintextBytes = maxPlaintextBytes
                    )
                }
                VaultCipherSuite.KUZNYECHIK_256 -> {
                    readAndDecryptKuznyechikChunks(
                        input = input,
                        output = output,
                        rawHeader = header.rawHeader,
                        salt = header.salt,
                        baseNonce = header.baseNonce,
                        chunkSize = header.chunkSize,
                        keyMaterial = keyCopy,
                        kdfInfo = PHRK02_KUZ_KDF_INFO,
                        maxPlaintextBytes = maxPlaintextBytes
                    )
                }
                VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> {
                    readAndDecryptCascadeChunks(
                        input = input,
                        output = output,
                        rawHeader = header.rawHeader,
                        salt = header.salt,
                        baseNonce = header.baseNonce,
                        chunkSize = header.chunkSize,
                        keyMaterial = keyCopy,
                        kdfInfo = PHRK02_CASCADE_KDF_INFO,
                        maxPlaintextBytes = maxPlaintextBytes
                    )
                }
            }
            return header.suite
        } finally {
            derivedAesKey.fill(0)
            prk.fill(0)
            header.salt.fill(0)
            header.baseNonce.fill(0)
            header.rawHeader.fill(0)
        }
    }

    private fun decryptPhar02(
        input: InputStream,
        output: OutputStream,
        magic: ByteArray,
        password: CharArray,
        maxPlaintextBytes: Long
    ) {
        val header = readAndValidateHeader(input, magic)
        var keyBytes = ByteArray(0)
        try {
            keyBytes = CryptoVaultEngine.deriveKeyPbkdf2(password, header.salt, header.iterations)
            val keySpec = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            readAndDecryptChunks(
                input = input,
                output = output,
                cipher = cipher,
                keySpec = keySpec,
                rawHeader = header.rawHeader,
                baseNonce = header.baseNonce,
                chunkSize = header.chunkSize,
                maxPlaintextBytes = maxPlaintextBytes
            )
        } finally {
            keyBytes.fill(0)
            header.salt.fill(0)
            header.baseNonce.fill(0)
            header.rawHeader.fill(0)
        }
    }

    private fun decryptPhar03(
        input: InputStream,
        output: OutputStream,
        magic: ByteArray,
        password: CharArray,
        maxPlaintextBytes: Long
    ) {
        val header = readAndValidatePhar03Header(input, magic)
        var pbkdf2Key = ByteArray(0)
        try {
            pbkdf2Key = CryptoVaultEngine.deriveKeyPbkdf2(password, header.salt, header.iterations)
            when (header.suite) {
                VaultCipherSuite.AES_256_GCM -> {
                    val keySpec = SecretKeySpec(pbkdf2Key, "AES")
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    readAndDecryptChunks(
                        input = input,
                        output = output,
                        cipher = cipher,
                        keySpec = keySpec,
                        rawHeader = header.rawHeader,
                        baseNonce = header.baseNonce,
                        chunkSize = header.chunkSize,
                        maxPlaintextBytes = maxPlaintextBytes
                    )
                }
                VaultCipherSuite.KUZNYECHIK_256 -> {
                    readAndDecryptKuznyechikChunks(
                        input = input,
                        output = output,
                        rawHeader = header.rawHeader,
                        salt = header.salt,
                        baseNonce = header.baseNonce,
                        chunkSize = header.chunkSize,
                        keyMaterial = pbkdf2Key,
                        kdfInfo = PHAR03_KUZ_KDF_INFO,
                        maxPlaintextBytes = maxPlaintextBytes
                    )
                }
                VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> {
                    readAndDecryptCascadeChunks(
                        input = input,
                        output = output,
                        rawHeader = header.rawHeader,
                        salt = header.salt,
                        baseNonce = header.baseNonce,
                        chunkSize = header.chunkSize,
                        keyMaterial = pbkdf2Key,
                        kdfInfo = PHAR03_CASCADE_KDF_INFO,
                        maxPlaintextBytes = maxPlaintextBytes
                    )
                }
            }
        } finally {
            pbkdf2Key.fill(0)
            header.salt.fill(0)
            header.baseNonce.fill(0)
            header.rawHeader.fill(0)
        }
    }

    private fun readAndDecryptKuznyechikChunks(
        input: InputStream,
        output: OutputStream,
        rawHeader: ByteArray,
        salt: ByteArray,
        baseNonce: ByteArray,
        chunkSize: Int,
        keyMaterial: ByteArray,
        kdfInfo: KuznyechikKdfInfo,
        maxPlaintextBytes: Long
    ) {
        var prk = ByteArray(0)
        var kKuz = ByteArray(0)
        var kMac = ByteArray(0)
        var kuzEngine: KuznyechikEngine? = null
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        val maxCiphertextLen = chunkSize + KUZNYECHIK_MAC_BYTES
        var chunkIndex = 0L
        var firstChunk = true
        var pendingLenByte = -1
        var totalPlaintextBytes = 0L

        try {
            prk = HkdfSha256.extract(salt, keyMaterial)
            kKuz = HkdfSha256.expand(prk, kdfInfo.encInfo, KEY_BYTES)
            kMac = HkdfSha256.expand(prk, kdfInfo.macInfo, KEY_BYTES)
            prk.fill(0)
            kuzEngine = KuznyechikEngine(kKuz)
            kKuz.fill(0)
            val mac = Mac.getInstance(HMAC_ALGORITHM)
            mac.init(SecretKeySpec(kMac, HMAC_ALGORITHM))

            while (true) {
                val chunkLen = readChunkLength(input, lenBuf, firstChunk, pendingLenByte)
                if (chunkLen !in KUZNYECHIK_MAC_BYTES..maxCiphertextLen) {
                    throw DecryptionAuthException("Invalid vault chunk length")
                }

                var chunkBuf = ByteArray(0)
                var receivedTag = ByteArray(0)
                var expectedTag = ByteArray(0)
                var nonce = ByteArray(0)
                var plaintext = ByteArray(0)
                try {
                    chunkBuf = ByteArray(chunkLen)
                    if (!readExact(input, chunkBuf, 0, chunkLen)) {
                        throw DecryptionAuthException("Vault chunk is truncated")
                    }

                    val nextByte = input.read()
                    val isFinal = nextByte == -1
                    if (!isFinal) {
                        if (chunkLen == KUZNYECHIK_MAC_BYTES) {
                            throw DecryptionAuthException("Empty non-final vault chunk")
                        }
                        pendingLenByte = nextByte
                    }

                    val ctLen = chunkLen - KUZNYECHIK_MAC_BYTES
                    nonce = deriveChunkNonce(baseNonce, chunkIndex)
                    receivedTag = chunkBuf.copyOfRange(ctLen, chunkLen)
                    expectedTag = computeChunkMac(
                        mac = mac,
                        rawHeader = rawHeader,
                        label = null,
                        chunkIndex = chunkIndex,
                        isFinal = isFinal,
                        chunkNonce = nonce,
                        ciphertext = chunkBuf,
                        ciphertextLen = ctLen
                    )
                    if (!MessageDigest.isEqual(expectedTag, receivedTag)) {
                        throw DecryptionAuthException("Vault authentication failed")
                    }

                    val remaining = maxPlaintextBytes - totalPlaintextBytes
                    if (ctLen.toLong() > remaining) {
                        throw DecryptionAuthException("Vault plaintext exceeds size limit")
                    }
                    plaintext = ByteArray(ctLen)
                    kuzEngine.ctrCrypt(nonce, chunkBuf, 0, ctLen, plaintext, 0)
                    totalPlaintextBytes += plaintext.size.toLong()
                    output.write(plaintext)

                    if (isFinal) return
                    if (chunkIndex == Long.MAX_VALUE) {
                        throw DecryptionAuthException("Vault stream exceeds maximum chunk count")
                    }
                    chunkIndex += 1L
                    firstChunk = false
                } finally {
                    plaintext.fill(0)
                    expectedTag.fill(0)
                    receivedTag.fill(0)
                    nonce.fill(0)
                    chunkBuf.fill(0)
                }
            }
        } finally {
            kuzEngine?.wipe()
            kKuz.fill(0)
            kMac.fill(0)
            prk.fill(0)
            lenBuf.fill(0)
        }
    }

    private fun readAndDecryptCascadeChunks(
        input: InputStream,
        output: OutputStream,
        rawHeader: ByteArray,
        salt: ByteArray,
        baseNonce: ByteArray,
        chunkSize: Int,
        keyMaterial: ByteArray,
        kdfInfo: CascadeKdfInfo,
        maxPlaintextBytes: Long
    ) {
        var prk = ByteArray(0)
        var kInnerKuz = ByteArray(0)
        var kInnerMac = ByteArray(0)
        var kOuterAes = ByteArray(0)
        var innerBaseNonce = ByteArray(0)
        var kuzEngine: KuznyechikEngine? = null
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        val minOuterLen = KUZNYECHIK_MAC_BYTES + CryptoVaultEngine.TAG_BYTES
        val maxOuterLen = chunkSize + minOuterLen
        var chunkIndex = 0L
        var firstChunk = true
        var pendingLenByte = -1
        var totalPlaintextBytes = 0L

        try {
            prk = HkdfSha256.extract(salt, keyMaterial)
            kInnerKuz = HkdfSha256.expand(prk, kdfInfo.kuzEncInfo, KEY_BYTES)
            kInnerMac = HkdfSha256.expand(prk, kdfInfo.kuzMacInfo, KEY_BYTES)
            kOuterAes = HkdfSha256.expand(prk, kdfInfo.aesGcmInfo, KEY_BYTES)
            innerBaseNonce = HkdfSha256.expand(prk, kdfInfo.innerNonceInfo, CryptoVaultEngine.IV_BYTES)
            prk.fill(0)
            kuzEngine = KuznyechikEngine(kInnerKuz)
            kInnerKuz.fill(0)
            val innerMac = Mac.getInstance(HMAC_ALGORITHM)
            innerMac.init(SecretKeySpec(kInnerMac, HMAC_ALGORITHM))
            val outerCipher = Cipher.getInstance("AES/GCM/NoPadding")
            val outerKeySpec = SecretKeySpec(kOuterAes, "AES")

            while (true) {
                val chunkLen = readChunkLength(input, lenBuf, firstChunk, pendingLenByte)
                if (chunkLen !in minOuterLen..maxOuterLen) {
                    throw DecryptionAuthException("Invalid vault chunk length")
                }

                var outerBuf = ByteArray(0)
                var outerNonce = ByteArray(0)
                var outerAad = ByteArray(0)
                var innerPayload = ByteArray(0)
                var innerNonce = ByteArray(0)
                var receivedInnerTag = ByteArray(0)
                var expectedInnerTag = ByteArray(0)
                var plaintext = ByteArray(0)
                try {
                    outerBuf = ByteArray(chunkLen)
                    if (!readExact(input, outerBuf, 0, chunkLen)) {
                        throw DecryptionAuthException("Vault chunk is truncated")
                    }

                    val nextByte = input.read()
                    val isFinal = nextByte == -1
                    if (!isFinal) {
                        if (chunkLen == minOuterLen) {
                            throw DecryptionAuthException("Empty non-final vault chunk")
                        }
                        pendingLenByte = nextByte
                    }

                    outerNonce = deriveChunkNonce(baseNonce, chunkIndex)
                    outerAad = buildLabeledChunkAad(rawHeader, OUTER_LABEL, chunkIndex, isFinal)
                    outerCipher.init(
                        Cipher.DECRYPT_MODE,
                        outerKeySpec,
                        GCMParameterSpec(CryptoVaultEngine.TAG_BITS, outerNonce)
                    )
                    outerCipher.updateAAD(outerAad)
                    innerPayload = try {
                        outerCipher.doFinal(outerBuf)
                    } catch (error: AEADBadTagException) {
                        throw DecryptionAuthException("Vault authentication failed", error)
                    }

                    if (innerPayload.size !in KUZNYECHIK_MAC_BYTES..(chunkSize + KUZNYECHIK_MAC_BYTES)) {
                        throw DecryptionAuthException("Invalid inner vault chunk length")
                    }
                    if (!isFinal && innerPayload.size == KUZNYECHIK_MAC_BYTES) {
                        throw DecryptionAuthException("Empty non-final vault chunk")
                    }

                    val innerCtLen = innerPayload.size - KUZNYECHIK_MAC_BYTES
                    innerNonce = deriveChunkNonce(innerBaseNonce, chunkIndex)
                    receivedInnerTag = innerPayload.copyOfRange(innerCtLen, innerPayload.size)
                    expectedInnerTag = computeChunkMac(
                        mac = innerMac,
                        rawHeader = rawHeader,
                        label = INNER_LABEL,
                        chunkIndex = chunkIndex,
                        isFinal = isFinal,
                        chunkNonce = innerNonce,
                        ciphertext = innerPayload,
                        ciphertextLen = innerCtLen
                    )
                    if (!MessageDigest.isEqual(expectedInnerTag, receivedInnerTag)) {
                        throw DecryptionAuthException("Vault authentication failed")
                    }

                    val remaining = maxPlaintextBytes - totalPlaintextBytes
                    if (innerCtLen.toLong() > remaining) {
                        throw DecryptionAuthException("Vault plaintext exceeds size limit")
                    }
                    plaintext = ByteArray(innerCtLen)
                    kuzEngine.ctrCrypt(innerNonce, innerPayload, 0, innerCtLen, plaintext, 0)
                    totalPlaintextBytes += plaintext.size.toLong()
                    output.write(plaintext)

                    if (isFinal) return
                    if (chunkIndex == Long.MAX_VALUE) {
                        throw DecryptionAuthException("Vault stream exceeds maximum chunk count")
                    }
                    chunkIndex += 1L
                    firstChunk = false
                } finally {
                    plaintext.fill(0)
                    expectedInnerTag.fill(0)
                    receivedInnerTag.fill(0)
                    innerNonce.fill(0)
                    innerPayload.fill(0)
                    outerAad.fill(0)
                    outerNonce.fill(0)
                    outerBuf.fill(0)
                }
            }
        } finally {
            kuzEngine?.wipe()
            innerBaseNonce.fill(0)
            kOuterAes.fill(0)
            kInnerMac.fill(0)
            kInnerKuz.fill(0)
            prk.fill(0)
            lenBuf.fill(0)
        }
    }

    private fun readAndValidatePhrk01Header(input: InputStream, magic: ByteArray): ParsedPhrk01Header {
        val headerBytes = ByteArray(PHRK01_HEADER_BYTES)
        var salt = ByteArray(0)
        var baseNonce = ByteArray(0)
        try {
            System.arraycopy(magic, 0, headerBytes, 0, magic.size)
            if (!readExact(input, headerBytes, magic.size, PHRK01_HEADER_BYTES - magic.size)) {
                throw DecryptionAuthException("Vault header is truncated")
            }
            if (headerBytes[6] != PHRK01_VERSION) {
                throw DecryptionAuthException("Unsupported vault version")
            }
            val chunkSize = ByteBuffer.wrap(headerBytes, 7, 4).int
            if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) {
                throw DecryptionAuthException("Invalid chunk size")
            }
            salt = headerBytes.copyOfRange(11, 43)
            baseNonce = headerBytes.copyOfRange(43, 55)
            return ParsedPhrk01Header(headerBytes, chunkSize, salt, baseNonce)
        } catch (error: Throwable) {
            headerBytes.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            throw error
        }
    }

    private fun readAndValidatePhrk02Header(input: InputStream, magic: ByteArray): ParsedPhrk02Header {
        val headerBytes = ByteArray(PHRK02_HEADER_BYTES)
        var salt = ByteArray(0)
        var baseNonce = ByteArray(0)
        try {
            System.arraycopy(magic, 0, headerBytes, 0, magic.size)
            if (!readExact(input, headerBytes, magic.size, PHRK02_HEADER_BYTES - magic.size)) {
                throw DecryptionAuthException("Vault header is truncated")
            }
            if (headerBytes[6] != PHRK02_VERSION) {
                throw DecryptionAuthException("Unsupported vault version")
            }
            val suite = VaultCipherSuite.fromId(headerBytes[7])
                ?: throw DecryptionAuthException("Unsupported cipher suite")
            val chunkSize = ByteBuffer.wrap(headerBytes, 8, 4).int
            if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) {
                throw DecryptionAuthException("Invalid chunk size")
            }
            salt = headerBytes.copyOfRange(12, 44)
            baseNonce = headerBytes.copyOfRange(44, 56)
            return ParsedPhrk02Header(headerBytes, suite, chunkSize, salt, baseNonce)
        } catch (error: Throwable) {
            headerBytes.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            throw error
        }
    }

    private fun readAndValidateHeader(input: InputStream, magic: ByteArray): ParsedHeader {
        val headerBytes = ByteArray(HEADER_BYTES)
        var salt = ByteArray(0)
        var baseNonce = ByteArray(0)
        try {
            System.arraycopy(magic, 0, headerBytes, 0, magic.size)
            if (!readExact(input, headerBytes, magic.size, HEADER_BYTES - magic.size)) {
                throw DecryptionAuthException("Vault header is truncated")
            }
            if (headerBytes[6] != VERSION) {
                throw DecryptionAuthException("Unsupported vault version")
            }
            if (headerBytes[7] != CryptoVaultEngine.KDF_ID_PBKDF2_SHA256) {
                throw DecryptionAuthException("Unsupported KDF")
            }
            val iterations = ByteBuffer.wrap(headerBytes, 8, 4).int
            if (iterations !in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                throw DecryptionAuthException("Invalid KDF cost")
            }
            val chunkSize = ByteBuffer.wrap(headerBytes, 12, 4).int
            if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) {
                throw DecryptionAuthException("Invalid chunk size")
            }
            salt = headerBytes.copyOfRange(16, 48)
            baseNonce = headerBytes.copyOfRange(48, 60)
            return ParsedHeader(headerBytes, iterations, chunkSize, salt, baseNonce)
        } catch (error: Throwable) {
            headerBytes.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            throw error
        }
    }

    private fun readAndValidatePhar03Header(input: InputStream, magic: ByteArray): ParsedPhar03Header {
        val headerBytes = ByteArray(PHAR03_HEADER_BYTES)
        var salt = ByteArray(0)
        var baseNonce = ByteArray(0)
        try {
            System.arraycopy(magic, 0, headerBytes, 0, magic.size)
            if (!readExact(input, headerBytes, magic.size, PHAR03_HEADER_BYTES - magic.size)) {
                throw DecryptionAuthException("Vault header is truncated")
            }
            if (headerBytes[6] != PHAR03_VERSION) {
                throw DecryptionAuthException("Unsupported vault version")
            }
            if (headerBytes[7] != CryptoVaultEngine.KDF_ID_PBKDF2_SHA256) {
                throw DecryptionAuthException("Unsupported KDF")
            }
            val suite = VaultCipherSuite.fromId(headerBytes[8])
                ?: throw DecryptionAuthException("Unsupported cipher suite")
            val iterations = ByteBuffer.wrap(headerBytes, 9, 4).int
            if (iterations !in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                throw DecryptionAuthException("Invalid KDF cost")
            }
            val chunkSize = ByteBuffer.wrap(headerBytes, 13, 4).int
            if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) {
                throw DecryptionAuthException("Invalid chunk size")
            }
            salt = headerBytes.copyOfRange(17, 49)
            baseNonce = headerBytes.copyOfRange(49, 61)
            return ParsedPhar03Header(headerBytes, suite, iterations, chunkSize, salt, baseNonce)
        } catch (error: Throwable) {
            headerBytes.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            throw error
        }
    }

    private fun readAndDecryptChunks(
        input: InputStream,
        output: OutputStream,
        cipher: Cipher,
        keySpec: SecretKeySpec,
        rawHeader: ByteArray,
        baseNonce: ByteArray,
        chunkSize: Int,
        maxPlaintextBytes: Long
    ) {
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        val maxCiphertextLen = chunkSize + CryptoVaultEngine.TAG_BYTES
        var chunkIndex = 0L
        var firstChunk = true
        var pendingLenByte = -1
        var totalPlaintextBytes = 0L

        try {
            while (true) {
                val chunkLen = readChunkLength(input, lenBuf, firstChunk, pendingLenByte)
                if (chunkLen !in CryptoVaultEngine.TAG_BYTES..maxCiphertextLen) {
                    throw DecryptionAuthException("Invalid vault chunk length")
                }

                var cipherBuf = ByteArray(0)
                var plaintext = ByteArray(0)
                var nonce = ByteArray(0)
                var aad = ByteArray(0)
                try {
                    cipherBuf = ByteArray(chunkLen)
                    if (!readExact(input, cipherBuf, 0, chunkLen)) {
                        throw DecryptionAuthException("Vault chunk is truncated")
                    }

                    val nextByte = input.read()
                    val isFinal = nextByte == -1
                    if (!isFinal) {
                        if (chunkLen == CryptoVaultEngine.TAG_BYTES) {
                            throw DecryptionAuthException("Empty non-final vault chunk")
                        }
                        pendingLenByte = nextByte
                    }

                    nonce = deriveChunkNonce(baseNonce, chunkIndex)
                    aad = buildChunkAad(rawHeader, chunkIndex, isFinal)
                    cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(CryptoVaultEngine.TAG_BITS, nonce))
                    cipher.updateAAD(aad)
                    plaintext = try {
                        cipher.doFinal(cipherBuf)
                    } catch (error: AEADBadTagException) {
                        throw DecryptionAuthException("Vault authentication failed", error)
                    }
                    val remaining = maxPlaintextBytes - totalPlaintextBytes
                    if (plaintext.size.toLong() > remaining) {
                        throw DecryptionAuthException("Vault plaintext exceeds size limit")
                    }
                    totalPlaintextBytes += plaintext.size.toLong()
                    output.write(plaintext)

                    if (isFinal) return
                    if (chunkIndex == Long.MAX_VALUE) {
                        throw DecryptionAuthException("Vault stream exceeds maximum chunk count")
                    }
                    chunkIndex += 1L
                    firstChunk = false
                } finally {
                    plaintext.fill(0)
                    cipherBuf.fill(0)
                    nonce.fill(0)
                    aad.fill(0)
                }
            }
        } finally {
            lenBuf.fill(0)
        }
    }

    private fun readChunkLength(
        input: InputStream,
        lenBuf: ByteArray,
        firstChunk: Boolean,
        pendingLenByte: Int
    ): Int {
        if (firstChunk) {
            if (!readExact(input, lenBuf, 0, lenBuf.size)) {
                throw DecryptionAuthException("Vault stream has no chunks")
            }
        } else {
            lenBuf[0] = pendingLenByte.toByte()
            if (!readExact(input, lenBuf, 1, lenBuf.size - 1)) {
                throw DecryptionAuthException("Vault chunk length is truncated")
            }
        }
        return ByteBuffer.wrap(lenBuf).int
    }

    private fun decryptLegacyAtel01(
        input: InputStream,
        output: OutputStream,
        magic: ByteArray,
        password: CharArray,
        maxPlaintextBytes: Long
    ) {
        val collector = WipableByteArrayOutputStream()
        val buffer = ByteArray(LEGACY_IO_BUFFER_BYTES)
        var envelopeBytes = ByteArray(0)
        var plaintext = ByteArray(0)
        try {
            collector.write(magic)
            var total = magic.size.toLong()
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read.toLong()
                if (total > MAX_LEGACY_ATEL01_BYTES) {
                    throw DecryptionAuthException("Legacy vault exceeds size limit")
                }
                collector.write(buffer, 0, read)
            }
            envelopeBytes = collector.toByteArray()
            plaintext = CryptoVaultEngine.decrypt(envelopeBytes, password)
            if (plaintext.size.toLong() > maxPlaintextBytes) {
                throw DecryptionAuthException("Vault plaintext exceeds size limit")
            }
            output.write(plaintext)
        } finally {
            buffer.fill(0)
            collector.wipe()
            plaintext.fill(0)
            envelopeBytes.fill(0)
        }
    }

    private fun hasPrefix(buffer: ByteArray, length: Int, prefix: ByteArray): Boolean {
        if (length < prefix.size) return false
        for (i in prefix.indices) {
            if (buffer[i] != prefix[i]) return false
        }
        return true
    }

    private fun readExact(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Boolean {
        var total = 0
        while (total < length) {
            val read = input.read(buffer, offset + total, length - total)
            if (read == -1) return false
            total += read
        }
        return true
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray, initialOffset: Int, maxLength: Int): Int {
        var total = initialOffset
        val target = initialOffset + maxLength
        while (total < target) {
            val read = input.read(buffer, total, target - total)
            if (read == -1) break
            total += read
        }
        return total
    }

    private fun writeIntBE(output: OutputStream, lenBuf: ByteArray, value: Int) {
        lenBuf[0] = ((value ushr 24) and 0xFF).toByte()
        lenBuf[1] = ((value ushr 16) and 0xFF).toByte()
        lenBuf[2] = ((value ushr 8) and 0xFF).toByte()
        lenBuf[3] = (value and 0xFF).toByte()
        output.write(lenBuf)
    }
}
