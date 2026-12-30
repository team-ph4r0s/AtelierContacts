package team.pharos.suite.security

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.nio.file.Files
import java.util.Locale
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import team.pharos.suite.catalog.GITHUB_ORG
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.sanitizeUrlPath

class SuiteDownloadClient(
    private val auditLogger: NetworkAuditLogger,
    private val clockMillis: () -> Long,
) {
    constructor(auditLogger: NetworkAuditLogger) : this(auditLogger, System::currentTimeMillis)
    constructor() : this(NetworkAuditLogger(), System::currentTimeMillis)

    sealed class DownloadError(message: String) : Exception(message) {
        class BlockedUrl(message: String = "Download URL rejected by policy") : DownloadError(message)
        class TooManyRedirects(message: String = "Exceeded maximum redirect hops") : DownloadError(message)
        class TooLarge(message: String = "Response exceeded maximum allowed size") : DownloadError(message)
        class HttpError(val code: Int, message: String = "HTTP error $code") : DownloadError(message)
        class NetworkError(message: String = "Network error", cause: Throwable? = null) : DownloadError(message) {
            init {
                if (cause != null) {
                    initCause(cause)
                }
            }
        }
        class Cancelled(message: String = "Download cancelled") : DownloadError(message)
    }

    fun downloadText(
        url: String,
        expectedRepo: String,
        expectedFileName: String,
        maxBytes: Long = MAX_CHECKSUMS_BYTES,
    ): ByteArray {
        requirePositiveLimit(maxBytes)
        val buffer = ByteArrayOutputStream()
        executeDownload(
            initialUrl = url,
            expectedRepo = expectedRepo,
            expectedFileName = expectedFileName,
            maxBytes = maxBytes,
            isCancelled = { false },
            onProgress = { _, _ -> },
            outputFactory = { buffer },
            resetOutput = { buffer.reset() },
        )
        return buffer.toByteArray()
    }

    fun downloadFile(
        url: String,
        expectedRepo: String,
        expectedFileName: String,
        destinationDir: File,
        maxBytes: Long = MAX_APK_BYTES,
        isCancelled: () -> Boolean = { false },
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File {
        requirePositiveLimit(maxBytes)
        val safeName = validateSafeToken(expectedFileName)
            ?: throw DownloadError.BlockedUrl("Invalid target filename")

        val canonicalDir = prepareDestinationDir(destinationDir)
        val partFile = File(canonicalDir, "$safeName-${UUID.randomUUID()}.part")
        verifyContainedInDir(canonicalDir, partFile)
        deleteQuietly(partFile)

        try {
            executeDownload(
                initialUrl = url,
                expectedRepo = expectedRepo,
                expectedFileName = safeName,
                maxBytes = maxBytes,
                isCancelled = isCancelled,
                onProgress = onProgress,
                outputFactory = {
                    verifyContainedInDir(canonicalDir, partFile)
                    FileOutputStream(partFile, false)
                },
                resetOutput = { deleteQuietly(partFile) },
            )
            return partFile
        } catch (t: Throwable) {
            deleteQuietly(partFile)
            throw t
        }
    }

    private fun executeDownload(
        initialUrl: String,
        expectedRepo: String,
        expectedFileName: String,
        maxBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        outputFactory: () -> OutputStream,
        resetOutput: () -> Unit,
    ) {
        var currentUrl = initialUrl
        var isInitialHop = true
        var redirectCount = 0

        while (true) {
            val hopStartMs = clockMillis()
            val safeHost = safeHostForAudit(currentUrl)
            val sanitizedPath = sanitizeUrlPath(currentUrl)

            if (isCancelled()) {
                recordAudit(
                    timestampMillis = hopStartMs,
                    host = safeHost,
                    sanitizedPath = sanitizedPath,
                    responseBytes = 0L,
                    statusCode = 0,
                    blocked = false,
                    errorNote = "Cancelled",
                )
                throw DownloadError.Cancelled()
            }

            if (!isAllowedDownloadUrl(currentUrl, isInitialHop, expectedRepo, expectedFileName)) {
                recordAudit(
                    timestampMillis = hopStartMs,
                    host = safeHost,
                    sanitizedPath = sanitizedPath,
                    responseBytes = 0L,
                    statusCode = 0,
                    blocked = true,
                    errorNote = "Blocked by download allowlist",
                )
                throw DownloadError.BlockedUrl("URL rejected by download allowlist")
            }

            val connection = openHttpsConnection(currentUrl, hopStartMs, safeHost, sanitizedPath)
            var statusCode = 0
            var bytesRead = 0L

            try {
                statusCode = connection.responseCode

                if (statusCode in REDIRECT_STATUS_CODES) {
                    val location = connection.getHeaderField("Location")?.trim()
                    recordAudit(
                        timestampMillis = hopStartMs,
                        host = safeHost,
                        sanitizedPath = sanitizedPath,
                        responseBytes = 0L,
                        statusCode = statusCode,
                        blocked = false,
                        errorNote = "Redirect",
                    )

                    if (redirectCount >= MAX_REDIRECT_HOPS) {
                        throw DownloadError.TooManyRedirects()
                    }
                    if (location.isNullOrEmpty() || containsUnsafeChars(location)) {
                        throw DownloadError.BlockedUrl("Invalid redirect location header")
                    }

                    val nextUrl = resolveRedirectUrl(currentUrl, location)
                    currentUrl = nextUrl
                    isInitialHop = false
                    redirectCount += 1
                    continue
                }

                if (statusCode !in 200..299) {
                    recordAudit(
                        timestampMillis = hopStartMs,
                        host = safeHost,
                        sanitizedPath = sanitizedPath,
                        responseBytes = 0L,
                        statusCode = statusCode,
                        blocked = false,
                        errorNote = "HTTP $statusCode",
                    )
                    throw DownloadError.HttpError(statusCode)
                }

                val declaredLength = readDeclaredContentLength(connection)
                if (declaredLength > maxBytes) {
                    throw DownloadError.TooLarge("Declared content length exceeds $maxBytes bytes")
                }

                resetOutput()
                bytesRead = streamBoundedBody(
                    connection = connection,
                    outputFactory = outputFactory,
                    maxBytes = maxBytes,
                    totalBytes = declaredLength,
                    isCancelled = isCancelled,
                    onProgress = onProgress,
                )

                recordAudit(
                    timestampMillis = hopStartMs,
                    host = safeHost,
                    sanitizedPath = sanitizedPath,
                    responseBytes = bytesRead,
                    statusCode = statusCode,
                    blocked = false,
                    errorNote = null,
                )
                return
            } catch (e: DownloadError) {
                if (e is DownloadError.TooLarge || e is DownloadError.Cancelled) {
                    recordAudit(
                        timestampMillis = hopStartMs,
                        host = safeHost,
                        sanitizedPath = sanitizedPath,
                        responseBytes = bytesRead,
                        statusCode = statusCode,
                        blocked = e is DownloadError.TooLarge,
                        errorNote = if (e is DownloadError.TooLarge) "Response exceeds size limit" else "Cancelled",
                    )
                }
                throw e
            } catch (e: IOException) {
                recordAudit(
                    timestampMillis = hopStartMs,
                    host = safeHost,
                    sanitizedPath = sanitizedPath,
                    responseBytes = bytesRead,
                    statusCode = statusCode,
                    blocked = false,
                    errorNote = e.javaClass.simpleName,
                )
                throw DownloadError.NetworkError("Network transfer failed", e)
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun openHttpsConnection(
        urlString: String,
        hopStartMs: Long,
        safeHost: String,
        sanitizedPath: String,
    ): HttpsURLConnection {
        val rawConnection = try {
            URL(urlString).openConnection()
        } catch (e: IOException) {
            recordAudit(
                timestampMillis = hopStartMs,
                host = safeHost,
                sanitizedPath = sanitizedPath,
                responseBytes = 0L,
                statusCode = 0,
                blocked = false,
                errorNote = e.javaClass.simpleName,
            )
            throw DownloadError.NetworkError("Failed to open HTTPS connection", e)
        }

        val connection = rawConnection as? HttpsURLConnection
        if (connection == null) {
            recordAudit(
                timestampMillis = hopStartMs,
                host = safeHost,
                sanitizedPath = sanitizedPath,
                responseBytes = 0L,
                statusCode = 0,
                blocked = true,
                errorNote = "Non-HTTPS connection rejected",
            )
            throw DownloadError.BlockedUrl("Connection did not negotiate HTTPS")
        }

        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.useCaches = false
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept-Encoding", "identity")
        return connection
    }

    private fun streamBoundedBody(
        connection: HttpsURLConnection,
        outputFactory: () -> OutputStream,
        maxBytes: Long,
        totalBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Long {
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var downloaded = 0L
        connection.inputStream.use { input ->
            outputFactory().use { output ->
                while (true) {
                    if (isCancelled()) {
                        throw DownloadError.Cancelled()
                    }
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > maxBytes - downloaded) {
                        throw DownloadError.TooLarge("Downloaded stream exceeds $maxBytes bytes")
                    }
                    output.write(buffer, 0, read)
                    downloaded += read
                    onProgress(downloaded, totalBytes)
                }
                output.flush()
            }
        }
        return downloaded
    }

    private fun readDeclaredContentLength(connection: HttpsURLConnection): Long {
        val fromApi = connection.contentLengthLong
        if (fromApi >= 0L) return fromApi
        val header = connection.getHeaderField("Content-Length")?.trim() ?: return -1L
        return header.toLongOrNull()?.takeIf { it >= 0L } ?: -1L
    }

    private fun resolveRedirectUrl(currentUrl: String, location: String): String {
        return try {
            URI(currentUrl).resolve(location).toString()
        } catch (_: IllegalArgumentException) {
            throw DownloadError.BlockedUrl("Malformed redirect URI")
        } catch (_: URISyntaxException) {
            throw DownloadError.BlockedUrl("Malformed redirect URI")
        }
    }

    private fun prepareDestinationDir(destinationDir: File): File {
        val canonicalDir = destinationDir.canonicalFile
        if (!canonicalDir.exists() && !canonicalDir.mkdirs()) {
            throw DownloadError.NetworkError("Failed to create download directory")
        }
        if (!canonicalDir.isDirectory) {
            throw DownloadError.BlockedUrl("Download destination is not a directory")
        }
        return canonicalDir
    }

    private fun verifyContainedInDir(canonicalDir: File, targetFile: File) {
        val dirPrefix = canonicalDir.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        if (!targetFile.canonicalPath.startsWith(dirPrefix)) {
            throw DownloadError.BlockedUrl("Download path escaped destination directory")
        }
    }

    private fun requirePositiveLimit(maxBytes: Long) {
        if (maxBytes <= 0L) {
            throw IllegalArgumentException("maxBytes must be positive")
        }
    }

    private fun recordAudit(
        timestampMillis: Long,
        host: String,
        sanitizedPath: String,
        responseBytes: Long,
        statusCode: Int,
        blocked: Boolean,
        errorNote: String?,
    ) {
        val durationMs = (clockMillis() - timestampMillis).coerceAtLeast(0L)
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
                providerType = AUDIT_PROVIDER_TYPE,
                blocked = blocked,
                errorNote = errorNote,
            )
        )
    }

    private fun safeHostForAudit(rawUrl: String): String {
        return try {
            URI(rawUrl).host?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: "invalid-host"
        } catch (_: URISyntaxException) {
            "invalid-host"
        }
    }

    companion object {
        const val MAX_REDIRECT_HOPS = 3
        const val MAX_APK_BYTES = 64L * 1024L * 1024L
        const val MAX_CHECKSUMS_BYTES = 64L * 1024L
        const val DOWNLOAD_SUBDIR = "pharos_downloads"

        private const val INITIAL_HOST = "github.com"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val STREAM_BUFFER_BYTES = 32 * 1024
        private const val MAX_URL_LENGTH = 4096
        private const val USER_AGENT = "PharosSuite/2.1"
        private const val AUDIT_PROVIDER_TYPE = "SUITE_UPDATER"

        val ALLOWED_HOSTS: Set<String> = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )

        private val CDN_REDIRECT_HOSTS: Set<String> = setOf(
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )

        private val REDIRECT_STATUS_CODES: Set<Int> = setOf(301, 302, 303, 307, 308)
        private val SAFE_TOKEN_REGEX = Regex("^[A-Za-z0-9._-]+$")
        private val FORBIDDEN_ENCODED_SUBSTRINGS = listOf("%2f", "%5c", "%00", "%2e")

        fun isAllowedDownloadUrl(
            rawUrl: String,
            isInitialHop: Boolean,
            expectedRepo: String? = null,
            expectedFileName: String? = null,
        ): Boolean {
            if (rawUrl.isBlank() || rawUrl.length > MAX_URL_LENGTH) return false
            if (containsUnsafeChars(rawUrl)) return false

            val uri = try {
                URI(rawUrl)
            } catch (_: URISyntaxException) {
                return false
            }

            if (uri.scheme?.equals("https", ignoreCase = true) != true) return false
            if (uri.rawUserInfo != null) return false
            val rawAuthority = uri.rawAuthority ?: return false
            if ('@' in rawAuthority || rawAuthority.endsWith(':')) return false
            if (uri.port != -1) return false

            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            if (host.isEmpty() || host.endsWith('.')) return false

            if (uri.rawFragment != null || '#' in rawUrl) return false

            val rawPath = uri.rawPath ?: return false
            if (!rawPath.startsWith('/')) return false
            val lowerPath = rawPath.lowercase(Locale.ROOT)
            if (".." in lowerPath || "//" in lowerPath) return false
            if (FORBIDDEN_ENCODED_SUBSTRINGS.any { it in lowerPath }) return false

            return if (isInitialHop) {
                isAllowedInitialHop(host, rawUrl, uri, rawPath, expectedRepo, expectedFileName)
            } else if (host == INITIAL_HOST) {
                isAllowedGitHubRedirectHop(host, rawUrl, uri, rawPath, expectedRepo, expectedFileName)
            } else {
                host in CDN_REDIRECT_HOSTS
            }
        }

        private fun isAllowedGitHubRedirectHop(
            host: String,
            rawUrl: String,
            uri: URI,
            rawPath: String,
            expectedRepo: String?,
            expectedFileName: String?,
        ): Boolean {
            if (uri.rawQuery != null || '?' in rawUrl) return false
            if (expectedRepo != null || expectedFileName != null) {
                return isAllowedInitialHop(host, rawUrl, uri, rawPath, expectedRepo, expectedFileName)
            }
            val orgPrefix = "/$GITHUB_ORG/"
            if (!rawPath.startsWith(orgPrefix)) return false
            val remainder = rawPath.substring(orgPrefix.length)
            val repoSegment = remainder.substringBefore('/')
            return validateSafeToken(repoSegment) != null
        }

        private fun isAllowedInitialHop(
            host: String,
            rawUrl: String,
            uri: URI,
            rawPath: String,
            expectedRepo: String?,
            expectedFileName: String?,
        ): Boolean {
            if (host != INITIAL_HOST) return false
            if (uri.rawQuery != null || '?' in rawUrl) return false

            val repo = validateSafeToken(expectedRepo) ?: return false
            val fileName = validateSafeToken(expectedFileName) ?: return false

            val prefix = "/$GITHUB_ORG/$repo/releases/download/"
            val suffix = "/$fileName"
            if (!rawPath.startsWith(prefix) || !rawPath.endsWith(suffix)) return false

            val tagEndIndex = rawPath.length - suffix.length
            if (tagEndIndex <= prefix.length) return false

            val tagSegment = rawPath.substring(prefix.length, tagEndIndex)
            return tagSegment.isNotEmpty() &&
                '/' !in tagSegment &&
                tagSegment != "." &&
                ".." !in tagSegment
        }

        private fun validateSafeToken(value: String?): String? {
            if (value.isNullOrEmpty()) return null
            if (!SAFE_TOKEN_REGEX.matches(value)) return null
            if (value == "." || ".." in value) return null
            return value
        }

        private fun containsUnsafeChars(value: String): Boolean {
            return value.any { ch -> ch <= ' ' || ch == '\u007F' || ch == '\\' }
        }

        private fun deleteQuietly(file: File) {
            try {
                if (file.exists()) {
                    file.delete()
                }
            } catch (_: SecurityException) {
                // Ignore cleanup failure for non-accessible temp file.
            }
        }

        fun clearDownloadCache(context: Context): Long {
            val cacheRoot = File(context.cacheDir, DOWNLOAD_SUBDIR)
            if (!cacheRoot.exists()) return 0L
            val canonicalRoot = try {
                cacheRoot.canonicalFile
            } catch (_: IOException) {
                return 0L
            }
            val rootPrefix = canonicalRoot.path.let {
                if (it.endsWith(File.separator)) it else it + File.separator
            }
            return deleteContainedFiles(canonicalRoot, rootPrefix)
        }

        private fun deleteContainedFiles(dir: File, rootPrefix: String): Long {
            val children = dir.listFiles() ?: return 0L
            var freedBytes = 0L
            for (child in children) {
                if (Files.isSymbolicLink(child.toPath())) {
                    deleteQuietly(child)
                    continue
                }
                val canonicalChild = try {
                    child.canonicalFile
                } catch (_: IOException) {
                    continue
                }
                if (!canonicalChild.path.startsWith(rootPrefix)) continue

                if (canonicalChild.isDirectory) {
                    freedBytes += deleteContainedFiles(canonicalChild, rootPrefix)
                    canonicalChild.delete()
                } else {
                    val length = canonicalChild.length()
                    if (canonicalChild.delete()) {
                        freedBytes += length
                    }
                }
            }
            return freedBytes
        }
    }
}
