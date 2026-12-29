package team.pharos.sync.oauth

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.sync.network.HttpRequest
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.network.redactSensitiveUrlAndText
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Provider configuration for OAuth 2.0 Authorization Code flow with PKCE.
 *
 * Client IDs are supplied by the application build configuration; end users
 * never view or enter a Client ID.
 */
data class OAuthConfig(
    val providerKey: String,
    val clientId: String,
    val authEndpoint: String,
    val tokenEndpoint: String,
    val redirectUri: String,
    val scope: String,
    val providerType: String
)

/**
 * Ephemeral state generated for an in-flight OAuth PKCE authorization request.
 */
data class PendingAuthRequest(
    val state: String,
    val codeVerifier: String,
    val authorizeUrl: String
) {
    override fun toString(): String {
        return "PendingAuthRequest(state=<redacted>, codeVerifier=<redacted>, authorizeUrl=<redacted>)"
    }
}

class OAuthException(
    message: String,
    val errorCode: String? = null,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * Manages OAuth 2.0 PKCE authorization requests, browser sign-in launch via
 * Custom Tabs, CSRF-checked callback parsing, and token exchange/refresh over
 * [PharosHttpClient].
 */
class PharosOAuthManager(
    private val httpClient: PharosHttpClient,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    /**
     * Generates a fresh PKCE `code_verifier` / S256 `code_challenge`, CSRF
     * `state`, and authorization URL for [config].
     */
    fun buildAuthorizationRequest(config: OAuthConfig): PendingAuthRequest {
        require(config.clientId.isNotBlank()) { "OAuth client ID must not be blank" }
        require(config.authEndpoint.isNotBlank()) { "OAuth auth endpoint must not be blank" }
        require(config.redirectUri.isNotBlank()) { "OAuth redirect URI must not be blank" }
        requireHttpsEndpoint(config.authEndpoint, "authorization")

        val state = PkceUtils.generateState()
        val codeVerifier = PkceUtils.generateCodeVerifier()
        val codeChallenge = PkceUtils.generateCodeChallenge(codeVerifier)

        val params = LinkedHashMap<String, String>()
        params["response_type"] = "code"
        params["client_id"] = config.clientId
        params["redirect_uri"] = config.redirectUri
        if (config.scope.isNotBlank()) {
            params["scope"] = config.scope
        }
        params["state"] = state
        params["code_challenge"] = codeChallenge
        params["code_challenge_method"] = CODE_CHALLENGE_METHOD_S256

        if (config.providerType.equals(PROVIDER_GOOGLE_DRIVE, ignoreCase = true)) {
            params["access_type"] = "offline"
            params["prompt"] = "consent"
        }

        val query = encodeFormParameters(params)
        val separator = if ('?' in config.authEndpoint) "&" else "?"
        val authorizeUrl = "${config.authEndpoint}$separator$query"

        return PendingAuthRequest(
            state = state,
            codeVerifier = codeVerifier,
            authorizeUrl = authorizeUrl
        )
    }

    /**
     * Opens [authorizeUrl] in an Android Custom Tab, falling back safely to
     * [Intent.ACTION_VIEW] when no Custom Tabs provider is installed.
     */
    fun launchSignIn(context: Context, authorizeUrl: String) {
        requireHttpsEndpoint(authorizeUrl, "authorization")
        val uri = authorizeUrl.toUri()
        val customTabsIntent = CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()

        if (context !is Activity) {
            customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            customTabsIntent.launchUrl(context, uri)
        } catch (_: ActivityNotFoundException) {
            launchBrowserFallback(context, uri)
        } catch (_: SecurityException) {
            launchBrowserFallback(context, uri)
        }
    }

    /**
     * Validates the callback `state` in constant time and extracts either the
     * authorization `code` or a structured OAuth error.
     */
    fun extractAuthorizationCode(callbackUrl: String, expectedState: String): Result<String> {
        if (callbackUrl.isBlank()) {
            return Result.failure(OAuthException("Empty OAuth callback URL", errorCode = "invalid_callback"))
        }
        if (expectedState.isBlank()) {
            return Result.failure(OAuthException("Missing expected OAuth state", errorCode = "invalid_state"))
        }

        val uri = try {
            URI(callbackUrl)
        } catch (_: URISyntaxException) {
            return Result.failure(OAuthException("Malformed OAuth callback URL", errorCode = "invalid_callback"))
        }

        val rawQuery = uri.rawQuery
        if (rawQuery.isNullOrBlank()) {
            return Result.failure(OAuthException("Missing query parameters in OAuth callback", errorCode = "invalid_callback"))
        }

        val params = parseQueryParameters(rawQuery)
            .getOrElse { return Result.failure(it) }

        val actualState = params["state"]
        if (actualState.isNullOrEmpty() || !PkceUtils.constantTimeEquals(expectedState, actualState)) {
            return Result.failure(OAuthException("OAuth state validation failed", errorCode = "invalid_state"))
        }

        val error = params["error"]
        if (!error.isNullOrBlank()) {
            val safeError = redactSensitiveUrlAndText(
                error.replace(CONTROL_CHAR_REGEX, " ").trim()
            ).take(MAX_ERROR_CODE_LENGTH)
            val description = sanitizeErrorDescription(params["error_description"])
            val message = if (description != null) {
                "OAuth authorization failed ($safeError): $description"
            } else {
                "OAuth authorization failed ($safeError)"
            }
            return Result.failure(OAuthException(message, errorCode = safeError))
        }

        val code = params["code"]
        if (code.isNullOrBlank()) {
            return Result.failure(OAuthException("Missing authorization code in callback", errorCode = "missing_code"))
        }

        return Result.success(code)
    }

    /**
     * Exchanges an authorization [code] and its matching PKCE [codeVerifier]
     * for [OAuthTokens] through [PharosHttpClient].
     */
    suspend fun exchangeCodeForTokens(
        config: OAuthConfig,
        code: String,
        codeVerifier: String
    ): Result<OAuthTokens> {
        if (config.clientId.isBlank() || config.tokenEndpoint.isBlank() || config.redirectUri.isBlank()) {
            return Result.failure(OAuthException("Incomplete OAuth configuration", errorCode = "invalid_config"))
        }
        if (code.isBlank() || codeVerifier.isBlank()) {
            return Result.failure(OAuthException("Authorization code and verifier are required", errorCode = "invalid_request"))
        }

        val formParams = linkedMapOf(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to config.redirectUri,
            "client_id" to config.clientId,
            "code_verifier" to codeVerifier
        )

        return executeTokenRequest(
            config = config,
            formParams = formParams,
            fallbackRefreshToken = null
        )
    }

    /**
     * Refreshes an access token using [refreshToken] through [PharosHttpClient].
     *
     * Preserves [refreshToken] when the token server omits a rotated refresh
     * token from its response (as specified in RFC 6749 Section 6).
     */
    suspend fun refreshAccessToken(
        config: OAuthConfig,
        refreshToken: String
    ): Result<OAuthTokens> {
        if (config.clientId.isBlank() || config.tokenEndpoint.isBlank()) {
            return Result.failure(OAuthException("Incomplete OAuth configuration", errorCode = "invalid_config"))
        }
        if (refreshToken.isBlank()) {
            return Result.failure(OAuthException("Refresh token must not be blank", errorCode = "invalid_request"))
        }

        val formParams = linkedMapOf(
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken,
            "client_id" to config.clientId
        )

        return executeTokenRequest(
            config = config,
            formParams = formParams,
            fallbackRefreshToken = refreshToken
        )
    }

    private suspend fun executeTokenRequest(
        config: OAuthConfig,
        formParams: Map<String, String>,
        fallbackRefreshToken: String?
    ): Result<OAuthTokens> {
        var encodedBody: ByteArray? = null
        return try {
            requireHttpsEndpoint(config.tokenEndpoint, "token")
            encodedBody = encodeFormParameters(formParams).toByteArray(StandardCharsets.UTF_8)
            val request = HttpRequest(
                method = "POST",
                url = config.tokenEndpoint,
                headers = mapOf("Accept" to "application/json"),
                body = encodedBody,
                contentType = FORM_CONTENT_TYPE,
                providerType = config.providerType,
                followRedirects = false
            )
            val response = withContext(ioDispatcher) {
                httpClient.execute(request)
            }
            parseTokenResponse(response, fallbackRefreshToken)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            encodedBody?.fill(0)
        }
    }

    private fun parseTokenResponse(
        response: HttpResponse,
        fallbackRefreshToken: String?
    ): Result<OAuthTokens> {
        if (response.body.size > MAX_TOKEN_RESPONSE_BYTES) {
            return Result.failure(OAuthException("Token response exceeded maximum allowed size"))
        }

        val bodyText = String(response.body, StandardCharsets.UTF_8)
        val parsed = try {
            if (bodyText.isBlank()) emptyMap() else OAuthJsonCodec.parseFlatObject(bodyText)
        } catch (_: IllegalArgumentException) {
            return if (response.statusCode !in 200..299) {
                Result.failure(OAuthException("Token endpoint returned HTTP ${response.statusCode}"))
            } else {
                Result.failure(OAuthException("Malformed JSON in token response"))
            }
        }

        val errorCode = (parsed["error"] as? String)
            ?.filterNot { it.isISOControl() }
            ?.let(::redactSensitiveUrlAndText)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(MAX_ERROR_CODE_LENGTH)
        if (response.statusCode !in 200..299 || errorCode != null) {
            val description = sanitizeErrorDescription(parsed["error_description"] as? String)
            val message = buildString {
                append("Token request failed (HTTP ").append(response.statusCode).append(')')
                if (errorCode != null) {
                    append(": ").append(errorCode)
                }
                if (description != null) {
                    append(" - ").append(description)
                }
            }
            return Result.failure(OAuthException(message, errorCode = errorCode))
        }

        val accessToken = (parsed["access_token"] as? String)?.takeIf { it.isNotBlank() }
            ?: return Result.failure(OAuthException("Token response missing access_token"))

        val responseRefreshToken = (parsed["refresh_token"] as? String)?.takeIf { it.isNotBlank() }
        val refreshToken = responseRefreshToken ?: fallbackRefreshToken

        val expiresInSeconds = parseExpiresInSeconds(parsed["expires_in"])
            ?: return Result.failure(OAuthException("Token response contained invalid expires_in"))
        val expiresAtMillis = computeExpiryMillis(clockMillis(), expiresInSeconds)

        val scope = (parsed["scope"] as? String)?.takeIf { it.isNotBlank() }

        return Result.success(
            OAuthTokens(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtMillis = expiresAtMillis,
                scope = scope
            )
        )
    }

    private fun parseExpiresInSeconds(raw: Any?): Long? {
        return when (raw) {
            null -> DEFAULT_EXPIRES_IN_SECONDS
            is Long -> raw.takeIf { it >= 0L }
            is Double -> raw.takeIf { it.isFinite() && it >= 0.0 }?.toLong()
            is String -> raw.toLongOrNull()?.takeIf { it >= 0L }
            else -> null
        }
    }

    private fun computeExpiryMillis(nowMillis: Long, expiresInSeconds: Long): Long {
        val maxSeconds = (Long.MAX_VALUE - nowMillis.coerceAtLeast(0L)) / MILLIS_PER_SECOND
        val clampedSeconds = expiresInSeconds.coerceAtMost(maxSeconds)
        return nowMillis + clampedSeconds * MILLIS_PER_SECOND
    }

    private fun parseQueryParameters(rawQuery: String): Result<Map<String, String>> {
        val result = LinkedHashMap<String, String>()
        val pairs = rawQuery.split('&')
        for (pair in pairs) {
            if (pair.isEmpty()) continue
            val separatorIndex = pair.indexOf('=')
            val rawKey = if (separatorIndex >= 0) pair.substring(0, separatorIndex) else pair
            val rawValue = if (separatorIndex >= 0) pair.substring(separatorIndex + 1) else ""
            val key = decodeQueryComponent(rawKey)
                ?: return Result.failure(OAuthException("Malformed query key in callback", errorCode = "invalid_callback"))
            val value = decodeQueryComponent(rawValue)
                ?: return Result.failure(OAuthException("Malformed query value in callback", errorCode = "invalid_callback"))
            if (key in result) {
                return Result.failure(OAuthException("Duplicate parameter in OAuth callback", errorCode = "invalid_callback"))
            }
            result[key] = value
        }
        return Result.success(result)
    }

    private fun decodeQueryComponent(value: String): String? {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun encodeFormParameters(params: Map<String, String>): String {
        val charset = StandardCharsets.UTF_8.name()
        return params.entries.joinToString("&") { (key, value) ->
            val encodedKey = URLEncoder.encode(key, charset).replace("+", "%20")
            val encodedValue = URLEncoder.encode(value, charset).replace("+", "%20")
            "$encodedKey=$encodedValue"
        }
    }

    private fun launchBrowserFallback(context: Context, uri: Uri) {
        val fallbackIntent = Intent(Intent.ACTION_VIEW, uri)
        if (context !is Activity) {
            fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallbackIntent)
    }

    private fun requireHttpsEndpoint(url: String, label: String) {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            throw IllegalArgumentException("Malformed OAuth $label URL")
        }
        require(uri.rawUserInfo == null) {
            "OAuth $label URL must not contain userinfo"
        }
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "OAuth $label URL must use HTTPS"
        }
    }

    private fun sanitizeErrorDescription(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return redactSensitiveUrlAndText(raw.replace(CONTROL_CHAR_REGEX, " ").trim())
            .take(MAX_ERROR_DESCRIPTION_LENGTH)
            .ifEmpty { null }
    }

    companion object {
        const val PROVIDER_GOOGLE_DRIVE = "GOOGLE_DRIVE"
        const val PROVIDER_YANDEX_DISK = "YANDEX_DISK"

        const val GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        const val GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        const val GOOGLE_DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

        const val YANDEX_AUTH_ENDPOINT = "https://oauth.yandex.ru/authorize"
        const val YANDEX_TOKEN_ENDPOINT = "https://oauth.yandex.ru/token"
        const val YANDEX_DISK_APP_FOLDER_SCOPE = "cloud_api:disk.app_folder"

        private const val CODE_CHALLENGE_METHOD_S256 = "S256"
        private const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded; charset=utf-8"
        private const val DEFAULT_EXPIRES_IN_SECONDS = 3_600L
        private const val MILLIS_PER_SECOND = 1_000L
        private const val MAX_TOKEN_RESPONSE_BYTES = 64 * 1024
        private const val MAX_ERROR_CODE_LENGTH = 64
        private const val MAX_ERROR_DESCRIPTION_LENGTH = 200
        private val CONTROL_CHAR_REGEX = Regex("[\\r\\n\\t\\u0000-\\u001F]+")

        /**
         * Preset OAuth configuration for Google Drive appDataFolder sync.
         */
        fun googleDriveConfig(clientId: String, redirectUri: String): OAuthConfig {
            return OAuthConfig(
                providerKey = "google_drive",
                clientId = clientId,
                authEndpoint = GOOGLE_AUTH_ENDPOINT,
                tokenEndpoint = GOOGLE_TOKEN_ENDPOINT,
                redirectUri = redirectUri,
                scope = GOOGLE_DRIVE_APPDATA_SCOPE,
                providerType = PROVIDER_GOOGLE_DRIVE
            )
        }

        /**
         * Preset OAuth configuration for Yandex Disk app folder sync.
         */
        fun yandexDiskConfig(clientId: String, redirectUri: String): OAuthConfig {
            return OAuthConfig(
                providerKey = "yandex_disk",
                clientId = clientId,
                authEndpoint = YANDEX_AUTH_ENDPOINT,
                tokenEndpoint = YANDEX_TOKEN_ENDPOINT,
                redirectUri = redirectUri,
                scope = YANDEX_DISK_APP_FOLDER_SCOPE,
                providerType = PROVIDER_YANDEX_DISK
            )
        }
    }
}
