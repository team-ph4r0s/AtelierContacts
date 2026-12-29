package team.pharos.sync.providers

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.model.SyncErrorCode
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncUserError
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.PharosHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Locale
import java.util.UUID

/**
 * Metadata for an encrypted snapshot file stored inside Google Drive's `appDataFolder`.
 */
data class DriveAppDataFile(
    val id: String,
    val name: String,
    val modifiedTime: String? = null,
    val sizeBytes: Long? = null
)

/**
 * Thrown when Google Drive cloud sync is invoked before sign-in configuration is available.
 */
class GoogleDriveNotConfiguredException(
    message: String = SyncErrorFormatter.format(SyncErrorCode.CLOUD_NOT_CONFIGURED),
    val userError: SyncUserError = SyncUserError(SyncErrorCode.CLOUD_NOT_CONFIGURED)
) : IllegalStateException(message) {
    companion object {
        val DEFAULT_MESSAGE: String
            get() = SyncErrorFormatter.format(SyncErrorCode.CLOUD_NOT_CONFIGURED)
    }
}

/**
 * Non-successful Google Drive REST API response without leaking response bodies or secrets.
 */
open class GoogleDriveApiException(
    val statusCode: Int,
    message: String = SyncErrorFormatter.format(SyncErrorFormatter.fromHttpStatus(statusCode)),
    val userError: SyncUserError = SyncUserError(SyncErrorFormatter.fromHttpStatus(statusCode))
) : IOException(message)

/**
 * Thrown when the Google Drive access token is missing, expired, or rejected.
 */
class GoogleDriveUnauthorizedException(
    message: String = SyncErrorFormatter.format(SyncErrorCode.TOKEN_EXPIRED),
    userError: SyncUserError = SyncUserError(SyncErrorCode.TOKEN_EXPIRED)
) : GoogleDriveApiException(
    statusCode = HTTP_UNAUTHORIZED,
    message = message,
    userError = userError
) {
    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}

/**
 * Google Drive REST v3 `appDataFolder` storage provider implementing [SyncRemoteStorage].
 *
 * All outbound requests pass through [PharosHttpClient] with `providerType = "GOOGLE_DRIVE"`.
 * Only opaque encrypted bytes are uploaded or downloaded; access tokens and response bodies
 * are never logged or embedded in exception messages.
 */
class GoogleDriveSyncProvider(
    private val httpClient: PharosHttpClient,
    private val clientId: String,
    private val accessTokenProvider: suspend () -> String?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val boundaryGenerator: () -> String = { "pharos-${UUID.randomUUID()}" }
) : SyncRemoteStorage {

    fun isConfigured(): Boolean = clientId.isNotBlank()

    suspend fun listAppDataFiles(): List<DriveAppDataFile> {
        requireConfigured()
        val token = requireAccessToken()
        return listFilesWithQuery(token = token, query = "trashed = false")
    }

    override suspend fun downloadLatest(remoteKey: String): ByteArray? {
        requireConfigured()
        val validKey = validateRemoteKey(remoteKey)
        val token = requireAccessToken()

        val latest = findLatestFileByName(token = token, remoteKey = validKey) ?: return null
        val fileId = validateFileId(latest.id)
        val response = executeRequest(
            HttpRequest(
                method = "GET",
                url = "$FILES_BASE_URL/$fileId?alt=media",
                headers = authHeaders(token),
                providerType = PROVIDER_TYPE
            )
        )

        return when (response.statusCode) {
            in 200..299 -> response.body
            HTTP_UNAUTHORIZED -> throw GoogleDriveUnauthorizedException()
            HTTP_NOT_FOUND -> null
            else -> throw GoogleDriveApiException(
                statusCode = response.statusCode,
                message = SyncErrorFormatter.format(
                    SyncErrorFormatter.fromHttpStatus(response.statusCode)
                )
            )
        }
    }

    override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
        requireConfigured()
        val validKey = validateRemoteKey(remoteKey)
        require(encryptedBytes.size.toLong() <= PharosHttpClient.MAX_RESPONSE_BYTES) {
            SyncErrorFormatter.format(SyncErrorCode.OVERSIZED_SNAPSHOT)
        }
        val token = requireAccessToken()

        val existing = findLatestFileByName(token = token, remoteKey = validKey)
        val response = if (existing != null) {
            val fileId = validateFileId(existing.id)
            executeRequest(
                HttpRequest(
                    method = "PATCH",
                    url = "$UPLOAD_BASE_URL/$fileId?uploadType=media",
                    headers = authHeaders(token),
                    body = encryptedBytes,
                    contentType = CONTENT_TYPE_OCTET_STREAM,
                    providerType = PROVIDER_TYPE
                )
            )
        } else {
            val boundary = selectSafeBoundary(encryptedBytes)
            val multipartBody = buildMultipartRelatedBody(
                boundary = boundary,
                remoteKey = validKey,
                encryptedBytes = encryptedBytes
            )
            executeRequest(
                HttpRequest(
                    method = "POST",
                    url = "$UPLOAD_BASE_URL?uploadType=multipart",
                    headers = authHeaders(token),
                    body = multipartBody,
                    contentType = "multipart/related; boundary=$boundary",
                    providerType = PROVIDER_TYPE
                )
            )
        }

        return when (response.statusCode) {
            in 200..299 -> true
            HTTP_UNAUTHORIZED -> throw GoogleDriveUnauthorizedException()
            else -> false
        }
    }

    suspend fun deleteFile(fileId: String): Boolean {
        requireConfigured()
        val validFileId = validateFileId(fileId)
        val token = requireAccessToken()
        val response = executeRequest(
            HttpRequest(
                method = "DELETE",
                url = "$FILES_BASE_URL/$validFileId",
                headers = authHeaders(token),
                providerType = PROVIDER_TYPE
            )
        )

        return when (response.statusCode) {
            in 200..299 -> true
            HTTP_UNAUTHORIZED -> throw GoogleDriveUnauthorizedException()
            else -> false
        }
    }

    private suspend fun findLatestFileByName(
        token: String,
        remoteKey: String
    ): DriveAppDataFile? {
        val query = "name = '$remoteKey' and trashed = false"
        val matching = listFilesWithQuery(token = token, query = query)
            .filter { it.name == remoteKey }
        if (matching.isEmpty()) return null
        return matching.maxWithOrNull(MODIFIED_TIME_COMPARATOR)
    }

    private suspend fun listFilesWithQuery(
        token: String,
        query: String
    ): List<DriveAppDataFile> {
        val encodedQuery = encodeQueryValue(query)
        val url = "$FILES_BASE_URL?spaces=appDataFolder&fields=$LIST_FIELDS&q=$encodedQuery"
        val response = executeRequest(
            HttpRequest(
                method = "GET",
                url = url,
                headers = authHeaders(token),
                providerType = PROVIDER_TYPE
            )
        )

        return when (response.statusCode) {
            in 200..299 -> DriveJsonParser.parseFileList(response.body)
            HTTP_UNAUTHORIZED -> throw GoogleDriveUnauthorizedException()
            else -> throw GoogleDriveApiException(
                statusCode = response.statusCode,
                message = SyncErrorFormatter.format(
                    SyncErrorFormatter.fromHttpStatus(response.statusCode)
                )
            )
        }
    }

    private suspend fun executeRequest(request: HttpRequest): HttpResponse {
        return withContext(ioDispatcher) {
            httpClient.execute(request)
        }
    }

    private fun requireConfigured() {
        if (!isConfigured()) {
            throw GoogleDriveNotConfiguredException()
        }
    }

    private suspend fun requireAccessToken(): String {
        val token = accessTokenProvider()
        if (token.isNullOrBlank()) {
            throw GoogleDriveUnauthorizedException(
                message = SyncErrorFormatter.format(SyncErrorCode.NOT_SIGNED_IN),
                userError = SyncUserError(SyncErrorCode.NOT_SIGNED_IN)
            )
        }
        if (token.any { it.code < 0x20 || it.code == 0x7F }) {
            throw GoogleDriveUnauthorizedException(
                message = SyncErrorFormatter.format(SyncErrorCode.TOKEN_EXPIRED),
                userError = SyncUserError(SyncErrorCode.TOKEN_EXPIRED)
            )
        }
        return token
    }

    private fun authHeaders(token: String): Map<String, String> {
        return mapOf("Authorization" to "Bearer $token")
    }

    private fun selectSafeBoundary(payload: ByteArray): String {
        repeat(MAX_BOUNDARY_ATTEMPTS) {
            val candidate = boundaryGenerator()
            if (BOUNDARY_REGEX.matches(candidate) &&
                !containsSubarray(payload, candidate.toByteArray(StandardCharsets.US_ASCII))
            ) {
                return candidate
            }
        }
        throw IllegalStateException(SyncErrorFormatter.format(SyncErrorCode.UPLOAD_FAILED))
    }

    companion object {
        const val PROVIDER_TYPE = "GOOGLE_DRIVE"

        private const val FILES_BASE_URL = "https://www.googleapis.com/drive/v3/files"
        private const val UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3/files"
        private const val LIST_FIELDS = "files(id,name,modifiedTime,size)"
        private const val CONTENT_TYPE_OCTET_STREAM = "application/octet-stream"
        private const val CONTENT_TYPE_JSON_UTF8 = "application/json; charset=UTF-8"
        private const val CRLF = "\r\n"

        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_NOT_FOUND = 404
        private const val MAX_REMOTE_KEY_LENGTH = 256
        private const val MAX_FILE_ID_LENGTH = 256
        private const val MAX_BOUNDARY_ATTEMPTS = 8

        private val REMOTE_KEY_REGEX = Regex("^[A-Za-z0-9._/-]+$")
        private val FILE_ID_REGEX = Regex("^[A-Za-z0-9._-]+$")
        private val BOUNDARY_REGEX = Regex("^[A-Za-z0-9._-]{1,70}$")

        private val MODIFIED_TIME_COMPARATOR = Comparator<DriveAppDataFile> { a, b ->
            val first = a.modifiedTime
            val second = b.modifiedTime
            when {
                first == null && second == null -> 0
                first == null -> -1
                second == null -> 1
                else -> compareModifiedTimes(first, second)
            }
        }

        internal fun validateRemoteKey(remoteKey: String): String {
            require(remoteKey.isNotEmpty() && remoteKey.length <= MAX_REMOTE_KEY_LENGTH) {
                SyncErrorFormatter.format(SyncErrorCode.FOLDER_UNAVAILABLE)
            }
            require(!remoteKey.startsWith('/') && !remoteKey.endsWith('/')) {
                SyncErrorFormatter.format(SyncErrorCode.FOLDER_UNAVAILABLE)
            }
            require(REMOTE_KEY_REGEX.matches(remoteKey)) {
                SyncErrorFormatter.format(SyncErrorCode.FOLDER_UNAVAILABLE)
            }
            val segments = remoteKey.split('/')
            require(segments.none { it.isEmpty() || it == "." || it == ".." }) {
                SyncErrorFormatter.format(SyncErrorCode.FOLDER_UNAVAILABLE)
            }
            return remoteKey
        }

        internal fun validateFileId(fileId: String): String {
            require(fileId.isNotEmpty() && fileId.length <= MAX_FILE_ID_LENGTH) {
                SyncErrorFormatter.format(SyncErrorCode.CORRUPT_SNAPSHOT)
            }
            require(FILE_ID_REGEX.matches(fileId) && fileId != "." && fileId != "..") {
                SyncErrorFormatter.format(SyncErrorCode.CORRUPT_SNAPSHOT)
            }
            return fileId
        }

        internal fun buildMultipartRelatedBody(
            boundary: String,
            remoteKey: String,
            encryptedBytes: ByteArray
        ): ByteArray {
            val metadataJson = "{\"name\":\"${escapeJsonString(remoteKey)}\",\"parents\":[\"appDataFolder\"]}"
            val out = ByteArrayOutputStream(metadataJson.length + encryptedBytes.size + 256)
            out.write(
                (
                    "--$boundary$CRLF" +
                        "Content-Type: $CONTENT_TYPE_JSON_UTF8$CRLF" +
                        CRLF +
                        metadataJson +
                        CRLF +
                        "--$boundary$CRLF" +
                        "Content-Type: $CONTENT_TYPE_OCTET_STREAM$CRLF" +
                        CRLF
                    ).toByteArray(StandardCharsets.UTF_8)
            )
            out.write(encryptedBytes)
            out.write("$CRLF--$boundary--$CRLF".toByteArray(StandardCharsets.UTF_8))
            return out.toByteArray()
        }

        private fun encodeQueryValue(value: String): String {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
                .replace("+", "%20")
        }

        private fun escapeJsonString(value: String): String {
            val sb = StringBuilder(value.length)
            for (ch in value) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (ch.code < 0x20) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
            return sb.toString()
        }

        private fun compareModifiedTimes(first: String, second: String): Int {
            val firstInstant = runCatching { Instant.parse(first) }.getOrNull()
            val secondInstant = runCatching { Instant.parse(second) }.getOrNull()
            return if (firstInstant != null && secondInstant != null) {
                firstInstant.compareTo(secondInstant)
            } else {
                first.compareTo(second)
            }
        }

        private fun containsSubarray(haystack: ByteArray, needle: ByteArray): Boolean {
            if (needle.isEmpty() || needle.size > haystack.size) return false
            val lastStart = haystack.size - needle.size
            for (i in 0..lastStart) {
                var matched = true
                for (j in needle.indices) {
                    if (haystack[i + j] != needle[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return true
            }
            return false
        }
    }
}

/**
 * Pure-Kotlin JSON parser for Google Drive v3 file list responses.
 * Avoids Android's stubbed `org.json` dependency in local JVM unit tests.
 */
internal object DriveJsonParser {
    private const val MAX_JSON_BYTES = 16 * 1024 * 1024
    private const val MAX_DEPTH = 16

    fun parseFileList(body: ByteArray): List<DriveAppDataFile> {
        require(body.isNotEmpty()) { SyncErrorFormatter.format(SyncErrorCode.CORRUPT_SNAPSHOT) }
        require(body.size <= MAX_JSON_BYTES) {
            SyncErrorFormatter.format(SyncErrorCode.OVERSIZED_SNAPSHOT)
        }
        val text = String(body, StandardCharsets.UTF_8)
        return try {
            val reader = JsonReader(text)
            reader.skipWhitespace()
            val files = reader.readFileListResponse()
            reader.skipWhitespace()
            require(reader.isAtEnd()) { SyncErrorFormatter.format(SyncErrorCode.CORRUPT_SNAPSHOT) }
            files
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException(SyncErrorFormatter.format(SyncErrorCode.CORRUPT_SNAPSHOT))
        }
    }

    private class JsonReader(private val input: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length) {
                when (input[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }

        fun readFileListResponse(): List<DriveAppDataFile> {
            var files: List<DriveAppDataFile> = emptyList()
            readObject(depth = 1) { key ->
                if (key == "files") {
                    files = readFilesArray(depth = 2)
                } else {
                    skipValue(depth = 2)
                }
            }
            return files
        }

        private fun readFilesArray(depth: Int): List<DriveAppDataFile> {
            checkDepth(depth)
            expect('[')
            skipWhitespace()
            val result = ArrayList<DriveAppDataFile>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                result.add(readFileObject(depth + 1))
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or ']' in files array")
                }
            }
        }

        private fun readFileObject(depth: Int): DriveAppDataFile {
            var id: String? = null
            var name: String? = null
            var modifiedTime: String? = null
            var sizeBytes: Long? = null

            readObject(depth) { key ->
                when (key) {
                    "id" -> id = readNullableString()
                    "name" -> name = readNullableString()
                    "modifiedTime" -> modifiedTime = readNullableString()
                    "size" -> sizeBytes = readNullableLongOrString()
                    else -> skipValue(depth + 1)
                }
            }

            return DriveAppDataFile(
                id = requireNotNull(id) { "Drive file entry missing 'id'" },
                name = requireNotNull(name) { "Drive file entry missing 'name'" },
                modifiedTime = modifiedTime,
                sizeBytes = sizeBytes
            )
        }

        private fun readObject(depth: Int, onEntry: (String) -> Unit) {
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
                    else -> throw IllegalArgumentException("Expected ',' or '}' in JSON object")
                }
            }
        }

        private fun readNullableString(): String? {
            skipWhitespace()
            if (input.startsWith("null", pos)) {
                pos += 4
                return null
            }
            return readString()
        }

        private fun readNullableLongOrString(): Long? {
            skipWhitespace()
            require(pos < input.length) { "Unexpected end of JSON" }
            return when {
                input.startsWith("null", pos) -> {
                    pos += 4
                    null
                }
                input[pos] == '"' -> {
                    val raw = readString()
                    raw.toLongOrNull() ?: throw IllegalArgumentException("Invalid numeric size string")
                }
                else -> readLong()
            }
        }

        private fun readString(): String {
            skipWhitespace()
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> throw IllegalArgumentException("Unescaped control character in JSON string")
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string literal")
        }

        private fun readEscape(): Char {
            require(pos < input.length) { "Unterminated escape sequence" }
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
                else -> throw IllegalArgumentException("Invalid JSON escape sequence")
            }
        }

        private fun readUnicodeEscape(): Char {
            require(pos + 4 <= input.length) { "Incomplete unicode escape" }
            val hex = input.substring(pos, pos + 4)
            pos += 4
            val code = hex.toIntOrNull(16)
                ?: throw IllegalArgumentException("Invalid unicode escape")
            return code.toChar()
        }

        private fun readLong(): Long {
            skipWhitespace()
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            require(pos > start) { "Expected integer token" }
            return input.substring(start, pos).toLongOrNull()
                ?: throw IllegalArgumentException("Invalid integer token")
        }

        private fun skipValue(depth: Int) {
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
                else -> throw IllegalArgumentException("Unexpected JSON token")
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
                    else -> throw IllegalArgumentException("Expected ',' or ']' in JSON array")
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
            require(pos > start) { "Invalid JSON number" }
        }

        private fun consumeLiteral(literal: String) {
            require(input.startsWith(literal, pos)) { "Expected JSON literal '$literal'" }
            pos += literal.length
        }

        private fun expect(expected: Char) {
            require(pos < input.length && input[pos] == expected) {
                "Expected '$expected' in JSON response"
            }
            pos++
        }

        private fun peek(expected: Char): Boolean = pos < input.length && input[pos] == expected

        private fun nextChar(): Char {
            require(pos < input.length) { "Unexpected end of JSON" }
            return input[pos++]
        }

        private fun checkDepth(depth: Int) {
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
        }
    }
}
