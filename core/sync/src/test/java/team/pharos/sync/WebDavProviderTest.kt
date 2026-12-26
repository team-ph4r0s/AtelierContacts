package team.pharos.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HostNotAllowedException
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.network.SyncConsentRequiredException
import team.pharos.sync.providers.DEFAULT_WEBDAV_PRESETS
import team.pharos.sync.providers.WebDavConfig
import team.pharos.sync.providers.WebDavSyncProvider
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Base64

class WebDavProviderTest {

    @Test
    fun mkcolCreatesNestedCollectionAndTreats405AsExisting() = runTest {
        val requests = mutableListOf<HttpRequest>()
        val provider = createProvider(
            config = WebDavConfig(
                baseUrl = "https://cloud.example.org/remote.php/dav/files/alice/",
                folderPath = "PharosSuite/contacts",
                username = "alice",
                password = "secret-password".toCharArray()
            ),
            transport = { req ->
                requests.add(req)
                when (req.url) {
                    "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/" ->
                        HttpResponse(405, emptyMap(), ByteArray(0))
                    "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/contacts/" ->
                        HttpResponse(201, emptyMap(), ByteArray(0))
                    else -> HttpResponse(404, emptyMap(), ByteArray(0))
                }
            }
        )

        val ok = provider.ensureCollection()

        assertTrue(ok)
        assertEquals(2, requests.size)
        assertEquals("MKCOL", requests[0].method)
        assertEquals("WEBDAV", requests[0].providerType)
        assertEquals(
            "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/",
            requests[0].url
        )
        assertEquals("MKCOL", requests[1].method)
        assertEquals(
            "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/contacts/",
            requests[1].url
        )
    }

    @Test
    fun putAndGetRoundTripEncryptedBytes() = runTest {
        val store = LinkedHashMap<String, ByteArray>()
        val requests = mutableListOf<HttpRequest>()
        val provider = createProvider(
            transport = { req ->
                requests.add(req)
                when (req.method) {
                    "PUT" -> {
                        store[req.url] = req.body ?: ByteArray(0)
                        HttpResponse(201, emptyMap(), ByteArray(0))
                    }
                    "GET" -> {
                        val data = store[req.url]
                        if (data != null) {
                            HttpResponse(200, emptyMap(), data)
                        } else {
                            HttpResponse(404, emptyMap(), ByteArray(0))
                        }
                    }
                    else -> HttpResponse(405, emptyMap(), ByteArray(0))
                }
            }
        )

        val payload = byteArrayOf(0x50, 0x48, 0x41, 0x52, 0x30, 0x32, 0x01, 0x02, 0x7F)
        assertTrue(provider.upload("contacts.phvault", payload))

        val downloaded = provider.downloadLatest("contacts.phvault")
        assertNotNull(downloaded)
        assertArrayEquals(payload, downloaded)

        val putRequest = requests.first { it.method == "PUT" }
        assertEquals("application/octet-stream", putRequest.contentType)
        assertEquals("WEBDAV", putRequest.providerType)
    }

    @Test
    fun getReturnsNullOn404() = runTest {
        val provider = createProvider(
            transport = { HttpResponse(404, emptyMap(), ByteArray(0)) }
        )

        assertNull(provider.downloadLatest("missing.phvault"))
    }

    @Test
    fun propfindParsesMultiStatusXmlAndFiltersSelfCollection() = runTest {
        val multiStatusXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:" xmlns:lp1="DAV:">
              <d:response>
                <d:href>/remote.php/dav/files/alice/PharosSuite/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection/></d:resourcetype>
                    <d:displayname>PharosSuite</d:displayname>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/files/alice/PharosSuite/contacts%20backup.phvault</d:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype/>
                    <lp1:getcontentlength>4096</lp1:getcontentlength>
                    <D:getlastmodified>Fri, 25 Dec 2026 21:00:00 GMT</D:getlastmodified>
                    <D:getetag>&quot;etag-123&quot;</D:getetag>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
                <D:propstat>
                  <D:prop>
                    <D:displayname>wrong-404-value</D:displayname>
                  </D:prop>
                  <D:status>HTTP/1.1 404 Not Found</D:status>
                </D:propstat>
              </d:response>
              <d:response>
                <d:href>/remote.php/dav/files/alice/PharosSuite/archive/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection /></d:resourcetype>
                    <d:displayname>Archive &amp; Old</d:displayname>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()

        var capturedRequest: HttpRequest? = null
        val provider = createProvider(
            transport = { req ->
                capturedRequest = req
                HttpResponse(
                    statusCode = 207,
                    headers = mapOf("Content-Type" to listOf("application/xml")),
                    body = multiStatusXml.toByteArray(StandardCharsets.UTF_8)
                )
            }
        )

        val entries = provider.listFiles()

        assertEquals("PROPFIND", capturedRequest?.method)
        assertEquals("1", capturedRequest?.headers?.get("Depth"))
        assertEquals(2, entries.size)

        val fileEntry = entries[0]
        assertEquals("contacts backup.phvault", fileEntry.name)
        assertFalse(fileEntry.isCollection)
        assertEquals(4096L, fileEntry.contentLength)
        assertEquals("Fri, 25 Dec 2026 21:00:00 GMT", fileEntry.lastModified)
        assertEquals("\"etag-123\"", fileEntry.etag)

        val dirEntry = entries[1]
        assertEquals("Archive & Old", dirEntry.name)
        assertTrue(dirEntry.isCollection)
    }

    @Test
    fun propfindRejectsDoctypeAndEntityDeclarations() = runTest {
        val maliciousXml = """
            <?xml version="1.0"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <d:multistatus xmlns:d="DAV:"><d:response><d:href>&xxe;</d:href></d:response></d:multistatus>
        """.trimIndent()
        val provider = createProvider(
            transport = {
                HttpResponse(207, emptyMap(), maliciousXml.toByteArray(StandardCharsets.UTF_8))
            }
        )

        try {
            provider.listFiles()
            fail("Expected IOException for XML DOCTYPE/ENTITY declaration")
        } catch (_: IOException) {
            // Expected.
        }
    }

    @Test
    fun deleteSendsDeleteRequestAndMapsStatus() = runTest {
        val methods = mutableListOf<HttpRequest>()
        val provider = createProvider(
            transport = { req ->
                methods.add(req)
                if (req.url.endsWith("/existing.phvault")) {
                    HttpResponse(204, emptyMap(), ByteArray(0))
                } else {
                    HttpResponse(404, emptyMap(), ByteArray(0))
                }
            }
        )

        assertTrue(provider.deleteFile("existing.phvault"))
        assertFalse(provider.deleteFile("missing.phvault"))
        assertTrue(methods.all { it.method == "DELETE" })
        assertTrue(methods[0].url.endsWith("/PharosSuite/existing.phvault"))
    }

    @Test
    fun malformedRemoteKeysAreRejected() = runTest {
        var transportCalled = false
        val provider = createProvider(
            transport = {
                transportCalled = true
                HttpResponse(200, emptyMap(), ByteArray(0))
            }
        )

        val invalidKeys = listOf(
            "",
            "   ",
            ".",
            "..",
            "../secret.phvault",
            "a..b.phvault",
            "/leading/file.phvault",
            "trailing/",
            "a//b.phvault",
            "a/./b.phvault",
            "a/../b.phvault",
            "sub\\file.phvault",
            "file\nname.phvault",
            "file\rname.phvault",
            "file\u0000.phvault",
            "file name.phvault",
            "sub/file name.phvault",
            "file.phvault?token=1",
            "file.phvault#frag",
            "file:name.phvault",
            "sub%2ffile.phvault",
            "sub%5Cfile.phvault",
            "%2e%2e"
        )

        for (badKey in invalidKeys) {
            try {
                provider.downloadLatest(badKey)
                fail("Expected IllegalArgumentException for download key '$badKey'")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
            try {
                provider.upload(badKey, byteArrayOf(1, 2, 3))
                fail("Expected IllegalArgumentException for upload key '$badKey'")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
            try {
                provider.deleteFile(badKey)
                fail("Expected IllegalArgumentException for delete key '$badKey'")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
        assertFalse(transportCalled)

        try {
            WebDavSyncProvider.validateRemoteKey("sub/file.phvault")
            fail("Expected IllegalArgumentException for single-segment validateRemoteKey on nested path")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun nestedRemoteKeyUsesSegmentUrlsAndNestedMkcolOn409() = runTest {
        val requests = mutableListOf<HttpRequest>()
        var putCount = 0
        val provider = createProvider(
            transport = { req ->
                requests.add(req)
                when (req.method) {
                    "PUT" -> {
                        putCount++
                        if (putCount == 1) {
                            HttpResponse(409, emptyMap(), ByteArray(0))
                        } else {
                            HttpResponse(201, emptyMap(), ByteArray(0))
                        }
                    }
                    "MKCOL" -> HttpResponse(201, emptyMap(), ByteArray(0))
                    "GET" -> HttpResponse(200, emptyMap(), byteArrayOf(9, 8, 7))
                    "DELETE" -> HttpResponse(204, emptyMap(), ByteArray(0))
                    else -> HttpResponse(405, emptyMap(), ByteArray(0))
                }
            }
        )

        val nestedKey = "pharos-sync/pharos-contacts/snapshot.phvault"
        val expectedUrl =
            "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/pharos-sync/pharos-contacts/snapshot.phvault"

        assertTrue(provider.upload(nestedKey, byteArrayOf(1, 2, 3)))
        assertArrayEquals(byteArrayOf(9, 8, 7), provider.downloadLatest(nestedKey))
        assertTrue(provider.deleteFile(nestedKey))

        val mkcolUrls = requests.filter { it.method == "MKCOL" }.map { it.url }
        assertEquals(
            listOf(
                "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/",
                "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/pharos-sync/",
                "https://cloud.example.org/remote.php/dav/files/alice/PharosSuite/pharos-sync/pharos-contacts/"
            ),
            mkcolUrls
        )
        assertEquals(expectedUrl, requests.first { it.method == "PUT" }.url)
        assertEquals(expectedUrl, requests.first { it.method == "GET" }.url)
        assertEquals(expectedUrl, requests.first { it.method == "DELETE" }.url)
        assertTrue(requests.none { it.url.contains("%2F", ignoreCase = true) })
    }

    @Test
    fun basicAuthHeaderMatchesRfc7617AndPasswordHiddenFromToString() = runTest {
        val rawPassword = "s3cr3t-p@ss-тест"
        val config = WebDavConfig(
            baseUrl = "https://cloud.example.org/remote.php/dav/files/alice/",
            folderPath = "PharosSuite",
            username = "alice",
            password = rawPassword.toCharArray()
        )

        assertFalse(config.toString().contains(rawPassword))
        assertTrue(config.toString().contains("[REDACTED]"))

        var authHeader: String? = null
        val provider = createProvider(
            config = config,
            transport = { req ->
                authHeader = req.headers["Authorization"]
                HttpResponse(404, emptyMap(), ByteArray(0))
            }
        )

        provider.downloadLatest("contacts.phvault")

        val expectedToken = Base64.getEncoder()
            .encodeToString("alice:$rawPassword".toByteArray(StandardCharsets.UTF_8))
        assertEquals("Basic $expectedToken", authHeader)
    }

    @Test
    fun defaultPresetsContainExpectedProviders() {
        val ids = DEFAULT_WEBDAV_PRESETS.map { it.id }.toSet()
        assertTrue(ids.containsAll(setOf("nextcloud", "owncloud", "yandex_webdav", "koofr", "hetzner", "custom")))

        val yandex = DEFAULT_WEBDAV_PRESETS.first { it.id == "yandex_webdav" }
        assertEquals("https://webdav.yandex.ru/", yandex.baseUrl)

        val koofr = DEFAULT_WEBDAV_PRESETS.first { it.id == "koofr" }
        assertEquals("https://app.koofr.net/dav/Koofr/", koofr.baseUrl)

        assertTrue(DEFAULT_WEBDAV_PRESETS.all { it.baseUrl.startsWith("https://") })
        assertTrue(DEFAULT_WEBDAV_PRESETS.all { it.suggestedFolder == "PharosSuite" })
    }

    @Test
    fun plaintextPublicHttpIsRejectedByAllowlist() = runTest {
        val allowlist = HostAllowlist(allowInsecureLocalLan = true)
        val logger = NetworkAuditLogger()
        val client = PharosHttpClient(
            allowlist = allowlist,
            auditLogger = logger,
            consentProvider = { true },
            transport = { HttpResponse(200, emptyMap(), ByteArray(0)) }
        )

        val publicHttpProvider = WebDavSyncProvider(
            config = WebDavConfig(
                baseUrl = "http://dav.public.example/webdav/",
                username = "alice",
                password = "pw".toCharArray(),
                allowInsecureLocalLan = true
            ),
            allowlist = allowlist,
            httpClient = client
        )

        assertFalse(allowlist.customWebDavHosts().contains("dav.public.example"))

        try {
            publicHttpProvider.downloadLatest("contacts.phvault")
            fail("Expected HostNotAllowedException for plaintext public HTTP WebDAV")
        } catch (_: HostNotAllowedException) {
            // Expected.
        }
        assertTrue(logger.entries().last().blocked)

        val strictAllowlist = HostAllowlist(allowInsecureLocalLan = false)
        val strictLanProvider = WebDavSyncProvider(
            config = WebDavConfig(
                baseUrl = "http://192.168.1.42/dav/",
                username = "alice",
                password = "pw".toCharArray(),
                allowInsecureLocalLan = true
            ),
            allowlist = strictAllowlist,
            httpClient = PharosHttpClient(
                allowlist = strictAllowlist,
                consentProvider = { true },
                transport = { HttpResponse(200, emptyMap(), ByteArray(0)) }
            )
        )
        try {
            strictLanProvider.downloadLatest("contacts.phvault")
            fail("Expected HostNotAllowedException when HostAllowlist forbids insecure LAN HTTP")
        } catch (_: HostNotAllowedException) {
            // Expected.
        }

        val lanAllowlist = HostAllowlist(allowInsecureLocalLan = true)
        val optedInLanProvider = WebDavSyncProvider(
            config = WebDavConfig(
                baseUrl = "http://192.168.1.42:8080/dav/",
                username = "alice",
                password = "pw".toCharArray(),
                allowInsecureLocalLan = true
            ),
            allowlist = lanAllowlist,
            httpClient = PharosHttpClient(
                allowlist = lanAllowlist,
                consentProvider = { true },
                transport = { HttpResponse(200, emptyMap(), byteArrayOf(7, 8, 9)) }
            )
        )
        assertArrayEquals(byteArrayOf(7, 8, 9), optedInLanProvider.downloadLatest("lan.phvault"))
    }

    @Test
    fun testConnectionHandlesSuccess404AndAuthFailure() = runTest {
        var nextStatus = 207
        val depths = mutableListOf<String?>()
        val provider = createProvider(
            transport = { req ->
                depths.add(req.headers["Depth"])
                HttpResponse(nextStatus, emptyMap(), ByteArray(0))
            }
        )

        assertEquals(Result.success(true), provider.testConnection())

        nextStatus = 404
        assertEquals(Result.success(false), provider.testConnection())

        nextStatus = 401
        assertTrue(provider.testConnection().isFailure)
        assertEquals(listOf("0", "0", "0"), depths)
    }

    @Test
    fun uploadRetriesAfterMkcolWhenServerReturns409() = runTest {
        val methods = mutableListOf<String>()
        var putCount = 0
        val provider = createProvider(
            transport = { req ->
                methods.add(req.method)
                when (req.method) {
                    "PUT" -> {
                        putCount++
                        if (putCount == 1) {
                            HttpResponse(409, emptyMap(), ByteArray(0))
                        } else {
                            HttpResponse(201, emptyMap(), ByteArray(0))
                        }
                    }
                    "MKCOL" -> HttpResponse(201, emptyMap(), ByteArray(0))
                    else -> HttpResponse(405, emptyMap(), ByteArray(0))
                }
            }
        )

        assertTrue(provider.upload("contacts.phvault", byteArrayOf(1, 2, 3)))
        assertEquals(listOf("PUT", "MKCOL", "PUT"), methods)
    }

    @Test
    fun consentDisabledBlocksWebDavRequests() = runTest {
        val allowlist = HostAllowlist()
        val provider = WebDavSyncProvider(
            config = WebDavConfig(
                baseUrl = "https://cloud.example.org/remote.php/dav/files/alice/",
                username = "alice",
                password = "pw".toCharArray()
            ),
            allowlist = allowlist,
            httpClient = PharosHttpClient(
                allowlist = allowlist,
                consentProvider = { false },
                transport = { HttpResponse(200, emptyMap(), ByteArray(0)) }
            )
        )

        try {
            provider.downloadLatest("contacts.phvault")
            fail("Expected SyncConsentRequiredException")
        } catch (_: SyncConsentRequiredException) {
            // Expected.
        }
    }

    private fun createProvider(
        config: WebDavConfig = WebDavConfig(
            baseUrl = "https://cloud.example.org/remote.php/dav/files/alice/",
            folderPath = "PharosSuite",
            username = "alice",
            password = "secret-password".toCharArray()
        ),
        transport: (HttpRequest) -> HttpResponse
    ): WebDavSyncProvider {
        val allowlist = HostAllowlist(allowInsecureLocalLan = config.allowInsecureLocalLan)
        val client = PharosHttpClient(
            allowlist = allowlist,
            auditLogger = NetworkAuditLogger(),
            consentProvider = { true },
            transport = transport
        )
        return WebDavSyncProvider(
            config = config,
            allowlist = allowlist,
            httpClient = client
        )
    }
}
