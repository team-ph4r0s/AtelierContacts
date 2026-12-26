package team.pharos.files.remote

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.EncryptedPrivateKeyInfo
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import org.bouncycastle.crypto.params.AsymmetricKeyParameter
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.RSAKeyParameters
import org.bouncycastle.crypto.params.RSAPrivateCrtKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.jcajce.spec.EdDSAParameterSpec
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.util.io.pem.PemHeader
import org.bouncycastle.util.io.pem.PemObject
import org.bouncycastle.util.io.pem.PemReader
import org.bouncycastle.util.io.pem.PemWriter
import team.pharos.common.SafFileHelper
import team.pharos.crypto.KeystoreKeyManager

enum class SshKeyAlgorithm(val openSshType: String) {
    ED25519("ssh-ed25519"),
    RSA_4096("ssh-rsa")
}

/**
 * In-memory generated or imported SSH key material.
 * Callers must invoke [clear] once [privateKeyOpenSsh] has been persisted or consumed.
 */
class GeneratedSshKeyPair(
    val algorithm: SshKeyAlgorithm,
    val publicKeyWire: ByteArray,
    val publicKeyLine: String,
    val fingerprintSha256: String,
    val privateKeyOpenSsh: ByteArray
) {
    fun clear() {
        privateKeyOpenSsh.fill(0)
    }

    override fun toString(): String {
        return "GeneratedSshKeyPair(algorithm=$algorithm, fingerprintSha256=$fingerprintSha256, " +
            "privateKeyOpenSsh=<redacted>)"
    }
}

/**
 * Error raised for SSH key validation, import, generation, or storage failures.
 * Messages intentionally omit raw key material, passphrases, and untrusted input echoes.
 */
class SshKeyException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal interface SshKeyBlobStorage {
    fun loadMetadataJson(): String?
    fun saveMetadataJson(json: String)
    fun loadEncryptedKey(keyId: String): ByteArray?
    fun saveEncryptedKey(keyId: String, blob: ByteArray)
    fun deleteEncryptedKey(keyId: String)
}

internal interface SshKeyEncryptor {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray
    fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray
}

/**
 * Manages Ed25519 and RSA-4096 SSH keypairs for PharosFiles `standard` builds.
 *
 * Security invariants:
 * - BouncyCastle is always passed explicitly to JCA factories; the global security provider
 *   table (`Security.addProvider` / `Security.insertProviderAt`) is never mutated.
 * - Private keys are encrypted at rest via [KeystoreKeyManager] with per-key AAD
 *   (`pharos-ssh-key:v1:<keyId>`); only non-secret [SshKeyMetadata] is serialized via
 *   [RemoteJsonCodec].
 * - Decrypted private key bytes are scoped to [withPrivateKeyBytes] and zeroized in `finally`.
 * - Export APIs output `.pub` public keys only; private key export is intentionally omitted.
 */
class SshKeyManager internal constructor(
    private val storage: SshKeyBlobStorage,
    private val encryptor: SshKeyEncryptor,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val secureRandom: SecureRandom = SecureRandom()
) {
    private val lock = Any()

    constructor(
        context: Context,
        keyManager: KeystoreKeyManager = KeystoreKeyManager(keyAlias = KEYSTORE_ALIAS)
    ) : this(
        storage = SharedPrefsSshKeyStorage(context.applicationContext),
        encryptor = KeystoreSshKeyEncryptor(keyManager)
    )

    fun listKeys(): List<SshKeyMetadata> = synchronized(lock) {
        readMetadataLocked()
    }

    fun generateEd25519(label: String): SshKeyMetadata {
        ensureCapacity()
        val generated = generateEd25519Pair(label, secureRandom)
        return persistGeneratedKey(label, generated)
    }

    fun generateRsa4096(label: String): SshKeyMetadata {
        ensureCapacity()
        val generated = generateRsa4096Pair(label, secureRandom)
        return persistGeneratedKey(label, generated)
    }

    /**
     * Parses, validates, and stores an existing OpenSSH/PEM private key.
     *
     * Both [keyBytes] and [passphrase] (if provided) are zeroized in `finally`.
     * Rejects empty, oversized (> [MAX_KEY_BYTES]), malformed, or unsupported keys without
     * echoing key material in error messages.
     */
    fun importPrivateKey(
        label: String,
        keyBytes: ByteArray,
        passphrase: CharArray? = null
    ): SshKeyMetadata {
        return try {
            ensureCapacity()
            val generated = parseImportedPrivateKey(keyBytes, label, passphrase)
            persistGeneratedKey(label, generated)
        } finally {
            keyBytes.fill(0)
            passphrase?.fill('\u0000')
        }
    }

    /**
     * Temporarily decrypts the private key for [keyId], passes it to [block], and zeroizes
     * the decrypted buffer immediately when [block] completes or throws.
     *
     * Callers must not retain a reference to the provided [ByteArray] beyond [block].
     */
    fun <T> withPrivateKeyBytes(keyId: String, block: (ByteArray) -> T): T {
        validateKeyId(keyId)
        val encrypted = synchronized(lock) {
            storage.loadEncryptedKey(keyId)
        } ?: throw NoSuchElementException("SSH key not found")
        val aad = aadForKey(keyId).toByteArray(StandardCharsets.UTF_8)
        var plaintext: ByteArray? = null
        return try {
            val decrypted = encryptor.decrypt(encrypted, aad)
            plaintext = decrypted
            block(decrypted)
        } finally {
            plaintext?.fill(0)
            aad.fill(0)
        }
    }

    /**
     * Returns the OpenSSH `.pub` single-line representation for [keyId] with a trailing newline.
     * Never includes private key material.
     */
    fun exportPublicKeyText(keyId: String): String {
        validateKeyId(keyId)
        val metadata = synchronized(lock) {
            readMetadataLocked().firstOrNull { it.id == keyId }
        } ?: throw NoSuchElementException("SSH key not found")
        return "${metadata.publicKeyOpenSsh}\n"
    }

    /**
     * Exports only the OpenSSH `.pub` public key for [keyId] to a SAF document [uri] using
     * truncate mode (`"wt"` via [SafFileHelper.openTruncatedOutputStream]).
     */
    fun exportPublicKeyToSaf(context: Context, uri: Uri, keyId: String): Long {
        return SafFileHelper.writeBytesAfterPrepare(context.contentResolver, uri) {
            exportPublicKeyText(keyId).toByteArray(StandardCharsets.UTF_8)
        }
    }

    fun deleteKey(keyId: String): Boolean {
        validateKeyId(keyId)
        return synchronized(lock) {
            val current = readMetadataLocked()
            val remaining = current.filterNot { it.id == keyId }
            val existed = remaining.size != current.size
            if (existed) {
                writeMetadataLocked(remaining)
            }
            storage.deleteEncryptedKey(keyId)
            existed
        }
    }

    private fun ensureCapacity() {
        synchronized(lock) {
            if (readMetadataLocked().size >= RemoteJsonCodec.MAX_KEYS) {
                throw SshKeyException("Maximum SSH key limit reached (${RemoteJsonCodec.MAX_KEYS})")
            }
        }
    }

    private fun persistGeneratedKey(
        label: String,
        generated: GeneratedSshKeyPair
    ): SshKeyMetadata {
        val keyId = generateKeyId()
        val aad = aadForKey(keyId).toByteArray(StandardCharsets.UTF_8)
        return try {
            val safeLabel = sanitizeLabel(label).ifEmpty { DEFAULT_KEY_LABEL }
            val metadata = SshKeyMetadata(
                id = keyId,
                label = safeLabel,
                algorithm = generated.algorithm.openSshType,
                fingerprintSha256 = generated.fingerprintSha256,
                publicKeyOpenSsh = generated.publicKeyLine,
                createdAtMillis = clockMillis().coerceAtLeast(0L)
            )
            val encrypted = encryptor.encrypt(generated.privateKeyOpenSsh, aad)
            synchronized(lock) {
                val current = readMetadataLocked()
                if (current.size >= RemoteJsonCodec.MAX_KEYS) {
                    throw SshKeyException("Maximum SSH key limit reached (${RemoteJsonCodec.MAX_KEYS})")
                }
                storage.saveEncryptedKey(keyId, encrypted)
                try {
                    writeMetadataLocked(current + metadata)
                } catch (error: Exception) {
                    storage.deleteEncryptedKey(keyId)
                    throw error
                }
            }
            metadata
        } finally {
            generated.clear()
            aad.fill(0)
        }
    }

    private fun readMetadataLocked(): List<SshKeyMetadata> {
        val raw = storage.loadMetadataJson() ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return RemoteJsonCodec.decodeSshKeys(raw)
    }

    private fun writeMetadataLocked(keys: List<SshKeyMetadata>) {
        storage.saveMetadataJson(RemoteJsonCodec.encodeSshKeys(keys))
    }

    private fun generateKeyId(): String {
        val bytes = ByteArray(KEY_ID_RANDOM_BYTES)
        secureRandom.nextBytes(bytes)
        val hex = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            hex.append(HEX_CHARS[v ushr 4])
            hex.append(HEX_CHARS[v and 0x0F])
        }
        return hex.toString()
    }

    companion object {
        const val MAX_KEY_BYTES: Int = 64 * 1024
        const val RSA_KEY_BITS: Int = 4096
        const val MIN_IMPORT_RSA_KEY_BITS: Int = 2048
        const val KEYSTORE_ALIAS: String = "team.pharos.files.ssh_keys"
        const val PREFS_NAME: String = "pharos_ssh_keys"
        const val AAD_PREFIX: String = "pharos-ssh-key:v1:"

        private const val DEFAULT_KEY_LABEL = "ssh-key"
        private const val KEY_ID_RANDOM_BYTES = 16
        private const val HEX_CHARS = "0123456789abcdef"
        private const val OPENSSH_PRIVATE_KEY_TYPE = "OPENSSH PRIVATE KEY"
        private const val PKCS8_PRIVATE_KEY_TYPE = "PRIVATE KEY"
        private const val PKCS8_ENCRYPTED_PRIVATE_KEY_TYPE = "ENCRYPTED PRIVATE KEY"
        private const val PKCS1_RSA_PRIVATE_KEY_TYPE = "RSA PRIVATE KEY"
        private val OPENSSH_AUTH_MAGIC = "openssh-key-v1\u0000".toByteArray(StandardCharsets.US_ASCII)
        private val KEY_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,64}$")
        private val WHITESPACE_RUN_REGEX = Regex("\\s+")

        // Explicit provider instance; never registered via Security.addProvider/insertProviderAt.
        private val bcProvider: BouncyCastleProvider by lazy(LazyThreadSafetyMode.PUBLICATION) {
            BouncyCastleProvider()
        }

        fun aadForKey(keyId: String): String = "$AAD_PREFIX$keyId"

        fun validateKeyId(keyId: String) {
            require(KEY_ID_REGEX.matches(keyId)) { "Invalid SSH key identifier" }
        }

        fun sanitizeLabel(raw: String): String {
            val cleaned = buildString(raw.length.coerceAtMost(MAX_LABEL_LENGTH * 2)) {
                for (ch in raw) {
                    when {
                        ch.isWhitespace() -> append(' ')
                        isControlOrBidiChar(ch) -> Unit
                        else -> append(ch)
                    }
                }
            }
            return cleaned
                .replace(WHITESPACE_RUN_REGEX, " ")
                .trim()
                .take(MAX_LABEL_LENGTH)
        }

        /**
         * Generates an Ed25519 SSH keypair using an explicit [BouncyCastleProvider] instance.
         */
        fun generateEd25519Pair(
            label: String,
            secureRandom: SecureRandom = SecureRandom()
        ): GeneratedSshKeyPair {
            val generator = KeyPairGenerator.getInstance("Ed25519", bcProvider)
            generator.initialize(EdDSAParameterSpec(EdDSAParameterSpec.Ed25519), secureRandom)
            val keyPair = generator.generateKeyPair()
            return buildGeneratedKeyPair(keyPair, SshKeyAlgorithm.ED25519, label)
        }

        /**
         * Generates an RSA-4096 SSH keypair using an explicit [BouncyCastleProvider] instance.
         */
        fun generateRsa4096Pair(
            label: String,
            secureRandom: SecureRandom = SecureRandom()
        ): GeneratedSshKeyPair {
            val generator = KeyPairGenerator.getInstance("RSA", bcProvider)
            generator.initialize(RSA_KEY_BITS, secureRandom)
            val keyPair = generator.generateKeyPair()
            return buildGeneratedKeyPair(keyPair, SshKeyAlgorithm.RSA_4096, label)
        }

        /**
         * Formats an OpenSSH public key line (`<type> <base64> [label]`).
         */
        fun formatOpenSshPublicKey(
            publicKeyWire: ByteArray,
            algorithm: SshKeyAlgorithm,
            label: String
        ): String {
            require(publicKeyWire.isNotEmpty()) { "Public key wire blob must not be empty" }
            val encoded = Base64.getEncoder().encodeToString(publicKeyWire)
            val safeLabel = sanitizeLabel(label)
            return if (safeLabel.isEmpty()) {
                "${algorithm.openSshType} $encoded"
            } else {
                "${algorithm.openSshType} $encoded $safeLabel"
            }
        }

        /**
         * Computes the canonical OpenSSH SHA-256 fingerprint (`SHA256:<base64-no-padding>`).
         */
        fun computeOpenSshSha256Fingerprint(publicKeyWire: ByteArray): String {
            require(publicKeyWire.isNotEmpty()) { "Public key wire blob must not be empty" }
            val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyWire)
            val encoded = Base64.getEncoder().withoutPadding().encodeToString(digest)
            return "SHA256:$encoded"
        }

        /**
         * Encodes an Ed25519 or RSA private key parameter as OpenSSH PEM armor
         * (`-----BEGIN OPENSSH PRIVATE KEY-----`).
         */
        fun formatPrivateKeyOpenSsh(privateKeyParams: AsymmetricKeyParameter): ByteArray {
            val rawBlob = OpenSSHPrivateKeyUtil.encodePrivateKey(privateKeyParams)
            return try {
                val writer = StringWriter(rawBlob.size * 2)
                PemWriter(writer).use { pemWriter ->
                    pemWriter.writeObject(PemObject(OPENSSH_PRIVATE_KEY_TYPE, rawBlob))
                }
                writer.toString().toByteArray(StandardCharsets.US_ASCII)
            } finally {
                rawBlob.fill(0)
            }
        }

        /**
         * Parses an imported OpenSSH/PEM private key into canonical OpenSSH key material.
         * Never echoes raw key bytes, PEM contents, or passphrases in thrown exceptions.
         */
        fun parseImportedPrivateKey(
            rawBytes: ByteArray,
            label: String,
            passphrase: CharArray? = null
        ): GeneratedSshKeyPair {
            if (rawBytes.isEmpty()) {
                throw SshKeyException("SSH private key input is empty")
            }
            if (rawBytes.size > MAX_KEY_BYTES) {
                throw SshKeyException("SSH private key exceeds maximum size of $MAX_KEY_BYTES bytes")
            }
            val pemObject = readPemObjectSafely(rawBytes)
            val pemContent = pemObject.content ?: throw SshKeyException("SSH private key payload is empty")
            val copyBytes = pemContent.copyOf()
            return try {
                val privateParams = decodePrivateKeyParameters(pemObject, copyBytes, passphrase)
                buildFromPrivateParams(privateParams, label)
            } catch (error: SshKeyException) {
                throw error
            } catch (_: Exception) {
                throw SshKeyException("Invalid or unsupported SSH private key")
            } finally {
                copyBytes.fill(0)
                pemContent.fill(0)
            }
        }

        private fun buildGeneratedKeyPair(
            keyPair: KeyPair,
            algorithm: SshKeyAlgorithm,
            label: String
        ): GeneratedSshKeyPair {
            val pkcs8Bytes = keyPair.private.encoded
                ?: throw SshKeyException("Generated private key is not encodable")
            return try {
                val privateParams = PrivateKeyFactory.createKey(pkcs8Bytes)
                val built = buildFromPrivateParams(privateParams, label)
                if (built.algorithm != algorithm) {
                    built.clear()
                    throw SshKeyException("Generated key algorithm mismatch")
                }
                built
            } catch (error: SshKeyException) {
                throw error
            } catch (_: Exception) {
                throw SshKeyException("Failed to encode generated SSH keypair")
            } finally {
                pkcs8Bytes.fill(0)
            }
        }

        private fun buildFromPrivateParams(
            privateParams: AsymmetricKeyParameter,
            label: String
        ): GeneratedSshKeyPair {
            val (algorithm, publicParams) = when (privateParams) {
                is Ed25519PrivateKeyParameters -> {
                    SshKeyAlgorithm.ED25519 to privateParams.generatePublicKey()
                }
                is RSAPrivateCrtKeyParameters -> {
                    if (privateParams.modulus.bitLength() < MIN_IMPORT_RSA_KEY_BITS) {
                        throw SshKeyException("RSA key size must be at least $MIN_IMPORT_RSA_KEY_BITS bits")
                    }
                    SshKeyAlgorithm.RSA_4096 to RSAKeyParameters(
                        false,
                        privateParams.modulus,
                        privateParams.publicExponent
                    )
                }
                else -> throw SshKeyException("Unsupported SSH key algorithm")
            }
            val publicWire = OpenSSHPublicKeyUtil.encodePublicKey(publicParams)
            val publicLine = formatOpenSshPublicKey(publicWire, algorithm, label)
            val fingerprint = computeOpenSshSha256Fingerprint(publicWire)
            val privateOpenSsh = formatPrivateKeyOpenSsh(privateParams)
            return GeneratedSshKeyPair(
                algorithm = algorithm,
                publicKeyWire = publicWire,
                publicKeyLine = publicLine,
                fingerprintSha256 = fingerprint,
                privateKeyOpenSsh = privateOpenSsh
            )
        }

        private fun readPemObjectSafely(rawBytes: ByteArray): PemObject {
            val pemObject = try {
                InputStreamReader(ByteArrayInputStream(rawBytes), StandardCharsets.US_ASCII).use { reader ->
                    PemReader(reader).use { pemReader ->
                        pemReader.readPemObject()
                    }
                }
            } catch (_: IOException) {
                throw SshKeyException("Invalid SSH private key encoding")
            } catch (_: IllegalArgumentException) {
                throw SshKeyException("Invalid SSH private key encoding")
            }
            return pemObject ?: throw SshKeyException("SSH private key must be PEM or OpenSSH armored")
        }

        private fun decodePrivateKeyParameters(
            pemObject: PemObject,
            content: ByteArray,
            passphrase: CharArray?
        ): AsymmetricKeyParameter {
            return when (pemObject.type) {
                OPENSSH_PRIVATE_KEY_TYPE -> decodeOpenSshPrivateKey(content, passphrase)
                PKCS8_PRIVATE_KEY_TYPE -> PrivateKeyFactory.createKey(content)
                PKCS1_RSA_PRIVATE_KEY_TYPE -> decodePkcs1PrivateKey(pemObject, content, passphrase)
                PKCS8_ENCRYPTED_PRIVATE_KEY_TYPE -> decodeEncryptedPkcs8PrivateKey(content, passphrase)
                else -> throw SshKeyException("Unsupported SSH private key type")
            }
        }

        private fun decodeOpenSshPrivateKey(
            content: ByteArray,
            passphrase: CharArray?
        ): AsymmetricKeyParameter {
            val cipherName = readOpenSshCipherName(content)
            if (cipherName != "none") {
                if (passphrase == null || passphrase.isEmpty()) {
                    throw SshKeyException("Passphrase required for encrypted SSH private key")
                }
                throw SshKeyException("Encrypted OpenSSH private key cipher is not supported for import")
            }
            return OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(content)
        }

        private fun decodePkcs1PrivateKey(
            pemObject: PemObject,
            content: ByteArray,
            passphrase: CharArray?
        ): AsymmetricKeyParameter {
            val isEncrypted = pemObject.headers.any { header ->
                header is PemHeader &&
                    header.name.equals("Proc-Type", ignoreCase = true) &&
                    header.value.contains("ENCRYPTED", ignoreCase = true)
            }
            if (isEncrypted) {
                if (passphrase == null || passphrase.isEmpty()) {
                    throw SshKeyException("Passphrase required for encrypted SSH private key")
                }
                throw SshKeyException("Encrypted PEM private key cipher is not supported for import")
            }
            return OpenSSHPrivateKeyUtil.parsePrivateKeyBlob(content)
        }

        private fun decodeEncryptedPkcs8PrivateKey(
            content: ByteArray,
            passphrase: CharArray?
        ): AsymmetricKeyParameter {
            if (passphrase == null || passphrase.isEmpty()) {
                throw SshKeyException("Passphrase required for encrypted SSH private key")
            }
            val pbeSpec = PBEKeySpec(passphrase)
            var decrypted: ByteArray? = null
            return try {
                val encryptedInfo = EncryptedPrivateKeyInfo(content)
                val keyFactory = SecretKeyFactory.getInstance(encryptedInfo.algName, bcProvider)
                val secretKey = keyFactory.generateSecret(pbeSpec)
                val cipher = Cipher.getInstance(encryptedInfo.algName, bcProvider)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, encryptedInfo.algParameters)
                val pkcs8Bytes = cipher.doFinal(encryptedInfo.encryptedData)
                decrypted = pkcs8Bytes
                PrivateKeyFactory.createKey(pkcs8Bytes)
            } catch (_: Exception) {
                throw SshKeyException("Failed to decrypt SSH private key")
            } finally {
                pbeSpec.clearPassword()
                decrypted?.fill(0)
            }
        }

        private fun readOpenSshCipherName(blob: ByteArray): String {
            if (blob.size < OPENSSH_AUTH_MAGIC.size + 4) {
                throw SshKeyException("Malformed OpenSSH private key")
            }
            for (i in OPENSSH_AUTH_MAGIC.indices) {
                if (blob[i] != OPENSSH_AUTH_MAGIC[i]) {
                    throw SshKeyException("Malformed OpenSSH private key")
                }
            }
            val offset = OPENSSH_AUTH_MAGIC.size
            val length = ((blob[offset].toInt() and 0xFF) shl 24) or
                ((blob[offset + 1].toInt() and 0xFF) shl 16) or
                ((blob[offset + 2].toInt() and 0xFF) shl 8) or
                (blob[offset + 3].toInt() and 0xFF)
            val start = offset + 4
            if (length < 0 || start + length > blob.size) {
                throw SshKeyException("Malformed OpenSSH private key")
            }
            return String(blob, start, length, StandardCharsets.US_ASCII)
        }

        private fun isControlOrBidiChar(ch: Char): Boolean {
            val code = ch.code
            return code < 0x20 ||
                code == 0x7F ||
                code in 0x80..0x9F ||
                code in 0x202A..0x202E ||
                code in 0x2066..0x2069 ||
                code == 0x200E ||
                code == 0x200F
        }
    }
}

private class SharedPrefsSshKeyStorage(context: Context) : SshKeyBlobStorage {
    private val preferences: SharedPreferences =
        context.getSharedPreferences(SshKeyManager.PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadMetadataJson(): String? = preferences.getString(METADATA_KEY, null)

    override fun saveMetadataJson(json: String) {
        preferences.edit {
            putString(METADATA_KEY, json)
        }
    }

    override fun loadEncryptedKey(keyId: String): ByteArray? {
        val encoded = preferences.getString(blobKey(keyId), null) ?: return null
        return try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun saveEncryptedKey(keyId: String, blob: ByteArray) {
        val encoded = Base64.getEncoder().encodeToString(blob)
        preferences.edit {
            putString(blobKey(keyId), encoded)
        }
    }

    override fun deleteEncryptedKey(keyId: String) {
        preferences.edit {
            remove(blobKey(keyId))
        }
    }

    private fun blobKey(keyId: String): String = "$BLOB_KEY_PREFIX$keyId"

    companion object {
        private const val METADATA_KEY = "ssh_keys_metadata_v1"
        private const val BLOB_KEY_PREFIX = "ssh_key_blob_v1_"
    }
}

private class KeystoreSshKeyEncryptor(
    private val keyManager: KeystoreKeyManager
) : SshKeyEncryptor {
    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        return keyManager.encrypt(plaintext, associatedData)
    }

    override fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray {
        return keyManager.decrypt(blob, associatedData)
    }
}
