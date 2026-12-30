package team.pharos.notes.ui

import android.os.SystemClock
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem

internal val ColorRailWidth = 3.dp
internal val HairlineBorderWidth = 0.5.dp
internal val SmallIconSize = 14.dp
internal val ChecklistIconSize = 18.dp
internal val ChecklistRowMinHeight = 44.dp
internal val ChecklistRowCompactHeight = 32.dp
internal val ChecklistOverflowStartPadding = 28.dp
internal val SelectionBadgeSize = 22.dp
internal val SelectionIconSize = 14.dp
internal val ListBottomPadding = 88.dp
internal val NoteCardShape = RoundedCornerShape(PharosCornerRadius.surface)
internal val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)

internal const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val ACTION_COOLDOWN_MS = 450L
internal const val EMPTY_STATE_SETTLE_DELAY_MS = 180L
private const val MAX_DATE_FORMATTER_CACHE_ENTRIES = 16
internal const val MAX_VISIBLE_TAGS = 3
internal const val MAX_CARD_CHECKLIST_ITEMS = 3
private const val SNIPPET_MAX_CHARS = 240
internal const val SEARCH_SNIPPET_MAX_CHARS = 180
internal const val COMPACT_SEARCH_SNIPPET_MAX_CHARS = 150
private const val SNIPPET_WORD_SNAP_LIMIT = 24
private const val MAX_SEARCH_QUERY_TOKENS = 32
private const val SEARCH_ELLIPSIS = "…"
internal const val SEARCH_HIGHLIGHT_LIGHT_ALPHA = 0.20f
internal const val SEARCH_HIGHLIGHT_DARK_ALPHA = 0.28f
internal const val SUCCESS_TINT_ALPHA = 0.12f
internal const val CHECKED_ITEM_TEXT_ALPHA = 0.72f
internal const val TINTED_BORDER_LIGHT_ALPHA = 0.22f
internal const val TINTED_BORDER_DARK_ALPHA = 0.28f
internal const val TINTED_CHIP_LIGHT_ALPHA = 0.70f
internal const val TINTED_CHIP_DARK_ALPHA = 0.40f
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val SHORT_DATE_PATTERN = "d MMM"
private const val FULL_DATE_PATTERN = "d MMM yyyy"
internal const val CARD_DRAG_SWAP_RATIO = 0.55f
internal const val CARD_DRAG_SCALE = 1.015f

private val fencedBlockRegex = Regex("""(?s)(`{3,}|~{3,}).*?\1""")
private val cardFenceOpenRegex = Regex("""^[ \t]{0,3}(`{3,}|~{3,})(.*)$""")
private val cardChecklistLineRegex = Regex("""^[ \t]*[-*+][ \t]+\[([ xX])][ \t]+(.*)$""")
private val headingPrefixRegex = Regex("""^\s{0,3}#{1,6}\s+""")
private val checklistPrefixRegex = Regex("""^\s*[-*+]\s+\[[ xX]]\s+""")
private val bulletPrefixRegex = Regex("""^\s*(?:[-*+]|\d+\.)\s+""")
private val blockquotePrefixRegex = Regex("""^\s*>\s?""")
private val horizontalRuleRegex = Regex("""^\s*(?:[-*_]\s*){3,}$""")
private val imageSyntaxRegex = Regex("""!\[([^\]]*)]\([^)]*\)""")
private val markdownLinkRegex = Regex("""\[([^\]]*)]\([^)]*\)""")
private val wikilinkSyntaxRegex = Regex("""\[\[([^\]|]+)(?:\|([^\]]+))?]]""")
private val inlineFormatRegex = Regex("""(\*\*|__|~~|\*|`)""")
internal val whitespaceRunRegex = Regex("""\s+""")

internal fun findSearchHighlightRanges(text: String, query: String): List<IntRange> {
    if (text.isEmpty() || query.isBlank()) return emptyList()
    val tokens = query.trim()
        .split(whitespaceRunRegex)
        .asSequence()
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(MAX_SEARCH_QUERY_TOKENS)
        .toList()
    if (tokens.isEmpty()) return emptyList()

    val rawRanges = ArrayList<IntRange>()
    for (token in tokens) {
        if (token.length > text.length) continue
        var searchFrom = 0
        while (searchFrom <= text.length - token.length) {
            val matchIndex = text.indexOf(token, startIndex = searchFrom, ignoreCase = true)
            if (matchIndex < 0) break
            val endInclusive = matchIndex + token.length - 1
            if (endInclusive < text.length) {
                rawRanges.add(matchIndex..endInclusive)
            }
            searchFrom = matchIndex + 1
        }
    }
    if (rawRanges.isEmpty()) return emptyList()

    rawRanges.sortWith(compareBy<IntRange>({ it.first }, { it.last }))
    val merged = ArrayList<IntRange>(rawRanges.size)
    var current = rawRanges[0]
    for (i in 1 until rawRanges.size) {
        val next = rawRanges[i]
        if (next.first - 1 <= current.last) {
            if (next.last > current.last) {
                current = current.first..next.last
            }
        } else {
            merged.add(current)
            current = next
        }
    }
    merged.add(current)
    return merged
}

internal fun buildHighlightedSnippet(
    rawSnippet: String,
    query: String,
    maxChars: Int = SEARCH_SNIPPET_MAX_CHARS
): Pair<String, List<IntRange>> {
    if (rawSnippet.isEmpty() || maxChars <= 0) return "" to emptyList()

    val allRanges = findSearchHighlightRanges(rawSnippet, query)
    if (rawSnippet.length <= maxChars) {
        return rawSnippet to allRanges
    }
    if (maxChars == 1) {
        return SEARCH_ELLIPSIS to emptyList()
    }

    if (allRanges.isEmpty()) {
        val budget = maxChars - SEARCH_ELLIPSIS.length
        var end = budget.coerceAtMost(rawSnippet.length)
        end = snapWindowEndToWordBoundary(rawSnippet, start = 0, end = end, minEnd = 1)
        end = adjustEndForSurrogate(rawSnippet, start = 0, end = end)
        val slice = rawSnippet.substring(0, end).trimEnd()
        return (slice + SEARCH_ELLIPSIS) to emptyList()
    }

    val firstMatch = allRanges.first()
    val matchStart = firstMatch.first
    val matchEndExclusive = firstMatch.last + 1
    val matchLen = matchEndExclusive - matchStart
    val matchCenter = matchStart + matchLen / 2

    val singleEllipsisBudget = maxChars - SEARCH_ELLIPSIS.length
    val doubleEllipsisBudget = (maxChars - SEARCH_ELLIPSIS.length * 2).coerceAtLeast(1)

    var windowStart: Int
    var windowEnd: Int
    var includeLeadingEllipsis: Boolean
    var includeTrailingEllipsis: Boolean

    if (maxChars <= SEARCH_ELLIPSIS.length * 2) {
        if (matchStart == 0) {
            windowStart = 0
            windowEnd = singleEllipsisBudget.coerceAtMost(rawSnippet.length)
            includeLeadingEllipsis = false
            includeTrailingEllipsis = windowEnd < rawSnippet.length
        } else {
            windowStart = matchStart.coerceAtMost(rawSnippet.length - singleEllipsisBudget)
            windowEnd = (windowStart + singleEllipsisBudget).coerceAtMost(rawSnippet.length)
            includeLeadingEllipsis = windowStart > 0
            includeTrailingEllipsis = false
        }
    } else {
        val idealStart = if (matchLen >= doubleEllipsisBudget) {
            matchStart
        } else {
            matchCenter - doubleEllipsisBudget / 2
        }
        val tailStart = (rawSnippet.length - singleEllipsisBudget).coerceAtLeast(0)
        when {
            idealStart <= 0 -> {
                windowStart = 0
                windowEnd = singleEllipsisBudget.coerceAtMost(rawSnippet.length)
                includeLeadingEllipsis = false
                includeTrailingEllipsis = windowEnd < rawSnippet.length
            }
            idealStart >= tailStart && matchStart >= tailStart -> {
                windowStart = tailStart
                windowEnd = rawSnippet.length
                includeLeadingEllipsis = windowStart > 0
                includeTrailingEllipsis = false
            }
            else -> {
                val maxPossibleStart = (rawSnippet.length - doubleEllipsisBudget).coerceAtLeast(1)
                val upperStart = minOf(matchStart, maxPossibleStart).coerceAtLeast(1)
                windowStart = idealStart.coerceIn(1, upperStart)
                windowEnd = (windowStart + doubleEllipsisBudget).coerceAtMost(rawSnippet.length)
                includeLeadingEllipsis = windowStart > 0
                includeTrailingEllipsis = windowEnd < rawSnippet.length
            }
        }
    }

    if (includeLeadingEllipsis) {
        windowStart = snapWindowStartToWordBoundary(
            text = rawSnippet,
            start = windowStart,
            maxStart = matchStart,
            windowLength = windowEnd - windowStart
        )
    }
    if (windowStart > 0) {
        windowStart = adjustStartForSurrogate(rawSnippet, windowStart, matchStart)
    }
    if (includeTrailingEllipsis) {
        val minEnd = minOf(matchEndExclusive, windowEnd).coerceAtLeast(windowStart + 1)
        windowEnd = snapWindowEndToWordBoundary(
            text = rawSnippet,
            start = windowStart,
            end = windowEnd,
            minEnd = minEnd
        )
    }
    if (windowEnd < rawSnippet.length) {
        windowEnd = adjustEndForSurrogate(rawSnippet, windowStart, windowEnd)
    }

    includeLeadingEllipsis = windowStart > 0
    if (maxChars > SEARCH_ELLIPSIS.length * 2) {
        includeTrailingEllipsis = windowEnd < rawSnippet.length
    }

    val prefix = if (includeLeadingEllipsis) SEARCH_ELLIPSIS else ""
    val suffix = if (includeTrailingEllipsis) SEARCH_ELLIPSIS else ""
    val slice = rawSnippet.substring(windowStart, windowEnd)
    val snippetText = prefix + slice + suffix

    if (windowStart >= windowEnd) {
        return snippetText to emptyList()
    }

    val offset = prefix.length - windowStart
    val adjustedRanges = ArrayList<IntRange>(allRanges.size)
    for (range in allRanges) {
        if (range.last < windowStart) continue
        if (range.first >= windowEnd) break
        val clippedStart = maxOf(range.first, windowStart)
        val clippedEnd = minOf(range.last, windowEnd - 1)
        if (clippedStart <= clippedEnd) {
            adjustedRanges.add((clippedStart + offset)..(clippedEnd + offset))
        }
    }
    return snippetText to adjustedRanges
}

private fun snapWindowStartToWordBoundary(
    text: String,
    start: Int,
    maxStart: Int,
    windowLength: Int
): Int {
    if (start <= 0 || start >= maxStart) return start
    var candidate = start
    if (!text[candidate - 1].isWhitespace() && !text[candidate].isWhitespace()) {
        val maxSnap = minOf(SNIPPET_WORD_SNAP_LIMIT, windowLength / 4)
        val searchLimit = minOf(maxStart, candidate + maxSnap)
        var probe = candidate
        while (probe < searchLimit && !text[probe].isWhitespace()) {
            probe++
        }
        if (probe < maxStart && probe <= candidate + maxSnap && text[probe].isWhitespace()) {
            candidate = probe
        }
    }
    while (candidate < maxStart && text[candidate].isWhitespace()) {
        candidate++
    }
    return candidate
}

private fun snapWindowEndToWordBoundary(
    text: String,
    start: Int,
    end: Int,
    minEnd: Int
): Int {
    if (end >= text.length || end <= minEnd) return end
    var candidate = end
    if (!text[candidate - 1].isWhitespace() && !text[candidate].isWhitespace()) {
        val maxSnap = minOf(SNIPPET_WORD_SNAP_LIMIT, (candidate - start) / 4)
        val searchFloor = maxOf(minEnd, candidate - maxSnap)
        var probe = candidate - 1
        while (probe > searchFloor && !text[probe].isWhitespace()) {
            probe--
        }
        if (probe >= searchFloor && text[probe].isWhitespace()) {
            candidate = probe
        }
    }
    while (candidate > minEnd && text[candidate - 1].isWhitespace()) {
        candidate--
    }
    return candidate
}

private fun adjustStartForSurrogate(text: String, start: Int, maxStart: Int): Int {
    if (start in 1 until text.length &&
        Character.isLowSurrogate(text[start]) &&
        Character.isHighSurrogate(text[start - 1])
    ) {
        return if (start + 1 <= maxStart) start + 1 else start
    }
    return start
}

private fun adjustEndForSurrogate(text: String, start: Int, end: Int): Int {
    if (end in (start + 1) until text.length &&
        Character.isHighSurrogate(text[end - 1]) &&
        Character.isLowSurrogate(text[end])
    ) {
        return (end - 1).coerceAtLeast(start)
    }
    return end
}

internal fun buildHighlightedAnnotatedString(
    text: String,
    ranges: List<IntRange>,
    highlightStyle: SpanStyle
): AnnotatedString {
    if (text.isEmpty() || ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        for (range in ranges) {
            val start = range.first.coerceIn(0, text.length)
            val endExclusive = (range.last + 1).coerceIn(start, text.length)
            if (start < endExclusive) {
                addStyle(style = highlightStyle, start = start, end = endExclusive)
            }
        }
    }
}

internal data class CardChecklistPreviewItem(
    val lineIndex: Int,
    val text: String,
    val checked: Boolean
)

internal fun extractCardChecklistItems(
    markdown: String,
    maxItems: Int = MAX_CARD_CHECKLIST_ITEMS
): List<CardChecklistPreviewItem> {
    if (markdown.isBlank() || maxItems <= 0) return emptyList()
    val items = ArrayList<CardChecklistPreviewItem>(minOf(maxItems, MAX_CARD_CHECKLIST_ITEMS))
    var activeFenceMarker: String? = null
    for ((lineIndex, line) in markdown.lines().withIndex()) {
        val openMarker = activeFenceMarker
        if (openMarker != null) {
            if (isCardFenceClose(line, openMarker)) {
                activeFenceMarker = null
            }
            continue
        }
        val openedFence = matchCardFenceOpen(line)
        if (openedFence != null) {
            activeFenceMarker = openedFence
            continue
        }
        val match = cardChecklistLineRegex.matchEntire(line) ?: continue
        val text = match.groupValues[2].trim()
        if (text.isEmpty()) continue
        val marker = match.groupValues[1]
        items.add(
            CardChecklistPreviewItem(
                lineIndex = lineIndex,
                text = text,
                checked = marker == "x" || marker == "X"
            )
        )
        if (items.size >= maxItems) break
    }
    return items
}

private fun matchCardFenceOpen(line: String): String? {
    val match = cardFenceOpenRegex.matchEntire(line) ?: return null
    val marker = match.groupValues[1]
    val info = match.groupValues[2].trim()
    if (marker[0] == '`' && info.contains('`')) return null
    return marker
}

private fun isCardFenceClose(line: String, openMarker: String): Boolean {
    val trimmed = line.trimStart(' ', '\t')
    if (line.length - trimmed.length > 3) return false
    val fenceChar = openMarker[0]
    var count = 0
    while (count < trimmed.length && trimmed[count] == fenceChar) {
        count += 1
    }
    if (count < openMarker.length) return false
    return trimmed.substring(count).all { it == ' ' || it == '\t' }
}

private data class DateFormatterCacheKey(
    val locale: Locale,
    val use24Hour: Boolean
)

internal data class CachedDateTimeFormatters(
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter
)

private val dateFormatterCache = ConcurrentHashMap<DateFormatterCacheKey, CachedDateTimeFormatters>()

internal fun getCachedDateTimeFormatters(
    locale: Locale,
    use24Hour: Boolean
): CachedDateTimeFormatters {
    val key = DateFormatterCacheKey(locale, use24Hour)
    return dateFormatterCache.getOrPut(key) {
        if (dateFormatterCache.size >= MAX_DATE_FORMATTER_CACHE_ENTRIES) {
            dateFormatterCache.clear()
        }
        CachedDateTimeFormatters(
            timeFormatter = DateTimeFormatter.ofPattern(
                if (use24Hour) TIME_PATTERN_24H else TIME_PATTERN_12H,
                locale
            ),
            sameYearFormatter = DateTimeFormatter.ofPattern(SHORT_DATE_PATTERN, locale),
            otherYearFormatter = DateTimeFormatter.ofPattern(FULL_DATE_PATTERN, locale)
        )
    }
}

internal data class NoteDateFormatters(
    val zone: ZoneId,
    val today: LocalDate,
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter
)

internal data class NotesListSections(
    val pinned: List<NoteItem>,
    val other: List<NoteItem>,
    val showSectionHeaders: Boolean
)

internal class KeyedTapCooldownGuard(private val cooldownMs: Long = ACTION_COOLDOWN_MS) {
    private val lastTapByKey = HashMap<String, Long>()

    fun allow(key: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        val previous = lastTapByKey[key] ?: 0L
        if (now - previous < cooldownMs) return false
        if (lastTapByKey.size > 64) {
            lastTapByKey.entries.removeAll { (_, ts) -> now - ts >= cooldownMs }
        }
        lastTapByKey[key] = now
        return true
    }
}

internal fun splitNoteSections(
    notes: List<NoteItem>,
    filterMode: NoteFilterMode,
    selectedTag: String?,
    searchQuery: String
): NotesListSections {
    val shouldSplit = filterMode == NoteFilterMode.ALL &&
        selectedTag == null &&
        searchQuery.isBlank()
    if (!shouldSplit) {
        return NotesListSections(
            pinned = emptyList(),
            other = notes,
            showSectionHeaders = false
        )
    }
    val pinned = notes.filter { it.isPinned }
    if (pinned.isEmpty()) {
        return NotesListSections(
            pinned = emptyList(),
            other = notes,
            showSectionHeaders = false
        )
    }
    return NotesListSections(
        pinned = pinned,
        other = notes.filterNot { it.isPinned },
        showSectionHeaders = true
    )
}

private fun cleanMarkdownToPlainText(markdown: String): String {
    if (markdown.isBlank()) return ""
    val withoutFences = fencedBlockRegex.replace(markdown, " ")
    val cleanedLines = withoutFences.lineSequence()
        .map { raw ->
            if (horizontalRuleRegex.matches(raw)) return@map ""
            var line = raw
            line = headingPrefixRegex.replace(line, "")
            line = checklistPrefixRegex.replace(line, "")
            line = bulletPrefixRegex.replace(line, "")
            line = blockquotePrefixRegex.replace(line, "")
            line = imageSyntaxRegex.replace(line, "$1")
            line = markdownLinkRegex.replace(line, "$1")
            line = wikilinkSyntaxRegex.replace(line) { match ->
                val alias = match.groupValues[2].trim()
                if (alias.isNotEmpty()) alias else match.groupValues[1].trim()
            }
            line = inlineFormatRegex.replace(line, "")
            line.trim()
        }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
    return whitespaceRunRegex.replace(cleanedLines, " ").trim()
}

internal fun buildSearchSnippetSource(markdown: String, query: String): String {
    if (markdown.isBlank()) return ""
    val cleaned = cleanMarkdownToPlainText(markdown)
    if (cleaned.isNotEmpty() && findSearchHighlightRanges(cleaned, query).isNotEmpty()) {
        return cleaned
    }
    val fallback = whitespaceRunRegex.replace(markdown, " ").trim()
    return if (fallback.isNotEmpty() && findSearchHighlightRanges(fallback, query).isNotEmpty()) {
        fallback
    } else {
        cleaned
    }
}

internal fun buildMarkdownSnippet(markdown: String): String {
    val collapsed = cleanMarkdownToPlainText(markdown)
    return if (collapsed.length <= SNIPPET_MAX_CHARS) {
        collapsed
    } else {
        collapsed.substring(0, SNIPPET_MAX_CHARS).trimEnd()
    }
}

internal fun formatNoteTimestamp(
    millis: Long,
    formatters: NoteDateFormatters
): String {
    if (millis <= 0L) return ""
    val dateTime = Instant.ofEpochMilli(millis).atZone(formatters.zone)
    val date = dateTime.toLocalDate()
    return when {
        date == formatters.today -> formatters.timeFormatter.format(dateTime)
        date.year == formatters.today.year -> formatters.sameYearFormatter.format(date)
        else -> formatters.otherYearFormatter.format(date)
    }
}

internal fun formatReminderTimestamp(
    millis: Long,
    formatters: NoteDateFormatters
): String {
    if (millis <= 0L) return ""
    val dateTime = Instant.ofEpochMilli(millis).atZone(formatters.zone)
    val date = dateTime.toLocalDate()
    val timeText = formatters.timeFormatter.format(dateTime)
    return when {
        date == formatters.today -> timeText
        date.year == formatters.today.year -> "${formatters.sameYearFormatter.format(date)}, $timeText"
        else -> "${formatters.otherYearFormatter.format(date)}, $timeText"
    }
}

internal fun applyManualOrderOverride(
    notes: List<NoteItem>,
    overrideIds: List<Long>?
): List<NoteItem> {
    if (overrideIds.isNullOrEmpty() || notes.size <= 1) return notes
    val byId = notes.associateBy { it.id }
    val ordered = ArrayList<NoteItem>(notes.size)
    val seen = HashSet<Long>(notes.size)
    for (id in overrideIds) {
        val note = byId[id] ?: continue
        if (seen.add(id)) ordered.add(note)
    }
    for (note in notes) {
        if (seen.add(note.id)) ordered.add(note)
    }
    return ordered
}

internal fun moveNoteIdByDelta(
    ids: List<Long>,
    noteId: Long,
    delta: Int
): List<Long>? {
    if (ids.size < 2 || delta == 0) return null
    val currentIndex = ids.indexOf(noteId)
    if (currentIndex < 0) return null
    val targetIndex = (currentIndex + delta).coerceIn(0, ids.lastIndex)
    if (targetIndex == currentIndex) return null
    val updated = ids.toMutableList()
    val moved = updated.removeAt(currentIndex)
    updated.add(targetIndex, moved)
    return updated
}
