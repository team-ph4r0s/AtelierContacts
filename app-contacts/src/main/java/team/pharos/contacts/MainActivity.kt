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
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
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
            val contactsViewModel: ContactsViewModel = viewModel()

            PharosTheme(
                accent = PharosAppAccent.COBALT,
                mode = themeMode,
                dynamicColor = dynamicColor,
                hapticsEnabled = hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = screenProtectionEnabled)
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
        val widgetContactId = intent
            .getLongExtra(FavoritesWidgetProvider.EXTRA_CONTACT_ID, -1L)
            .takeIf { it > 0L }
        if (widgetContactId != null) {
            return PharosDeepLink.OpenContact(contactLookupOrId = widgetContactId.toString())
        }

        val rawUri = intent.dataString ?: return null
        val deepLink = PharosDeepLinkParser.parse(rawUri) ?: return null
        return when (deepLink) {
            is PharosDeepLink.OpenContact -> deepLink
            is PharosDeepLink.CreateContact -> deepLink
            else -> null
        }
    }
}
