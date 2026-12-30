package team.pharos.files.remote

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Arrays
import java.util.Base64
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.KeystoreCryptoException
import team.pharos.crypto.KeystoreKeyInvalidatedException
import team.pharos.crypto.KeystoreKeyManager

const val REMOTE_PROFILES_PREFS_NAME = "pharos_remote_profiles"
internal const val REMOTE_SECRET_KEY_ALIAS = "team.pharos.files.remote_secrets"
internal const val SECRET_AAD_PREFIX = "pharos-remote-secret:v1:"
internal const val SECRET_PAYLOAD_VERSION: Byte = 0x01
internal const val SECRET_FIELD_COUNT: Byte = 0x03
internal const val MAX_SECRET_FIELD_BYTES = 16 * 1024
internal const val MAX_SECRET_PAYLOAD_BYTES = 64 * 1024

private const val KEY_PROFILES_JSON = "profiles_json"
private const val SECRET_KEY_PREFIX = "secret_v1_"
private const val HEADER_BYTES = 2
private const val LENGTH_PREFIX_BYTES = 4
private const val NULL_FIELD_MARKER = -1
private const val HEX_DIGITS = "0123456789abcdef"

private const val MSG_KEY_INVALIDATED =
    "Encryption key was invalidated; please re-enter credentials."
private const val MSG_AUTH_FAILED =
    "Stored credentials could not be authenticated; please re-enter credentials."
private const val MSG_DECRYPT_FAILED =
    "Stored credentials could not be decrypted; please re-enter credentials."
private const val MSG_MALFORMED_SECRET =
    "Stored credentials are malformed; please re-enter credentials."
private const val MSG_INVALID_PROFILE_ID = "Invalid profile identifier."
private const val MSG_ENCRYPT_FAILED = "Failed to encrypt credentials."
private const val MSG_PERSIST_FAILED = "Failed to persist remote connection profile."

sealed class RemoteSecretResult {
    class Success(val secret: RemoteSecret) : RemoteSecretResult() {
        override fun toString(): String = "RemoteSecretResult.Success([REDACTED])"
    }

    object NotFound : RemoteSecretResult()

    data class KeyInvalidated(val message: String) : RemoteSecretResult()

    data class CorruptedOrTampered(val message: String) : RemoteSecretResult()
}

sealed class RemoteSaveResult {
    data class Success(val profile: RemoteProfile) : RemoteSaveResult()

    data class KeyInvalidated(val message: String) : RemoteSaveResult()

    data class Error(val message: String) : RemoteSaveResult()
}

internal interface RemoteSecretCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray
    fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray
}

internal interface RemoteKeyValueStore {
    fun getString(key: String): String?
    fun applyBatch(
        puts: Map<String, String> = emptyMap(),
        removes: Set<String> = emptySet(),
        clearAll: Boolean = false
    ): Boolean
}

private class KeystoreRemoteSecretCipher(
    private val keyManager: KeystoreKeyManager
) : RemoteSecretCipher {
    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        return keyManager.encrypt(plaintext, associatedData)
    }

    override fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray {
        return keyManager.decrypt(blob, associatedData)
    }
}

private class SharedPrefsKeyValueStore(
    private val preferences: SharedPreferences
) : RemoteKeyValueStore {
    override fun getString(key: String): String? = preferences.getString(key, null)

    // Synchronous commit() is required for durable encrypted credential persistence and
    // explicit failure detection via its Boolean result (KTX edit(commit = true) discards it).
    @SuppressLint("ApplySharedPref")
    override fun applyBatch(
        puts: Map<String, String>,
        removes: Set<String>,
        clearAll: Boolean
    ): Boolean {
        val editor = preferences.edit()
        if (clearAll) {
            editor.clear()
        }
        for (key in removes) {
            editor.remove(key)
        }
        for ((key, value) in puts) {
            editor.putString(key, value)
        }
        return editor.commit()
    }
}

/**
 * Encrypted remote connection profile and credential store for standard builds.
 *
 * Non-secret [RemoteProfile] metadata is stored as JSON in private [SharedPreferences].
 * Per-profile [RemoteSecret] credentials are encrypted with an Android Keystore AES-256-GCM
 * key and bound to `"pharos-remote-secret:v1:<profileId>"` as associated authenticated data.
 */
class RemoteConnectionStore internal constructor(
    private val storage: RemoteKeyValueStore,
    private val cipher: RemoteSecretCipher
) {
    private val lock = Any()

    constructor(
        context: Context,
        keyManager: KeystoreKeyManager = KeystoreKeyManager(keyAlias = REMOTE_SECRET_KEY_ALIAS)
    ) : this(
        storage = SharedPrefsKeyValueStore(
            (context.applicationContext ?: context).getSharedPreferences(
                REMOTE_PROFILES_PREFS_NAME,
                Context.MODE_PRIVATE
            )
        ),
        cipher = KeystoreRemoteSecretCipher(keyManager)
    )

    fun listProfiles(): List<RemoteProfile> = synchronized(lock) {
        readProfilesLocked()
    }

    fun saveProfile(
        profile: RemoteProfile,
        secret: RemoteSecret? = null,
        clearStoredSecret: Boolean = false
    ): RemoteSaveResult {
        val validated = try {
            validateProfile(profile)
        } catch (error: IllegalArgumentException) {
            return RemoteSaveResult.Error(error.message ?: "Invalid remote profile.")
        }

        val puts = LinkedHashMap<String, String>(2)
        val removes = LinkedHashSet<String>(1)
        if (secret != null) {
            val encodedSecret = try {
                encryptSecretForProfile(validated.id, secret)
            } catch (_: KeystoreKeyInvalidatedException) {
                return RemoteSaveResult.KeyInvalidated(MSG_KEY_INVALIDATED)
            } catch (_: KeystoreCryptoException) {
                return RemoteSaveResult.Error(MSG_ENCRYPT_FAILED)
            } catch (error: IllegalArgumentException) {
                return RemoteSaveResult.Error(error.message ?: "Invalid credentials payload.")
            }
            puts[secretStorageKey(validated.id)] = encodedSecret
        } else if (clearStoredSecret) {
            removes.add(secretStorageKey(validated.id))
        }

        return synchronized(lock) {
            val current = readProfilesLocked()
            val index = current.indexOfFirst { it.id == validated.id }
            val updated = if (index >= 0) {
                current.toMutableList().apply { set(index, validated) }
            } else {
                if (current.size >= RemoteJsonCodec.MAX_PROFILES) {
                    return@synchronized RemoteSaveResult.Error(
                        "Profile limit (${RemoteJsonCodec.MAX_PROFILES}) reached."
                    )
                }
                current + validated
            }

            val encodedProfiles = try {
                RemoteJsonCodec.encodeProfiles(updated)
            } catch (error: IllegalArgumentException) {
                return@synchronized RemoteSaveResult.Error(
                    error.message ?: "Failed to encode remote profiles."
                )
            }
            puts[KEY_PROFILES_JSON] = encodedProfiles

            if (!storage.applyBatch(puts = puts, removes = removes)) {
                return@synchronized RemoteSaveResult.Error(MSG_PERSIST_FAILED)
            }
            RemoteSaveResult.Success(validated)
        }
    }

    fun getSecret(profileId: String): RemoteSecretResult {
        if (!isValidProfileId(profileId)) {
            return RemoteSecretResult.CorruptedOrTampered(MSG_INVALID_PROFILE_ID)
        }
        val encoded = synchronized(lock) {
            storage.getString(secretStorageKey(profileId))
        } ?: return RemoteSecretResult.NotFound

        val blob = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return RemoteSecretResult.CorruptedOrTampered(MSG_MALFORMED_SECRET)
        }

        val aad = buildSecretAad(profileId)
        var plaintext = ByteArray(0)
        return try {
            plaintext = cipher.decrypt(blob, aad)
            val secret = decodeSecretPayload(plaintext)
            RemoteSecretResult.Success(secret)
        } catch (_: KeystoreKeyInvalidatedException) {
            RemoteSecretResult.KeyInvalidated(MSG_KEY_INVALIDATED)
        } catch (_: DecryptionAuthException) {
            RemoteSecretResult.CorruptedOrTampered(MSG_AUTH_FAILED)
        } catch (_: KeystoreCryptoException) {
            RemoteSecretResult.CorruptedOrTampered(MSG_DECRYPT_FAILED)
        } catch (_: IllegalArgumentException) {
            RemoteSecretResult.CorruptedOrTampered(MSG_MALFORMED_SECRET)
        } finally {
            plaintext.fill(0)
            aad.fill(0)
        }
    }

    fun deleteProfile(profileId: String) {
        synchronized(lock) {
            val current = readProfilesLocked()
            val remaining = current.filterNot { it.id == profileId }
            val puts = if (remaining.size != current.size) {
                mapOf(KEY_PROFILES_JSON to RemoteJsonCodec.encodeProfiles(remaining))
            } else {
                emptyMap()
            }
            val removes = if (isValidProfileId(profileId)) {
                setOf(secretStorageKey(profileId))
            } else {
                emptySet()
            }
            if (puts.isNotEmpty() || removes.isNotEmpty()) {
                storage.applyBatch(puts = puts, removes = removes)
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            storage.applyBatch(clearAll = true)
        }
    }

    private fun readProfilesLocked(): List<RemoteProfile> {
        val raw = storage.getString(KEY_PROFILES_JSON)
        if (raw.isNullOrBlank()) {
            return emptyList()
        }
        return try {
            RemoteJsonCodec.decodeProfiles(raw)
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun encryptSecretForProfile(profileId: String, secret: RemoteSecret): String {
        val payload = encodeSecretPayload(secret)
        val aad = buildSecretAad(profileId)
        var ciphertext = ByteArray(0)
        return try {
            ciphertext = cipher.encrypt(payload, aad)
            Base64.getEncoder().encodeToString(ciphertext)
        } finally {
            payload.fill(0)
            aad.fill(0)
            ciphertext.fill(0)
        }
    }

    override fun toString(): String = "RemoteConnectionStore(prefs=$REMOTE_PROFILES_PREFS_NAME)"
}

internal fun buildSecretAad(profileId: String): ByteArray {
    require(isValidProfileId(profileId)) { MSG_INVALID_PROFILE_ID }
    return "$SECRET_AAD_PREFIX$profileId".toByteArray(Charsets.UTF_8)
}

internal fun secretStorageKey(profileId: String): String {
    require(isValidProfileId(profileId)) { MSG_INVALID_PROFILE_ID }
    val digest = MessageDigest.getInstance("SHA-256")
    val idBytes = profileId.toByteArray(Charsets.UTF_8)
    val hash = try {
        digest.digest(idBytes)
    } finally {
        idBytes.fill(0)
    }
    val hex = CharArray(hash.size * 2)
    for (i in hash.indices) {
        val value = hash[i].toInt() and 0xFF
        hex[i * 2] = HEX_DIGITS[value ushr 4]
        hex[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
    }
    return "$SECRET_KEY_PREFIX${String(hex)}"
}

/**
 * Encodes [secret] into a versioned, bounded, length-prefixed binary payload:
 * `version(1B) || fieldCount(1B) || [len(4B BE) || utf8Bytes]*3`.
 *
 * Length `-1` denotes `null`. Intermediate UTF-8 buffers are zeroized in `finally`.
 * Caller remains responsible for wiping [secret] when no longer needed.
 */
internal fun encodeSecretPayload(secret: RemoteSecret): ByteArray {
    var passwordBytes: ByteArray? = null
    var tokenBytes: ByteArray? = null
    var passphraseBytes: ByteArray? = null
    try {
        passwordBytes = secret.password?.let(::encodeCharsToUtf8)
        tokenBytes = secret.token?.let(::encodeCharsToUtf8)
        passphraseBytes = secret.passphrase?.let(::encodeCharsToUtf8)

        val totalSize = HEADER_BYTES.toLong() +
            (SECRET_FIELD_COUNT.toLong() * LENGTH_PREFIX_BYTES.toLong()) +
            (passwordBytes?.size ?: 0).toLong() +
            (tokenBytes?.size ?: 0).toLong() +
            (passphraseBytes?.size ?: 0).toLong()

        require(totalSize <= MAX_SECRET_PAYLOAD_BYTES.toLong()) {
            "Secret payload exceeds max size of $MAX_SECRET_PAYLOAD_BYTES bytes."
        }

        val output = ByteArray(totalSize.toInt())
        try {
            val buffer = ByteBuffer.wrap(output)
            buffer.put(SECRET_PAYLOAD_VERSION)
            buffer.put(SECRET_FIELD_COUNT)
            writeLengthPrefixedField(buffer, passwordBytes)
            writeLengthPrefixedField(buffer, tokenBytes)
            writeLengthPrefixedField(buffer, passphraseBytes)
            return output
        } catch (error: Throwable) {
            output.fill(0)
            throw error
        }
    } finally {
        passwordBytes?.fill(0)
        tokenBytes?.fill(0)
        passphraseBytes?.fill(0)
    }
}

/**
 * Decodes a payload produced by [encodeSecretPayload], enforcing exact version,
 * field count, per-field and total byte bounds, strict UTF-8 decoding, and zero trailing bytes.
 *
 * Any partially decoded [CharArray] fields are zeroized if decoding fails.
 */
internal fun decodeSecretPayload(payload: ByteArray): RemoteSecret {
    val minBytes = HEADER_BYTES + (SECRET_FIELD_COUNT.toInt() * LENGTH_PREFIX_BYTES)
    require(payload.size in minBytes..MAX_SECRET_PAYLOAD_BYTES) {
        "Secret payload size is out of bounds."
    }
    require(payload[0] == SECRET_PAYLOAD_VERSION) {
        "Unsupported secret payload version."
    }
    require(payload[1] == SECRET_FIELD_COUNT) {
        "Unexpected secret payload field count."
    }

    val buffer = ByteBuffer.wrap(payload)
    buffer.position(HEADER_BYTES)

    var password: CharArray? = null
    var token: CharArray? = null
    var passphrase: CharArray? = null
    try {
        password = readLengthPrefixedField(buffer, payload)
        token = readLengthPrefixedField(buffer, payload)
        passphrase = readLengthPrefixedField(buffer, payload)
        require(!buffer.hasRemaining()) { "Secret payload contains trailing bytes." }
        return RemoteSecret(
            password = password,
            token = token,
            passphrase = passphrase
        )
    } catch (error: Throwable) {
        password?.let { Arrays.fill(it, '\u0000') }
        token?.let { Arrays.fill(it, '\u0000') }
        passphrase?.let { Arrays.fill(it, '\u0000') }
        throw error
    }
}

private fun isValidProfileId(profileId: String): Boolean {
    if (profileId.isEmpty() || profileId.length > MAX_ID_LENGTH) {
        return false
    }
    for (ch in profileId) {
        if (ch.code < 0x20 || ch.code == 0x7F || ch.isWhitespace()) {
            return false
        }
    }
    return true
}

private fun encodeCharsToUtf8(chars: CharArray): ByteArray {
    require(chars.size <= MAX_SECRET_FIELD_BYTES) {
        "Secret field exceeds max size of $MAX_SECRET_FIELD_BYTES bytes."
    }
    if (chars.isEmpty()) {
        return ByteArray(0)
    }

    val maxCapacity = (chars.size.toLong() * 3L)
        .coerceAtMost(MAX_SECRET_FIELD_BYTES.toLong())
        .toInt()
    val scratch = ByteArray(maxCapacity)
    val inBuf = CharBuffer.wrap(chars)
    val outBuf = ByteBuffer.wrap(scratch)
    val encoder = Charsets.UTF_8.newEncoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    return try {
        val encodeResult = encoder.encode(inBuf, outBuf, true)
        if (encodeResult.isOverflow) {
            throw IllegalArgumentException(
                "Secret field exceeds max size of $MAX_SECRET_FIELD_BYTES bytes."
            )
        }
        if (encodeResult.isError) {
            throw IllegalArgumentException("Secret field contains invalid characters.")
        }
        val flushResult = encoder.flush(outBuf)
        if (flushResult.isOverflow) {
            throw IllegalArgumentException(
                "Secret field exceeds max size of $MAX_SECRET_FIELD_BYTES bytes."
            )
        }
        if (flushResult.isError) {
            throw IllegalArgumentException("Secret field contains invalid characters.")
        }
        scratch.copyOfRange(0, outBuf.position())
    } finally {
        scratch.fill(0)
    }
}

private fun writeLengthPrefixedField(buffer: ByteBuffer, value: ByteArray?) {
    if (value == null) {
        buffer.putInt(NULL_FIELD_MARKER)
        return
    }
    buffer.putInt(value.size)
    buffer.put(value)
}

private fun readLengthPrefixedField(buffer: ByteBuffer, rawPayload: ByteArray): CharArray? {
    require(buffer.remaining() >= LENGTH_PREFIX_BYTES) {
        "Secret payload is truncated."
    }
    val length = buffer.int
    if (length == NULL_FIELD_MARKER) {
        return null
    }
    require(length in 0..MAX_SECRET_FIELD_BYTES) {
        "Secret field length is out of bounds."
    }
    require(buffer.remaining() >= length) {
        "Secret field is truncated."
    }
    val start = buffer.position()
    val decoded = decodeUtf8ToChars(rawPayload, start, length)
    buffer.position(start + length)
    return decoded
}

private fun decodeUtf8ToChars(bytes: ByteArray, offset: Int, length: Int): CharArray {
    if (length == 0) {
        return CharArray(0)
    }
    val inBuf = ByteBuffer.wrap(bytes, offset, length)
    val scratch = CharArray(length)
    val outBuf = CharBuffer.wrap(scratch)
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    return try {
        val decodeResult = decoder.decode(inBuf, outBuf, true)
        if (decodeResult.isError || decodeResult.isOverflow) {
            throw IllegalArgumentException("Secret payload contains invalid UTF-8.")
        }
        val flushResult = decoder.flush(outBuf)
        if (flushResult.isError || flushResult.isOverflow) {
            throw IllegalArgumentException("Secret payload contains invalid UTF-8.")
        }
        scratch.copyOfRange(0, outBuf.position())
    } finally {
        Arrays.fill(scratch, '\u0000')
    }
}
