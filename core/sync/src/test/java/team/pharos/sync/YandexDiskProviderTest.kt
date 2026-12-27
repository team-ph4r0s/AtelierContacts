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
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.providers.YandexDiskAuthException
import team.pharos.sync.providers.YandexDiskSyncProvider
import java.nio.charset.StandardCharsets

class YandexDiskProviderTest {

    private fun buildClient(
        logger: NetworkAuditLogger = NetworkAuditLogger(),
        handler: (HttpRequest) -> HttpResponse
    ): PharosHttpClient = PharosHttpClient(
        allowlist = HostAllowlist(),
        auditLogger = logger,
        consentProvider = { true },
        transport = handler
    )

    @Test
    fun webDavEndpointConstantMatchesOfficialYandexHost() {
        assertEquals("https://webdav.yandex.ru", YandexDiskSyncProvider.YANDEX_WEBDAV_ENDPOINT)
        assertTrue(
            HostAllowlist().isAllowed(
                YandexDiskSyncProvider.YANDEX_WEBDAV_ENDPOINT,
                providerType = YandexDiskSyncProvider.PROVIDER_TYPE
            )
        )
    }

    @Test
    fun appSandboxPrefixEnforcedOnAllOperationsAndNeverUsesDiskPrefix() = runTest {
        val requests = mutableListOf<HttpRequest>()
        val provider = YandexDiskSyncProvider(
            httpClient = buildClient { req ->
                requests.add(req)
                when {
                    req.method == "GET" && req.url.endsWith("?path=app%3A%2F") -> HttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """{"_embedded":{"items":[]}}""".toByteArray(StandardCharsets.UTF_8)
                    )
                    req.method == "GET" && req.url.contains("/upload?") -> HttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """{"href":"https://uploader1.disk.yandex.net/upload-target/abc","method":"PUT"}"""
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                    req.method == "PUT" -> HttpResponse(201, emptyMap(), ByteArray(0))
                    req.method == "GET" && req.url.contains("/download?") -> HttpResponse(
                        statusCode = 404,
                        headers = emptyMap(),
                        body = ByteArray(0)
                    )
                    req.method == "DELETE" -> HttpResponse(204, emptyMap(), ByteArray(0))
                    else -> HttpResponse(500, emptyMap(), ByteArray(0))
                }
            },
            accessTokenProvider = { "oauth-test-token" }
        )

        provider.listResources()
        provider.upload("vault/snapshot.phvault", byteArrayOf(1, 2, 3))
        provider.downloadLatest("vault/snapshot.phvault")
        provider.delete("vault/snapshot.phvault")

        val apiRequests = requests.filter { it.url.startsWith("https://cloud-api.yandex.net/") }
        assertEquals(4, apiRequests.size)
        for (req in apiRequests) {
            assertTrue("Expected app%3A%2F prefix in ${req.url}", req.url.contains("path=app%3A%2F"))
            assertFalse("Must never contain disk:/ in ${req.url}", req.url.contains("disk:/", ignoreCase = true))
            assertFalse("Must never contain disk%3A in ${req.url}", req.url.contains("disk%3A", ignoreCase = true))
            assertEquals("YANDEX_DISK", req.providerType)
            assertEquals("OAuth oauth-test-token", req.headers["Authorization"])
        }
    }

    @Test
    fun twoStepUploadAndDownloadRoundTripAndTokenNeverSentToTransferHost() = runTest {
        val requests = mutableListOf<HttpRequest>()
        val logger = NetworkAuditLogger()
        val storedObjects = mutableMapOf<String, ByteArray>()
        val secretToken = "super-secret-yandex-oauth-token"
        val uploadHref = "https://uploader42g.disk.yandex.net/upload-target/op-1?sig=up-secret"
        val downloadHref = "https://downloader.disk.yandex.net/rdisk/file-1?sig=dl-secret"
        val payload = "PHAR02-opaque-ciphertext-bytes".toByteArray(StandardCharsets.UTF_8)

        val provider = YandexDiskSyncProvider(
            httpClient = buildClient(logger) { req ->
                requests.add(req)
                when {
                    req.method == "GET" &&
                        req.url == "https://cloud-api.yandex.net/v1/disk/resources/upload?path=app%3A%2Fpharos-sync%2Fcontacts%2Fsnapshot.phvault&overwrite=true" ->
                        HttpResponse(
                            statusCode = 200,
                            headers = emptyMap(),
                            body = """{"href":"$uploadHref","method":"PUT","templated":false}"""
                                .toByteArray(StandardCharsets.UTF_8)
                        )
                    req.method == "PUT" && req.url == uploadHref -> {
                        storedObjects["pharos-sync/contacts/snapshot.phvault"] = req.body ?: ByteArray(0)
                        HttpResponse(statusCode = 201, headers = emptyMap(), body = ByteArray(0))
                    }
                    req.method == "GET" &&
                        req.url == "https://cloud-api.yandex.net/v1/disk/resources/download?path=app%3A%2Fpharos-sync%2Fcontacts%2Fsnapshot.phvault" ->
                        HttpResponse(
                            statusCode = 200,
                            headers = emptyMap(),
                            body = """{"href":"$downloadHref","method":"GET","templated":false}"""
                                .toByteArray(StandardCharsets.UTF_8)
                        )
                    req.method == "GET" && req.url == downloadHref ->
                        HttpResponse(
                            statusCode = 200,
                            headers = emptyMap(),
                            body = storedObjects["pharos-sync/contacts/snapshot.phvault"] ?: ByteArray(0)
                        )
                    else -> HttpResponse(statusCode = 500, headers = emptyMap(), body = ByteArray(0))
                }
            },
            accessTokenProvider = { secretToken }
        )

        val uploaded = provider.upload("pharos-sync/contacts/snapshot.phvault", payload)
        assertTrue(uploaded)

        val downloaded = provider.downloadLatest("pharos-sync/contacts/snapshot.phvault")
        assertNotNull(downloaded)
        assertArrayEquals(payload, downloaded)

        assertEquals(4, requests.size)
        // Step 2 transfer requests must NOT carry the OAuth token.
        assertNull(requests[1].headers["Authorization"])
        assertEquals("application/octet-stream", requests[1].contentType)
        assertNull(requests[3].headers["Authorization"])

        val auditDump = logger.entries().joinToString("\n")
        assertFalse(auditDump.contains(secretToken))
        assertFalse(auditDump.contains("up-secret"))
        assertFalse(auditDump.contains("dl-secret"))
    }

    @Test
    fun downloadReturnsNullOn404MetadataOrTransfer() = runTest {
        var step = 0
        val provider = YandexDiskSyncProvider(
            httpClient = buildClient { req ->
                step++
                when (step) {
                    1 -> HttpResponse(statusCode = 404, headers = emptyMap(), body = ByteArray(0))
                    2 -> HttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """{"href":"https://downloader.disk.yandex.net/missing"}"""
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                    3 -> HttpResponse(statusCode = 404, headers = emptyMap(), body = ByteArray(0))
                    else -> HttpResponse(statusCode = 500, headers = emptyMap(), body = ByteArray(0))
                }
            },
            accessTokenProvider = { "oauth-token" }
        )

        assertNull(provider.downloadLatest("missing.phvault"))
        assertNull(provider.downloadLatest("vanished-after-href.phvault"))
    }

    @Test
    fun listResourcesParsesEmbeddedItemsWithoutOrgJson() = runTest {
        val json = """
            {
              "name": "Pharos",
              "path": "app:/",
              "type": "dir",
              "_embedded": {
                "limit": 20,
                "items": [
                  {
                    "name": "snapshot.phvault",
                    "path": "app:/snapshot.phvault",
                    "type": "file",
                    "size": 4096,
                    "modified": "2026-12-25T20:00:00+00:00"
                  },
                  {
                    "name": "contacts \"main\"",
                    "path": "app:/contacts",
                    "type": "dir",
                    "modified": null
                  }
                ]
              }
            }
        """.trimIndent()

        val provider = YandexDiskSyncProvider(
            httpClient = buildClient {
                HttpResponse(200, emptyMap(), json.toByteArray(StandardCharsets.UTF_8))
            },
            accessTokenProvider = { "oauth-token" }
        )

        val items = provider.listResources()
        assertEquals(2, items.size)
        assertEquals("snapshot.phvault", items[0].name)
        assertEquals("app:/snapshot.phvault", items[0].path)
        assertEquals("file", items[0].type)
        assertEquals(4096L, items[0].size)
        assertEquals("2026-12-25T20:00:00+00:00", items[0].modified)
        assertEquals("contacts \"main\"", items[1].name)
        assertEquals("dir", items[1].type)
        assertEquals(0L, items[1].size)
        assertNull(items[1].modified)
    }

    @Test
    fun deleteUsesPermanentlyTrueAndHandles204And404() = runTest {
        val requests = mutableListOf<HttpRequest>()
        var nextStatus = 204
        val provider = YandexDiskSyncProvider(
            httpClient = buildClient { req ->
                requests.add(req)
                HttpResponse(nextStatus, emptyMap(), ByteArray(0))
            },
            accessTokenProvider = { "oauth-token" }
        )

        assertTrue(provider.delete("old/snapshot.phvault"))
        assertEquals("DELETE", requests.single().method)
        assertEquals(
            "https://cloud-api.yandex.net/v1/disk/resources?path=app%3A%2Fold%2Fsnapshot.phvault&permanently=true",
            requests.single().url
        )

        nextStatus = 404
        assertFalse(provider.delete("missing.phvault"))
    }

    @Test
    fun malformedRemoteKeysAreRejectedBeforeAnyNetworkCall() = runTest {
        var called = false
        val provider = YandexDiskSyncProvider(
            httpClient = buildClient {
                called = true
                HttpResponse(200, emptyMap(), ByteArray(0))
            },
            accessTokenProvider = { "oauth-token" }
        )

        val invalidKeys = listOf(
            "",
            "/leading-slash.bin",
            "trailing-slash/",
            "dir//double-slash.bin",
            "../escape.bin",
            "dir/../escape.bin",
            "a..b.bin",
            "./dot-segment.bin",
            "dir\\backslash.bin",
            "disk:/root-access.bin",
            "app:/double-prefix.bin",
            "bad\nkey.bin",
            "bad\u0000key.bin",
            "bad?query=1",
            "bad#frag",
            " leading-space.bin"
        )

        for (badKey in invalidKeys) {
            try {
                provider.upload(badKey, byteArrayOf(1))
                fail("Expected IllegalArgumentException for upload('$badKey')")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
            try {
                provider.downloadLatest(badKey)
                fail("Expected IllegalArgumentException for downloadLatest('$badKey')")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
            try {
                provider.delete(badKey)
                fail("Expected IllegalArgumentException for delete('$badKey')")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }

        assertFalse(called)
    }

    @Test
    fun unauthorizedAndForbiddenResponsesThrowSafeAuthException() = runTest {
        val secretToken = "very-sensitive-token-value"
        for (status in listOf(401, 403)) {
            val provider = YandexDiskSyncProvider(
                httpClient = buildClient {
                    HttpResponse(
                        statusCode = status,
                        headers = emptyMap(),
                        body = """{"error":"Unauthorized","description":"secret-server-detail"}"""
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                },
                accessTokenProvider = { secretToken }
            )

            listOf<suspend () -> Unit>(
                { provider.listResources() },
                { provider.downloadLatest("snapshot.phvault") },
                { provider.upload("snapshot.phvault", byteArrayOf(1, 2)) },
                { provider.delete("snapshot.phvault") }
            ).forEach { op ->
                try {
                    op()
                    fail("Expected YandexDiskAuthException for HTTP $status")
                } catch (e: YandexDiskAuthException) {
                    assertEquals(status, e.statusCode)
                    val msg = e.message.orEmpty()
                    assertFalse(msg.contains(secretToken))
                    assertFalse(msg.contains("secret-server-detail"))
                }
            }
        }

        val missingTokenProvider = YandexDiskSyncProvider(
            httpClient = buildClient { HttpResponse(200, emptyMap(), ByteArray(0)) },
            accessTokenProvider = { null }
        )
        try {
            missingTokenProvider.downloadLatest("snapshot.phvault")
            fail("Expected YandexDiskAuthException when token is null")
        } catch (e: YandexDiskAuthException) {
            assertEquals(401, e.statusCode)
        }
    }

    @Test
    fun isSafeTransferHrefEnforcesYandexDiskHostsHttpsAndDefaultPort() {
        assertTrue(YandexDiskSyncProvider.isSafeTransferHref("https://downloader.disk.yandex.ru/rdisk/file"))
        assertTrue(YandexDiskSyncProvider.isSafeTransferHref("https://uploader12.disk.yandex.net/upload-target/x"))
        assertTrue(YandexDiskSyncProvider.isSafeTransferHref("https://s123vla.storage.yandex.net/rdisk/file"))

        val rejected = listOf(
            "",
            "http://downloader.disk.yandex.ru/rdisk/file",
            "https://user:pass@downloader.disk.yandex.ru/rdisk/file",
            "https://downloader.disk.yandex.ru:443/rdisk/file",
            "https://downloader.disk.yandex.ru:8443/rdisk/file",
            "https://mail.yandex.net/steal",
            "https://evil.example.org/upload",
            "https://downloader.disk.yandex.ru./rdisk/file",
            "https://uploader.disk.yandex.net\\bad"
        )
        for (href in rejected) {
            assertFalse("Expected rejection for transfer href '$href'", YandexDiskSyncProvider.isSafeTransferHref(href))
        }
    }
}
