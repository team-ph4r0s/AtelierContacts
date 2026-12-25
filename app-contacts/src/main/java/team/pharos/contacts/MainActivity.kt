package team.pharos.contacts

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
import team.pharos.contacts.ui.ContactsViewModel
import team.pharos.contacts.ui.PharosContactsApp
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val contactsViewModel: ContactsViewModel = viewModel()

            PharosTheme(
                accent = PharosAppAccent.COBALT,
                mode = themeMode,
                dynamicColor = dynamicColor
            ) {
                PharosContactsApp(
                    viewModel = contactsViewModel,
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
                    }
                )
            }
        }
    }
}
