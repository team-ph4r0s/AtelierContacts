package team.pharos.files.remote

import android.content.Context
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.AccessDeniedException
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.network.redactSensitiveUrlAndText

/**
 * Zero-PII network audit bridge for PharosFiles `standard` remote transfers.
 *
 * Enforces strict invariants before records ever enter [NetworkAuditLogger]:
 * - `sanitizedPath` is always `"/"` — remote directories, filenames, and query strings are never logged.
 * - `host` is normalized strictly to a lowercase hostname (max 128 chars) with userinfo, ports,
 *   paths, queries, fragments, whitespace, and control characters stripped.
 * - `operation` is restricted to a short uppercase ASCII token.
 * - `errorNote` is restricted to safe category codes or stripped exception simple names;
 *   exception messages are never read.
 */
class RemoteAuditAdapter(
    private val auditLogger: NetworkAuditLogger,
    private val clock: () -> Long = System::currentTimeMillis
) {

    fun record(
        host: String,
        protocol: RemoteProtocol,
        operation: String,
        bytesTransferred: Long,
        statusCode: Int,
        durationMs: Long,
        blocked: Boolean,
        errorNote: String? = null
    ) {
        val safeHost = sanitizeHostForAudit(host)
        val safeOperation = sanitizeOperation(operation)
        val safeBytes = bytesTransferred.coerceAtLeast(0L)
        val safeDuration = durationMs.coerceAtLeast(0L)
        val safeProvider = protocol.name.uppercase(Locale.ROOT).take(MAX_PROVIDER_LENGTH)
        val safeError = sanitizeErrorCode(errorNote)
        val isUpload = safeOperation in UPLOAD_OPERATIONS

        auditLogger.record(
            NetworkAuditEntry(
                timestampMillis = clock(),
                method = safeOperation,
                host = safeHost,
                sanitizedPath = ROOT_PATH,
                requestBytes = if (isUpload) safeBytes else 0L,
                responseBytes = if (isUpload) 0L else safeBytes,
                statusCode = statusCode,
                durationMs = safeDuration,
                providerType = safeProvider,
                blocked = blocked,
                errorNote = safeError
            )
        )
    }

    companion object {
        const val ROOT_PATH = "/"
        const val MAX_AUDIT_HOST_LENGTH = 128
        const val MAX_ERROR_CODE_LENGTH = 48
        const val INVALID_HOST = "invalid-host"

        private const val MAX_PROVIDER_LENGTH = 32
        private const val UNKNOWN_OPERATION = "UNKNOWN"
        private const val UNKNOWN_ERROR_CODE = "UNKNOWN_ERROR"
        private const val IO_ERROR_CODE = "IO_ERROR"

        private val AUTHORITY_TERMINATORS = charArrayOf('/', '\\', '?', '#', '\r', '\n')
        private val OPERATION_REGEX = Regex("^[A-Z][A-Z0-9_]{0,23}$")
        private val UPPER_CODE_REGEX = Regex("^[A-Z][A-Z0-9_]{1,47}$")
        private val EXCEPTION_NAME_REGEX = Regex("^[A-Z][A-Za-z0-9]{0,47}(?:Exception|Error)$")
        private val SIMPLE_CLASS_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]{0,47}$")

        // Kept aligned with PersistentNetworkAudit.sanitizeErrorNote forbidden tokens.
        private val FORBIDDEN_ERROR_SUBSTRINGS = listOf("bearer", "basic", "oauth")
        private val FORBIDDEN_CUSTOM_ERROR_SUBSTRINGS = listOf(
            "secret",
            "token",
            "password",
            "passwd",
            "pwd",
            "cookie",
            "api_key",
            "apikey",
            "credential",
            "private_key",
            "privatekey",
            "passphrase"
        )

        private val KNOWN_ERROR_CODES = setOf(
            "AUTH_FAILED",
            "HOST_KEY_MISMATCH",
            "HOST_KEY_UNKNOWN",
            "HOST_BLOCKED",
            "CONSENT_REQUIRED",
            "TIMEOUT",
            "TLS_ERROR",
            "PLAINTEXT_BLOCKED",
            "CONNECTION_REFUSED",
            "UNKNOWN_HOST",
            "SECURITY_ERROR",
            "PERMISSION_DENIED",
            "NOT_FOUND",
            "IO_ERROR",
            "PROTOCOL_ERROR",
            "DISCONNECTED",
            "CANCELLED",
            "QUOTA_EXCEEDED",
            "CHECKSUM_MISMATCH",
            "INVALID_HOST",
            "INVALID_RESPONSE",
            "NETWORK_UNREACHABLE",
            "READ_ONLY",
            "UNKNOWN_ERROR"
        )

        private val UPLOAD_OPERATIONS = setOf(
            "UPLOAD",
            "PUT",
            "POST",
            "WRITE",
            "STORE",
            "MKCOL",
            "MKDIR",
            "RENAME",
            "MOVE",
            "DELETE"
        )

        /**
         * Creates an adapter backed by the shared Room-persisted [NetworkAuditLogger].
         */
        fun create(context: Context): RemoteAuditAdapter {
            val appContext = context.applicationContext ?: context
            return RemoteAuditAdapter(PersistentNetworkAudit.getOrCreate(appContext))
        }

        /**
         * Normalizes [rawHost] strictly to a lowercase hostname (max [MAX_AUDIT_HOST_LENGTH] chars),
         * stripping URI schemes, `user:pass@` credentials, ports, paths, queries, fragments,
         * whitespace, and control characters.
         */
        fun sanitizeHostForAudit(rawHost: String): String {
            val trimmed = rawHost.trim { it.isWhitespace() || it.isISOControl() }
            if (trimmed.isEmpty()) return INVALID_HOST

            val withoutScheme = if ("://" in trimmed) {
                trimmed.substringAfter("://")
            } else {
                trimmed
            }

            // Cut at path/query/fragment/CRLF before stripping userinfo so `?email=a@b`
            // cannot masquerade as the authority delimiter.
            val authorityEnd = withoutScheme.indexOfAny(AUTHORITY_TERMINATORS)
            val authority = if (authorityEnd >= 0) {
                withoutScheme.substring(0, authorityEnd)
            } else {
                withoutScheme
            }

            val hostPort = authority.substringAfterLast('@')
            val withoutPort = stripPort(hostPort)

            val cleaned = buildString(withoutPort.length) {
                for (ch in withoutPort.lowercase(Locale.ROOT)) {
                    if (isAllowedHostChar(ch)) {
                        append(ch)
                    }
                }
            }.take(MAX_AUDIT_HOST_LENGTH)

            if (cleaned.isEmpty() || cleaned.none { it.isLetterOrDigit() }) {
                return INVALID_HOST
            }
            return cleaned
        }

        /**
         * Maps [rawError] strictly to a safe category token or stripped exception simple name.
         * Never inspects [Throwable.message], [Throwable.localizedMessage], or stack traces.
         */
        fun sanitizeErrorNote(rawError: Throwable?): String? {
            if (rawError == null) return null

            return when (rawError) {
                is CancellationException -> "CANCELLED"
                is SocketTimeoutException, is TimeoutException -> "TIMEOUT"
                is SSLException -> "TLS_ERROR"
                is ConnectException -> "CONNECTION_REFUSED"
                is UnknownHostException -> "UNKNOWN_HOST"
                is AccessDeniedException -> "AUTH_FAILED"
                is SecurityException -> "SECURITY_ERROR"
                else -> sanitizeExceptionSimpleName(rawError)
            }
        }

        /**
         * Redacts URL userinfo, sensitive query parameters, and auth header schemes.
         */
        fun redactForAudit(raw: String): String = redactSensitiveUrlAndText(raw)

        /**
         * Accepts only short safe protocol/category codes or exception simple names,
         * rejecting free-form text, credentials, paths, or oversized strings.
         */
        fun sanitizeErrorCode(code: String?): String? {
            val trimmed = code?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (trimmed.length > MAX_ERROR_CODE_LENGTH) return null

            val lower = trimmed.lowercase(Locale.ROOT)
            if (FORBIDDEN_ERROR_SUBSTRINGS.any { it in lower }) return null

            val upper = trimmed.uppercase(Locale.ROOT)
            if (upper in KNOWN_ERROR_CODES) return upper
            if (FORBIDDEN_CUSTOM_ERROR_SUBSTRINGS.any { it in lower }) return null
            if (UPPER_CODE_REGEX.matches(trimmed)) return trimmed
            if (EXCEPTION_NAME_REGEX.matches(trimmed)) return trimmed
            return null
        }

        private fun stripPort(hostPort: String): String {
            if (hostPort.isEmpty()) return ""
            if (hostPort.startsWith('[')) {
                val closeIdx = hostPort.indexOf(']')
                return if (closeIdx > 1) {
                    hostPort.substring(1, closeIdx)
                } else {
                    hostPort.removePrefix("[")
                }
            }
            val firstColon = hostPort.indexOf(':')
            if (firstColon < 0) return hostPort
            val lastColon = hostPort.lastIndexOf(':')
            // Multiple colons without brackets indicates a bare IPv6 literal; keep it intact.
            return if (firstColon != lastColon) hostPort else hostPort.substring(0, firstColon)
        }

        private fun isAllowedHostChar(ch: Char): Boolean {
            return (ch in 'a'..'z') ||
                (ch in '0'..'9') ||
                ch == '.' ||
                ch == '-' ||
                ch == '_' ||
                ch == ':'
        }

        private fun sanitizeOperation(operation: String): String {
            val normalized = operation.trim().uppercase(Locale.ROOT)
            return if (OPERATION_REGEX.matches(normalized)) normalized else UNKNOWN_OPERATION
        }

        private fun sanitizeExceptionSimpleName(error: Throwable): String {
            val simpleName = error.javaClass.simpleName
            if (simpleName.isEmpty()) {
                return if (error is IOException) IO_ERROR_CODE else UNKNOWN_ERROR_CODE
            }
            if (!SIMPLE_CLASS_NAME_REGEX.matches(simpleName)) {
                return UNKNOWN_ERROR_CODE
            }
            val lower = simpleName.lowercase(Locale.ROOT)
            if (FORBIDDEN_ERROR_SUBSTRINGS.any { it in lower } ||
                FORBIDDEN_CUSTOM_ERROR_SUBSTRINGS.any { it in lower }
            ) {
                return UNKNOWN_ERROR_CODE
            }
            return simpleName
        }
    }
}
