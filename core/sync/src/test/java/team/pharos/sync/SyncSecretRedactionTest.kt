package team.pharos.sync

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
import org.junit.Test
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncConflictEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncItemEntity
import team.pharos.sync.db.SyncProviderConfigEntity
import team.pharos.sync.model.SyncErrorCode
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HostNotAllowedException
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.network.extractSafeHost
import team.pharos.sync.network.redactSensitiveUrlAndText
import team.pharos.sync.oauth.OAuthTokens
import team.pharos.sync.oauth.PendingAuthRequest
import team.pharos.sync.oauth.PharosOAuthManager
import team.pharos.sync.providers.WebDavConfig
import team.pharos.sync.ui.WebDavConfigDraft
import java.nio.charset.StandardCharsets
import java.util.Locale

class SyncSecretRedactionTest {

    @Test
    fun redactSensitiveUrlAndTextStripsUrlUserinfo() {
        assertEquals(
            "https://dav.example.org/files/doc.vcf",
            redactSensitiveUrlAndText("https://alice:hunter2@dav.example.org/files/doc.vcf")
        )
        assertEquals(
            "sftp://nas.local:22/backups",
            redactSensitiveUrlAndText("sftp://bob@nas.local:22/backups")
        )
        assertEquals(
            "https://nas.example.org/dir?email=alice@other.example",
            redactSensitiveUrlAndText("https://u:p@ss@nas.example.org/dir?email=alice@other.example")
        )
        assertEquals(
            "connect failed for 10.0.0.5:22",
            redactSensitiveUrlAndText("connect failed for alice:s3cr3t@10.0.0.5:22")
        )
        assertEquals(
            "connect failed for [2001:db8::1]:22",
            redactSensitiveUrlAndText("connect failed for alice:s3cr3t@[2001:db8::1]:22")
        )
        // Normal email address without colon-password prefix stays readable.
        assertEquals("user alice@example.org", redactSensitiveUrlAndText("user alice@example.org"))
    }

    @Test
    fun redactSensitiveUrlAndTextStripsSensitiveQueryAndFormParams() {
        val url =
            "https://oauth2.googleapis.com/token?" +
                "access_token=AT_1&refresh_token=RT_2&id_token=ID_3&code=CD_4&" +
                "code_verifier=CV_5&client_secret=CS_6&token=TK_7&sig=SG_8&" +
                "key=KY_9&authorization=AU_10&password=PW_11&pwd=PD_12&safe=ok#frag"
        val redacted = redactSensitiveUrlAndText(url)
        listOf(
            "AT_1", "RT_2", "ID_3", "CD_4", "CV_5", "CS_6",
            "TK_7", "SG_8", "KY_9", "AU_10", "PW_11", "PD_12"
        ).forEach { secret ->
            assertFalse("Leaked '$secret' in $redacted", redacted.contains(secret))
        }
        assertTrue(redacted.contains("safe=ok"))
        assertTrue(redacted.contains("access_token=<redacted>"))
        assertTrue(redacted.contains("code_verifier=<redacted>"))
        assertTrue(redacted.contains("client_secret=<redacted>"))
        assertTrue(redacted.contains("pwd=<redacted>"))

        val encoded = "access_token%3DENC_SECRET&client_secret%3DCS_ENC"
        val redactedEncoded = redactSensitiveUrlAndText(encoded)
        assertFalse(redactedEncoded.contains("ENC_SECRET"))
        assertFalse(redactedEncoded.contains("CS_ENC"))
        assertTrue(redactedEncoded.contains("access_token%3D<redacted>"))
    }

    @Test
    fun redactSensitiveUrlAndTextStripsAuthSchemesAndCookies() {
        val headerLine =
            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig; " +
                "Basic dXNlcjpwYXNz==; OAuth y0_AgAAAA_secret"
        val redacted = redactSensitiveUrlAndText(headerLine)
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(redacted.contains("dXNlcjpwYXNz"))
        assertFalse(redacted.contains("y0_AgAAAA_secret"))
        assertTrue(redacted.contains("Bearer <redacted>"))
        assertTrue(redacted.contains("Basic <redacted>"))
        assertTrue(redacted.contains("OAuth <redacted>"))

        val cookieRedacted = redactSensitiveUrlAndText("Set-Cookie: sid=COOKIE_SECRET; HttpOnly")
        assertFalse(cookieRedacted.contains("COOKIE_SECRET"))
        assertTrue(cookieRedacted.contains("Set-Cookie: <redacted>"))

        val encodedBearer = redactSensitiveUrlAndText("/path/Bearer%20ENCODED_TOKEN/next")
        assertFalse(encodedBearer.contains("ENCODED_TOKEN"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun persistentNetworkAuditNeverPersistsRawSecretsInAnyColumn() = runTest {
        val dao = RecordingSyncDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = PersistentNetworkAudit.create(
            dao = dao,
            scope = this,
            maxEntries = 50,
            dispatcher = dispatcher
        )

        logger.record(
            NetworkAuditEntry(
                timestampMillis = 100L,
                method = "POST",
                host = "https://alice:hunter2@oauth2.googleapis.com:443/token?code=C_SECRET",
                sanitizedPath = "https://alice:hunter2@oauth2.googleapis.com/token?access_token=AT_SECRET&code_verifier=CV_SECRET&client_secret=CS_SECRET&pwd=PWD_SECRET#frag",
                requestBytes = 10L,
                responseBytes = 20L,
                statusCode = 401,
                durationMs = 5L,
                providerType = "GOOGLE_DRIVE",
                blocked = false,
                errorNote = "Bearer SECRET_BEARER_TOKEN"
            )
        )
        logger.record(
            NetworkAuditEntry(
                timestampMillis = 101L,
                method = "GET",
                host = "Bearer HOST_TOKEN_LEAK",
                sanitizedPath = "/api/pwd=PATH_PWD_SECRET/sync",
                requestBytes = 0L,
                responseBytes = 0L,
                statusCode = 0,
                durationMs = 1L,
                providerType = "WEBDAV",
                blocked = true,
                errorNote = "code_verifier leak"
            )
        )
        advanceUntilIdle()

        assertEquals(2, dao.inserted.size)
        val first = dao.inserted[0]
        assertEquals("oauth2.googleapis.com", first.host)
        assertEquals("/token", first.sanitizedPath)
        assertNull(first.errorNote)

        val second = dao.inserted[1]
        assertEquals("invalid-host", second.host)
        assertEquals("/api/<redacted>/sync", second.sanitizedPath)
        assertNull(second.errorNote)

        val dumped = dao.inserted.joinToString("\n")
        listOf(
            "hunter2", "C_SECRET", "AT_SECRET", "CV_SECRET",
            "CS_SECRET", "PWD_SECRET", "SECRET_BEARER_TOKEN",
            "HOST_TOKEN_LEAK", "PATH_PWD_SECRET"
        ).forEach { secret ->
            assertFalse("Persisted audit leaked '$secret': $dumped", dumped.contains(secret))
        }
    }

    @Test
    fun oauthManagerRedactsSensitiveErrorDescriptionsAndDropsRawParserCause() = runTest {
        val manager = PharosOAuthManager(
            httpClient = PharosHttpClient(
                allowlist = HostAllowlist(),
                consentProvider = { true },
                transport = {
                    HttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """{"access_token":"TOK_LEAK","expires_in":123abc}"""
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                }
            )
        )
        val config = PharosOAuthManager.googleDriveConfig("client-1", "team.pharos.contacts:/cb")
        val malformed = manager.exchangeCodeForTokens(config, "CODE_LEAK", "VERIFIER_LEAK_12345678901234567890123456789012")
        assertTrue(malformed.isFailure)
        val ex = malformed.exceptionOrNull()!!
        assertNull(ex.cause)
        assertFalse(ex.message.orEmpty().contains("TOK_LEAK"))
        assertFalse(ex.message.orEmpty().contains("123abc"))

        val callbackError = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts:/cb?error=invalid_request&error_description=Bad+code%3DLEAK_CODE+Bearer+LEAK_HDR&state=expected",
            expectedState = "expected"
        )
        assertTrue(callbackError.isFailure)
        val msg = callbackError.exceptionOrNull()!!.message.orEmpty()
        assertFalse(msg.contains("LEAK_CODE"))
        assertFalse(msg.contains("LEAK_HDR"))
    }

    @Test
    fun webDavConfigToStringRedactsUserinfoAndPassword() {
        val cfg = WebDavConfig(
            baseUrl = "https://alice:hunter2@nas.example.org/dav",
            username = "alice",
            password = "super-secret-password".toCharArray()
        )
        val text = cfg.toString()
        assertFalse(text.contains("hunter2"))
        assertFalse(text.contains("super-secret-password"))
        assertFalse(text.contains("alice"))
        assertTrue(text.contains("https://nas.example.org/dav"))
        assertTrue(text.contains("[REDACTED]"))
    }

    @Test
    fun redactSensitiveUrlAndTextHandlesUppercasePercentEncodedIpv6AndMultipleHeaders() {
        val ipv6Mixed =
            "https://alice:hunter2@[::1]:8443/dav?ACCESS_TOKEN=AT_UP&REFRESH_TOKEN=RT_UP&PASSWORD=PW_UP&TOKEN%3DTK_ENC&CLIENT_SECRET%3DCS_ENC"
        val redactedIpv6 = redactSensitiveUrlAndText(ipv6Mixed)
        listOf("alice", "hunter2", "AT_UP", "RT_UP", "PW_UP", "TK_ENC", "CS_ENC").forEach { secret ->
            assertFalse("Leaked '$secret' in $redactedIpv6", redactedIpv6.contains(secret))
        }
        assertTrue(redactedIpv6.contains("https://[::1]:8443/dav"))

        val ftpsIpv6 = "ftps://user:p@ss@[2001:db8::1]:990/path?SIG=SIG_UP&API_KEY=AK_UP"
        val redactedFtps = redactSensitiveUrlAndText(ftpsIpv6)
        listOf("user", "p@ss", "SIG_UP", "AK_UP").forEach { secret ->
            assertFalse("Leaked '$secret' in $redactedFtps", redactedFtps.contains(secret))
        }
        assertTrue(redactedFtps.contains("ftps://[2001:db8::1]:990/path"))

        val multiHeaders =
            "Authorization: Bearer TOK_1, Bearer TOK_2\n" +
                "Proxy-Authorization: Basic dXNlcjpwYXNz==\n" +
                "Cookie: session=CK_1\n" +
                "Set-Cookie: sid=CK_2"
        val redactedHeaders = redactSensitiveUrlAndText(multiHeaders)
        listOf("TOK_1", "TOK_2", "dXNlcjpwYXNz", "CK_1", "CK_2").forEach { secret ->
            assertFalse("Leaked '$secret' in $redactedHeaders", redactedHeaders.contains(secret))
        }

        val mixedCaseSchemes = "bEaReR MIXED_1 oAuTh MIXED_2 bAsIc MIXED_3"
        val redactedMixed = redactSensitiveUrlAndText(mixedCaseSchemes)
        listOf("MIXED_1", "MIXED_2", "MIXED_3").forEach { secret ->
            assertFalse("Leaked '$secret' in $redactedMixed", redactedMixed.contains(secret))
        }

        val wave8Cases = listOf(
            "https://app.example/callback#access_token=SECRET_FRAG" to "SECRET_FRAG",
            "https://app.example/callback#state=S1&id_token=ID_FRAG" to "ID_FRAG",
            "https://app.example/p?next=https%3A%2F%2Fh%2F%3Ftoken%3DSECRET_NESTED" to "SECRET_NESTED",
            "foo%26access_token%3DSECRET_ENC" to "SECRET_ENC",
            "authorization=Bearer SECRET_JWT" to "SECRET_JWT",
            "user:p@ss@[::1]:8443/path" to "p@ss"
        )
        for ((input, secret) in wave8Cases) {
            val redacted = redactSensitiveUrlAndText(input)
            assertFalse("Leaked '$secret' in $redacted", redacted.contains(secret))
        }
        assertTrue(redactSensitiveUrlAndText("user alice@example.org").contains("alice@example.org"))

        val draft = WebDavConfigDraft(
            serverUrl = "https://alice:hunter2@nas.example.org/dav",
            username = "alice",
            password = "draft-secret-password"
        )
        val draftDump = draft.toString()
        listOf("hunter2", "draft-secret-password", "alice").forEach { secret ->
            assertFalse("WebDavConfigDraft.toString() leaked '$secret': $draftDump", draftDump.contains(secret))
        }
    }

    @Test
    fun pharosHttpClientStripsHeadersAndClearsBodyOnCrossOriginRedirects() {
        for (redirectStatus in listOf(307, 308)) {
            val recorded = mutableListOf<HttpRequest>()
            val allowlist = HostAllowlist(
                initialCustomWebDavHosts = setOf("dav.example.org", "cdn.example.org")
            )
            val client = PharosHttpClient(
                allowlist = allowlist,
                consentProvider = { true },
                transport = { req ->
                    recorded.add(req)
                    if (recorded.size == 1) {
                        HttpResponse(
                            statusCode = redirectStatus,
                            headers = mapOf("Location" to listOf("https://cdn.example.org/target")),
                            body = ByteArray(0)
                        )
                    } else {
                        HttpResponse(statusCode = 200, headers = emptyMap(), body = "ok".toByteArray())
                    }
                }
            )
            val initial = HttpRequest(
                method = "PUT",
                url = "https://dav.example.org/upload?access_token=AT_REQ",
                headers = mapOf(
                    "Authorization" to "Bearer SECRET_TOK",
                    "Cookie" to "sid=CK_SECRET",
                    "Proxy-Authorization" to "Basic PROXY_SEC",
                    "Destination" to "https://dav.example.org/dest",
                    "Content-Type" to "application/xml",
                    "Accept" to "application/json"
                ),
                body = "SECRET_BODY".toByteArray(StandardCharsets.UTF_8),
                contentType = "application/xml",
                providerType = "WEBDAV"
            )
            val reqDump = initial.toString()
            listOf("AT_REQ", "SECRET_TOK", "CK_SECRET", "PROXY_SEC", "SECRET_BODY").forEach { secret ->
                assertFalse("HttpRequest.toString() leaked '$secret': $reqDump", reqDump.contains(secret))
            }

            val resp = client.execute(initial)
            assertEquals(200, resp.statusCode)
            assertEquals(2, recorded.size)
            val hop = recorded[1]
            assertEquals("https://cdn.example.org/target", hop.url)
            assertNull("HTTP $redirectStatus cross-origin redirect must clear body", hop.body)
            assertNull("HTTP $redirectStatus cross-origin redirect must clear contentType", hop.contentType)
            assertFalse(hop.headers.keys.any { it.equals("Authorization", ignoreCase = true) })
            assertFalse(hop.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
            assertFalse(hop.headers.keys.any { it.equals("Proxy-Authorization", ignoreCase = true) })
            assertFalse(hop.headers.keys.any { it.equals("Destination", ignoreCase = true) })
            assertFalse(hop.headers.keys.any { it.equals("Content-Type", ignoreCase = true) })
            assertEquals("application/json", hop.headers["Accept"])
        }

        // Same-origin 303 downgrades POST to GET and clears body while preserving Authorization.
        val sameOriginRecorded = mutableListOf<HttpRequest>()
        val sameOriginClient = PharosHttpClient(
            allowlist = HostAllowlist(initialCustomWebDavHosts = setOf("dav.example.org")),
            consentProvider = { true },
            transport = { req ->
                sameOriginRecorded.add(req)
                if (sameOriginRecorded.size == 1) {
                    HttpResponse(
                        statusCode = 303,
                        headers = mapOf("Location" to listOf("/done")),
                        body = ByteArray(0)
                    )
                } else {
                    HttpResponse(statusCode = 200, headers = emptyMap(), body = ByteArray(0))
                }
            }
        )
        sameOriginClient.execute(
            HttpRequest(
                method = "POST",
                url = "https://dav.example.org/start",
                headers = mapOf(
                    "Authorization" to "Bearer SAME_ORIGIN_TOK",
                    "Content-Type" to "application/json"
                ),
                body = "{\"k\":\"v\"}".toByteArray(StandardCharsets.UTF_8),
                contentType = "application/json",
                providerType = "WEBDAV"
            )
        )
        val hop303 = sameOriginRecorded[1]
        assertEquals("GET", hop303.method)
        assertNull(hop303.body)
        assertNull(hop303.contentType)
        assertFalse(hop303.headers.keys.any { it.equals("Content-Type", ignoreCase = true) })
        assertEquals("Bearer SAME_ORIGIN_TOK", hop303.headers["Authorization"])

        // HTTPS -> HTTP downgrade redirect is blocked and recorded as blocked.
        val downgradeAudit = team.pharos.sync.network.NetworkAuditLogger()
        val downgradeClient = PharosHttpClient(
            allowlist = HostAllowlist(initialCustomWebDavHosts = setOf("dav.example.org")),
            auditLogger = downgradeAudit,
            consentProvider = { true },
            transport = {
                HttpResponse(
                    statusCode = 302,
                    headers = mapOf("Location" to listOf("http://dav.example.org/insecure")),
                    body = ByteArray(0)
                )
            }
        )
        try {
            downgradeClient.execute(
                HttpRequest(
                    method = "GET",
                    url = "https://dav.example.org/secure",
                    providerType = "WEBDAV"
                )
            )
            org.junit.Assert.fail("Expected HostNotAllowedException on HTTPS->HTTP redirect")
        } catch (_: HostNotAllowedException) {
            // Expected.
        }
        assertTrue(downgradeAudit.entries().last().blocked)
    }

    @Test
    fun oauthModelsAndPersistentAuditRedactIpv6HostsAndFragmentsInPaths() {
        val tokens = OAuthTokens("AT_SECRET", "RT_SECRET", 9_999L, "drive.appdata")
        val tokensText = tokens.toString()
        assertFalse(tokensText.contains("AT_SECRET"))
        assertFalse(tokensText.contains("RT_SECRET"))

        val pending = PendingAuthRequest(
            state = "STATE_SECRET",
            codeVerifier = "VERIFIER_SECRET",
            authorizeUrl = "https://accounts.google.com/o/oauth2/v2/auth?state=STATE_SECRET"
        )
        val pendingText = pending.toString()
        assertFalse(pendingText.contains("STATE_SECRET"))
        assertFalse(pendingText.contains("VERIFIER_SECRET"))
        assertFalse(pendingText.contains("accounts.google.com"))

        assertEquals(
            "[::1]",
            extractSafeHost("https://alice:hunter2@[::1]:8443/path?access_token=AT")
        )
        assertEquals(
            "[::1]",
            extractSafeHost("https://alice:hunter2@[::1]:8443/bad path?access_token=AT")
        )
        assertEquals(
            "[::1]",
            PersistentNetworkAudit.sanitizeHostForAudit("https://alice:hunter2@[::1]:8443/path?token=TK")
        )
        assertEquals(
            "/files/a.vcf",
            PersistentNetworkAudit.sanitizePathForAudit("https://alice:hunter2@dav.example.org/files/a.vcf#access_token=FRAG_SECRET")
        )
        assertEquals(
            "/path/file",
            PersistentNetworkAudit.sanitizePathForAudit("https://dav.example.org/path;TOKEN=MAT_UP/file")
        )
        assertEquals(
            "/<redacted>/file",
            PersistentNetworkAudit.sanitizePathForAudit("https://dav.example.org/path;token%3DMAT_ENC/file")
        )
    }

    @Test
    fun syncErrorFormatterBlocksOAuthTokensBareUserinfoAndPassphrasesWithoutBreakingProse() {
        val unknownEn = SyncErrorFormatter.format(SyncErrorCode.UNKNOWN, locale = Locale.ENGLISH)
        val sensitiveInputs = listOf(
            "Failed with OAuth y0_AgAAAA_secret_123",
            "Proxy rejected OAuth%20y0_AgAAAA_99",
            "Could not reach alice:hunter2@10.0.0.5:443",
            "Could not reach alice:s3cr3t@[2001:db8::1]:443",
            "Rejected passphrase=topsecretvalue",
            "Invalid private_key: MIIEvQIBADANBgkqhkiG9w0"
        )
        for (raw in sensitiveInputs) {
            assertFalse("Expected isSafeUserMessage=false for: $raw", SyncErrorFormatter.isSafeUserMessage(raw))
            val formatted = SyncErrorFormatter.formatSyncMessage(raw, locale = Locale.ENGLISH)
            assertEquals("Expected generic UNKNOWN fallback for: $raw", unknownEn, formatted)
        }

        val ruProse = SyncErrorFormatter.formatSyncMessage(
            raw = "Снимок синхронизации через SAF и OAuth защищён E2EE",
            locale = Locale.forLanguageTag("ru-RU")
        )
        assertTrue(SyncErrorFormatter.isSafeUserMessage(ruProse))
        assertFalse(ruProse.contains("OAuth", ignoreCase = true))
        assertTrue(ruProse.contains("вход в облако", ignoreCase = true))
    }

    private class RecordingSyncDao : SyncDao {
        val inserted = mutableListOf<NetworkAuditLogEntity>()
        override suspend fun insertAuditLog(entry: NetworkAuditLogEntity): Long {
            inserted.add(entry)
            return inserted.size.toLong()
        }

        override suspend fun pruneAuditLog(keepCount: Int): Int = 0
        override suspend fun clearAuditLog(): Int = 0
        override fun observeAuditLog(limit: Int): Flow<List<NetworkAuditLogEntity>> = emptyFlow()
        override suspend fun getRecentAuditLog(limit: Int): List<NetworkAuditLogEntity> = emptyList()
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
