package team.pharos.files.remote

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileAllInformation
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Arrays
import java.util.EnumSet
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * SMB2/3 remote storage client backed by SMBJ (`0.15.0`).
 *
 * Security invariants:
 * - Always requires SMB packet signing (`withSigningRequired(true)`).
 * - Enables SMB3 encryption by default via `profile.requireSmbEncryption`.
 * - Passes [BCSecurityProvider] explicitly to [SmbConfig]; never mutates global
 *   `java.security.Security` providers.
 * - Copies password credentials before authenticating and zeroizes the copy in `finally`.
 * - Records every operation through [RemoteAuditAdapter] with `sanitizedPath = "/"`.
 */
class SmbClient(
    override val profile: RemoteProfile,
    private val secret: RemoteSecret?,
    private val auditAdapter: RemoteAuditAdapter
) : RemoteStorageClient {

    private val lock = Any()
    private var closed = false
    private var activeClient: SMBClient? = null
    private var activeConnection: Connection? = null
    private var activeSession: Session? = null
    private var activeShare: DiskShare? = null

    override fun testConnection(): RemoteOpResult<Unit> =
        executeAudited(OP_TEST) {
            withShare { share ->
                share.getFileInformation(SMB_ROOT_PATH)
                AuditedOutcome(RemoteOpResult.Success(Unit))
            }
        }

    override fun list(remotePath: String): RemoteOpResult<List<RemoteEntry>> =
        executeAudited(OP_LIST) {
            val posixPath = RemotePathSanitizer.normalize(remotePath)
            val smbPath = normalizeToSmbPath(posixPath)
            withShare { share ->
                val rawEntries = share.list(smbPath)
                if (rawEntries.size > MAX_LISTING_ENTRIES) {
                    throw RemoteSizeLimitExceededException("SMB directory listing exceeded entry limit")
                }
                val entries = rawEntries.mapNotNull { info -> toRemoteEntry(posixPath, info) }
                    .sortedWith(
                        compareByDescending<RemoteEntry> { it.isDirectory }
                            .thenBy { it.name.lowercase(Locale.ROOT) }
                    )
                AuditedOutcome(RemoteOpResult.Success(entries))
            }
        }

    override fun stat(remotePath: String): RemoteOpResult<RemoteEntry> =
        executeAudited(OP_STAT) {
            val posixPath = RemotePathSanitizer.normalize(remotePath)
            val smbPath = normalizeToSmbPath(posixPath)
            val shareName = validateSmbShareName(profile.shareName)
            withShare { share ->
                val info: FileAllInformation = share.getFileInformation(smbPath)
                val isDir = info.standardInformation.isDirectory
                val sizeBytes = if (isDir) 0L else info.standardInformation.endOfFile.coerceAtLeast(0L)
                val modifiedMillis = info.basicInformation.lastWriteTime?.toEpochMillis()?.coerceAtLeast(0L) ?: 0L
                val name = if (posixPath == "/") shareName else RemotePathSanitizer.fileName(posixPath)
                AuditedOutcome(
                    RemoteOpResult.Success(
                        RemoteEntry(
                            name = name,
                            path = posixPath,
                            isDirectory = isDir,
                            sizeBytes = sizeBytes,
                            modifiedAtMillis = modifiedMillis
                        )
                    )
                )
            }
        }

    override fun download(
        remotePath: String,
        output: OutputStream,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> =
        executeAudited(OP_DOWNLOAD) {
            val smbPath = requireNonRootSmbPath(remotePath)
            withShare { share ->
                val copied = share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
                    SMB2CreateDisposition.FILE_OPEN,
                    EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
                ).use { smbFile ->
                    smbFile.inputStream.use { input ->
                        RemotePathSanitizer.copyBounded(
                            input = input,
                            output = output,
                            onProgress = onProgress
                        )
                    }
                }
                AuditedOutcome(
                    result = RemoteOpResult.Success(copied),
                    bytesTransferred = copied
                )
            }
        }

    override fun upload(
        remotePath: String,
        input: InputStream,
        sizeBytes: Long,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> =
        executeAudited(OP_UPLOAD) {
            if (sizeBytes > RemotePathSanitizer.MAX_TRANSFER_BYTES) {
                return@executeAudited AuditedOutcome(
                    RemoteOpResult.Failure(
                        RemoteErrorCode.SIZE_LIMIT_EXCEEDED,
                        "File exceeds maximum transfer size"
                    )
                )
            }
            val smbPath = requireNonRootSmbPath(remotePath)
            withShare { share ->
                val copied = share.openFile(
                    smbPath,
                    EnumSet.of(AccessMask.GENERIC_WRITE),
                    EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                    EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ),
                    SMB2CreateDisposition.FILE_OVERWRITE_IF,
                    EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
                ).use { smbFile ->
                    smbFile.outputStream.use { out ->
                        RemotePathSanitizer.copyBounded(
                            input = input,
                            output = out,
                            onProgress = onProgress
                        )
                    }
                }
                AuditedOutcome(
                    result = RemoteOpResult.Success(copied),
                    bytesTransferred = copied
                )
            }
        }

    override fun mkdir(remotePath: String): RemoteOpResult<Unit> =
        executeAudited(OP_MKDIR) {
            val smbPath = requireNonRootSmbPath(remotePath)
            withShare { share ->
                share.mkdir(smbPath)
                AuditedOutcome(RemoteOpResult.Success(Unit))
            }
        }

    override fun rename(fromPath: String, toPath: String): RemoteOpResult<Unit> =
        executeAudited(OP_RENAME) {
            val fromSmb = requireNonRootSmbPath(fromPath)
            val toSmb = requireNonRootSmbPath(toPath)
            withShare { share ->
                share.open(
                    fromSmb,
                    EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    EnumSet.noneOf(SMB2CreateOptions::class.java)
                ).use { entry ->
                    entry.rename(toSmb, false)
                }
                AuditedOutcome(RemoteOpResult.Success(Unit))
            }
        }

    override fun delete(remotePath: String, isDirectory: Boolean): RemoteOpResult<Unit> =
        executeAudited(OP_DELETE) {
            val smbPath = requireNonRootSmbPath(remotePath)
            withShare { share ->
                if (isDirectory) {
                    share.rmdir(smbPath, false)
                } else {
                    share.rm(smbPath)
                }
                AuditedOutcome(RemoteOpResult.Success(Unit))
            }
        }

    override fun close() {
        val shareToClose: DiskShare?
        val sessionToClose: Session?
        val connectionToClose: Connection?
        val clientToClose: SMBClient?
        synchronized(lock) {
            closed = true
            shareToClose = activeShare
            sessionToClose = activeSession
            connectionToClose = activeConnection
            clientToClose = activeClient
            activeShare = null
            activeSession = null
            activeConnection = null
            activeClient = null
        }
        closeQuietly(shareToClose)
        closeQuietly(sessionToClose)
        closeQuietly(connectionToClose)
        closeQuietly(clientToClose)
    }

    private fun <T> executeAudited(
        operation: String,
        block: () -> AuditedOutcome<T>
    ): RemoteOpResult<T> {
        val startedAtNanos = System.nanoTime()
        var bytesTransferred = 0L
        var statusCode = HTTP_OK
        var errorNote: String? = null

        val result: RemoteOpResult<T> = try {
            if (profile.protocol != RemoteProtocol.SMB) {
                RemoteOpResult.Failure(RemoteErrorCode.UNSUPPORTED, "Profile protocol is not SMB")
            } else {
                val outcome = block()
                bytesTransferred = outcome.bytesTransferred
                outcome.result
            }
        } catch (error: CancellationException) {
            val durationMs = TimeUnit.NANOSECONDS.toMillis(
                (System.nanoTime() - startedAtNanos).coerceAtLeast(0L)
            )
            auditAdapter.record(
                host = profile.host,
                protocol = RemoteProtocol.SMB,
                operation = operation,
                bytesTransferred = bytesTransferred,
                statusCode = 0,
                durationMs = durationMs,
                blocked = false,
                errorNote = "CANCELLED"
            )
            throw error
        } catch (error: Throwable) {
            mapException(error)
        }

        if (result is RemoteOpResult.Failure) {
            statusCode = statusCodeFor(result.code)
            errorNote = result.code.name
        }

        val durationMs = TimeUnit.NANOSECONDS.toMillis(
            (System.nanoTime() - startedAtNanos).coerceAtLeast(0L)
        )
        auditAdapter.record(
            host = profile.host,
            protocol = RemoteProtocol.SMB,
            operation = operation,
            bytesTransferred = bytesTransferred,
            statusCode = statusCode,
            durationMs = durationMs,
            blocked = false,
            errorNote = errorNote
        )
        return result
    }

    private fun <T> withShare(action: (DiskShare) -> T): T {
        synchronized(lock) {
            if (closed) {
                throw SmbClientClosedException()
            }
        }
        val validHost = stripIpv6Brackets(validateHost(profile.host))
        val validPort = validatePort(profile.port)
        val validShare = validateSmbShareName(profile.shareName)
        require(profile.username.none { it == '\r' || it == '\n' || it == '\u0000' || it.code < 0x20 || it.code == 0x7F }) {
            "SMB username must not contain control characters"
        }
        require(profile.domain.none { it == '\r' || it == '\n' || it == '\u0000' || it.code < 0x20 || it.code == 0x7F }) {
            "SMB domain must not contain control characters"
        }
        val config = buildSmbConfig(profile.requireSmbEncryption)

        var client: SMBClient? = null
        var connection: Connection? = null
        var session: Session? = null
        var share: DiskShare? = null
        var passwordCopy: CharArray? = null

        try {
            val authContext = when (profile.authMode) {
                RemoteAuthMode.PASSWORD -> {
                    val rawPassword = secret?.password ?: throw SmbAuthMissingException()
                    val copy = rawPassword.copyOf()
                    passwordCopy = copy
                    val domain = profile.domain.trim().takeIf { it.isNotEmpty() }
                    AuthenticationContext(profile.username, copy, domain)
                }
                RemoteAuthMode.GUEST -> AuthenticationContext.guest()
                else -> throw SmbUnsupportedAuthException()
            }

            val smbClient = SMBClient(config)
            client = smbClient
            synchronized(lock) {
                if (closed) {
                    throw SmbClientClosedException()
                }
                activeClient = smbClient
            }

            val conn = smbClient.connect(validHost, validPort)
            connection = conn
            synchronized(lock) {
                if (closed) {
                    throw SmbClientClosedException()
                }
                activeConnection = conn
            }

            val sess = conn.authenticate(authContext)
            session = sess
            synchronized(lock) {
                if (closed) {
                    throw SmbClientClosedException()
                }
                activeSession = sess
            }

            val connectedShare = sess.connectShare(validShare)
            if (connectedShare !is DiskShare) {
                closeQuietly(connectedShare)
                throw SmbUnsupportedShareException()
            }
            share = connectedShare
            synchronized(lock) {
                if (closed) {
                    throw SmbClientClosedException()
                }
                activeShare = connectedShare
            }

            return action(connectedShare)
        } finally {
            passwordCopy?.let { Arrays.fill(it, '\u0000') }
            closeQuietly(share)
            closeQuietly(session)
            closeQuietly(connection)
            closeQuietly(client)
            synchronized(lock) {
                if (activeShare === share) activeShare = null
                if (activeSession === session) activeSession = null
                if (activeConnection === connection) activeConnection = null
                if (activeClient === client) activeClient = null
            }
        }
    }

    private fun toRemoteEntry(
        parentPosixPath: String,
        info: FileIdBothDirectoryInformation
    ): RemoteEntry? {
        val name = info.fileName ?: return null
        if (name.isEmpty() || name == "." || name == "..") {
            return null
        }
        val entryPath = runCatching { RemotePathSanitizer.join(parentPosixPath, name) }.getOrNull()
            ?: return null
        val isDir = EnumWithValue.EnumUtils.isSet(
            info.fileAttributes,
            FileAttributes.FILE_ATTRIBUTE_DIRECTORY
        )
        val sizeBytes = if (isDir) 0L else info.endOfFile.coerceAtLeast(0L)
        val modifiedMillis = info.lastWriteTime?.toEpochMillis()?.coerceAtLeast(0L) ?: 0L
        return RemoteEntry(
            name = name,
            path = entryPath,
            isDirectory = isDir,
            sizeBytes = sizeBytes,
            modifiedAtMillis = modifiedMillis
        )
    }

    private fun requireNonRootSmbPath(rawPath: String): String {
        val smbPath = normalizeToSmbPath(rawPath)
        require(smbPath.isNotEmpty()) { "Operation cannot target the share root" }
        return smbPath
    }

    private fun mapException(error: Throwable): RemoteOpResult.Failure = when (error) {
        is SmbAuthMissingException ->
            RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, "SMB password credential is missing")
        is SmbUnsupportedAuthException ->
            RemoteOpResult.Failure(RemoteErrorCode.UNSUPPORTED, "Unsupported authentication mode for SMB")
        is SmbUnsupportedShareException ->
            RemoteOpResult.Failure(RemoteErrorCode.UNSUPPORTED, "Remote share is not a disk share")
        is SmbClientClosedException ->
            RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, "SMB client is closed")
        is RemoteSizeLimitExceededException ->
            RemoteOpResult.Failure(RemoteErrorCode.SIZE_LIMIT_EXCEEDED, "File exceeds maximum transfer size")
        is IllegalArgumentException ->
            RemoteOpResult.Failure(RemoteErrorCode.INVALID_PATH, "Invalid SMB path or share name")
        is SMBApiException -> mapSmbApiException(error)
        is SocketTimeoutException, is TimeoutException ->
            RemoteOpResult.Failure(RemoteErrorCode.TIMEOUT, "SMB operation timed out")
        is UnknownHostException, is ConnectException ->
            RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, "Unable to connect to SMB server")
        is TransportException -> mapTransportException(error)
        is SMBRuntimeException ->
            RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, "SMB protocol error")
        is SecurityException ->
            RemoteOpResult.Failure(RemoteErrorCode.PERMISSION_DENIED, "SMB access denied")
        is IOException ->
            RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "SMB I/O error")
        else ->
            RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "SMB operation failed")
    }

    private fun mapSmbApiException(error: SMBApiException): RemoteOpResult.Failure =
        when (error.status) {
            NtStatus.STATUS_LOGON_FAILURE ->
                RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, "SMB authentication failed")
            NtStatus.STATUS_ACCESS_DENIED ->
                RemoteOpResult.Failure(RemoteErrorCode.PERMISSION_DENIED, "SMB access denied")
            NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
            NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
            NtStatus.STATUS_BAD_NETWORK_NAME ->
                RemoteOpResult.Failure(RemoteErrorCode.NOT_FOUND, "SMB path or share not found")
            NtStatus.STATUS_OBJECT_NAME_INVALID,
            NtStatus.STATUS_FILE_IS_A_DIRECTORY,
            NtStatus.STATUS_NOT_A_DIRECTORY ->
                RemoteOpResult.Failure(RemoteErrorCode.INVALID_PATH, "Invalid SMB path target")
            NtStatus.STATUS_DIRECTORY_NOT_EMPTY ->
                RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "Directory is not empty")
            NtStatus.STATUS_OBJECT_NAME_COLLISION ->
                RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "Target already exists")
            NtStatus.STATUS_SHARING_VIOLATION ->
                RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "Remote file is currently in use")
            NtStatus.STATUS_DISK_FULL ->
                RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "Remote storage is full")
            NtStatus.STATUS_IO_TIMEOUT ->
                RemoteOpResult.Failure(RemoteErrorCode.TIMEOUT, "SMB operation timed out")
            else ->
                RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, "SMB operation failed")
        }

    private fun mapTransportException(error: TransportException): RemoteOpResult.Failure {
        val message = error.message.orEmpty().lowercase(Locale.ROOT)
        return if ("encrypt" in message) {
            RemoteOpResult.Failure(
                RemoteErrorCode.TLS_ERROR,
                "SMB3 encryption is required by this profile"
            )
        } else {
            RemoteOpResult.Failure(
                RemoteErrorCode.CONNECTION_FAILED,
                "SMB transport error"
            )
        }
    }

    private fun statusCodeFor(code: RemoteErrorCode): Int = when (code) {
        RemoteErrorCode.AUTH_FAILED -> 401
        RemoteErrorCode.PERMISSION_DENIED -> 403
        RemoteErrorCode.NOT_FOUND -> 404
        RemoteErrorCode.INVALID_PATH,
        RemoteErrorCode.UNSUPPORTED -> 400
        RemoteErrorCode.TIMEOUT -> 408
        RemoteErrorCode.SIZE_LIMIT_EXCEEDED -> 413
        RemoteErrorCode.TLS_ERROR -> 495
        RemoteErrorCode.CONNECTION_FAILED -> 502
        else -> 500
    }

    private fun stripIpv6Brackets(host: String): String =
        if (host.startsWith('[') && host.endsWith(']')) {
            host.substring(1, host.length - 1)
        } else {
            host
        }

    private fun closeQuietly(resource: AutoCloseable?) {
        if (resource == null) return
        try {
            resource.close()
        } catch (_: Throwable) {
            // Best-effort cleanup during teardown.
        }
    }

    private data class AuditedOutcome<out T>(
        val result: RemoteOpResult<T>,
        val bytesTransferred: Long = 0L
    )

    private class SmbAuthMissingException : Exception()
    private class SmbUnsupportedAuthException : Exception()
    private class SmbUnsupportedShareException : Exception()
    private class SmbClientClosedException : Exception()

    companion object {
        private const val SMB_ROOT_PATH = ""
        private const val MAX_LISTING_ENTRIES = 10_000
        private const val HTTP_OK = 200
        private const val OP_TEST = "TEST"
        private const val OP_LIST = "LIST"
        private const val OP_STAT = "STAT"
        private const val OP_DOWNLOAD = "DOWNLOAD"
        private const val OP_UPLOAD = "UPLOAD"
        private const val OP_MKDIR = "MKDIR"
        private const val OP_RENAME = "RENAME"
        private const val OP_DELETE = "DELETE"

        private val ILLEGAL_SMB_SEGMENT_CHARS = charArrayOf(
            '\u0000',
            ':',
            '*',
            '?',
            '"',
            '<',
            '>',
            '|',
            '\\'
        )

        /**
         * Builds SMB2/3 client configuration with mandatory signing, configurable encryption,
         * explicit timeouts, and an explicit [BCSecurityProvider] instance without mutating
         * global `java.security.Security` providers.
         */
        internal fun buildSmbConfig(requireEncryption: Boolean): SmbConfig {
            return SmbConfig.builder()
                .withSigningRequired(true)
                .withEncryptData(requireEncryption)
                .withSoTimeout(RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
                .withReadTimeout(RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
                .withWriteTimeout(RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
                .withTransactTimeout(RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
                .withSecurityProvider(BCSecurityProvider())
                .build()
        }

        /**
         * Validates an SMB share name: non-blank, within [MAX_SHARE_NAME_LENGTH], free of
         * path separators, traversal sequences (`..` or `.`), and control characters.
         */
        internal fun validateSmbShareName(rawShareName: String): String {
            require(rawShareName.isNotBlank()) { "SMB share name must not be blank" }
            require(rawShareName.length <= MAX_SHARE_NAME_LENGTH) {
                "SMB share name exceeds max length of $MAX_SHARE_NAME_LENGTH"
            }
            for (ch in rawShareName) {
                require(ch.code >= 0x20 && ch.code != 0x7F) {
                    "SMB share name must not contain control characters"
                }
            }
            require(!rawShareName.contains('/') && !rawShareName.contains('\\')) {
                "SMB share name must not contain path separators"
            }
            require(rawShareName != "." && !rawShareName.contains("..")) {
                "SMB share name must not contain traversal sequences"
            }
            return rawShareName
        }

        /**
         * Converts a validated POSIX remote path into an SMB relative backslash path.
         * Root (`"/"` or `""`) maps to `""`. Rejects traversal segments, backslashes,
         * control characters, and Windows-illegal filename characters inside segments.
         */
        internal fun normalizeToSmbPath(rawPath: String): String {
            val normalized = RemotePathSanitizer.normalize(rawPath)
            if (normalized == "/") {
                return SMB_ROOT_PATH
            }
            val segments = normalized.substring(1).split('/')
            for (segment in segments) {
                require(segment.isNotEmpty() && segment != "." && segment != "..") {
                    "SMB path contains invalid segment"
                }
                for (ch in segment) {
                    require(ch.code >= 0x20 && ch.code != 0x7F) {
                        "SMB path must not contain control characters"
                    }
                    require(ch !in ILLEGAL_SMB_SEGMENT_CHARS) {
                        "SMB path contains forbidden character"
                    }
                }
            }
            return segments.joinToString("\\")
        }
    }
}
