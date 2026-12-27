package team.pharos.dialer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import team.pharos.common.PharosStrictMode
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.dialer.ui.DialerViewModel
import team.pharos.dialer.ui.PharosDialerApp
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<DeepLinkEvent<PharosDeepLink>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            extractDeepLink(intent)?.let { link ->
                pendingDeepLink = DeepLinkEvent.next(link)
            }
        }
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var screenProtectionEnabled by remember { mutableStateOf(prefs.screenProtectionEnabled) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val dialerViewModel: DialerViewModel = viewModel()

            PharosTheme(
                accent = PharosAppAccent.EMERALD,
                mode = themeMode,
                dynamicColor = dynamicColor,
                hapticsEnabled = hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = screenProtectionEnabled)
                PharosDialerApp(
                    viewModel = dialerViewModel,
                    themeMode = themeMode,
                    onThemeModeChange = { next ->
                        themeMode = next
                        prefs.themeMode = next
                        haptics.tick()
                    },
                    hapticsEnabled = hapticsEnabled,
                    onHapticsEnabledChange = { next ->
                        hapticsEnabled = next
                        prefs.hapticsEnabled = next
                        if (next) {
                            haptics.tick()
                        }
                    },
                    dynamicColor = dynamicColor,
                    onDynamicColorChange = { next ->
                        dynamicColor = next
                        prefs.dynamicColor = next
                        haptics.tick()
                    },
                    screenProtectionEnabled = screenProtectionEnabled,
                    onScreenProtectionChange = { next ->
                        screenProtectionEnabled = next
                        prefs.screenProtectionEnabled = next
                        haptics.tick()
                    },
                    deepLinkEvent = pendingDeepLink,
                    onDeepLinkConsumed = { eventId ->
                        if (pendingDeepLink?.id == eventId) {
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
        extractDeepLink(intent)?.let { link ->
            pendingDeepLink = DeepLinkEvent.next(link)
        }
    }

    private fun extractDeepLink(intent: Intent?): PharosDeepLink? {
        if (intent == null) return null
        extractTelNumber(intent)?.let { number ->
            return PharosDeepLink.DialNumber(phone = number)
        }

        val rawUri = intent.dataString ?: return null
        val deepLink = PharosDeepLinkParser.parse(rawUri) ?: return null
        return when (deepLink) {
            is PharosDeepLink.DialNumber -> {
                sanitizeDialablePhone(deepLink.phone)?.let { sanitized ->
                    PharosDeepLink.DialNumber(phone = sanitized)
                }
            }
            is PharosDeepLink.OpenRecordings -> {
                PharosDeepLink.OpenRecordings(
                    filterPhone = sanitizePhoneFilter(deepLink.filterPhone)
                )
            }
            else -> null
        }
    }

    private fun extractTelNumber(intent: Intent): String? {
        val action = intent.action
        if (action != Intent.ACTION_DIAL && action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null
        if (!data.scheme.equals("tel", ignoreCase = true)) return null
        val raw = data.schemeSpecificPart ?: return null
        return sanitizeDialablePhone(raw)
    }

    private fun sanitizePhoneFilter(raw: String?): String? {
        if (raw == null) return null
        val sanitized = buildString(raw.length) {
            for (ch in raw) {
                if (!PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch)) append(ch)
            }
        }.trim()
        if (sanitized.isEmpty()) return null
        return if (sanitized.length <= MAX_PHONE_FILTER_LENGTH) {
            sanitized
        } else {
            val end = if (Character.isHighSurrogate(sanitized[MAX_PHONE_FILTER_LENGTH - 1])) {
                MAX_PHONE_FILTER_LENGTH - 1
            } else {
                MAX_PHONE_FILTER_LENGTH
            }
            sanitized.substring(0, end).trimEnd().takeIf { it.isNotEmpty() }
        }
    }

    private fun sanitizeDialablePhone(raw: String): String? {
        val sanitized = buildString(raw.length) {
            for (ch in raw) {
                if (ch in '0'..'9' || ch == '+') {
                    append(ch)
                }
            }
        }
        return sanitized.take(MAX_PHONE_FILTER_LENGTH).takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val MAX_PHONE_FILTER_LENGTH = 128
    }
}
