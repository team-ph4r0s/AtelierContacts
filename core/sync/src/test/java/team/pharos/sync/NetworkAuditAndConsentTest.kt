package team.pharos.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncConflictEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncItemEntity
import team.pharos.sync.db.SyncProviderConfigEntity
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HostNotAllowedException
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PersistentNetworkAudit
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

    @Test
    fun sanitizePathForAuditRedactsWebDavUserAndInlineCredentials() {
        assertEquals(
            "/remote.php/dav/files/<redacted>/secret.vcf",
            PersistentNetworkAudit.sanitizePathForAudit("/remote.php/dav/files/alice/secret.vcf")
        )
        assertEquals(
            "/remote.php/dav/files/<redacted>/contacts.vcf",
            PersistentNetworkAudit.sanitizePathForAudit(
                "https://alice:hunter2@nas.example.org/remote.php/dav/files/alice/contacts.vcf?access_token=xyz#frag"
            )
        )
        assertEquals(
            "/Remote.PHP/DAV/Files/<redacted>/data.vcf",
            PersistentNetworkAudit.sanitizePathForAudit("/Remote.PHP/DAV/Files/bob/data.vcf")
        )
        assertEquals(
            "/nextcloud/remote.php/dav/files/<redacted>/doc.vcf",
            PersistentNetworkAudit.sanitizePathForAudit("/nextcloud/remote.php/dav/files/alice/doc.vcf")
        )
        assertEquals(
            "/remote.php/dav/files/<redacted>",
            PersistentNetworkAudit.sanitizePathForAudit("/remote.php/dav/files/alice")
        )
        assertEquals(
            "/api/<redacted>/sync",
            PersistentNetworkAudit.sanitizePathForAudit("/api/user:pass@host/sync")
        )
        assertEquals(
            "/api/<redacted>/sync",
            PersistentNetworkAudit.sanitizePathForAudit("/api/token=secret/sync")
        )
        assertEquals(
            "/api/<redacted>/sync",
            PersistentNetworkAudit.sanitizePathForAudit("/api/Bearer%20secret/sync")
        )
        assertEquals(
            "/drive/v3/files/123",
            PersistentNetworkAudit.sanitizePathForAudit("/drive/v3/files/123")
        )
        assertEquals("/", PersistentNetworkAudit.sanitizePathForAudit(""))
        assertEquals(
            "/remote.php/dav/files/<redacted>/secret.vcf",
            PersistentNetworkAudit.sanitizePathForAudit("/remote.php/dav/files/<redacted>/secret.vcf")
        )
    }

    @Test
    fun sanitizeErrorNoteAllowsSafeTokensAndDropsSensitiveOrMalformedNotes() {
        assertEquals("Sync consent required", PersistentNetworkAudit.sanitizeErrorNote("Sync consent required"))
        assertEquals("IOException", PersistentNetworkAudit.sanitizeErrorNote("IOException"))
        assertEquals("HTTP 401: Unauthorized", PersistentNetworkAudit.sanitizeErrorNote("HTTP 401: Unauthorized"))
        assertEquals("timeout_ms-500", PersistentNetworkAudit.sanitizeErrorNote("  timeout_ms-500  "))

        assertNull(PersistentNetworkAudit.sanitizeErrorNote(null))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("   "))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("token=secret"))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("alice@example.org failed"))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("https://evil.example/path"))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("Bearer eyJhbGciOiJIUzI1NiJ9"))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("Basic dXNlcjpwYXNz"))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("OAuth token expired"))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("line1\nline2"))
        assertNull(PersistentNetworkAudit.sanitizeErrorNote("a".repeat(121)))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun persistentAuditBatchPrunesEvery50WritesAndRedactsBeforeInsert() = runTest {
        val fakeDao = FakeSyncDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = PersistentNetworkAudit.create(
            dao = fakeDao,
            scope = this,
            maxEntries = 120,
            dispatcher = dispatcher
        )

        repeat(49) { idx ->
            logger.record(sampleAuditEntry(idx))
        }
        advanceUntilIdle()
        assertEquals(49, fakeDao.inserted.size)
        assertTrue(fakeDao.pruneKeepCounts.isEmpty())

        logger.record(sampleAuditEntry(49))
        advanceUntilIdle()
        assertEquals(50, fakeDao.inserted.size)
        assertEquals(listOf(120), fakeDao.pruneKeepCounts)

        repeat(50) { idx ->
            logger.record(sampleAuditEntry(50 + idx))
        }
        advanceUntilIdle()
        assertEquals(100, fakeDao.inserted.size)
        assertEquals(listOf(120, 120), fakeDao.pruneKeepCounts)

        val firstPersisted = fakeDao.inserted.first()
        assertEquals("/remote.php/dav/files/<redacted>/secret.vcf", firstPersisted.sanitizedPath)
        assertNull(firstPersisted.errorNote)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun persistentAuditSwallowsNonFatalErrorsAndDoesNotThrowFromRecord() = runTest {
        val fakeDao = FakeSyncDao(failNextInsert = true)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = PersistentNetworkAudit.create(
            dao = fakeDao,
            scope = this,
            maxEntries = 50,
            dispatcher = dispatcher
        )

        logger.record(sampleAuditEntry(0, errorNote = "IOException"))
        logger.record(sampleAuditEntry(1, errorNote = "IOException"))
        advanceUntilIdle()

        assertEquals(1, fakeDao.inserted.size)
        assertEquals("IOException", fakeDao.inserted.single().errorNote)
    }

    @Test
    fun crossOriginRedirectStripsBodyContentTypeAndDestinationHeader() {
        val captured = mutableListOf<HttpRequest>()
        val allowlist = HostAllowlist().apply {
            allowCustomWebDavHost("dav-a.example.org")
            allowCustomWebDavHost("dav-b.example.org")
        }
        val client = PharosHttpClient(
            allowlist = allowlist,
            auditLogger = NetworkAuditLogger(),
            consentProvider = { true },
            transport = { req ->
                captured.add(req)
                if (req.url.startsWith("https://dav-a.example.org/")) {
                    HttpResponse(
                        statusCode = 307,
                        headers = mapOf("Location" to listOf("https://dav-b.example.org/target")),
                        body = ByteArray(0)
                    )
                } else {
                    HttpResponse(200, emptyMap(), ByteArray(0))
                }
            }
        )

        val response = client.execute(
            HttpRequest(
                method = "PUT",
                url = "https://dav-a.example.org/source",
                headers = mapOf(
                    "Authorization" to "Basic secret",
                    "Destination" to "https://dav-a.example.org/moved",
                    "Content-Type" to "application/octet-stream"
                ),
                body = "sensitive-snapshot".toByteArray(),
                contentType = "application/octet-stream",
                providerType = "WEBDAV"
            )
        )
        assertEquals(200, response.statusCode)
        assertEquals(2, captured.size)
        assertNull(captured[1].body)
        assertNull(captured[1].contentType)
        assertNull(captured[1].headers["Authorization"])
        assertNull(captured[1].headers["Destination"])
        assertNull(captured[1].headers["Content-Type"])

        val noRedirectClient = PharosHttpClient(
            allowlist = allowlist,
            auditLogger = NetworkAuditLogger(),
            consentProvider = { true },
            transport = {
                HttpResponse(
                    statusCode = 307,
                    headers = mapOf("Location" to listOf("https://dav-b.example.org/token")),
                    body = ByteArray(0)
                )
            }
        )
        val noRedirectResp = noRedirectClient.execute(
            HttpRequest(
                method = "POST",
                url = "https://dav-a.example.org/token",
                body = "code=secret".toByteArray(),
                contentType = "application/x-www-form-urlencoded",
                providerType = "WEBDAV",
                followRedirects = false
            )
        )
        assertEquals(307, noRedirectResp.statusCode)
    }

    @Test
    fun yandexAllowlistRejectsArbitraryYandexNetSubdomains() {
        val allowlist = HostAllowlist()
        assertTrue(
            allowlist.isAllowed(
                "https://downloader.disk.yandex.ru/rdisk/file",
                providerType = "YANDEX_DISK"
            )
        )
        assertTrue(
            allowlist.isAllowed(
                "https://uploader42g.disk.yandex.net/upload-target/abc",
                providerType = "YANDEX_DISK"
            )
        )
        assertFalse(
            allowlist.isAllowed(
                "https://mail.yandex.net/exfil",
                providerType = "YANDEX_DISK"
            )
        )
        assertFalse(
            allowlist.isAllowed(
                "https://internal.api.yandex.net/secret",
                providerType = "YANDEX_DISK"
            )
        )
        assertFalse(
            allowlist.isAllowed(
                "https://arbitrary.yandex.net/drop",
                providerType = "YANDEX_DISK"
            )
        )
    }

    @Test
    fun sanitizeHostForAuditCapsLength() {
        val longHost = "a".repeat(300) + ".example.org"
        val sanitized = PersistentNetworkAudit.sanitizeHostForAudit(longHost)
        assertEquals(128, sanitized.length)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun persistentAuditRethrowsCancellationException() = runTest {
        val fakeDao = FakeSyncDao(throwCancellation = true)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = PersistentNetworkAudit.create(
            dao = fakeDao,
            scope = this,
            maxEntries = 50,
            dispatcher = dispatcher
        )

        logger.record(sampleAuditEntry(0))
        advanceUntilIdle()

        assertTrue(fakeDao.inserted.isEmpty())
    }

    private fun sampleAuditEntry(
        idx: Int,
        errorNote: String? = "Bearer secret-token-$idx"
    ): NetworkAuditEntry = NetworkAuditEntry(
        timestampMillis = idx.toLong(),
        method = "GET",
        host = "nas.example.org",
        sanitizedPath = "/remote.php/dav/files/alice/secret.vcf",
        requestBytes = 0L,
        responseBytes = 10L,
        statusCode = 200,
        durationMs = 5L,
        providerType = "WEBDAV",
        blocked = false,
        errorNote = errorNote
    )

    private class FakeSyncDao(
        private var failNextInsert: Boolean = false,
        private val throwCancellation: Boolean = false
    ) : SyncDao {
        val inserted = mutableListOf<NetworkAuditLogEntity>()
        val pruneKeepCounts = mutableListOf<Int>()

        override suspend fun insertAuditLog(entry: NetworkAuditLogEntity): Long {
            if (throwCancellation) throw CancellationException("cancelled")
            if (failNextInsert) {
                failNextInsert = false
                throw RuntimeException("simulated sqlite failure")
            }
            inserted.add(entry)
            return inserted.size.toLong()
        }

        override suspend fun pruneAuditLog(keepCount: Int): Int {
            pruneKeepCounts.add(keepCount)
            return 0
        }

        override suspend fun clearAuditLog(): Int {
            val removed = inserted.size
            inserted.clear()
            return removed
        }

        override fun observeAuditLog(limit: Int): Flow<List<NetworkAuditLogEntity>> = emptyFlow()
        override suspend fun getRecentAuditLog(limit: Int): List<NetworkAuditLogEntity> =
            inserted.takeLast(limit).reversed()

        override suspend fun getItem(entityId: String): SyncItemEntity? = null
        override suspend fun getItemsForApp(appId: String): List<SyncItemEntity> = emptyList()
        override suspend fun getItemsByType(appId: String, entityType: String): List<SyncItemEntity> = emptyList()
        override suspend fun getDirtyItems(appId: String): List<SyncItemEntity> = emptyList()
        override suspend fun countDirtyItems(appId: String): Int = 0
        override fun observeItemsForApp(appId: String): Flow<List<SyncItemEntity>> = emptyFlow()
        override suspend fun upsertItem(item: SyncItemEntity) = Unit
        override suspend fun upsertItems(items: List<SyncItemEntity>) = Unit
        override suspend fun markItemsClean(entityIds: List<String>) = Unit
        override suspend fun deleteItem(entityId: String) = Unit
        override suspend fun deleteItemsForApp(appId: String) = Unit
        override suspend fun getProviderConfig(appId: String): SyncProviderConfigEntity? = null
        override suspend fun getAllProviderConfigs(): List<SyncProviderConfigEntity> = emptyList()
        override fun observeProviderConfig(appId: String): Flow<SyncProviderConfigEntity?> = emptyFlow()
        override suspend fun upsertProviderConfig(config: SyncProviderConfigEntity) = Unit
        override suspend fun updateSyncCheckpoint(appId: String, lastSyncMillis: Long, lastSnapshotHash: String?) = Unit
        override suspend fun deleteProviderConfig(appId: String) = Unit
        override fun observeConflicts(appId: String): Flow<List<SyncConflictEntity>> = emptyFlow()
        override suspend fun getConflicts(appId: String): List<SyncConflictEntity> = emptyList()
        override suspend fun getConflict(id: String): SyncConflictEntity? = null
        override suspend fun countConflicts(appId: String): Int = 0
        override suspend fun upsertConflict(conflict: SyncConflictEntity) = Unit
        override suspend fun upsertConflicts(conflicts: List<SyncConflictEntity>) = Unit
        override suspend fun deleteConflict(id: String) = Unit
        override suspend fun deleteConflictsForEntity(appId: String, entityId: String) = Unit
        override suspend fun deleteConflictsForApp(appId: String) = Unit
    }
}
