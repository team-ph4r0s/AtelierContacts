package team.pharos.suite

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import team.pharos.common.PharosStrictMode
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.suite.ui.PharosSuiteApp
import team.pharos.suite.ui.SuiteTab
import team.pharos.suite.ui.SuiteViewModel

class MainActivity : ComponentActivity() {
    private var pendingDeepLinkAppId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingDeepLinkAppId = parseDeepLinkAppId(intent)
        }
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            var screenProtectionEnabled by remember { mutableStateOf(prefs.screenProtectionEnabled) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val suiteViewModel: SuiteViewModel = viewModel()

            val deepLinkAppId = pendingDeepLinkAppId
            LaunchedEffect(deepLinkAppId) {
                if (deepLinkAppId != null) {
                    suiteViewModel.setActiveTab(SuiteTab.CATALOG)
                    suiteViewModel.selectApp(deepLinkAppId)
                    pendingDeepLinkAppId = null
                }
            }

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                suiteViewModel.refreshInstalled()
            }

            PharosTheme(
                accent = PharosAppAccent.BEACON,
                mode = themeMode,
                dynamicColor = dynamicColor,
                hapticsEnabled = hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = screenProtectionEnabled)
                PharosSuiteApp(
                    viewModel = suiteViewModel,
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
                    screenProtectionEnabled = screenProtectionEnabled,
                    onScreenProtectionChange = { next ->
                        screenProtectionEnabled = next
                        prefs.screenProtectionEnabled = next
                        haptics.tick()
                    },
                    haptics = haptics
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLinkAppId = parseDeepLinkAppId(intent)
    }

    private fun parseDeepLinkAppId(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        if (!uri.scheme.equals(DEEP_LINK_SCHEME, ignoreCase = true)) return null
        if (!uri.host.equals(DEEP_LINK_HOST_APP, ignoreCase = true)) return null
        val segments = uri.pathSegments
        if (segments.size != 1) return null
        val appId = segments[0]
        return if (SuiteCatalog.byId(appId) != null) appId else null
    }

    companion object {
        private const val DEEP_LINK_SCHEME = "pharos-suite"
        private const val DEEP_LINK_HOST_APP = "app"
    }
}
