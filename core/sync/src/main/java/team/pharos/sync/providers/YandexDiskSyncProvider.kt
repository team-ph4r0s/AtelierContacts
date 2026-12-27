package team.pharos.sync.providers

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.PharosHttpClient
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Metadata for a single file or directory returned by Yandex Disk REST v1
 * inside the app-private `app:/` sandbox.
 */
data class YandexDiskResource(
    val name: String,
    val path: String,
    val type: String,
    val size: Long = 0L,
    val modified: String? = null
)

/**
 * Safe exception for Yandex Disk API failures. Never embeds OAuth tokens or
 * raw server response bodies.
 */
open class YandexDiskApiException(
    val statusCode: Int,
    message: String
) : IOException(message)

/**
 * Thrown when Yandex Disk rejects authentication/authorization (HTTP 401/403)
 * or when no OAuth access token is available.
 */
class YandexDiskAuthException(
    statusCode: Int,
    message: String
) : YandexDiskApiException(statusCode, message)

/**
 * Yandex Disk REST API v1 provider strictly confined to the `app:/` sandbox.
 *
 * Security invariants:
 * - All outbound traffic flows through [PharosHttpClient] with `providerType = "YANDEX_DISK"`.
 * - Every remote path is validated and unconditionally prefixed with `app:/`; `disk:/` is never used.
 * - OAuth tokens are sent only to `cloud-api.yandex.net` via `Authorization: OAuth <token>`,
 *   never forwarded to Step 2 pre-signed transfer URLs, and never included in errors or logs.
 * - JSON responses are parsed with a bounded pure-Kotlin parser (no `org.json` dependency).
 */
class YandexDiskSyncProvider(
    private val httpClient: PharosHttpClient,
    private val accessTokenProvider: suspend () -> String?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SyncRemoteStorage {

    /**
     * Lists resources inside the root `app:/` sandbox directory.
     */
    suspend fun listResources(): List<YandexDiskResource> {
        val token = requireAccessToken()
        val url = "$API_BASE_URL?path=$ENCODED_APP_SANDBOX_PREFIX"
        val response = executeRequest(
            HttpRequest(
                method = "GET",
                url = url,
                headers = authHeaders(token),
                providerType = PROVIDER_TYPE
            )
        )
        return when (response.statusCode) {
            in 200..299 -> {
                val json = decodeMetadataBody(response.body)
                YandexDiskJsonParser.extractItems(json)
            }
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> throw authException(response.statusCode)
            HTTP_NOT_FOUND -> emptyList()
            else -> throw YandexDiskApiException(
                response.statusCode,
                "Yandex Disk list request failed with HTTP ${response.statusCode}"
            )
        }
    }

    /**
     * Performs a 2-step download from `app:/<remoteKey>`:
     * 1. `GET /v1/disk/resources/download?path=app%3A%2F<encoded>`
     * 2. `GET <href>`
     *
     * Returns `null` when the remote resource does not exist (HTTP 404).
     */
    override suspend fun downloadLatest(remoteKey: String): ByteArray? {
        val encodedPath = buildEncodedSandboxPath(remoteKey)
        val token = requireAccessToken()

        val metadataUrl = "$API_BASE_URL/download?path=$encodedPath"
        val metadataResponse = executeRequest(
            HttpRequest(
                method = "GET",
                url = metadataUrl,
                headers = authHeaders(token),
                providerType = PROVIDER_TYPE
            )
        )

        val downloadHref = when (metadataResponse.statusCode) {
            HTTP_NOT_FOUND -> return null
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> throw authException(metadataResponse.statusCode)
            in 200..299 -> {
                val json = decodeMetadataBody(metadataResponse.body)
                YandexDiskJsonParser.extractHref(json)
                    ?.takeIf { isSafeTransferHref(it) }
                    ?: throw YandexDiskApiException(
                        metadataResponse.statusCode,
                        "Yandex Disk download response missing valid HTTPS href"
                    )
            }
            else -> throw YandexDiskApiException(
                metadataResponse.statusCode,
                "Yandex Disk download metadata request failed with HTTP ${metadataResponse.statusCode}"
            )
        }

        val dataResponse = executeRequest(
            HttpRequest(
                method = "GET",
                url = downloadHref,
                providerType = PROVIDER_TYPE
            )
        )

        return when (dataResponse.statusCode) {
            HTTP_NOT_FOUND -> null
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> throw authException(dataResponse.statusCode)
            in 200..299 -> dataResponse.body
            else -> throw YandexDiskApiException(
                dataResponse.statusCode,
                "Yandex Disk file download failed with HTTP ${dataResponse.statusCode}"
            )
        }
    }

    /**
     * Performs a 2-step upload to `app:/<remoteKey>` with `overwrite=true`:
     * 1. `GET /v1/disk/resources/upload?path=app%3A%2F<encoded>&overwrite=true`
     * 2. `PUT <href>` with [encryptedBytes]
     */
    override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
        val encodedPath = buildEncodedSandboxPath(remoteKey)
        val token = requireAccessToken()

        val metadataUrl = "$API_BASE_URL/upload?path=$encodedPath&overwrite=true"
        val metadataResponse = executeRequest(
            HttpRequest(
                method = "GET",
                url = metadataUrl,
                headers = authHeaders(token),
                providerType = PROVIDER_TYPE
            )
        )

        val uploadHref = when (metadataResponse.statusCode) {
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> throw authException(metadataResponse.statusCode)
            in 200..299 -> {
                val json = decodeMetadataBody(metadataResponse.body)
                YandexDiskJsonParser.extractHref(json)
                    ?.takeIf { isSafeTransferHref(it) }
                    ?: return false
            }
            else -> return false
        }

        val uploadResponse = executeRequest(
            HttpRequest(
                method = "PUT",
                url = uploadHref,
                body = encryptedBytes,
                contentType = CONTENT_TYPE_OCTET_STREAM,
                providerType = PROVIDER_TYPE
            )
        )

        return when (uploadResponse.statusCode) {
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> throw authException(uploadResponse.statusCode)
            in 200..299 -> true
            else -> false
        }
    }

    /**
     * Permanently deletes `app:/<remoteKey>`.
     * Returns `true` for HTTP 2xx responses (including 202 Accepted and 204 No Content),
     * `false` for 404 or other non-2xx non-auth errors.
     */
    suspend fun delete(remoteKey: String): Boolean {
        val encodedPath = buildEncodedSandboxPath(remoteKey)
        val token = requireAccessToken()

        val url = "$API_BASE_URL?path=$encodedPath&permanently=true"
        val response = executeRequest(
            HttpRequest(
                method = "DELETE",
                url = url,
                headers = authHeaders(token),
                providerType = PROVIDER_TYPE
            )
        )

        return when (response.statusCode) {
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> throw authException(response.statusCode)
            in 200..299 -> true
            else -> false
        }
    }

    private suspend fun executeRequest(request: HttpRequest): HttpResponse {
        return withContext(ioDispatcher) {
            httpClient.execute(request)
        }
    }

    private suspend fun requireAccessToken(): String {
        val rawToken = accessTokenProvider()
            ?: throw YandexDiskAuthException(HTTP_UNAUTHORIZED, "Yandex Disk OAuth token is unavailable")
        val token = rawToken.trim()
        if (token.isEmpty() || token.any { it.code < 0x20 || it.code == 0x7F }) {
            throw YandexDiskAuthException(HTTP_UNAUTHORIZED, "Yandex Disk OAuth token is invalid")
        }
        return token
    }

    private fun authHeaders(token: String): Map<String, String> = mapOf(
        HEADER_AUTHORIZATION to "OAuth $token",
        HEADER_ACCEPT to CONTENT_TYPE_JSON
    )

    private fun decodeMetadataBody(body: ByteArray): String {
        if (body.size > MAX_METADATA_BYTES) {
            throw YandexDiskApiException(0, "Yandex Disk metadata response exceeded size limit")
        }
        return String(body, StandardCharsets.UTF_8)
    }

    private fun authException(statusCode: Int): YandexDiskAuthException {
        return YandexDiskAuthException(
            statusCode = statusCode,
            message = "Yandex Disk authorization failed with HTTP $statusCode"
        )
    }

    companion object {
        const val PROVIDER_TYPE = "YANDEX_DISK"
        const val API_BASE_URL = "https://cloud-api.yandex.net/v1/disk/resources"
        const val APP_SANDBOX_PREFIX = "app:/"
        const val ENCODED_APP_SANDBOX_PREFIX = "app%3A%2F"

        /**
         * WebDAV preset URL enabling immediate Yandex Disk sync with an app password
         * before registering an OAuth Client ID.
         */
        const val YANDEX_WEBDAV_ENDPOINT = "https://webdav.yandex.ru"

        private const val HEADER_AUTHORIZATION = "Authorization"
        private const val HEADER_ACCEPT = "Accept"
        private const val CONTENT_TYPE_JSON = "application/json"
        private const val CONTENT_TYPE_OCTET_STREAM = "application/octet-stream"

        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404

        private const val MAX_REMOTE_KEY_LENGTH = 512
        private const val MAX_METADATA_BYTES = 2 * 1024 * 1024

        /**
         * Validates a relative remote key and returns its URL-encoded `app:/` sandbox path.
         * Rejects any attempt to traverse directories, inject prefixes such as `disk:/`,
         * or include backslashes, leading/trailing slashes, or control characters.
         */
        fun buildEncodedSandboxPath(remoteKey: String): String {
            val validatedKey = validateRemoteKey(remoteKey)
            return "$ENCODED_APP_SANDBOX_PREFIX${encodeQueryComponent(validatedKey)}"
        }

        fun validateRemoteKey(remoteKey: String): String {
            require(remoteKey.isNotEmpty()) { "Remote key must not be empty" }
            require(remoteKey.length <= MAX_REMOTE_KEY_LENGTH) {
                "Remote key exceeds maximum length of $MAX_REMOTE_KEY_LENGTH"
            }
            require(!remoteKey.startsWith('/')) { "Remote key must not start with '/'" }
            require(!remoteKey.endsWith('/')) { "Remote key must not end with '/'" }
            require('\\' !in remoteKey) { "Remote key must not contain backslashes" }
            require(".." !in remoteKey) { "Remote key must not contain '..'" }
            require(':' !in remoteKey) { "Remote key must not contain ':' or storage prefix" }
            require('?' !in remoteKey && '#' !in remoteKey) {
                "Remote key must not contain query or fragment delimiters"
            }
            require(remoteKey.none { it.code < 0x20 || it.code == 0x7F }) {
                "Remote key must not contain control characters"
            }
            require(remoteKey.trim() == remoteKey) {
                "Remote key must not have leading or trailing whitespace"
            }

            val segments = remoteKey.split('/')
            for (segment in segments) {
                require(segment.isNotEmpty()) { "Remote key must not contain empty path segments" }
                require(segment != ".") { "Remote key must not contain '.' path segments" }
            }
            return remoteKey
        }

        private fun encodeQueryComponent(value: String): String {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
                .replace("+", "%20")
        }

        private val ALLOWED_TRANSFER_HOSTS = setOf(
            "cloud-api.yandex.net",
            "downloader.disk.yandex.net",
            "downloader.disk.yandex.ru",
            "uploader.disk.yandex.net"
        )
        private val ALLOWED_TRANSFER_SUFFIXES = listOf(
            ".disk.yandex.net",
            ".storage.yandex.net"
        )

        internal fun isSafeTransferHref(href: String): Boolean {
            if (href.isBlank()) return false
            if (href.any { it.code <= 0x20 || it.code == 0x7F || it == '\\' }) return false
            val uri = try {
                URI(href)
            } catch (_: URISyntaxException) {
                return false
            }
            if (uri.scheme?.equals("https", ignoreCase = true) != true) return false
            if (uri.rawUserInfo != null) return false
            val rawAuthority = uri.rawAuthority ?: return false
            if ('@' in rawAuthority || rawAuthority.endsWith(':')) return false
            if (uri.port != -1) return false
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            if (host.isEmpty() || host.endsWith('.') || ".." in host) return false
            return host in ALLOWED_TRANSFER_HOSTS ||
                ALLOWED_TRANSFER_SUFFIXES.any { suffix ->
                    host.length > suffix.length && host.endsWith(suffix)
                }
        }
    }
}

/**
 * Pure-Kotlin JSON parser for Yandex Disk REST v1 responses (`href` and `items`).
 * Avoids Android's stubbed `org.json` dependency so JVM unit tests run directly.
 */
internal object YandexDiskJsonParser {
    private const val MAX_DEPTH = 16

    fun extractHref(json: String): String? {
        val reader = JsonReader(json)
        reader.skipWhitespace()
        if (reader.isAtEnd()) return null
        var href: String? = null
        return try {
            reader.readObject(depth = 1) { key ->
                if (key == "href") {
                    href = reader.readNullableString()
                } else {
                    reader.skipValue(depth = 2)
                }
            }
            reader.skipWhitespace()
            if (!reader.isAtEnd()) return null
            href
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun extractItems(json: String): List<YandexDiskResource> {
        val reader = JsonReader(json)
        reader.skipWhitespace()
        if (reader.isAtEnd()) {
            throw YandexDiskApiException(0, "Empty Yandex Disk JSON response")
        }
        val items = ArrayList<YandexDiskResource>()
        try {
            reader.readObject(depth = 1) { key ->
                when (key) {
                    "_embedded" -> reader.readObject(depth = 2) { embeddedKey ->
                        if (embeddedKey == "items") {
                            items.addAll(reader.readResourceArray(depth = 3))
                        } else {
                            reader.skipValue(depth = 3)
                        }
                    }
                    "items" -> items.addAll(reader.readResourceArray(depth = 2))
                    else -> reader.skipValue(depth = 2)
                }
            }
            reader.skipWhitespace()
            require(reader.isAtEnd()) { "Unexpected trailing JSON content" }
        } catch (_: IllegalArgumentException) {
            throw YandexDiskApiException(0, "Malformed Yandex Disk JSON response")
        }
        return items.toList()
    }

    private class JsonReader(private val input: String) {
        private var pos: Int = 0

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length) {
                when (input[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }

        fun readObject(depth: Int, onEntry: (String) -> Unit) {
            checkDepth(depth)
            expect('{')
            skipWhitespace()
            if (peek('}')) {
                pos++
                return
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                onEntry(key)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> return
                    else -> throw IllegalArgumentException("Expected ',' or '}'")
                }
            }
        }

        fun readResourceArray(depth: Int): List<YandexDiskResource> {
            checkDepth(depth)
            expect('[')
            skipWhitespace()
            val result = ArrayList<YandexDiskResource>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                result.add(readResource(depth + 1))
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or ']'")
                }
            }
        }

        private fun readResource(depth: Int): YandexDiskResource {
            var name = ""
            var path = ""
            var type = ""
            var size = 0L
            var modified: String? = null

            readObject(depth) { key ->
                when (key) {
                    "name" -> name = readNullableString() ?: ""
                    "path" -> path = readNullableString() ?: ""
                    "type" -> type = readNullableString() ?: ""
                    "size" -> size = readNullableLong() ?: 0L
                    "modified" -> modified = readNullableString()
                    else -> skipValue(depth + 1)
                }
            }

            return YandexDiskResource(
                name = name,
                path = path,
                type = type,
                size = size,
                modified = modified
            )
        }

        fun readNullableString(): String? {
            skipWhitespace()
            if (input.startsWith("null", pos)) {
                pos += 4
                return null
            }
            return readString()
        }

        private fun readNullableLong(): Long? {
            skipWhitespace()
            if (input.startsWith("null", pos)) {
                pos += 4
                return null
            }
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            require(pos > start) { "Expected integer" }
            return input.substring(start, pos).toLongOrNull()
                ?: throw IllegalArgumentException("Invalid integer")
        }

        fun readString(): String {
            skipWhitespace()
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> throw IllegalArgumentException("Unescaped control char")
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun readEscape(): Char {
            require(pos < input.length) { "Unterminated escape" }
            return when (input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> readUnicodeEscape()
                else -> throw IllegalArgumentException("Invalid escape")
            }
        }

        private fun readUnicodeEscape(): Char {
            require(pos + 4 <= input.length) { "Incomplete unicode escape" }
            val hex = input.substring(pos, pos + 4)
            pos += 4
            val code = hex.toIntOrNull(16) ?: throw IllegalArgumentException("Invalid unicode escape")
            return code.toChar()
        }

        fun skipValue(depth: Int) {
            checkDepth(depth)
            skipWhitespace()
            require(pos < input.length) { "Unexpected end of JSON" }
            when (input[pos]) {
                '"' -> readString()
                '{' -> readObject(depth) { skipValue(depth + 1) }
                '[' -> skipArray(depth)
                't' -> consumeLiteral("true")
                'f' -> consumeLiteral("false")
                'n' -> consumeLiteral("null")
                '-', in '0'..'9' -> skipNumber()
                else -> throw IllegalArgumentException("Unexpected token")
            }
        }

        private fun skipArray(depth: Int) {
            expect('[')
            skipWhitespace()
            if (peek(']')) {
                pos++
                return
            }
            while (true) {
                skipValue(depth + 1)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return
                    else -> throw IllegalArgumentException("Expected ',' or ']'")
                }
            }
        }

        private fun skipNumber() {
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            if (pos < input.length && input[pos] == '.') {
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            require(pos > start) { "Invalid number" }
        }

        private fun consumeLiteral(literal: String) {
            require(input.startsWith(literal, pos)) { "Expected literal" }
            pos += literal.length
        }

        private fun expect(expected: Char) {
            require(pos < input.length && input[pos] == expected) { "Unexpected char" }
            pos++
        }

        private fun peek(expected: Char): Boolean = pos < input.length && input[pos] == expected

        private fun nextChar(): Char {
            require(pos < input.length) { "Unexpected EOF" }
            return input[pos++]
        }

        private fun checkDepth(depth: Int) {
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeded" }
        }
    }
}
