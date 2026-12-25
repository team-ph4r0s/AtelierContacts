package team.pharos.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import android.annotation.TargetApi
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeystoreKeyManager(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
    private val preferStrongBox: Boolean = true
) {
    private val keyLock = Any()

    init {
        require(keyAlias.isNotBlank()) { "Key alias must not be blank" }
    }

    fun hasKey(): Boolean = synchronized(keyLock) {
        loadKeyStore().containsAlias(keyAlias)
    }

    fun deleteKey() = synchronized(keyLock) {
        val keyStore = loadKeyStore()
        if (keyStore.containsAlias(keyAlias)) {
            keyStore.deleteEntry(keyAlias)
        }
    }

    /**
     * Encrypts [plaintext] using a non-exportable AES-256-GCM key in AndroidKeyStore.
     *
     * Output format: `version(1B) || ivLen(1B) || iv || ciphertext+tag`.
     */
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray? = null): ByteArray {
        return try {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            if (associatedData != null && associatedData.isNotEmpty()) {
                cipher.updateAAD(associatedData)
            }
            val iv = cipher.iv
            require(iv != null && iv.size in 1..MAX_IV_LENGTH) { "Invalid cipher IV length" }
            val ciphertext = cipher.doFinal(plaintext)

            val output = ByteArray(HEADER_BYTES + iv.size + ciphertext.size)
            output[0] = FORMAT_VERSION
            output[1] = iv.size.toByte()
            System.arraycopy(iv, 0, output, HEADER_BYTES, iv.size)
            System.arraycopy(ciphertext, 0, output, HEADER_BYTES + iv.size, ciphertext.size)
            output
        } catch (error: Exception) {
            throw KeystoreCryptoException("Failed to encrypt payload", error)
        }
    }

    /**
     * Decrypts a blob produced by [encrypt].
     *
     * Throws [DecryptionAuthException] on any format error, tampering, or key mismatch.
     */
    fun decrypt(blob: ByteArray, associatedData: ByteArray? = null): ByteArray {
        try {
            if (blob.size <= HEADER_BYTES) {
                throw DecryptionAuthException("Encrypted payload is truncated")
            }
            val version = blob[0]
            if (version != FORMAT_VERSION) {
                throw DecryptionAuthException("Unsupported keystore payload version")
            }
            val ivLength = blob[1].toInt() and 0xFF
            if (ivLength == 0 || blob.size < HEADER_BYTES + ivLength + MIN_TAG_BYTES) {
                throw DecryptionAuthException("Encrypted payload is malformed")
            }
            val key = getExistingKey()
                ?: throw DecryptionAuthException("Keystore key not found")

            val iv = blob.copyOfRange(HEADER_BYTES, HEADER_BYTES + ivLength)
            val ciphertext = blob.copyOfRange(HEADER_BYTES + ivLength, blob.size)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (associatedData != null && associatedData.isNotEmpty()) {
                cipher.updateAAD(associatedData)
            }
            return try {
                cipher.doFinal(ciphertext)
            } catch (error: AEADBadTagException) {
                throw DecryptionAuthException("Keystore authentication failed", error)
            }
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Encrypted payload cannot be opened", error)
        }
    }

    fun encryptStringToBase64(value: String, associatedData: String? = null): String {
        val plaintextBytes = value.toByteArray(Charsets.UTF_8)
        val aadBytes = associatedData?.toByteArray(Charsets.UTF_8)
        return try {
            val encrypted = encrypt(plaintextBytes, aadBytes)
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        } finally {
            plaintextBytes.fill(0)
            aadBytes?.fill(0)
        }
    }

    fun decryptStringFromBase64(encoded: String, associatedData: String? = null): String {
        val blob = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (error: IllegalArgumentException) {
            throw DecryptionAuthException("Invalid Base64 keystore payload", error)
        }
        val aadBytes = associatedData?.toByteArray(Charsets.UTF_8)
        var plaintextBytes = ByteArray(0)
        return try {
            plaintextBytes = decrypt(blob, aadBytes)
            String(plaintextBytes, Charsets.UTF_8)
        } finally {
            plaintextBytes.fill(0)
            aadBytes?.fill(0)
        }
    }

    private fun getOrCreateKey(): SecretKey = synchronized(keyLock) {
        getExistingKey() ?: generateKey()
    }

    private fun getExistingKey(): SecretKey? = synchronized(keyLock) {
        val keyStore = loadKeyStore()
        if (!keyStore.containsAlias(keyAlias)) {
            return null
        }
        return keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private fun generateKey(): SecretKey {
        if (preferStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            generateStrongBoxKey()?.let { return it }
        }
        return generateKeyWithSpec(buildKeySpec(useStrongBox = false))
    }

    @TargetApi(Build.VERSION_CODES.P)
    private fun generateStrongBoxKey(): SecretKey? {
        return try {
            generateKeyWithSpec(buildKeySpec(useStrongBox = true))
        } catch (_: StrongBoxUnavailableException) {
            null
        } catch (_: ProviderException) {
            null
        }
    }

    private fun generateKeyWithSpec(spec: KeyGenParameterSpec): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(spec)
        return generator.generateKey()
    }

    private fun buildKeySpec(useStrongBox: Boolean): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(KEY_SIZE_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)

        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            applyStrongBox(builder)
        }
        return builder.build()
    }

    @TargetApi(Build.VERSION_CODES.P)
    private fun applyStrongBox(builder: KeyGenParameterSpec.Builder) {
        builder.setIsStrongBoxBacked(true)
    }

    private fun loadKeyStore(): KeyStore {
        return KeyStore.getInstance(KEYSTORE_PROVIDER).apply {
            load(null)
        }
    }

    companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "team.pharos.vault.master_key"

        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val GCM_TAG_BITS = 128
        private const val MIN_TAG_BYTES = GCM_TAG_BITS / 8
        private const val FORMAT_VERSION: Byte = 0x01
        private const val HEADER_BYTES = 2
        private const val MAX_IV_LENGTH = 255
    }
}

class KeystoreCryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)
