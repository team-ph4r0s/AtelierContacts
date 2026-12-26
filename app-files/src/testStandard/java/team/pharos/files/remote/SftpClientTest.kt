package team.pharos.files.remote

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SftpException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.sync.network.NetworkAuditLogger

class SftpClientTest {

    private val ed25519KeyA = buildOpenSshWireKey("ssh-ed25519", ByteArray(32) { (it + 1).toByte() })
    private val ed25519KeyB = buildOpenSshWireKey("ssh-ed25519", ByteArray(32) { (it + 99).toByte() })
    private val rsaKeyA = buildOpenSshWireKey("ssh-rsa", ByteArray(32) { (it + 1).toByte() })

    private fun buildOpenSshWireKey(algorithm: String, payload: ByteArray): ByteArray {
        val algBytes = algorithm.toByteArray(StandardCharsets.US_ASCII)
        val buffer = ByteBuffer.allocate(4 + algBytes.size + 4 + payload.size)
        buffer.putInt(algBytes.size)
        buffer.put(algBytes)
        buffer.putInt(payload.size)
        buffer.put(payload)
        return buffer.array()
    }

    private fun createProfile(
        protocol: RemoteProtocol = RemoteProtocol.SFTP,
        host: String = "nas.example.com",
        port: Int = 22,
        username: String = "alice",
        authMode: RemoteAuthMode = RemoteAuthMode.PASSWORD,
        sshKeyId: String? = null
    ): RemoteProfile {
        return RemoteProfile(
            id = "sftp-test-1",
            label = "Test SFTP",
            protocol = protocol,
            host = host,
            port = port,
            basePath = "/",
            username = username,
            authMode = authMode,
            sshKeyId = sshKeyId,
            allowPlaintextFtp = protocol == RemoteProtocol.FTP
        )
    }

    private fun createSshKeyManager(): SshKeyManager {
        return SshKeyManager(
            storage = InMemorySshKeyStorage(),
            encryptor = PassthroughSshKeyEncryptor()
        )
    }

    private fun createClient(
        profile: RemoteProfile = createProfile(),
        secret: RemoteSecret? = RemoteSecret(password = "s3cr3t".toCharArray()),
        tofuStore: TofuHostKeyStore = TofuHostKeyStore(InMemoryBackend()),
        logger: NetworkAuditLogger = NetworkAuditLogger()
    ): SftpClient {
        return SftpClient(
            profile = profile,
            secret = secret,
            sshKeyManager = createSshKeyManager(),
            tofuStore = tofuStore,
            auditAdapter = RemoteAuditAdapter(logger, clock = { 1_700_000_000_000L })
        )
    }

    @Test
    fun tofuRepositoryReturnsNotIncludedAndCapturesUnknownWithoutAutoPinning() {
        val tofuStore = TofuHostKeyStore(InMemoryBackend())
        val repo = TofuHostKeyRepository("nas.example.com", 22, tofuStore)

        val status = repo.check("nas.example.com", ed25519KeyA)

        assertEquals(HostKeyRepository.NOT_INCLUDED, status)
        assertFalse(repo.verificationError)
        val expectedFp = TofuHostKeyStore.computeSha256Fingerprint(ed25519KeyA)
        assertEquals(
            HostKeyVerificationResult.Unknown(
                host = "nas.example.com",
                port = 22,
                algorithm = "ssh-ed25519",
                fingerprintSha256 = expectedFp
            ),
            repo.capturedChallenge
        )
        assertTrue(tofuStore.listAll().isEmpty())
    }

    @Test
    fun tofuRepositoryReturnsOkForPinnedMatchingHostKey() {
        val tofuStore = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(ed25519KeyA)
        tofuStore.pin("nas.example.com", 2222, "ssh-ed25519", fpA, nowMillis = 100L)

        val repo = TofuHostKeyRepository("nas.example.com", 2222, tofuStore)
        // JSch formats non-default ports as "[host]:port"; repository must verify bound host+port.
        val status = repo.check("[nas.example.com]:2222", ed25519KeyA)

        assertEquals(HostKeyRepository.OK, status)
        assertNull(repo.capturedChallenge)
        assertFalse(repo.verificationError)
    }

    @Test
    fun tofuRepositoryReturnsChangedAndHardBlocksMismatchedKeyOrAlgorithm() {
        val tofuStore = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(ed25519KeyA)
        val fpB = TofuHostKeyStore.computeSha256Fingerprint(ed25519KeyB)
        tofuStore.pin("nas.example.com", 22, "ssh-ed25519", fpA, nowMillis = 100L)

        val repo = TofuHostKeyRepository("nas.example.com", 22, tofuStore)

        assertEquals(HostKeyRepository.CHANGED, repo.check("nas.example.com", ed25519KeyB))
        assertEquals(
            HostKeyVerificationResult.Mismatch(
                host = "nas.example.com",
                port = 22,
                algorithm = "ssh-ed25519",
                expectedFingerprint = fpA,
                actualFingerprint = fpB
            ),
            repo.capturedChallenge
        )

        val fpRsa = TofuHostKeyStore.computeSha256Fingerprint(rsaKeyA)
        assertEquals(HostKeyRepository.CHANGED, repo.check("nas.example.com", rsaKeyA))
        assertEquals(
            HostKeyVerificationResult.Mismatch(
                host = "nas.example.com",
                port = 22,
                algorithm = "ssh-rsa",
                expectedFingerprint = fpA,
                actualFingerprint = fpRsa
            ),
            repo.capturedChallenge
        )

        // Original pin must remain intact.
        assertEquals(1, tofuStore.listAll().size)
        assertEquals(fpA, tofuStore.listAll().single().fingerprintSha256)
        assertEquals("ssh-ed25519", tofuStore.listAll().single().algorithm)
    }

    @Test
    fun tofuRepositoryAddAndRemoveAreNoOpsAndCorruptedStoreFailsClosed() {
        val backend = InMemoryBackend()
        val tofuStore = TofuHostKeyStore(backend)
        val repo = TofuHostKeyRepository("nas.example.com", 22, tofuStore)

        repo.add(null, null)
        repo.remove("nas.example.com", "ssh-ed25519")
        repo.remove("nas.example.com", "ssh-ed25519", ed25519KeyA)
        assertEquals(0, repo.hostKey.size)
        assertEquals(0, repo.getHostKey("nas.example.com", "ssh-ed25519").size)
        assertEquals(SftpClient.HOST_KEY_REPOSITORY_ID, repo.knownHostsRepositoryID)

        assertEquals(HostKeyRepository.CHANGED, repo.check("nas.example.com", ByteArray(0)))
        assertTrue(repo.verificationError)

        backend.putString(TofuHostKeyStore.STORAGE_KEY, "{corrupt-json")
        assertEquals(HostKeyRepository.CHANGED, repo.check("nas.example.com", ed25519KeyA))
        assertTrue(repo.verificationError)
        assertNull(repo.capturedChallenge)
    }

    @Test
    fun mapFailureOrChallengePrioritizesHostKeyChallengesOverJschExceptions() {
        val unknown = HostKeyVerificationResult.Unknown("nas.example.com", 22, "ssh-ed25519", "SHA256:abc")
        val mismatch = HostKeyVerificationResult.Mismatch(
            "nas.example.com",
            22,
            "ssh-ed25519",
            "SHA256:expected",
            "SHA256:actual"
        )

        assertEquals(
            RemoteOpResult.HostKeyChallenge(unknown),
            SftpClient.mapFailureOrChallenge(JSchException("UnknownHostKey: secret"), unknown, false)
        )
        assertEquals(
            RemoteOpResult.HostKeyChallenge(mismatch),
            SftpClient.mapFailureOrChallenge(JSchException("HostKey has been changed"), mismatch, false)
        )

        val verificationError = SftpClient.mapFailureOrChallenge(JSchException("failed"), null, true)
        assertTrue(verificationError is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.HOST_KEY_MISMATCH, (verificationError as RemoteOpResult.Failure).code)

        val authFail = SftpClient.mapFailureOrChallenge(JSchException("Auth fail for alice"), null, false)
        assertEquals(RemoteErrorCode.AUTH_FAILED, (authFail as RemoteOpResult.Failure).code)
        assertFalse(authFail.message.contains("alice"))

        val timeout = SftpClient.mapFailureOrChallenge(SocketTimeoutException("10.0.0.5:22"), null, false)
        assertEquals(RemoteErrorCode.TIMEOUT, (timeout as RemoteOpResult.Failure).code)
        assertFalse(timeout.message.contains("10.0.0.5"))
    }

    @Test
    fun hardenedSessionConfigEnforcesStrictHostKeyCheckingAndModernAlgorithms() {
        val pwdConfig = SftpClient.buildHardenedSessionConfig(RemoteAuthMode.PASSWORD)
        assertEquals("yes", pwdConfig["StrictHostKeyChecking"])
        assertEquals("password,keyboard-interactive", pwdConfig["PreferredAuthentications"])
        assertEquals("no", pwdConfig["ForwardAgent"])
        assertEquals("none", pwdConfig["compression.c2s"])
        assertEquals("none", pwdConfig["compression.s2c"])

        val keyConfig = SftpClient.buildHardenedSessionConfig(RemoteAuthMode.SSH_KEY)
        assertEquals("yes", keyConfig["StrictHostKeyChecking"])
        assertEquals("publickey", keyConfig["PreferredAuthentications"])

        val allAlgorithms = listOf("kex", "server_host_key", "cipher.c2s", "cipher.s2c", "mac.c2s", "mac.s2c")
            .joinToString(",") { pwdConfig[it].orEmpty() }
        assertTrue(allAlgorithms.contains("curve25519-sha256"))
        assertTrue(allAlgorithms.contains("aes256-gcm@openssh.com"))
        assertTrue(allAlgorithms.contains("chacha20-poly1305@openssh.com"))
        assertTrue(allAlgorithms.contains("hmac-sha2-256-etm@openssh.com"))
        assertFalse(allAlgorithms.contains("ssh-dss"))
        assertFalse(allAlgorithms.contains("hmac-md5"))
        assertFalse(allAlgorithms.contains("hmac-sha1"))
        assertFalse(allAlgorithms.contains("3des-cbc"))
        assertFalse(allAlgorithms.contains("aes128-cbc"))
        assertFalse(allAlgorithms.contains("diffie-hellman-group1-sha1"))
    }

    @Test
    fun pathValidationRejectsTraversalCrlfAndBackslashesWithoutAuditingPaths() {
        val logger = NetworkAuditLogger()
        val client = createClient(logger = logger)

        val badPaths = listOf(
            "../etc/passwd",
            "/safe/../../secret.txt",
            "/dir/%2e%2e/secret",
            "/dir/file\r\nX-Injected: 1",
            "/dir\\windows\\secret"
        )
        for (bad in badPaths) {
            val result = client.list(bad)
            assertTrue("Expected Failure for $bad", result is RemoteOpResult.Failure)
            assertEquals(RemoteErrorCode.INVALID_PATH, (result as RemoteOpResult.Failure).code)
        }

        val dlResult = client.download("../private/tax.pdf", ByteArrayOutputStream())
        assertEquals(RemoteErrorCode.INVALID_PATH, (dlResult as RemoteOpResult.Failure).code)

        val mkdirRoot = client.mkdir("/")
        assertEquals(RemoteErrorCode.INVALID_PATH, (mkdirRoot as RemoteOpResult.Failure).code)

        val deleteRoot = client.delete("/", isDirectory = true)
        assertEquals(RemoteErrorCode.INVALID_PATH, (deleteRoot as RemoteOpResult.Failure).code)

        val entries = logger.entries()
        assertEquals(badPaths.size + 3, entries.size)
        for (entry in entries) {
            assertEquals("/", entry.sanitizedPath)
            assertTrue(entry.blocked)
            assertEquals("INVALID_PATH", entry.errorNote)
            assertFalse(entry.toString().contains("passwd"))
            assertFalse(entry.toString().contains("tax.pdf"))
            assertFalse(entry.toString().contains("secret"))
        }
    }

    @Test
    fun authModeAndProtocolGuardsRejectInvalidConfigurations() {
        val logger = NetworkAuditLogger()

        val bearerClient = createClient(
            profile = createProfile(authMode = RemoteAuthMode.BEARER_TOKEN),
            secret = RemoteSecret(token = "tok".toCharArray()),
            logger = logger
        )
        assertEquals(
            RemoteErrorCode.UNSUPPORTED,
            (bearerClient.testConnection() as RemoteOpResult.Failure).code
        )

        val guestClient = createClient(
            profile = createProfile(authMode = RemoteAuthMode.GUEST),
            secret = null,
            logger = logger
        )
        assertEquals(
            RemoteErrorCode.UNSUPPORTED,
            (guestClient.testConnection() as RemoteOpResult.Failure).code
        )

        val missingPwdClient = createClient(
            profile = createProfile(authMode = RemoteAuthMode.PASSWORD),
            secret = null,
            logger = logger
        )
        assertEquals(
            RemoteErrorCode.AUTH_FAILED,
            (missingPwdClient.testConnection() as RemoteOpResult.Failure).code
        )

        val missingKeyClient = createClient(
            profile = createProfile(authMode = RemoteAuthMode.SSH_KEY, sshKeyId = null),
            secret = null,
            logger = logger
        )
        assertEquals(
            RemoteErrorCode.AUTH_FAILED,
            (missingKeyClient.testConnection() as RemoteOpResult.Failure).code
        )

        val blankUserClient = createClient(
            profile = createProfile(username = "   "),
            logger = logger
        )
        assertEquals(
            RemoteErrorCode.AUTH_FAILED,
            (blankUserClient.testConnection() as RemoteOpResult.Failure).code
        )

        val wrongProtoClient = createClient(
            profile = createProfile(protocol = RemoteProtocol.WEBDAV),
            logger = logger
        )
        assertEquals(
            RemoteErrorCode.UNSUPPORTED,
            (wrongProtoClient.testConnection() as RemoteOpResult.Failure).code
        )

        val closedClient = createClient(logger = logger)
        closedClient.close()
        assertEquals(
            RemoteErrorCode.CONNECTION_FAILED,
            (closedClient.testConnection() as RemoteOpResult.Failure).code
        )

        assertTrue(logger.entries().all { it.sanitizedPath == "/" && it.blocked })
    }

    @Test
    fun uploadRejectsDeclaredSizeExceedingMaxTransferLimit() {
        val logger = NetworkAuditLogger()
        val client = createClient(logger = logger)

        val result = client.upload(
            remotePath = "/large.bin",
            input = ByteArrayInputStream(ByteArray(0)),
            sizeBytes = RemotePathSanitizer.MAX_TRANSFER_BYTES + 1L
        )

        assertEquals(RemoteErrorCode.SIZE_LIMIT_EXCEEDED, (result as RemoteOpResult.Failure).code)
        val entry = logger.entries().single()
        assertEquals("/", entry.sanitizedPath)
        assertTrue(entry.blocked)
        assertEquals("SIZE_LIMIT_EXCEEDED", entry.errorNote)
    }

    @Test
    fun extractOpenSshKeyAlgorithmAndSftpErrorMappingWorkCleanly() {
        assertEquals("ssh-ed25519", SftpClient.extractOpenSshKeyAlgorithm(ed25519KeyA))
        assertEquals("ssh-rsa", SftpClient.extractOpenSshKeyAlgorithm(rsaKeyA))
        assertNull(SftpClient.extractOpenSshKeyAlgorithm(ByteArray(2)))
        assertNull(SftpClient.extractOpenSshKeyAlgorithm(ByteArray(16)))
        assertNotNull(SftpClient.charsToUtf8Bytes("p@ssw0rd".toCharArray()))

        assertEquals(RemoteErrorCode.NOT_FOUND, SftpClient.mapSftpErrorCode(ChannelSftp.SSH_FX_NO_SUCH_FILE))
        assertEquals(
            RemoteErrorCode.PERMISSION_DENIED,
            SftpClient.mapSftpErrorCode(ChannelSftp.SSH_FX_PERMISSION_DENIED)
        )
        assertEquals(
            RemoteErrorCode.CONNECTION_FAILED,
            SftpClient.mapSftpErrorCode(ChannelSftp.SSH_FX_CONNECTION_LOST)
        )
        assertEquals(
            RemoteErrorCode.UNSUPPORTED,
            SftpClient.mapSftpErrorCode(ChannelSftp.SSH_FX_OP_UNSUPPORTED)
        )
        assertEquals(
            RemoteErrorCode.IO_ERROR,
            SftpClient.mapSftpErrorCode(ChannelSftp.SSH_FX_FAILURE)
        )
        val mapped = SftpClient.mapFailureOrChallenge(
            SftpException(ChannelSftp.SSH_FX_NO_SUCH_FILE, "/private/secret.pdf"),
            null,
            false
        )
        assertEquals(RemoteErrorCode.NOT_FOUND, (mapped as RemoteOpResult.Failure).code)
        assertFalse(mapped.message.contains("secret.pdf"))
    }

    private class InMemorySshKeyStorage : SshKeyBlobStorage {
        private var metadataJson: String? = null
        private val blobs = HashMap<String, ByteArray>()

        override fun loadMetadataJson(): String? = metadataJson
        override fun saveMetadataJson(json: String) {
            metadataJson = json
        }
        override fun loadEncryptedKey(keyId: String): ByteArray? = blobs[keyId]?.copyOf()
        override fun saveEncryptedKey(keyId: String, blob: ByteArray) {
            blobs[keyId] = blob.copyOf()
        }
        override fun deleteEncryptedKey(keyId: String) {
            blobs.remove(keyId)?.fill(0)
        }
    }

    private class PassthroughSshKeyEncryptor : SshKeyEncryptor {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray = plaintext.copyOf()
        override fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray = blob.copyOf()
    }
}
