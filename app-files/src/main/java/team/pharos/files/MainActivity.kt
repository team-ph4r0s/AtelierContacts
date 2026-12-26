package team.pharos.files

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
import team.pharos.files.ui.FilesViewModel
import team.pharos.files.ui.PharosFilesApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val filesViewModel: FilesViewModel = viewModel()

            PharosTheme(
                accent = PharosAppAccent.SLATE,
                mode = themeMode,
                dynamicColor = dynamicColor
            ) {
                PharosFilesApp(
                    viewModel = filesViewModel,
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
                    haptics = haptics
                )
            }
        }
    }
}
