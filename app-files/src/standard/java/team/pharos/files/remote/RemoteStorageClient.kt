package team.pharos.files.remote

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.util.Locale

enum class RemoteErrorCode {
    AUTH_FAILED,
    HOST_KEY_UNKNOWN,
    HOST_KEY_MISMATCH,
    PLAINTEXT_BLOCKED,
    TLS_ERROR,
    CONNECTION_FAILED,
    TIMEOUT,
    NOT_FOUND,
    PERMISSION_DENIED,
    INVALID_PATH,
    UNSUPPORTED,
    SIZE_LIMIT_EXCEEDED,
    IO_ERROR
}

sealed class RemoteOpResult<out T> {
    data class Success<out T>(val value: T) : RemoteOpResult<T>()
    data class HostKeyChallenge(val verification: HostKeyVerificationResult) : RemoteOpResult<Nothing>()
    data class Failure(val code: RemoteErrorCode, val message: String) : RemoteOpResult<Nothing>()
}

class RemoteSizeLimitExceededException(message: String) : IOException(message)

interface RemoteStorageClient : AutoCloseable {
    val profile: RemoteProfile
    fun testConnection(): RemoteOpResult<Unit>
    fun list(remotePath: String): RemoteOpResult<List<RemoteEntry>>
    fun stat(remotePath: String): RemoteOpResult<RemoteEntry>
    fun download(remotePath: String, output: OutputStream, onProgress: (Long) -> Unit = {}): RemoteOpResult<Long>
    fun upload(remotePath: String, input: InputStream, sizeBytes: Long = -1L, onProgress: (Long) -> Unit = {}): RemoteOpResult<Long>
    fun mkdir(remotePath: String): RemoteOpResult<Unit>
    fun rename(fromPath: String, toPath: String): RemoteOpResult<Unit>
    fun delete(remotePath: String, isDirectory: Boolean): RemoteOpResult<Unit>
    override fun close() {}
}

object RemotePathSanitizer {
    const val MAX_TRANSFER_BYTES: Long = 512L * 1024L * 1024L
    const val DEFAULT_CONNECT_TIMEOUT_MS: Int = 15_000
    const val DEFAULT_READ_TIMEOUT_MS: Int = 30_000
    const val IO_BUFFER_BYTES: Int = 16 * 1024

    fun normalize(rawPath: String): String {
        require(rawPath.length <= MAX_PATH_LENGTH) {
            "Path exceeds maximum allowed length"
        }
        requireNoControlChars(rawPath, "Path")
        require(!rawPath.contains('\\')) {
            "Path must not contain backslashes"
        }
        if (rawPath.isEmpty()) {
            return "/"
        }

        val lower = rawPath.lowercase(Locale.ROOT)
        require(!lower.contains("%2e%2e")) {
            "Path must not contain encoded traversal sequences"
        }

        val normalizedSegments = ArrayList<String>()
        for (segment in rawPath.split('/')) {
            if (segment.isEmpty() || segment == ".") {
                continue
            }
            require(segment != "..") {
                "Path must not contain parent directory traversal"
            }
            val lowerSegment = segment.lowercase(Locale.ROOT)
            require(lowerSegment != ".%2e" && lowerSegment != "%2e.") {
                "Path must not contain encoded traversal sequences"
            }
            normalizedSegments.add(segment)
        }

        if (normalizedSegments.isEmpty()) {
            return "/"
        }

        val result = buildString {
            for (segment in normalizedSegments) {
                append('/')
                append(segment)
            }
        }
        require(result.length <= MAX_PATH_LENGTH) {
            "Path exceeds maximum allowed length"
        }
        return result
    }

    fun join(base: String, child: String): String {
        val normalizedBase = normalize(base)
        require(child.isNotEmpty()) {
            "Name must not be empty"
        }
        require(child.length <= MAX_PATH_LENGTH) {
            "Name exceeds maximum allowed length"
        }
        requireNoControlChars(child, "Name")
        require(!child.contains('/') && !child.contains('\\')) {
            "Name must not contain path separators"
        }
        require(child != "." && child != "..") {
            "Name must not be a traversal segment"
        }
        val lowerChild = child.lowercase(Locale.ROOT)
        require(!lowerChild.contains("%2e%2e") && lowerChild != ".%2e" && lowerChild != "%2e.") {
            "Name must not contain encoded traversal sequences"
        }

        val combined = if (normalizedBase == "/") {
            "/$child"
        } else {
            "$normalizedBase/$child"
        }
        return normalize(combined)
    }

    fun parent(normalizedPath: String): String {
        val normalized = normalize(normalizedPath)
        if (normalized == "/") {
            return "/"
        }
        val lastSlash = normalized.lastIndexOf('/')
        return if (lastSlash <= 0) "/" else normalized.substring(0, lastSlash)
    }

    fun fileName(normalizedPath: String): String {
        val normalized = normalize(normalizedPath)
        if (normalized == "/") {
            return ""
        }
        val lastSlash = normalized.lastIndexOf('/')
        return normalized.substring(lastSlash + 1)
    }

    fun copyBounded(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long = MAX_TRANSFER_BYTES,
        onProgress: (Long) -> Unit = {}
    ): Long {
        require(maxBytes >= 0L) {
            "Maximum transfer size must be non-negative"
        }
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var total = 0L
        try {
            while (true) {
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedIOException("Transfer cancelled")
                }
                val read = input.read(buffer)
                if (read < 0) {
                    break
                }
                if (read == 0) {
                    continue
                }
                if (read.toLong() > maxBytes - total) {
                    throw RemoteSizeLimitExceededException("File exceeds maximum transfer size")
                }
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedIOException("Transfer cancelled")
                }
                output.write(buffer, 0, read)
                total += read.toLong()
                onProgress(total)
            }
            output.flush()
            return total
        } finally {
            buffer.fill(0)
        }
    }

    private fun requireNoControlChars(value: String, label: String) {
        for (ch in value) {
            require(ch.code >= 0x20 && ch.code != 0x7F) {
                "$label must not contain control characters"
            }
        }
    }
}
