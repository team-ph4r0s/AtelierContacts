package team.pharos.files.remote

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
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
        storage = SharedPrefsSshKeyStorage(context.applicationContext ?: context),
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
        var aad: ByteArray? = null
        return try {
            val keyId = generateKeyId()
            val keyAad = aadForKey(keyId).toByteArray(StandardCharsets.UTF_8)
            aad = keyAad
            val safeLabel = sanitizeLabel(label).ifEmpty { DEFAULT_KEY_LABEL }
            val metadata = SshKeyMetadata(
                id = keyId,
                label = safeLabel,
                algorithm = generated.algorithm.openSshType,
                fingerprintSha256 = generated.fingerprintSha256,
                publicKeyOpenSsh = generated.publicKeyLine,
                createdAtMillis = clockMillis().coerceAtLeast(0L)
            )
            val encrypted = encryptor.encrypt(generated.privateKeyOpenSsh, keyAad)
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
            aad?.fill(0)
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
        const val MAX_PKCS8_KDF_ITERATIONS: Int = 2_000_000
        const val MAX_PKCS8_ALG_NAME_LENGTH: Int = 128
        const val MAX_SCRYPT_COST_N: Int = 1 shl 17
        const val MAX_SCRYPT_BLOCK_SIZE_R: Int = 16
        const val MAX_SCRYPT_PARALLELIZATION_P: Int = 8
        const val MAX_SCRYPT_MEMORY_BYTES: Long = 64L * 1024L * 1024L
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
        private const val OID_PBES2 = "1.2.840.113549.1.5.13"
        private const val OID_PBKDF2 = "1.2.840.113549.1.5.12"
        private const val OID_SCRYPT = "1.3.6.1.4.1.11591.4.11"
        private val ALLOWED_PKCS8_ALG_NAMES = setOf("PBES2", OID_PBES2)
        private val ALLOWED_PBES2_CIPHER_OIDS = setOf(
            "2.16.840.1.101.3.4.1.2",  // aes128-CBC
            "2.16.840.1.101.3.4.1.22", // aes192-CBC
            "2.16.840.1.101.3.4.1.42", // aes256-CBC
            "2.16.840.1.101.3.4.1.6",  // aes128-GCM
            "2.16.840.1.101.3.4.1.26", // aes192-GCM
            "2.16.840.1.101.3.4.1.46", // aes256-GCM
            "1.2.840.113549.3.7"       // des-EDE3-CBC
        )
        private val MAX_KDF_ITERATIONS_BIG = BigInteger.valueOf(MAX_PKCS8_KDF_ITERATIONS.toLong())
        private val MAX_KEY_LENGTH_BIG = BigInteger.valueOf(64L)
        private val MAX_SCRYPT_N_BIG = BigInteger.valueOf(MAX_SCRYPT_COST_N.toLong())
        private val MAX_SCRYPT_R_BIG = BigInteger.valueOf(MAX_SCRYPT_BLOCK_SIZE_R.toLong())
        private val MAX_SCRYPT_P_BIG = BigInteger.valueOf(MAX_SCRYPT_PARALLELIZATION_P.toLong())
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
         * Encodes an Ed25519 or RSA private key parameter as OpenSSH PEM armor.
         */
        fun formatPrivateKeyOpenSsh(privateKeyParams: AsymmetricKeyParameter): ByteArray {
            val rawBlob = OpenSSHPrivateKeyUtil.encodePrivateKey(privateKeyParams)
            val bufferOut = ZeroingByteArrayOutputStream(rawBlob.size * 2)
            return try {
                OutputStreamWriter(bufferOut, StandardCharsets.US_ASCII).use { writer ->
                    PemWriter(writer).use { pemWriter ->
                        pemWriter.writeObject(PemObject(OPENSSH_PRIVATE_KEY_TYPE, rawBlob))
                    }
                }
                bufferOut.toByteArrayAndZero()
            } finally {
                bufferOut.zero()
                rawBlob.fill(0)
            }
        }

        private class ZeroingByteArrayOutputStream(initialCapacity: Int) :
            ByteArrayOutputStream(initialCapacity) {
            fun toByteArrayAndZero(): ByteArray {
                val copy = Arrays.copyOf(buf, count)
                Arrays.fill(buf, 0.toByte())
                count = 0
                return copy
            }

            fun zero() {
                Arrays.fill(buf, 0.toByte())
                count = 0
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
            if (content.isEmpty() || content[0] != 0x30.toByte()) {
                throw SshKeyException("Malformed PKCS#1 RSA private key")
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
            validateEncryptedPkcs8Der(content)
            val pbeSpec = PBEKeySpec(passphrase)
            var decrypted: ByteArray? = null
            return try {
                val encryptedInfo = EncryptedPrivateKeyInfo(content)
                val algName = encryptedInfo.algName
                if (algName.isNullOrEmpty() ||
                    algName.length > MAX_PKCS8_ALG_NAME_LENGTH ||
                    algName !in ALLOWED_PKCS8_ALG_NAMES
                ) {
                    throw SshKeyException("Unsupported encrypted PKCS#8 algorithm")
                }
                val keyFactory = SecretKeyFactory.getInstance(algName, bcProvider)
                val secretKey = keyFactory.generateSecret(pbeSpec)
                val cipher = Cipher.getInstance(algName, bcProvider)
                cipher.init(Cipher.DECRYPT_MODE, secretKey, encryptedInfo.algParameters)
                val pkcs8Bytes = cipher.doFinal(encryptedInfo.encryptedData)
                decrypted = pkcs8Bytes
                PrivateKeyFactory.createKey(pkcs8Bytes)
            } catch (error: SshKeyException) {
                throw error
            } catch (_: Exception) {
                throw SshKeyException("Failed to decrypt SSH private key")
            } finally {
                pbeSpec.clearPassword()
                decrypted?.fill(0)
            }
        }

        /**
         * Parses DER-encoded PKCS#8 `EncryptedPrivateKeyInfo` and enforces algorithm allowlists
         * plus KDF cost bounds before delegating to BouncyCastle key derivation.
         */
        internal fun validateEncryptedPkcs8Der(der: ByteArray) {
            val root = readDerTlv(der, 0, der.size, expectedTag = 0x30)
            if (root.nextOffset != der.size) {
                throw SshKeyException("Malformed encrypted PKCS#8 private key")
            }
            val algId = readDerTlv(der, root.contentStart, root.contentEnd, expectedTag = 0x30)
            val encData = readDerTlv(der, algId.nextOffset, root.contentEnd, expectedTag = 0x04)
            if (encData.nextOffset != root.contentEnd) {
                throw SshKeyException("Malformed encrypted PKCS#8 private key")
            }

            val outerOidTlv = readDerTlv(der, algId.contentStart, algId.contentEnd, expectedTag = 0x06)
            val outerOid = decodeDerOid(der, outerOidTlv.contentStart, outerOidTlv.contentEnd)
            if (outerOid.length > MAX_PKCS8_ALG_NAME_LENGTH || outerOid != OID_PBES2) {
                throw SshKeyException("Unsupported encrypted PKCS#8 algorithm")
            }

            val pbes2 = readDerTlv(der, outerOidTlv.nextOffset, algId.contentEnd, expectedTag = 0x30)
            if (pbes2.nextOffset != algId.contentEnd) {
                throw SshKeyException("Malformed PBES2 parameters")
            }
            val kdfAlgId = readDerTlv(der, pbes2.contentStart, pbes2.contentEnd, expectedTag = 0x30)
            val cipherAlgId = readDerTlv(der, kdfAlgId.nextOffset, pbes2.contentEnd, expectedTag = 0x30)
            if (cipherAlgId.nextOffset != pbes2.contentEnd) {
                throw SshKeyException("Malformed PBES2 parameters")
            }

            val kdfOidTlv = readDerTlv(der, kdfAlgId.contentStart, kdfAlgId.contentEnd, expectedTag = 0x06)
            val kdfOid = decodeDerOid(der, kdfOidTlv.contentStart, kdfOidTlv.contentEnd)
            val kdfParams = readDerTlv(der, kdfOidTlv.nextOffset, kdfAlgId.contentEnd, expectedTag = 0x30)
            if (kdfParams.nextOffset != kdfAlgId.contentEnd) {
                throw SshKeyException("Malformed PBES2 KDF parameters")
            }
            when (kdfOid) {
                OID_PBKDF2 -> validatePbkdf2Params(der, kdfParams.contentStart, kdfParams.contentEnd)
                OID_SCRYPT -> validateScryptParams(der, kdfParams.contentStart, kdfParams.contentEnd)
                else -> throw SshKeyException("Unsupported encrypted PKCS#8 KDF algorithm")
            }

            val cipherOidTlv = readDerTlv(der, cipherAlgId.contentStart, cipherAlgId.contentEnd, expectedTag = 0x06)
            val cipherOid = decodeDerOid(der, cipherOidTlv.contentStart, cipherOidTlv.contentEnd)
            if (cipherOid !in ALLOWED_PBES2_CIPHER_OIDS) {
                throw SshKeyException("Unsupported encrypted PKCS#8 cipher algorithm")
            }
        }

        private fun validatePbkdf2Params(der: ByteArray, start: Int, end: Int) {
            val saltTlv = readDerTlv(der, start, end, expectedTag = 0x04)
            val iterTlv = readDerTlv(der, saltTlv.nextOffset, end, expectedTag = 0x02)
            val iterations = decodePositiveDerInteger(der, iterTlv.contentStart, iterTlv.contentEnd)
            if (iterations > MAX_KDF_ITERATIONS_BIG) {
                throw SshKeyException("PKCS#8 PBKDF2 iteration count exceeds safe limit")
            }
            var offset = iterTlv.nextOffset
            if (offset < end && (der[offset].toInt() and 0xFF) == 0x02) {
                val keyLenTlv = readDerTlv(der, offset, end, expectedTag = 0x02)
                val keyLen = decodePositiveDerInteger(der, keyLenTlv.contentStart, keyLenTlv.contentEnd)
                if (keyLen > MAX_KEY_LENGTH_BIG) {
                    throw SshKeyException("PKCS#8 PBKDF2 key length exceeds safe limit")
                }
                offset = keyLenTlv.nextOffset
            }
            if (offset < end) {
                val prfTlv = readDerTlv(der, offset, end, expectedTag = 0x30)
                val prfOidTlv = readDerTlv(der, prfTlv.contentStart, prfTlv.contentEnd, expectedTag = 0x06)
                val prfOid = decodeDerOid(der, prfOidTlv.contentStart, prfOidTlv.contentEnd)
                if (prfOid.length > MAX_PKCS8_ALG_NAME_LENGTH) {
                    throw SshKeyException("Invalid PKCS#8 PRF identifier")
                }
                if (prfTlv.nextOffset != end) {
                    throw SshKeyException("Malformed PBKDF2 parameters")
                }
            }
        }

        private fun validateScryptParams(der: ByteArray, start: Int, end: Int) {
            val saltTlv = readDerTlv(der, start, end, expectedTag = 0x04)
            val nTlv = readDerTlv(der, saltTlv.nextOffset, end, expectedTag = 0x02)
            val rTlv = readDerTlv(der, nTlv.nextOffset, end, expectedTag = 0x02)
            val pTlv = readDerTlv(der, rTlv.nextOffset, end, expectedTag = 0x02)

            val costN = decodePositiveDerInteger(der, nTlv.contentStart, nTlv.contentEnd)
            val blockR = decodePositiveDerInteger(der, rTlv.contentStart, rTlv.contentEnd)
            val parallelP = decodePositiveDerInteger(der, pTlv.contentStart, pTlv.contentEnd)
            if (costN > MAX_SCRYPT_N_BIG || blockR > MAX_SCRYPT_R_BIG || parallelP > MAX_SCRYPT_P_BIG) {
                throw SshKeyException("PKCS#8 scrypt parameters exceed safe limit")
            }
            val nLong = costN.toLong()
            val rLong = blockR.toLong()
            if (nLong < 2L || (nLong and (nLong - 1L)) != 0L) {
                throw SshKeyException("Invalid PKCS#8 scrypt cost parameter")
            }
            val estimatedMemBytes = 128L * rLong * nLong
            if (estimatedMemBytes > MAX_SCRYPT_MEMORY_BYTES) {
                throw SshKeyException("PKCS#8 scrypt memory cost exceeds safe limit")
            }
            if (pTlv.nextOffset < end) {
                val keyLenTlv = readDerTlv(der, pTlv.nextOffset, end, expectedTag = 0x02)
                val keyLen = decodePositiveDerInteger(der, keyLenTlv.contentStart, keyLenTlv.contentEnd)
                if (keyLen > MAX_KEY_LENGTH_BIG || keyLenTlv.nextOffset != end) {
                    throw SshKeyException("PKCS#8 scrypt key length exceeds safe limit")
                }
            }
        }

        private class DerTlv(
            val contentStart: Int,
            val contentEnd: Int,
            val nextOffset: Int
        )

        private fun readDerTlv(data: ByteArray, start: Int, limit: Int, expectedTag: Int): DerTlv {
            if (start < 0 || start >= limit || limit > data.size) {
                throw SshKeyException("Malformed encrypted PKCS#8 ASN.1 structure")
            }
            val tag = data[start].toInt() and 0xFF
            if (tag != expectedTag) {
                throw SshKeyException("Unexpected encrypted PKCS#8 ASN.1 tag")
            }
            var offset = start + 1
            if (offset >= limit) {
                throw SshKeyException("Truncated encrypted PKCS#8 ASN.1 length")
            }
            val firstLen = data[offset].toInt() and 0xFF
            offset += 1
            val length: Int = if (firstLen and 0x80 == 0) {
                firstLen
            } else {
                val numLenBytes = firstLen and 0x7F
                if (numLenBytes == 0 || numLenBytes > 4 || numLenBytes > limit - offset) {
                    throw SshKeyException("Unsupported encrypted PKCS#8 ASN.1 length")
                }
                var acc = 0
                for (i in 0 until numLenBytes) {
                    acc = (acc shl 8) or (data[offset + i].toInt() and 0xFF)
                }
                offset += numLenBytes
                if (acc < 0) {
                    throw SshKeyException("Overflowing encrypted PKCS#8 ASN.1 length")
                }
                acc
            }
            if (length > limit - offset) {
                throw SshKeyException("Truncated encrypted PKCS#8 ASN.1 value")
            }
            return DerTlv(
                contentStart = offset,
                contentEnd = offset + length,
                nextOffset = offset + length
            )
        }

        private fun decodeDerOid(data: ByteArray, start: Int, end: Int): String {
            if (start >= end || end - start > MAX_PKCS8_ALG_NAME_LENGTH) {
                throw SshKeyException("Invalid encrypted PKCS#8 OID")
            }
            val first = data[start].toInt() and 0xFF
            val sb = StringBuilder()
            val firstArc = when {
                first < 40 -> 0
                first < 80 -> 1
                else -> 2
            }
            val secondArc = if (firstArc == 2) first - 80 else first - firstArc * 40
            sb.append(firstArc).append('.').append(secondArc)
            var index = start + 1
            while (index < end) {
                var value = BigInteger.ZERO
                var continued = true
                var arcBytes = 0
                while (continued) {
                    if (index >= end || arcBytes > 16) {
                        throw SshKeyException("Malformed encrypted PKCS#8 OID")
                    }
                    val b = data[index].toInt() and 0xFF
                    index += 1
                    arcBytes += 1
                    value = value.shiftLeft(7).or(BigInteger.valueOf((b and 0x7F).toLong()))
                    continued = (b and 0x80) != 0
                }
                sb.append('.').append(value)
                if (sb.length > MAX_PKCS8_ALG_NAME_LENGTH) {
                    throw SshKeyException("Encrypted PKCS#8 OID exceeds safe length")
                }
            }
            return sb.toString()
        }

        private fun decodePositiveDerInteger(data: ByteArray, start: Int, end: Int): BigInteger {
            if (start >= end || end - start > 16) {
                throw SshKeyException("Invalid encrypted PKCS#8 integer parameter")
            }
            val value = BigInteger(data.copyOfRange(start, end))
            if (value <= BigInteger.ZERO) {
                throw SshKeyException("Encrypted PKCS#8 KDF parameter must be positive")
            }
            return value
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
            if (length < 0 || length > blob.size - start) {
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

    // Synchronous commit() is required for durable SSH key metadata/blob persistence and
    // fail-closed error propagation via its Boolean result (KTX edit(commit = true) discards it).
    @SuppressLint("ApplySharedPref")
    override fun saveMetadataJson(json: String) {
        val committed = preferences.edit()
            .putString(METADATA_KEY, json)
            .commit()
        if (!committed) {
            throw SshKeyException("Failed to persist SSH key metadata")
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

    @SuppressLint("ApplySharedPref")
    override fun saveEncryptedKey(keyId: String, blob: ByteArray) {
        val encoded = Base64.getEncoder().encodeToString(blob)
        val committed = preferences.edit()
            .putString(blobKey(keyId), encoded)
            .commit()
        if (!committed) {
            throw SshKeyException("Failed to persist SSH key material")
        }
    }

    @SuppressLint("ApplySharedPref")
    override fun deleteEncryptedKey(keyId: String) {
        val committed = preferences.edit()
            .remove(blobKey(keyId))
            .commit()
        if (!committed) {
            throw SshKeyException("Failed to delete SSH key material")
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
