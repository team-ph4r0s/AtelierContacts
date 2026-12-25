package team.pharos.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HostNotAllowedException
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.network.SyncConsentRequiredException
import team.pharos.sync.network.sanitizeUrlPath
import java.io.IOException

class NetworkAuditAndConsentTest {

    @Test
    fun disabledConsentBlocksAllRequestsAndLogsBlockedEntry() {
        var transportCalled = false
        val persisted = mutableListOf<NetworkAuditEntry>()
        val logger = NetworkAuditLogger(persistentListener = persisted::add)
        val client = PharosHttpClient(
            allowlist = HostAllowlist(),
            auditLogger = logger,
            consentProvider = { false },
            transport = {
                transportCalled = true
                HttpResponse(200, emptyMap(), ByteArray(0))
            }
        )

        try {
            client.execute(
                HttpRequest(
                    method = "GET",
                    url = "https://www.googleapis.com/drive/v3/files?access_token=top-secret",
                    headers = mapOf("Authorization" to "Bearer top-secret"),
                    providerType = "GOOGLE_DRIVE"
                )
            )
            fail("Expected SyncConsentRequiredException")
        } catch (_: SyncConsentRequiredException) {
            // Expected.
        }

        assertFalse(transportCalled)
        assertEquals(1, logger.size())
        assertEquals(1, persisted.size)
        val entry = logger.entries().single()
        assertTrue(entry.blocked)
        assertEquals(0, entry.statusCode)
        assertEquals("www.googleapis.com", entry.host)
        assertEquals("/drive/v3/files", entry.sanitizedPath)
        assertFalse(entry.toString().contains("top-secret"))
    }

    @Test
    fun unlistedThirdPartyHostThrowsAndLogsBlockedEntry() {
        var transportCalled = false
        val logger = NetworkAuditLogger()
        val client = PharosHttpClient(
            allowlist = HostAllowlist(),
            auditLogger = logger,
            consentProvider = { true },
            transport = {
                transportCalled = true
                HttpResponse(200, emptyMap(), ByteArray(0))
            }
        )

        try {
            client.execute(
                HttpRequest(
                    method = "POST",
                    url = "https://analytics.evil.example/ping?key=abc",
                    body = """{"event":"open"}""".toByteArray(),
                    providerType = "SYNC"
                )
            )
            fail("Expected HostNotAllowedException")
        } catch (_: HostNotAllowedException) {
            // Expected.
        }

        assertFalse(transportCalled)
        val entry = logger.entries().single()
        assertTrue(entry.blocked)
        assertEquals("analytics.evil.example", entry.host)
        assertEquals("/ping", entry.sanitizedPath)
        assertFalse(entry.toString().contains("abc"))
    }

    @Test
    fun plaintextHttpPublicHostRejectedEvenWhenLocalLanEnabled() {
        val strictAllowlist = HostAllowlist(allowInsecureLocalLan = false)
        val lanAllowlist = HostAllowlist(allowInsecureLocalLan = true)
        lanAllowlist.allowCustomWebDavHost("dav.public.example")
        lanAllowlist.allowCustomWebDavHost("172.15.0.10")
        lanAllowlist.allowCustomWebDavHost("172.32.0.10")
        lanAllowlist.allowCustomWebDavHost("192.168.1.42")
        lanAllowlist.allowCustomWebDavHost("10.0.0.5")
        lanAllowlist.allowCustomWebDavHost("172.16.4.8")
        lanAllowlist.allowCustomWebDavHost("172.31.255.1")
        lanAllowlist.allowCustomWebDavHost("127.0.0.1")
        lanAllowlist.allowCustomWebDavHost("localhost")

        assertFalse(strictAllowlist.isAllowed("http://www.googleapis.com/drive/v3/files"))
        assertFalse(lanAllowlist.isAllowed("http://www.googleapis.com/drive/v3/files"))
        assertFalse(lanAllowlist.isAllowed("http://dav.public.example/dav/"))
        assertFalse(lanAllowlist.isAllowed("http://172.15.0.10/dav/"))
        assertFalse(lanAllowlist.isAllowed("http://172.32.0.10/dav/"))

        assertTrue(lanAllowlist.isAllowed("http://192.168.1.42/dav/"))
        assertTrue(lanAllowlist.isAllowed("http://10.0.0.5:8080/dav/"))
        assertTrue(lanAllowlist.isAllowed("http://172.16.4.8/dav/"))
        assertTrue(lanAllowlist.isAllowed("http://172.31.255.1/dav/"))
        assertTrue(lanAllowlist.isAllowed("http://127.0.0.1:8080/dav/"))
        assertTrue(lanAllowlist.isAllowed("http://localhost/dav/"))
        assertFalse(strictAllowlist.isAllowed("http://192.168.1.42/dav/"))
    }

    @Test
    fun customWebDavHostAllowedOnlyAfterExplicitRegistration() {
        val allowlist = HostAllowlist(allowInsecureLocalLan = true)
        val url = "https://nas.example.org/remote.php/dav/files/alice/"

        assertFalse(allowlist.isAllowed(url, providerType = "WEBDAV"))
        assertFalse(allowlist.isAllowed("http://192.168.1.99/dav/", providerType = "WEBDAV"))

        allowlist.allowCustomWebDavHost("nas.example.org")
        allowlist.allowCustomWebDavHost("192.168.1.99")

        assertTrue(allowlist.isAllowed(url, providerType = "WEBDAV"))
        assertTrue(allowlist.isAllowed("http://192.168.1.99/dav/", providerType = "WEBDAV"))

        allowlist.removeCustomWebDavHost("nas.example.org")
        assertFalse(allowlist.isAllowed(url, providerType = "WEBDAV"))
    }

    @Test
    fun yandexDynamicTransferHostsAllowedOnlyForYandexDiskOnHttps() {
        val allowlist = HostAllowlist(allowInsecureLocalLan = true)

        assertTrue(
            allowlist.isAllowed(
                "https://uploader42g.disk.yandex.net/upload-target/abc",
                providerType = "YANDEX_DISK"
            )
        )
        assertTrue(
            allowlist.isAllowed(
                "https://s123vla.storage.yandex.net/rdisk/file",
                providerType = "YANDEX_DISK"
            )
        )
        assertFalse(
            allowlist.isAllowed(
                "https://s123vla.storage.yandex.net/rdisk/file",
                providerType = "GOOGLE_DRIVE"
            )
        )
        assertFalse(
            allowlist.isAllowed(
                "https://s123vla.storage.yandex.net/rdisk/file",
                providerType = "SYNC"
            )
        )
        assertFalse(
            allowlist.isAllowed(
                "http://uploader42g.disk.yandex.net/upload-target/abc",
                providerType = "YANDEX_DISK"
            )
        )
        assertFalse(
            allowlist.isAllowed(
                "https://evil-yandex.net/steal",
                providerType = "YANDEX_DISK"
            )
        )
    }

    @Test
    fun redirectValidatesEveryHopAndStripsSensitiveHeadersCrossOrigin() {
        val capturedRequests = mutableListOf<HttpRequest>()
        val logger = NetworkAuditLogger()
        val client = PharosHttpClient(
            allowlist = HostAllowlist(),
            auditLogger = logger,
            consentProvider = { true },
            transport = { req ->
                capturedRequests.add(req)
                when (req.url) {
                    "https://cloud-api.yandex.net/v1/disk/resources/download" -> HttpResponse(
                        statusCode = 302,
                        headers = mapOf(
                            "Location" to listOf("https://downloader.disk.yandex.net/file?sig=secret-sig")
                        ),
                        body = ByteArray(0)
                    )
                    "https://downloader.disk.yandex.net/file?sig=secret-sig" -> HttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = "ok".toByteArray()
                    )
                    "https://www.googleapis.com/start" -> HttpResponse(
                        statusCode = 302,
                        headers = mapOf("Location" to listOf("https://evil.example/exfil?token=leak")),
                        body = ByteArray(0)
                    )
                    "https://www.googleapis.com/loop" -> HttpResponse(
                        statusCode = 302,
                        headers = mapOf("Location" to listOf("https://www.googleapis.com/loop")),
                        body = ByteArray(0)
                    )
                    else -> HttpResponse(404, emptyMap(), ByteArray(0))
                }
            }
        )

        val response = client.execute(
            HttpRequest(
                method = "GET",
                url = "https://cloud-api.yandex.net/v1/disk/resources/download",
                headers = mapOf(
                    "Authorization" to "OAuth super-secret-oauth-token",
                    "Cookie" to "session=secret-cookie"
                ),
                providerType = "YANDEX_DISK"
            )
        )
        assertEquals(200, response.statusCode)
        assertEquals(2, capturedRequests.size)
        assertNull(capturedRequests[1].headers["Authorization"])
        assertNull(capturedRequests[1].headers["Cookie"])
        assertFalse(logger.entries().joinToString("\n").contains("secret-sig"))
        assertFalse(logger.entries().joinToString("\n").contains("super-secret-oauth-token"))
        assertFalse(logger.entries().joinToString("\n").contains("secret-cookie"))

        try {
            client.execute(
                HttpRequest(
                    method = "GET",
                    url = "https://www.googleapis.com/start",
                    providerType = "GOOGLE_DRIVE"
                )
            )
            fail("Expected HostNotAllowedException on disallowed redirect hop")
        } catch (_: HostNotAllowedException) {
            // Expected.
        }
        assertTrue(logger.entries().last().blocked)
        assertEquals("evil.example", logger.entries().last().host)
        assertEquals("/exfil", logger.entries().last().sanitizedPath)
        assertFalse(capturedRequests.any { it.url.contains("evil.example") })

        try {
            client.execute(
                HttpRequest(
                    method = "GET",
                    url = "https://www.googleapis.com/loop",
                    providerType = "GOOGLE_DRIVE"
                )
            )
            fail("Expected IOException when exceeding max redirects")
        } catch (_: IOException) {
            // Expected.
        }
    }

    @Test
    fun queryTokensSecretsAndAuthorizationHeadersAreNeverLogged() {
        val secretUrl =
            "https://oauth2.googleapis.com/token?access_token=A1&refresh_token=R2&code=C3&token=T4&sig=S5&key=K6&auth=AU7&password=PW8#frag9"
        assertEquals("/token", sanitizeUrlPath(secretUrl))
        assertEquals(
            "/files/contacts.vcf",
            sanitizeUrlPath("https://user:pass@dav.example.org/files/contacts.vcf?sig=xyz")
        )
        assertEquals(
            "/oauth/authorize",
            sanitizeUrlPath("https://oauth.yandex.ru/oauth/authorize;token=hidden?code=123")
        )

        val logger = NetworkAuditLogger()
        val client = PharosHttpClient(
            allowlist = HostAllowlist(),
            auditLogger = logger,
            consentProvider = { true },
            transport = {
                HttpResponse(
                    statusCode = 200,
                    headers = mapOf("Set-Cookie" to listOf("sid=response-cookie-secret")),
                    body = "sensitive-response-body".toByteArray()
                )
            }
        )

        val req = HttpRequest(
            method = "POST",
            url = secretUrl,
            headers = mapOf(
                "Authorization" to "Bearer header-secret-value",
                "Cookie" to "auth=request-cookie-secret"
            ),
            body = "sensitive-request-body".toByteArray(),
            providerType = "GOOGLE_DRIVE"
        )
        client.execute(req)

        val serialized = logger.entries().single().toString()
        listOf(
            "A1", "R2", "C3", "T4", "S5", "K6", "AU7", "PW8", "frag9",
            "header-secret-value", "request-cookie-secret", "response-cookie-secret",
            "sensitive-request-body", "sensitive-response-body", "Authorization"
        ).forEach { secret ->
            assertFalse("Audit log leaked secret '$secret': $serialized", serialized.contains(secret))
        }
        assertEquals("/token", logger.entries().single().sanitizedPath)
    }

    @Test
    fun ringBufferCapsAtMaxEntries() {
        val logger = NetworkAuditLogger(maxEntries = 3)
        repeat(5) { idx ->
            logger.record(
                NetworkAuditEntry(
                    timestampMillis = idx.toLong(),
                    method = "GET",
                    host = "www.googleapis.com",
                    sanitizedPath = "/drive/v3/files/$idx",
                    requestBytes = 0L,
                    responseBytes = 10L,
                    statusCode = 200,
                    durationMs = 5L,
                    providerType = "GOOGLE_DRIVE",
                    blocked = false
                )
            )
        }

        assertEquals(3, logger.size())
        assertEquals(
            listOf("/drive/v3/files/2", "/drive/v3/files/3", "/drive/v3/files/4"),
            logger.entries().map { it.sanitizedPath }
        )
    }
}
