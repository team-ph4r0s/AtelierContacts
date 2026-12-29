package team.pharos.calendar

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
import java.time.LocalDate
import java.util.Locale
import team.pharos.calendar.ui.CalendarViewModel
import team.pharos.calendar.ui.PharosCalendarApp
import team.pharos.common.PharosStrictMode
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.MAX_URI_LENGTH
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser

internal const val MAX_INCOMING_CALENDAR_URI_LENGTH: Int = MAX_URI_LENGTH
internal const val MAX_INCOMING_EVENT_TITLE_LENGTH: Int = 200
internal const val MAX_INCOMING_RAW_EXTRA_SCAN_CHARS: Int = 16_384
internal const val CALENDAR_INTENT_DEDUP_WINDOW_MS: Long = 1_500L

private const val CALENDAR_UNIFIED_PREFIX = "pharos://calendar/"
private const val CALENDAR_APP_SCHEME_PREFIX = "pharos-calendar://"
private const val CALENDAR_PREFIX_CHECK_LEN = 18
private const val WIDGET_EXTRA_DATE_EPOCH_DAY = "team.pharos.calendar.EXTRA_DATE_EPOCH_DAY"

private const val STATE_LAUNCH_INTENT_CONSUMED = "pharos_calendar_launch_intent_consumed"
private const val STATE_LAST_INTENT_FINGERPRINT = "pharos_calendar_last_intent_fp"
private const val STATE_LAST_INTENT_ELAPSED_MS = "pharos_calendar_last_intent_elapsed_ms"
private const val STATE_HIGHEST_EVENT_ID = "pharos_calendar_highest_event_id"
private const val STATE_PENDING_EVENT_ID = "pharos_calendar_pending_event_id"
private const val STATE_PENDING_LINK_KIND = "pharos_calendar_pending_link_kind"
private const val STATE_PENDING_TITLE = "pharos_calendar_pending_title"
private const val STATE_PENDING_HAS_EPOCH_DAY = "pharos_calendar_pending_has_epoch_day"
private const val STATE_PENDING_EPOCH_DAY = "pharos_calendar_pending_epoch_day"
private const val LINK_KIND_OPEN_DATE = "open_date"
private const val LINK_KIND_CREATE_EVENT = "create_event"
private const val HEX_DIGITS = "0123456789abcdef"

internal fun hasCalendarLoneSurrogate(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        if (Character.isHighSurrogate(ch)) {
            if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return true
            i += 2
        } else if (Character.isLowSurrogate(ch)) {
            return true
        } else {
            i++
        }
    }
    return false
}

internal fun isValidCalendarEpochDay(epochDay: Long): Boolean =
    runCatching { LocalDate.ofEpochDay(epochDay) }.isSuccess

internal fun sanitizeCalendarDeepLinkExtra(
    raw: String?,
    maxLength: Int = MAX_INCOMING_EVENT_TITLE_LENGTH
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
                ch == '\u2028' || ch == '\u2029' || ch == '\u00A0' || ch.isWhitespace() -> {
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

internal fun sanitizeCalendarDeepLink(link: PharosDeepLink): PharosDeepLink? = when (link) {
    is PharosDeepLink.OpenCalendarDate -> {
        val epochDay = link.epochDay
        if (epochDay != null && !isValidCalendarEpochDay(epochDay)) {
            null
        } else {
            PharosDeepLink.OpenCalendarDate(epochDay = epochDay)
        }
    }

    is PharosDeepLink.CreateCalendarEvent -> {
        val epochDay = link.epochDay
        if (epochDay != null && !isValidCalendarEpochDay(epochDay)) {
            null
        } else {
            val hadTitle = link.title != null
            val safeTitle = sanitizeCalendarDeepLinkExtra(
                raw = link.title,
                maxLength = MAX_INCOMING_EVENT_TITLE_LENGTH
            )
            if (hadTitle && safeTitle == null && epochDay == null) {
                null
            } else {
                PharosDeepLink.CreateCalendarEvent(
                    title = safeTitle,
                    epochDay = epochDay
                )
            }
        }
    }

    else -> null
}

internal fun parseSafeCalendarDeepLink(rawUri: String?): PharosDeepLink? {
    if (rawUri.isNullOrBlank() || rawUri.length > MAX_INCOMING_CALENDAR_URI_LENGTH) return null
    if (rawUri.contains('#') ||
        hasCalendarLoneSurrogate(rawUri) ||
        rawUri.any(PharosDeepLinkParser::isUnsafeControlOrBidiChar)
    ) {
        return null
    }
    val lowerPrefix = rawUri.take(CALENDAR_PREFIX_CHECK_LEN).lowercase(Locale.ROOT)
    val hasAllowedPrefix =
        lowerPrefix.startsWith(CALENDAR_UNIFIED_PREFIX) ||
            lowerPrefix.startsWith(CALENDAR_APP_SCHEME_PREFIX)
    if (!hasAllowedPrefix) return null
    val parsed = runCatching { PharosDeepLinkParser.parse(rawUri) }.getOrNull() ?: return null
    return sanitizeCalendarDeepLink(parsed)
}

internal fun parseWidgetDateEpochDay(rawEpochDay: Long): PharosDeepLink.OpenCalendarDate? =
    rawEpochDay.takeIf(::isValidCalendarEpochDay)?.let { PharosDeepLink.OpenCalendarDate(epochDay = it) }

internal fun buildCalendarDeepLinkFingerprint(link: PharosDeepLink): String {
    val canonical = buildString {
        when (link) {
            is PharosDeepLink.OpenCalendarDate -> {
                append(LINK_KIND_OPEN_DATE)
                appendLengthPrefixedField(link.epochDay?.toString())
            }
            is PharosDeepLink.CreateCalendarEvent -> {
                append(LINK_KIND_CREATE_EVENT)
                appendLengthPrefixedField(link.title)
                appendLengthPrefixedField(link.epochDay?.toString())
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

internal class IncomingCalendarIntentGuard(
    private val dedupWindowMs: Long = CALENDAR_INTENT_DEDUP_WINDOW_MS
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
        lastFingerprint = buildCalendarDeepLinkFingerprint(link)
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
        val fingerprint = buildCalendarDeepLinkFingerprint(link)
        if (pendingLink != null && buildCalendarDeepLinkFingerprint(pendingLink) == fingerprint) {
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
    private val intentGuard = IncomingCalendarIntentGuard()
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
            clearHandledIntent(intent)
        } else {
            val isFromHistory = isIntentFromHistory(intent)
            val link = if (isFromHistory) null else extractCalendarDeepLink(intent)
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
            var dynamicColor by remember { mutableStateOf(prefs.dynamicColor) }
            var hapticsEnabled by remember { mutableStateOf(prefs.hapticsEnabled) }
            var screenProtectionEnabled by remember { mutableStateOf(prefs.screenProtectionEnabled) }
            val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
            val calendarViewModel: CalendarViewModel = viewModel()
            val currentDeepLinkEvent = pendingDeepLink

            PharosTheme(
                accent = PharosAppAccent.TEAL,
                mode = themeMode,
                dynamicColor = dynamicColor,
                hapticsEnabled = hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = screenProtectionEnabled)
                PharosCalendarApp(
                    viewModel = calendarViewModel,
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
                    haptics = haptics,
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
            is PharosDeepLink.OpenCalendarDate -> {
                outState.putString(STATE_PENDING_LINK_KIND, LINK_KIND_OPEN_DATE)
                outState.putBoolean(STATE_PENDING_HAS_EPOCH_DAY, link.epochDay != null)
                link.epochDay?.let { outState.putLong(STATE_PENDING_EPOCH_DAY, it) }
            }
            is PharosDeepLink.CreateCalendarEvent -> {
                outState.putString(STATE_PENDING_LINK_KIND, LINK_KIND_CREATE_EVENT)
                link.title?.let { outState.putString(STATE_PENDING_TITLE, it) }
                outState.putBoolean(STATE_PENDING_HAS_EPOCH_DAY, link.epochDay != null)
                link.epochDay?.let { outState.putLong(STATE_PENDING_EPOCH_DAY, it) }
            }
            else -> Unit
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val isFromHistory = isIntentFromHistory(intent)
        val link = if (isFromHistory) null else extractCalendarDeepLink(intent)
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
        val epochDay = if (savedInstanceState.getBoolean(STATE_PENDING_HAS_EPOCH_DAY, false)) {
            savedInstanceState.getLong(STATE_PENDING_EPOCH_DAY)
        } else {
            null
        }
        val rawLink: PharosDeepLink = when (kind) {
            LINK_KIND_OPEN_DATE -> PharosDeepLink.OpenCalendarDate(epochDay = epochDay)
            LINK_KIND_CREATE_EVENT -> PharosDeepLink.CreateCalendarEvent(
                title = savedInstanceState.getString(STATE_PENDING_TITLE),
                epochDay = epochDay
            )
            else -> return null
        }
        val safeLink = sanitizeCalendarDeepLink(rawLink) ?: return null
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
            runCatching { intent.hasExtra(WIDGET_EXTRA_DATE_EPOCH_DAY) }.getOrDefault(false)
        if (hasPayload) {
            setIntent(Intent(Intent.ACTION_MAIN))
        }
    }

    private fun extractCalendarDeepLink(intent: Intent?): PharosDeepLink? {
        if (intent == null) return null
        val action = runCatching { intent.action }.getOrNull()
        if (action != null && action != Intent.ACTION_VIEW) {
            return null
        }
        val rawUri = runCatching { intent.dataString }.getOrNull()
        if (rawUri != null) {
            return parseSafeCalendarDeepLink(rawUri)
        }
        val hasWidgetDate = runCatching { intent.hasExtra(WIDGET_EXTRA_DATE_EPOCH_DAY) }
            .getOrDefault(false)
        if (hasWidgetDate) {
            val rawEpochDay = runCatching {
                intent.getLongExtra(WIDGET_EXTRA_DATE_EPOCH_DAY, Long.MIN_VALUE)
            }.getOrDefault(Long.MIN_VALUE)
            return parseWidgetDateEpochDay(rawEpochDay)
        }
        return null
    }
}
