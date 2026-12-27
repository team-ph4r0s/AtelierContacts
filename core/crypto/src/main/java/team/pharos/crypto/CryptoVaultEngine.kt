package team.pharos.crypto

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class DecryptionAuthException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class VaultEnvelope(
    val iterations: Int,
    val salt: ByteArray,
    val iv: ByteArray,
    val ciphertext: ByteArray
) {
    fun encode(): ByteArray {
        require(salt.size == CryptoVaultEngine.SALT_BYTES && iv.size == CryptoVaultEngine.IV_BYTES)
        val header = CryptoVaultEngine.header(iterations, salt, iv)
        return header + ciphertext
    }

    companion object {
        fun decode(bytes: ByteArray): VaultEnvelope {
            require(bytes.size >= CryptoVaultEngine.HEADER_BYTES + CryptoVaultEngine.TAG_BYTES) { "Vault is truncated" }
            require(CryptoVaultEngine.isAtel01(bytes)) { "Unsupported vault format" }
            require(bytes[6] == CryptoVaultEngine.KDF_ID_PBKDF2_SHA256) { "Unsupported KDF" }
            val iterations = ByteBuffer.wrap(bytes, 7, 4).int
            require(iterations in CryptoVaultEngine.MIN_ITERATIONS..CryptoVaultEngine.MAX_ITERATIONS) {
                "Invalid KDF cost"
            }
            val salt = bytes.copyOfRange(11, 43)
            val iv = bytes.copyOfRange(43, 55)
            val ciphertext = bytes.copyOfRange(55, bytes.size)
            return VaultEnvelope(iterations, salt, iv, ciphertext)
        }
    }
}

object CryptoVaultEngine {
    internal val MAGIC = "ATEL01".toByteArray(Charsets.US_ASCII)
    internal const val HEADER_BYTES = 55
    internal const val KDF_ID_PBKDF2_SHA256: Byte = 0x01
    internal const val DEFAULT_ITERATIONS = 600_000
    internal const val MIN_ITERATIONS = 100_000
    internal const val MAX_ITERATIONS = 2_000_000
    internal const val KEY_BITS = 256
    internal const val SALT_BYTES = 32
    internal const val IV_BYTES = 12
    internal const val TAG_BITS = 128
    internal const val TAG_BYTES = TAG_BITS / 8
    private val random = SecureRandom()

    fun isAtel01(bytes: ByteArray): Boolean = hasPrefix(bytes, MAGIC)

    fun isPhar02(bytes: ByteArray): Boolean = hasPrefix(bytes, PharosVaultStream.MAGIC)

    fun isPhar03(bytes: ByteArray): Boolean = hasPrefix(bytes, PharosVaultStream.PHAR03_MAGIC)

    fun encrypt(plaintext: ByteArray, password: CharArray): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val header = header(DEFAULT_ITERATIONS, salt, iv)
        var keyBytes = ByteArray(0)
        try {
            keyBytes = deriveKeyPbkdf2(password, salt, DEFAULT_ITERATIONS)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header)
            return header + cipher.doFinal(plaintext)
        } finally {
            password.fill('\u0000')
            keyBytes.fill(0)
        }
    }

    fun decrypt(envelopeBytes: ByteArray, password: CharArray): ByteArray {
        var keyBytes = ByteArray(0)
        try {
            val envelope = VaultEnvelope.decode(envelopeBytes)
            val header = header(envelope.iterations, envelope.salt, envelope.iv)
            keyBytes = deriveKeyPbkdf2(password, envelope.salt, envelope.iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, envelope.iv))
            cipher.updateAAD(header)
            return try {
                cipher.doFinal(envelope.ciphertext)
            } catch (error: AEADBadTagException) {
                throw DecryptionAuthException("Vault authentication failed", error)
            }
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Vault cannot be opened", error)
        } finally {
            password.fill('\u0000')
            keyBytes.fill(0)
        }
    }

    fun decryptAny(envelopeBytes: ByteArray, password: CharArray): ByteArray {
        return try {
            when {
                isPhar03(envelopeBytes) || isPhar02(envelopeBytes) ->
                    PharosVaultStream.decryptBytes(envelopeBytes, password)
                isAtel01(envelopeBytes) -> decrypt(envelopeBytes, password)
                else -> throw DecryptionAuthException("Unsupported vault format")
            }
        } finally {
            password.fill('\u0000')
        }
    }

    internal fun header(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray {
        val buffer = ByteBuffer.allocate(HEADER_BYTES)
        buffer.put(MAGIC)
        buffer.put(KDF_ID_PBKDF2_SHA256)
        buffer.putInt(iterations)
        buffer.put(salt)
        buffer.put(iv)
        return buffer.array()
    }

    internal fun deriveKeyPbkdf2(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Invalid KDF cost" }
        require(salt.size == SALT_BYTES) { "Invalid salt length" }
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    internal fun hasPrefix(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) return false
        }
        return true
    }
}
