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
        "client_secret"
    )
    private val WEBDAV_FILES_USER_REGEX =
        Regex("(?i)((?:/remote\\.php)?/dav/files/)([^/]+)")
    private val WEBDAV_SCOPED_USER_REGEX =
        Regex("(?i)((?:/remote\\.php)?/dav/(?:addressbooks|calendars|principals)/users/)([^/]+)")
    private val SENSITIVE_PATH_KEY_VALUE_REGEX =
        Regex("(?i)(?:^|[^a-z0-9])(access_token|refresh_token|id_token|token|code|code_verifier|state|sig|signature|key|auth|authorization|password|passwd|secret|client_secret|api_key|apikey|session|sessionid|sid|csrf|cookie)(?:=|%3d)")
    private val AUTH_SCHEME_REGEX =
        Regex("(?i)\\b(bearer|basic|oauth)(\\s|%20)+\\S+")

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
        val base = sanitizeUrlPath(path)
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
                    else -> segment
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
        if (!SAFE_ERROR_NOTE_REGEX.matches(trimmed)) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (FORBIDDEN_ERROR_NOTE_SUBSTRINGS.any { it in lower }) return null
        return trimmed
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

    internal fun sanitizeHostForAudit(rawHost: String): String {
        val trimmed = rawHost.trim()
        if (trimmed.isEmpty()) return "invalid-host"
        val hasUnsafeDelim = '@' in trimmed || '?' in trimmed || '#' in trimmed ||
            '/' in trimmed || '\\' in trimmed || trimmed.any { it <= ' ' }
        return if (hasUnsafeDelim) {
            extractSafeHost("https://$trimmed")
        } else {
            trimmed.lowercase(Locale.ROOT)
        }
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
