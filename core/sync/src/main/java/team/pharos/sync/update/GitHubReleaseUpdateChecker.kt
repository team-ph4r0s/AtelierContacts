package team.pharos.sync.update

import android.content.Context
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PersistentNetworkAudit
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Immutable HTTP request specification passed to the update checker transport.
 */
data class UpdateHttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val connectTimeoutMs: Int = GitHubReleaseUpdateChecker.CONNECT_TIMEOUT_MS,
    val readTimeoutMs: Int = GitHubReleaseUpdateChecker.READ_TIMEOUT_MS,
    val followRedirects: Boolean = false
)

/**
 * Immutable HTTP response returned by the update checker transport.
 */
data class UpdateHttpResponse(
    val statusCode: Int,
    val body: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UpdateHttpResponse) return false
        return statusCode == other.statusCode && body.contentEquals(other.body)
    }

    override fun hashCode(): Int {
        var result = statusCode
        result = 31 * result + body.contentHashCode()
        return result
    }

    override fun toString(): String {
        return "UpdateHttpResponse(statusCode=$statusCode, bodyBytes=${body.size})"
    }
}

/**
 * Zero-PII, unauthenticated GitHub Releases update checker.
 *
 * Sends only static headers over HTTPS to `api.github.com` with redirects
 * disabled and bounded response reading, records every attempt through
 * [NetworkAuditLogger], and never touches the network in offline editions.
 */
class GitHubReleaseUpdateChecker(
    private val repoName: String,
    private val currentVersion: String,
    private val isOfflineEdition: Boolean,
    private val auditLogger: NetworkAuditLogger = NetworkAuditLogger(),
    private val transport: ((UpdateHttpRequest) -> UpdateHttpResponse)? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {

    /**
     * Checks for an update only if the edition supports networking and the
     * configured schedule interval has elapsed.
     */
    fun checkIfScheduled(
        preferences: UpdatePreferences,
        nowEpochMs: Long = clockMillis()
    ): UpdateCheckOutcome {
        if (isOfflineEdition) {
            return UpdateCheckOutcome.DisabledInOfflineEdition
        }
        if (!preferences.shouldRunScheduledCheck(nowEpochMs)) {
            return UpdateCheckOutcome.SkippedInterval
        }
        val outcome = checkForUpdate()
        if (shouldRecordCheckTimestamp(outcome)) {
            preferences.setLastCheckEpochMs(nowEpochMs)
        }
        return outcome
    }

    /**
     * Queries the latest published stable release for the configured repository.
     */
    fun checkForUpdate(): UpdateCheckOutcome {
        if (isOfflineEdition) {
            return UpdateCheckOutcome.DisabledInOfflineEdition
        }

        val sanitizedPath = "/repos/${GitHubReleaseParser.GITHUB_REPO_OWNER}/$repoName/releases/latest"
        return when (
            val result = executeAllowlistedGet(
                sanitizedPath = sanitizedPath,
                expectedQuery = null,
                maxResponseBytes = MAX_RESPONSE_BYTES
            )
        ) {
            is FetchResult.Failed -> UpdateCheckOutcome.Failure(result.reason)
            is FetchResult.Success -> handleResponse(result.response)
        }
    }

    /**
     * Fetches up to [limit] (clamped to 1..20) recent published stable releases
     * for the configured repository.
     */
    fun fetchRecentReleases(limit: Int = DEFAULT_RELEASE_LIST_LIMIT): ReleaseListOutcome {
        if (isOfflineEdition) {
            return ReleaseListOutcome.DisabledInOfflineEdition
        }

        val clampedLimit = limit.coerceIn(MIN_RELEASE_LIST_LIMIT, MAX_RELEASE_LIST_LIMIT)
        val sanitizedPath = "/repos/${GitHubReleaseParser.GITHUB_REPO_OWNER}/$repoName/releases"
        val expectedQuery = "per_page=$clampedLimit"
        return when (
            val result = executeAllowlistedGet(
                sanitizedPath = sanitizedPath,
                expectedQuery = expectedQuery,
                maxResponseBytes = MAX_RELEASE_LIST_BYTES
            )
        ) {
            is FetchResult.Failed -> ReleaseListOutcome.Failure(result.reason)
            is FetchResult.Success -> handleReleaseListResponse(result.response, clampedLimit)
        }
    }

    private fun executeAllowlistedGet(
        sanitizedPath: String,
        expectedQuery: String?,
        maxResponseBytes: Int
    ): FetchResult {
        val startMillis = clockMillis()
        if (!REPO_NAME_REGEX.matches(repoName)) {
            recordAudit(
                timestampMillis = startMillis,
                host = ALLOWED_HOST,
                sanitizedPath = "/invalid-repo",
                responseBytes = 0L,
                statusCode = 0,
                durationMs = 0L,
                blocked = true,
                errorNote = "Invalid repository name"
            )
            return FetchResult.Failed(UpdateFailureReason.BLOCKED_URL)
        }

        val url = if (expectedQuery == null) {
            "https://$ALLOWED_HOST$sanitizedPath"
        } else {
            "https://$ALLOWED_HOST$sanitizedPath?$expectedQuery"
        }
        if (!isAllowedApiUrl(url, sanitizedPath, expectedQuery)) {
            recordAudit(
                timestampMillis = startMillis,
                host = ALLOWED_HOST,
                sanitizedPath = sanitizedPath,
                responseBytes = 0L,
                statusCode = 0,
                durationMs = 0L,
                blocked = true,
                errorNote = "URL failed allowlist"
            )
            return FetchResult.Failed(UpdateFailureReason.BLOCKED_URL)
        }

        val request = UpdateHttpRequest(
            url = url,
            method = "GET",
            headers = STATIC_REQUEST_HEADERS,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
            followRedirects = false
        )

        val response = try {
            transport?.invoke(request) ?: executeWithUrlConnection(request, maxResponseBytes)
        } catch (_: ResponseTooLargeException) {
            recordAudit(
                timestampMillis = startMillis,
                host = ALLOWED_HOST,
                sanitizedPath = sanitizedPath,
                responseBytes = 0L,
                statusCode = 0,
                durationMs = (clockMillis() - startMillis).coerceAtLeast(0L),
                blocked = false,
                errorNote = "Response too large"
            )
            return FetchResult.Failed(UpdateFailureReason.INVALID_RESPONSE)
        } catch (e: SecurityException) {
            recordAudit(
                timestampMillis = startMillis,
                host = ALLOWED_HOST,
                sanitizedPath = sanitizedPath,
                responseBytes = 0L,
                statusCode = 0,
                durationMs = (clockMillis() - startMillis).coerceAtLeast(0L),
                blocked = true,
                errorNote = e::class.java.simpleName
            )
            return FetchResult.Failed(UpdateFailureReason.BLOCKED_URL)
        } catch (e: IOException) {
            recordAudit(
                timestampMillis = startMillis,
                host = ALLOWED_HOST,
                sanitizedPath = sanitizedPath,
                responseBytes = 0L,
                statusCode = 0,
                durationMs = (clockMillis() - startMillis).coerceAtLeast(0L),
                blocked = false,
                errorNote = e::class.java.simpleName
            )
            return FetchResult.Failed(UpdateFailureReason.NETWORK_ERROR)
        }

        val durationMs = (clockMillis() - startMillis).coerceAtLeast(0L)
        if (response.body.size > maxResponseBytes) {
            recordAudit(
                timestampMillis = startMillis,
                host = ALLOWED_HOST,
                sanitizedPath = sanitizedPath,
                responseBytes = response.body.size.toLong(),
                statusCode = response.statusCode,
                durationMs = durationMs,
                blocked = false,
                errorNote = "Response too large"
            )
            return FetchResult.Failed(UpdateFailureReason.INVALID_RESPONSE)
        }

        recordAudit(
            timestampMillis = startMillis,
            host = ALLOWED_HOST,
            sanitizedPath = sanitizedPath,
            responseBytes = response.body.size.toLong(),
            statusCode = response.statusCode,
            durationMs = durationMs,
            blocked = response.statusCode in 300..399,
            errorNote = classifyStatusNote(response.statusCode)
        )

        return FetchResult.Success(response)
    }

    private fun handleResponse(response: UpdateHttpResponse): UpdateCheckOutcome {
        return when (response.statusCode) {
            in 200..299 -> parseSuccessBody(response.body)
            in 300..399 -> UpdateCheckOutcome.Failure(UpdateFailureReason.BLOCKED_URL)
            404 -> UpdateCheckOutcome.Failure(UpdateFailureReason.NO_RELEASE)
            403, 429 -> UpdateCheckOutcome.Failure(UpdateFailureReason.RATE_LIMITED)
            else -> UpdateCheckOutcome.Failure(UpdateFailureReason.NETWORK_ERROR)
        }
    }

    private fun handleReleaseListResponse(
        response: UpdateHttpResponse,
        maxReleases: Int
    ): ReleaseListOutcome {
        return when (response.statusCode) {
            in 200..299 -> GitHubReleaseParser.parseReleaseList(response.body, repoName, maxReleases)
            in 300..399 -> ReleaseListOutcome.Failure(UpdateFailureReason.BLOCKED_URL)
            404 -> ReleaseListOutcome.Failure(UpdateFailureReason.NO_RELEASE)
            403, 429 -> ReleaseListOutcome.Failure(UpdateFailureReason.RATE_LIMITED)
            else -> ReleaseListOutcome.Failure(UpdateFailureReason.NETWORK_ERROR)
        }
    }

    private fun parseSuccessBody(body: ByteArray): UpdateCheckOutcome {
        return when (val parsed = GitHubReleaseParser.parse(body, repoName)) {
            is ReleaseParseResult.Success -> {
                val release = parsed.release
                if (SemVerComparator.isNewerVersion(release.versionName, currentVersion)) {
                    UpdateCheckOutcome.UpdateAvailable(release)
                } else {
                    UpdateCheckOutcome.UpToDate(
                        currentVersion = currentVersion,
                        latestTag = release.tagName
                    )
                }
            }
            ReleaseParseResult.NoEligibleRelease -> {
                UpdateCheckOutcome.Failure(UpdateFailureReason.NO_RELEASE)
            }
            is ReleaseParseResult.BlockedUrl -> {
                UpdateCheckOutcome.Failure(UpdateFailureReason.BLOCKED_URL)
            }
            is ReleaseParseResult.InvalidResponse -> {
                UpdateCheckOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE)
            }
        }
    }

    private fun executeWithUrlConnection(
        request: UpdateHttpRequest,
        maxResponseBytes: Int
    ): UpdateHttpResponse {
        val url = URL(request.url)
        if (!url.protocol.equals("https", ignoreCase = true) || !url.host.equals(ALLOWED_HOST, ignoreCase = false)) {
            throw SecurityException("Blocked non-allowlisted update host")
        }

        val connection = (url.openConnection() as? HttpURLConnection)
            ?: throw IOException("Unsupported URL connection type")
        try {
            if (connection !is HttpsURLConnection) {
                throw SecurityException("HTTPS connection did not negotiate TLS")
            }

            connection.instanceFollowRedirects = false
            connection.connectTimeout = request.connectTimeoutMs
            connection.readTimeout = request.readTimeoutMs
            connection.useCaches = false
            connection.requestMethod = "GET"

            for ((name, value) in STATIC_REQUEST_HEADERS) {
                connection.setRequestProperty(name, value)
            }

            val statusCode = connection.responseCode
            val contentLength = connection.contentLengthLong
            if (contentLength > maxResponseBytes) {
                throw ResponseTooLargeException("Content-Length exceeded limit")
            }

            val stream = if (statusCode in 200..399) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val body = stream?.use { readBoundedBytes(it, maxResponseBytes) } ?: ByteArray(0)
            return UpdateHttpResponse(statusCode = statusCode, body = body)
        } finally {
            connection.disconnect()
        }
    }

    private fun readBoundedBytes(stream: InputStream, maxResponseBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val chunk = ByteArray(READ_BUFFER_BYTES)
        var total = 0
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            total += read
            if (total > maxResponseBytes) {
                throw ResponseTooLargeException("Response body exceeded $maxResponseBytes bytes")
            }
            output.write(chunk, 0, read)
        }
        return output.toByteArray()
    }

    private fun isAllowedApiUrl(
        url: String,
        expectedPath: String,
        expectedQuery: String? = null
    ): Boolean {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return false
        }
        return uri.scheme == "https" &&
            uri.host == ALLOWED_HOST &&
            uri.rawUserInfo == null &&
            uri.port == -1 &&
            uri.rawPath == expectedPath &&
            uri.rawQuery == expectedQuery &&
            uri.rawFragment == null
    }

    private fun recordAudit(
        timestampMillis: Long,
        host: String,
        sanitizedPath: String,
        responseBytes: Long,
        statusCode: Int,
        durationMs: Long,
        blocked: Boolean,
        errorNote: String?
    ) {
        auditLogger.record(
            NetworkAuditEntry(
                timestampMillis = timestampMillis,
                method = "GET",
                host = host,
                sanitizedPath = sanitizedPath,
                requestBytes = 0L,
                responseBytes = responseBytes,
                statusCode = statusCode,
                durationMs = durationMs,
                providerType = PROVIDER_TYPE,
                blocked = blocked,
                errorNote = errorNote
            )
        )
    }

    private fun classifyStatusNote(statusCode: Int): String? {
        return when (statusCode) {
            in 200..299 -> null
            in 300..399 -> "Redirect blocked"
            404 -> "No published release"
            403, 429 -> "Rate limited"
            else -> "HTTP $statusCode"
        }
    }

    private fun shouldRecordCheckTimestamp(outcome: UpdateCheckOutcome): Boolean {
        return when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable,
            is UpdateCheckOutcome.UpToDate -> true
            is UpdateCheckOutcome.Failure -> outcome.reason == UpdateFailureReason.NO_RELEASE ||
                outcome.reason == UpdateFailureReason.RATE_LIMITED
            UpdateCheckOutcome.SkippedInterval,
            UpdateCheckOutcome.DisabledInOfflineEdition -> false
        }
    }

    private sealed interface FetchResult {
        data class Success(val response: UpdateHttpResponse) : FetchResult
        data class Failed(val reason: UpdateFailureReason) : FetchResult
    }

    private class ResponseTooLargeException(message: String) : IOException(message)

    companion object {
        const val ALLOWED_HOST = "api.github.com"
        const val PROVIDER_TYPE = "UPDATE_CHECK"
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000
        const val MAX_RESPONSE_BYTES = GitHubReleaseParser.MAX_RELEASE_JSON_BYTES
        const val MAX_RELEASE_LIST_BYTES = GitHubReleaseParser.MAX_RELEASE_LIST_JSON_BYTES

        private const val DEFAULT_RELEASE_LIST_LIMIT = 10
        private const val MIN_RELEASE_LIST_LIMIT = 1
        private const val MAX_RELEASE_LIST_LIMIT = 20
        private const val READ_BUFFER_BYTES = 8 * 1024
        private val REPO_NAME_REGEX = Regex("^(Pharos[A-Za-z]+|arca)$")

        val STATIC_REQUEST_HEADERS: Map<String, String> = mapOf(
            "User-Agent" to "PharosUpdater/1.0",
            "Accept" to "application/vnd.github+json",
            "Cache-Control" to "no-store"
        )

        /**
         * Creates an update checker wired to the process-wide [PersistentNetworkAudit] logger.
         */
        fun create(
            context: Context,
            repoName: String,
            currentVersion: String,
            isOfflineEdition: Boolean
        ): GitHubReleaseUpdateChecker {
            return GitHubReleaseUpdateChecker(
                repoName = repoName,
                currentVersion = currentVersion,
                isOfflineEdition = isOfflineEdition,
                auditLogger = PersistentNetworkAudit.getOrCreate(context)
            )
        }
    }
}
