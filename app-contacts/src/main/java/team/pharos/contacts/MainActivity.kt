package team.pharos.contacts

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
import team.pharos.contacts.ui.ContactsViewModel
import team.pharos.contacts.ui.PharosContactsApp
import team.pharos.contacts.widget.FavoritesWidgetProvider
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser

class MainActivity : ComponentActivity() {
    private var initialContactId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        initialContactId = extractContactId(intent)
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
                    },
                    initialContactId = initialContactId
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractContactId(intent)?.let { contactId ->
            initialContactId = contactId
        }
    }

    private fun extractContactId(intent: Intent?): Long? {
        if (intent == null) return null
        val widgetContactId = intent
            .getLongExtra(FavoritesWidgetProvider.EXTRA_CONTACT_ID, -1L)
            .takeIf { it > 0L }
        if (widgetContactId != null) return widgetContactId

        val rawUri = intent.dataString ?: return null
        val deepLink = PharosDeepLinkParser.parse(rawUri) ?: return null
        return when (deepLink) {
            is PharosDeepLink.OpenContact ->
                deepLink.contactLookupOrId?.toLongOrNull()?.takeIf { it > 0L }
            is PharosDeepLink.CreateContact -> null
            else -> null
        }
    }
}
