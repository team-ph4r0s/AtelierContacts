package team.pharos.files.remote

import java.io.IOException
import java.net.InetAddress
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.network.NetworkAuditLogger

class RemoteSecretHygieneTest {

    @Test
    fun crlfAndNullInjectionAreRejectedAcrossRemoteValidatorsAndClients() {
        val injectedValues = listOf(
            "alice\r\nDELE /important",
            "alice\nPASS leaked",
            "alice\rQUIT",
            "alice\u0000admin"
        )

        for (value in injectedValues) {
            assertThrowsIllegalArgument("FtpClient.sanitizeFtpArg must reject $value") {
                FtpClient.sanitizeFtpArg(value)
            }
            assertThrowsIllegalArgument("validateHost must reject $value") {
                validateHost(value)
            }
            assertThrowsIllegalArgument("validateBasePath must reject $value") {
                validateBasePath("/base/$value")
            }
            assertThrowsIllegalArgument("RemotePathSanitizer.normalize must reject $value") {
                RemotePathSanitizer.normalize("/dir/$value")
            }

            val sftpLogger = NetworkAuditLogger()
            val sftpClient = SftpClient(
                profile = RemoteProfile(
                    id = "sftp-inj",
                    label = "SFTP Test",
                    protocol = RemoteProtocol.SFTP,
                    host = "sftp.example.org",
                    port = 22,
                    username = value,
                    authMode = RemoteAuthMode.PASSWORD
                ),
                secret = RemoteSecret(password = "s3cr3t".toCharArray()),
                sshKeyManager = SshKeyManager(
                    storage = NoOpSshKeyStorage,
                    encryptor = NoOpSshKeyEncryptor
                ),
                tofuStore = TofuHostKeyStore(InMemoryBackend()),
                auditAdapter = RemoteAuditAdapter(sftpLogger)
            )
            val sftpResult = sftpClient.testConnection()
            assertTrue(sftpResult is RemoteOpResult.Failure)
            assertEquals(RemoteErrorCode.AUTH_FAILED, (sftpResult as RemoteOpResult.Failure).code)
            assertFalse(sftpResult.message.contains("s3cr3t"))
            assertFalse(sftpResult.message.contains("DELE"))

            val smbLogger = NetworkAuditLogger()
            val smbClient = SmbClient(
                profile = RemoteProfile(
                    id = "smb-inj",
                    label = "SMB Test",
                    protocol = RemoteProtocol.SMB,
                    host = "smb.example.org",
                    port = 445,
                    username = value,
                    shareName = "docs",
                    authMode = RemoteAuthMode.PASSWORD
                ),
                secret = RemoteSecret(password = "s3cr3t".toCharArray()),
                auditAdapter = RemoteAuditAdapter(smbLogger)
            )
            val smbResult = smbClient.testConnection()
            assertTrue(smbResult is RemoteOpResult.Failure)
            assertEquals(RemoteErrorCode.INVALID_PATH, (smbResult as RemoteOpResult.Failure).code)
            assertFalse(smbResult.message.contains("s3cr3t"))
            assertFalse(smbResult.message.contains("DELE"))
        }
    }

    @Test
    fun remoteAuditAdapterRedactsUrlsTokensHeadersAndSecretErrorCodes() {
        val raw =
            "https://alice:hunter2@files.example.org/dav?access_token=AT1&code=C2&pwd=P3&sig=S4 " +
                "Authorization: Bearer tok-secret Basic dXNlcjpwYXNz== OAuth ya29.oauth-secret"
        val redacted = RemoteAuditAdapter.redactForAudit(raw)
        listOf("hunter2", "AT1", "C2", "P3", "S4", "tok-secret", "dXNlcjpwYXNz", "ya29.oauth-secret").forEach { secret ->
            assertFalse("redactForAudit leaked '$secret': $redacted", redacted.contains(secret))
        }
        assertTrue(redacted.contains("https://files.example.org/dav"))

        assertEquals("AUTH_FAILED", RemoteAuditAdapter.sanitizeErrorCode("AUTH_FAILED"))
        assertEquals("TLS_ERROR", RemoteAuditAdapter.sanitizeErrorCode("TLS_ERROR"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("SECRET_TOKEN_123"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("PASSWORD_REJECTED"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("API_KEY_INVALID"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("PRIVATE_KEY_ERR"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("Bearer super-secret"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("Basic dXNlcjpwYXNz"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("OAuth oauth-secret"))

        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 1_700_000_000_000L })
        adapter.record(
            host = "ftps://alice:superpass@nas.example.org:990/private/report.pdf?access_token=AT_LEAK#frag",
            protocol = RemoteProtocol.FTPS_EXPLICIT,
            operation = "DOWNLOAD",
            bytesTransferred = 512L,
            statusCode = 401,
            durationMs = 42L,
            blocked = false,
            errorNote = RemoteAuditAdapter.sanitizeErrorNote(
                IOException("PASS superpass rejected for alice:superpass@nas.example.org")
            )
        )

        val entry = logger.entries().single()
        assertEquals("nas.example.org", entry.host)
        assertEquals("/", entry.sanitizedPath)
        assertEquals("IOException", entry.errorNote)
        val dumped = entry.toString()
        listOf("superpass", "alice", "private", "report.pdf", "AT_LEAK", "frag").forEach { secret ->
            assertFalse("Audit entry leaked '$secret': $dumped", dumped.contains(secret))
        }
    }

    @Test
    fun remoteJsonCodecNeverEmitsSecretsAndRejectsSecretFieldsCaseInsensitively() {
        val profiles = listOf(
            RemoteProfile(
                id = "p-1",
                label = "Cloud Backup",
                protocol = RemoteProtocol.SFTP,
                host = "backup.example.org",
                port = 22,
                basePath = "/vault",
                username = "alice",
                authMode = RemoteAuthMode.SSH_KEY,
                sshKeyId = "k-1"
            )
        )
        val keys = listOf(
            SshKeyMetadata(
                id = "k-1",
                label = "Work Key",
                algorithm = "ssh-ed25519",
                fingerprintSha256 = "SHA256:abc123",
                publicKeyOpenSsh = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestOnlyPublicKey alice@host",
                createdAtMillis = 100L
            )
        )

        val encodedProfiles = RemoteJsonCodec.encodeProfiles(profiles)
        val encodedKeys = RemoteJsonCodec.encodeSshKeys(keys)
        val forbiddenTokens = listOf(
            "\"password\"",
            "\"passphrase\"",
            "\"token\"",
            "\"privateKey\"",
            "\"private_key\"",
            "\"secret\"",
            "\"client_secret\"",
            "\"authorization\"",
            "\"cookie\"",
            "PRIVATE KEY"
        )
        for (token in forbiddenTokens) {
            assertFalse("encodeProfiles emitted $token", encodedProfiles.contains(token))
            assertFalse("encodeSshKeys emitted $token", encodedKeys.contains(token))
        }

        val forbiddenFields = listOf(
            "password",
            "Password",
            "pwd",
            "passphrase",
            "token",
            "access_token",
            "refresh_token",
            "id_token",
            "privateKey",
            "PRIVATE_KEY",
            "sshPrivateKey",
            "secret",
            "client_secret",
            "authorization",
            "cookie",
            "api_key"
        )
        for (field in forbiddenFields) {
            val payload =
                """[{"id":"p1","label":"L","protocol":"SFTP","host":"h.example","port":22,"$field":"leaked"}]"""
            assertThrowsIllegalArgument("decodeProfiles must reject secret field '$field'") {
                RemoteJsonCodec.decodeProfiles(payload)
            }
        }
    }

    @Test
    fun webDavRejectsDowngradeAndCrossOriginAuthForwarding() {
        val downgrade = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = URI("https://dav.example.org/files/"),
            locationHeader = "http://dav.example.org/files/",
            hasAuthorizationHeader = true
        )
        assertTrue(downgrade is WebDavRemoteClient.RedirectDecision.Blocked)
        assertEquals(
            RemoteErrorCode.PLAINTEXT_BLOCKED,
            (downgrade as WebDavRemoteClient.RedirectDecision.Blocked).errorCode
        )

        val userInfoRedirect = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = URI("https://dav.example.org/files/"),
            locationHeader = "https://alice:secret@other.example.org/files/",
            hasAuthorizationHeader = true
        )
        assertTrue(userInfoRedirect is WebDavRemoteClient.RedirectDecision.Blocked)

        val crossOrigin = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = URI("https://dav.example.org/files/"),
            locationHeader = "https://cdn.example.net/files/",
            hasAuthorizationHeader = true
        )
        assertTrue(crossOrigin is WebDavRemoteClient.RedirectDecision.Follow)
        val follow = crossOrigin as WebDavRemoteClient.RedirectDecision.Follow
        assertFalse(follow.sameOrigin)
        assertFalse(follow.includeAuthorization)
    }

    @Test
    fun redactForAuditAndSanitizeHostHandleIpv6UppercaseAndEncodedParams() {
        val ipv6Url =
            "https://alice:hunter2@[::1]:8443/path?ACCESS_TOKEN=AT_UP&TOKEN%3DTK_ENC&PASSWORD=PW_UP"
        val redactedIpv6 = RemoteAuditAdapter.redactForAudit(ipv6Url)
        listOf("alice", "hunter2", "AT_UP", "TK_ENC", "PW_UP").forEach { secret ->
            assertFalse("redactForAudit leaked '$secret': $redactedIpv6", redactedIpv6.contains(secret))
        }
        assertTrue(redactedIpv6.contains("https://[::1]:8443/path"))

        val multiAuth =
            "Authorization: Bearer TOK_A, Bearer TOK_B; Basic dXNlcjpwYXNz==; OAuth OAUTH_C"
        val redactedAuth = RemoteAuditAdapter.redactForAudit(multiAuth)
        listOf("TOK_A", "TOK_B", "dXNlcjpwYXNz", "OAUTH_C").forEach { secret ->
            assertFalse("redactForAudit leaked '$secret': $redactedAuth", redactedAuth.contains(secret))
        }

        assertEquals(
            "2001:db8::1",
            RemoteAuditAdapter.sanitizeHostForAudit("https://alice:hunter2@[2001:db8::1]:8443/dav?token=T#frag")
        )
        assertEquals(
            "::1",
            RemoteAuditAdapter.sanitizeHostForAudit("https://alice:hunter2@[::1]:8443/path")
        )

        val blockedCodes = listOf(
            "SECRET_LEAK",
            "TOKEN_EXPIRED",
            "PASSPHRASE_BAD",
            "CREDENTIAL_ERR",
            "PWD_WRONG",
            "APIKEY_FAIL",
            "PRIVATEKEY_FAIL",
            "COOKIE_STALE"
        )
        for (code in blockedCodes) {
            assertNull("sanitizeErrorCode must reject '$code'", RemoteAuditAdapter.sanitizeErrorCode(code))
        }
    }

    @Test
    fun remoteModelsAndStoreExcludeSecretsFromToStringAndJson() {
        val secret = RemoteSecret(
            password = "pw-sentinel".toCharArray(),
            token = "tk-sentinel".toCharArray(),
            passphrase = "pp-sentinel".toCharArray()
        )
        assertEquals("[REDACTED]", secret.toString())
        val secretResult = RemoteSecretResult.Success(secret)
        assertEquals("RemoteSecretResult.Success([REDACTED])", secretResult.toString())
        listOf("pw-sentinel", "tk-sentinel", "pp-sentinel").forEach { value ->
            assertFalse(secretResult.toString().contains(value))
        }
        secret.wipe()
        assertTrue(secret.password!!.all { it == '\u0000' })
        assertTrue(secret.token!!.all { it == '\u0000' })
        assertTrue(secret.passphrase!!.all { it == '\u0000' })

        val keyPair = GeneratedSshKeyPair(
            algorithm = SshKeyAlgorithm.ED25519,
            publicKeyWire = byteArrayOf(1, 2, 3, 4),
            publicKeyLine = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest test@host",
            fingerprintSha256 = "SHA256:testfp",
            privateKeyOpenSsh = "PRIVATE_KEY_SENTINEL".toByteArray()
        )
        assertFalse(keyPair.toString().contains("PRIVATE_KEY_SENTINEL"))
        keyPair.clear()
        assertTrue(keyPair.privateKeyOpenSsh.all { it == 0.toByte() })

        val fakeStorage = InMemoryRemoteKeyValueStore()
        val fakeCipher = object : RemoteSecretCipher {
            override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
                plaintext.mapIndexed { idx, b -> (b.toInt() xor (0x5A xor (idx and 0xFF))).toByte() }.toByteArray()

            override fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray =
                blob.mapIndexed { idx, b -> (b.toInt() xor (0x5A xor (idx and 0xFF))).toByte() }.toByteArray()
        }
        val store = RemoteConnectionStore(storage = fakeStorage, cipher = fakeCipher)
        val profile = RemoteProfile(
            id = "prof-1",
            label = "NAS",
            protocol = RemoteProtocol.SFTP,
            host = "nas.example.org",
            port = 22,
            username = "alice",
            authMode = RemoteAuthMode.PASSWORD
        )
        val saved = store.saveProfile(
            profile = profile,
            secret = RemoteSecret(password = "PLAIN_PW_LEAK".toCharArray())
        )
        assertTrue(saved is RemoteSaveResult.Success)
        val profilesJson = fakeStorage.getString("profiles_json")
        assertNotNull(profilesJson)
        assertFalse(profilesJson!!.contains("PLAIN_PW_LEAK"))
        assertFalse(profilesJson.contains("\"password\""))
        assertFalse(store.toString().contains("PLAIN_PW_LEAK"))

        val hostKeys = listOf(
            TofuHostKeyEntry(
                hostKeyId = "nas.example.org:22",
                host = "nas.example.org",
                port = 22,
                algorithm = "ssh-ed25519",
                fingerprintSha256 = "SHA256:abc123",
                trustedAtMillis = 1_000L
            )
        )
        val encodedHostKeys = RemoteJsonCodec.encodeHostKeys(hostKeys)
        assertFalse(encodedHostKeys.contains("\"password\""))
        assertFalse(encodedHostKeys.contains("\"private_key\""))
        for (field in listOf("password", "private_key", "token", "secret", "passphrase")) {
            assertThrowsIllegalArgument("decodeHostKeys must reject '$field'") {
                RemoteJsonCodec.decodeHostKeys(
                    """[{"hostKeyId":"h:22","host":"h","port":22,"algorithm":"ssh-ed25519","fingerprintSha256":"SHA256:a","trustedAtMillis":1,"$field":"leaked"}]"""
                )
            }
            assertThrowsIllegalArgument("decodeSshKeys must reject '$field'") {
                RemoteJsonCodec.decodeSshKeys(
                    """[{"id":"k1","label":"L","algorithm":"ssh-ed25519","fingerprintSha256":"SHA256:a","publicKeyOpenSsh":"ssh-ed25519 AAA","createdAtMillis":1,"$field":"leaked"}]"""
                )
            }
        }
    }

    @Test
    fun ftpSftpAndWebDavEnforceTransportHardeningAndSafeErrors() {
        val ftpLogger = NetworkAuditLogger()
        val ftpClient = FtpClient(
            profile = RemoteProfile(
                id = "ftp-plain",
                label = "Plain FTP",
                protocol = RemoteProtocol.FTP,
                host = "ftp.example.org",
                port = 21,
                username = "alice",
                allowPlaintextFtp = false
            ),
            secret = RemoteSecret(password = "FTP_PW_LEAK".toCharArray()),
            auditAdapter = RemoteAuditAdapter(ftpLogger)
        )
        val blockedResult = ftpClient.testConnection()
        assertTrue(blockedResult is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.PLAINTEXT_BLOCKED, (blockedResult as RemoteOpResult.Failure).code)
        assertFalse(blockedResult.message.contains("FTP_PW_LEAK"))
        val ftpAudit = ftpLogger.entries().single()
        assertTrue(ftpAudit.blocked)
        assertEquals("PLAINTEXT_BLOCKED", ftpAudit.errorNote)
        assertFalse(ftpAudit.toString().contains("FTP_PW_LEAK"))

        try {
            FtpClient.parseAndVerifyPasvReply("(10,0,0,2,100,1)", InetAddress.getByName("10.0.0.1"))
            fail("PASV peer mismatch must throw SecurityException")
        } catch (_: SecurityException) {
            // Expected.
        }
        val validPasv = FtpClient.parseAndVerifyPasvReply("(10,0,0,1,100,1)", InetAddress.getByName("10.0.0.1"))
        assertEquals(25601, validPasv.port)

        val oversizedReply = ("220 " + "A".repeat(FtpClient.MAX_REPLY_LINE_CHARS + 10) + "\r\n").byteInputStream()
        try {
            FtpClient.readFtpReply(oversizedReply)
            fail("Oversized FTP reply line must be rejected")
        } catch (_: IOException) {
            // Expected.
        }

        val sftpConfig = SftpClient.buildHardenedSessionConfig(RemoteAuthMode.SSH_KEY)
        assertEquals("yes", sftpConfig[SftpClient.STRICT_HOST_KEY_CHECKING])
        assertEquals("no", sftpConfig["ForwardAgent"])
        assertEquals("yes", sftpConfig["HashKnownHosts"])
        assertEquals("none", sftpConfig["compression.s2c"])
        assertEquals("none", sftpConfig["compression.c2s"])
        assertEquals("publickey", sftpConfig["PreferredAuthentications"])
        val hostKeys = sftpConfig["server_host_key"].orEmpty().split(',')
        assertFalse("weak ssh-rsa must not be offered", "ssh-rsa" in hostKeys)
        assertFalse("weak ssh-dss must not be offered", "ssh-dss" in hostKeys)
        assertFalse("CBC ciphers must not be offered", sftpConfig["cipher.c2s"].orEmpty().contains("cbc"))
        assertFalse("SHA-1 KEX must not be offered", sftpConfig["kex"].orEmpty().contains("sha1"))
        assertFalse("HMAC-SHA1 must not be offered", sftpConfig["mac.c2s"].orEmpty().contains("sha1"))

        val portChange = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = URI("https://dav.example.org/files/"),
            locationHeader = "https://dav.example.org:8443/files/",
            hasAuthorizationHeader = true
        )
        assertTrue(portChange is WebDavRemoteClient.RedirectDecision.Follow)
        assertFalse((portChange as WebDavRemoteClient.RedirectDecision.Follow).sameOrigin)
        assertFalse(portChange.includeAuthorization)

        val blockedRedirectHosts = listOf(
            "https://localhost/dav/",
            "https://127.0.0.1/dav/",
            "https://169.254.169.254/latest/meta-data/",
            "https://0.0.0.0/dav/",
            "https://[::1]/dav/",
            "https://[::]/dav/",
            "https://[fe80::1]/dav/",
            "ftp://cdn.example.org/dav/",
            "file:///etc/passwd"
        )
        for (target in blockedRedirectHosts) {
            val decision = WebDavRemoteClient.resolveRedirectDecision(
                currentUri = URI("https://dav.example.org/files/"),
                locationHeader = target,
                hasAuthorizationHeader = true
            )
            assertTrue("WebDAV redirect must block '$target'", decision is WebDavRemoteClient.RedirectDecision.Blocked)
        }

        try {
            WebDavRemoteClient.parsePropfindXml(
                xml = """<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><d:multistatus xmlns:d="DAV:">&xxe;</d:multistatus>""",
                requestPath = "/"
            )
            fail("PROPFIND XML with DOCTYPE/ENTITY must be rejected")
        } catch (_: IOException) {
            // Expected.
        }

        assertThrowsIllegalArgument("WebDAV Basic username with ':' must be rejected") {
            WebDavRemoteClient.buildBasicAuthHeader("alice:extra", "pw".toCharArray())
        }
        assertThrowsIllegalArgument("WebDAV Basic password with CRLF must be rejected") {
            WebDavRemoteClient.buildBasicAuthHeader("alice", "pw\r\nInjected".toCharArray())
        }
        assertThrowsIllegalArgument("WebDAV Bearer token with whitespace must be rejected") {
            WebDavRemoteClient.buildBearerAuthHeader("tok leaked".toCharArray())
        }
    }

    private class InMemoryRemoteKeyValueStore : RemoteKeyValueStore {
        private val map = LinkedHashMap<String, String>()

        override fun getString(key: String): String? = map[key]

        override fun applyBatch(
            puts: Map<String, String>,
            removes: Set<String>,
            clearAll: Boolean
        ): Boolean {
            if (clearAll) map.clear()
            for (key in removes) map.remove(key)
            map.putAll(puts)
            return true
        }
    }

    private fun assertThrowsIllegalArgument(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private object NoOpSshKeyStorage : SshKeyBlobStorage {
        override fun loadMetadataJson(): String? = null
        override fun saveMetadataJson(json: String) = Unit
        override fun loadEncryptedKey(keyId: String): ByteArray? = null
        override fun saveEncryptedKey(keyId: String, blob: ByteArray) = Unit
        override fun deleteEncryptedKey(keyId: String) = Unit
    }

    private object NoOpSshKeyEncryptor : SshKeyEncryptor {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray = plaintext
        override fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray = blob
    }
}
