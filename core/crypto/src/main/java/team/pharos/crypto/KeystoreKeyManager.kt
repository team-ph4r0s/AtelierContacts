package team.pharos.crypto

import android.annotation.TargetApi
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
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
        var iv = ByteArray(0)
        var ciphertext = ByteArray(0)
        return try {
            val cipher = synchronized(keyLock) {
                val key = getOrCreateKeyLocked()
                Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
                    init(Cipher.ENCRYPT_MODE, key)
                }
            }
            if (associatedData != null && associatedData.isNotEmpty()) {
                cipher.updateAAD(associatedData)
            }
            iv = cipher.iv ?: throw KeystoreCryptoException("Cipher returned null IV")
            validateGcmIv(iv)
            ciphertext = cipher.doFinal(plaintext)

            val output = ByteArray(HEADER_BYTES + iv.size + ciphertext.size)
            output[0] = FORMAT_VERSION
            output[1] = iv.size.toByte()
            System.arraycopy(iv, 0, output, HEADER_BYTES, iv.size)
            System.arraycopy(ciphertext, 0, output, HEADER_BYTES + iv.size, ciphertext.size)
            output
        } catch (error: KeystoreKeyInvalidatedException) {
            throw error
        } catch (error: KeystoreCryptoException) {
            throw error
        } catch (error: KeyPermanentlyInvalidatedException) {
            throw KeystoreKeyInvalidatedException("Keystore key has been permanently invalidated", error)
        } catch (error: UnrecoverableKeyException) {
            throw KeystoreKeyInvalidatedException("Keystore key cannot be recovered", error)
        } catch (error: KeyStoreException) {
            throw KeystoreKeyInvalidatedException("Keystore alias entry is unreadable or corrupted", error)
        } catch (error: Exception) {
            throw KeystoreCryptoException("Failed to encrypt payload", error)
        } finally {
            iv.fill(0)
            ciphertext.fill(0)
        }
    }

    /**
     * Decrypts a blob produced by [encrypt].
     *
     * Throws [KeystoreKeyInvalidatedException] when the backing Keystore key has been
     * invalidated or its alias entry is unreadable/corrupted.
     * Throws [DecryptionAuthException] on any format error, tampering, or authentication failure.
     */
    fun decrypt(blob: ByteArray, associatedData: ByteArray? = null): ByteArray {
        var iv = ByteArray(0)
        var ciphertext = ByteArray(0)
        try {
            if (blob.size <= HEADER_BYTES) {
                throw DecryptionAuthException("Encrypted payload is truncated")
            }
            val version = blob[0]
            if (version != FORMAT_VERSION) {
                throw DecryptionAuthException("Unsupported keystore payload version")
            }
            val ivLength = blob[1].toInt() and 0xFF
            if (ivLength != GCM_IV_BYTES || blob.size < HEADER_BYTES + ivLength + MIN_TAG_BYTES) {
                throw DecryptionAuthException("Encrypted payload is malformed")
            }

            iv = blob.copyOfRange(HEADER_BYTES, HEADER_BYTES + ivLength)
            validateGcmIv(iv)
            ciphertext = blob.copyOfRange(HEADER_BYTES + ivLength, blob.size)
            val cipher = synchronized(keyLock) {
                val key = getExistingKeyLocked()
                    ?: throw DecryptionAuthException("Keystore key not found")
                Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                }
            }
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
        } catch (error: KeystoreKeyInvalidatedException) {
            throw error
        } catch (error: KeyPermanentlyInvalidatedException) {
            throw KeystoreKeyInvalidatedException("Keystore key has been permanently invalidated", error)
        } catch (error: UnrecoverableKeyException) {
            throw KeystoreKeyInvalidatedException("Keystore key cannot be recovered", error)
        } catch (error: KeyStoreException) {
            throw KeystoreKeyInvalidatedException("Keystore alias entry is unreadable or corrupted", error)
        } catch (error: Exception) {
            throw DecryptionAuthException("Encrypted payload cannot be opened", error)
        } finally {
            iv.fill(0)
            ciphertext.fill(0)
        }
    }

    fun encryptStringToBase64(value: String, associatedData: String? = null): String {
        var plaintextBytes = ByteArray(0)
        var aadBytes: ByteArray? = null
        var encrypted = ByteArray(0)
        return try {
            plaintextBytes = value.toByteArray(Charsets.UTF_8)
            aadBytes = associatedData?.toByteArray(Charsets.UTF_8)
            encrypted = encrypt(plaintextBytes, aadBytes)
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        } finally {
            plaintextBytes.fill(0)
            aadBytes?.fill(0)
            encrypted.fill(0)
        }
    }

    fun decryptStringFromBase64(encoded: String, associatedData: String? = null): String {
        var blob = ByteArray(0)
        var aadBytes: ByteArray? = null
        var plaintextBytes = ByteArray(0)
        return try {
            blob = try {
                Base64.decode(encoded, Base64.NO_WRAP)
            } catch (error: IllegalArgumentException) {
                throw DecryptionAuthException("Invalid Base64 keystore payload", error)
            }
            aadBytes = associatedData?.toByteArray(Charsets.UTF_8)
            plaintextBytes = decrypt(blob, aadBytes)
            String(plaintextBytes, Charsets.UTF_8)
        } finally {
            blob.fill(0)
            aadBytes?.fill(0)
            plaintextBytes.fill(0)
        }
    }

    private fun getOrCreateKeyLocked(): SecretKey {
        return getExistingKeyLocked() ?: generateKey()
    }

    private fun getExistingKeyLocked(): SecretKey? {
        val keyStore = loadKeyStore()
        return try {
            if (!keyStore.containsAlias(keyAlias)) {
                return null
            }
            keyStore.getKey(keyAlias, null) as? SecretKey
        } catch (error: KeyPermanentlyInvalidatedException) {
            throw KeystoreKeyInvalidatedException("Keystore key has been permanently invalidated", error)
        } catch (error: UnrecoverableKeyException) {
            throw KeystoreKeyInvalidatedException("Keystore key cannot be recovered", error)
        } catch (error: KeyStoreException) {
            throw KeystoreKeyInvalidatedException("Keystore alias entry is unreadable or corrupted", error)
        }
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
        } catch (_: KeyStoreException) {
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
        const val GCM_IV_BYTES = 12

        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val GCM_TAG_BITS = 128
        private const val MIN_TAG_BYTES = GCM_TAG_BITS / 8
        private const val FORMAT_VERSION: Byte = 0x01
        private const val HEADER_BYTES = 2

        internal fun validateGcmIv(iv: ByteArray) {
            require(iv.size == GCM_IV_BYTES) {
                "Invalid GCM IV length: expected $GCM_IV_BYTES bytes, got ${iv.size}"
            }
        }
    }
}

open class KeystoreCryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

class KeystoreKeyInvalidatedException(
    message: String,
    cause: Throwable? = null
) : KeystoreCryptoException(message, cause)
