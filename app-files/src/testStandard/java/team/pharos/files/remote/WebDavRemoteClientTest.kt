package team.pharos.files.remote

import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.network.NetworkAuditLogger

class WebDavRemoteClientTest {

    @Test
    fun parsePropfindXmlParsesFilesDirsCyrillicAndSkipsSelf() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/remote.php/dav/files/alice/docs/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection/></d:resourcetype>
                    <d:displayname>docs</d:displayname>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/files/alice/docs/%D0%BE%D1%82%D1%87%D0%B5%D1%82%202026+v1.pdf</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype/>
                    <d:getcontentlength>4096</d:getcontentlength>
                    <d:getlastmodified>Fri, 25 Dec 2026 21:00:00 GMT</d:getlastmodified>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
                <d:propstat>
                  <d:prop>
                    <d:displayname>ignored-404-name</d:displayname>
                  </d:prop>
                  <d:status>HTTP/1.1 404 Not Found</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/files/alice/docs/%D0%90%D1%80%D1%85%D0%B8%D0%B2/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection/></d:resourcetype>
                    <d:displayname>Архив</d:displayname>
                    <d:getcontentlength>99999</d:getcontentlength>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val entries = WebDavRemoteClient.parsePropfindXml(
            xml = xml,
            requestPath = "/remote.php/dav/files/alice/docs",
            basePath = "/remote.php/dav/files/alice",
            skipSelf = true
        )

        assertEquals(2, entries.size)

        val file = entries[0]
        assertEquals("отчет 2026+v1.pdf", file.name)
        assertEquals("/docs/отчет 2026+v1.pdf", file.path)
        assertFalse(file.isDirectory)
        assertEquals(4096L, file.sizeBytes)
        assertTrue(file.modifiedAtMillis > 0L)

        val dir = entries[1]
        assertEquals("Архив", dir.name)
        assertEquals("/docs/Архив", dir.path)
        assertTrue(dir.isDirectory)
        assertEquals(0L, dir.sizeBytes)
    }

    @Test
    fun parsePropfindXmlIncludesSelfWhenSkipSelfIsFalse() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/report.txt</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype/>
                    <d:displayname>report.txt</d:displayname>
                    <d:getcontentlength>128</d:getcontentlength>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val entries = WebDavRemoteClient.parsePropfindXml(
            xml = xml,
            requestPath = "/dav/report.txt",
            basePath = "/dav",
            skipSelf = false
        )

        assertEquals(1, entries.size)
        assertEquals("report.txt", entries[0].name)
        assertEquals("/report.txt", entries[0].path)
        assertEquals(128L, entries[0].sizeBytes)
    }

    @Test
    fun parsePropfindXmlRejectsXxeAndDoctypePayloads() {
        val xxePayload = """
            <?xml version="1.0" encoding="utf-8"?>
            <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/&xxe;</d:href>
                <d:propstat>
                  <d:prop><d:resourcetype/></d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        try {
            WebDavRemoteClient.parsePropfindXml(xxePayload, "/dav")
            fail("Expected IOException for XXE DOCTYPE/ENTITY payload")
        } catch (_: IOException) {
            // Expected.
        }
    }

    @Test
    fun parsePropfindXmlRejectsOversizedPayload() {
        val oversized = ByteArray((WebDavRemoteClient.MAX_PROPFIND_BYTES + 1L).toInt()) { ' '.code.toByte() }
        try {
            WebDavRemoteClient.parsePropfindXml(oversized, "/")
            fail("Expected RemoteSizeLimitExceededException for oversized PROPFIND payload")
        } catch (_: RemoteSizeLimitExceededException) {
            // Expected.
        }
    }

    @Test
    fun parsePropfindXmlSkipsTraversalHrefs() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/../../etc/passwd</d:href>
                <d:propstat>
                  <d:prop><d:resourcetype/></d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/safe.txt</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype/>
                    <d:displayname>safe.txt</d:displayname>
                    <d:getcontentlength>10</d:getcontentlength>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        val entries = WebDavRemoteClient.parsePropfindXml(xml, "/dav")
        assertEquals(1, entries.size)
        assertEquals("safe.txt", entries[0].name)
    }

    @Test
    fun redirectDecisionPreservesAuthOnSameOriginAndStripsOrBlocksOtherwise() {
        val origin = URI("https://dav.example.com:443/files/a.bin")

        val sameOriginRelative = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = origin,
            locationHeader = "/files/b.bin",
            hasAuthorizationHeader = true
        )
        assertTrue(sameOriginRelative is WebDavRemoteClient.RedirectDecision.Follow)
        sameOriginRelative as WebDavRemoteClient.RedirectDecision.Follow
        assertTrue(sameOriginRelative.sameOrigin)
        assertTrue(sameOriginRelative.includeAuthorization)
        assertEquals("https://dav.example.com:443/files/b.bin", sameOriginRelative.targetUri.toString())

        val sameOriginDefaultPort = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = origin,
            locationHeader = "https://DAV.EXAMPLE.COM/files/c.bin",
            hasAuthorizationHeader = true
        )
        assertTrue(sameOriginDefaultPort is WebDavRemoteClient.RedirectDecision.Follow)
        sameOriginDefaultPort as WebDavRemoteClient.RedirectDecision.Follow
        assertTrue(sameOriginDefaultPort.includeAuthorization)

        val crossHost = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = origin,
            locationHeader = "https://cdn.other.example/files/a.bin",
            hasAuthorizationHeader = true
        )
        assertTrue(crossHost is WebDavRemoteClient.RedirectDecision.Follow)
        crossHost as WebDavRemoteClient.RedirectDecision.Follow
        assertFalse(crossHost.sameOrigin)
        assertFalse(crossHost.includeAuthorization)

        val crossPort = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = origin,
            locationHeader = "https://dav.example.com:8443/files/a.bin",
            hasAuthorizationHeader = true
        )
        assertTrue(crossPort is WebDavRemoteClient.RedirectDecision.Follow)
        crossPort as WebDavRemoteClient.RedirectDecision.Follow
        assertFalse(crossPort.sameOrigin)
        assertFalse(crossPort.includeAuthorization)

        val downgrade = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = origin,
            locationHeader = "http://dav.example.com/files/a.bin",
            hasAuthorizationHeader = true
        )
        assertTrue(downgrade is WebDavRemoteClient.RedirectDecision.Blocked)
        downgrade as WebDavRemoteClient.RedirectDecision.Blocked
        assertEquals(RemoteErrorCode.PLAINTEXT_BLOCKED, downgrade.errorCode)

        val fileScheme = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = origin,
            locationHeader = "file:///etc/passwd",
            hasAuthorizationHeader = true
        )
        assertTrue(fileScheme is WebDavRemoteClient.RedirectDecision.Blocked)

        val userInfoRedirect = WebDavRemoteClient.resolveRedirectDecision(
            currentUri = origin,
            locationHeader = "https://attacker:pw@dav.example.com/files/a.bin",
            hasAuthorizationHeader = true
        )
        assertTrue(userInfoRedirect is WebDavRemoteClient.RedirectDecision.Blocked)
    }

    @Test
    fun pathEncodingPreservesSlashesEncodesUtf8AndRejectsTraversal() {
        assertEquals("/", WebDavRemoteClient.encodePath("/"))
        assertEquals(
            "/%D0%B4%D0%BE%D0%BA%D1%83%D0%BC%D0%B5%D0%BD%D1%82%D1%8B/%D0%BE%D1%82%D1%87%D0%B5%D1%82%202026%231.pdf",
            WebDavRemoteClient.encodePath("/документы/отчет 2026#1.pdf")
        )
        assertEquals(
            "/a/b/c%3Ftoken%3D1",
            WebDavRemoteClient.encodePath("/a//b/c?token=1")
        )
        assertEquals(
            "https://dav.example.com/remote.php/dav/files/alice/",
            WebDavRemoteClient.buildHttpsUrl(
                host = "dav.example.com",
                port = 443,
                encodedPath = "/remote.php/dav/files/alice",
                trailingSlash = true
            )
        )
        assertEquals(
            "https://dav.example.com:8443/docs/file.txt",
            WebDavRemoteClient.buildHttpsUrl(
                host = "dav.example.com",
                port = 8443,
                encodedPath = "/docs/file.txt",
                trailingSlash = false
            )
        )

        val traversalPaths = listOf(
            "/../secret",
            "/a/../b",
            "/a/%2e%2e/b",
            "/a/.%2e/b",
            "/a\\b",
            "/a\nb"
        )
        for (path in traversalPaths) {
            try {
                WebDavRemoteClient.encodePath(path)
                fail("Expected IllegalArgumentException for traversal path '$path'")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    @Test
    fun authorizationHeadersSupportBasicBearerAndGuest() {
        val basic = WebDavRemoteClient.buildAuthorizationHeader(
            authMode = RemoteAuthMode.PASSWORD,
            username = "alice",
            secret = RemoteSecret(password = "p@ss-тест".toCharArray())
        )
        assertNotNull(basic)
        val expectedBasic = "Basic " + Base64.getEncoder()
            .encodeToString("alice:p@ss-тест".toByteArray(StandardCharsets.UTF_8))
        assertEquals(expectedBasic, basic)

        val bearer = WebDavRemoteClient.buildAuthorizationHeader(
            authMode = RemoteAuthMode.BEARER_TOKEN,
            username = "",
            secret = RemoteSecret(token = "tok_abc123".toCharArray())
        )
        assertEquals("Bearer tok_abc123", bearer)

        val guest = WebDavRemoteClient.buildAuthorizationHeader(
            authMode = RemoteAuthMode.GUEST,
            username = "",
            secret = null
        )
        assertNull(guest)
    }

    @Test
    fun unsupportedProtocolIsBlockedAndAuditedWithRootPath() {
        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 1000L })
        val profile = RemoteProfile(
            id = "p1",
            label = "Invalid",
            protocol = RemoteProtocol.FTP,
            host = "dav.example.com",
            port = 21,
            allowPlaintextFtp = true,
            authMode = RemoteAuthMode.GUEST
        )
        val client = WebDavRemoteClient(profile, null, adapter)

        val result = client.list("/secret/private.txt")
        assertTrue(result is RemoteOpResult.Failure)
        assertEquals(RemoteErrorCode.UNSUPPORTED, (result as RemoteOpResult.Failure).code)

        val entry = logger.entries().single()
        assertEquals("/", entry.sanitizedPath)
        assertTrue(entry.blocked)
        assertFalse(entry.toString().contains("secret"))
        assertFalse(entry.toString().contains("private.txt"))
    }
}
