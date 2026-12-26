package team.pharos.notes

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
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser
import team.pharos.notes.ui.NotesViewModel
import team.pharos.notes.ui.PharosNotesApp

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<PharosDeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleDeepLinkIntent(intent)
        }
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val notesViewModel: NotesViewModel = viewModel()

            PharosTheme(
                accent = PharosAppAccent.AMBER,
                mode = themeMode,
                dynamicColor = dynamicColor
            ) {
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
                        if (next) haptics.tick()
                    },
                    haptics = haptics,
                    pendingDeepLink = pendingDeepLink,
                    onDeepLinkConsumed = { pendingDeepLink = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val rawUri = intent?.dataString ?: return
        val parsed = runCatching { PharosDeepLinkParser.parse(rawUri) }.getOrNull() ?: return
        when (parsed) {
            is PharosDeepLink.OpenNote,
            is PharosDeepLink.CreateNote -> pendingDeepLink = parsed
            else -> Unit
        }
    }
}
