package team.pharos.sync.network

import java.net.URI
import java.net.URISyntaxException
import java.util.ArrayDeque
import java.util.Locale

/**
 * Privacy-preserving record of an outbound sync network attempt.
 *
 * Intentionally omits Authorization headers, cookies, tokens, query parameters,
 * and request/response payloads so secrets can never enter audit logs.
 */
data class NetworkAuditEntry(
    val timestampMillis: Long,
    val method: String,
    val host: String,
    val sanitizedPath: String,
    val requestBytes: Long,
    val responseBytes: Long,
    val statusCode: Int,
    val durationMs: Long,
    val providerType: String,
    val blocked: Boolean,
    val errorNote: String? = null
)

/**
 * Strips all query strings, fragments, and sensitive path matrix parameters
 * from a URL so tokens, OAuth codes, signatures, and keys are never logged.
 */
fun sanitizeUrlPath(url: String): String {
    if (url.isBlank()) return "/"

    val rawPath = try {
        val uri = URI(url)
        uri.rawPath
    } catch (_: URISyntaxException) {
        extractFallbackPath(url)
    }

    val stripped = rawPath
        .orEmpty()
        .substringBefore('?')
        .substringBefore('#')
        .let(::stripSensitiveMatrixParams)

    if (stripped.isEmpty()) return "/"
    return if (stripped.startsWith('/')) stripped else "/$stripped"
}

internal fun extractSafeHost(url: String): String {
    if (url.isBlank()) return INVALID_HOST
    val parsedHost = try {
        URI(url).host
    } catch (_: URISyntaxException) {
        extractFallbackHost(url)
    }
    return parsedHost
        ?.trim()
        ?.lowercase(Locale.ROOT)
        ?.takeIf { it.isNotEmpty() }
        ?: INVALID_HOST
}

private const val INVALID_HOST = "invalid-host"
private const val MAX_ERROR_NOTE_LENGTH = 240

private val SENSITIVE_PARAM_NAMES = listOf(
    "access_token",
    "refresh_token",
    "id_token",
    "code",
    "code_verifier",
    "state",
    "token",
    "sig",
    "signature",
    "key",
    "auth",
    "authorization",
    "password",
    "passwd",
    "pwd",
    "secret",
    "client_secret",
    "api_key",
    "apikey",
    "session",
    "cookie"
)

private fun extractFallbackPath(url: String): String {
    val withoutQueryAndFragment = url.substringBefore('?').substringBefore('#')
    val schemeIndex = withoutQueryAndFragment.indexOf("://")
    val afterAuthority = if (schemeIndex >= 0) {
        val pathStart = withoutQueryAndFragment.indexOf('/', startIndex = schemeIndex + 3)
        if (pathStart >= 0) withoutQueryAndFragment.substring(pathStart) else "/"
    } else {
        withoutQueryAndFragment
    }
    return afterAuthority
}

private val FALLBACK_AUTHORITY_TERMINATORS = charArrayOf('/', '\\', '?', '#', '\r', '\n')

private fun extractFallbackHost(url: String): String? {
    val withoutQueryAndFragment = url.substringBefore('?').substringBefore('#')
    val schemeIndex = withoutQueryAndFragment.indexOf("://")
    if (schemeIndex < 0) return null
    val authorityStart = schemeIndex + 3
    val relEnd = withoutQueryAndFragment.indexOfAny(FALLBACK_AUTHORITY_TERMINATORS, startIndex = authorityStart)
    val authorityEnd = if (relEnd < 0) withoutQueryAndFragment.length else relEnd
    val authority = withoutQueryAndFragment.substring(authorityStart, authorityEnd)
    val hostPort = authority.substringAfterLast('@')
    if (hostPort.startsWith('[')) {
        val closeIdx = hostPort.indexOf(']')
        return if (closeIdx > 1) hostPort.substring(0, closeIdx + 1) else null
    }
    return hostPort.substringBefore(':').takeIf { it.isNotEmpty() }
}

private fun stripSensitiveMatrixParams(path: String): String {
    if (';' !in path) return path
    val segments = path.split('/')
    return segments.joinToString("/") { segment ->
        val semicolonIndex = segment.indexOf(';')
        if (semicolonIndex < 0) {
            segment
        } else {
            val base = segment.substring(0, semicolonIndex)
            val matrix = segment.substring(semicolonIndex + 1).lowercase(Locale.ROOT)
            val hasSensitive = SENSITIVE_PARAM_NAMES.any { name -> "$name=" in matrix }
            if (hasSensitive) base else segment
        }
    }
}

/**
 * Thread-safe bounded ring buffer for [NetworkAuditEntry] records with an
 * optional persistence callback (for example, writing through Room `SyncDao`).
 */
class NetworkAuditLogger(
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val persistentListener: ((NetworkAuditEntry) -> Unit)? = null
) {
    init {
        require(maxEntries > 0) { "maxEntries must be greater than 0" }
    }

    private val lock = Any()
    private val buffer = ArrayDeque<NetworkAuditEntry>(maxEntries)

    fun record(entry: NetworkAuditEntry) {
        val sanitizedEntry = entry.copy(
            host = PersistentNetworkAudit.sanitizeHostForAudit(entry.host),
            sanitizedPath = PersistentNetworkAudit.sanitizePathForAudit(entry.sanitizedPath),
            errorNote = PersistentNetworkAudit.sanitizeErrorNote(entry.errorNote?.take(MAX_ERROR_NOTE_LENGTH))
        )
        synchronized(lock) {
            while (buffer.size >= maxEntries) {
                buffer.removeFirst()
            }
            buffer.addLast(sanitizedEntry)
        }
        persistentListener?.invoke(sanitizedEntry)
    }

    fun entries(): List<NetworkAuditEntry> = synchronized(lock) {
        buffer.toList()
    }

    fun size(): Int = synchronized(lock) {
        buffer.size
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 500
    }
}
