package team.pharos.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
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
    fun wipe() {
        buf.fill(0)
        count = 0
    }
}

/**
 * Streaming chunked AES-256-GCM AEAD containers (`PHAR02` passphrase-derived and
 * `PHRK01` raw master-key derived) with transparent read compatibility for legacy
 * buffered `ATEL01` vaults on passphrase paths.
 *
 * `PHAR02` header layout (60 bytes):
 * `MAGIC("PHAR02", 6B) | VERSION(0x02, 1B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) |`
 * `CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)`.
 *
 * `PHRK01` header layout (55 bytes):
 * `MAGIC("PHRK01", 6B) | VERSION(0x01, 1B) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)`.
 *
 * Each chunk is encoded as `length(4B BE) || ciphertextWith16ByteTag`, authenticated
 * with nonce `baseNonce XOR bigEndian(chunkIndex)` (bytes 4..11) and AAD
 * `headerBytes || chunkIndex(8B BE) || isFinal(1B)`.
 */
object PharosVaultStream {
    internal val MAGIC = "PHAR02".toByteArray(Charsets.US_ASCII)
    internal const val VERSION: Byte = 0x02
    internal const val HEADER_BYTES = 60
    internal val PHRK01_MAGIC = "PHRK01".toByteArray(Charsets.US_ASCII)
    internal const val PHRK01_VERSION: Byte = 0x01
    internal const val PHRK01_HEADER_BYTES = 55
    internal const val KEY_BYTES = CryptoVaultEngine.KEY_BITS / 8
    internal const val DEFAULT_CHUNK_SIZE = 65_536
    internal const val MIN_CHUNK_SIZE = 1_024
    internal const val MAX_CHUNK_SIZE = 4 * 1024 * 1024
    internal const val DEFAULT_ITERATIONS = CryptoVaultEngine.DEFAULT_ITERATIONS
    private val PHRK01_KDF_INFO = "pharos-raw-v1".toByteArray(Charsets.US_ASCII)
    private const val MAX_LEGACY_ATEL01_BYTES = 64L * 1024L * 1024L
    private const val LEGACY_IO_BUFFER_BYTES = 8 * 1024
    private val random = SecureRandom()

    private data class ParsedHeader(
        val rawHeader: ByteArray,
        val iterations: Int,
        val chunkSize: Int,
        val salt: ByteArray,
        val baseNonce: ByteArray
    )

    private data class ParsedPhrk01Header(
        val rawHeader: ByteArray,
        val chunkSize: Int,
        val salt: ByteArray,
        val baseNonce: ByteArray
    )

    fun isPhrk01(bytes: ByteArray): Boolean = CryptoVaultEngine.hasPrefix(bytes, PHRK01_MAGIC)

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        password: CharArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        iterations: Int = DEFAULT_ITERATIONS
    ) {
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES)
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES)
        var headerBytes = ByteArray(0)
        var keyBytes = ByteArray(0)
        var plainBuf = ByteArray(0)
        try {
            require(chunkSize in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) { "Invalid chunk size" }
            require(iterations in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                "Invalid KDF cost"
            }
            random.nextBytes(salt)
            random.nextBytes(baseNonce)
            headerBytes = buildHeader(iterations, chunkSize, salt, baseNonce)
            keyBytes = CryptoVaultEngine.deriveKeyPbkdf2(password, salt, iterations)
            val keySpec = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            plainBuf = ByteArray(chunkSize)

            output.write(headerBytes)
            writeEncryptedChunks(input, output, cipher, keySpec, headerBytes, baseNonce, plainBuf, chunkSize)
            output.flush()
        } finally {
            password.fill('\u0000')
            keyBytes.fill(0)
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
     * Decrypts a `PHRK01` stream using a caller-provided 32-byte raw master key and optional
     * [associatedContext]. The caller's [masterKey] array is copied and not mutated.
     *
     * Because chunks are authenticated incrementally as they are read, callers must write output
     * to a temporary sink and discard it if [DecryptionAuthException] is thrown.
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
        var subkey = ByteArray(0)
        var headerBytes = ByteArray(0)
        var salt = ByteArray(0)
        var baseNonce = ByteArray(0)
        try {
            val magic = ByteArray(PHRK01_MAGIC.size)
            if (!readExact(input, magic, 0, magic.size)) {
                throw DecryptionAuthException("Vault is truncated")
            }
            if (!CryptoVaultEngine.hasPrefix(magic, PHRK01_MAGIC)) {
                throw DecryptionAuthException("Unsupported vault format")
            }
            val header = readAndValidatePhrk01Header(input, magic)
            headerBytes = header.rawHeader
            salt = header.salt
            baseNonce = header.baseNonce
            subkey = deriveRawSubkey(keyCopy, salt, associatedContext)
            val keySpec = SecretKeySpec(subkey, "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            readAndDecryptChunks(
                input = input,
                output = output,
                cipher = cipher,
                keySpec = keySpec,
                rawHeader = headerBytes,
                baseNonce = baseNonce,
                chunkSize = header.chunkSize,
                maxPlaintextBytes = maxPlaintextBytes
            )
            output.flush()
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Vault cannot be opened", error)
        } finally {
            keyCopy.fill(0)
            subkey.fill(0)
            salt.fill(0)
            baseNonce.fill(0)
            headerBytes.fill(0)
        }
    }

    /**
     * Decrypts a `PHAR02` stream (or falls back to buffered decryption for legacy `ATEL01` blobs).
     *
     * Because chunks are authenticated incrementally as they are read, callers must write output
     * to a temporary sink and discard it if [DecryptionAuthException] is thrown.
     */
    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        password: CharArray,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ) {
        try {
            if (maxPlaintextBytes < 0L) {
                throw DecryptionAuthException("Invalid plaintext size limit")
            }
            val magic = ByteArray(MAGIC.size)
            if (!readExact(input, magic, 0, magic.size)) {
                throw DecryptionAuthException("Vault is truncated")
            }
            when {
                CryptoVaultEngine.hasPrefix(magic, MAGIC) ->
                    decryptPhar02(input, output, magic, password, maxPlaintextBytes)
                CryptoVaultEngine.hasPrefix(magic, CryptoVaultEngine.MAGIC) ->
                    decryptLegacyAtel01(input, output, magic, password, maxPlaintextBytes)
                else -> throw DecryptionAuthException("Unsupported vault format")
            }
            output.flush()
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Vault cannot be opened", error)
        } finally {
            password.fill('\u0000')
        }
    }

    fun encryptBytes(
        plaintext: ByteArray,
        password: CharArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        iterations: Int = DEFAULT_ITERATIONS
    ): ByteArray {
        val initialCapacity = (plaintext.size.toLong() + HEADER_BYTES + 64L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        val output = WipableByteArrayOutputStream(initialCapacity)
        return try {
            encryptStream(ByteArrayInputStream(plaintext), output, password, chunkSize, iterations)
            output.toByteArray()
        } finally {
            output.wipe()
        }
    }

    fun decryptBytes(envelopeBytes: ByteArray, password: CharArray): ByteArray {
        val output = WipableByteArrayOutputStream()
        return try {
            decryptStream(ByteArrayInputStream(envelopeBytes), output, password)
            output.toByteArray()
        } finally {
            output.wipe()
        }
    }

    internal fun buildHeader(
        iterations: Int,
        chunkSize: Int,
        salt: ByteArray,
        baseNonce: ByteArray
    ): ByteArray {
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

    internal fun buildPhrk01Header(
        chunkSize: Int,
        salt: ByteArray,
        baseNonce: ByteArray
    ): ByteArray {
        val buffer = ByteBuffer.allocate(PHRK01_HEADER_BYTES)
        buffer.put(PHRK01_MAGIC)
        buffer.put(PHRK01_VERSION)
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
        val mac = Mac.getInstance("HmacSHA256")
        val lenBuf = ByteArray(Int.SIZE_BYTES)
        try {
            mac.init(SecretKeySpec(masterKey, "HmacSHA256"))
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
        var pendingByte = -1
        var hasPending = false
        var chunkIndex = 0L

        while (true) {
            val filled = if (hasPending) {
                plainBuf[0] = pendingByte.toByte()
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

            if (isFinal) break
            if (chunkIndex == Long.MAX_VALUE) {
                throw IllegalStateException("Vault stream exceeds maximum chunk count")
            }
            chunkIndex += 1L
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

    private fun readAndValidatePhrk01Header(input: InputStream, magic: ByteArray): ParsedPhrk01Header {
        val headerBytes = ByteArray(PHRK01_HEADER_BYTES)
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
        val salt = headerBytes.copyOfRange(11, 43)
        val baseNonce = headerBytes.copyOfRange(43, 55)
        return ParsedPhrk01Header(headerBytes, chunkSize, salt, baseNonce)
    }

    private fun readAndValidateHeader(input: InputStream, magic: ByteArray): ParsedHeader {
        val headerBytes = ByteArray(HEADER_BYTES)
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
        val salt = headerBytes.copyOfRange(16, 48)
        val baseNonce = headerBytes.copyOfRange(48, 60)
        return ParsedHeader(headerBytes, iterations, chunkSize, salt, baseNonce)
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
