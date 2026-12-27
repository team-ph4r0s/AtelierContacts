package team.pharos.messages

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale
import team.pharos.common.PharosStrictMode
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.MAX_URI_LENGTH
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser
import team.pharos.messages.ui.MessagesViewModel
import team.pharos.messages.ui.PharosMessagesApp

private val SMS_URI_SCHEMES = setOf("sms", "smsto", "mms", "mmsto")
private val SMS_INTENT_ACTIONS = setOf(
    Intent.ACTION_SEND,
    Intent.ACTION_SENDTO,
    Intent.ACTION_VIEW
)
private const val EXTRA_SMS_BODY = "sms_body"
private const val QUERY_PARAM_BODY = "body"
private const val MAX_PHONE_LENGTH = 128
private const val MAX_BODY_LENGTH = 10_000

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<DeepLinkEvent<PharosDeepLink>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            extractMessagesDeepLink(intent)?.let { link ->
                pendingDeepLink = DeepLinkEvent.next(link)
            }
        }
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val messagesViewModel: MessagesViewModel = viewModel()
            val uiState by messagesViewModel.uiState.collectAsStateWithLifecycle()
            val activeDeepLinkEvent = pendingDeepLink

            PharosTheme(
                accent = PharosAppAccent.COBALT,
                mode = themeMode,
                dynamicColor = dynamicColor,
                hapticsEnabled = hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = uiState.flagSecureEnabled)
                PharosMessagesApp(
                    viewModel = messagesViewModel,
                    themeMode = themeMode,
                    onThemeModeChange = { next ->
                        themeMode = next
                        prefs.themeMode = next
                        haptics.tick()
                    },
                    dynamicColor = dynamicColor,
                    onDynamicColorChange = { next ->
                        dynamicColor = next
                        prefs.dynamicColor = next
                        haptics.tick()
                    },
                    hapticsEnabled = hapticsEnabled,
                    onHapticsEnabledChange = { next ->
                        hapticsEnabled = next
                        prefs.hapticsEnabled = next
                        if (next) haptics.tick()
                    },
                    haptics = haptics,
                    pendingDeepLink = activeDeepLinkEvent?.link,
                    onDeepLinkConsumed = {
                        val eventId = activeDeepLinkEvent?.id
                        if (eventId != null && pendingDeepLink?.id == eventId) {
                            pendingDeepLink = null
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractMessagesDeepLink(intent)?.let { link ->
            pendingDeepLink = DeepLinkEvent.next(link)
        }
    }

    private fun extractMessagesDeepLink(intent: Intent?): PharosDeepLink? {
        if (intent == null) return null

        extractSmsSchemeDeepLink(intent)?.let { return it }

        val rawUri = intent.dataString?.takeIf { it.length <= MAX_URI_LENGTH } ?: return null
        val parsed = runCatching { PharosDeepLinkParser.parse(rawUri) }.getOrNull() ?: return null
        return when (parsed) {
            is PharosDeepLink.OpenSmsThread -> PharosDeepLink.OpenSmsThread(
                phoneOrThreadId = sanitizePhoneTarget(parsed.phoneOrThreadId)
            )
            is PharosDeepLink.ComposeSms -> PharosDeepLink.ComposeSms(
                phone = sanitizePhoneTarget(parsed.phone),
                body = sanitizeBody(parsed.body)
            )
            else -> null
        }
    }

    private fun extractSmsSchemeDeepLink(intent: Intent): PharosDeepLink? {
        val action = intent.action ?: return null
        if (action !in SMS_INTENT_ACTIONS) return null
        val data = intent.data ?: return null
        val scheme = data.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme !in SMS_URI_SCHEMES) return null

        val ssp = data.schemeSpecificPart.orEmpty()
        val queryIdx = ssp.indexOf('?')
        val rawAddress = if (queryIdx >= 0) ssp.substring(0, queryIdx) else ssp
        val rawQuery = if (queryIdx >= 0) ssp.substring(queryIdx + 1) else null

        val phone = extractSafeRecipient(rawAddress)
        val extraSmsBody = intent.getStringExtra(EXTRA_SMS_BODY)
        val extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val queryBody = extractQueryParam(rawQuery, QUERY_PARAM_BODY)
        val body = sanitizeBody(extraSmsBody)
            ?: sanitizeBody(extraText)
            ?: sanitizeBody(queryBody)

        return if (phone != null && body.isNullOrBlank()) {
            PharosDeepLink.OpenSmsThread(phoneOrThreadId = phone)
        } else if (phone != null || body != null) {
            PharosDeepLink.ComposeSms(phone = phone, body = body)
        } else {
            PharosDeepLink.ComposeSms()
        }
    }

    private fun extractSafeRecipient(rawAddress: String): String? {
        val decoded = runCatching { Uri.decode(rawAddress) }.getOrNull() ?: rawAddress
        val firstRecipient = decoded
            .split(',', ';')
            .firstOrNull { it.isNotBlank() }
            ?: return null
        return sanitizePhoneTarget(firstRecipient)
    }

    private fun extractQueryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrEmpty()) return null
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val rawKey = pair.substring(0, eqIdx)
            val decodedKey = runCatching { Uri.decode(rawKey) }.getOrNull() ?: continue
            if (decodedKey == key) {
                val rawValue = pair.substring(eqIdx + 1)
                return runCatching { Uri.decode(rawValue) }.getOrNull()
            }
        }
        return null
    }

    private fun sanitizePhoneTarget(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = buildString(minOf(raw.length, MAX_PHONE_LENGTH)) {
            for (ch in raw) {
                if (length >= MAX_PHONE_LENGTH) break
                if (ch >= ' ' && ch != '\u007F' && !isInvisibleBidiOrC1(ch) && ch != ',' && ch != ';') {
                    append(ch)
                }
            }
        }.trim()
        return cleaned.takeIf { it.isNotEmpty() }
    }

    private fun sanitizeBody(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = buildString(minOf(raw.length, MAX_BODY_LENGTH)) {
            for (ch in raw) {
                if (length >= MAX_BODY_LENGTH) break
                val allowedControl = ch == '\n' || ch == '\t'
                if (allowedControl || (ch >= ' ' && ch != '\u007F' && !isInvisibleBidiOrC1(ch))) {
                    append(ch)
                }
            }
        }.trimEnd()
        return cleaned.takeIf { it.isNotBlank() }
    }

    private fun isInvisibleBidiOrC1(ch: Char): Boolean =
        ch in '\u0080'..'\u009F' ||
            ch in '\u200B'..'\u200F' ||
            ch == '\u061C' ||
            ch in '\u202A'..'\u202E' ||
            ch in '\u2066'..'\u2069' ||
            ch == '\uFEFF'
}
