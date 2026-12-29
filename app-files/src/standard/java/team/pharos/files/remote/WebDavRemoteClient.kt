package team.pharos.files.remote

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.StringReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.UnknownHostException
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Base64
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.EntityResolver
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException

/**
 * Pure-JDK RFC 4918 WebDAV remote storage client for PharosFiles `standard`.
 *
 * Security guarantees:
 * - Enforces `https://` strictly; cleartext `http://` and HTTPS->HTTP redirects are blocked.
 * - Disables automatic redirects (`instanceFollowRedirects = false`) and follows at most
 *   [MAX_REDIRECTS] manual hops, stripping `Authorization` on any scheme, host, or port change.
 * - Encodes every path segment in UTF-8 percent-encoding while preserving `/` separators and
 *   rejecting traversal sequences via [RemotePathSanitizer].
 * - Parses `PROPFIND` multistatus XML with all XXE protections enabled and a strict
 *   [MAX_PROPFIND_BYTES] response size cap.
 * - Streams file downloads and uploads through [RemotePathSanitizer.copyBounded].
 * - Records every call through [RemoteAuditAdapter] with `sanitizedPath = "/"`.
 */
class WebDavRemoteClient(
    override val profile: RemoteProfile,
    private val secret: RemoteSecret?,
    private val auditAdapter: RemoteAuditAdapter
) : RemoteStorageClient {

    private val closed = AtomicBoolean(false)
    private val connectionLock = Any()
    private val activeConnections = LinkedHashSet<HttpURLConnection>()

    override fun close() {
        val toDisconnect: List<HttpURLConnection>
        synchronized(connectionLock) {
            closed.set(true)
            toDisconnect = activeConnections.toList()
            activeConnections.clear()
        }
        for (connection in toDisconnect) {
            disconnectQuietly(connection)
        }
    }

    override fun testConnection(): RemoteOpResult<Unit> {
        return runAuditedOperation(operation = OP_PROPFIND) { ctx ->
            val targetUrl = ctx.urlFor(remotePath = "/", trailingSlash = true)
            val response = executeWithRedirects(
                method = OP_PROPFIND,
                initialUrl = targetUrl,
                headers = mapOf("Depth" to "0"),
                body = PROPFIND_MINIMAL_XML,
                contentType = XML_CONTENT_TYPE,
                authHeader = ctx.authHeader
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                if (res.statusCode == HTTP_OK || res.statusCode == HTTP_MULTI_STATUS) {
                    res.readBodyBounded(MAX_PROPFIND_BYTES)
                    RemoteOpResult.Success(Unit)
                } else {
                    ctx.mapHttpFailure(res.statusCode)
                }
            }
        }
    }

    override fun list(remotePath: String): RemoteOpResult<List<RemoteEntry>> {
        return runAuditedOperation(operation = OP_PROPFIND) { ctx ->
            val effectivePath = buildEffectivePath(ctx.basePath, remotePath)
            val targetUrl = buildHttpsUrl(
                host = ctx.host,
                port = ctx.port,
                encodedPath = encodePath(effectivePath),
                trailingSlash = true
            )
            val response = executeWithRedirects(
                method = OP_PROPFIND,
                initialUrl = targetUrl,
                headers = mapOf("Depth" to "1"),
                body = PROPFIND_LIST_XML,
                contentType = XML_CONTENT_TYPE,
                authHeader = ctx.authHeader
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                if (res.statusCode != HTTP_OK && res.statusCode != HTTP_MULTI_STATUS) {
                    return@runAuditedOperation ctx.mapHttpFailure(res.statusCode)
                }
                val xmlBytes = res.readBodyBounded(MAX_PROPFIND_BYTES)
                ctx.bytesTransferred = xmlBytes.size.toLong()
                val entries = parsePropfindXml(
                    xmlBytes = xmlBytes,
                    requestPath = effectivePath,
                    basePath = ctx.basePath,
                    skipSelf = true
                )
                RemoteOpResult.Success(entries)
            }
        }
    }

    override fun stat(remotePath: String): RemoteOpResult<RemoteEntry> {
        return runAuditedOperation(operation = OP_PROPFIND) { ctx ->
            val effectivePath = buildEffectivePath(ctx.basePath, remotePath)
            val targetUrl = buildHttpsUrl(
                host = ctx.host,
                port = ctx.port,
                encodedPath = encodePath(effectivePath),
                trailingSlash = effectivePath == "/"
            )
            val response = executeWithRedirects(
                method = OP_PROPFIND,
                initialUrl = targetUrl,
                headers = mapOf("Depth" to "0"),
                body = PROPFIND_LIST_XML,
                contentType = XML_CONTENT_TYPE,
                authHeader = ctx.authHeader
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                if (res.statusCode != HTTP_OK && res.statusCode != HTTP_MULTI_STATUS) {
                    return@runAuditedOperation ctx.mapHttpFailure(res.statusCode)
                }
                val xmlBytes = res.readBodyBounded(MAX_PROPFIND_BYTES)
                ctx.bytesTransferred = xmlBytes.size.toLong()
                val entries = parsePropfindXml(
                    xmlBytes = xmlBytes,
                    requestPath = effectivePath,
                    basePath = ctx.basePath,
                    skipSelf = false
                )
                val entry = entries.firstOrNull()
                if (entry != null) {
                    RemoteOpResult.Success(entry)
                } else {
                    ctx.errorNote = "NOT_FOUND"
                    RemoteOpResult.Failure(RemoteErrorCode.NOT_FOUND, "Remote entry not found")
                }
            }
        }
    }

    override fun download(
        remotePath: String,
        output: OutputStream,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> {
        return runAuditedOperation(operation = OP_GET) { ctx ->
            val targetUrl = ctx.urlFor(remotePath = remotePath, trailingSlash = false)
            val response = executeWithRedirects(
                method = OP_GET,
                initialUrl = targetUrl,
                headers = emptyMap(),
                body = null,
                contentType = null,
                authHeader = ctx.authHeader
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                if (res.statusCode !in 200..299) {
                    return@runAuditedOperation ctx.mapHttpFailure(res.statusCode)
                }
                val stream = res.stream ?: return@runAuditedOperation run {
                    ctx.errorNote = "INVALID_RESPONSE"
                    RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "Empty download response stream")
                }
                val copied = RemotePathSanitizer.copyBounded(
                    input = stream,
                    output = output,
                    maxBytes = RemotePathSanitizer.MAX_TRANSFER_BYTES,
                    onProgress = onProgress
                )
                ctx.bytesTransferred = copied
                RemoteOpResult.Success(copied)
            }
        }
    }

    override fun upload(
        remotePath: String,
        input: InputStream,
        sizeBytes: Long,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> {
        return runAuditedOperation(operation = OP_PUT) { ctx ->
            if (sizeBytes > RemotePathSanitizer.MAX_TRANSFER_BYTES) {
                ctx.blocked = true
                ctx.errorNote = "QUOTA_EXCEEDED"
                return@runAuditedOperation RemoteOpResult.Failure(
                    RemoteErrorCode.SIZE_LIMIT_EXCEEDED,
                    "File exceeds maximum transfer size"
                )
            }
            val targetUrl = ctx.urlFor(remotePath = remotePath, trailingSlash = false)
            var uploadedBytes = 0L
            val response = executeStreamingPut(
                url = targetUrl,
                input = input,
                sizeBytes = sizeBytes,
                authHeader = ctx.authHeader,
                onProgress = { total ->
                    uploadedBytes = total
                    onProgress(total)
                }
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                ctx.bytesTransferred = uploadedBytes
                if (res.statusCode in REDIRECT_STATUS_CODES) {
                    ctx.errorNote = "PROTOCOL_ERROR"
                    RemoteOpResult.Failure(
                        RemoteErrorCode.IO_ERROR,
                        "Upload redirect cannot replay stream"
                    )
                } else if (res.statusCode in 200..299) {
                    RemoteOpResult.Success(uploadedBytes)
                } else {
                    ctx.mapHttpFailure(res.statusCode)
                }
            }
        }
    }

    override fun mkdir(remotePath: String): RemoteOpResult<Unit> {
        return runAuditedOperation(operation = OP_MKCOL) { ctx ->
            val targetUrl = ctx.urlFor(remotePath = remotePath, trailingSlash = true)
            val response = executeWithRedirects(
                method = OP_MKCOL,
                initialUrl = targetUrl,
                headers = emptyMap(),
                body = null,
                contentType = null,
                authHeader = ctx.authHeader
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                if (res.statusCode in 200..299 || res.statusCode == HTTP_METHOD_NOT_ALLOWED) {
                    RemoteOpResult.Success(Unit)
                } else {
                    ctx.mapHttpFailure(res.statusCode)
                }
            }
        }
    }

    override fun rename(fromPath: String, toPath: String): RemoteOpResult<Unit> {
        return runAuditedOperation(operation = OP_MOVE) { ctx ->
            val normalizedFrom = RemotePathSanitizer.normalize(fromPath)
            val normalizedTo = RemotePathSanitizer.normalize(toPath)
            if (normalizedFrom == "/" || normalizedTo == "/") {
                ctx.errorNote = "INVALID_PATH"
                return@runAuditedOperation RemoteOpResult.Failure(
                    RemoteErrorCode.INVALID_PATH,
                    "Cannot move root directory"
                )
            }
            val fromUrl = ctx.urlFor(remotePath = normalizedFrom, trailingSlash = false)
            val destinationUrl = ctx.urlFor(remotePath = normalizedTo, trailingSlash = false)
            val response = executeWithRedirects(
                method = OP_MOVE,
                initialUrl = fromUrl,
                headers = mapOf(
                    "Destination" to destinationUrl,
                    "Overwrite" to "F"
                ),
                body = null,
                contentType = null,
                authHeader = ctx.authHeader
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                if (res.statusCode in 200..299) {
                    RemoteOpResult.Success(Unit)
                } else {
                    ctx.mapHttpFailure(res.statusCode)
                }
            }
        }
    }

    override fun delete(remotePath: String, isDirectory: Boolean): RemoteOpResult<Unit> {
        return runAuditedOperation(operation = OP_DELETE) { ctx ->
            val normalized = RemotePathSanitizer.normalize(remotePath)
            if (normalized == "/") {
                ctx.errorNote = "INVALID_PATH"
                return@runAuditedOperation RemoteOpResult.Failure(
                    RemoteErrorCode.INVALID_PATH,
                    "Cannot delete root directory"
                )
            }
            val targetUrl = ctx.urlFor(remotePath = normalized, trailingSlash = isDirectory)
            val response = executeWithRedirects(
                method = OP_DELETE,
                initialUrl = targetUrl,
                headers = emptyMap(),
                body = null,
                contentType = null,
                authHeader = ctx.authHeader
            )
            response.use { res ->
                ctx.statusCode = res.statusCode
                if (res.statusCode in 200..299) {
                    RemoteOpResult.Success(Unit)
                } else {
                    ctx.mapHttpFailure(res.statusCode)
                }
            }
        }
    }

    private fun <T> runAuditedOperation(
        operation: String,
        block: (OperationContext) -> RemoteOpResult<T>
    ): RemoteOpResult<T> {
        val startMs = System.currentTimeMillis()
        var statusCode = 0
        var bytesTransferred = 0L
        var blocked = false
        var errorNote: String? = null
        try {
            if (profile.protocol != RemoteProtocol.WEBDAV) {
                blocked = true
                errorNote = "PROTOCOL_ERROR"
                return RemoteOpResult.Failure(
                    RemoteErrorCode.UNSUPPORTED,
                    "Unsupported protocol for WebDAV client"
                )
            }
            if (!profile.protocol.isEncryptedByDefault) {
                blocked = true
                errorNote = "PLAINTEXT_BLOCKED"
                return RemoteOpResult.Failure(
                    RemoteErrorCode.PLAINTEXT_BLOCKED,
                    "Cleartext WebDAV is blocked"
                )
            }
            if (closed.get()) {
                errorNote = "DISCONNECTED"
                return RemoteOpResult.Failure(
                    RemoteErrorCode.CONNECTION_FAILED,
                    "WebDAV client is closed"
                )
            }
            val host = validateHost(profile.host)
            val port = validatePort(profile.port)
            val basePath = normalizeBasePath(profile.basePath)
            val authHeader = when (profile.authMode) {
                RemoteAuthMode.SSH_KEY -> {
                    blocked = true
                    errorNote = "AUTH_FAILED"
                    return RemoteOpResult.Failure(
                        RemoteErrorCode.UNSUPPORTED,
                        "SSH_KEY auth mode is not supported for WebDAV"
                    )
                }
                RemoteAuthMode.PASSWORD -> {
                    if (secret?.password == null) {
                        errorNote = "AUTH_FAILED"
                        return RemoteOpResult.Failure(
                            RemoteErrorCode.AUTH_FAILED,
                            "WebDAV password credential is missing"
                        )
                    }
                    buildAuthorizationHeader(profile.authMode, profile.username, secret)
                }
                RemoteAuthMode.BEARER_TOKEN -> {
                    val token = secret?.token
                    if (token == null || token.isEmpty()) {
                        errorNote = "AUTH_FAILED"
                        return RemoteOpResult.Failure(
                            RemoteErrorCode.AUTH_FAILED,
                            "WebDAV access token is missing"
                        )
                    }
                    buildAuthorizationHeader(profile.authMode, profile.username, secret)
                }
                RemoteAuthMode.GUEST -> null
            }

            val ctx = OperationContext(
                host = host,
                port = port,
                basePath = basePath,
                authHeader = authHeader
            )
            return try {
                block(ctx)
            } finally {
                statusCode = ctx.statusCode
                bytesTransferred = ctx.bytesTransferred
                blocked = ctx.blocked
                errorNote = ctx.errorNote
            }
        } catch (e: CancellationException) {
            errorNote = "CANCELLED"
            throw e
        } catch (_: WebDavClientClosedException) {
            errorNote = "CANCELLED"
            return RemoteOpResult.Failure(
                RemoteErrorCode.CONNECTION_FAILED,
                "WebDAV client is closed"
            )
        } catch (e: RedirectBlockedException) {
            blocked = true
            errorNote = e.auditCode
            return RemoteOpResult.Failure(e.errorCode, e.safeMessage)
        } catch (_: RemoteSizeLimitExceededException) {
            blocked = true
            errorNote = "QUOTA_EXCEEDED"
            return RemoteOpResult.Failure(
                RemoteErrorCode.SIZE_LIMIT_EXCEEDED,
                "File exceeds maximum transfer size"
            )
        } catch (_: ProtocolException) {
            errorNote = "PROTOCOL_ERROR"
            return RemoteOpResult.Failure(
                RemoteErrorCode.UNSUPPORTED,
                "HTTP method not supported by runtime"
            )
        } catch (_: SocketTimeoutException) {
            errorNote = "TIMEOUT"
            return RemoteOpResult.Failure(RemoteErrorCode.TIMEOUT, "WebDAV request timed out")
        } catch (_: SSLException) {
            errorNote = "TLS_ERROR"
            return RemoteOpResult.Failure(RemoteErrorCode.TLS_ERROR, "TLS handshake or certificate error")
        } catch (_: ConnectException) {
            errorNote = "CONNECTION_REFUSED"
            return RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, "Connection refused")
        } catch (_: UnknownHostException) {
            errorNote = "UNKNOWN_HOST"
            return RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, "Host could not be resolved")
        } catch (_: IllegalArgumentException) {
            errorNote = "INVALID_PATH"
            return RemoteOpResult.Failure(RemoteErrorCode.INVALID_PATH, "Invalid WebDAV path or parameter")
        } catch (e: IOException) {
            errorNote = if (closed.get()) {
                "CANCELLED"
            } else {
                errorNote ?: RemoteAuditAdapter.sanitizeErrorNote(e) ?: "IO_ERROR"
            }
            return RemoteOpResult.Failure(
                if (closed.get()) RemoteErrorCode.CONNECTION_FAILED else RemoteErrorCode.IO_ERROR,
                if (closed.get()) "WebDAV client is closed" else "WebDAV I/O error"
            )
        } finally {
            val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = bytesTransferred,
                statusCode = statusCode,
                durationMs = durationMs,
                blocked = blocked,
                errorNote = errorNote
            )
        }
    }

    private fun executeWithRedirects(
        method: String,
        initialUrl: String,
        headers: Map<String, String>,
        body: ByteArray?,
        contentType: String?,
        authHeader: String?
    ): OpenHttpResponse {
        var currentMethod = method
        var currentUrl = initialUrl
        var currentHeaders = headers
        var currentBody = body
        var currentContentType = contentType
        var currentAuth = authHeader
        var hops = 0

        while (true) {
            if (closed.get()) {
                throw WebDavClientClosedException()
            }
            val currentUri = parseStrictHttpsUri(currentUrl)
            val connection = openSecureConnection(currentUri)
            try {
                connection.requestMethod = currentMethod
                applyHeaders(connection, currentHeaders, currentContentType, currentAuth)
                if (currentBody != null) {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(currentBody.size)
                    connection.outputStream.use { out ->
                        out.write(currentBody)
                        out.flush()
                    }
                }
                val statusCode = connection.responseCode
                val location = if (statusCode in REDIRECT_STATUS_CODES) {
                    extractLocationHeader(connection)
                } else {
                    null
                }
                if (location == null) {
                    val stream = if (statusCode in 200..399) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }
                    return OpenHttpResponse(connection, statusCode, stream)
                }

                releaseConnection(connection)
                if (hops >= MAX_REDIRECTS) {
                    throw RedirectBlockedException(
                        errorCode = RemoteErrorCode.CONNECTION_FAILED,
                        auditCode = "PROTOCOL_ERROR",
                        safeMessage = "Exceeded maximum redirect hops"
                    )
                }
                when (val decision = resolveRedirectDecision(currentUri, location, currentAuth != null)) {
                    is RedirectDecision.Blocked -> {
                        throw RedirectBlockedException(
                            errorCode = decision.errorCode,
                            auditCode = decision.auditCode,
                            safeMessage = decision.reason
                        )
                    }
                    is RedirectDecision.Follow -> {
                        currentUrl = decision.targetUri.toString()
                        currentAuth = if (decision.includeAuthorization) currentAuth else null
                        if (statusCode == HTTP_SEE_OTHER && currentMethod != "HEAD") {
                            currentMethod = OP_GET
                            currentBody = null
                            currentContentType = null
                            currentHeaders = currentHeaders.filterKeys {
                                !it.equals("Content-Type", ignoreCase = true)
                            }
                        }
                        if (!decision.sameOrigin) {
                            currentBody = null
                            currentContentType = null
                            currentHeaders = currentHeaders.filterKeys {
                                val lower = it.lowercase(Locale.ROOT)
                                lower !in SENSITIVE_REDIRECT_HEADERS && lower != "content-type"
                            }
                        }
                        hops++
                    }
                }
            } catch (e: Throwable) {
                releaseConnection(connection)
                throw e
            }
        }
    }

    private fun executeStreamingPut(
        url: String,
        input: InputStream,
        sizeBytes: Long,
        authHeader: String?,
        onProgress: (Long) -> Unit
    ): OpenHttpResponse {
        val uri = parseStrictHttpsUri(url)
        val connection = openSecureConnection(uri)
        try {
            connection.requestMethod = OP_PUT
            applyHeaders(connection, emptyMap(), OCTET_STREAM_CONTENT_TYPE, authHeader)
            connection.doOutput = true
            if (sizeBytes >= 0L) {
                connection.setFixedLengthStreamingMode(sizeBytes)
            } else {
                connection.setChunkedStreamingMode(RemotePathSanitizer.IO_BUFFER_BYTES)
            }
            connection.outputStream.use { output ->
                RemotePathSanitizer.copyBounded(
                    input = input,
                    output = output,
                    maxBytes = RemotePathSanitizer.MAX_TRANSFER_BYTES,
                    onProgress = onProgress
                )
            }
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..399) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            return OpenHttpResponse(connection, statusCode, stream)
        } catch (e: Throwable) {
            releaseConnection(connection)
            throw e
        }
    }

    private fun openSecureConnection(uri: URI): HttpURLConnection {
        if (closed.get()) {
            throw WebDavClientClosedException()
        }
        val url = uri.toURL()
        val raw = url.openConnection()
        val connection = (raw as? HttpURLConnection)
            ?: throw IOException("Unsupported URL connection type")
        if (connection !is HttpsURLConnection) {
            disconnectQuietly(connection)
            throw SSLException("HTTPS connection did not negotiate TLS")
        }
        connection.instanceFollowRedirects = false
        connection.connectTimeout = RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS
        connection.readTimeout = RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS
        connection.useCaches = false
        registerConnection(connection)
        return connection
    }

    private fun registerConnection(connection: HttpURLConnection) {
        val alreadyClosed = synchronized(connectionLock) {
            if (closed.get()) {
                true
            } else {
                activeConnections.add(connection)
                false
            }
        }
        if (alreadyClosed) {
            disconnectQuietly(connection)
            throw WebDavClientClosedException()
        }
    }

    private fun releaseConnection(connection: HttpURLConnection) {
        synchronized(connectionLock) {
            activeConnections.remove(connection)
        }
        disconnectQuietly(connection)
    }

    private fun disconnectQuietly(connection: HttpURLConnection) {
        try {
            connection.disconnect()
        } catch (_: Throwable) {
            // Best-effort disconnect on cleanup or cancellation.
        }
    }

    private fun applyHeaders(
        connection: HttpURLConnection,
        headers: Map<String, String>,
        contentType: String?,
        authHeader: String?
    ) {
        var hasContentType = false
        for ((name, value) in headers) {
            validateHeaderPair(name, value)
            if (name.equals("Content-Type", ignoreCase = true)) {
                hasContentType = true
            }
            connection.setRequestProperty(name, value)
        }
        if (contentType != null && !hasContentType) {
            validateHeaderPair("Content-Type", contentType)
            connection.setRequestProperty("Content-Type", contentType)
        }
        if (authHeader != null) {
            validateHeaderPair("Authorization", authHeader)
            connection.setRequestProperty("Authorization", authHeader)
        }
    }

    private class OperationContext(
        val host: String,
        val port: Int,
        val basePath: String,
        val authHeader: String?,
        var statusCode: Int = 0,
        var bytesTransferred: Long = 0L,
        var blocked: Boolean = false,
        var errorNote: String? = null
    ) {
        fun urlFor(remotePath: String, trailingSlash: Boolean): String {
            val effectivePath = buildEffectivePath(basePath, remotePath)
            return buildHttpsUrl(
                host = host,
                port = port,
                encodedPath = encodePath(effectivePath),
                trailingSlash = trailingSlash
            )
        }

        fun mapHttpFailure(code: Int): RemoteOpResult.Failure {
            val (errorCode, auditCode, message) = when (code) {
                HTTP_UNAUTHORIZED -> Triple(
                    RemoteErrorCode.AUTH_FAILED,
                    "AUTH_FAILED",
                    "WebDAV authentication failed"
                )
                HTTP_FORBIDDEN -> Triple(
                    RemoteErrorCode.PERMISSION_DENIED,
                    "PERMISSION_DENIED",
                    "WebDAV permission denied"
                )
                HTTP_NOT_FOUND -> Triple(
                    RemoteErrorCode.NOT_FOUND,
                    "NOT_FOUND",
                    "Remote path not found"
                )
                HTTP_METHOD_NOT_ALLOWED, HTTP_NOT_IMPLEMENTED -> Triple(
                    RemoteErrorCode.UNSUPPORTED,
                    "PROTOCOL_ERROR",
                    "WebDAV operation not supported by server"
                )
                HTTP_REQUEST_TIMEOUT, HTTP_GATEWAY_TIMEOUT -> Triple(
                    RemoteErrorCode.TIMEOUT,
                    "TIMEOUT",
                    "WebDAV request timed out"
                )
                HTTP_PAYLOAD_TOO_LARGE -> Triple(
                    RemoteErrorCode.SIZE_LIMIT_EXCEEDED,
                    "QUOTA_EXCEEDED",
                    "File exceeds server size limit"
                )
                else -> Triple(
                    RemoteErrorCode.IO_ERROR,
                    "IO_ERROR",
                    "WebDAV request failed (HTTP $code)"
                )
            }
            errorNote = auditCode
            return RemoteOpResult.Failure(errorCode, message)
        }
    }

    private inner class OpenHttpResponse(
        private val connection: HttpURLConnection,
        val statusCode: Int,
        val stream: InputStream?
    ) : AutoCloseable {
        fun readBodyBounded(maxBytes: Long): ByteArray {
            val input = stream ?: return ByteArray(0)
            val output = ByteArrayOutputStream()
            input.use {
                RemotePathSanitizer.copyBounded(
                    input = it,
                    output = output,
                    maxBytes = maxBytes
                )
            }
            return output.toByteArray()
        }

        override fun close() {
            try {
                stream?.close()
            } catch (_: Throwable) {
                // Closing best-effort stream on disconnect.
            } finally {
                releaseConnection(connection)
            }
        }
    }

    private class WebDavClientClosedException : IOException("WebDAV client is closed")

    private class RedirectBlockedException(
        val errorCode: RemoteErrorCode,
        val auditCode: String,
        val safeMessage: String
    ) : IOException(safeMessage)

    internal sealed class RedirectDecision {
        data class Follow(
            val targetUri: URI,
            val includeAuthorization: Boolean,
            val sameOrigin: Boolean
        ) : RedirectDecision()

        data class Blocked(
            val errorCode: RemoteErrorCode,
            val auditCode: String,
            val reason: String
        ) : RedirectDecision()
    }

    companion object {
        const val MAX_PROPFIND_BYTES: Long = 4L * 1024L * 1024L
        const val MAX_REDIRECTS: Int = 3
        private const val MAX_LISTING_ENTRIES = 10_000

        private const val OP_PROPFIND = "PROPFIND"
        private const val OP_GET = "GET"
        private const val OP_PUT = "PUT"
        private const val OP_MKCOL = "MKCOL"
        private const val OP_MOVE = "MOVE"
        private const val OP_DELETE = "DELETE"

        private const val XML_CONTENT_TYPE = "application/xml; charset=utf-8"
        private const val OCTET_STREAM_CONTENT_TYPE = "application/octet-stream"

        private const val HTTP_OK = 200
        private const val HTTP_MULTI_STATUS = 207
        private const val HTTP_SEE_OTHER = 303
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_METHOD_NOT_ALLOWED = 405
        private const val HTTP_REQUEST_TIMEOUT = 408
        private const val HTTP_PAYLOAD_TOO_LARGE = 413
        private const val HTTP_NOT_IMPLEMENTED = 501
        private const val HTTP_GATEWAY_TIMEOUT = 504

        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
        private val SENSITIVE_REDIRECT_HEADERS = setOf(
            "authorization",
            "cookie",
            "proxy-authorization",
            "destination"
        )
        private val UNRESERVED_EXTRA_CHARS = setOf('-', '.', '_', '~')
        private val HEX_DIGITS = "0123456789ABCDEF".toCharArray()

        private val DOCTYPE_OR_ENTITY_REGEX = Regex(
            pattern = """<!\s*(?:DOCTYPE|ENTITY)\b""",
            option = RegexOption.IGNORE_CASE
        )

        private val PROPFIND_MINIMAL_XML: ByteArray = (
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""
            ).toByteArray(StandardCharsets.UTF_8)

        private val PROPFIND_LIST_XML: ByteArray = (
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<d:propfind xmlns:d="DAV:">""" +
                """<d:prop>""" +
                """<d:resourcetype/>""" +
                """<d:displayname/>""" +
                """<d:getcontentlength/>""" +
                """<d:getlastmodified/>""" +
                """</d:prop>""" +
                """</d:propfind>"""
            ).toByteArray(StandardCharsets.UTF_8)

        private val BLOCKING_ENTITY_RESOLVER = EntityResolver { _, _ ->
            InputSource(StringReader(""))
        }

        private val STRICT_ERROR_HANDLER = object : ErrorHandler {
            override fun warning(exception: SAXParseException) {
                throw exception
            }

            override fun error(exception: SAXParseException) {
                throw exception
            }

            override fun fatalError(exception: SAXParseException) {
                throw exception
            }
        }

        /**
         * Normalizes [rawPath] via [RemotePathSanitizer.normalize] and UTF-8 percent-encodes
         * each path segment while preserving `/` separators.
         */
        internal fun encodePath(rawPath: String): String {
            val normalized = RemotePathSanitizer.normalize(rawPath)
            if (normalized == "/") return "/"
            val segments = normalized.split('/').filter { it.isNotEmpty() }
            return segments.joinToString(prefix = "/", separator = "/") { encodePathSegment(it) }
        }

        internal fun normalizeBasePath(rawBasePath: String): String {
            val validated = validateBasePath(rawBasePath)
            return RemotePathSanitizer.normalize(validated)
        }

        internal fun buildEffectivePath(basePath: String, remotePath: String): String {
            val normalizedBase = RemotePathSanitizer.normalize(basePath)
            val normalizedRemote = RemotePathSanitizer.normalize(remotePath)
            if (normalizedBase == "/") return normalizedRemote
            if (normalizedRemote == "/") return normalizedBase
            val combined = "$normalizedBase$normalizedRemote"
            return RemotePathSanitizer.normalize(combined)
        }

        internal fun buildHttpsUrl(
            host: String,
            port: Int,
            encodedPath: String,
            trailingSlash: Boolean = false
        ): String {
            val validHost = validateHost(host)
            val validPort = validatePort(port)
            val pathPart = when {
                encodedPath.isEmpty() || encodedPath == "/" -> "/"
                trailingSlash && !encodedPath.endsWith('/') -> "$encodedPath/"
                else -> encodedPath
            }
            val portSuffix = if (validPort == RemoteProtocol.WEBDAV.defaultPort) "" else ":$validPort"
            return "https://$validHost$portSuffix$pathPart"
        }

        /**
         * Validates a manual redirect target and decides whether `Authorization` may be preserved.
         * Never permits cleartext `http://` targets or HTTPS downgrades.
         */
        internal fun resolveRedirectDecision(
            currentUri: URI,
            locationHeader: String,
            hasAuthorizationHeader: Boolean
        ): RedirectDecision {
            val trimmed = locationHeader.trim()
            if (trimmed.isEmpty() || trimmed.any { it.code < 0x20 || it.code == 0x7F }) {
                return RedirectDecision.Blocked(
                    errorCode = RemoteErrorCode.CONNECTION_FAILED,
                    auditCode = "INVALID_RESPONSE",
                    reason = "Invalid redirect location header"
                )
            }
            val targetUri = try {
                currentUri.resolve(trimmed)
            } catch (_: IllegalArgumentException) {
                return RedirectDecision.Blocked(
                    errorCode = RemoteErrorCode.CONNECTION_FAILED,
                    auditCode = "INVALID_RESPONSE",
                    reason = "Malformed redirect URI"
                )
            }
            if (targetUri.rawUserInfo != null) {
                return RedirectDecision.Blocked(
                    errorCode = RemoteErrorCode.CONNECTION_FAILED,
                    auditCode = "INVALID_RESPONSE",
                    reason = "Redirect URI must not contain userinfo"
                )
            }
            val targetScheme = targetUri.scheme?.lowercase(Locale.ROOT)
            val currentScheme = currentUri.scheme?.lowercase(Locale.ROOT)
            if (targetScheme == "http" && currentScheme == "https") {
                return RedirectDecision.Blocked(
                    errorCode = RemoteErrorCode.PLAINTEXT_BLOCKED,
                    auditCode = "PLAINTEXT_BLOCKED",
                    reason = "HTTPS to HTTP redirect downgrade is blocked"
                )
            }
            if (targetScheme != "https") {
                return RedirectDecision.Blocked(
                    errorCode = if (targetScheme == "http") {
                        RemoteErrorCode.PLAINTEXT_BLOCKED
                    } else {
                        RemoteErrorCode.CONNECTION_FAILED
                    },
                    auditCode = if (targetScheme == "http") "PLAINTEXT_BLOCKED" else "PROTOCOL_ERROR",
                    reason = "Redirect target must use HTTPS"
                )
            }
            if (targetUri.host.isNullOrBlank()) {
                return RedirectDecision.Blocked(
                    errorCode = RemoteErrorCode.CONNECTION_FAILED,
                    auditCode = "INVALID_RESPONSE",
                    reason = "Redirect URI is missing host"
                )
            }
            val sameOrigin = isSameOrigin(currentUri, targetUri)
            if (!sameOrigin && isBlockedCrossOriginRedirectHost(targetUri.host)) {
                return RedirectDecision.Blocked(
                    errorCode = RemoteErrorCode.CONNECTION_FAILED,
                    auditCode = "REDIRECT_BLOCKED",
                    reason = "Cross-origin redirect to local or link-local address is blocked"
                )
            }
            return RedirectDecision.Follow(
                targetUri = targetUri,
                includeAuthorization = hasAuthorizationHeader && sameOrigin,
                sameOrigin = sameOrigin
            )
        }

        private fun isBlockedCrossOriginRedirectHost(rawHost: String): Boolean {
            val host = rawHost.trim().removePrefix("[").removeSuffix("]").lowercase(Locale.ROOT)
            if (host == "localhost" || host == "0.0.0.0" || host == "::" || host == "::1") {
                return true
            }
            if (isBlockedIpv4Literal(host)) {
                return true
            }
            if (':' in host) {
                val normalized = host.substringBefore('%')
                if (normalized == "0:0:0:0:0:0:0:1" || normalized == "0:0:0:0:0:0:0:0") return true
                if (normalized.startsWith("fe8") ||
                    normalized.startsWith("fe9") ||
                    normalized.startsWith("fea") ||
                    normalized.startsWith("feb") ||
                    normalized.startsWith("fc") ||
                    normalized.startsWith("fd")
                ) {
                    return true
                }
                val mappedIpv4 = extractIpv4MappedAddress(normalized)
                if (mappedIpv4 != null && isBlockedIpv4Literal(mappedIpv4)) {
                    return true
                }
            }
            return false
        }

        private fun isBlockedIpv4Literal(host: String): Boolean {
            val octets = host.split('.')
            if (octets.size != 4 || !octets.all { part -> part.isNotEmpty() && part.all { it in '0'..'9' } }) {
                return false
            }
            val first = octets[0].toIntOrNull() ?: return false
            val second = octets[1].toIntOrNull() ?: return false
            return first == 127 ||
                first == 10 ||
                first == 0 ||
                (first == 169 && second == 254) ||
                (first == 172 && second in 16..31) ||
                (first == 192 && second == 168)
        }

        private fun extractIpv4MappedAddress(normalizedIpv6: String): String? {
            val lower = normalizedIpv6.lowercase(Locale.ROOT)
            val prefixDotted = listOf("::ffff:", "0:0:0:0:0:ffff:", "0000:0000:0000:0000:0000:ffff:")
            for (prefix in prefixDotted) {
                if (lower.startsWith(prefix)) {
                    val tail = lower.removePrefix(prefix)
                    if ('.' in tail) return tail
                    val hexParts = tail.split(':')
                    if (hexParts.size == 2) {
                        val hi = hexParts[0].toIntOrNull(16) ?: return null
                        val lo = hexParts[1].toIntOrNull(16) ?: return null
                        if (hi in 0..0xFFFF && lo in 0..0xFFFF) {
                            return "${(hi ushr 8) and 0xFF}.${hi and 0xFF}.${(lo ushr 8) and 0xFF}.${lo and 0xFF}"
                        }
                    }
                }
            }
            return null
        }

        internal fun buildAuthorizationHeader(
            authMode: RemoteAuthMode,
            username: String,
            secret: RemoteSecret?
        ): String? {
            return when (authMode) {
                RemoteAuthMode.GUEST -> null
                RemoteAuthMode.PASSWORD -> {
                    val password = secret?.password
                        ?: throw IllegalArgumentException("Password is required for PASSWORD auth mode")
                    buildBasicAuthHeader(username, password)
                }
                RemoteAuthMode.BEARER_TOKEN -> {
                    val token = secret?.token
                        ?: throw IllegalArgumentException("Token is required for BEARER_TOKEN auth mode")
                    buildBearerAuthHeader(token)
                }
                RemoteAuthMode.SSH_KEY -> {
                    throw IllegalArgumentException("SSH_KEY auth mode is not supported for WebDAV")
                }
            }
        }

        internal fun buildBasicAuthHeader(username: String, password: CharArray): String {
            require(':' !in username) { "WebDAV username must not contain ':'" }
            require(username.none { it.code < 0x20 || it.code == 0x7F }) {
                "WebDAV username must not contain control characters"
            }
            require(password.none { it.code < 0x20 || it.code == 0x7F }) {
                "WebDAV password must not contain control characters"
            }

            val userChars = username.toCharArray()
            val combined = CharArray(userChars.size + 1 + password.size)
            var byteBuffer: java.nio.ByteBuffer? = null
            var credentialBytes: ByteArray? = null
            return try {
                userChars.copyInto(combined, destinationOffset = 0)
                combined[userChars.size] = ':'
                password.copyInto(combined, destinationOffset = userChars.size + 1)

                val encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(combined))
                byteBuffer = encoded
                val creds = ByteArray(encoded.remaining())
                credentialBytes = creds
                encoded.get(creds)
                "Basic " + Base64.getEncoder().encodeToString(creds)
            } finally {
                combined.fill('\u0000')
                userChars.fill('\u0000')
                credentialBytes?.fill(0)
                byteBuffer?.let { buf ->
                    if (buf.hasArray()) {
                        buf.array().fill(0)
                    }
                }
            }
        }

        internal fun buildBearerAuthHeader(token: CharArray): String {
            require(token.isNotEmpty()) { "Bearer token must not be empty" }
            require(token.none { it.code < 0x20 || it.code == 0x7F || it.isWhitespace() }) {
                "Bearer token contains invalid characters"
            }
            return "Bearer " + String(token)
        }

        /**
         * Parses a WebDAV `PROPFIND` multistatus XML payload with strict XXE protections
         * and a [MAX_PROPFIND_BYTES] size limit.
         */
        internal fun parsePropfindXml(
            xml: String,
            requestPath: String,
            basePath: String = "/",
            skipSelf: Boolean = true
        ): List<RemoteEntry> {
            return parsePropfindXml(
                xmlBytes = xml.toByteArray(StandardCharsets.UTF_8),
                requestPath = requestPath,
                basePath = basePath,
                skipSelf = skipSelf
            )
        }

        internal fun parsePropfindXml(
            xmlBytes: ByteArray,
            requestPath: String,
            basePath: String = "/",
            skipSelf: Boolean = true
        ): List<RemoteEntry> {
            if (xmlBytes.size.toLong() > MAX_PROPFIND_BYTES) {
                throw RemoteSizeLimitExceededException("PROPFIND response exceeds maximum size")
            }
            val xmlText = String(xmlBytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
            if (DOCTYPE_OR_ENTITY_REGEX.containsMatchIn(xmlText)) {
                throw IOException("Disallowed DOCTYPE or ENTITY declaration in PROPFIND XML")
            }

            val document = parseXmlDocumentSecurely(xmlText)
            val normalizedSelfPath = normalizeComparablePath(requestPath)
            val normalizedBasePath = normalizeComparablePath(basePath)
            val responses = findChildElementsByLocalName(document.documentElement, "response")
            val entries = ArrayList<RemoteEntry>(responses.size)

            for (responseEl in responses) {
                if (entries.size >= MAX_LISTING_ENTRIES) {
                    throw RemoteSizeLimitExceededException("WebDAV directory listing exceeded entry limit")
                }
                val hrefRaw = findFirstChildText(responseEl, "href")?.trim().orEmpty()
                if (hrefRaw.isEmpty()) continue

                val decodedPath = extractDecodedPath(hrefRaw) ?: continue
                if (!isSafeDecodedPath(decodedPath)) continue

                val comparableEntryPath = normalizeComparablePath(decodedPath)
                if (skipSelf && comparableEntryPath == normalizedSelfPath) {
                    continue
                }

                val propEl = selectBestPropElement(responseEl)
                val resourceTypeEl = propEl?.let { findFirstChildElement(it, "resourcetype") }
                val isDirectory = resourceTypeEl != null &&
                    findFirstChildElement(resourceTypeEl, "collection") != null

                val displayName = propEl
                    ?.let { findFirstChildText(it, "displayname") }
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: deriveNameFromPath(decodedPath)

                val sizeBytes = if (isDirectory) {
                    0L
                } else {
                    propEl
                        ?.let { findFirstChildText(it, "getcontentlength") }
                        ?.trim()
                        ?.toLongOrNull()
                        ?.coerceAtLeast(0L)
                        ?: 0L
                }

                val modifiedAtMillis = propEl
                    ?.let { findFirstChildText(it, "getlastmodified") }
                    ?.trim()
                    ?.let(::parseHttpDateMillis)
                    ?: 0L

                val relativePath = stripBasePathPrefix(comparableEntryPath, normalizedBasePath)
                entries.add(
                    RemoteEntry(
                        name = displayName,
                        path = relativePath,
                        isDirectory = isDirectory,
                        sizeBytes = sizeBytes,
                        modifiedAtMillis = modifiedAtMillis
                    )
                )
            }
            return entries
        }

        private fun parseXmlDocumentSecurely(xmlText: String): Document {
            val factory = createSecureDocumentBuilderFactory()
            return try {
                val builder = factory.newDocumentBuilder()
                builder.setEntityResolver(BLOCKING_ENTITY_RESOLVER)
                builder.setErrorHandler(STRICT_ERROR_HANDLER)
                val source = InputSource(StringReader(xmlText))
                source.encoding = StandardCharsets.UTF_8.name()
                builder.parse(source)
            } catch (e: ParserConfigurationException) {
                throw IOException("Failed to configure secure XML parser", e)
            } catch (e: SAXException) {
                throw IOException("Invalid or disallowed XML in PROPFIND response", e)
            }
        }

        private fun createSecureDocumentBuilderFactory(): DocumentBuilderFactory {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = true
            factory.isValidating = false
            factory.isXIncludeAware = false
            factory.isExpandEntityReferences = false

            // Always apply all XXE protections; guard optional features that Android's Expat/Harmony
            // DOM implementation does not recognize, while relying on DOCTYPE pre-rejection as well.
            trySetFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
            trySetFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
            trySetFeature(factory, "http://xml.org/sax/features/external-general-entities", false)
            trySetFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false)
            trySetFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            trySetAttribute(factory, "http://javax.xml.XMLConstants/property/accessExternalDTD", "")
            trySetAttribute(factory, "http://javax.xml.XMLConstants/property/accessExternalSchema", "")
            return factory
        }

        private fun trySetFeature(factory: DocumentBuilderFactory, name: String, value: Boolean) {
            try {
                factory.setFeature(name, value)
            } catch (_: ParserConfigurationException) {
                // Not supported by every XML parser backend (e.g., older Android DOM implementations).
            }
        }

        private fun trySetAttribute(factory: DocumentBuilderFactory, name: String, value: String) {
            try {
                factory.setAttribute(name, value)
            } catch (_: IllegalArgumentException) {
                // Not supported by every XML parser backend.
            }
        }

        private fun selectBestPropElement(responseEl: Element): Element? {
            val propstats = findChildElementsByLocalName(responseEl, "propstat")
            var fallback: Element? = null
            for (propstat in propstats) {
                val prop = findFirstChildElement(propstat, "prop") ?: continue
                if (fallback == null) {
                    fallback = prop
                }
                val status = findFirstChildText(propstat, "status")?.trim().orEmpty()
                if (" 200 " in " $status " || status.endsWith(" 200")) {
                    return prop
                }
            }
            return fallback
        }

        private fun findChildElementsByLocalName(parent: Element?, localName: String): List<Element> {
            if (parent == null) return emptyList()
            val result = ArrayList<Element>()
            val children = parent.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i)
                if (node.nodeType == Node.ELEMENT_NODE && matchesLocalName(node, localName)) {
                    result.add(node as Element)
                }
            }
            return result
        }

        private fun findFirstChildElement(parent: Element, localName: String): Element? {
            val children = parent.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i)
                if (node.nodeType == Node.ELEMENT_NODE && matchesLocalName(node, localName)) {
                    return node as Element
                }
            }
            return null
        }

        private fun findFirstChildText(parent: Element, localName: String): String? {
            return findFirstChildElement(parent, localName)?.textContent
        }

        private fun matchesLocalName(node: Node, target: String): Boolean {
            val name = node.localName ?: node.nodeName?.substringAfter(':') ?: return false
            return name.equals(target, ignoreCase = true)
        }

        private fun extractDecodedPath(href: String): String? {
            val rawPath = try {
                val uri = URI(href)
                uri.rawPath?.takeIf { it.isNotEmpty() } ?: href
            } catch (_: URISyntaxException) {
                href.substringBefore('?').substringBefore('#')
            }
            // Preserve literal '+' characters before URLDecoder (application/x-www-form-urlencoded).
            val safeForDecoder = rawPath.replace("+", "%2B")
            return try {
                URLDecoder.decode(safeForDecoder, StandardCharsets.UTF_8.name())
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun isSafeDecodedPath(decodedPath: String): Boolean {
            if (decodedPath.contains('\\')) return false
            if (decodedPath.any { it.code < 0x20 || it.code == 0x7F }) return false
            return decodedPath.split('/').none { it == ".." }
        }

        private fun normalizeComparablePath(rawPath: String): String {
            val trimmed = rawPath.trim().trimEnd('/')
            if (trimmed.isEmpty()) return "/"
            val withLeadingSlash = if (trimmed.startsWith('/')) trimmed else "/$trimmed"
            return try {
                RemotePathSanitizer.normalize(withLeadingSlash)
            } catch (_: IllegalArgumentException) {
                withLeadingSlash
            }
        }

        private fun stripBasePathPrefix(entryPath: String, basePath: String): String {
            if (basePath == "/") return entryPath
            if (entryPath == basePath) return "/"
            val prefix = "$basePath/"
            return if (entryPath.startsWith(prefix)) {
                "/" + entryPath.removePrefix(prefix)
            } else {
                entryPath
            }
        }

        private fun deriveNameFromPath(decodedPath: String): String {
            val trimmed = decodedPath.trimEnd('/')
            val lastSlash = trimmed.lastIndexOf('/')
            return if (lastSlash >= 0) trimmed.substring(lastSlash + 1) else trimmed
        }

        private fun parseHttpDateMillis(rawDate: String): Long {
            if (rawDate.isEmpty()) return 0L
            return try {
                DateTimeFormatter.RFC_1123_DATE_TIME.parse(rawDate, Instant::from).toEpochMilli()
            } catch (_: DateTimeParseException) {
                try {
                    OffsetDateTime.parse(rawDate, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
                } catch (_: DateTimeParseException) {
                    try {
                        Instant.parse(rawDate).toEpochMilli()
                    } catch (_: DateTimeParseException) {
                        0L
                    }
                }
            }
        }

        private fun encodePathSegment(segment: String): String {
            val bytes = segment.toByteArray(StandardCharsets.UTF_8)
            val result = StringBuilder(bytes.size)
            for (b in bytes) {
                val value = b.toInt() and 0xFF
                val ch = value.toChar()
                if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in UNRESERVED_EXTRA_CHARS) {
                    result.append(ch)
                } else {
                    result.append('%')
                    result.append(HEX_DIGITS[value ushr 4])
                    result.append(HEX_DIGITS[value and 0x0F])
                }
            }
            return result.toString()
        }

        private fun parseStrictHttpsUri(rawUrl: String): URI {
            val uri = try {
                URI(rawUrl)
            } catch (_: URISyntaxException) {
                throw RedirectBlockedException(
                    errorCode = RemoteErrorCode.INVALID_PATH,
                    auditCode = "INVALID_HOST",
                    safeMessage = "Malformed WebDAV URL"
                )
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "https") {
                throw RedirectBlockedException(
                    errorCode = RemoteErrorCode.PLAINTEXT_BLOCKED,
                    auditCode = "PLAINTEXT_BLOCKED",
                    safeMessage = "Cleartext WebDAV URL is blocked"
                )
            }
            if (uri.rawUserInfo != null) {
                throw RedirectBlockedException(
                    errorCode = RemoteErrorCode.CONNECTION_FAILED,
                    auditCode = "INVALID_HOST",
                    safeMessage = "WebDAV URL must not contain userinfo"
                )
            }
            if (uri.host.isNullOrBlank()) {
                throw RedirectBlockedException(
                    errorCode = RemoteErrorCode.INVALID_PATH,
                    auditCode = "INVALID_HOST",
                    safeMessage = "WebDAV URL missing host"
                )
            }
            return uri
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

        private fun extractLocationHeader(connection: HttpURLConnection): String? {
            return connection.getHeaderField("Location")?.trim()?.takeIf { it.isNotEmpty() }
        }

        private fun validateHeaderPair(name: String, value: String) {
            require(name.isNotBlank() && name.none { it.code < 0x20 || it.code == 0x7F }) {
                "Invalid HTTP header name"
            }
            require(value.none { it.code < 0x20 || it.code == 0x7F }) {
                "Invalid HTTP header value"
            }
        }
    }
}
