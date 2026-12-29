package team.pharos.notes.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.util.Locale
import team.pharos.notes.core.NoteItem

internal const val WIDGET_PREFS_NAME: String = "pharos_notes_widgets"
internal const val STICKY_NOTE_ID_KEY_PREFIX: String = "sticky_note_id_"
internal const val STICKY_NOTE_ID_LATEST_PINNED: Long = -1L

internal const val QUICK_CREATE_MODE_NOTE: String = "note"
internal const val QUICK_CREATE_MODE_CHECKLIST: String = "checklist"

internal const val COLOR_WIDGET_SURFACE_DEFAULT: Int = 0xFFFAF8F4.toInt()
internal const val COLOR_WIDGET_ACCENT_AMBER: Int = 0xFF9C580C.toInt()
internal const val COLOR_WIDGET_BAR_LOCKED: Int = 0xFF78716C.toInt()
internal const val COLOR_WIDGET_INK_PRIMARY: Int = 0xFF1C1917.toInt()
internal const val COLOR_WIDGET_INK_SECONDARY: Int = 0xFF57534E.toInt()

private const val NOTES_OPEN_URI_PREFIX: String = "pharos://notes/open?id="
private const val NOTES_NEW_URI_PREFIX: String = "pharos://notes/new?mode="
private const val STICKY_TINT_PERCENT: Int = 14
private const val OPAQUE_ALPHA_MASK: Int = 0xFF000000.toInt()
private const val PREVIEW_ELLIPSIS: String = "\u2026"
private const val BULLET_PREFIX: String = "\u2022 "

private val FENCE_LINE_REGEX = Regex("""^[ \t]{0,3}(?:`{3,}|~{3,}).*$""")
private val HORIZONTAL_RULE_REGEX = Regex("""^[ \t]{0,3}(?:[-*_][ \t]*){3,}$""")
private val CHECKLIST_LINE_REGEX = Regex("""^[ \t]*[-*+][ \t]+\[([ xX])](?:[ \t]+(.*)|[ \t]*)$""")
private val HEADING_PREFIX_REGEX = Regex("""^[ \t]{0,3}#{1,6}[ \t]+""")
private val BLOCKQUOTE_PREFIX_REGEX = Regex("""^[ \t]{0,3}>[ \t]?""")
private val BULLET_LINE_REGEX = Regex("""^[ \t]*[-*+][ \t]+(.*)$""")
private val IMAGE_SYNTAX_REGEX = Regex("""!\[([^\]]*)]\([^)]*\)""")
private val MARKDOWN_LINK_REGEX = Regex("""\[([^\]]*)]\([^)]*\)""")
private val WIKILINK_SYNTAX_REGEX = Regex("""\[\[([^\]|]+)(?:\|([^\]]+))?]]""")
private val INLINE_FORMAT_REGEX = Regex("""(\*\*|__|~~|`)""")
private val WHITESPACE_RUN_REGEX = Regex("""[ \t\u00A0]+""")

internal fun stickyNotePrefKey(appWidgetId: Int): String =
    "$STICKY_NOTE_ID_KEY_PREFIX$appWidgetId"

internal fun buildNoteOpenUri(noteId: Long): String {
    require(noteId > 0L) { "Note id must be positive: $noteId" }
    return "$NOTES_OPEN_URI_PREFIX$noteId"
}

internal fun buildQuickCreateUri(mode: String): String {
    val normalized = when (mode.trim().lowercase(Locale.ROOT)) {
        QUICK_CREATE_MODE_CHECKLIST -> QUICK_CREATE_MODE_CHECKLIST
        else -> QUICK_CREATE_MODE_NOTE
    }
    return "$NOTES_NEW_URI_PREFIX$normalized"
}

internal fun formatWidgetNotePreview(
    note: NoteItem,
    maskedLockedLabel: String,
    untitledLabel: String,
    maxLines: Int = 4,
    maxChars: Int = 180,
): Pair<String, String> {
    // Privacy invariant: never expose title, plaintext, or ciphertext for locked/encrypted notes.
    if (note.isLocked || note.hasEncryptedPayload) {
        return maskedLockedLabel to ""
    }

    val cleanTitle = sanitizeWidgetLine(note.title).ifEmpty { untitledLabel }
    if (maxLines <= 0 || maxChars <= 0 || note.contentMarkdown.isBlank()) {
        return cleanTitle to ""
    }

    val cleanedLines = ArrayList<String>(maxLines)
    var hasMoreLines = false
    for (rawLine in note.contentMarkdown.lineSequence()) {
        if (FENCE_LINE_REGEX.matches(rawLine) || HORIZONTAL_RULE_REGEX.matches(rawLine)) {
            continue
        }
        val cleaned = cleanMarkdownPreviewLine(rawLine)
        if (cleaned.isEmpty()) continue
        if (cleanedLines.size < maxLines) {
            cleanedLines.add(cleaned)
        } else {
            hasMoreLines = true
            break
        }
    }

    if (cleanedLines.isEmpty()) {
        return cleanTitle to ""
    }

    val joined = cleanedLines.joinToString("\n")
    val preview = truncateWidgetPreview(
        text = joined,
        maxChars = maxChars,
        appendEllipsisIfRoom = hasMoreLines,
    )
    return cleanTitle to preview
}

internal fun blendSubtleStickyTint(
    baseColorArgb: Int,
    noteColorArgb: Int,
    isLocked: Boolean,
    hasEncryptedPayload: Boolean,
): Int {
    if (isLocked || hasEncryptedPayload || noteColorArgb == 0) {
        return baseColorArgb
    }
    val baseR = (baseColorArgb shr 16) and 0xFF
    val baseG = (baseColorArgb shr 8) and 0xFF
    val baseB = baseColorArgb and 0xFF
    val tintR = (noteColorArgb shr 16) and 0xFF
    val tintG = (noteColorArgb shr 8) and 0xFF
    val tintB = noteColorArgb and 0xFF
    val invPercent = 100 - STICKY_TINT_PERCENT
    val outR = (tintR * STICKY_TINT_PERCENT + baseR * invPercent) / 100
    val outG = (tintG * STICKY_TINT_PERCENT + baseG * invPercent) / 100
    val outB = (tintB * STICKY_TINT_PERCENT + baseB * invPercent) / 100
    return OPAQUE_ALPHA_MASK or (outR shl 16) or (outG shl 8) or outB
}

internal fun resolveWidgetAccentBarColor(
    noteColorArgb: Int,
    isLocked: Boolean,
    hasEncryptedPayload: Boolean,
): Int {
    if (isLocked || hasEncryptedPayload) {
        return COLOR_WIDGET_BAR_LOCKED
    }
    if (noteColorArgb == 0) {
        return COLOR_WIDGET_ACCENT_AMBER
    }
    return noteColorArgb or OPAQUE_ALPHA_MASK
}

internal fun hasUpcomingWidgetReminder(note: NoteItem, nowMillis: Long): Boolean {
    val triggerAt = note.reminderAtMillis ?: return false
    return triggerAt > nowMillis
}

private fun cleanMarkdownPreviewLine(rawLine: String): String {
    val trimmed = rawLine.trim()
    if (trimmed.isEmpty()) return ""

    val checklistMatch = CHECKLIST_LINE_REGEX.matchEntire(rawLine)
    val structural = if (checklistMatch != null) {
        val mark = if (checklistMatch.groupValues[1].equals("x", ignoreCase = true)) "x" else " "
        val itemText = stripInlineMarkdown(checklistMatch.groupValues[2])
        if (itemText.isEmpty()) "" else "[$mark] $itemText"
    } else {
        val withoutHeading = HEADING_PREFIX_REGEX.replaceFirst(rawLine, "")
        val withoutQuote = BLOCKQUOTE_PREFIX_REGEX.replaceFirst(withoutHeading, "")
        val bulletMatch = BULLET_LINE_REGEX.matchEntire(withoutQuote)
        if (bulletMatch != null) {
            val itemText = stripInlineMarkdown(bulletMatch.groupValues[1])
            if (itemText.isEmpty()) "" else "$BULLET_PREFIX$itemText"
        } else {
            stripInlineMarkdown(withoutQuote)
        }
    }
    return sanitizeWidgetLine(structural)
}

private fun stripInlineMarkdown(raw: String): String {
    if (raw.isBlank()) return ""
    var text = IMAGE_SYNTAX_REGEX.replace(raw) { it.groupValues[1] }
    text = MARKDOWN_LINK_REGEX.replace(text) { it.groupValues[1] }
    text = WIKILINK_SYNTAX_REGEX.replace(text) { match ->
        match.groupValues[2].ifBlank { match.groupValues[1] }
    }
    text = INLINE_FORMAT_REGEX.replace(text, "")
    return text
}

private fun sanitizeWidgetLine(raw: String): String {
    if (raw.isEmpty()) return ""
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
        when {
            ch == '\r' || ch == '\n' || ch == '\t' -> sb.append(' ')
            isUnsafeWidgetControlOrBidi(ch) -> Unit
            else -> sb.append(ch)
        }
    }
    return WHITESPACE_RUN_REGEX.replace(sb.toString(), " ").trim()
}

private fun isUnsafeWidgetControlOrBidi(ch: Char): Boolean =
    ch.isISOControl() ||
        ch == '\u061C' ||
        ch in '\u200B'..'\u200F' ||
        ch in '\u2028'..'\u202E' ||
        ch in '\u2066'..'\u2069' ||
        ch == '\uFEFF'

private fun truncateWidgetPreview(
    text: String,
    maxChars: Int,
    appendEllipsisIfRoom: Boolean,
): String {
    if (maxChars <= 0) return ""
    if (text.length <= maxChars) {
        if (!appendEllipsisIfRoom) return text
        if (text.length + PREVIEW_ELLIPSIS.length <= maxChars) {
            return text + PREVIEW_ELLIPSIS
        }
        if (maxChars == 1) return PREVIEW_ELLIPSIS
        val cut = safeSurrogateCut(text, maxChars - PREVIEW_ELLIPSIS.length)
        return text.substring(0, cut).trimEnd() + PREVIEW_ELLIPSIS
    }
    if (maxChars == 1) return PREVIEW_ELLIPSIS
    val cut = safeSurrogateCut(text, maxChars - PREVIEW_ELLIPSIS.length)
    return text.substring(0, cut).trimEnd() + PREVIEW_ELLIPSIS
}

private fun safeSurrogateCut(text: String, proposedEnd: Int): Int {
    val clamped = proposedEnd.coerceIn(0, text.length)
    if (clamped in 1 until text.length &&
        Character.isHighSurrogate(text[clamped - 1]) &&
        Character.isLowSurrogate(text[clamped])
    ) {
        return clamped - 1
    }
    return clamped
}

object NotesWidgetUpdater {

    fun requestRefresh(context: Context) {
        val appContext = context.applicationContext ?: context
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
            ?: return
        sendUpdateBroadcast(appContext, appWidgetManager, StickyNoteWidgetProvider::class.java)
        sendUpdateBroadcast(appContext, appWidgetManager, PinnedNotesWidgetProvider::class.java)
    }

    private fun sendUpdateBroadcast(
        context: Context,
        appWidgetManager: AppWidgetManager,
        providerClass: Class<out AppWidgetProvider>,
    ) {
        runCatching {
            val targetComponent = ComponentName(context, providerClass)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(targetComponent)
            if (appWidgetIds.isEmpty()) return
            val updateIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                component = targetComponent
                `package` = context.packageName
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
            }
            context.sendBroadcast(updateIntent)
        }
    }
}
