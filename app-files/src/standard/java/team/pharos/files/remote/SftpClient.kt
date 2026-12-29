package team.pharos.files.remote

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.UserInfo
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Hardened SFTP client backed by JSch `2.28.10` for `standard` builds.
 *
 * Security invariants:
 * - Strict TOFU host-key checking (`StrictHostKeyChecking = "yes"`) via [TofuHostKeyRepository];
 *   unknown keys return [RemoteOpResult.HostKeyChallenge] without auto-pinning, and mismatched
 *   keys are hard-blocked with [HostKeyRepository.CHANGED].
 * - Password and private-key passphrase buffers are encoded without intermediate immutable
 *   [String] instances and zeroized in `finally`.
 * - SSH key identities are scoped to [SshKeyManager.withPrivateKeyBytes] and removed via
 *   [JSch.removeAllIdentity] immediately after session setup.
 * - All remote paths are normalized via [RemotePathSanitizer.normalize], and transfers are
 *   bounded by [RemotePathSanitizer.copyBounded].
 * - Every operation emits a zero-PII audit entry via [RemoteAuditAdapter] without remote paths,
 *   credentials, or raw exception messages.
 */
class SftpClient(
    override val profile: RemoteProfile,
    private val secret: RemoteSecret?,
    private val sshKeyManager: SshKeyManager,
    private val tofuStore: TofuHostKeyStore,
    private val auditAdapter: RemoteAuditAdapter
) : RemoteStorageClient {

    private val sessionLock = Any()
    private val closed = AtomicBoolean(false)
    private var activeChannel: ChannelSftp? = null
    private var activeSession: Session? = null

    override fun testConnection(): RemoteOpResult<Unit> {
        val normalizedBase = validateRemotePath(OP_TEST, profile.basePath)
            ?: return invalidPathFailure()
        return executeSftpOp(operation = OP_TEST) { channel ->
            if (normalizedBase == "/") {
                channel.pwd()
            } else {
                channel.stat(normalizedBase)
            }
            0L to Unit
        }
    }

    override fun list(remotePath: String): RemoteOpResult<List<RemoteEntry>> {
        val normalized = validateRemotePath(OP_LIST, remotePath)
            ?: return invalidPathFailure()
        return executeSftpOp(operation = OP_LIST) { channel ->
            val rawEntries = channel.ls(normalized)
            val entries = ArrayList<RemoteEntry>()
            for (item in rawEntries) {
                if (entries.size >= MAX_LISTING_ENTRIES) {
                    throw RemoteSizeLimitExceededException("SFTP directory listing exceeded entry limit")
                }
                val lsEntry = item as? ChannelSftp.LsEntry ?: continue
                val name = lsEntry.filename ?: continue
                if (name == "." || name == "..") continue
                val entryPath = try {
                    RemotePathSanitizer.join(normalized, name)
                } catch (_: IllegalArgumentException) {
                    continue
                }
                val attrs = lsEntry.attrs ?: continue
                entries.add(
                    RemoteEntry(
                        name = name,
                        path = entryPath,
                        isDirectory = attrs.isDir,
                        sizeBytes = attrs.size.coerceAtLeast(0L),
                        modifiedAtMillis = epochSecondsToMillis(attrs.mTime)
                    )
                )
            }
            0L to entries.toList()
        }
    }

    override fun stat(remotePath: String): RemoteOpResult<RemoteEntry> {
        val normalized = validateRemotePath(OP_STAT, remotePath)
            ?: return invalidPathFailure()
        return executeSftpOp(operation = OP_STAT) { channel ->
            val attrs = channel.stat(normalized)
            val name = if (normalized == "/") "/" else RemotePathSanitizer.fileName(normalized)
            val entry = RemoteEntry(
                name = name,
                path = normalized,
                isDirectory = attrs.isDir,
                sizeBytes = attrs.size.coerceAtLeast(0L),
                modifiedAtMillis = epochSecondsToMillis(attrs.mTime)
            )
            0L to entry
        }
    }

    override fun download(
        remotePath: String,
        output: OutputStream,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> {
        val normalized = validateRemotePath(OP_DOWNLOAD, remotePath)
            ?: return invalidPathFailure()
        return executeSftpOp(operation = OP_DOWNLOAD) { channel ->
            val copied = channel.get(normalized).use { remoteInput ->
                RemotePathSanitizer.copyBounded(
                    input = remoteInput,
                    output = output,
                    maxBytes = RemotePathSanitizer.MAX_TRANSFER_BYTES,
                    onProgress = onProgress
                )
            }
            copied to copied
        }
    }

    override fun upload(
        remotePath: String,
        input: InputStream,
        sizeBytes: Long,
        onProgress: (Long) -> Unit
    ): RemoteOpResult<Long> {
        val normalized = validateRemotePath(OP_UPLOAD, remotePath)
            ?: return invalidPathFailure()
        if (sizeBytes > RemotePathSanitizer.MAX_TRANSFER_BYTES) {
            recordAudit(
                operation = OP_UPLOAD,
                bytesTransferred = 0L,
                statusCode = HTTP_PAYLOAD_TOO_LARGE,
                durationMs = 0L,
                blocked = true,
                errorNote = ERROR_SIZE_LIMIT
            )
            return RemoteOpResult.Failure(
                RemoteErrorCode.SIZE_LIMIT_EXCEEDED,
                MSG_SIZE_LIMIT
            )
        }
        return executeSftpOp(operation = OP_UPLOAD) { channel ->
            val copied = channel.put(normalized, ChannelSftp.OVERWRITE).use { remoteOutput ->
                RemotePathSanitizer.copyBounded(
                    input = input,
                    output = remoteOutput,
                    maxBytes = RemotePathSanitizer.MAX_TRANSFER_BYTES,
                    onProgress = onProgress
                )
            }
            copied to copied
        }
    }

    override fun mkdir(remotePath: String): RemoteOpResult<Unit> {
        val normalized = validateRemotePath(OP_MKDIR, remotePath)
            ?: return invalidPathFailure()
        if (normalized == "/") {
            recordAudit(
                operation = OP_MKDIR,
                bytesTransferred = 0L,
                statusCode = HTTP_BAD_REQUEST,
                durationMs = 0L,
                blocked = true,
                errorNote = ERROR_INVALID_PATH
            )
            return invalidPathFailure()
        }
        return executeSftpOp(operation = OP_MKDIR) { channel ->
            channel.mkdir(normalized)
            0L to Unit
        }
    }

    override fun rename(fromPath: String, toPath: String): RemoteOpResult<Unit> {
        val normalizedFrom = validateRemotePath(OP_RENAME, fromPath)
            ?: return invalidPathFailure()
        val normalizedTo = validateRemotePath(OP_RENAME, toPath)
            ?: return invalidPathFailure()
        return executeSftpOp(operation = OP_RENAME) { channel ->
            channel.rename(normalizedFrom, normalizedTo)
            0L to Unit
        }
    }

    override fun delete(remotePath: String, isDirectory: Boolean): RemoteOpResult<Unit> {
        val normalized = validateRemotePath(OP_DELETE, remotePath)
            ?: return invalidPathFailure()
        if (normalized == "/") {
            recordAudit(
                operation = OP_DELETE,
                bytesTransferred = 0L,
                statusCode = HTTP_BAD_REQUEST,
                durationMs = 0L,
                blocked = true,
                errorNote = ERROR_INVALID_PATH
            )
            return invalidPathFailure()
        }
        return executeSftpOp(operation = OP_DELETE) { channel ->
            if (isDirectory) {
                channel.rmdir(normalized)
            } else {
                channel.rm(normalized)
            }
            0L to Unit
        }
    }

    override fun close() {
        val channel: ChannelSftp?
        val session: Session?
        synchronized(sessionLock) {
            closed.set(true)
            channel = activeChannel
            session = activeSession
            activeChannel = null
            activeSession = null
        }
        runQuietly { channel?.disconnect() }
        runQuietly { session?.disconnect() }
    }

    private fun <T> executeSftpOp(
        operation: String,
        block: (ChannelSftp) -> Pair<Long, T>
    ): RemoteOpResult<T> {
        val startNanos = System.nanoTime()

        val guardFailure = checkPreconditions()
        if (guardFailure != null) {
            recordAudit(
                operation = operation,
                bytesTransferred = 0L,
                statusCode = statusCodeForError(guardFailure.code),
                durationMs = elapsedMillis(startNanos),
                blocked = true,
                errorNote = auditCodeForError(guardFailure.code)
            )
            return guardFailure
        }

        val hostKeyRepo = TofuHostKeyRepository(profile.host, profile.port, tofuStore)
        val jsch = JSch()
        jsch.hostKeyRepository = hostKeyRepo

        var session: Session? = null
        var channel: ChannelSftp? = null

        return try {
            val configuredSession = createConfiguredSession(jsch)
            session = configuredSession
            registerActiveSession(configuredSession)
            connectSession(jsch, configuredSession)

            val sftpChannel = configuredSession.openChannel(SFTP_CHANNEL_TYPE) as ChannelSftp
            channel = sftpChannel
            registerActiveChannel(sftpChannel)
            sftpChannel.connect(RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS)

            val (bytes, value) = block(sftpChannel)
            recordAudit(
                operation = operation,
                bytesTransferred = bytes,
                statusCode = HTTP_OK,
                durationMs = elapsedMillis(startNanos),
                blocked = false,
                errorNote = null
            )
            RemoteOpResult.Success(value)
        } catch (error: CancellationException) {
            recordAudit(
                operation = operation,
                bytesTransferred = 0L,
                statusCode = 0,
                durationMs = elapsedMillis(startNanos),
                blocked = false,
                errorNote = ERROR_CANCELLED
            )
            throw error
        } catch (error: Throwable) {
            val result = mapFailureOrChallenge(
                error = error,
                challenge = hostKeyRepo.capturedChallenge,
                verificationFailed = hostKeyRepo.verificationError
            )
            val (statusCode, blocked, errorNote) = auditFieldsForResult(result, error)
            recordAudit(
                operation = operation,
                bytesTransferred = 0L,
                statusCode = statusCode,
                durationMs = elapsedMillis(startNanos),
                blocked = blocked,
                errorNote = errorNote
            )
            result
        } finally {
            jsch.removeAllIdentity()
            clearAndDisconnect(session, channel)
        }
    }

    private fun checkPreconditions(): RemoteOpResult.Failure? {
        if (closed.get()) {
            return RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, MSG_CLOSED)
        }
        if (profile.protocol != RemoteProtocol.SFTP) {
            return RemoteOpResult.Failure(RemoteErrorCode.UNSUPPORTED, MSG_UNSUPPORTED_PROTOCOL)
        }
        try {
            validateHost(profile.host)
            validatePort(profile.port)
        } catch (_: IllegalArgumentException) {
            return RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, MSG_INVALID_ENDPOINT)
        }
        if (profile.username.isBlank()) {
            return RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, MSG_USERNAME_REQUIRED)
        }
        if (profile.username.any { it == '\r' || it == '\n' || it == '\u0000' || it.code < 0x20 || it.code == 0x7F }) {
            return RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, MSG_AUTH_FAILED)
        }
        return when (profile.authMode) {
            RemoteAuthMode.PASSWORD -> {
                val password = secret?.password
                if (password == null || password.isEmpty()) {
                    RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, MSG_PASSWORD_REQUIRED)
                } else {
                    null
                }
            }
            RemoteAuthMode.SSH_KEY -> {
                if (profile.sshKeyId.isNullOrBlank()) {
                    RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, MSG_KEY_ID_REQUIRED)
                } else {
                    null
                }
            }
            RemoteAuthMode.BEARER_TOKEN,
            RemoteAuthMode.GUEST -> {
                RemoteOpResult.Failure(RemoteErrorCode.UNSUPPORTED, MSG_UNSUPPORTED_AUTH_MODE)
            }
        }
    }

    private fun createConfiguredSession(jsch: JSch): Session {
        val config = buildHardenedSessionConfig(profile.authMode)
        val connectHost = if (profile.host.startsWith('[') && profile.host.endsWith(']')) {
            profile.host.substring(1, profile.host.length - 1)
        } else {
            profile.host
        }
        val session = jsch.getSession(profile.username, connectHost, profile.port)
        for ((key, value) in config) {
            session.setConfig(key, value)
        }
        session.timeout = RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS
        return session
    }

    private fun connectSession(jsch: JSch, session: Session) {
        when (profile.authMode) {
            RemoteAuthMode.PASSWORD -> connectWithPassword(session)
            RemoteAuthMode.SSH_KEY -> connectWithSshKey(jsch, session)
            RemoteAuthMode.BEARER_TOKEN,
            RemoteAuthMode.GUEST -> throw UnsupportedOperationException(MSG_UNSUPPORTED_AUTH_MODE)
        }
    }

    private fun connectWithPassword(session: Session) {
        val passwordChars = secret?.password
            ?: throw IllegalStateException(MSG_PASSWORD_REQUIRED)
        val passwordBytes = charsToUtf8Bytes(passwordChars)
            ?: throw IllegalArgumentException(MSG_AUTH_FAILED)
        try {
            session.setPassword(passwordBytes)
            session.connect(RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS)
        } finally {
            passwordBytes.fill(0)
        }
    }

    private fun connectWithSshKey(jsch: JSch, session: Session) {
        val keyId = profile.sshKeyId?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(MSG_KEY_ID_REQUIRED)
        val passphraseChars = secret?.passphrase?.takeIf { it.isNotEmpty() }
        val passphraseBytes = passphraseChars?.let {
            charsToUtf8Bytes(it) ?: throw IllegalArgumentException(MSG_AUTH_FAILED)
        }
        try {
            sshKeyManager.withPrivateKeyBytes(keyId) { keyBytes ->
                try {
                    jsch.addIdentity(IDENTITY_NAME, keyBytes, null, passphraseBytes)
                    session.connect(RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS)
                } finally {
                    jsch.removeAllIdentity()
                }
            }
        } finally {
            passphraseBytes?.fill(0)
        }
    }

    private fun registerActiveSession(session: Session) {
        synchronized(sessionLock) {
            if (closed.get()) {
                throw SftpClientClosedException()
            }
            activeSession = session
        }
    }

    private fun registerActiveChannel(channel: ChannelSftp) {
        synchronized(sessionLock) {
            if (closed.get()) {
                throw SftpClientClosedException()
            }
            activeChannel = channel
        }
    }

    private fun clearAndDisconnect(session: Session?, channel: ChannelSftp?) {
        synchronized(sessionLock) {
            if (activeChannel === channel) activeChannel = null
            if (activeSession === session) activeSession = null
        }
        runQuietly { channel?.disconnect() }
        runQuietly { session?.disconnect() }
    }

    private fun validateRemotePath(operation: String, rawPath: String): String? {
        return try {
            RemotePathSanitizer.normalize(rawPath)
        } catch (_: IllegalArgumentException) {
            recordAudit(
                operation = operation,
                bytesTransferred = 0L,
                statusCode = HTTP_BAD_REQUEST,
                durationMs = 0L,
                blocked = true,
                errorNote = ERROR_INVALID_PATH
            )
            null
        }
    }

    private fun recordAudit(
        operation: String,
        bytesTransferred: Long,
        statusCode: Int,
        durationMs: Long,
        blocked: Boolean,
        errorNote: String?
    ) {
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

    private fun invalidPathFailure(): RemoteOpResult.Failure {
        return RemoteOpResult.Failure(RemoteErrorCode.INVALID_PATH, MSG_INVALID_PATH)
    }

    private fun epochSecondsToMillis(epochSeconds: Int): Long {
        return if (epochSeconds > 0) epochSeconds.toLong() * 1000L else 0L
    }

    private fun elapsedMillis(startNanos: Long): Long {
        return TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNanos).coerceAtLeast(0L))
    }

    private inline fun runQuietly(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
            // Suppress disconnect cleanup errors so primary result is preserved.
        }
    }

    private class SftpClientClosedException : Exception()

    companion object {
        const val STRICT_HOST_KEY_CHECKING = "StrictHostKeyChecking"
        const val HOST_KEY_REPOSITORY_ID = "pharos-tofu-host-key-store"

        private const val SFTP_CHANNEL_TYPE = "sftp"
        private const val IDENTITY_NAME = "pharos-ssh-key"

        private const val OP_TEST = "TEST"
        private const val OP_LIST = "LIST"
        private const val OP_STAT = "STAT"
        private const val OP_DOWNLOAD = "DOWNLOAD"
        private const val OP_UPLOAD = "UPLOAD"
        private const val OP_MKDIR = "MKDIR"
        private const val OP_RENAME = "RENAME"
        private const val OP_DELETE = "DELETE"

        private const val HTTP_OK = 200
        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_TIMEOUT = 408
        private const val HTTP_PAYLOAD_TOO_LARGE = 413
        private const val HTTP_SERVER_ERROR = 500

        private const val ERROR_INVALID_PATH = "INVALID_PATH"
        private const val ERROR_SIZE_LIMIT = "SIZE_LIMIT_EXCEEDED"
        private const val ERROR_HOST_KEY_UNKNOWN = "HOST_KEY_UNKNOWN"
        private const val ERROR_HOST_KEY_MISMATCH = "HOST_KEY_MISMATCH"
        private const val ERROR_AUTH_FAILED = "AUTH_FAILED"
        private const val ERROR_TIMEOUT = "TIMEOUT"
        private const val ERROR_NOT_FOUND = "NOT_FOUND"
        private const val ERROR_PERMISSION_DENIED = "PERMISSION_DENIED"
        private const val ERROR_CONNECTION_REFUSED = "CONNECTION_REFUSED"
        private const val ERROR_UNKNOWN_HOST = "UNKNOWN_HOST"
        private const val ERROR_IO = "IO_ERROR"
        private const val ERROR_PROTOCOL = "PROTOCOL_ERROR"
        private const val ERROR_CANCELLED = "CANCELLED"
        private const val MAX_LISTING_ENTRIES = 10_000

        private const val MSG_CLOSED = "SFTP client is closed."
        private const val MSG_UNSUPPORTED_PROTOCOL = "SFTP client supports SFTP profiles only."
        private const val MSG_UNSUPPORTED_AUTH_MODE = "Authentication mode is not supported for SFTP."
        private const val MSG_INVALID_ENDPOINT = "Invalid remote host or port."
        private const val MSG_USERNAME_REQUIRED = "Username is required for SFTP."
        private const val MSG_PASSWORD_REQUIRED = "Password credentials are required for SFTP."
        private const val MSG_KEY_ID_REQUIRED = "SSH key identifier is required for SSH_KEY auth."
        private const val MSG_KEY_NOT_FOUND = "Selected SSH key was not found."
        private const val MSG_INVALID_PATH = "Remote path is invalid."
        private const val MSG_SIZE_LIMIT = "File exceeds maximum transfer size."
        private const val MSG_HOST_KEY_VERIFICATION_ERROR = "Host key verification failed."
        private const val MSG_AUTH_FAILED = "SFTP authentication failed."
        private const val MSG_TIMEOUT = "SFTP connection timed out."
        private const val MSG_CONNECTION_FAILED = "Could not connect to SFTP server."
        private const val MSG_NOT_FOUND = "Remote file or directory not found."
        private const val MSG_PERMISSION_DENIED = "Permission denied by SFTP server."
        private const val MSG_UNSUPPORTED_OP = "Operation is not supported by SFTP server."
        private const val MSG_IO_ERROR = "SFTP transfer failed."

        private const val PREFERRED_KEX =
            "curve25519-sha256,curve25519-sha256@libssh.org," +
                "ecdh-sha2-nistp256,ecdh-sha2-nistp384,ecdh-sha2-nistp521," +
                "diffie-hellman-group16-sha512,diffie-hellman-group14-sha256"

        private const val PREFERRED_HOST_KEYS =
            "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521," +
                "rsa-sha2-512,rsa-sha2-256"

        private const val PREFERRED_CIPHERS =
            "chacha20-poly1305@openssh.com,aes256-gcm@openssh.com,aes128-gcm@openssh.com," +
                "aes256-ctr,aes192-ctr,aes128-ctr"

        private const val PREFERRED_MACS =
            "hmac-sha2-256-etm@openssh.com,hmac-sha2-512-etm@openssh.com," +
                "hmac-sha2-256,hmac-sha2-512"

        internal fun buildHardenedSessionConfig(authMode: RemoteAuthMode): Map<String, String> {
            val preferredAuth = when (authMode) {
                RemoteAuthMode.SSH_KEY -> "publickey"
                RemoteAuthMode.PASSWORD -> "password,keyboard-interactive"
                RemoteAuthMode.BEARER_TOKEN,
                RemoteAuthMode.GUEST -> "none"
            }
            return linkedMapOf(
                STRICT_HOST_KEY_CHECKING to "yes",
                "PreferredAuthentications" to preferredAuth,
                "HashKnownHosts" to "yes",
                "ForwardAgent" to "no",
                "kex" to PREFERRED_KEX,
                "server_host_key" to PREFERRED_HOST_KEYS,
                "PubkeyAcceptedAlgorithms" to PREFERRED_HOST_KEYS,
                "cipher.s2c" to PREFERRED_CIPHERS,
                "cipher.c2s" to PREFERRED_CIPHERS,
                "mac.s2c" to PREFERRED_MACS,
                "mac.c2s" to PREFERRED_MACS,
                "compression.s2c" to "none",
                "compression.c2s" to "none"
            )
        }

        internal fun extractOpenSshKeyAlgorithm(keyBlob: ByteArray): String? {
            if (keyBlob.size < 5) {
                return null
            }
            val length = ((keyBlob[0].toInt() and 0xFF) shl 24) or
                ((keyBlob[1].toInt() and 0xFF) shl 16) or
                ((keyBlob[2].toInt() and 0xFF) shl 8) or
                (keyBlob[3].toInt() and 0xFF)
            if (length !in 1..MAX_ALGORITHM_LENGTH || 4 + length > keyBlob.size) {
                return null
            }
            val chars = CharArray(length)
            for (i in 0 until length) {
                val b = keyBlob[4 + i].toInt() and 0xFF
                val valid = (b in 'a'.code..'z'.code) ||
                    (b in 'A'.code..'Z'.code) ||
                    (b in '0'.code..'9'.code) ||
                    b == '-'.code ||
                    b == '_'.code ||
                    b == '.'.code ||
                    b == '@'.code
                if (!valid) {
                    return null
                }
                chars[i] = b.toChar()
            }
            return String(chars)
        }

        internal fun mapSftpErrorCode(sftpErrorId: Int): RemoteErrorCode {
            return when (sftpErrorId) {
                ChannelSftp.SSH_FX_NO_SUCH_FILE -> RemoteErrorCode.NOT_FOUND
                ChannelSftp.SSH_FX_PERMISSION_DENIED -> RemoteErrorCode.PERMISSION_DENIED
                ChannelSftp.SSH_FX_NO_CONNECTION,
                ChannelSftp.SSH_FX_CONNECTION_LOST -> RemoteErrorCode.CONNECTION_FAILED
                ChannelSftp.SSH_FX_OP_UNSUPPORTED -> RemoteErrorCode.UNSUPPORTED
                else -> RemoteErrorCode.IO_ERROR
            }
        }

        internal fun mapFailureOrChallenge(
            error: Throwable,
            challenge: HostKeyVerificationResult?,
            verificationFailed: Boolean
        ): RemoteOpResult<Nothing> {
            when (challenge) {
                is HostKeyVerificationResult.Mismatch ->
                    return RemoteOpResult.HostKeyChallenge(challenge)
                is HostKeyVerificationResult.Unknown ->
                    return RemoteOpResult.HostKeyChallenge(challenge)
                is HostKeyVerificationResult.Trusted,
                null -> Unit
            }
            if (verificationFailed) {
                return RemoteOpResult.Failure(
                    RemoteErrorCode.HOST_KEY_MISMATCH,
                    MSG_HOST_KEY_VERIFICATION_ERROR
                )
            }
            return when (error) {
                is SftpClientClosedException ->
                    RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, MSG_CLOSED)
                is RemoteSizeLimitExceededException ->
                    RemoteOpResult.Failure(RemoteErrorCode.SIZE_LIMIT_EXCEEDED, MSG_SIZE_LIMIT)
                is NoSuchElementException ->
                    RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, MSG_KEY_NOT_FOUND)
                is SshKeyException ->
                    RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, MSG_AUTH_FAILED)
                is SftpException -> {
                    val code = mapSftpErrorCode(error.id)
                    RemoteOpResult.Failure(code, messageForError(code))
                }
                is SocketTimeoutException,
                is TimeoutException ->
                    RemoteOpResult.Failure(RemoteErrorCode.TIMEOUT, MSG_TIMEOUT)
                is UnknownHostException,
                is ConnectException ->
                    RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, MSG_CONNECTION_FAILED)
                is UnsupportedOperationException ->
                    RemoteOpResult.Failure(RemoteErrorCode.UNSUPPORTED, MSG_UNSUPPORTED_AUTH_MODE)
                is JSchException -> classifyJschFailure(error)
                else ->
                    RemoteOpResult.Failure(RemoteErrorCode.IO_ERROR, MSG_IO_ERROR)
            }
        }

        internal fun charsToUtf8Bytes(chars: CharArray): ByteArray? {
            if (chars.isEmpty()) {
                return ByteArray(0)
            }
            val maxBytes = (chars.size.toLong() * 3L)
                .coerceAtMost(MAX_SECRET_FIELD_BYTES.toLong())
                .toInt()
            val scratch = ByteArray(maxBytes)
            val inBuf = CharBuffer.wrap(chars)
            val outBuf = ByteBuffer.wrap(scratch)
            val encoder = Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return try {
                val encodeResult = encoder.encode(inBuf, outBuf, true)
                val flushResult = encoder.flush(outBuf)
                if (encodeResult.isError || encodeResult.isOverflow ||
                    flushResult.isError || flushResult.isOverflow
                ) {
                    null
                } else {
                    scratch.copyOfRange(0, outBuf.position())
                }
            } finally {
                scratch.fill(0)
            }
        }

        private fun classifyJschFailure(error: JSchException): RemoteOpResult.Failure {
            val cause = error.cause
            if (cause is SocketTimeoutException || cause is TimeoutException) {
                return RemoteOpResult.Failure(RemoteErrorCode.TIMEOUT, MSG_TIMEOUT)
            }
            if (cause is UnknownHostException || cause is ConnectException) {
                return RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, MSG_CONNECTION_FAILED)
            }
            // Inspect message strictly for classification; never expose or log it.
            val lower = error.message?.lowercase(Locale.ROOT).orEmpty()
            return when {
                "auth fail" in lower || "auth cancel" in lower || "userauth fail" in lower ->
                    RemoteOpResult.Failure(RemoteErrorCode.AUTH_FAILED, MSG_AUTH_FAILED)
                "timeout" in lower || "timed out" in lower ->
                    RemoteOpResult.Failure(RemoteErrorCode.TIMEOUT, MSG_TIMEOUT)
                "hostkey has been changed" in lower || "remote host identification has changed" in lower ->
                    RemoteOpResult.Failure(RemoteErrorCode.HOST_KEY_MISMATCH, MSG_HOST_KEY_VERIFICATION_ERROR)
                "unknownhostkey" in lower ->
                    RemoteOpResult.Failure(RemoteErrorCode.HOST_KEY_UNKNOWN, MSG_HOST_KEY_VERIFICATION_ERROR)
                else ->
                    RemoteOpResult.Failure(RemoteErrorCode.CONNECTION_FAILED, MSG_CONNECTION_FAILED)
            }
        }

        private fun messageForError(code: RemoteErrorCode): String {
            return when (code) {
                RemoteErrorCode.NOT_FOUND -> MSG_NOT_FOUND
                RemoteErrorCode.PERMISSION_DENIED -> MSG_PERMISSION_DENIED
                RemoteErrorCode.CONNECTION_FAILED -> MSG_CONNECTION_FAILED
                RemoteErrorCode.UNSUPPORTED -> MSG_UNSUPPORTED_OP
                else -> MSG_IO_ERROR
            }
        }

        private fun statusCodeForError(code: RemoteErrorCode): Int {
            return when (code) {
                RemoteErrorCode.AUTH_FAILED -> HTTP_UNAUTHORIZED
                RemoteErrorCode.PERMISSION_DENIED -> HTTP_FORBIDDEN
                RemoteErrorCode.NOT_FOUND -> HTTP_NOT_FOUND
                RemoteErrorCode.INVALID_PATH -> HTTP_BAD_REQUEST
                RemoteErrorCode.SIZE_LIMIT_EXCEEDED -> HTTP_PAYLOAD_TOO_LARGE
                RemoteErrorCode.TIMEOUT -> HTTP_TIMEOUT
                RemoteErrorCode.HOST_KEY_UNKNOWN,
                RemoteErrorCode.HOST_KEY_MISMATCH,
                RemoteErrorCode.PLAINTEXT_BLOCKED -> 0
                else -> HTTP_SERVER_ERROR
            }
        }

        private fun auditCodeForError(code: RemoteErrorCode): String {
            return when (code) {
                RemoteErrorCode.AUTH_FAILED -> ERROR_AUTH_FAILED
                RemoteErrorCode.HOST_KEY_UNKNOWN -> ERROR_HOST_KEY_UNKNOWN
                RemoteErrorCode.HOST_KEY_MISMATCH -> ERROR_HOST_KEY_MISMATCH
                RemoteErrorCode.TIMEOUT -> ERROR_TIMEOUT
                RemoteErrorCode.NOT_FOUND -> ERROR_NOT_FOUND
                RemoteErrorCode.PERMISSION_DENIED -> ERROR_PERMISSION_DENIED
                RemoteErrorCode.INVALID_PATH -> ERROR_INVALID_PATH
                RemoteErrorCode.SIZE_LIMIT_EXCEEDED -> ERROR_SIZE_LIMIT
                RemoteErrorCode.UNSUPPORTED -> ERROR_PROTOCOL
                else -> ERROR_IO
            }
        }

        private fun auditFieldsForResult(
            result: RemoteOpResult<Nothing>,
            error: Throwable
        ): Triple<Int, Boolean, String> {
            return when (result) {
                is RemoteOpResult.HostKeyChallenge -> when (result.verification) {
                    is HostKeyVerificationResult.Mismatch ->
                        Triple(0, true, ERROR_HOST_KEY_MISMATCH)
                    is HostKeyVerificationResult.Unknown ->
                        Triple(0, true, ERROR_HOST_KEY_UNKNOWN)
                    is HostKeyVerificationResult.Trusted ->
                        Triple(0, true, ERROR_HOST_KEY_MISMATCH)
                }
                is RemoteOpResult.Failure -> {
                    val cause = error.cause
                    val errorNote = when {
                        error is SftpClientClosedException -> ERROR_CANCELLED
                        error is UnknownHostException || cause is UnknownHostException -> ERROR_UNKNOWN_HOST
                        error is ConnectException || cause is ConnectException -> ERROR_CONNECTION_REFUSED
                        else -> auditCodeForError(result.code)
                    }
                    val blocked = result.code == RemoteErrorCode.HOST_KEY_MISMATCH ||
                        result.code == RemoteErrorCode.HOST_KEY_UNKNOWN ||
                        result.code == RemoteErrorCode.SIZE_LIMIT_EXCEEDED
                    Triple(statusCodeForError(result.code), blocked, errorNote)
                }
                is RemoteOpResult.Success ->
                    Triple(HTTP_OK, false, ERROR_IO)
            }
        }
    }
}

/**
 * Strict read-only JSch [HostKeyRepository] bridge backed by [TofuHostKeyStore].
 *
 * Always checks against the normalized `(expectedHost, expectedPort)` bound at construction
 * time (ignoring JSch's bracketed `[host]:port` formatting). Mutation methods are strict no-ops
 * so JSch can never auto-pin or silently remove host keys.
 */
internal class TofuHostKeyRepository(
    private val expectedHost: String,
    private val expectedPort: Int,
    private val tofuStore: TofuHostKeyStore
) : HostKeyRepository {

    private val challengeRef = AtomicReference<HostKeyVerificationResult?>(null)
    private val verificationErrorFlag = AtomicBoolean(false)

    val capturedChallenge: HostKeyVerificationResult?
        get() = challengeRef.get()

    val verificationError: Boolean
        get() = verificationErrorFlag.get()

    override fun check(host: String?, key: ByteArray?): Int {
        challengeRef.set(null)
        verificationErrorFlag.set(false)

        if (key == null || key.isEmpty()) {
            verificationErrorFlag.set(true)
            return HostKeyRepository.CHANGED
        }

        val algorithm = resolveAlgorithm(key)
        if (algorithm == null) {
            verificationErrorFlag.set(true)
            return HostKeyRepository.CHANGED
        }

        return try {
            when (val result = tofuStore.verify(expectedHost, expectedPort, algorithm, key)) {
                is HostKeyVerificationResult.Trusted -> HostKeyRepository.OK
                is HostKeyVerificationResult.Unknown -> {
                    challengeRef.set(result)
                    HostKeyRepository.NOT_INCLUDED
                }
                is HostKeyVerificationResult.Mismatch -> {
                    challengeRef.set(result)
                    HostKeyRepository.CHANGED
                }
            }
        } catch (_: Throwable) {
            verificationErrorFlag.set(true)
            HostKeyRepository.CHANGED
        }
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) {
        // Strict TOFU: never auto-pin inside JSch callbacks.
    }

    override fun remove(host: String?, type: String?) {
        // Strict TOFU: never remove pins via JSch callbacks.
    }

    override fun remove(host: String?, type: String?, key: ByteArray?) {
        // Strict TOFU: never remove pins via JSch callbacks.
    }

    override fun getKnownHostsRepositoryID(): String = SftpClient.HOST_KEY_REPOSITORY_ID

    override fun getHostKey(): Array<HostKey> = emptyArray()

    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()

    private fun resolveAlgorithm(key: ByteArray): String? {
        SftpClient.extractOpenSshKeyAlgorithm(key)?.let { return it }
        return try {
            val type = HostKey(expectedHost, key).type
            type?.takeIf { it.isNotBlank() && it != "UNKNOWN" }
        } catch (_: Throwable) {
            null
        }
    }
}
