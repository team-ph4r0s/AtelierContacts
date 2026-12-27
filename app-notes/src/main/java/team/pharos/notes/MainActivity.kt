package team.pharos.notes

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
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
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser
import team.pharos.notes.ui.NotesViewModel
import team.pharos.notes.ui.PharosNotesApp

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
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            var screenProtectionEnabled by remember { mutableStateOf(prefs.screenProtectionEnabled) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val notesViewModel: NotesViewModel = viewModel()
            val hasUnlockedLockedNote by notesViewModel.hasUnlockedLockedNote.collectAsState()
            val currentDeepLinkEvent = pendingDeepLink

            PharosTheme(
                accent = PharosAppAccent.AMBER,
                mode = themeMode,
                dynamicColor = dynamicColor,
                hapticsEnabled = hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = screenProtectionEnabled || hasUnlockedLockedNote)
                PharosNotesApp(
                    viewModel = notesViewModel,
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
                        if (next) {
                            haptics.tick()
                        }
                    },
                    screenProtectionEnabled = screenProtectionEnabled,
                    onScreenProtectionChange = { next ->
                        screenProtectionEnabled = next
                        prefs.screenProtectionEnabled = next
                        haptics.tick()
                    },
                    haptics = haptics,
                    pendingDeepLink = currentDeepLinkEvent?.link,
                    onDeepLinkConsumed = {
                        val eventId = currentDeepLinkEvent?.id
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
        extractDeepLink(intent)?.let { link ->
            pendingDeepLink = DeepLinkEvent.next(link)
        }
    }

    private fun extractDeepLink(intent: Intent?): PharosDeepLink? {
        val rawUri = intent?.dataString ?: return null
        val parsed = runCatching { PharosDeepLinkParser.parse(rawUri) }.getOrNull() ?: return null
        return when (parsed) {
            is PharosDeepLink.OpenNote,
            is PharosDeepLink.CreateNote -> parsed
            else -> null
        }
    }
}
