package team.pharos.files.remote

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Minimal string key-value persistence delegate so [TofuHostKeyStore] can run
 * with Android [SharedPreferences] in production and an in-memory map in JVM tests.
 */
interface StringKeyValueBackend {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

/**
 * Private [SharedPreferences]-backed [StringKeyValueBackend] for Android runtime.
 */
class SharedPrefsBackend(
    context: Context,
    prefsName: String = TofuHostKeyStore.DEFAULT_PREFS_NAME
) : StringKeyValueBackend {
    private val preferences: SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putString(key: String, value: String) {
        preferences.edit {
            putString(key, value)
        }
    }

    override fun remove(key: String) {
        preferences.edit {
            remove(key)
        }
    }
}

/**
 * Thread-safe in-memory [StringKeyValueBackend] for pure-JVM unit tests.
 */
class InMemoryBackend : StringKeyValueBackend {
    private val storage = ConcurrentHashMap<String, String>()

    override fun getString(key: String): String? = storage[key]

    override fun putString(key: String, value: String) {
        storage[key] = value
    }

    override fun remove(key: String) {
        storage.remove(key)
    }
}

/**
 * Strict Trust-On-First-Use (TOFU) host key store using SHA-256 fingerprints.
 *
 * Keys are pinned explicitly per normalized `host:port` pair and persisted via
 * [RemoteJsonCodec]. Any mismatch in fingerprint or algorithm triggers a hard
 * [HostKeyVerificationResult.Mismatch] result and is never auto-accepted or
 * silently overwritten.
 */
class TofuHostKeyStore(
    private val backend: StringKeyValueBackend
) {
    private val lock = Any()

    fun verify(
        host: String,
        port: Int,
        algorithm: String,
        rawPublicKeyBytes: ByteArray
    ): HostKeyVerificationResult {
        val fingerprint = computeSha256Fingerprint(rawPublicKeyBytes)
        return verifyFingerprint(host, port, algorithm, fingerprint)
    }

    fun verifyFingerprint(
        host: String,
        port: Int,
        algorithm: String,
        sha256Fingerprint: String
    ): HostKeyVerificationResult {
        val target = normalizeTarget(host, port)
        val cleanAlgorithm = validateAlgorithm(algorithm)
        val cleanFingerprint = validateFingerprint(sha256Fingerprint)

        synchronized(lock) {
            val existing = loadMapLocked()[target.hostKeyId]
                ?: return HostKeyVerificationResult.Unknown(
                    host = target.host,
                    port = target.port,
                    algorithm = cleanAlgorithm,
                    fingerprintSha256 = cleanFingerprint
                )

            val fingerprintMatches = constantTimeEquals(existing.fingerprintSha256, cleanFingerprint)
            val algorithmMatches = constantTimeEquals(existing.algorithm, cleanAlgorithm)
            return if (fingerprintMatches && algorithmMatches) {
                HostKeyVerificationResult.Trusted
            } else {
                HostKeyVerificationResult.Mismatch(
                    host = target.host,
                    port = target.port,
                    algorithm = cleanAlgorithm,
                    expectedFingerprint = existing.fingerprintSha256,
                    actualFingerprint = cleanFingerprint
                )
            }
        }
    }

    fun pin(
        host: String,
        port: Int,
        algorithm: String,
        fingerprintSha256: String,
        nowMillis: Long = System.currentTimeMillis()
    ): TofuHostKeyEntry {
        val entry = buildValidatedEntry(host, port, algorithm, fingerprintSha256, nowMillis)

        synchronized(lock) {
            val entries = loadMapLocked()
            val existing = entries[entry.hostKeyId]
            if (existing != null) {
                val matchesExisting =
                    constantTimeEquals(existing.algorithm, entry.algorithm) &&
                        constantTimeEquals(existing.fingerprintSha256, entry.fingerprintSha256)
                if (matchesExisting) {
                    return existing
                }
                throw IllegalStateException(
                    "Refusing to overwrite pinned host key for ${entry.hostKeyId}; " +
                        "use replacePin after explicit user confirmation"
                )
            }
            val updated = entries + (entry.hostKeyId to entry)
            saveMapLocked(updated)
            return entry
        }
    }

    fun replacePin(
        host: String,
        port: Int,
        algorithm: String,
        newFingerprintSha256: String,
        nowMillis: Long = System.currentTimeMillis()
    ): TofuHostKeyEntry {
        val entry = buildValidatedEntry(host, port, algorithm, newFingerprintSha256, nowMillis)

        synchronized(lock) {
            val updated = loadMapLocked() + (entry.hostKeyId to entry)
            saveMapLocked(updated)
            return entry
        }
    }

    fun remove(host: String, port: Int): Boolean {
        val target = normalizeTarget(host, port)

        synchronized(lock) {
            val entries = loadMapLocked()
            if (!entries.containsKey(target.hostKeyId)) {
                return false
            }
            saveMapLocked(entries - target.hostKeyId)
            return true
        }
    }

    fun listAll(): List<TofuHostKeyEntry> {
        synchronized(lock) {
            return loadMapLocked().values.sortedBy { it.hostKeyId }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            backend.remove(STORAGE_KEY)
        }
    }

    private fun loadMapLocked(): Map<String, TofuHostKeyEntry> {
        val raw = backend.getString(STORAGE_KEY)
        if (raw.isNullOrBlank()) {
            return emptyMap()
        }
        val decoded = RemoteJsonCodec.decodeHostKeys(raw)
        return decoded.associateBy { it.hostKeyId }
    }

    private fun saveMapLocked(entries: Map<String, TofuHostKeyEntry>) {
        val ordered = entries.values.sortedBy { it.hostKeyId }
        val encoded = RemoteJsonCodec.encodeHostKeys(ordered)
        backend.putString(STORAGE_KEY, encoded)
    }

    private fun buildValidatedEntry(
        host: String,
        port: Int,
        algorithm: String,
        fingerprintSha256: String,
        nowMillis: Long
    ): TofuHostKeyEntry {
        val target = normalizeTarget(host, port)
        val cleanAlgorithm = validateAlgorithm(algorithm)
        val cleanFingerprint = validateFingerprint(fingerprintSha256)
        require(nowMillis >= 0L) { "trustedAtMillis must be non-negative" }

        return validateTofuHostKeyEntry(
            TofuHostKeyEntry(
                hostKeyId = target.hostKeyId,
                host = target.host,
                port = target.port,
                algorithm = cleanAlgorithm,
                fingerprintSha256 = cleanFingerprint,
                trustedAtMillis = nowMillis
            )
        )
    }

    private data class NormalizedTarget(
        val host: String,
        val port: Int,
        val hostKeyId: String
    )

    companion object {
        const val DEFAULT_PREFS_NAME = "pharos_tofu_host_keys"
        const val STORAGE_KEY = "pinned_host_keys_v1"
        private const val SHA256_PREFIX = "SHA256:"

        fun fromContext(context: Context): TofuHostKeyStore {
            return TofuHostKeyStore(SharedPrefsBackend(context))
        }

        fun normalizeHost(host: String): String {
            return validateHost(host.trim()).lowercase(Locale.ROOT)
        }

        fun canonicalHostKeyId(host: String, port: Int): String {
            return normalizeTarget(host, port).hostKeyId
        }

        fun computeSha256Fingerprint(rawPublicKeyBytes: ByteArray): String {
            require(rawPublicKeyBytes.isNotEmpty()) { "Public key bytes must not be empty" }
            val digest = MessageDigest.getInstance("SHA-256").digest(rawPublicKeyBytes)
            val encoded = Base64.getEncoder().withoutPadding().encodeToString(digest)
            return "$SHA256_PREFIX$encoded"
        }

        private fun normalizeTarget(host: String, port: Int): NormalizedTarget {
            val normalizedHost = normalizeHost(host)
            val validPort = validatePort(port)
            val hostKeyId = "$normalizedHost:$validPort"
            require(hostKeyId.length <= MAX_ID_LENGTH) {
                "Host key id exceeds max length of $MAX_ID_LENGTH"
            }
            return NormalizedTarget(
                host = normalizedHost,
                port = validPort,
                hostKeyId = hostKeyId
            )
        }

        private fun validateAlgorithm(algorithm: String): String {
            val trimmed = algorithm.trim()
            require(trimmed.isNotEmpty()) { "Host key algorithm must not be blank" }
            require(trimmed.length <= MAX_ALGORITHM_LENGTH) {
                "Host key algorithm exceeds max length of $MAX_ALGORITHM_LENGTH"
            }
            require(trimmed.none { it.code < 0x20 || it.code == 0x7F || it.isWhitespace() }) {
                "Host key algorithm must not contain whitespace or control characters"
            }
            return trimmed
        }

        private fun validateFingerprint(fingerprint: String): String {
            val trimmed = fingerprint.trim()
            require(trimmed.startsWith(SHA256_PREFIX) && trimmed.length > SHA256_PREFIX.length) {
                "Host key fingerprint must start with '$SHA256_PREFIX'"
            }
            require(trimmed.length <= MAX_FINGERPRINT_LENGTH) {
                "Host key fingerprint exceeds max length of $MAX_FINGERPRINT_LENGTH"
            }
            require(trimmed.none { it.code < 0x20 || it.code == 0x7F || it.isWhitespace() }) {
                "Host key fingerprint must not contain whitespace or control characters"
            }
            return trimmed
        }

        private fun constantTimeEquals(expected: String, actual: String): Boolean {
            return MessageDigest.isEqual(
                expected.toByteArray(StandardCharsets.UTF_8),
                actual.toByteArray(StandardCharsets.UTF_8)
            )
        }
    }
}
