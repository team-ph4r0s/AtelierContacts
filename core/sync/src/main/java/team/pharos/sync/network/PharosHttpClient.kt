package team.pharos.sync.network

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val contentType: String? = null,
    val providerType: String = "SYNC",
    val followRedirects: Boolean = true
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HttpRequest) return false
        return method == other.method &&
            url == other.url &&
            headers == other.headers &&
            contentType == other.contentType &&
            providerType == other.providerType &&
            followRedirects == other.followRedirects &&
            (body?.contentEquals(other.body) ?: (other.body == null))
    }

    override fun hashCode(): Int {
        var result = method.hashCode()
        result = 31 * result + url.hashCode()
        result = 31 * result + headers.hashCode()
        result = 31 * result + (body?.contentHashCode() ?: 0)
        result = 31 * result + (contentType?.hashCode() ?: 0)
        result = 31 * result + providerType.hashCode()
        result = 31 * result + followRedirects.hashCode()
        return result
    }

    override fun toString(): String {
        return "HttpRequest(method=$method, host=${extractSafeHost(url)}, " +
            "path=${sanitizeUrlPath(url)}, headerCount=${headers.size}, " +
            "bodyBytes=${body?.size ?: 0}, providerType=$providerType)"
    }
}

data class HttpResponse(
    val statusCode: Int,
    val headers: Map<String, List<String>>,
    val body: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HttpResponse) return false
        return statusCode == other.statusCode &&
            headers == other.headers &&
            body.contentEquals(other.body)
    }

    override fun hashCode(): Int {
        var result = statusCode
        result = 31 * result + headers.hashCode()
        result = 31 * result + body.contentHashCode()
        return result
    }

    override fun toString(): String {
        return "HttpResponse(statusCode=$statusCode, headerCount=${headers.size}, bodyBytes=${body.size})"
    }
}

/**
 * Single outbound network gateway for Pharos sync.
 *
 * Enforces explicit user sync consent and [HostAllowlist] validation before
 * any socket is opened and on every manual redirect hop, while logging only
 * metadata-safe [NetworkAuditEntry] records.
 */
class PharosHttpClient(
    private val allowlist: HostAllowlist = HostAllowlist(),
    private val auditLogger: NetworkAuditLogger = NetworkAuditLogger(),
    private val consentProvider: () -> Boolean = { false },
    private val transport: ((HttpRequest) -> HttpResponse)? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {
    fun execute(request: HttpRequest): HttpResponse {
        val normalizedMethod = request.method.trim().uppercase(Locale.ROOT)
        require(normalizedMethod.isNotEmpty() && METHOD_TOKEN_REGEX.matches(normalizedMethod)) {
            "Invalid HTTP method"
        }

        var currentRequest = request.copy(method = normalizedMethod)
        var redirectCount = 0

        while (true) {
            val startMillis = clockMillis()
            val safeHost = extractSafeHost(currentRequest.url)
            val sanitizedPath = sanitizeUrlPath(currentRequest.url)
            val requestBytes = currentRequest.body?.size?.toLong() ?: 0L

            if (!consentProvider()) {
                recordBlocked(
                    timestampMillis = startMillis,
                    method = currentRequest.method,
                    host = safeHost,
                    sanitizedPath = sanitizedPath,
                    requestBytes = requestBytes,
                    providerType = currentRequest.providerType,
                    errorNote = "Sync consent required"
                )
                throw SyncConsentRequiredException(
                    "Outbound sync request blocked because sync consent is disabled"
                )
            }

            val validatedUri = try {
                allowlist.requireAllowed(currentRequest.url, currentRequest.providerType)
            } catch (e: HostNotAllowedException) {
                recordBlocked(
                    timestampMillis = startMillis,
                    method = currentRequest.method,
                    host = safeHost,
                    sanitizedPath = sanitizedPath,
                    requestBytes = requestBytes,
                    providerType = currentRequest.providerType,
                    errorNote = "Host or scheme not allowlisted"
                )
                throw e
            }

            val response = try {
                transport?.invoke(currentRequest) ?: executeWithUrlConnection(currentRequest)
            } catch (e: Exception) {
                val durationMs = (clockMillis() - startMillis).coerceAtLeast(0L)
                auditLogger.record(
                    NetworkAuditEntry(
                        timestampMillis = startMillis,
                        method = currentRequest.method,
                        host = safeHost,
                        sanitizedPath = sanitizedPath,
                        requestBytes = requestBytes,
                        responseBytes = 0L,
                        statusCode = 0,
                        durationMs = durationMs,
                        providerType = currentRequest.providerType,
                        blocked = false,
                        errorNote = e::class.java.simpleName
                    )
                )
                throw e
            }

            val durationMs = (clockMillis() - startMillis).coerceAtLeast(0L)
            auditLogger.record(
                NetworkAuditEntry(
                    timestampMillis = startMillis,
                    method = currentRequest.method,
                    host = safeHost,
                    sanitizedPath = sanitizedPath,
                    requestBytes = requestBytes,
                    responseBytes = response.body.size.toLong(),
                    statusCode = response.statusCode,
                    durationMs = durationMs,
                    providerType = currentRequest.providerType,
                    blocked = false
                )
            )

            if (!currentRequest.followRedirects) return response
            val location = extractRedirectLocation(response) ?: return response
            if (redirectCount >= MAX_REDIRECTS) {
                throw IOException("Exceeded maximum redirect hops ($MAX_REDIRECTS)")
            }

            val targetUri = resolveRedirectTarget(validatedUri, location)
            currentRequest = buildRedirectRequest(currentRequest, validatedUri, targetUri, response.statusCode)
            redirectCount++
        }
    }

    private fun recordBlocked(
        timestampMillis: Long,
        method: String,
        host: String,
        sanitizedPath: String,
        requestBytes: Long,
        providerType: String,
        errorNote: String
    ) {
        auditLogger.record(
            NetworkAuditEntry(
                timestampMillis = timestampMillis,
                method = method,
                host = host,
                sanitizedPath = sanitizedPath,
                requestBytes = requestBytes,
                responseBytes = 0L,
                statusCode = 0,
                durationMs = 0L,
                providerType = providerType,
                blocked = true,
                errorNote = errorNote
            )
        )
    }

    private fun executeWithUrlConnection(request: HttpRequest): HttpResponse {
        val url = URL(request.url)
        val connection = (url.openConnection() as? HttpURLConnection)
            ?: throw IOException("Unsupported URL connection type")
        try {
            if (url.protocol.equals("https", ignoreCase = true) && connection !is HttpsURLConnection) {
                throw HostNotAllowedException("HTTPS connection did not negotiate TLS")
            }

            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = request.method

            var hasContentTypeHeader = false
            for ((name, value) in request.headers) {
                validateHeaderPair(name, value)
                if (name.equals("Content-Type", ignoreCase = true)) {
                    hasContentTypeHeader = true
                }
                connection.setRequestProperty(name, value)
            }
            if (request.contentType != null && !hasContentTypeHeader) {
                validateHeaderPair("Content-Type", request.contentType)
                connection.setRequestProperty("Content-Type", request.contentType)
            }

            val body = request.body
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { output ->
                    output.write(body)
                }
            }

            val statusCode = connection.responseCode
            val inputStream = if (statusCode in 200..399) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val responseBytes = inputStream?.use(::readBoundedBytes) ?: ByteArray(0)
            val responseHeaders = connection.headerFields
                .filterKeys { it != null }
                .mapValues { (_, values) -> values.toList() }

            return HttpResponse(
                statusCode = statusCode,
                headers = responseHeaders,
                body = responseBytes
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val chunk = ByteArray(READ_BUFFER_BYTES)
        var totalBytes = 0L
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            totalBytes += read
            if (totalBytes > MAX_RESPONSE_BYTES) {
                throw IOException("Response body exceeded maximum allowed size")
            }
            output.write(chunk, 0, read)
        }
        return output.toByteArray()
    }

    private fun extractRedirectLocation(response: HttpResponse): String? {
        if (response.statusCode !in REDIRECT_STATUS_CODES) return null
        val headerEntry = response.headers.entries.firstOrNull { (name, _) ->
            name.equals("Location", ignoreCase = true)
        } ?: return null
        return headerEntry.value.firstOrNull { it.isNotBlank() }?.trim()
    }

    private fun resolveRedirectTarget(baseUri: URI, location: String): URI {
        return try {
            baseUri.resolve(location)
        } catch (_: IllegalArgumentException) {
            throw HostNotAllowedException("Malformed redirect location")
        }
    }

    private fun buildRedirectRequest(
        previous: HttpRequest,
        previousUri: URI,
        targetUri: URI,
        statusCode: Int
    ): HttpRequest {
        val crossOrigin = !isSameOrigin(previousUri, targetUri)
        val filteredHeaders = if (crossOrigin) {
            previous.headers.filterKeys { name ->
                name.lowercase(Locale.ROOT) !in SENSITIVE_REDIRECT_HEADERS
            }
        } else {
            previous.headers
        }

        val downgradeToGet = statusCode == HTTP_SEE_OTHER ||
            ((statusCode == HTTP_MOVED_PERM || statusCode == HTTP_MOVED_TEMP) && previous.method == "POST")

        return if (downgradeToGet && previous.method != "HEAD") {
            previous.copy(
                method = "GET",
                url = targetUri.toString(),
                headers = filteredHeaders.filterKeys { !it.equals("Content-Type", ignoreCase = true) },
                body = null,
                contentType = null
            )
        } else if (crossOrigin) {
            previous.copy(
                url = targetUri.toString(),
                headers = filteredHeaders.filterKeys { !it.equals("Content-Type", ignoreCase = true) },
                body = null,
                contentType = null
            )
        } else {
            previous.copy(
                url = targetUri.toString(),
                headers = filteredHeaders
            )
        }
    }

    private fun isSameOrigin(first: URI, second: URI): Boolean {
        val firstScheme = first.scheme?.lowercase(Locale.ROOT) ?: return false
        val secondScheme = second.scheme?.lowercase(Locale.ROOT) ?: return false
        val firstHost = first.host?.lowercase(Locale.ROOT) ?: return false
        val secondHost = second.host?.lowercase(Locale.ROOT) ?: return false
        return firstScheme == secondScheme &&
            firstHost == secondHost &&
            effectivePort(firstScheme, first.port) == effectivePort(secondScheme, second.port)
    }

    private fun effectivePort(scheme: String, port: Int): Int {
        if (port > 0) return port
        return if (scheme == "https") 443 else 80
    }

    private fun validateHeaderPair(name: String, value: String) {
        require(name.isNotBlank() && '\r' !in name && '\n' !in name && '\u0000' !in name) {
            "Invalid HTTP header name"
        }
        require('\r' !in value && '\n' !in value && '\u0000' !in value) {
            "Invalid HTTP header value"
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 60_000
        const val MAX_REDIRECTS = 3
        const val MAX_RESPONSE_BYTES = 64L * 1024L * 1024L

        private const val READ_BUFFER_BYTES = 8 * 1024
        private const val HTTP_MOVED_PERM = 301
        private const val HTTP_MOVED_TEMP = 302
        private const val HTTP_SEE_OTHER = 303

        private val REDIRECT_STATUS_CODES = setOf(
            HTTP_MOVED_PERM,
            HTTP_MOVED_TEMP,
            HTTP_SEE_OTHER,
            307,
            308
        )

        private val SENSITIVE_REDIRECT_HEADERS = setOf(
            "authorization",
            "cookie",
            "destination",
            "proxy-authorization"
        )

        private val METHOD_TOKEN_REGEX = Regex("^[A-Z]+$")

        fun create(
            context: Context,
            hostAllowlist: HostAllowlist = HostAllowlist(),
            consentProvider: () -> Boolean = { false },
            maxAuditEntries: Int = NetworkAuditLogger.DEFAULT_MAX_ENTRIES,
            transport: ((HttpRequest) -> HttpResponse)? = null,
            clockMillis: () -> Long = System::currentTimeMillis
        ): PharosHttpClient {
            return PharosHttpClient(
                allowlist = hostAllowlist,
                auditLogger = PersistentNetworkAudit.getOrCreate(
                    context = context,
                    maxEntries = maxAuditEntries
                ),
                consentProvider = consentProvider,
                transport = transport,
                clockMillis = clockMillis
            )
        }
    }
}
