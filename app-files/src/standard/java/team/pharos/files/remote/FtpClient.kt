package team.pharos.files.remote

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Pure-JDK FTP/FTPS client supporting explicit TLS (`AUTH TLS` + `PBSZ 0` + `PROT P`),
 * implicit TLS, and opt-in plaintext FTP.
 *
 * Security invariants:
 * - Plaintext [RemoteProtocol.FTP] is hard-blocked unless [RemoteProfile.allowPlaintextFtp] is true.
 * - FTPS control and data sockets enforce TLS hostname verification (`HTTPS`).
 * - Every FTP command argument rejects CR, LF, NUL, and ISO control characters before send.
 * - `PASV` data endpoints must match the control socket's peer IP address.
 * - Control reply lines, reply line counts, directory listings, and transfers are strictly bounded.
 */
class FtpClient(
    override val profile: RemoteProfile,
    private val secret: RemoteSecret?,
    private val auditAdapter: RemoteAuditAdapter
) : RemoteStorageClient {

    private val closed = AtomicBoolean(false)
    private val socketLock = Any()
    private val activeSockets = LinkedHashSet<Socket>()

    override fun testConnection(): RemoteOpResult<Unit> {
        return executeOperation(OP_CONNECT) {
            withSession { session ->
                session.sendCommand("TYPE", "I").requireCode(200)
                session.sendCommand("NOOP").requireCode(200, 250)
                OperationOutcome(Unit, statusCode = 200, bytesTransferred = 0L)
            }
        }
    }

    override fun list(remotePath: String): RemoteOpResult<List<RemoteEntry>> {
        return executeOperation(OP_LIST) {
            val normalized = normalizeRemotePath(remotePath)
            withSession { session ->
                session.sendCommand("TYPE", "I").requireCode(200)
                val entries = session.listDirectory(normalized)
                OperationOutcome(entries, statusCode = 200, bytesTransferred = 0L)
            }
        }
    }

    override fun stat(remotePath: String): RemoteOpResult<RemoteEntry> {
        return executeOperation(OP_STAT) {
            val relativeNormalized = RemotePathSanitizer.normalize(remotePath)
            val normalized = normalizeRemotePath(remotePath)
            if (relativeNormalized == "/") {
                return@executeOperation OperationOutcome(
                    value = RemoteEntry(
                        name = "",
                        path = "/",
                        isDirectory = true,
                        sizeBytes = 0L,
                        modifiedAtMillis = 0L
                    ),
                    statusCode = 200,
                    bytesTransferred = 0L
                )
            }

            val parentPath = RemotePathSanitizer.parent(normalized)
            val targetName = RemotePathSanitizer.fileName(normalized)
            withSession { session ->
                session.sendCommand("TYPE", "I").requireCode(200)
                val entries = session.listDirectory(parentPath)
                val match = entries.firstOrNull { it.name == targetName }
                    ?: throw FtpProtocolException(550, RemoteErrorCode.NOT_FOUND, "Remote entry not found")
                OperationOutcome(match, statusCode = 200, bytesTransferred = 0L)
            }
        }
    }

    override fun download(
        remotePath: String,
        output: OutputStream,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> {
        return executeOperation(OP_DOWNLOAD) {
            if (RemotePathSanitizer.normalize(remotePath) == "/") {
                throw IllegalArgumentException("Cannot download root directory")
            }
            val normalized = normalizeRemotePath(remotePath)
            withSession { session ->
                session.sendCommand("TYPE", "I").requireCode(200)
                val dataSocket = session.openPassiveDataSocket()
                var transferred = 0L
                try {
                    val startReply = session.sendCommand("RETR", normalized)
                    if (!startReply.isPreliminaryPositive()) {
                        throw mapReplyError(startReply)
                    }
                    dataSocket.getInputStream().use { dataIn ->
                        transferred = RemotePathSanitizer.copyBounded(
                            input = dataIn,
                            output = output,
                            maxBytes = RemotePathSanitizer.MAX_TRANSFER_BYTES,
                            onProgress = onProgress
                        )
                    }
                } finally {
                    unregisterAndCloseSocket(dataSocket)
                }
                val doneReply = session.readReply()
                if (!doneReply.isPositiveCompletion()) {
                    throw mapReplyError(doneReply)
                }
                OperationOutcome(transferred, statusCode = doneReply.code, bytesTransferred = transferred)
            }
        }
    }

    override fun upload(
        remotePath: String,
        input: InputStream,
        sizeBytes: Long,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> {
        return executeOperation(OP_UPLOAD) {
            if (RemotePathSanitizer.normalize(remotePath) == "/") {
                throw IllegalArgumentException("Cannot upload to root directory")
            }
            val normalized = normalizeRemotePath(remotePath)
            if (sizeBytes > RemotePathSanitizer.MAX_TRANSFER_BYTES) {
                throw RemoteSizeLimitExceededException("File exceeds maximum transfer size")
            }
            withSession { session ->
                session.sendCommand("TYPE", "I").requireCode(200)
                val dataSocket = session.openPassiveDataSocket()
                var transferred = 0L
                try {
                    val startReply = session.sendCommand("STOR", normalized)
                    if (!startReply.isPreliminaryPositive()) {
                        throw mapReplyError(startReply)
                    }
                    dataSocket.getOutputStream().use { dataOut ->
                        transferred = RemotePathSanitizer.copyBounded(
                            input = input,
                            output = dataOut,
                            maxBytes = RemotePathSanitizer.MAX_TRANSFER_BYTES,
                            onProgress = onProgress
                        )
                    }
                } finally {
                    unregisterAndCloseSocket(dataSocket)
                }
                val doneReply = session.readReply()
                if (!doneReply.isPositiveCompletion()) {
                    throw mapReplyError(doneReply)
                }
                OperationOutcome(transferred, statusCode = doneReply.code, bytesTransferred = transferred)
            }
        }
    }

    override fun mkdir(remotePath: String): RemoteOpResult<Unit> {
        return executeOperation(OP_MKDIR) {
            if (RemotePathSanitizer.normalize(remotePath) == "/") {
                throw IllegalArgumentException("Cannot create root directory")
            }
            val normalized = normalizeRemotePath(remotePath)
            withSession { session ->
                val reply = session.sendCommand("MKD", normalized)
                reply.requireCode(250, 257)
                OperationOutcome(Unit, statusCode = reply.code, bytesTransferred = 0L)
            }
        }
    }

    override fun rename(fromPath: String, toPath: String): RemoteOpResult<Unit> {
        return executeOperation(OP_RENAME) {
            if (RemotePathSanitizer.normalize(fromPath) == "/" || RemotePathSanitizer.normalize(toPath) == "/") {
                throw IllegalArgumentException("Cannot rename root directory")
            }
            val normalizedFrom = normalizeRemotePath(fromPath)
            val normalizedTo = normalizeRemotePath(toPath)
            withSession { session ->
                val rnfrReply = session.sendCommand("RNFR", normalizedFrom)
                if (rnfrReply.code != 350) {
                    throw mapReplyError(rnfrReply)
                }
                val rntoReply = session.sendCommand("RNTO", normalizedTo)
                rntoReply.requireCode(250)
                OperationOutcome(Unit, statusCode = rntoReply.code, bytesTransferred = 0L)
            }
        }
    }

    override fun delete(remotePath: String, isDirectory: Boolean): RemoteOpResult<Unit> {
        return executeOperation(OP_DELETE) {
            if (RemotePathSanitizer.normalize(remotePath) == "/") {
                throw IllegalArgumentException("Cannot delete root directory")
            }
            val normalized = normalizeRemotePath(remotePath)
            withSession { session ->
                val verb = if (isDirectory) "RMD" else "DELE"
                val reply = session.sendCommand(verb, normalized)
                reply.requireCode(250)
                OperationOutcome(Unit, statusCode = reply.code, bytesTransferred = 0L)
            }
        }
    }

    override fun close() {
        val socketsToClose: List<Socket>
        synchronized(socketLock) {
            closed.set(true)
            socketsToClose = activeSockets.toList()
            activeSockets.clear()
        }
        for (socket in socketsToClose) {
            closeQuietly(socket)
        }
    }

    private fun registerSocket(socket: Socket) {
        val alreadyClosed = synchronized(socketLock) {
            if (closed.get()) {
                true
            } else {
                activeSockets.add(socket)
                false
            }
        }
        if (alreadyClosed) {
            closeQuietly(socket)
            throw FtpClientClosedException()
        }
    }

    private fun replaceSocket(oldSocket: Socket, newSocket: Socket) {
        val alreadyClosed = synchronized(socketLock) {
            activeSockets.remove(oldSocket)
            if (closed.get()) {
                true
            } else {
                activeSockets.add(newSocket)
                false
            }
        }
        if (alreadyClosed) {
            closeQuietly(newSocket)
            closeQuietly(oldSocket)
            throw FtpClientClosedException()
        }
    }

    private fun unregisterAndCloseSocket(socket: Socket?) {
        if (socket == null) return
        synchronized(socketLock) {
            activeSockets.remove(socket)
        }
        closeQuietly(socket)
    }

    private fun <T> executeOperation(
        operation: String,
        block: () -> OperationOutcome<T>
    ): RemoteOpResult<T> {
        val startedAt = System.currentTimeMillis()
        if (profile.protocol == RemoteProtocol.FTP && !profile.allowPlaintextFtp) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = true,
                errorNote = "PLAINTEXT_BLOCKED"
            )
            return RemoteOpResult.Failure(
                code = RemoteErrorCode.PLAINTEXT_BLOCKED,
                message = "Plaintext FTP is blocked unless explicitly enabled"
            )
        }
        if (profile.protocol != RemoteProtocol.FTPS_EXPLICIT &&
            profile.protocol != RemoteProtocol.FTPS_IMPLICIT &&
            profile.protocol != RemoteProtocol.FTP
        ) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = true,
                errorNote = "UNSUPPORTED"
            )
            return RemoteOpResult.Failure(
                code = RemoteErrorCode.UNSUPPORTED,
                message = "Protocol is not supported by FTP client"
            )
        }
        if (closed.get()) {
            return RemoteOpResult.Failure(
                code = RemoteErrorCode.CONNECTION_FAILED,
                message = "FTP client is closed"
            )
        }

        return try {
            val outcome = block()
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = outcome.bytesTransferred,
                statusCode = outcome.statusCode,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = null
            )
            RemoteOpResult.Success(outcome.value)
        } catch (ex: CancellationException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = "CANCELLED"
            )
            throw ex
        } catch (_: FtpClientClosedException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = "CANCELLED"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.CONNECTION_FAILED,
                "FTP client is closed"
            )
        } catch (ex: FtpProtocolException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = ex.statusCode,
                durationMs = elapsedMillis(startedAt),
                blocked = ex.errorCode == RemoteErrorCode.PLAINTEXT_BLOCKED,
                errorNote = toAuditErrorCode(ex.errorCode)
            )
            RemoteOpResult.Failure(ex.errorCode, ex.safeMessage)
        } catch (_: RemoteSizeLimitExceededException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = true,
                errorNote = "QUOTA_EXCEEDED"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.SIZE_LIMIT_EXCEEDED,
                "File exceeds maximum transfer size"
            )
        } catch (_: SecurityException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = true,
                errorNote = "SECURITY_ERROR"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.CONNECTION_FAILED,
                "Security check rejected FTP connection"
            )
        } catch (_: SSLException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = "TLS_ERROR"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.TLS_ERROR,
                "TLS negotiation or verification failed"
            )
        } catch (_: SocketTimeoutException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = "TIMEOUT"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.TIMEOUT,
                "FTP operation timed out"
            )
        } catch (_: UnknownHostException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = "UNKNOWN_HOST"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.CONNECTION_FAILED,
                "Unable to resolve FTP host"
            )
        } catch (_: ConnectException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = "CONNECTION_REFUSED"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.CONNECTION_FAILED,
                "Unable to connect to FTP server"
            )
        } catch (_: IllegalArgumentException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = true,
                errorNote = "PROTOCOL_ERROR"
            )
            RemoteOpResult.Failure(
                RemoteErrorCode.INVALID_PATH,
                "Invalid FTP path or argument"
            )
        } catch (_: IOException) {
            auditAdapter.record(
                host = profile.host,
                protocol = profile.protocol,
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startedAt),
                blocked = false,
                errorNote = if (closed.get()) "CANCELLED" else "IO_ERROR"
            )
            RemoteOpResult.Failure(
                if (closed.get()) RemoteErrorCode.CONNECTION_FAILED else RemoteErrorCode.IO_ERROR,
                if (closed.get()) "FTP client is closed" else "FTP I/O error"
            )
        }
    }

    private fun <T> withSession(block: (FtpSession) -> T): T {
        val validHost = validateHost(profile.host)
        val connectHost = stripIpv6Brackets(validHost)
        val validPort = validatePort(profile.port)
        val useTls = profile.protocol != RemoteProtocol.FTP

        val session = openSession(connectHost, validPort, useTls)
        var normalCompletion = false
        return try {
            val result = block(session)
            normalCompletion = true
            result
        } finally {
            session.close(sendQuit = normalCompletion && !closed.get())
        }
    }

    private fun openSession(connectHost: String, port: Int, useTls: Boolean): FtpSession {
        val plainSocket = Socket()
        var activeSocket: Socket = plainSocket
        try {
            registerSocket(plainSocket)
            plainSocket.connect(
                InetSocketAddress(connectHost, port),
                RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS
            )
            plainSocket.soTimeout = RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS

            if (profile.protocol == RemoteProtocol.FTPS_IMPLICIT) {
                val upgraded = upgradeToTls(plainSocket, connectHost, port)
                activeSocket = upgraded
                replaceSocket(plainSocket, upgraded)
            }

            var session = FtpSession(activeSocket, connectHost, useTls)
            val greeting = session.readReply()
            if (greeting.code != 220) {
                throw mapReplyError(greeting)
            }

            if (profile.protocol == RemoteProtocol.FTPS_EXPLICIT) {
                val authReply = session.sendCommand("AUTH", "TLS")
                if (authReply.code != 234) {
                    throw FtpProtocolException(
                        statusCode = authReply.code,
                        errorCode = RemoteErrorCode.TLS_ERROR,
                        safeMessage = "Server rejected AUTH TLS"
                    )
                }
                val upgraded = upgradeToTls(plainSocket, connectHost, port)
                activeSocket = upgraded
                replaceSocket(plainSocket, upgraded)
                session = FtpSession(activeSocket, connectHost, useTls = true)
            }

            if (useTls) {
                val pbszReply = session.sendCommand("PBSZ", "0")
                if (!pbszReply.isPositiveCompletion()) {
                    throw FtpProtocolException(
                        statusCode = pbszReply.code,
                        errorCode = RemoteErrorCode.TLS_ERROR,
                        safeMessage = "Server rejected PBSZ 0"
                    )
                }
                val protReply = session.sendCommand("PROT", "P")
                if (!protReply.isPositiveCompletion()) {
                    throw FtpProtocolException(
                        statusCode = protReply.code,
                        errorCode = RemoteErrorCode.TLS_ERROR,
                        safeMessage = "Server rejected PROT P"
                    )
                }
            }

            authenticate(session)

            return session
        } catch (ex: Throwable) {
            unregisterAndCloseSocket(activeSocket)
            if (activeSocket !== plainSocket) {
                unregisterAndCloseSocket(plainSocket)
            }
            throw ex
        }
    }

    private fun authenticate(session: FtpSession) {
        val username = if (profile.username.isNotEmpty()) {
            sanitizeFtpArg(profile.username)
        } else {
            ANONYMOUS_USER
        }
        val userReply = session.sendCommand("USER", username)
        if (userReply.code == 230) {
            return
        }
        if (userReply.code != 331) {
            throw FtpProtocolException(
                statusCode = userReply.code,
                errorCode = RemoteErrorCode.AUTH_FAILED,
                safeMessage = "FTP authentication failed"
            )
        }

        val sourcePassword = secret?.password
        val passwordCopy = if (sourcePassword != null) {
            sourcePassword.copyOf()
        } else {
            CharArray(0)
        }
        try {
            val passReply = session.sendPasswordCommand(passwordCopy)
            if (passReply.code != 230) {
                throw FtpProtocolException(
                    statusCode = passReply.code,
                    errorCode = RemoteErrorCode.AUTH_FAILED,
                    safeMessage = "FTP authentication failed"
                )
            }
        } finally {
            Arrays.fill(passwordCopy, '\u0000')
        }
    }

    private fun normalizeRemotePath(rawPath: String): String {
        val base = validateBasePath(profile.basePath)
        val normalized = RemotePathSanitizer.normalize(rawPath)
        val combined = when {
            base == "/" -> normalized
            normalized == "/" -> base
            else -> RemotePathSanitizer.normalize("${base.trimEnd('/')}$normalized")
        }
        return sanitizeFtpArg(combined)
    }

    private inner class FtpSession(
        private val controlSocket: Socket,
        private val tlsHost: String,
        private val useTls: Boolean
    ) : AutoCloseable {
        private val input = BufferedInputStream(controlSocket.getInputStream())
        private val output = controlSocket.getOutputStream()

        fun sendCommand(verb: String, arg: String? = null): FtpReply {
            val safeVerb = sanitizeFtpArg(verb)
            val line = if (arg == null) {
                "$safeVerb\r\n"
            } else {
                "$safeVerb ${sanitizeFtpArg(arg)}\r\n"
            }
            output.write(line.toByteArray(StandardCharsets.UTF_8))
            output.flush()
            return readReply()
        }

        fun sendPasswordCommand(passwordCopy: CharArray): FtpReply {
            requireNoControlChars(passwordCopy)
            val passBytes = encodeCharArrayUtf8(passwordCopy)
            val prefix = "PASS ".toByteArray(StandardCharsets.US_ASCII)
            val crlf = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
            try {
                output.write(prefix)
                output.write(passBytes)
                output.write(crlf)
                output.flush()
            } finally {
                Arrays.fill(passBytes, 0.toByte())
            }
            return readReply()
        }

        fun readReply(): FtpReply = readFtpReply(input)

        fun openPassiveDataSocket(): Socket {
            val pasvReply = sendCommand("PASV")
            if (pasvReply.code != 227) {
                throw mapReplyError(pasvReply)
            }
            val peerAddress = controlSocket.inetAddress
                ?: throw SecurityException("Missing control peer address")
            val endpoint = parseAndVerifyPasvReply(pasvReply.summaryLine, peerAddress)

            val plainData = Socket()
            var dataSocket: Socket = plainData
            return try {
                registerSocket(plainData)
                plainData.connect(
                    InetSocketAddress(endpoint.address, endpoint.port),
                    RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS
                )
                plainData.soTimeout = RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS
                if (useTls) {
                    val upgraded = upgradeToTls(plainData, tlsHost, endpoint.port)
                    dataSocket = upgraded
                    replaceSocket(plainData, upgraded)
                }
                dataSocket
            } catch (ex: Throwable) {
                unregisterAndCloseSocket(dataSocket)
                if (dataSocket !== plainData) {
                    unregisterAndCloseSocket(plainData)
                }
                throw ex
            }
        }

        fun listDirectory(normalizedPath: String): List<RemoteEntry> {
            val mlsdEntries = tryList(normalizedPath, useMlsd = true)
            if (mlsdEntries != null) {
                return mlsdEntries
            }
            return tryList(normalizedPath, useMlsd = false)
                ?: throw FtpProtocolException(
                    statusCode = 502,
                    errorCode = RemoteErrorCode.UNSUPPORTED,
                    safeMessage = "Server does not support MLSD or LIST"
                )
        }

        private fun tryList(normalizedPath: String, useMlsd: Boolean): List<RemoteEntry>? {
            val dataSocket = openPassiveDataSocket()
            val lines: List<String>
            try {
                val verb = if (useMlsd) "MLSD" else "LIST"
                val startReply = sendCommand(verb, normalizedPath)
                if (useMlsd && startReply.code in UNSUPPORTED_MLSD_CODES) {
                    return null
                }
                if (!startReply.isPreliminaryPositive()) {
                    throw mapReplyError(startReply)
                }
                dataSocket.getInputStream().use { dataIn ->
                    lines = readBoundedListingLines(BufferedInputStream(dataIn))
                }
            } finally {
                unregisterAndCloseSocket(dataSocket)
            }
            val doneReply = readReply()
            if (!doneReply.isPositiveCompletion()) {
                throw mapReplyError(doneReply)
            }
            return lines.mapNotNull { line ->
                if (useMlsd) {
                    parseMlsdLine(line, normalizedPath)
                } else {
                    parseUnixListLine(line, normalizedPath)
                }
            }
        }

        override fun close() {
            close(sendQuit = !closed.get())
        }

        fun close(sendQuit: Boolean) {
            try {
                if (sendQuit && !controlSocket.isClosed && !Thread.currentThread().isInterrupted) {
                    controlSocket.soTimeout = QUIT_TIMEOUT_MS
                    output.write("QUIT\r\n".toByteArray(StandardCharsets.US_ASCII))
                    output.flush()
                }
            } catch (_: IOException) {
                // Best-effort QUIT before closing control channel.
            } finally {
                unregisterAndCloseSocket(controlSocket)
            }
        }
    }

    private data class OperationOutcome<out T>(
        val value: T,
        val statusCode: Int,
        val bytesTransferred: Long
    )

    internal data class FtpReply(
        val code: Int,
        val lines: List<String>
    ) {
        val summaryLine: String get() = lines.lastOrNull().orEmpty()
        fun isPreliminaryPositive(): Boolean = code in 100..199
        fun isPositiveCompletion(): Boolean = code in 200..299
        fun requireCode(vararg expected: Int) {
            if (code !in expected) {
                throw mapReplyError(this)
            }
        }
    }

    private class FtpProtocolException(
        val statusCode: Int,
        val errorCode: RemoteErrorCode,
        val safeMessage: String
    ) : IOException(safeMessage)

    private class FtpClientClosedException : IOException("FTP client is closed")

    data class PasvEndpoint(
        val address: InetAddress,
        val port: Int
    )

    companion object {
        const val MAX_REPLY_LINE_CHARS = 4096
        const val MAX_REPLY_LINES = 256
        const val MAX_LISTING_LINES = 10_000
        const val MAX_LISTING_BYTES = 8 * 1024 * 1024

        private const val QUIT_TIMEOUT_MS = 2_000
        private const val ANONYMOUS_USER = "anonymous"
        private const val OP_CONNECT = "CONNECT"
        private const val OP_LIST = "LIST"
        private const val OP_STAT = "STAT"
        private const val OP_DOWNLOAD = "DOWNLOAD"
        private const val OP_UPLOAD = "UPLOAD"
        private const val OP_MKDIR = "MKDIR"
        private const val OP_RENAME = "RENAME"
        private const val OP_DELETE = "DELETE"

        private val PREFERRED_TLS_PROTOCOLS = arrayOf("TLSv1.3", "TLSv1.2")
        private val UNSUPPORTED_MLSD_CODES = setOf(500, 501, 502, 504)

        private val PASV_REGEX: Pattern =
            Pattern.compile("""\((\d{1,3}),(\d{1,3}),(\d{1,3}),(\d{1,3}),(\d{1,3}),(\d{1,3})\)""")

        private val UNIX_LIST_LINE_REGEX = Regex(
            """^([\-dlcbps][rwxstST\-]{9}[+@.]?)\s+\d+\s+\S+\s+\S+\s+(\d+)\s+([A-Za-z]{3})\s+(\d{1,2})\s+(\d{4}|\d{1,2}:\d{2})\s+(.+)$"""
        )

        private val MONTH_MAP = mapOf(
            "jan" to Calendar.JANUARY,
            "feb" to Calendar.FEBRUARY,
            "mar" to Calendar.MARCH,
            "apr" to Calendar.APRIL,
            "may" to Calendar.MAY,
            "jun" to Calendar.JUNE,
            "jul" to Calendar.JULY,
            "aug" to Calendar.AUGUST,
            "sep" to Calendar.SEPTEMBER,
            "oct" to Calendar.OCTOBER,
            "nov" to Calendar.NOVEMBER,
            "dec" to Calendar.DECEMBER
        )

        /**
         * Rejects CR, LF, NUL, and any ISO control character before emitting an FTP command argument.
         */
        fun sanitizeFtpArg(arg: String): String {
            for (ch in arg) {
                if (ch == '\r' || ch == '\n' || ch == '\u0000' || ch.isISOControl() || ch.code < 0x20 || ch.code == 0x7F) {
                    throw IllegalArgumentException("FTP argument contains forbidden control character")
                }
            }
            return arg
        }

        /**
         * Parses a `PASV` reply `(h1,h2,h3,h4,p1,p2)` without DNS lookup.
         */
        fun parsePasvEndpoint(replyLine: String): PasvEndpoint {
            val matcher = PASV_REGEX.matcher(replyLine)
            if (!matcher.find()) {
                throw IOException("Malformed PASV reply")
            }
            val octets = ByteArray(4)
            for (i in 0 until 4) {
                val value = matcher.group(i + 1)?.toIntOrNull()
                    ?: throw IOException("Malformed PASV IP octet")
                if (value !in 0..255) {
                    throw IOException("PASV IP octet out of range")
                }
                octets[i] = value.toByte()
            }
            val p1 = matcher.group(5)?.toIntOrNull() ?: throw IOException("Malformed PASV port")
            val p2 = matcher.group(6)?.toIntOrNull() ?: throw IOException("Malformed PASV port")
            if (p1 !in 0..255 || p2 !in 0..255) {
                throw IOException("PASV port byte out of range")
            }
            val port = (p1 shl 8) or p2
            if (port !in 1..65535) {
                throw IOException("PASV port out of range")
            }
            val address = InetAddress.getByAddress(octets)
            return PasvEndpoint(address = address, port = port)
        }

        /**
         * Parses a `PASV` reply and enforces exact IP match against the control socket peer IP.
         * Throws [SecurityException] on peer mismatch to prevent SSRF / FTP bounce attacks.
         */
        fun parseAndVerifyPasvReply(replyLine: String, expectedPeerAddress: InetAddress): PasvEndpoint {
            val endpoint = parsePasvEndpoint(replyLine)
            val expectedBytes = expectedPeerAddress.address
            val actualBytes = endpoint.address.address
            if (!Arrays.equals(expectedBytes, actualBytes)) {
                throw SecurityException("PASV data IP does not match control socket peer IP")
            }
            return endpoint
        }

        /**
         * Parses a single RFC 3659 `MLSD` line into a [RemoteEntry], ignoring `.`, `..`, `cdir`, and `pdir`.
         */
        fun parseMlsdLine(line: String, parentPath: String): RemoteEntry? {
            if (line.isBlank()) return null
            val spaceIdx = line.indexOf(' ')
            if (spaceIdx <= 0 || spaceIdx + 1 >= line.length) return null

            val factsSegment = line.substring(0, spaceIdx)
            val rawName = line.substring(spaceIdx + 1)
            if (!isSafeEntryName(rawName)) return null

            var type = ""
            var sizeBytes = 0L
            var modifiedAtMillis = 0L
            for (fact in factsSegment.split(';')) {
                if (fact.isEmpty()) continue
                val eqIdx = fact.indexOf('=')
                if (eqIdx <= 0) continue
                val key = fact.substring(0, eqIdx).trim().lowercase(Locale.ROOT)
                val value = fact.substring(eqIdx + 1).trim()
                when (key) {
                    "type" -> type = value.lowercase(Locale.ROOT)
                    "size" -> sizeBytes = value.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    "modify" -> modifiedAtMillis = parseMlsdTimestamp(value)
                }
            }

            if (type == "cdir" || type == "pdir") return null
            val isDirectory = type == "dir" || type.startsWith("os.unix=dir")
            val entryPath = try {
                RemotePathSanitizer.join(parentPath, rawName)
            } catch (_: IllegalArgumentException) {
                return null
            }

            return RemoteEntry(
                name = rawName,
                path = entryPath,
                isDirectory = isDirectory,
                sizeBytes = if (isDirectory) 0L else sizeBytes,
                modifiedAtMillis = modifiedAtMillis
            )
        }

        /**
         * Parses a single Unix `LIST` line into a [RemoteEntry], ignoring `total` headers, `.`, and `..`.
         */
        fun parseUnixListLine(line: String, parentPath: String): RemoteEntry? {
            val trimmedEnd = line.trimEnd('\r', '\n')
            if (trimmedEnd.isBlank() || trimmedEnd.startsWith("total ")) return null
            val match = UNIX_LIST_LINE_REGEX.matchEntire(trimmedEnd) ?: return null

            val perms = match.groupValues[1]
            val sizeToken = match.groupValues[2]
            val monthToken = match.groupValues[3]
            val dayToken = match.groupValues[4]
            val timeOrYearToken = match.groupValues[5]
            val rawNameField = match.groupValues[6]

            val entryName = if (perms.startsWith('l') && " -> " in rawNameField) {
                rawNameField.substringBefore(" -> ")
            } else {
                rawNameField
            }
            if (!isSafeEntryName(entryName)) return null

            val isDirectory = perms.startsWith('d')
            val sizeBytes = if (isDirectory) 0L else sizeToken.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val modifiedAtMillis = parseUnixListTimestamp(monthToken, dayToken, timeOrYearToken)
            val entryPath = try {
                RemotePathSanitizer.join(parentPath, entryName)
            } catch (_: IllegalArgumentException) {
                return null
            }

            return RemoteEntry(
                name = entryName,
                path = entryPath,
                isDirectory = isDirectory,
                sizeBytes = sizeBytes,
                modifiedAtMillis = modifiedAtMillis
            )
        }

        internal fun readFtpReply(input: InputStream): FtpReply {
            val lines = ArrayList<String>()
            var expectedCode: Int? = null
            while (lines.size < MAX_REPLY_LINES) {
                val line = readBoundedLine(input, MAX_REPLY_LINE_CHARS)
                    ?: throw IOException("Unexpected EOF reading FTP reply")
                if (line.length < 3) {
                    throw IOException("Malformed FTP reply line")
                }
                val code = line.substring(0, 3).toIntOrNull()
                    ?: throw IOException("Non-numeric FTP reply code")
                lines.add(line)
                val delimiter = if (line.length >= 4) line[3] else ' '
                if (expectedCode == null) {
                    if (delimiter == ' ') {
                        return FtpReply(code, lines)
                    }
                    if (delimiter == '-') {
                        expectedCode = code
                    } else {
                        throw IOException("Malformed FTP reply delimiter")
                    }
                } else if (code == expectedCode && delimiter == ' ') {
                    return FtpReply(expectedCode, lines)
                }
            }
            throw IOException("FTP multi-line reply exceeded limit")
        }

        private fun readBoundedListingLines(input: InputStream): List<String> {
            val lines = ArrayList<String>()
            var totalBytes = 0
            while (lines.size < MAX_LISTING_LINES) {
                val line = readBoundedLine(input, MAX_REPLY_LINE_CHARS) ?: break
                totalBytes += line.length + 2
                if (totalBytes > MAX_LISTING_BYTES) {
                    throw RemoteSizeLimitExceededException("Directory listing exceeded size limit")
                }
                lines.add(line)
            }
            return lines
        }

        private fun readBoundedLine(input: InputStream, maxChars: Int): String? {
            val out = ByteArrayOutputStream(minOf(maxChars, 128))
            var sawAnyByte = false
            while (true) {
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedIOException("FTP read interrupted")
                }
                val b = input.read()
                if (b < 0) {
                    return if (sawAnyByte) out.toString(StandardCharsets.UTF_8.name()) else null
                }
                sawAnyByte = true
                if (b == '\n'.code) {
                    break
                }
                if (b == '\r'.code) {
                    continue
                }
                if (out.size() >= maxChars) {
                    throw IOException("FTP line exceeded maximum length")
                }
                out.write(b)
            }
            return out.toString(StandardCharsets.UTF_8.name())
        }

        private fun upgradeToTls(plainSocket: Socket, host: String, port: Int): SSLSocket {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val sslSocket = factory.createSocket(plainSocket, host, port, true) as SSLSocket
            return try {
                val supported = sslSocket.supportedProtocols.toSet()
                val selected = PREFERRED_TLS_PROTOCOLS.filter { it in supported }.toTypedArray()
                if (selected.isEmpty()) {
                    throw SSLException("No supported TLS 1.2/1.3 protocol available")
                }
                sslSocket.enabledProtocols = selected
                sslSocket.useClientMode = true
                val params = sslSocket.sslParameters
                params.endpointIdentificationAlgorithm = "HTTPS"
                sslSocket.sslParameters = params
                sslSocket.soTimeout = RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS
                sslSocket.startHandshake()
                sslSocket
            } catch (ex: Throwable) {
                closeQuietly(sslSocket)
                throw ex
            }
        }

        private fun isSafeEntryName(name: String): Boolean {
            if (name.isEmpty() || name == "." || name == "..") return false
            if (name.contains('/') || name.contains('\\')) return false
            return name.none { it.isISOControl() || it.code < 0x20 || it.code == 0x7F }
        }

        private fun parseMlsdTimestamp(raw: String): Long {
            val pattern = if ('.' in raw) "yyyyMMddHHmmss.SSS" else "yyyyMMddHHmmss"
            val formatter = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val parsed = formatter.parse(raw, ParsePosition(0)) ?: return 0L
            return parsed.time.coerceAtLeast(0L)
        }

        private fun parseUnixListTimestamp(monthToken: String, dayToken: String, timeOrYearToken: String): Long {
            val month = MONTH_MAP[monthToken.lowercase(Locale.ROOT)] ?: return 0L
            val day = dayToken.toIntOrNull() ?: return 0L
            if (day !in 1..31) return 0L

            val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US)
            calendar.clear()
            if (':' in timeOrYearToken) {
                val parts = timeOrYearToken.split(':')
                if (parts.size != 2) return 0L
                val hour = parts[0].toIntOrNull() ?: return 0L
                val minute = parts[1].toIntOrNull() ?: return 0L
                if (hour !in 0..23 || minute !in 0..59) return 0L
                val nowYear = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).get(Calendar.YEAR)
                calendar.set(nowYear, month, day, hour, minute, 0)
            } else {
                val year = timeOrYearToken.toIntOrNull() ?: return 0L
                if (year !in 1970..9999) return 0L
                calendar.set(year, month, day, 0, 0, 0)
            }
            return calendar.timeInMillis.coerceAtLeast(0L)
        }

        private fun requireNoControlChars(chars: CharArray) {
            for (ch in chars) {
                if (ch == '\r' || ch == '\n' || ch == '\u0000' || ch.isISOControl() || ch.code < 0x20 || ch.code == 0x7F) {
                    throw IllegalArgumentException("FTP argument contains forbidden control character")
                }
            }
        }

        private fun encodeCharArrayUtf8(chars: CharArray): ByteArray {
            val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars))
            return try {
                val result = ByteArray(byteBuffer.remaining())
                byteBuffer.get(result)
                result
            } finally {
                if (byteBuffer.hasArray()) {
                    Arrays.fill(byteBuffer.array(), 0.toByte())
                }
            }
        }

        private fun stripIpv6Brackets(host: String): String {
            return if (host.startsWith('[') && host.endsWith(']')) {
                host.substring(1, host.length - 1)
            } else {
                host
            }
        }

        private fun mapReplyError(reply: FtpReply): FtpProtocolException {
            return when (reply.code) {
                530, 532, 332 -> FtpProtocolException(reply.code, RemoteErrorCode.AUTH_FAILED, "FTP authentication failed")
                550, 450 -> FtpProtocolException(reply.code, RemoteErrorCode.NOT_FOUND, "Remote file or directory unavailable")
                552, 452 -> FtpProtocolException(reply.code, RemoteErrorCode.SIZE_LIMIT_EXCEEDED, "Remote storage limit exceeded")
                553 -> FtpProtocolException(reply.code, RemoteErrorCode.INVALID_PATH, "Remote path rejected by server")
                500, 501, 502, 504 -> FtpProtocolException(reply.code, RemoteErrorCode.UNSUPPORTED, "FTP command not supported")
                534, 535, 536 -> FtpProtocolException(reply.code, RemoteErrorCode.TLS_ERROR, "TLS policy rejected by server")
                421, 425, 426 -> FtpProtocolException(reply.code, RemoteErrorCode.CONNECTION_FAILED, "FTP connection failed")
                else -> FtpProtocolException(reply.code, RemoteErrorCode.IO_ERROR, "FTP command failed")
            }
        }

        private fun toAuditErrorCode(code: RemoteErrorCode): String {
            return when (code) {
                RemoteErrorCode.AUTH_FAILED -> "AUTH_FAILED"
                RemoteErrorCode.HOST_KEY_UNKNOWN -> "HOST_KEY_UNKNOWN"
                RemoteErrorCode.HOST_KEY_MISMATCH -> "HOST_KEY_MISMATCH"
                RemoteErrorCode.PLAINTEXT_BLOCKED -> "PLAINTEXT_BLOCKED"
                RemoteErrorCode.TLS_ERROR -> "TLS_ERROR"
                RemoteErrorCode.CONNECTION_FAILED -> "CONNECTION_REFUSED"
                RemoteErrorCode.TIMEOUT -> "TIMEOUT"
                RemoteErrorCode.NOT_FOUND -> "NOT_FOUND"
                RemoteErrorCode.PERMISSION_DENIED -> "PERMISSION_DENIED"
                RemoteErrorCode.INVALID_PATH -> "PROTOCOL_ERROR"
                RemoteErrorCode.UNSUPPORTED -> "PROTOCOL_ERROR"
                RemoteErrorCode.SIZE_LIMIT_EXCEEDED -> "QUOTA_EXCEEDED"
                RemoteErrorCode.IO_ERROR -> "IO_ERROR"
            }
        }

        private fun elapsedMillis(startedAt: Long): Long = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)

        private fun closeQuietly(socket: Socket) {
            try {
                socket.close()
            } catch (_: IOException) {
                // Ignored on cleanup.
            }
        }
    }
}
