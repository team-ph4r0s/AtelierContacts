package team.pharos.contacts

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import java.security.MessageDigest
import java.util.Locale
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
import team.pharos.interop.MAX_URI_LENGTH
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser

internal const val MAX_INCOMING_CONTACTS_URI_LENGTH: Int = MAX_URI_LENGTH
internal const val MAX_INCOMING_CONTACT_ID_LENGTH: Int = 128
internal const val MAX_INCOMING_CONTACT_NAME_LENGTH: Int = 120
internal const val MAX_INCOMING_CONTACT_PHONE_LENGTH: Int = 64
internal const val MAX_INCOMING_RAW_EXTRA_SCAN_CHARS: Int = 16_384
internal const val CONTACTS_INTENT_DEDUP_WINDOW_MS: Long = 1_500L

private const val CONTACTS_UNIFIED_PREFIX = "pharos://contacts/"
private const val CONTACTS_APP_SCHEME_PREFIX = "pharos-contacts://"
private const val CONTACTS_PREFIX_CHECK_LEN = 18

private const val STATE_LAUNCH_INTENT_CONSUMED = "pharos_contacts_launch_intent_consumed"
private const val STATE_LAST_INTENT_FINGERPRINT = "pharos_contacts_last_intent_fp"
private const val STATE_LAST_INTENT_ELAPSED_MS = "pharos_contacts_last_intent_elapsed_ms"
private const val STATE_HIGHEST_EVENT_ID = "pharos_contacts_highest_event_id"
private const val STATE_PENDING_EVENT_ID = "pharos_contacts_pending_event_id"
private const val STATE_PENDING_LINK_KIND = "pharos_contacts_pending_link_kind"
private const val STATE_PENDING_CONTACT_ID = "pharos_contacts_pending_contact_id"
private const val STATE_PENDING_CONTACT_PHONE = "pharos_contacts_pending_contact_phone"
private const val STATE_PENDING_CONTACT_NAME = "pharos_contacts_pending_contact_name"
private const val LINK_KIND_OPEN = "open"
private const val LINK_KIND_CREATE = "create"
private const val HEX_DIGITS = "0123456789abcdef"

internal fun sanitizeContactDeepLinkExtra(
    raw: String?,
    maxLength: Int = MAX_INCOMING_CONTACT_NAME_LENGTH
): String? {
    if (raw.isNullOrEmpty() || maxLength <= 0) return null
    val scanLimit = minOf(raw.length, maxOf(maxLength * 4, MAX_INCOMING_RAW_EXTRA_SCAN_CHARS))
    val out = StringBuilder(minOf(scanLimit, maxLength))
    var pendingSpace = false
    var i = 0
    while (i < scanLimit && out.length < maxLength) {
        val ch = raw[i]
        when {
            ch == '\r' || ch == '\n' || ch == '\t' ||
                ch == '\u2028' || ch == '\u2029' || ch.isWhitespace() -> {
                if (out.isNotEmpty()) {
                    pendingSpace = true
                }
                i++
            }
            PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch) -> i++
            Character.isHighSurrogate(ch) -> {
                if (i + 1 < scanLimit && Character.isLowSurrogate(raw[i + 1])) {
                    val needed = (if (pendingSpace) 1 else 0) + 2
                    if (out.length + needed > maxLength) break
                    if (pendingSpace) {
                        out.append(' ')
                        pendingSpace = false
                    }
                    out.append(ch)
                    out.append(raw[i + 1])
                    i += 2
                } else {
                    i++
                }
            }
            Character.isLowSurrogate(ch) -> i++
            else -> {
                val needed = if (pendingSpace) 2 else 1
                if (out.length + needed > maxLength) break
                if (pendingSpace) {
                    out.append(' ')
                    pendingSpace = false
                }
                out.append(ch)
                i++
            }
        }
    }
    return out.toString().trimEnd().takeIf { it.isNotEmpty() }
}

internal fun sanitizeIncomingContactPhone(raw: String?): String? {
    if (raw.isNullOrEmpty()) return null
    val scanLimit = minOf(raw.length, MAX_INCOMING_RAW_EXTRA_SCAN_CHARS)
    val out = StringBuilder(minOf(scanLimit, MAX_INCOMING_CONTACT_PHONE_LENGTH))
    var pendingSpace = false
    var digitCount = 0
    var seenPlus = false
    for (i in 0 until scanLimit) {
        val ch = raw[i]
        when {
            PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch) -> Unit
            ch == '\r' || ch == '\n' || ch == '\t' ||
                ch == '\u2028' || ch == '\u2029' || ch.isWhitespace() || ch == '\u00A0' -> {
                if (out.isNotEmpty()) {
                    pendingSpace = true
                }
            }
            ch == '+' -> {
                if (seenPlus || out.isNotEmpty()) return null
                if (out.length >= MAX_INCOMING_CONTACT_PHONE_LENGTH) break
                seenPlus = true
                out.append(ch)
            }
            ch in '0'..'9' -> {
                val needed = if (pendingSpace) 2 else 1
                if (out.length + needed > MAX_INCOMING_CONTACT_PHONE_LENGTH) break
                if (pendingSpace) {
                    out.append(' ')
                    pendingSpace = false
                }
                out.append(ch)
                digitCount++
            }
            ch == '-' || ch == '(' || ch == ')' || ch == '.' ||
                ch in '\u2010'..'\u2015' || ch == '\u2212' -> {
                val needed = if (pendingSpace) 2 else 1
                if (out.length + needed > MAX_INCOMING_CONTACT_PHONE_LENGTH) break
                if (pendingSpace) {
                    out.append(' ')
                    pendingSpace = false
                }
                out.append(ch)
            }
            else -> return null
        }
    }
    if (digitCount == 0) return null
    return out.toString().trimEnd().takeIf { it.isNotEmpty() }
}

internal fun sanitizeIncomingContactLookupOrId(raw: String?): String? {
    val cleaned = sanitizeContactDeepLinkExtra(
        raw = raw,
        maxLength = MAX_INCOMING_CONTACT_ID_LENGTH
    ) ?: return null
    if (cleaned.any(Char::isWhitespace)) return null
    if (cleaned.contains('/') || cleaned.contains('\\') || cleaned.contains('?') || cleaned.contains('#')) {
        return null
    }
    if (cleaned.contains("..")) return null
    return cleaned
}

internal fun parseWidgetContactId(rawId: Long): PharosDeepLink.OpenContact? =
    rawId.takeIf { it > 0L }?.let { PharosDeepLink.OpenContact(contactLookupOrId = it.toString()) }

internal fun sanitizeContactsDeepLink(link: PharosDeepLink): PharosDeepLink? = when (link) {
    is PharosDeepLink.OpenContact -> {
        val rawId = link.contactLookupOrId
        if (rawId == null) {
            PharosDeepLink.OpenContact(contactLookupOrId = null)
        } else {
            val safeId = sanitizeIncomingContactLookupOrId(rawId) ?: return null
            PharosDeepLink.OpenContact(contactLookupOrId = safeId)
        }
    }

    is PharosDeepLink.CreateContact -> {
        val hadInput = link.phone != null || link.name != null
        val safePhone = sanitizeIncomingContactPhone(link.phone)
        val safeName = sanitizeContactDeepLinkExtra(
            raw = link.name,
            maxLength = MAX_INCOMING_CONTACT_NAME_LENGTH
        )
        if (hadInput && safePhone == null && safeName == null) {
            null
        } else {
            PharosDeepLink.CreateContact(phone = safePhone, name = safeName)
        }
    }

    else -> null
}

internal fun parseSafeContactsDeepLink(rawUri: String?): PharosDeepLink? {
    if (rawUri.isNullOrBlank() || rawUri.length > MAX_INCOMING_CONTACTS_URI_LENGTH) return null
    if (rawUri.contains('#') || rawUri.any(PharosDeepLinkParser::isUnsafeControlOrBidiChar)) {
        return null
    }
    val lowerPrefix = rawUri.take(CONTACTS_PREFIX_CHECK_LEN).lowercase(Locale.ROOT)
    val hasAllowedPrefix =
        lowerPrefix.startsWith(CONTACTS_UNIFIED_PREFIX) ||
            lowerPrefix.startsWith(CONTACTS_APP_SCHEME_PREFIX)
    if (!hasAllowedPrefix) return null
    val parsed = runCatching { PharosDeepLinkParser.parse(rawUri) }.getOrNull() ?: return null
    return sanitizeContactsDeepLink(parsed)
}

internal fun buildContactsDeepLinkFingerprint(link: PharosDeepLink): String {
    val canonical = buildString {
        when (link) {
            is PharosDeepLink.OpenContact -> {
                append(LINK_KIND_OPEN)
                appendLengthPrefixedField(link.contactLookupOrId)
            }
            is PharosDeepLink.CreateContact -> {
                append(LINK_KIND_CREATE)
                appendLengthPrefixedField(link.phone)
                appendLengthPrefixedField(link.name)
            }
            else -> {
                append("other")
                appendLengthPrefixedField(link.app.id)
                appendLengthPrefixedField(link::class.java.simpleName)
            }
        }
    }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(canonical.toByteArray(Charsets.UTF_8))
    val hex = StringBuilder(digest.size * 2)
    for (byte in digest) {
        val value = byte.toInt() and 0xFF
        hex.append(HEX_DIGITS[value ushr 4])
        hex.append(HEX_DIGITS[value and 0x0F])
    }
    return hex.toString()
}

private fun StringBuilder.appendLengthPrefixedField(value: String?) {
    append('|')
    if (value == null) {
        append('-')
    } else {
        append(value.length).append(':').append(value)
    }
}

internal class IncomingContactsIntentGuard(
    private val dedupWindowMs: Long = CONTACTS_INTENT_DEDUP_WINDOW_MS
) {
    var launchIntentConsumed: Boolean = false
        private set
    var lastFingerprint: String? = null
        private set
    var lastConsumedElapsedMs: Long = -1L
        private set

    fun restore(
        launchIntentConsumed: Boolean,
        lastFingerprint: String?,
        lastConsumedElapsedMs: Long
    ) {
        this.launchIntentConsumed = launchIntentConsumed
        this.lastFingerprint = lastFingerprint
        this.lastConsumedElapsedMs = lastConsumedElapsedMs
    }

    fun shouldAcceptLaunchIntent(
        hasSavedInstanceState: Boolean,
        isLaunchedFromHistory: Boolean,
        link: PharosDeepLink?,
        nowElapsedMs: Long
    ): Boolean {
        if (hasSavedInstanceState || launchIntentConsumed) {
            launchIntentConsumed = true
            return false
        }
        launchIntentConsumed = true
        if (isLaunchedFromHistory || link == null) {
            return false
        }
        lastFingerprint = buildContactsDeepLinkFingerprint(link)
        lastConsumedElapsedMs = nowElapsedMs
        return true
    }

    fun shouldAcceptNewIntent(
        isLaunchedFromHistory: Boolean,
        link: PharosDeepLink?,
        nowElapsedMs: Long,
        pendingLink: PharosDeepLink? = null
    ): Boolean {
        if (isLaunchedFromHistory || link == null) {
            return false
        }
        val fingerprint = buildContactsDeepLinkFingerprint(link)
        if (pendingLink != null && buildContactsDeepLinkFingerprint(pendingLink) == fingerprint) {
            return false
        }
        val previousFingerprint = lastFingerprint
        val previousElapsedMs = lastConsumedElapsedMs
        if (previousFingerprint == fingerprint && previousElapsedMs >= 0L) {
            val delta = nowElapsedMs - previousElapsedMs
            if (delta in 0L until dedupWindowMs) {
                return false
            }
        }
        lastFingerprint = fingerprint
        lastConsumedElapsedMs = nowElapsedMs
        return true
    }
}

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<DeepLinkEvent<PharosDeepLink>?>(null)
    private val intentGuard = IncomingContactsIntentGuard()
    private var highestIssuedEventId: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            intentGuard.restore(
                launchIntentConsumed = savedInstanceState.getBoolean(STATE_LAUNCH_INTENT_CONSUMED, true),
                lastFingerprint = savedInstanceState.getString(STATE_LAST_INTENT_FINGERPRINT),
                lastConsumedElapsedMs = savedInstanceState.getLong(STATE_LAST_INTENT_ELAPSED_MS, -1L)
            )
            highestIssuedEventId = savedInstanceState.getLong(STATE_HIGHEST_EVENT_ID, 0L)
            pendingDeepLink = restorePendingDeepLink(savedInstanceState)
        } else {
            val isFromHistory = isIntentFromHistory(intent)
            val link = if (isFromHistory) null else extractDeepLink(intent)
            val accepted = intentGuard.shouldAcceptLaunchIntent(
                hasSavedInstanceState = false,
                isLaunchedFromHistory = isFromHistory,
                link = link,
                nowElapsedMs = SystemClock.elapsedRealtime()
            )
            if (accepted && link != null) {
                pendingDeepLink = issueDeepLinkEvent(link)
            }
            clearHandledIntent(intent)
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
            val currentDeepLinkEvent = pendingDeepLink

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
                    deepLinkEvent = currentDeepLinkEvent,
                    onDeepLinkConsumed = { eventId ->
                        if (pendingDeepLink?.id == eventId) {
                            pendingDeepLink = null
                        }
                    }
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_LAUNCH_INTENT_CONSUMED, intentGuard.launchIntentConsumed)
        intentGuard.lastFingerprint?.let { outState.putString(STATE_LAST_INTENT_FINGERPRINT, it) }
        outState.putLong(STATE_LAST_INTENT_ELAPSED_MS, intentGuard.lastConsumedElapsedMs)
        outState.putLong(STATE_HIGHEST_EVENT_ID, highestIssuedEventId)
        val unconsumed = pendingDeepLink ?: return
        outState.putLong(STATE_PENDING_EVENT_ID, unconsumed.id)
        when (val link = unconsumed.link) {
            is PharosDeepLink.OpenContact -> {
                outState.putString(STATE_PENDING_LINK_KIND, LINK_KIND_OPEN)
                link.contactLookupOrId?.let { outState.putString(STATE_PENDING_CONTACT_ID, it) }
            }
            is PharosDeepLink.CreateContact -> {
                outState.putString(STATE_PENDING_LINK_KIND, LINK_KIND_CREATE)
                link.phone?.let { outState.putString(STATE_PENDING_CONTACT_PHONE, it) }
                link.name?.let { outState.putString(STATE_PENDING_CONTACT_NAME, it) }
            }
            else -> Unit
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val isFromHistory = isIntentFromHistory(intent)
        val link = if (isFromHistory) null else extractDeepLink(intent)
        val accepted = intentGuard.shouldAcceptNewIntent(
            isLaunchedFromHistory = isFromHistory,
            link = link,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            pendingLink = pendingDeepLink?.link
        )
        if (accepted && link != null) {
            pendingDeepLink = issueDeepLinkEvent(link)
        }
        clearHandledIntent(intent)
    }

    private fun issueDeepLinkEvent(link: PharosDeepLink): DeepLinkEvent<PharosDeepLink> {
        val candidate = DeepLinkEvent.next(link)
        val resolved = if (candidate.id <= highestIssuedEventId) {
            DeepLinkEvent(id = highestIssuedEventId + 1L, link = link)
        } else {
            candidate
        }
        highestIssuedEventId = resolved.id
        return resolved
    }

    private fun restorePendingDeepLink(savedInstanceState: Bundle): DeepLinkEvent<PharosDeepLink>? {
        val eventId = savedInstanceState.getLong(STATE_PENDING_EVENT_ID, -1L)
        if (eventId <= 0L) return null
        val kind = savedInstanceState.getString(STATE_PENDING_LINK_KIND) ?: return null
        val rawLink: PharosDeepLink = when (kind) {
            LINK_KIND_OPEN -> PharosDeepLink.OpenContact(
                contactLookupOrId = savedInstanceState.getString(STATE_PENDING_CONTACT_ID)
            )
            LINK_KIND_CREATE -> PharosDeepLink.CreateContact(
                phone = savedInstanceState.getString(STATE_PENDING_CONTACT_PHONE),
                name = savedInstanceState.getString(STATE_PENDING_CONTACT_NAME)
            )
            else -> return null
        }
        val safeLink = sanitizeContactsDeepLink(rawLink) ?: return null
        if (eventId > highestIssuedEventId) {
            highestIssuedEventId = eventId
        }
        return DeepLinkEvent(id = eventId, link = safeLink)
    }

    private fun isIntentFromHistory(intent: Intent?): Boolean =
        intent != null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0

    private fun clearHandledIntent(intent: Intent?) {
        if (intent == null) return
        val action = runCatching { intent.action }.getOrNull()
        val hasPayload = runCatching { intent.data }.getOrNull() != null ||
            action == Intent.ACTION_VIEW ||
            runCatching { intent.hasExtra(FavoritesWidgetProvider.EXTRA_CONTACT_ID) }.getOrDefault(false)
        if (hasPayload) {
            setIntent(Intent(Intent.ACTION_MAIN))
        }
    }

    private fun extractDeepLink(intent: Intent?): PharosDeepLink? {
        if (intent == null) return null
        val rawWidgetId = runCatching {
            intent.getLongExtra(FavoritesWidgetProvider.EXTRA_CONTACT_ID, -1L)
        }.getOrDefault(-1L)
        parseWidgetContactId(rawWidgetId)?.let { return it }

        val action = runCatching { intent.action }.getOrNull()
        if (action != null && action != Intent.ACTION_VIEW) {
            return null
        }
        val rawUri = runCatching { intent.dataString }.getOrNull()
        return parseSafeContactsDeepLink(rawUri)
    }
}
