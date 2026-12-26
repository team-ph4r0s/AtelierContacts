package team.pharos.files.remote

import com.hierynomus.security.bc.BCSecurityProvider
import java.security.Security
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.network.NetworkAuditLogger

class SmbClientTest {

    @Test
    fun normalizeToSmbPathMapsRootAndNestedPosixPaths() {
        assertEquals("", SmbClient.normalizeToSmbPath(""))
        assertEquals("", SmbClient.normalizeToSmbPath("/"))
        assertEquals("", SmbClient.normalizeToSmbPath("///"))
        assertEquals("", SmbClient.normalizeToSmbPath("."))
        assertEquals("", SmbClient.normalizeToSmbPath("/././"))
        assertEquals("docs", SmbClient.normalizeToSmbPath("/docs"))
        assertEquals("docs\\sub\\report.pdf", SmbClient.normalizeToSmbPath("/docs/sub/report.pdf"))
        assertEquals("docs\\file.txt", SmbClient.normalizeToSmbPath("docs/file.txt"))
        assertEquals("a\\b", SmbClient.normalizeToSmbPath("///a/./b/."))
        assertEquals("My Files\\report..v2.pdf", SmbClient.normalizeToSmbPath("/My Files/report..v2.pdf"))
    }

    @Test
    fun normalizeToSmbPathRejectsTraversalBackslashesControlCharsAndIllegalChars() {
        val invalidPaths = listOf(
            "..",
            "/..",
            "/a/../b",
            "a/..",
            "../etc/passwd",
            "/%2e%2e",
            "/a/%2e%2e/b",
            "/a/.%2e/b",
            "/a/%2e./b",
            "a\\b",
            "/dir\\file",
            "/a\u0000b",
            "/a\nb",
            "/a\rb",
            "/a\tb",
            "/a\u007Fb",
            "/a:b",
            "/dir/file:stream",
            "/a*b",
            "/a?b",
            "/a\"b",
            "/a<b",
            "/a>b",
            "/a|b"
        )
        for (path in invalidPaths) {
            assertThrowsIllegalArgument { SmbClient.normalizeToSmbPath(path) }
        }
    }

    @Test
    fun validateSmbShareNameAcceptsValidNames() {
        assertEquals("Public", SmbClient.validateSmbShareName("Public"))
        assertEquals("share_1", SmbClient.validateSmbShareName("share_1"))
        assertEquals("My-Share 2026", SmbClient.validateSmbShareName("My-Share 2026"))
        assertEquals("data.v1", SmbClient.validateSmbShareName("data.v1"))
        val maxLenName = "s".repeat(MAX_SHARE_NAME_LENGTH)
        assertEquals(maxLenName, SmbClient.validateSmbShareName(maxLenName))
    }

    @Test
    fun validateSmbShareNameRejectsBlankSeparatorsTraversalAndControlChars() {
        val invalidNames = listOf(
            "",
            "   ",
            ".",
            "..",
            "share..backup",
            "a/b",
            "a\\b",
            "/share",
            "share\\",
            "sh\u0000are",
            "sh\nare",
            "sh\rare",
            "sh\tare",
            "sh\u007Fare",
            "s".repeat(MAX_SHARE_NAME_LENGTH + 1)
        )
        for (name in invalidNames) {
            assertThrowsIllegalArgument { SmbClient.validateSmbShareName(name) }
        }
    }

    @Test
    fun buildSmbConfigEnforcesSigningEncryptionAndExplicitTimeouts() {
        val encryptedConfig = SmbClient.buildSmbConfig(requireEncryption = true)
        assertTrue(encryptedConfig.isSigningRequired)
        assertTrue(encryptedConfig.isEncryptData)
        assertEquals(RemotePathSanitizer.DEFAULT_CONNECT_TIMEOUT_MS, encryptedConfig.soTimeout)
        assertEquals(RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS.toLong(), encryptedConfig.readTimeout)
        assertEquals(RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS.toLong(), encryptedConfig.writeTimeout)
        assertEquals(RemotePathSanitizer.DEFAULT_READ_TIMEOUT_MS.toLong(), encryptedConfig.transactTimeout)
        assertTrue(encryptedConfig.securityProvider is BCSecurityProvider)

        val unencryptedConfig = SmbClient.buildSmbConfig(requireEncryption = false)
        assertTrue(unencryptedConfig.isSigningRequired)
        assertFalse(unencryptedConfig.isEncryptData)
    }

    @Test
    fun buildSmbConfigDoesNotMutateGlobalSecurityProviders() {
        val bcBefore = Security.getProvider("BC")
        val providersBefore = Security.getProviders().map { it.name }

        val config = SmbClient.buildSmbConfig(requireEncryption = true)
        assertTrue(config.securityProvider is BCSecurityProvider)

        val logger = NetworkAuditLogger()
        val client = SmbClient(
            profile = testProfile(),
            secret = RemoteSecret(password = "test-pass".toCharArray()),
            auditAdapter = RemoteAuditAdapter(logger, clock = { 100L })
        )
        client.close()

        val bcAfter = Security.getProvider("BC")
        val providersAfter = Security.getProviders().map { it.name }
        assertEquals(bcBefore?.name, bcAfter?.name)
        assertEquals(providersBefore, providersAfter)
        if (bcBefore == null) {
            assertNull(bcAfter)
        }
    }

    @Test
    fun invalidProtocolAndAuthModesFailClosedAndAuditRootPathOnly() {
        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 200L })

        val wrongProtocolClient = SmbClient(
            profile = testProfile(protocol = RemoteProtocol.SFTP),
            secret = null,
            auditAdapter = adapter
        )
        val wrongProtocolResult = wrongProtocolClient.list("/private/tax_2026.pdf")
        assertTrue(wrongProtocolResult is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.UNSUPPORTED, (wrongProtocolResult as RemoteOpResult.Failure).code)

        val missingPasswordClient = SmbClient(
            profile = testProfile(authMode = RemoteAuthMode.PASSWORD),
            secret = null,
            auditAdapter = adapter
        )
        val missingPasswordResult = missingPasswordClient.stat("/private/secret.docx")
        assertTrue(missingPasswordResult is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.AUTH_FAILED, (missingPasswordResult as RemoteOpResult.Failure).code)

        val unsupportedAuthClient = SmbClient(
            profile = testProfile(authMode = RemoteAuthMode.BEARER_TOKEN),
            secret = RemoteSecret(token = "secret-token".toCharArray()),
            auditAdapter = adapter
        )
        val unsupportedAuthResult = unsupportedAuthClient.mkdir("/private/folder")
        assertTrue(unsupportedAuthResult is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.UNSUPPORTED, (unsupportedAuthResult as RemoteOpResult.Failure).code)

        val entries = logger.entries()
        assertEquals(3, entries.size)
        for (entry in entries) {
            assertEquals("/", entry.sanitizedPath)
            assertEquals("SMB", entry.providerType)
            val serialized = entry.toString()
            assertFalse(serialized.contains("tax_2026"))
            assertFalse(serialized.contains("secret.docx"))
            assertFalse(serialized.contains("secret-token"))
            assertFalse(serialized.contains("private"))
        }
    }

    @Test
    fun invalidPathAndShareNameFailBeforeNetworkConnect() {
        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 300L })

        val badPathClient = SmbClient(
            profile = testProfile(authMode = RemoteAuthMode.GUEST),
            secret = null,
            auditAdapter = adapter
        )
        val traversalResult = badPathClient.list("/docs/../secret")
        assertTrue(traversalResult is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.INVALID_PATH, (traversalResult as RemoteOpResult.Failure).code)

        val rootDeleteResult = badPathClient.delete("/", isDirectory = true)
        assertTrue(rootDeleteResult is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.INVALID_PATH, (rootDeleteResult as RemoteOpResult.Failure).code)

        val badShareClient = SmbClient(
            profile = testProfile(shareName = "../admin$", authMode = RemoteAuthMode.GUEST),
            secret = null,
            auditAdapter = adapter
        )
        val badShareResult = badShareClient.testConnection()
        assertTrue(badShareResult is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.INVALID_PATH, (badShareResult as RemoteOpResult.Failure).code)

        for (entry in logger.entries()) {
            assertEquals("/", entry.sanitizedPath)
        }
    }

    private fun testProfile(
        protocol: RemoteProtocol = RemoteProtocol.SMB,
        shareName: String = "Documents",
        authMode: RemoteAuthMode = RemoteAuthMode.PASSWORD
    ): RemoteProfile = RemoteProfile(
        id = "smb-test-1",
        label = "Test SMB",
        protocol = protocol,
        host = "nas.example.com",
        port = RemoteProtocol.SMB.defaultPort,
        username = "alice",
        authMode = authMode,
        shareName = shareName,
        requireSmbEncryption = true
    )

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
