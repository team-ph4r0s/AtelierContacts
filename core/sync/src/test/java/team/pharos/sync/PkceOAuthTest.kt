package team.pharos.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.network.SyncConsentRequiredException
import team.pharos.sync.oauth.InMemoryTokenStore
import team.pharos.sync.oauth.OAuthException
import team.pharos.sync.oauth.OAuthJsonCodec
import team.pharos.sync.oauth.OAuthTokens
import team.pharos.sync.oauth.PharosOAuthManager
import team.pharos.sync.oauth.PkceUtils
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class PkceOAuthTest {

    @Test
    fun pkceMatchesRfc7636AppendixBVector() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

        assertEquals(expectedChallenge, PkceUtils.generateCodeChallenge(verifier))
    }

    @Test
    fun generateCodeVerifierProducesValidBase64UrlLengthAndCharset() {
        val base64UrlRegex = Regex("^[A-Za-z0-9_-]+$")

        val defaultVerifier = PkceUtils.generateCodeVerifier()
        assertEquals(43, defaultVerifier.length)
        assertTrue(base64UrlRegex.matches(defaultVerifier))

        val mediumVerifier = PkceUtils.generateCodeVerifier(byteLength = 64)
        assertEquals(86, mediumVerifier.length)
        assertTrue(base64UrlRegex.matches(mediumVerifier))

        val maxVerifier = PkceUtils.generateCodeVerifier(byteLength = 96)
        assertEquals(128, maxVerifier.length)
        assertTrue(base64UrlRegex.matches(maxVerifier))

        val secondVerifier = PkceUtils.generateCodeVerifier()
        assertNotEquals(defaultVerifier, secondVerifier)
    }

    @Test(expected = IllegalArgumentException::class)
    fun generateCodeVerifierRejectsTooShortByteLength() {
        PkceUtils.generateCodeVerifier(byteLength = 31)
    }

    @Test(expected = IllegalArgumentException::class)
    fun generateCodeVerifierRejectsTooLongByteLength() {
        PkceUtils.generateCodeVerifier(byteLength = 97)
    }

    @Test
    fun generateStateAndConstantTimeEqualsWorkCorrectly() {
        val stateA = PkceUtils.generateState()
        val stateB = PkceUtils.generateState()

        assertEquals(22, stateA.length)
        assertTrue(Regex("^[A-Za-z0-9_-]+$").matches(stateA))
        assertNotEquals(stateA, stateB)

        assertTrue(PkceUtils.constantTimeEquals(stateA, stateA))
        assertFalse(PkceUtils.constantTimeEquals(stateA, stateB))
        assertFalse(PkceUtils.constantTimeEquals("abc", "abcd"))
        assertFalse(PkceUtils.constantTimeEquals("", "a"))
        assertTrue(PkceUtils.constantTimeEquals("", ""))
    }

    @Test
    fun buildAuthorizationRequestIncludesPkceAndProviderSpecificParams() {
        val manager = PharosOAuthManager(httpClient = disabledClient())

        val googleConfig = PharosOAuthManager.googleDriveConfig(
            clientId = "google-app-client-id.apps.googleusercontent.com",
            redirectUri = "team.pharos.contacts:/oauth2redirect"
        )
        val googlePending = manager.buildAuthorizationRequest(googleConfig)
        val googleUri = URI(googlePending.authorizeUrl)
        val googleParams = parseQuery(googleUri.rawQuery)

        assertEquals("https", googleUri.scheme)
        assertEquals("accounts.google.com", googleUri.host)
        assertEquals("/o/oauth2/v2/auth", googleUri.path)
        assertEquals("code", googleParams["response_type"])
        assertEquals(googleConfig.clientId, googleParams["client_id"])
        assertEquals(googleConfig.redirectUri, googleParams["redirect_uri"])
        assertEquals(googleConfig.scope, googleParams["scope"])
        assertEquals(googlePending.state, googleParams["state"])
        assertEquals(
            PkceUtils.generateCodeChallenge(googlePending.codeVerifier),
            googleParams["code_challenge"]
        )
        assertEquals("S256", googleParams["code_challenge_method"])
        assertEquals("offline", googleParams["access_type"])
        assertEquals("consent", googleParams["prompt"])
        assertFalse(googlePending.toString().contains(googlePending.state))
        assertFalse(googlePending.toString().contains(googlePending.codeVerifier))

        val yandexConfig = PharosOAuthManager.yandexDiskConfig(
            clientId = "yandex-app-client-id",
            redirectUri = "team.pharos.contacts://oauth/yandex"
        )
        val yandexPending = manager.buildAuthorizationRequest(yandexConfig)
        val yandexUri = URI(yandexPending.authorizeUrl)
        val yandexParams = parseQuery(yandexUri.rawQuery)

        assertEquals("oauth.yandex.ru", yandexUri.host)
        assertEquals("/authorize", yandexUri.path)
        assertEquals("cloud_api:disk.app_folder", yandexParams["scope"])
        assertEquals("S256", yandexParams["code_challenge_method"])
        assertNull(yandexParams["access_type"])
        assertNull(yandexParams["prompt"])
    }

    @Test
    fun extractAuthorizationCodeValidatesCsrfStateAndErrors() {
        val manager = PharosOAuthManager(httpClient = disabledClient())
        val expectedState = PkceUtils.generateState()

        val success = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts://oauth/callback?code=auth-code-123&state=$expectedState",
            expectedState = expectedState
        )
        assertEquals("auth-code-123", success.getOrThrow())

        val mismatch = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts://oauth/callback?code=auth-code-123&state=wrong-state",
            expectedState = expectedState
        )
        assertTrue(mismatch.isFailure)
        assertEquals("invalid_state", (mismatch.exceptionOrNull() as OAuthException).errorCode)
        assertFalse(mismatch.exceptionOrNull()!!.message!!.contains(expectedState))

        val missingState = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts://oauth/callback?code=auth-code-123",
            expectedState = expectedState
        )
        assertTrue(missingState.isFailure)
        assertEquals("invalid_state", (missingState.exceptionOrNull() as OAuthException).errorCode)

        val oauthError = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts://oauth/callback?error=access_denied&error_description=User+cancelled&state=$expectedState",
            expectedState = expectedState
        )
        assertTrue(oauthError.isFailure)
        val errorEx = oauthError.exceptionOrNull() as OAuthException
        assertEquals("access_denied", errorEx.errorCode)
        assertTrue(errorEx.message!!.contains("User cancelled"))

        val spoofedError = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts://oauth/callback?error=access_denied&state=tampered",
            expectedState = expectedState
        )
        assertEquals("invalid_state", (spoofedError.exceptionOrNull() as OAuthException).errorCode)

        val duplicateCode = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts://oauth/callback?code=a&code=b&state=$expectedState",
            expectedState = expectedState
        )
        assertEquals("invalid_callback", (duplicateCode.exceptionOrNull() as OAuthException).errorCode)
    }

    @Test
    fun exchangeCodeForTokensPostsFormBodyAndParsesResponse() = runTest {
        val fixedNow = 1_700_000_000_000L
        var capturedRequest: HttpRequest? = null
        val auditLogger = NetworkAuditLogger()
        val client = PharosHttpClient(
            allowlist = HostAllowlist(),
            auditLogger = auditLogger,
            consentProvider = { true },
            transport = { request ->
                capturedRequest = request.copy(body = request.body?.copyOf())
                HttpResponse(
                    statusCode = 200,
                    headers = mapOf("Content-Type" to listOf("application/json")),
                    body = """
                        {
                          "access_token": "secret-access-token",
                          "refresh_token": "secret-refresh-token",
                          "expires_in": 3600,
                          "token_type": "Bearer",
                          "scope": "https://www.googleapis.com/auth/drive.appdata"
                        }
                    """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                )
            }
        )

        val manager = PharosOAuthManager(httpClient = client, clockMillis = { fixedNow })
        val config = PharosOAuthManager.googleDriveConfig(
            clientId = "client-123",
            redirectUri = "team.pharos.contacts:/oauth2redirect"
        )
        val verifier = PkceUtils.generateCodeVerifier()

        val result = manager.exchangeCodeForTokens(config, code = "code-xyz", codeVerifier = verifier)
        val tokens = result.getOrThrow()

        assertEquals("secret-access-token", tokens.accessToken)
        assertEquals("secret-refresh-token", tokens.refreshToken)
        assertEquals(fixedNow + 3_600_000L, tokens.expiresAtMillis)
        assertEquals("https://www.googleapis.com/auth/drive.appdata", tokens.scope)
        assertFalse(tokens.toString().contains("secret-access-token"))
        assertFalse(tokens.toString().contains("secret-refresh-token"))

        val req = capturedRequest!!
        assertEquals("POST", req.method)
        assertEquals("https://oauth2.googleapis.com/token", req.url)
        assertEquals("application/x-www-form-urlencoded; charset=utf-8", req.contentType)
        assertEquals("GOOGLE_DRIVE", req.providerType)

        val form = parseQuery(String(req.body!!, StandardCharsets.UTF_8))
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("code-xyz", form["code"])
        assertEquals(config.redirectUri, form["redirect_uri"])
        assertEquals(config.clientId, form["client_id"])
        assertEquals(verifier, form["code_verifier"])

        val auditLog = auditLogger.entries().joinToString("\n")
        assertFalse(auditLog.contains("code-xyz"))
        assertFalse(auditLog.contains(verifier))
        assertFalse(auditLog.contains("secret-access-token"))
        assertFalse(auditLog.contains("secret-refresh-token"))
    }

    @Test
    fun refreshAccessTokenPreservesOldRefreshTokenAndHandlesRotationAndErrors() = runTest {
        val fixedNow = 1_700_000_000_000L
        val requests = mutableListOf<HttpRequest>()
        var nextResponse = HttpResponse(
            statusCode = 200,
            headers = emptyMap(),
            body = """{"access_token":"new-access","expires_in":1800}""".toByteArray(StandardCharsets.UTF_8)
        )
        val client = PharosHttpClient(
            allowlist = HostAllowlist(),
            consentProvider = { true },
            transport = { request ->
                requests.add(request.copy(body = request.body?.copyOf()))
                nextResponse
            }
        )
        val manager = PharosOAuthManager(httpClient = client, clockMillis = { fixedNow })
        val config = PharosOAuthManager.yandexDiskConfig(
            clientId = "yandex-client",
            redirectUri = "team.pharos.contacts://oauth/yandex"
        )

        val preserved = manager.refreshAccessToken(config, refreshToken = "original-refresh").getOrThrow()
        assertEquals("new-access", preserved.accessToken)
        assertEquals("original-refresh", preserved.refreshToken)
        assertEquals(fixedNow + 1_800_000L, preserved.expiresAtMillis)
        val form = parseQuery(String(requests.last().body!!, StandardCharsets.UTF_8))
        assertEquals("refresh_token", form["grant_type"])
        assertEquals("original-refresh", form["refresh_token"])
        assertEquals("yandex-client", form["client_id"])

        nextResponse = HttpResponse(
            statusCode = 200,
            headers = emptyMap(),
            body = """{"access_token":"rotated-access","refresh_token":"rotated-refresh","expires_in":3600}"""
                .toByteArray(StandardCharsets.UTF_8)
        )
        val rotated = manager.refreshAccessToken(config, refreshToken = "original-refresh").getOrThrow()
        assertEquals("rotated-access", rotated.accessToken)
        assertEquals("rotated-refresh", rotated.refreshToken)

        nextResponse = HttpResponse(
            statusCode = 400,
            headers = emptyMap(),
            body = """{"error":"invalid_grant","error_description":"Token revoked"}"""
                .toByteArray(StandardCharsets.UTF_8)
        )
        val failure = manager.refreshAccessToken(config, refreshToken = "original-refresh")
        assertTrue(failure.isFailure)
        val ex = failure.exceptionOrNull() as OAuthException
        assertEquals("invalid_grant", ex.errorCode)
        assertTrue(ex.message!!.contains("Token revoked"))
    }

    @Test
    fun exchangeRespectsPharosHttpClientConsentGate() = runTest {
        val manager = PharosOAuthManager(httpClient = disabledClient())
        val config = PharosOAuthManager.googleDriveConfig("client-1", "team.pharos.contacts:/cb")
        val result = manager.exchangeCodeForTokens(
            config = config,
            code = "code-1",
            codeVerifier = PkceUtils.generateCodeVerifier()
        )
        assertTrue(result.exceptionOrNull() is SyncConsentRequiredException)
    }

    @Test
    fun isExpiredRespectsSkewAndAvoidsOverflow() {
        val tokens = OAuthTokens(
            accessToken = "tok",
            refreshToken = "ref",
            expiresAtMillis = 1_000_000L
        )
        assertFalse(tokens.isExpired(nowMillis = 939_999L, skewMillis = 60_000L))
        assertTrue(tokens.isExpired(nowMillis = 940_000L, skewMillis = 60_000L))
        assertTrue(tokens.isExpired(nowMillis = 999_000L, skewMillis = 60_000L))
        assertTrue(tokens.isExpired(nowMillis = 1_000_000L, skewMillis = 0L))
        assertFalse(tokens.isExpired(nowMillis = 999_999L, skewMillis = 0L))

        val farFuture = tokens.copy(expiresAtMillis = Long.MAX_VALUE)
        assertFalse(farFuture.isExpired(nowMillis = 1_700_000_000_000L, skewMillis = 60_000L))
    }

    @Test
    fun inMemoryTokenStoreAndJsonCodecRoundTrip() {
        val store = InMemoryTokenStore()
        val original = OAuthTokens(
            accessToken = "tok\"\\with\nchars\u00e9",
            refreshToken = null,
            expiresAtMillis = 1_700_003_600_000L,
            scope = "cloud_api:disk.app_folder"
        )

        assertNull(store.load("yandex_disk"))
        store.save("yandex_disk", original)
        assertEquals(original, store.load("yandex_disk"))

        val encoded = OAuthJsonCodec.encodeTokens(original)
        val decoded = OAuthJsonCodec.decodeTokens(encoded)
        assertEquals(original, decoded)

        store.clear("yandex_disk")
        assertNull(store.load("yandex_disk"))
    }

    @Test
    fun redirectUriAndCallbackEnforceRfc8252LoopbackCustomSchemeAndBinding() = runTest {
        val manager = PharosOAuthManager(httpClient = disabledClient())
        val validRedirects = listOf(
            "team.pharos.contacts:/oauth2redirect",
            "team.pharos.contacts://oauth/callback",
            "pharos-sync://callback",
            "https://pharos.example.org/oauth/callback",
            "http://127.0.0.1:8080/callback",
            "http://127.0.0.1/callback",
            "http://[::1]:8080/callback"
        )
        for (uri in validRedirects) {
            assertTrue("Expected safe redirect URI: $uri", PharosOAuthManager.isSafeRedirectUri(uri))
        }

        val unsafeRedirects = listOf(
            "",
            "http://evil.example.org/callback",
            "http://localhost:8080/callback",
            "javascript:alert(1)",
            "javascript://evil.example/%0aalert(1)",
            "file:///etc/passwd",
            "content://team.pharos.provider/secret",
            "intent://callback#Intent;scheme=https;end",
            "android-app://com.evil.app/cb",
            "custom://callback",
            "https://user:pass@pharos.example.org/cb",
            "https://pharos.example.org/cb?extra=1",
            "https://pharos.example.org/cb#frag",
            "team.pharos.contacts:/cb#frag",
            "https://pharos.example.org./cb"
        )
        for (uri in unsafeRedirects) {
            assertFalse("Expected unsafe redirect URI to be rejected: $uri", PharosOAuthManager.isSafeRedirectUri(uri))
            val badConfig = PharosOAuthManager.googleDriveConfig("client-1", uri)
            var threw = false
            try {
                manager.buildAuthorizationRequest(badConfig)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected buildAuthorizationRequest to reject: $uri", threw)

            val exchangeResult = manager.exchangeCodeForTokens(
                config = badConfig,
                code = "code-1",
                codeVerifier = PkceUtils.generateCodeVerifier()
            )
            assertTrue("Expected exchangeCodeForTokens to fail for: $uri", exchangeResult.isFailure)
            assertEquals("invalid_config", (exchangeResult.exceptionOrNull() as OAuthException).errorCode)
        }

        val state = PkceUtils.generateState()
        assertEquals(
            "code-custom",
            manager.extractAuthorizationCode(
                callbackUrl = "team.pharos.contacts://oauth/callback?code=code-custom&state=$state",
                expectedState = state,
                expectedRedirectUri = "team.pharos.contacts://oauth/callback"
            ).getOrThrow()
        )
        assertEquals(
            "code-v4",
            manager.extractAuthorizationCode(
                callbackUrl = "http://127.0.0.1:49152/cb?code=code-v4&state=$state",
                expectedState = state,
                expectedRedirectUri = "http://127.0.0.1/cb"
            ).getOrThrow()
        )
        assertEquals(
            "code-v6",
            manager.extractAuthorizationCode(
                callbackUrl = "http://[::1]:54321/cb?code=code-v6&state=$state",
                expectedState = state,
                expectedRedirectUri = "http://[::1]/cb"
            ).getOrThrow()
        )

        val mismatchedPort = manager.extractAuthorizationCode(
            callbackUrl = "http://127.0.0.1:9999/cb?code=code-v4&state=$state",
            expectedState = state,
            expectedRedirectUri = "http://127.0.0.1:8080/cb"
        )
        assertEquals("invalid_callback", (mismatchedPort.exceptionOrNull() as OAuthException).errorCode)

        val mismatchedScheme = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.other://oauth/callback?code=code-1&state=$state",
            expectedState = state,
            expectedRedirectUri = "team.pharos.contacts://oauth/callback"
        )
        assertEquals("invalid_callback", (mismatchedScheme.exceptionOrNull() as OAuthException).errorCode)

        val cleartextCallback = manager.extractAuthorizationCode(
            callbackUrl = "http://evil.example/cb?code=code-1&state=$state",
            expectedState = state
        )
        assertEquals("invalid_callback", (cleartextCallback.exceptionOrNull() as OAuthException).errorCode)

        val fragmentCallback = manager.extractAuthorizationCode(
            callbackUrl = "team.pharos.contacts://oauth/callback?code=code-1&state=$state#frag",
            expectedState = state
        )
        assertEquals("invalid_callback", (fragmentCallback.exceptionOrNull() as OAuthException).errorCode)
    }

    private fun disabledClient(): PharosHttpClient {
        return PharosHttpClient(
            allowlist = HostAllowlist(),
            consentProvider = { false },
            transport = { HttpResponse(500, emptyMap(), ByteArray(0)) }
        )
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        return rawQuery.split('&')
            .filter { it.isNotEmpty() }
            .associate { pair ->
                val idx = pair.indexOf('=')
                val key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
                key to value
            }
    }
}
