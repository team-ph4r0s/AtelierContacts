package team.pharos.sync.providers

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.sync.engine.RemoteConflictException
import team.pharos.sync.engine.RemoteDownload
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.network.redactSensitiveUrlAndText
import java.io.Closeable
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale

/**
 * Canonical WebDAV server presets shared across the provider and setup UI.
 *
 * Every preset defaults to HTTPS and the standard `PharosSuite` collection folder.
 */
enum class WebDavPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val suggestedFolder: String = DEFAULT_SUGGESTED_FOLDER,
    val defaultUrl: String = baseUrl,
    val defaultFolder: String = "/$suggestedFolder"
) {
    NEXTCLOUD("nextcloud", "Nextcloud", "https://your-server.example/remote.php/dav/files/USERNAME/"),
    OWNCLOUD("owncloud", "ownCloud", "https://your-server.example/remote.php/webdav/"),
    YANDEX_WEBDAV("yandex_webdav", "Yandex Disk WebDAV", "https://webdav.yandex.ru/"),
    KOOFR("koofr", "Koofr", "https://app.koofr.net/dav/Koofr/"),
    HETZNER("hetzner", "Hetzner Storage Box", "https://uXXXXX.your-storagebox.de/"),
    CUSTOM("custom", "Custom HTTPS WebDAV", "https://", defaultUrl = "");

    val isCustom: Boolean
        get() = this == CUSTOM

    companion object {
        const val DEFAULT_SUGGESTED_FOLDER: String = "PharosSuite"

        fun fromId(rawId: String?): WebDavPreset {
            val normalized = rawId?.trim()?.lowercase(Locale.ROOT) ?: return CUSTOM
            if (normalized == "yandex") return YANDEX_WEBDAV
            return entries.firstOrNull { it.id == normalized } ?: CUSTOM
        }

        fun resolveFromUrl(rawUrl: String): WebDavPreset {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return CUSTOM
            return entries.firstOrNull { preset ->
                !preset.isCustom && trimmed.equals(preset.baseUrl.trimEnd('/'), ignoreCase = true)
            } ?: CUSTOM
        }
    }
}

val DEFAULT_WEBDAV_PRESETS: List<WebDavPreset> = WebDavPreset.entries

/**
 * Wipeable Basic-auth credential container for WebDAV requests.
 *
 * Keeps username, password, and the pre-encoded Authorization header exclusively
 * in mutable [CharArray] buffers and overwrites all buffers on [close].
 */
class WebDavCredentials(
    username: String,
    password: CharArray
) : Closeable {
    private val lock = Any()
    private val usernameChars: CharArray
    private val passwordChars: CharArray
    private val authHeaderChars: CharArray

    @Volatile
    private var closed: Boolean = false

    init {
        val userCopy = username.toCharArray()
        val passCopy = password.copyOf()
        val encodedHeader = try {
            validateCredentialChars(userCopy, passCopy)
            encodeBasicAuthHeaderChars(userCopy, passCopy)
        } catch (t: Throwable) {
            userCopy.fill('\u0000')
            passCopy.fill('\u0000')
            throw t
        }
        usernameChars = userCopy
        passwordChars = passCopy
        authHeaderChars = encodedHeader
    }

    val isClosed: Boolean
        get() = closed

    fun <T> useAuthorizationHeaderChars(block: (CharArray) -> T): T {
        val ephemeralHeader = synchronized(lock) {
            check(!closed) { "WebDAV credentials have been closed" }
            authHeaderChars.copyOf()
        }
        return try {
            block(ephemeralHeader)
        } finally {
            ephemeralHeader.fill('\u0000')
        }
    }

    internal fun isBufferWiped(): Boolean = synchronized(lock) {
        closed &&
            usernameChars.all { it == '\u0000' } &&
            passwordChars.all { it == '\u0000' } &&
            authHeaderChars.all { it == '\u0000' }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            usernameChars.fill('\u0000')
            passwordChars.fill('\u0000')
            authHeaderChars.fill('\u0000')
        }
    }

    override fun toString(): String =
        "WebDavCredentials(username=[REDACTED], password=[REDACTED], closed=$closed)"

    companion object {
        private val BASIC_AUTH_PREFIX = "Basic ".toCharArray()

        internal fun validateCredentialChars(usernameChars: CharArray, passwordChars: CharArray) {
            require(':' !in usernameChars) { "WebDAV username must not contain ':'" }
            require(usernameChars.none(::isControlChar)) { "WebDAV username must not contain control characters" }
            require(passwordChars.none(::isControlChar)) { "WebDAV password must not contain control characters" }
        }

        private fun isControlChar(ch: Char): Boolean = ch.code < 0x20 || ch.code == 0x7F

        internal fun encodeBasicAuthHeaderChars(
            usernameChars: CharArray,
            passwordChars: CharArray
        ): CharArray {
            validateCredentialChars(usernameChars, passwordChars)
            val combined = CharArray(usernameChars.size + 1 + passwordChars.size)
            usernameChars.copyInto(combined, destinationOffset = 0)
            combined[usernameChars.size] = ':'
            passwordChars.copyInto(combined, destinationOffset = usernameChars.size + 1)

            val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(combined))
            val credentialBytes = ByteArray(byteBuffer.remaining())
            byteBuffer.get(credentialBytes)
            var encodedBytes: ByteArray? = null

            return try {
                val b64 = Base64.getEncoder().encode(credentialBytes)
                encodedBytes = b64
                val headerChars = CharArray(BASIC_AUTH_PREFIX.size + b64.size)
                BASIC_AUTH_PREFIX.copyInto(headerChars, destinationOffset = 0)
                for (i in b64.indices) {
                    headerChars[BASIC_AUTH_PREFIX.size + i] = (b64[i].toInt() and 0xFF).toChar()
                }
                headerChars
            } finally {
                combined.fill('\u0000')
                credentialBytes.fill(0)
                encodedBytes?.fill(0)
                if (byteBuffer.hasArray()) {
                    byteBuffer.array().fill(0)
                }
            }
        }
    }
}

data class WebDavConfig(
    val baseUrl: String,
    val folderPath: String = WebDavPreset.DEFAULT_SUGGESTED_FOLDER,
    val username: String,
    val password: CharArray,
    val allowInsecureLocalLan: Boolean = false
) : Closeable {
    internal fun isPasswordWiped(): Boolean = password.all { it == '\u0000' }

    override fun close() {
        password.fill('\u0000')
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WebDavConfig) return false
        return baseUrl == other.baseUrl &&
            folderPath == other.folderPath &&
            username == other.username &&
            password.contentEquals(other.password) &&
            allowInsecureLocalLan == other.allowInsecureLocalLan
    }

    override fun hashCode(): Int {
        var result = baseUrl.hashCode()
        result = 31 * result + folderPath.hashCode()
        result = 31 * result + username.hashCode()
        result = 31 * result + password.contentHashCode()
        result = 31 * result + allowInsecureLocalLan.hashCode()
        return result
    }

    override fun toString(): String {
        return "WebDavConfig(baseUrl=${redactSensitiveUrlAndText(baseUrl)}, folderPath=$folderPath, " +
            "username=${if (username.isEmpty()) "<empty>" else "***"}, " +
            "password=[REDACTED], allowInsecureLocalLan=$allowInsecureLocalLan)"
    }
}

data class WebDavFileEntry(
    val name: String,
    val href: String,
    val contentLength: Long? = null,
    val isCollection: Boolean = false,
    val lastModified: String? = null,
    val etag: String? = null
)

/**
 * Native RFC 4918 WebDAV sync provider for encrypted `PHAR02` snapshots.
 *
 * All outbound requests pass through [PharosHttpClient] with `providerType = "WEBDAV"`,
 * enforcing user consent, [HostAllowlist] restrictions, redirect checks, and metadata-only
 * audit logging. Plaintext HTTP is rejected unless both [WebDavConfig.allowInsecureLocalLan]
 * and [HostAllowlist.allowInsecureLocalLan] are enabled for an RFC 1918 or loopback host.
 */
class WebDavSyncProvider(
    config: WebDavConfig,
    private val allowlist: HostAllowlist = HostAllowlist(
        allowInsecureLocalLan = config.allowInsecureLocalLan
    ),
    private val httpClient: PharosHttpClient = PharosHttpClient(allowlist = allowlist),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SyncRemoteStorage, Closeable {

    private val baseUri: URI = parseAndValidateBaseUrl(config.baseUrl)
    private val folderSegments: List<String> = parseAndValidateFolderPath(config.folderPath)
    private val collectionUrl: String = buildCollectionUrl(baseUri, folderSegments)
    private val collectionPath: String = normalizeCollectionPath(URI(collectionUrl).rawPath)
    private val credentials: WebDavCredentials = WebDavCredentials(
        username = config.username,
        password = config.password
    )

    init {
        try {
            registerHostIfPermitted(baseUri, config.allowInsecureLocalLan)
        } catch (t: Throwable) {
            credentials.close()
            throw t
        }
    }

    val isClosed: Boolean
        get() = credentials.isClosed

    override fun close() {
        credentials.close()
    }

    internal fun areCredentialsWiped(): Boolean = credentials.isBufferWiped()

    override fun toString(): String =
        "WebDavSyncProvider(endpoint=${redactSensitiveUrlAndText(collectionUrl)}, closed=$isClosed)"

    override suspend fun downloadLatest(remoteKey: String): ByteArray? =
        downloadLatestVersioned(remoteKey)?.bytes

    override suspend fun downloadLatestVersioned(remoteKey: String): RemoteDownload? =
        withContext(ioDispatcher) {
            val segments = validateNestedRemoteKey(remoteKey)
            val response = executeDavRequest(
                method = "GET",
                url = buildFileUrl(segments)
            )
            when (response.statusCode) {
                in 200..299 -> {
                    val etag = response.headers.entries
                        .firstOrNull { (name, _) -> name.equals("ETag", ignoreCase = true) }
                        ?.value
                        ?.firstOrNull { it.isNotBlank() }
                        ?.trim()
                        ?.takeIf { '\r' !in it && '\n' !in it }
                    RemoteDownload(bytes = response.body, versionTag = etag)
                }
                HTTP_NOT_FOUND -> null
                else -> throw IOException("WebDAV download failed (HTTP ${response.statusCode})")
            }
        }

    override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean =
        uploadIfMatch(remoteKey, encryptedBytes, expectedVersionTag = null)

    override suspend fun uploadIfMatch(
        remoteKey: String,
        encryptedBytes: ByteArray,
        expectedVersionTag: String?
    ): Boolean =
        withContext(ioDispatcher) {
            val segments = validateNestedRemoteKey(remoteKey)
            val targetUrl = buildFileUrl(segments)
            val conditionalHeaders = expectedVersionTag
                ?.trim()
                ?.takeIf { it.isNotEmpty() && '\r' !in it && '\n' !in it }
                ?.let { mapOf("If-Match" to it) }
                ?: emptyMap()
            val firstAttempt = executeDavRequest(
                method = "PUT",
                url = targetUrl,
                headers = conditionalHeaders,
                body = encryptedBytes,
                contentType = OCTET_STREAM_CONTENT_TYPE
            )
            if (firstAttempt.statusCode == HTTP_PRECONDITION_FAILED) {
                throw RemoteConflictException("WebDAV snapshot ETag mismatch (HTTP 412)")
            }
            if (firstAttempt.statusCode in 200..299) {
                return@withContext true
            }
            if (firstAttempt.statusCode == HTTP_CONFLICT || firstAttempt.statusCode == HTTP_NOT_FOUND) {
                if (!ensureCollectionInternal(segments.dropLast(1))) {
                    return@withContext false
                }
                val retry = executeDavRequest(
                    method = "PUT",
                    url = targetUrl,
                    headers = conditionalHeaders,
                    body = encryptedBytes,
                    contentType = OCTET_STREAM_CONTENT_TYPE
                )
                if (retry.statusCode == HTTP_PRECONDITION_FAILED) {
                    throw RemoteConflictException("WebDAV snapshot ETag mismatch (HTTP 412)")
                }
                return@withContext retry.statusCode in 200..299
            }
            false
        }

    suspend fun testConnection(): Result<Boolean> = withContext(ioDispatcher) {
        try {
            val response = executeDavRequest(
                method = "PROPFIND",
                url = collectionUrl,
                headers = mapOf("Depth" to "0"),
                body = PROPFIND_REQUEST_XML,
                contentType = XML_CONTENT_TYPE
            )
            when (response.statusCode) {
                HTTP_OK, HTTP_MULTI_STATUS -> Result.success(true)
                HTTP_NOT_FOUND -> Result.success(false)
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> {
                    Result.failure(IOException("WebDAV authentication failed (HTTP ${response.statusCode})"))
                }
                else -> {
                    Result.failure(IOException("WebDAV connection check failed (HTTP ${response.statusCode})"))
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(e)
        }
    }

    suspend fun ensureCollection(): Boolean = withContext(ioDispatcher) {
        ensureCollectionInternal()
    }

    suspend fun listFiles(): List<WebDavFileEntry> = withContext(ioDispatcher) {
        val response = executeDavRequest(
            method = "PROPFIND",
            url = collectionUrl,
            headers = mapOf("Depth" to "1"),
            body = PROPFIND_REQUEST_XML,
            contentType = XML_CONTENT_TYPE
        )
        when (response.statusCode) {
            HTTP_NOT_FOUND -> return@withContext emptyList()
            HTTP_OK, HTTP_MULTI_STATUS -> {
                val xml = response.body.toString(StandardCharsets.UTF_8)
                parseMultiStatusXml(xml, selfCollectionPath = collectionPath)
            }
            else -> throw IOException("WebDAV PROPFIND failed (HTTP ${response.statusCode})")
        }
    }

    suspend fun deleteFile(remoteKey: String): Boolean = withContext(ioDispatcher) {
        val segments = validateNestedRemoteKey(remoteKey)
        val response = executeDavRequest(
            method = "DELETE",
            url = buildFileUrl(segments)
        )
        response.statusCode in 200..299
    }

    private fun ensureCollectionInternal(extraSegments: List<String> = emptyList()): Boolean {
        val allSegments = if (extraSegments.isEmpty()) folderSegments else folderSegments + extraSegments
        if (allSegments.isEmpty()) return true
        val prefix = StringBuilder(normalizeBaseUrl(baseUri))
        for (segment in allSegments) {
            prefix.append('/').append(encodePathSegment(segment))
            val response = executeDavRequest(method = "MKCOL", url = "$prefix/")
            if (response.statusCode !in MKCOL_SUCCESS_CODES) return false
        }
        return true
    }

    private fun executeDavRequest(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        contentType: String? = null
    ): HttpResponse {
        return credentials.useAuthorizationHeaderChars { authHeaderChars ->
            val requestHeaders = LinkedHashMap<String, String>(headers.size + 1).apply {
                putAll(headers)
                put("Authorization", String(authHeaderChars))
            }
            try {
                httpClient.execute(
                    HttpRequest(
                        method = method,
                        url = url,
                        headers = requestHeaders,
                        body = body,
                        contentType = contentType,
                        providerType = PROVIDER_TYPE
                    )
                )
            } finally {
                requestHeaders.remove("Authorization")
            }
        }
    }

    private fun buildFileUrl(segments: List<String>): String {
        return collectionUrl + segments.joinToString(separator = "/") { encodePathSegment(it) }
    }

    private fun registerHostIfPermitted(uri: URI, configAllowsLocalLan: Boolean) {
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return
        val host = uri.host?.lowercase(Locale.ROOT) ?: return
        val isAllowedScheme = scheme == "https" || (
            scheme == "http" &&
                configAllowsLocalLan &&
                allowlist.allowInsecureLocalLan &&
                HostAllowlist.isPrivateOrLoopbackHost(host)
            )
        if (isAllowedScheme) {
            allowlist.allowCustomWebDavHost(host)
        }
    }

    companion object {
        const val PROVIDER_TYPE = "WEBDAV"

        private const val OCTET_STREAM_CONTENT_TYPE = "application/octet-stream"
        private const val XML_CONTENT_TYPE = "application/xml; charset=utf-8"

        private const val HTTP_OK = 200
        private const val HTTP_CREATED = 201
        private const val HTTP_NO_CONTENT = 204
        private const val HTTP_MULTI_STATUS = 207
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_METHOD_NOT_ALLOWED = 405
        private const val HTTP_CONFLICT = 409
        private const val HTTP_PRECONDITION_FAILED = 412

        private const val MAX_PROPFIND_XML_CHARS = 4 * 1024 * 1024
        private const val MAX_REMOTE_KEY_LENGTH = 255
        private const val MAX_NESTED_REMOTE_KEY_LENGTH = 512

        private val MKCOL_SUCCESS_CODES = setOf(
            HTTP_OK, HTTP_CREATED, HTTP_NO_CONTENT, HTTP_METHOD_NOT_ALLOWED
        )
        private val PROPFIND_REQUEST_XML: ByteArray = (
            """<?xml version="1.0" encoding="utf-8"?>""" +
                """<d:propfind xmlns:d="DAV:"><d:prop>""" +
                """<d:resourcetype/><d:displayname/><d:getcontentlength/><d:getlastmodified/><d:getetag/>""" +
                """</d:prop></d:propfind>"""
            ).toByteArray(StandardCharsets.UTF_8)

        private val DOCTYPE_OR_ENTITY_REGEX = Regex("""<!\s*(?:DOCTYPE|ENTITY)\b""", RegexOption.IGNORE_CASE)
        private val RESPONSE_TAG_REGEX = tagRegex("response")
        private val PROPSTAT_TAG_REGEX = tagRegex("propstat")
        private val STATUS_TAG_REGEX = tagRegex("status")
        private val HREF_TAG_REGEX = tagRegex("href")
        private val DISPLAY_NAME_TAG_REGEX = tagRegex("displayname")
        private val RESOURCE_TYPE_TAG_REGEX = tagRegex("resourcetype")
        private val COLLECTION_TAG_REGEX = Regex("""<(?:[a-zA-Z0-9_-]+:)?collection\b""", RegexOption.IGNORE_CASE)
        private val CONTENT_LENGTH_TAG_REGEX = tagRegex("getcontentlength")
        private val LAST_MODIFIED_TAG_REGEX = tagRegex("getlastmodified")
        private val ETAG_TAG_REGEX = tagRegex("getetag")
        private val NUMERIC_ENTITY_REGEX = Regex("""&#(x[0-9a-fA-F]+|[0-9]+);""")
        private val ENCODED_TRAVERSAL_REGEX = Regex("""%(?:2f|5c)|%2e%2e""", RegexOption.IGNORE_CASE)

        fun validateRemoteKey(remoteKey: String): String {
            require(remoteKey.isNotEmpty() && remoteKey.length <= MAX_REMOTE_KEY_LENGTH) {
                "Remote key must be non-empty and at most $MAX_REMOTE_KEY_LENGTH characters"
            }
            require(remoteKey.trim() == remoteKey) { "Remote key must not have leading or trailing whitespace" }
            require(remoteKey != "." && ".." !in remoteKey) { "Remote key must not contain path traversal segments" }
            require('/' !in remoteKey && '\\' !in remoteKey) { "Remote key must not contain path separators" }
            require('?' !in remoteKey && '#' !in remoteKey) { "Remote key must not contain query or fragment delimiters" }
            require(!ENCODED_TRAVERSAL_REGEX.containsMatchIn(remoteKey)) {
                "Remote key must not contain encoded path separators or traversal"
            }
            require(remoteKey.none { it.code < 0x20 || it.code == 0x7F }) {
                "Remote key must not contain control characters"
            }
            return remoteKey
        }

        internal fun validateNestedRemoteKey(remoteKey: String): List<String> {
            require(remoteKey.isNotEmpty() && remoteKey.length <= MAX_NESTED_REMOTE_KEY_LENGTH) {
                "Remote key must be non-empty and at most $MAX_NESTED_REMOTE_KEY_LENGTH characters"
            }
            require(!remoteKey.startsWith('/') && !remoteKey.endsWith('/')) { "Remote key must not start or end with '/'" }
            require('\\' !in remoteKey) { "Remote key must not contain backslashes" }
            require('?' !in remoteKey && '#' !in remoteKey && ':' !in remoteKey) {
                "Remote key must not contain query, fragment, or ':' delimiters"
            }
            require(!ENCODED_TRAVERSAL_REGEX.containsMatchIn(remoteKey)) {
                "Remote key must not contain encoded path separators or traversal"
            }
            require(remoteKey.none { it.code < 0x20 || it.code == 0x7F }) {
                "Remote key must not contain control characters"
            }
            require(remoteKey.none { it.isWhitespace() }) { "Remote key must not contain whitespace" }
            val segments = remoteKey.split('/')
            require(segments.isNotEmpty()) { "Remote key must contain at least one path segment" }
            return segments.map { segment ->
                require(segment.isNotEmpty()) { "Remote key must not contain empty path segments" }
                validateRemoteKey(segment)
            }
        }

        internal fun parseMultiStatusXml(
            xml: String,
            selfCollectionPath: String? = null
        ): List<WebDavFileEntry> {
            if (xml.length > MAX_PROPFIND_XML_CHARS) {
                throw IOException("WebDAV PROPFIND response exceeded maximum allowed size")
            }
            if (DOCTYPE_OR_ENTITY_REGEX.containsMatchIn(xml)) {
                throw IOException("WebDAV PROPFIND response contains disallowed XML declarations")
            }

            val normalizedSelfPath = selfCollectionPath?.let { normalizeCollectionPath(it) }
            val entries = ArrayList<WebDavFileEntry>()

            for (responseMatch in RESPONSE_TAG_REGEX.findAll(xml)) {
                val block = responseMatch.groupValues[1]
                val rawHref = extractFirstText(HREF_TAG_REGEX, block) ?: continue
                val decodedHref = unescapeXmlEntities(rawHref).trim()
                if (decodedHref.isEmpty()) continue

                val entryPath = extractPathComponent(decodedHref)
                if (normalizedSelfPath != null && normalizeCollectionPath(entryPath) == normalizedSelfPath) {
                    continue
                }

                val propBlock = selectOkPropstatBlock(block) ?: block
                val resourceTypeInner = RESOURCE_TYPE_TAG_REGEX.find(propBlock)?.groupValues?.get(1)
                val isCollection = resourceTypeInner != null &&
                    COLLECTION_TAG_REGEX.containsMatchIn(resourceTypeInner)

                val displayName = extractFirstText(DISPLAY_NAME_TAG_REGEX, propBlock)
                    ?.let(::unescapeXmlEntities)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: deriveNameFromPath(entryPath)

                val contentLength = extractFirstText(CONTENT_LENGTH_TAG_REGEX, propBlock)
                    ?.trim()
                    ?.toLongOrNull()

                val lastModified = extractFirstText(LAST_MODIFIED_TAG_REGEX, propBlock)
                    ?.let(::unescapeXmlEntities)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }

                val etag = extractFirstText(ETAG_TAG_REGEX, propBlock)
                    ?.let(::unescapeXmlEntities)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }

                entries.add(
                    WebDavFileEntry(
                        name = displayName,
                        href = decodedHref,
                        contentLength = contentLength,
                        isCollection = isCollection,
                        lastModified = lastModified,
                        etag = etag
                    )
                )
            }
            return entries
        }

        internal fun buildBasicAuthHeaderChars(username: String, password: CharArray): CharArray {
            val userChars = username.toCharArray()
            return try {
                WebDavCredentials.encodeBasicAuthHeaderChars(userChars, password)
            } finally {
                userChars.fill('\u0000')
            }
        }

        private fun parseAndValidateBaseUrl(rawBaseUrl: String): URI {
            val trimmed = rawBaseUrl.trim()
            require(trimmed.isNotEmpty()) { "WebDAV base URL must not be blank" }
            val uri = try {
                URI(trimmed)
            } catch (_: URISyntaxException) {
                throw IllegalArgumentException("Malformed WebDAV base URL")
            }
            require(uri.rawUserInfo == null) { "WebDAV base URL must not contain userinfo" }
            require(uri.rawQuery == null && uri.rawFragment == null) {
                "WebDAV base URL must not contain query or fragment"
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
                ?: throw IllegalArgumentException("Missing WebDAV URL scheme")
            require(scheme == "https" || scheme == "http") {
                "Unsupported WebDAV URL scheme '$scheme'"
            }
            require(!uri.host.isNullOrBlank()) { "WebDAV base URL must include a host" }
            return uri
        }

        private fun parseAndValidateFolderPath(rawFolderPath: String): List<String> {
            val trimmed = rawFolderPath.trim().trim('/')
            if (trimmed.isEmpty()) return emptyList()
            require('\\' !in trimmed && '?' !in trimmed && '#' !in trimmed) {
                "WebDAV folder path contains invalid characters"
            }
            val segments = trimmed.split('/').filter { it.isNotEmpty() }
            for (segment in segments) {
                validateRemoteKey(segment)
            }
            return segments
        }

        private fun buildCollectionUrl(baseUri: URI, folderSegments: List<String>): String {
            val normalizedBase = normalizeBaseUrl(baseUri)
            if (folderSegments.isEmpty()) {
                return "$normalizedBase/"
            }
            val encodedPath = folderSegments.joinToString(separator = "/") { encodePathSegment(it) }
            return "$normalizedBase/$encodedPath/"
        }

        private fun normalizeBaseUrl(baseUri: URI): String {
            return baseUri.toString().trimEnd('/')
        }

        private fun encodePathSegment(segment: String): String {
            val bytes = segment.toByteArray(StandardCharsets.UTF_8)
            val result = StringBuilder(bytes.size)
            for (b in bytes) {
                val value = b.toInt() and 0xFF
                val ch = value.toChar()
                if (ch.isLetterOrDigit() || ch in UNRESERVED_EXTRA_CHARS) {
                    result.append(ch)
                } else {
                    result.append('%')
                    result.append(HEX_DIGITS[value ushr 4])
                    result.append(HEX_DIGITS[value and 0x0F])
                }
            }
            return result.toString()
        }

        private fun selectOkPropstatBlock(responseBlock: String): String? {
            for (match in PROPSTAT_TAG_REGEX.findAll(responseBlock)) {
                val propstat = match.groupValues[1]
                val statusText = extractFirstText(STATUS_TAG_REGEX, propstat) ?: continue
                if (" 200 " in " $statusText " || statusText.trim().endsWith(" 200")) {
                    return propstat
                }
            }
            return null
        }

        private fun extractFirstText(regex: Regex, input: String): String? {
            return regex.find(input)?.groupValues?.get(1)
        }

        private fun extractPathComponent(href: String): String {
            val uri = try {
                URI(href)
            } catch (_: URISyntaxException) {
                null
            }
            return uri?.rawPath?.takeIf { it.isNotEmpty() } ?: href
        }

        private fun decodePathUtf8(rawPath: String): String = try {
            URLDecoder.decode(rawPath, StandardCharsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            rawPath
        }

        private fun normalizeCollectionPath(rawPath: String?): String {
            if (rawPath.isNullOrBlank()) return "/"
            val trimmed = decodePathUtf8(rawPath).trim().trimEnd('/')
            return if (trimmed.isEmpty()) "/" else "$trimmed/"
        }

        private fun deriveNameFromPath(rawPath: String): String {
            val trimmed = decodePathUtf8(rawPath).trimEnd('/')
            val lastSlash = trimmed.lastIndexOf('/')
            return if (lastSlash >= 0) trimmed.substring(lastSlash + 1) else trimmed
        }

        private fun unescapeXmlEntities(raw: String): String {
            var result = raw
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&")
            result = NUMERIC_ENTITY_REGEX.replace(result) { match ->
                val token = match.groupValues[1]
                val codePoint = if (token.startsWith("x", ignoreCase = true)) {
                    token.substring(1).toIntOrNull(16)
                } else {
                    token.toIntOrNull(10)
                }
                if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                    String(Character.toChars(codePoint))
                } else {
                    match.value
                }
            }
            return result
        }

        private fun tagRegex(localName: String): Regex {
            val escaped = Regex.escape(localName)
            return Regex(
                pattern = """<(?:[a-zA-Z0-9_-]+:)?$escaped\b(?:[^>"']|"[^"]*"|'[^']*')*(?<!/)>(.*?)</(?:[a-zA-Z0-9_-]+:)?$escaped>""",
                options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
        }

        private val UNRESERVED_EXTRA_CHARS = setOf('-', '.', '_', '~')
        private val HEX_DIGITS = "0123456789ABCDEF".toCharArray()
    }
}
