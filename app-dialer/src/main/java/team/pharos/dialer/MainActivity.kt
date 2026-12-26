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
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.dialer.ui.DialerViewModel
import team.pharos.dialer.ui.PharosDialerApp
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser

class MainActivity : ComponentActivity() {
    private var initialDialNumber by mutableStateOf<String?>(null)
    private var initialOpenRecordings by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            applyIncomingIntent(intent)
        }
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val dialerViewModel: DialerViewModel = viewModel()

            PharosTheme(
                accent = PharosAppAccent.EMERALD,
                mode = themeMode,
                dynamicColor = dynamicColor
            ) {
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
                    initialDialNumber = initialDialNumber,
                    onInitialDialConsumed = { initialDialNumber = null },
                    initialOpenRecordings = initialOpenRecordings,
                    onInitialOpenRecordingsConsumed = { initialOpenRecordings = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIncomingIntent(intent)
    }

    private fun applyIncomingIntent(intent: Intent?) {
        if (intent == null) return
        extractTelNumber(intent)?.let { number ->
            initialDialNumber = number
            return
        }

        val rawUri = intent.dataString ?: return
        val deepLink = PharosDeepLinkParser.parse(rawUri) ?: return
        when (deepLink) {
            is PharosDeepLink.DialNumber -> {
                sanitizeDialablePhone(deepLink.phone)?.let { sanitized ->
                    initialDialNumber = sanitized
                }
            }
            is PharosDeepLink.OpenRecordings -> {
                initialOpenRecordings = true
            }
            else -> Unit
        }
    }

    private fun extractTelNumber(intent: Intent): String? {
        val action = intent.action
        if (action != Intent.ACTION_DIAL && action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null
        if (!data.scheme.equals("tel", ignoreCase = true)) return null
        val raw = data.schemeSpecificPart ?: return null
        val sanitized = buildString(raw.length) {
            for (ch in raw) {
                if (ch >= ' ' && ch != '\u007F') append(ch)
            }
        }.trim()
        return sanitized.takeIf { it.isNotEmpty() }
    }

    private fun sanitizeDialablePhone(raw: String): String? {
        val sanitized = buildString(raw.length) {
            for (ch in raw) {
                if (ch in '0'..'9' || ch == '+' || ch == '*' || ch == '#') {
                    append(ch)
                }
            }
        }
        return sanitized.takeIf { it.isNotEmpty() }
    }
}
