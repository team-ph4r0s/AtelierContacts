package team.pharos.notes

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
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
import java.security.MessageDigest
import java.util.Locale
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
import team.pharos.notes.ui.NotesViewModel
import team.pharos.notes.ui.PharosNotesApp

internal const val MAX_INCOMING_URI_LENGTH: Int = MAX_URI_LENGTH
internal const val MAX_INCOMING_UID_LENGTH: Int = 128
internal const val MAX_INCOMING_TITLE_LENGTH: Int = 200
internal const val MAX_INCOMING_BODY_LENGTH: Int = 10_000
internal const val MAX_INCOMING_LABEL_LENGTH: Int = 48
internal const val MAX_INCOMING_CONTACT_REF_LENGTH: Int = 128
internal const val MAX_INCOMING_TAG_COUNT: Int = 12
internal const val MAX_INCOMING_TAG_LENGTH: Int = 32
internal const val MAX_INCOMING_RAW_EXTRA_SCAN_CHARS: Int = 65_536
internal const val INTENT_DEDUP_WINDOW_MS: Long = 1_500L
internal const val ACTION_SEND_INTENT: String = "android.intent.action.SEND"
internal const val NUMERIC_ID_UID_PREFIX: String = "id:"
internal const val CHECKLIST_DEEP_LINK_BODY: String = "- [ ] "
private const val MAX_POSITIVE_LONG_DIGITS: Int = 19
private const val DEEP_LINK_MODE_NOTE: String = "note"
private const val DEEP_LINK_MODE_CHECKLIST: String = "checklist"

private val ALLOWED_SHARE_MIME_TYPES = setOf(
    "text/plain",
    "text/markdown",
    "text/x-markdown",
    "text/uri-list",
)

private const val STATE_LAUNCH_INTENT_CONSUMED = "pharos_notes_launch_intent_consumed"
private const val STATE_LAST_INTENT_FINGERPRINT = "pharos_notes_last_intent_fp"
private const val STATE_LAST_INTENT_ELAPSED_MS = "pharos_notes_last_intent_elapsed_ms"
private const val STATE_HIGHEST_EVENT_ID = "pharos_notes_highest_event_id"
private const val STATE_PENDING_EVENT_ID = "pharos_notes_pending_event_id"
private const val STATE_PENDING_LINK_KIND = "pharos_notes_pending_link_kind"
private const val STATE_PENDING_UID = "pharos_notes_pending_uid"
private const val STATE_PENDING_TITLE = "pharos_notes_pending_title"
private const val STATE_PENDING_BODY = "pharos_notes_pending_body"
private const val STATE_PENDING_TAGS = "pharos_notes_pending_tags"
private const val STATE_PENDING_LABEL = "pharos_notes_pending_label"
private const val STATE_PENDING_CONTACT_REF = "pharos_notes_pending_contact_ref"
private const val LINK_KIND_OPEN = "open"
private const val LINK_KIND_CREATE = "create"

internal fun sanitizeIncomingExtra(
    raw: String?,
    maxLength: Int = MAX_INCOMING_BODY_LENGTH,
    allowMultiline: Boolean = false,
): String? {
    if (raw.isNullOrEmpty() || maxLength <= 0) return null
    val scanLimit = minOf(raw.length, maxOf(maxLength * 4, MAX_INCOMING_RAW_EXTRA_SCAN_CHARS))
    val out = StringBuilder(minOf(scanLimit, maxLength))
    var pendingSpace = false
    var i = 0
    while (i < scanLimit && out.length < maxLength) {
        val ch = raw[i]
        if (allowMultiline) {
            when {
                ch == '\r' -> {
                    if (i + 1 < scanLimit && raw[i + 1] == '\n') {
                        i++
                    }
                    if (out.isNotEmpty()) {
                        out.append('\n')
                    }
                    i++
                }
                ch == '\n' || ch == '\u2028' || ch == '\u2029' -> {
                    if (out.isNotEmpty()) {
                        out.append('\n')
                    }
                    i++
                }
                ch == '\t' -> {
                    if (out.isNotEmpty()) {
                        out.append('\t')
                    }
                    i++
                }
                PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch) -> {
                    i++
                }
                out.isEmpty() && ch.isWhitespace() -> {
                    i++
                }
                Character.isHighSurrogate(ch) -> {
                    if (i + 1 < scanLimit && Character.isLowSurrogate(raw[i + 1])) {
                        if (out.length + 2 > maxLength) break
                        out.append(ch)
                        out.append(raw[i + 1])
                        i += 2
                    } else {
                        i++
                    }
                }
                Character.isLowSurrogate(ch) -> {
                    i++
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        } else {
            when {
                ch == '\r' || ch == '\n' || ch == '\t' ||
                    ch == '\u2028' || ch == '\u2029' || ch.isWhitespace() -> {
                    if (out.isNotEmpty()) {
                        pendingSpace = true
                    }
                    i++
                }
                PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch) -> {
                    i++
                }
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
                Character.isLowSurrogate(ch) -> {
                    i++
                }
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
    }
    return out.toString().trimEnd().takeIf { it.isNotEmpty() }
}

internal fun normalizeIncomingTags(
    rawTags: String?,
    rawLabel: String? = null,
    maxTagCount: Int = MAX_INCOMING_TAG_COUNT,
    maxTagLength: Int = MAX_INCOMING_TAG_LENGTH,
): List<String> {
    if (maxTagCount <= 0 || maxTagLength <= 0) return emptyList()
    val deduped = LinkedHashSet<String>()

    fun addCandidate(candidate: String?) {
        if (deduped.size >= maxTagCount || candidate.isNullOrBlank()) return
        val limit = minOf(candidate.length, MAX_INCOMING_RAW_EXTRA_SCAN_CHARS)
        var startIdx = 0
        while (startIdx < limit) {
            val ch = candidate[startIdx]
            if (ch == '#' || ch.isWhitespace() || PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch)) {
                startIdx++
            } else {
                break
            }
        }
        if (startIdx >= limit) return
        val capped = sanitizeIncomingExtra(
            raw = candidate.substring(startIdx, limit),
            maxLength = maxTagLength,
            allowMultiline = false,
        ) ?: return
        val normalized = capped.lowercase(Locale.ROOT)
        if (normalized.isNotEmpty()) {
            deduped.add(normalized)
        }
    }

    if (!rawTags.isNullOrEmpty()) {
        val scanLimit = minOf(rawTags.length, MAX_INCOMING_RAW_EXTRA_SCAN_CHARS)
        var start = 0
        var i = 0
        while (i <= scanLimit && deduped.size < maxTagCount) {
            val isBoundary = i == scanLimit ||
                rawTags[i] == ',' ||
                rawTags[i] == ';' ||
                rawTags[i] == '\n' ||
                rawTags[i] == '\r'
            if (isBoundary) {
                if (i > start) {
                    addCandidate(rawTags.substring(start, i))
                }
                start = i + 1
            }
            i++
        }
    }

    if (deduped.size < maxTagCount) {
        addCandidate(rawLabel)
    }

    return deduped.toList()
}

internal fun sanitizeNoteDeepLink(link: PharosDeepLink): PharosDeepLink? = when (link) {
    is PharosDeepLink.OpenNote -> PharosDeepLink.OpenNote(
        noteUid = sanitizeIncomingExtra(
            raw = link.noteUid,
            maxLength = MAX_INCOMING_UID_LENGTH,
            allowMultiline = false,
        ),
        title = sanitizeIncomingExtra(
            raw = link.title,
            maxLength = MAX_INCOMING_TITLE_LENGTH,
            allowMultiline = false,
        ),
    )

    is PharosDeepLink.CreateNote -> {
        val cleanTitle = sanitizeIncomingExtra(
            raw = link.title,
            maxLength = MAX_INCOMING_TITLE_LENGTH,
            allowMultiline = false,
        )
        val cleanBody = if (link.body == CHECKLIST_DEEP_LINK_BODY) {
            CHECKLIST_DEEP_LINK_BODY
        } else {
            sanitizeIncomingExtra(
                raw = link.body,
                maxLength = MAX_INCOMING_BODY_LENGTH,
                allowMultiline = true,
            )
        }
        val cleanLabel = sanitizeIncomingExtra(
            raw = link.label,
            maxLength = MAX_INCOMING_LABEL_LENGTH,
            allowMultiline = false,
        )
        val cleanContactRef = sanitizeIncomingExtra(
            raw = link.contactRef,
            maxLength = MAX_INCOMING_CONTACT_REF_LENGTH,
            allowMultiline = false,
        )
        val normalizedTags = normalizeIncomingTags(rawTags = link.tags)
        PharosDeepLink.CreateNote(
            title = cleanTitle,
            body = cleanBody,
            tags = normalizedTags.takeIf { it.isNotEmpty() }?.joinToString(","),
            label = cleanLabel,
            contactRef = cleanContactRef,
        )
    }

    else -> null
}

private fun parsePositiveNumericId(raw: String?): Long? {
    if (raw.isNullOrEmpty() || raw.length > MAX_POSITIVE_LONG_DIGITS) return null
    if (raw[0] == '0') return null
    for (ch in raw) {
        if (ch !in '0'..'9') return null
    }
    val parsed = raw.toLongOrNull() ?: return null
    return parsed.takeIf { it > 0L }
}

private fun extractRawDeepLinkQueryParams(rawUri: String): Map<String, String>? {
    val queryIdx = rawUri.indexOf('?')
    if (queryIdx < 0) return emptyMap()
    val rawQuery = rawUri.substring(queryIdx + 1)
    if (rawQuery.isEmpty()) return emptyMap()
    val params = linkedMapOf<String, String>()
    for (pair in rawQuery.split('&')) {
        if (pair.isEmpty()) continue
        val eqIdx = pair.indexOf('=')
        if (eqIdx <= 0) return null
        val key = pair.substring(0, eqIdx)
        val value = pair.substring(eqIdx + 1)
        if (params.containsKey(key)) return null
        params[key] = value
    }
    return params
}

internal fun parseSafeNoteDeepLink(rawUri: String?): PharosDeepLink? {
    if (rawUri.isNullOrBlank() || rawUri.length > MAX_INCOMING_URI_LENGTH) return null
    if (rawUri.contains('#') || rawUri.any(PharosDeepLinkParser::isUnsafeControlOrBidiChar)) {
        return null
    }
    val lowerPrefix = rawUri.take(16).lowercase(Locale.ROOT)
    val hasAllowedNotesPrefix =
        lowerPrefix.startsWith("pharos://notes/") ||
            lowerPrefix.startsWith("pharos-notes://")
    if (!hasAllowedNotesPrefix) return null
    val parsed = runCatching { PharosDeepLinkParser.parse(rawUri) }.getOrNull() ?: return null
    val queryParams = extractRawDeepLinkQueryParams(rawUri) ?: return null
    if (parsed is PharosDeepLink.OpenNote && queryParams.containsKey("id")) {
        val numericId = parsePositiveNumericId(queryParams["id"]) ?: return null
        return PharosDeepLink.OpenNote(
            noteUid = "$NUMERIC_ID_UID_PREFIX$numericId",
            title = null,
        )
    }
    if (parsed is PharosDeepLink.CreateNote && queryParams.containsKey("mode")) {
        val sanitized = sanitizeNoteDeepLink(parsed) as? PharosDeepLink.CreateNote ?: return null
        return when (queryParams["mode"]?.trim()?.lowercase(Locale.ROOT)) {
            DEEP_LINK_MODE_CHECKLIST -> sanitized.copy(
                body = sanitized.body ?: CHECKLIST_DEEP_LINK_BODY,
            )
            DEEP_LINK_MODE_NOTE -> sanitized
            else -> null
        }
    }
    return sanitizeNoteDeepLink(parsed)
}

internal fun isSupportedShareMimeType(mimeType: String?): Boolean {
    if (mimeType == null) return true
    val normalized = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
    return normalized in ALLOWED_SHARE_MIME_TYPES
}

internal fun parseSafeSharePayload(
    action: String?,
    mimeType: String?,
    subject: String?,
    text: String?,
): PharosDeepLink.CreateNote? {
    if (action != ACTION_SEND_INTENT) return null
    if (!isSupportedShareMimeType(mimeType)) return null
    val cleanTitle = sanitizeIncomingExtra(
        raw = subject,
        maxLength = MAX_INCOMING_TITLE_LENGTH,
        allowMultiline = false,
    )
    val cleanBody = sanitizeIncomingExtra(
        raw = text,
        maxLength = MAX_INCOMING_BODY_LENGTH,
        allowMultiline = true,
    )
    if (cleanTitle == null && cleanBody == null) return null
    return PharosDeepLink.CreateNote(
        title = cleanTitle,
        body = cleanBody,
    )
}

internal fun buildDeepLinkFingerprint(link: PharosDeepLink): String {
    val canonical = buildString {
        when (link) {
            is PharosDeepLink.OpenNote -> {
                append("open")
                appendLengthPrefixedField(link.noteUid)
                appendLengthPrefixedField(link.title)
            }
            is PharosDeepLink.CreateNote -> {
                append("create")
                appendLengthPrefixedField(link.title)
                appendLengthPrefixedField(link.body)
                appendLengthPrefixedField(link.tags)
                appendLengthPrefixedField(link.label)
                appendLengthPrefixedField(link.contactRef)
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

private const val HEX_DIGITS = "0123456789abcdef"

private fun StringBuilder.appendLengthPrefixedField(value: String?) {
    append('|')
    if (value == null) {
        append('-')
    } else {
        append(value.length).append(':').append(value)
    }
}

internal class IncomingIntentGuard(
    private val dedupWindowMs: Long = INTENT_DEDUP_WINDOW_MS,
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
        lastConsumedElapsedMs: Long,
    ) {
        this.launchIntentConsumed = launchIntentConsumed
        this.lastFingerprint = lastFingerprint
        this.lastConsumedElapsedMs = lastConsumedElapsedMs
    }

    fun shouldAcceptLaunchIntent(
        hasSavedInstanceState: Boolean,
        isLaunchedFromHistory: Boolean,
        link: PharosDeepLink?,
        nowElapsedMs: Long,
    ): Boolean {
        if (hasSavedInstanceState || launchIntentConsumed) {
            launchIntentConsumed = true
            return false
        }
        launchIntentConsumed = true
        if (isLaunchedFromHistory || link == null) {
            return false
        }
        lastFingerprint = buildDeepLinkFingerprint(link)
        lastConsumedElapsedMs = nowElapsedMs
        return true
    }

    fun shouldAcceptNewIntent(
        isLaunchedFromHistory: Boolean,
        link: PharosDeepLink?,
        nowElapsedMs: Long,
        pendingLink: PharosDeepLink? = null,
    ): Boolean {
        if (isLaunchedFromHistory || link == null) {
            return false
        }
        val fingerprint = buildDeepLinkFingerprint(link)
        if (pendingLink != null && buildDeepLinkFingerprint(pendingLink) == fingerprint) {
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
    private val intentGuard = IncomingIntentGuard()
    private var highestIssuedEventId: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        PharosStrictMode.installIfDebug(BuildConfig.DEBUG)
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            intentGuard.restore(
                launchIntentConsumed = savedInstanceState.getBoolean(STATE_LAUNCH_INTENT_CONSUMED, true),
                lastFingerprint = savedInstanceState.getString(STATE_LAST_INTENT_FINGERPRINT),
                lastConsumedElapsedMs = savedInstanceState.getLong(STATE_LAST_INTENT_ELAPSED_MS, -1L),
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
                nowElapsedMs = SystemClock.elapsedRealtime(),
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
                    haptics = haptics,
                    deepLinkEvent = currentDeepLinkEvent,
                    onDeepLinkConsumed = { eventId ->
                        if (pendingDeepLink?.id == eventId) {
                            pendingDeepLink = null
                        }
                    },
                    screenProtectionEnabled = screenProtectionEnabled,
                    onScreenProtectionChange = { next ->
                        screenProtectionEnabled = next
                        prefs.screenProtectionEnabled = next
                        haptics.tick()
                    },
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
            is PharosDeepLink.OpenNote -> {
                outState.putString(STATE_PENDING_LINK_KIND, LINK_KIND_OPEN)
                link.noteUid?.let { outState.putString(STATE_PENDING_UID, it) }
                link.title?.let { outState.putString(STATE_PENDING_TITLE, it) }
            }
            is PharosDeepLink.CreateNote -> {
                outState.putString(STATE_PENDING_LINK_KIND, LINK_KIND_CREATE)
                link.title?.let { outState.putString(STATE_PENDING_TITLE, it) }
                link.body?.let { outState.putString(STATE_PENDING_BODY, it) }
                link.tags?.let { outState.putString(STATE_PENDING_TAGS, it) }
                link.label?.let { outState.putString(STATE_PENDING_LABEL, it) }
                link.contactRef?.let { outState.putString(STATE_PENDING_CONTACT_REF, it) }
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
            pendingLink = pendingDeepLink?.link,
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
            LINK_KIND_OPEN -> PharosDeepLink.OpenNote(
                noteUid = savedInstanceState.getString(STATE_PENDING_UID),
                title = savedInstanceState.getString(STATE_PENDING_TITLE),
            )
            LINK_KIND_CREATE -> PharosDeepLink.CreateNote(
                title = savedInstanceState.getString(STATE_PENDING_TITLE),
                body = savedInstanceState.getString(STATE_PENDING_BODY),
                tags = savedInstanceState.getString(STATE_PENDING_TAGS),
                label = savedInstanceState.getString(STATE_PENDING_LABEL),
                contactRef = savedInstanceState.getString(STATE_PENDING_CONTACT_REF),
            )
            else -> return null
        }
        val safeLink = sanitizeNoteDeepLink(rawLink) ?: return null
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
            action == Intent.ACTION_SEND ||
            action == Intent.ACTION_VIEW
        if (hasPayload) {
            setIntent(Intent(Intent.ACTION_MAIN))
        }
    }

    private fun extractDeepLink(intent: Intent?): PharosDeepLink? {
        if (intent == null) return null
        val action = runCatching { intent.action }.getOrNull()
        if (action == Intent.ACTION_SEND) {
            val mimeType = runCatching { intent.type }.getOrNull()
            val subject = runCatching {
                intent.getStringExtra(Intent.EXTRA_SUBJECT)
                    ?: intent.getStringExtra(Intent.EXTRA_TITLE)
            }.getOrNull()
            val text = runCatching {
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            }.getOrNull()
            return parseSafeSharePayload(
                action = action,
                mimeType = mimeType,
                subject = subject,
                text = text,
            )
        }
        if (action != null && action != Intent.ACTION_VIEW) {
            return null
        }
        val rawUri = runCatching { intent.dataString }.getOrNull()
        return parseSafeNoteDeepLink(rawUri)
    }
}
