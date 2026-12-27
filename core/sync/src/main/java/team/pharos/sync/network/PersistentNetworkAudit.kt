package team.pharos.sync.network

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncDatabase
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

private const val SHARED_REDACTED_PLACEHOLDER = "<redacted>"
private val URL_SCHEME_USERINFO_REGEX =
    Regex("(?i)\\b([a-z][a-z0-9+.-]*://)([^/\\s?#]*@)")
private val BARE_USERINFO_REGEX =
    Regex("(?<![A-Za-z0-9+.-]:/)\\b([^\\s/:?#]+:[^\\s/?#]+@)(?=[A-Za-z0-9\\[.])")
private val SENSITIVE_PARAM_VALUE_REGEX = Regex(
    "(?i)([?&;#:=\\s\"'(\\[,]|%26|%3f|%23|%3b|^)" +
        "(access_token|refresh_token|id_token|code_verifier|code|client_secret|token|signature|sig|api_key|apikey|key|authorization|auth|password|passwd|pwd|secret|sessionid|session|sid|csrf|cookie|state)" +
        "(=|%3d)([^&#\\s\"')\\],;]*)"
)
private val AUTH_HEADER_SCHEME_REGEX =
    Regex("(?i)\\b(bearer|basic|oauth)(\\s+|%20)([^\\s\"'&,;\\]\\)]+)")
private val COOKIE_HEADER_REGEX =
    Regex("(?i)\\b((?:set-)?cookie\\s*:\\s*)([^\\r\\n]+)")

/**
 * Centralized redactor for URLs, logs, audit metadata, and error text.
 *
 * Strips:
 * - URL userinfo (`https://user:pass@host` -> `https://host`, and bare `user:pass@host` -> `host`)
 * - Sensitive query/form/matrix parameters (`access_token`, `refresh_token`, `id_token`,
 *   `code`, `code_verifier`, `client_secret`, `token`, `sig`, `key`, `authorization`,
 *   `password`, `pwd`, etc.)
 * - `Bearer`, `Basic`, and `OAuth` authorization scheme values
 * - `Cookie` and `Set-Cookie` header values
 */
fun redactSensitiveUrlAndText(raw: String): String {
    if (raw.isEmpty()) return raw
    return raw
        .replace(URL_SCHEME_USERINFO_REGEX, "$1")
        .replace(BARE_USERINFO_REGEX, "")
        .replace(AUTH_HEADER_SCHEME_REGEX, "$1$2$SHARED_REDACTED_PLACEHOLDER")
        .replace(SENSITIVE_PARAM_VALUE_REGEX, "$1$2$3$SHARED_REDACTED_PLACEHOLDER")
        .replace(COOKIE_HEADER_REGEX, "$1$SHARED_REDACTED_PLACEHOLDER")
}

/**
 * Room-backed persistence bridge for [NetworkAuditLogger].
 *
 * All writes and prunes execute asynchronously on a single serialized background
 * lane (`Dispatchers.IO.limitedParallelism(1)`), apply strict path and error-note
 * privacy redaction before touching SQLite, and never throw out of
 * [NetworkAuditLogger.record].
 */
object PersistentNetworkAudit {

    const val DEFAULT_MAX_ENTRIES = NetworkAuditLogger.DEFAULT_MAX_ENTRIES
    const val PRUNE_BATCH_SIZE = 50

    private const val REDACTED_PLACEHOLDER = "<redacted>"
    private val SAFE_ERROR_NOTE_REGEX = Regex("^[A-Za-z0-9 ._:/-]{1,120}$")
    private val FORBIDDEN_ERROR_NOTE_SUBSTRINGS = listOf(
        "=",
        "@",
        "://",
        "bearer",
        "basic",
        "oauth",
        "cookie",
        "password",
        "passwd",
        "pwd=",
        "pwd",
        "token",
        "secret",
        "api_key",
        "apikey",
        "private_key",
        "passphrase",
        "client_secret",
        "code_verifier",
        "access_token",
        "refresh_token",
        "id_token"
    )
    private val WEBDAV_FILES_USER_REGEX =
        Regex("(?i)((?:/remote\\.php)?/dav/files/)([^/]+)")
    private val WEBDAV_SCOPED_USER_REGEX =
        Regex("(?i)((?:/remote\\.php)?/dav/(?:addressbooks|calendars|principals)/users/)([^/]+)")
    private val SENSITIVE_PATH_KEY_VALUE_REGEX =
        Regex("(?i)(?:^|[^a-z0-9])(access_token|refresh_token|id_token|token|code|code_verifier|state|sig|signature|key|auth|authorization|password|passwd|pwd|secret|client_secret|api_key|apikey|session|sessionid|sid|csrf|cookie)(?:=|%3d)")
    private val AUTH_SCHEME_REGEX =
        Regex("(?i)\\b(bearer|basic|oauth)(\\s|%20)+\\S+")
    private val VALID_AUDIT_HOST_REGEX = Regex("^[a-z0-9._:\\[\\]-]+$")

    private val lock = Any()
    private val persistenceDispatcher: CoroutineDispatcher by lazy {
        Dispatchers.IO.limitedParallelism(1)
    }
    private val persistenceScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + persistenceDispatcher)
    }

    @Volatile
    private var singleton: NetworkAuditLogger? = null

    /**
     * Returns the process-wide [NetworkAuditLogger] wired to [SyncDatabase].
     */
    fun getOrCreate(
        context: Context,
        maxEntries: Int = DEFAULT_MAX_ENTRIES
    ): NetworkAuditLogger {
        require(maxEntries > 0) { "maxEntries must be greater than 0" }
        return singleton ?: synchronized(lock) {
            singleton ?: create(
                dao = SyncDatabase.getInstance(context.applicationContext ?: context).syncDao(),
                scope = persistenceScope,
                maxEntries = maxEntries,
                dispatcher = persistenceDispatcher
            ).also { created ->
                singleton = created
            }
        }
    }

    /**
     * Creates a [NetworkAuditLogger] that persists sanitized entries to [dao]
     * inside [scope] without blocking the caller.
     */
    fun create(
        dao: SyncDao,
        scope: CoroutineScope,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        dispatcher: CoroutineDispatcher = persistenceDispatcher
    ): NetworkAuditLogger {
        require(maxEntries > 0) { "maxEntries must be greater than 0" }
        val writeCounter = AtomicInteger(0)

        return NetworkAuditLogger(
            maxEntries = maxEntries,
            persistentListener = { entry ->
                val entity = entry.toAuditLogEntity()
                try {
                    scope.launch(dispatcher) {
                        persistEntry(
                            dao = dao,
                            entity = entity,
                            maxEntries = maxEntries,
                            writeCounter = writeCounter
                        )
                    }
                } catch (_: Exception) {
                    // Never throw out of NetworkAuditLogger.record().
                }
            }
        )
    }

    /**
     * Clears both the in-memory ring buffer and the persisted Room audit table.
     */
    fun clear(context: Context) {
        singleton?.clear()
        val appContext = context.applicationContext ?: context
        try {
            persistenceScope.launch(persistenceDispatcher) {
                try {
                    SyncDatabase.getInstance(appContext).syncDao().clearAuditLog()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Swallow non-fatal SQLite errors during audit cleanup.
                }
            }
        } catch (_: Exception) {
            // Never throw from clear().
        }
    }

    /**
     * Sanitizes a URL or path before persisting to the audit table.
     *
     * Runs [sanitizeUrlPath], redacts WebDAV username segments under
     * `/remote.php/dav/files/<user>/...`, and strips inline credentials or
     * token-like path segments.
     */
    fun sanitizePathForAudit(path: String): String {
        val schemeRedacted = path.replace(URL_SCHEME_USERINFO_REGEX, "$1")
        val base = sanitizeUrlPath(schemeRedacted)
        val webDavRedacted = base
            .replace(WEBDAV_FILES_USER_REGEX, "$1$REDACTED_PLACEHOLDER")
            .replace(WEBDAV_SCOPED_USER_REGEX, "$1$REDACTED_PLACEHOLDER")
        if (webDavRedacted == "/") return "/"

        return webDavRedacted
            .split('/')
            .joinToString("/") { segment ->
                when {
                    segment.isEmpty() -> segment
                    segment == REDACTED_PLACEHOLDER -> segment
                    '@' in segment || "%40" in segment.lowercase(Locale.ROOT) -> REDACTED_PLACEHOLDER
                    "://" in segment -> REDACTED_PLACEHOLDER
                    SENSITIVE_PATH_KEY_VALUE_REGEX.containsMatchIn(segment) -> REDACTED_PLACEHOLDER
                    AUTH_SCHEME_REGEX.containsMatchIn(segment) -> REDACTED_PLACEHOLDER
                    else -> redactSensitiveUrlAndText(segment)
                }
            }
    }

    /**
     * Keeps only short ASCII token/class error notes matching
     * `^[A-Za-z0-9 ._:/-]{1,120}$` and drops anything containing `=`, `@`,
     * `://`, `Bearer`, `Basic`, or `OAuth`.
     */
    fun sanitizeErrorNote(note: String?): String? {
        val trimmed = note?.trim() ?: return null
        val redacted = redactSensitiveUrlAndText(trimmed)
        if (!SAFE_ERROR_NOTE_REGEX.matches(redacted)) return null
        val lower = redacted.lowercase(Locale.ROOT)
        if (FORBIDDEN_ERROR_NOTE_SUBSTRINGS.any { it in lower }) return null
        return redacted
    }

    private suspend fun persistEntry(
        dao: SyncDao,
        entity: NetworkAuditLogEntity,
        maxEntries: Int,
        writeCounter: AtomicInteger
    ) {
        try {
            dao.insertAuditLog(entity)
            val count = writeCounter.incrementAndGet()
            if (count % PRUNE_BATCH_SIZE == 0) {
                dao.pruneAuditLog(maxEntries)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Swallow non-fatal SQLite errors so audit persistence never breaks sync.
        }
    }

    private const val MAX_AUDIT_HOST_LENGTH = 128

    internal fun sanitizeHostForAudit(rawHost: String): String {
        val trimmed = rawHost.trim()
        if (trimmed.isEmpty()) return "invalid-host"
        val redacted = redactSensitiveUrlAndText(trimmed)
        val hasUnsafeDelim = '@' in redacted || '?' in redacted || '#' in redacted ||
            '/' in redacted || '\\' in redacted || redacted.any { it <= ' ' } || "://" in redacted
        val sanitized = if (hasUnsafeDelim) {
            val withScheme = if ("://" in redacted) redacted else "https://$redacted"
            extractSafeHost(withScheme)
        } else {
            redacted.lowercase(Locale.ROOT)
        }
        val capped = sanitized.take(MAX_AUDIT_HOST_LENGTH)
        if (capped.isEmpty() || !VALID_AUDIT_HOST_REGEX.matches(capped) || capped.none { it.isLetterOrDigit() }) {
            return "invalid-host"
        }
        return capped
    }

    private fun NetworkAuditEntry.toAuditLogEntity(): NetworkAuditLogEntity = NetworkAuditLogEntity(
        timestampMillis = timestampMillis,
        method = method,
        host = sanitizeHostForAudit(host),
        sanitizedPath = sanitizePathForAudit(sanitizedPath),
        requestBytes = requestBytes,
        responseBytes = responseBytes,
        statusCode = statusCode,
        durationMs = durationMs,
        providerType = providerType,
        blocked = blocked,
        errorNote = sanitizeErrorNote(errorNote)
    )
}
