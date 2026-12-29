package team.pharos.notes.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosLoadingListSkeleton
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.ChecklistStats
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser

private val ColorRailWidth = 3.dp
private val NotebookDotSize = 8.dp
private val HairlineBorderWidth = 0.5.dp
private val SelectedBorderWidth = 1.5.dp
private val FilterChipVisualHeight = 36.dp
private val FilterChipMinTouchTarget = PharosSpacing.minTouchTarget
private val FilterChipMaxWidth = 220.dp
private val FilterDividerHeight = 20.dp
private val EmptySearchIconPlateSize = 56.dp
private val EmptySearchIconSize = 26.dp
private val EmptySearchVerticalPadding = 32.dp
private val SearchQueryChipMaxWidth = 280.dp
private val SmallIconSize = 14.dp
private val ActionIconSize = 18.dp
private val ChecklistIconSize = 18.dp
private val ChecklistRowMinHeight = 44.dp
private val ChecklistRowCompactHeight = 32.dp
private val ChecklistOverflowStartPadding = 28.dp
private val SelectionBadgeSize = 22.dp
private val SelectionIconSize = 14.dp
private val ListBottomPadding = 88.dp
private val NoteCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val ACTION_COOLDOWN_MS = 450L
private const val EMPTY_STATE_SETTLE_DELAY_MS = 180L
private const val MAX_DATE_FORMATTER_CACHE_ENTRIES = 16
private const val MAX_VISIBLE_TAGS = 3
private const val MAX_CARD_CHECKLIST_ITEMS = 3
private const val SNIPPET_MAX_CHARS = 240
private const val SEARCH_SNIPPET_MAX_CHARS = 180
private const val COMPACT_SEARCH_SNIPPET_MAX_CHARS = 150
private const val SNIPPET_WORD_SNAP_LIMIT = 24
private const val MAX_SEARCH_QUERY_TOKENS = 32
private const val SEARCH_ELLIPSIS = "…"
private const val SEARCH_HIGHLIGHT_LIGHT_ALPHA = 0.20f
private const val SEARCH_HIGHLIGHT_DARK_ALPHA = 0.28f
private const val SUCCESS_TINT_ALPHA = 0.12f
private const val CHECKED_ITEM_TEXT_ALPHA = 0.72f
private const val TINTED_BORDER_LIGHT_ALPHA = 0.22f
private const val TINTED_BORDER_DARK_ALPHA = 0.28f
private const val TINTED_CHIP_LIGHT_ALPHA = 0.70f
private const val TINTED_CHIP_DARK_ALPHA = 0.40f
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val SHORT_DATE_PATTERN = "d MMM"
private const val FULL_DATE_PATTERN = "d MMM yyyy"
private const val CARD_DRAG_SWAP_RATIO = 0.55f
private const val CARD_DRAG_SCALE = 1.015f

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
private val whitespaceRunRegex = Regex("""\s+""")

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

private fun buildHighlightedAnnotatedString(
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

private data class CachedDateTimeFormatters(
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter
)

private val dateFormatterCache = ConcurrentHashMap<DateFormatterCacheKey, CachedDateTimeFormatters>()

private fun getCachedDateTimeFormatters(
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

private data class NoteDateFormatters(
    val zone: ZoneId,
    val today: LocalDate,
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter
)

private data class NotesListSections(
    val pinned: List<NoteItem>,
    val other: List<NoteItem>,
    val showSectionHeaders: Boolean
)

private class KeyedTapCooldownGuard(private val cooldownMs: Long = ACTION_COOLDOWN_MS) {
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

@Composable
fun NotesListScreen(
    uiState: NotesUiState,
    displayedNotes: List<NoteItem>,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilterMode: (NoteFilterMode) -> Unit,
    onSelectNotebook: (Long?) -> Unit,
    onSelectTag: (String?) -> Unit,
    onSelectSortOrder: (NoteSortOrder) -> Unit,
    onNoteClick: (NoteItem) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchiveNote: (NoteItem) -> Unit,
    onTrashNote: (NoteItem) -> Unit,
    onRestoreNote: (NoteItem) -> Unit,
    onDeletePermanently: (NoteItem) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onBulkTrash: () -> Unit,
    onCreateNote: () -> Unit,
    useMasonryGrid: Boolean = false,
    onToggleMasonryGrid: () -> Unit = {},
    onToggleChecklistLine: (noteId: Long, lineIndex: Int) -> Unit = { _, _ -> },
    onReorderNotes: ((List<Long>) -> Unit)? = null,
    onCreateNoteWithText: ((String) -> Unit)? = null,
    openAttachmentsOnlyInArca: Boolean = uiState.openAttachmentsOnlyInArca,
    modifier: Modifier = Modifier
) {
    val resolvedOnReorderNotes: (List<Long>) -> Unit = if (onReorderNotes != null) {
        onReorderNotes
    } else {
        val owner = LocalViewModelStoreOwner.current
        if (owner != null) {
            val vm: NotesViewModel = viewModel(viewModelStoreOwner = owner)
            vm::reorderNotesManually
        } else {
            {}
        }
    }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val gridState = rememberLazyStaggeredGridState()
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val use24Hour = remember(context, configuration) { DateFormat.is24HourFormat(context) }
    val dateFormatters = remember(locale, use24Hour) {
        val zone = ZoneId.systemDefault()
        val cached = getCachedDateTimeFormatters(locale = locale, use24Hour = use24Hour)
        NoteDateFormatters(
            zone = zone,
            today = LocalDate.now(zone),
            timeFormatter = cached.timeFormatter,
            sameYearFormatter = cached.sameYearFormatter,
            otherYearFormatter = cached.otherYearFormatter
        )
    }

    LaunchedEffect(listState, gridState) {
        snapshotFlow { listState.isScrollInProgress || gridState.isScrollInProgress }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                focusManager.clearFocus()
                keyboardController?.hide()
            }
    }
    val haptics = rememberPharosHaptics()
    val tapGuard = remember { KeyedTapCooldownGuard() }
    val isSelectionMode = uiState.selectedNoteIds.isNotEmpty()
    var pendingPermanentDelete by remember { mutableStateOf<NoteItem?>(null) }
    var showOcrSheet by rememberSaveable { mutableStateOf(false) }
    var lastObservedTabName by rememberSaveable { mutableStateOf<String?>(null) }

    val isArchiveTab = uiState.activeTab == PharosNotesTab.ARCHIVE
    val effectiveFilterMode = if (isArchiveTab) NoteFilterMode.ARCHIVED else uiState.filterMode

    LaunchedEffect(uiState.activeTab) {
        val previousTabName = lastObservedTabName
        val currentTabName = uiState.activeTab.name
        if (previousTabName != currentTabName) {
            lastObservedTabName = currentTabName
            if (uiState.activeTab == PharosNotesTab.ARCHIVE) {
                if (uiState.filterMode != NoteFilterMode.ARCHIVED) {
                    onSelectFilterMode(NoteFilterMode.ARCHIVED)
                }
                if (uiState.selectedNotebookId != null) {
                    onSelectNotebook(null)
                }
            } else if (uiState.activeTab == PharosNotesTab.NOTES &&
                uiState.filterMode == NoteFilterMode.ARCHIVED
            ) {
                // Returning to Notes from another tab must clear stale Archive pill state.
                onSelectFilterMode(NoteFilterMode.ALL)
            }
        }
    }

    LaunchedEffect(effectiveFilterMode, uiState.selectedNotebookId, uiState.notebooks) {
        val selectedId = uiState.selectedNotebookId ?: return@LaunchedEffect
        val isNotebookHiddenByMode = effectiveFilterMode == NoteFilterMode.ARCHIVED ||
            effectiveFilterMode == NoteFilterMode.TRASH ||
            effectiveFilterMode == NoteFilterMode.LOCKED
        val isStaleNotebook = uiState.notebooks.isNotEmpty() &&
            uiState.notebooks.none { it.id == selectedId }
        if (isNotebookHiddenByMode || isStaleNotebook) {
            onSelectNotebook(null)
        }
    }

    val safeNoteClick: (NoteItem) -> Unit = { note ->
        if (tapGuard.allow("open:${note.id}")) onNoteClick(note)
    }
    val safeTogglePin: (NoteItem) -> Unit = { note ->
        if (tapGuard.allow("pin:${note.id}")) {
            haptics.tick()
            onTogglePin(note)
        }
    }
    val safeArchiveNote: (NoteItem) -> Unit = { note ->
        if (tapGuard.allow("archive:${note.id}")) {
            haptics.tick()
            onArchiveNote(note)
        }
    }
    val safeTrashNote: (NoteItem) -> Unit = { note ->
        if (tapGuard.allow("trash:${note.id}")) {
            haptics.warning()
            onTrashNote(note)
        }
    }
    val safeRestoreNote: (NoteItem) -> Unit = { note ->
        if (tapGuard.allow("restore:${note.id}")) {
            haptics.confirm()
            onRestoreNote(note)
        }
    }
    val safeCreateNote: () -> Unit = {
        if (tapGuard.allow("create_note")) {
            haptics.confirm()
            onCreateNote()
        }
    }
    val safeBulkTrash: () -> Unit = {
        if (tapGuard.allow("bulk_trash")) {
            haptics.warning()
            onBulkTrash()
        }
    }
    val safeToggleChecklistLine: (Long, Int) -> Unit = { noteId, lineIndex ->
        if (noteId > 0L && lineIndex >= 0) {
            haptics.tick()
            onToggleChecklistLine(noteId, lineIndex)
        }
    }

    val effectiveNotes = remember(
        displayedNotes,
        isArchiveTab,
        uiState.filterMode,
        uiState.archivedNotes,
        uiState.searchQuery,
        uiState.selectedTag
    ) {
        if (isArchiveTab && uiState.filterMode != NoteFilterMode.ARCHIVED) {
            val queryTokens = uiState.searchQuery.trim()
                .split(whitespaceRunRegex)
                .filter { it.isNotEmpty() }
            val normalizedTag = uiState.selectedTag?.trim()?.removePrefix("#")?.trim()
                ?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            uiState.archivedNotes.filter { note ->
                val isProtected = note.isLocked || note.hasEncryptedPayload
                val matchesSearch = queryTokens.isEmpty() || queryTokens.all { token ->
                    note.title.contains(token, ignoreCase = true) ||
                        (!isProtected && note.contentMarkdown.contains(token, ignoreCase = true)) ||
                        (!isProtected && note.tags.any { it.contains(token, ignoreCase = true) })
                }
                val matchesTag = normalizedTag == null ||
                    (!isProtected && note.tags.any { it.trim().removePrefix("#").lowercase(Locale.ROOT) == normalizedTag })
                matchesSearch && matchesTag
            }
        } else {
            displayedNotes
        }
    }

    val activeSearchQuery = remember(uiState.searchQuery) { uiState.searchQuery.trim() }
    val isRussianLocale = remember(locale) { locale.language.equals("ru", ignoreCase = true) }

    val sections = remember(
        effectiveNotes,
        effectiveFilterMode,
        uiState.selectedTag,
        uiState.searchQuery
    ) {
        splitNoteSections(
            notes = effectiveNotes,
            filterMode = effectiveFilterMode,
            selectedTag = uiState.selectedTag,
            searchQuery = uiState.searchQuery
        )
    }

    val nowMillis = System.currentTimeMillis()
    val canManualReorder = uiState.sortOrder == NoteSortOrder.MANUAL &&
        !isSelectionMode &&
        effectiveFilterMode != NoteFilterMode.TRASH &&
        activeSearchQuery.isBlank() &&
        uiState.selectedTag == null

    var draggedSectionKey by remember { mutableStateOf<String?>(null) }
    var draggedNoteId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var localOrderBySection by remember { mutableStateOf<Map<String, List<Long>>>(emptyMap()) }

    LaunchedEffect(effectiveNotes, canManualReorder) {
        localOrderBySection = emptyMap()
        draggedSectionKey = null
        draggedNoteId = null
        dragOffsetY = 0f
    }

    val displayedPinned = remember(sections.pinned, localOrderBySection) {
        applyManualOrderOverride(sections.pinned, localOrderBySection["pinned"])
    }
    val displayedOther = remember(sections.other, localOrderBySection) {
        applyManualOrderOverride(sections.other, localOrderBySection["note"])
    }
    val displayedFlat = remember(effectiveNotes, localOrderBySection) {
        applyManualOrderOverride(effectiveNotes, localOrderBySection["flat"])
    }

    fun commitSectionOrder(sectionKey: String, orderedSectionIds: List<Long>) {
        if (orderedSectionIds.isEmpty()) return
        val fullOrder = if (sections.showSectionHeaders) {
            if (sectionKey == "pinned") {
                orderedSectionIds + sections.other.map { it.id }
            } else {
                sections.pinned.map { it.id } + orderedSectionIds
            }
        } else {
            orderedSectionIds
        }
        resolvedOnReorderNotes(fullOrder)
    }

    fun handleMoveNoteByDelta(sectionKey: String, sectionNotes: List<NoteItem>, noteId: Long, delta: Int) {
        val nextIds = moveNoteIdByDelta(sectionNotes.map { it.id }, noteId, delta) ?: return
        haptics.tick()
        commitSectionOrder(sectionKey, nextIds)
    }

    fun handleDragStart(sectionKey: String, sectionNotes: List<NoteItem>, noteId: Long) {
        if (!canManualReorder) return
        haptics.tick()
        draggedSectionKey = sectionKey
        draggedNoteId = noteId
        dragOffsetY = 0f
        localOrderBySection = mapOf(sectionKey to sectionNotes.map { it.id })
    }

    fun handleDragDelta(sectionKey: String, noteId: Long, deltaY: Float, cardHeightPx: Float) {
        if (draggedSectionKey != sectionKey || draggedNoteId != noteId) return
        val currentIds = localOrderBySection[sectionKey] ?: return
        val idx = currentIds.indexOf(noteId)
        if (idx < 0) return
        val stepPx = cardHeightPx.coerceAtLeast(64f)
        val threshold = stepPx * CARD_DRAG_SWAP_RATIO
        dragOffsetY += deltaY
        if (dragOffsetY > threshold && idx < currentIds.lastIndex) {
            val mutable = currentIds.toMutableList()
            val moved = mutable.removeAt(idx)
            mutable.add(idx + 1, moved)
            localOrderBySection = mapOf(sectionKey to mutable)
            dragOffsetY -= stepPx
            haptics.tick()
        } else if (dragOffsetY < -threshold && idx > 0) {
            val mutable = currentIds.toMutableList()
            val moved = mutable.removeAt(idx)
            mutable.add(idx - 1, moved)
            localOrderBySection = mapOf(sectionKey to mutable)
            dragOffsetY += stepPx
            haptics.tick()
        }
    }

    fun handleDragEnd(sectionKey: String, originalSectionNotes: List<NoteItem>) {
        val finalIds = localOrderBySection[sectionKey]
        val originalIds = originalSectionNotes.map { it.id }
        draggedSectionKey = null
        draggedNoteId = null
        dragOffsetY = 0f
        if (finalIds != null && finalIds != originalIds) {
            commitSectionOrder(sectionKey, finalIds)
        } else {
            localOrderBySection = emptyMap()
        }
    }

    fun handleDragCancel() {
        localOrderBySection = emptyMap()
        draggedSectionKey = null
        draggedNoteId = null
        dragOffsetY = 0f
    }

    var sawContentOrSettled by rememberSaveable { mutableStateOf(!uiState.isLoading) }
    val hasActiveFilter = uiState.searchQuery.isNotBlank() || uiState.selectedTag != null
    LaunchedEffect(uiState.isLoading, effectiveNotes.isNotEmpty(), hasActiveFilter) {
        if (effectiveNotes.isNotEmpty() || hasActiveFilter) {
            sawContentOrSettled = true
        } else if (!uiState.isLoading && !sawContentOrSettled) {
            delay(EMPTY_STATE_SETTLE_DELAY_MS)
            sawContentOrSettled = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedContent(
            targetState = isSelectionMode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "notesListTopControls"
        ) { selecting ->
            if (selecting) {
                MultiSelectBar(
                    selectedCount = uiState.selectedNoteIds.size,
                    showBulkTrash = effectiveFilterMode != NoteFilterMode.TRASH,
                    onClearSelection = {
                        haptics.tick()
                        onClearSelection()
                    },
                    onBulkTrash = safeBulkTrash
                )
            } else {
                NotesSearchAndSortBar(
                    query = uiState.searchQuery,
                    sortOrder = uiState.sortOrder,
                    useMasonryGrid = useMasonryGrid,
                    onQueryChange = onSearchQueryChange,
                    onSelectSortOrder = { order ->
                        haptics.tick()
                        onSelectSortOrder(order)
                    },
                    onToggleMasonryGrid = {
                        haptics.tick()
                        onToggleMasonryGrid()
                    },
                    onOpenOcr = if (!isArchiveTab && effectiveFilterMode != NoteFilterMode.TRASH && onCreateNoteWithText != null) {
                        {
                            haptics.tick()
                            showOcrSheet = true
                        }
                    } else {
                        null
                    },
                    onCreateNote = if (!isArchiveTab && effectiveFilterMode != NoteFilterMode.TRASH) {
                        safeCreateNote
                    } else {
                        null
                    }
                )
            }
        }

        if (!isSelectionMode && (!isArchiveTab || uiState.selectedTag != null)) {
            NotesFilterStrip(
                isArchiveTab = isArchiveTab,
                filterMode = effectiveFilterMode,
                notebooks = uiState.notebooks,
                selectedNotebookId = uiState.selectedNotebookId,
                selectedTag = uiState.selectedTag,
                onSelectFilterMode = { mode ->
                    haptics.tick()
                    if ((mode == NoteFilterMode.ARCHIVED ||
                            mode == NoteFilterMode.TRASH ||
                            mode == NoteFilterMode.LOCKED) &&
                        uiState.selectedNotebookId != null
                    ) {
                        onSelectNotebook(null)
                    }
                    onSelectFilterMode(mode)
                },
                onSelectNotebook = { notebookId ->
                    haptics.tick()
                    onSelectNotebook(notebookId)
                },
                onClearTag = {
                    haptics.tick()
                    onSelectTag(null)
                }
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                (uiState.isLoading || !sawContentOrSettled) && effectiveNotes.isEmpty() -> {
                    PharosLoadingListSkeleton(
                        rowCount = 6,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                effectiveNotes.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        NotesEmptyStateView(
                            filterMode = effectiveFilterMode,
                            isArchiveTab = isArchiveTab,
                            searchQuery = activeSearchQuery,
                            selectedTag = uiState.selectedTag,
                            hasSelectedNotebook = uiState.selectedNotebookId != null,
                            isRussianLocale = isRussianLocale,
                            onClearSearch = {
                                haptics.tick()
                                onSearchQueryChange("")
                            },
                            onClearTag = {
                                haptics.tick()
                                onSelectTag(null)
                            },
                            onResetSearchFilters = {
                                haptics.tick()
                                if (uiState.selectedTag != null) {
                                    onSelectTag(null)
                                }
                                if (uiState.selectedNotebookId != null) {
                                    onSelectNotebook(null)
                                }
                                if (!isArchiveTab && effectiveFilterMode != NoteFilterMode.ALL) {
                                    onSelectFilterMode(NoteFilterMode.ALL)
                                }
                            },
                            onCreateNote = safeCreateNote
                        )
                    }
                }

                useMasonryGrid -> {
                    LazyVerticalStaggeredGrid(
                        state = gridState,
                        columns = StaggeredGridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            top = PharosSpacing.xs,
                            bottom = ListBottomPadding
                        ),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        verticalItemSpacing = PharosSpacing.sm
                    ) {
                        if (sections.showSectionHeaders) {
                            item(
                                key = "section_pinned",
                                contentType = "section_header",
                                span = StaggeredGridItemSpan.FullLine
                            ) {
                                NoteSectionLabel(
                                    title = stringResource(R.string.notes_list_section_pinned)
                                )
                            }
                            noteGridCardItems(
                                notes = displayedPinned,
                                keyPrefix = "pinned",
                                filterMode = effectiveFilterMode,
                                searchQuery = activeSearchQuery,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                nowMillis = nowMillis,
                                isRussianLocale = isRussianLocale,
                                canManualReorder = canManualReorder,
                                draggedNoteId = if (draggedSectionKey == "pinned") draggedNoteId else null,
                                dragOffsetY = dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> handleMoveNoteByDelta("pinned", displayedPinned, noteId, delta) },
                                onDragStart = { noteId -> handleDragStart("pinned", displayedPinned, noteId) },
                                onDragDelta = { noteId, dy, h -> handleDragDelta("pinned", noteId, dy, h) },
                                onDragEnd = { handleDragEnd("pinned", sections.pinned) },
                                onDragCancel = ::handleDragCancel,
                                onRequestPermanentDelete = {
                                    haptics.tick()
                                    pendingPermanentDelete = it
                                }
                            )

                            if (displayedOther.isNotEmpty()) {
                                item(
                                    key = "section_notes",
                                    contentType = "section_header",
                                    span = StaggeredGridItemSpan.FullLine
                                ) {
                                    NoteSectionLabel(
                                        title = stringResource(R.string.notes_list_section_notes),
                                        modifier = Modifier.padding(top = PharosSpacing.xs)
                                    )
                                }
                                noteGridCardItems(
                                    notes = displayedOther,
                                    keyPrefix = "note",
                                    filterMode = effectiveFilterMode,
                                    searchQuery = activeSearchQuery,
                                    selectedTag = uiState.selectedTag,
                                    selectedNoteIds = uiState.selectedNoteIds,
                                    isSelectionMode = isSelectionMode,
                                    dateFormatters = dateFormatters,
                                    nowMillis = nowMillis,
                                    isRussianLocale = isRussianLocale,
                                    canManualReorder = canManualReorder,
                                    draggedNoteId = if (draggedSectionKey == "note") draggedNoteId else null,
                                    dragOffsetY = dragOffsetY,
                                    haptics = haptics,
                                    onNoteClick = safeNoteClick,
                                    onToggleSelection = onToggleSelection,
                                    onSelectTag = onSelectTag,
                                    onTogglePin = safeTogglePin,
                                    onArchiveNote = safeArchiveNote,
                                    onTrashNote = safeTrashNote,
                                    onRestoreNote = safeRestoreNote,
                                    onToggleChecklistLine = safeToggleChecklistLine,
                                    onMoveNote = { noteId, delta -> handleMoveNoteByDelta("note", displayedOther, noteId, delta) },
                                    onDragStart = { noteId -> handleDragStart("note", displayedOther, noteId) },
                                    onDragDelta = { noteId, dy, h -> handleDragDelta("note", noteId, dy, h) },
                                    onDragEnd = { handleDragEnd("note", sections.other) },
                                    onDragCancel = ::handleDragCancel,
                                    onRequestPermanentDelete = {
                                        haptics.tick()
                                        pendingPermanentDelete = it
                                    }
                                )
                            }
                        } else {
                            noteGridCardItems(
                                notes = displayedFlat,
                                keyPrefix = "note",
                                filterMode = effectiveFilterMode,
                                searchQuery = activeSearchQuery,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                nowMillis = nowMillis,
                                isRussianLocale = isRussianLocale,
                                canManualReorder = canManualReorder,
                                draggedNoteId = if (draggedSectionKey == "flat") draggedNoteId else null,
                                dragOffsetY = dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> handleMoveNoteByDelta("flat", displayedFlat, noteId, delta) },
                                onDragStart = { noteId -> handleDragStart("flat", displayedFlat, noteId) },
                                onDragDelta = { noteId, dy, h -> handleDragDelta("flat", noteId, dy, h) },
                                onDragEnd = { handleDragEnd("flat", effectiveNotes) },
                                onDragCancel = ::handleDragCancel,
                                onRequestPermanentDelete = {
                                    haptics.tick()
                                    pendingPermanentDelete = it
                                }
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            top = PharosSpacing.xs,
                            bottom = ListBottomPadding
                        ),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                    ) {
                        if (sections.showSectionHeaders) {
                            item(key = "section_pinned", contentType = "section_header") {
                                NoteSectionLabel(
                                    title = stringResource(R.string.notes_list_section_pinned)
                                )
                            }
                            noteCardItems(
                                notes = displayedPinned,
                                keyPrefix = "pinned",
                                filterMode = effectiveFilterMode,
                                searchQuery = activeSearchQuery,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                nowMillis = nowMillis,
                                isRussianLocale = isRussianLocale,
                                canManualReorder = canManualReorder,
                                draggedNoteId = if (draggedSectionKey == "pinned") draggedNoteId else null,
                                dragOffsetY = dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> handleMoveNoteByDelta("pinned", displayedPinned, noteId, delta) },
                                onDragStart = { noteId -> handleDragStart("pinned", displayedPinned, noteId) },
                                onDragDelta = { noteId, dy, h -> handleDragDelta("pinned", noteId, dy, h) },
                                onDragEnd = { handleDragEnd("pinned", sections.pinned) },
                                onDragCancel = ::handleDragCancel,
                                onRequestPermanentDelete = {
                                    haptics.tick()
                                    pendingPermanentDelete = it
                                }
                            )

                            if (displayedOther.isNotEmpty()) {
                                item(key = "section_notes", contentType = "section_header") {
                                    NoteSectionLabel(
                                        title = stringResource(R.string.notes_list_section_notes),
                                        modifier = Modifier.padding(top = PharosSpacing.xs)
                                    )
                                }
                                noteCardItems(
                                    notes = displayedOther,
                                    keyPrefix = "note",
                                    filterMode = effectiveFilterMode,
                                    searchQuery = activeSearchQuery,
                                    selectedTag = uiState.selectedTag,
                                    selectedNoteIds = uiState.selectedNoteIds,
                                    isSelectionMode = isSelectionMode,
                                    dateFormatters = dateFormatters,
                                    nowMillis = nowMillis,
                                    isRussianLocale = isRussianLocale,
                                    canManualReorder = canManualReorder,
                                    draggedNoteId = if (draggedSectionKey == "note") draggedNoteId else null,
                                    dragOffsetY = dragOffsetY,
                                    haptics = haptics,
                                    onNoteClick = safeNoteClick,
                                    onToggleSelection = onToggleSelection,
                                    onSelectTag = onSelectTag,
                                    onTogglePin = safeTogglePin,
                                    onArchiveNote = safeArchiveNote,
                                    onTrashNote = safeTrashNote,
                                    onRestoreNote = safeRestoreNote,
                                    onToggleChecklistLine = safeToggleChecklistLine,
                                    onMoveNote = { noteId, delta -> handleMoveNoteByDelta("note", displayedOther, noteId, delta) },
                                    onDragStart = { noteId -> handleDragStart("note", displayedOther, noteId) },
                                    onDragDelta = { noteId, dy, h -> handleDragDelta("note", noteId, dy, h) },
                                    onDragEnd = { handleDragEnd("note", sections.other) },
                                    onDragCancel = ::handleDragCancel,
                                    onRequestPermanentDelete = {
                                        haptics.tick()
                                        pendingPermanentDelete = it
                                    }
                                )
                            }
                        } else {
                            noteCardItems(
                                notes = displayedFlat,
                                keyPrefix = "note",
                                filterMode = effectiveFilterMode,
                                searchQuery = activeSearchQuery,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                nowMillis = nowMillis,
                                isRussianLocale = isRussianLocale,
                                canManualReorder = canManualReorder,
                                draggedNoteId = if (draggedSectionKey == "flat") draggedNoteId else null,
                                dragOffsetY = dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> handleMoveNoteByDelta("flat", displayedFlat, noteId, delta) },
                                onDragStart = { noteId -> handleDragStart("flat", displayedFlat, noteId) },
                                onDragDelta = { noteId, dy, h -> handleDragDelta("flat", noteId, dy, h) },
                                onDragEnd = { handleDragEnd("flat", effectiveNotes) },
                                onDragCancel = ::handleDragCancel,
                                onRequestPermanentDelete = {
                                    haptics.tick()
                                    pendingPermanentDelete = it
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val deleteTarget = pendingPermanentDelete
    if (deleteTarget != null) {
        val displayTitle = deleteTarget.title.trim().ifEmpty {
            stringResource(R.string.notes_list_untitled)
        }
        AlertDialog(
            onDismissRequest = { pendingPermanentDelete = null },
            title = {
                Text(
                    text = stringResource(R.string.notes_list_delete_confirm_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.notes_list_delete_confirm_body, displayTitle),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    onClick = {
                        if (tapGuard.allow("delete:${deleteTarget.id}")) {
                            haptics.warning()
                            pendingPermanentDelete = null
                            onDeletePermanently(deleteTarget)
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.notes_list_delete_confirm_action),
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    onClick = { pendingPermanentDelete = null }
                ) {
                    Text(
                        text = stringResource(R.string.notes_list_cancel),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    NotesListOcrModalHost(
        visible = showOcrSheet,
        openAttachmentsOnlyInArca = openAttachmentsOnlyInArca,
        isRussian = isRussianLocale,
        onCreateNewNote = { extractedText ->
            showOcrSheet = false
            onCreateNoteWithText?.invoke(extractedText)
        },
        onDismiss = { showOcrSheet = false }
    )
}

@Composable
private fun NoteSectionLabel(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = PharosSpacing.xxs, top = PharosSpacing.xxs)
            .semantics { heading() }
    )
}

private fun LazyListScope.noteCardItems(
    notes: List<NoteItem>,
    keyPrefix: String,
    filterMode: NoteFilterMode,
    searchQuery: String,
    selectedTag: String?,
    selectedNoteIds: Set<Long>,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    nowMillis: Long,
    isRussianLocale: Boolean,
    canManualReorder: Boolean,
    draggedNoteId: Long?,
    dragOffsetY: Float,
    haptics: PharosHaptics,
    onNoteClick: (NoteItem) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onSelectTag: (String?) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchiveNote: (NoteItem) -> Unit,
    onTrashNote: (NoteItem) -> Unit,
    onRestoreNote: (NoteItem) -> Unit,
    onToggleChecklistLine: (Long, Int) -> Unit,
    onMoveNote: (noteId: Long, delta: Int) -> Unit,
    onDragStart: (noteId: Long) -> Unit,
    onDragDelta: (noteId: Long, deltaY: Float, cardHeightPx: Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onRequestPermanentDelete: (NoteItem) -> Unit
) {
    val indexByKey = HashMap<Pair<Long, String>, Int>(notes.size)
    notes.forEachIndexed { idx, item -> indexByKey[item.id to item.uid] = idx }
    val showReorder = canManualReorder && notes.size > 1
    items(
        items = notes,
        key = { "${keyPrefix}_${it.id}_${it.uid}" },
        contentType = { if (it.isLocked || it.hasEncryptedPayload) "note_locked" else "note_card" }
    ) { note ->
        val noteIndex = indexByKey[note.id to note.uid] ?: -1
        val isDragged = draggedNoteId != null && draggedNoteId == note.id
        NoteListCard(
            note = note,
            filterMode = filterMode,
            searchQuery = searchQuery,
            selectedTag = selectedTag,
            isSelected = note.id in selectedNoteIds,
            isSelectionMode = isSelectionMode,
            dateFormatters = dateFormatters,
            nowMillis = nowMillis,
            isRussianLocale = isRussianLocale,
            showManualReorderControls = showReorder,
            canMoveUp = noteIndex > 0,
            canMoveDown = noteIndex in 0 until notes.lastIndex,
            isDragged = isDragged,
            dragTranslationY = if (isDragged) dragOffsetY else 0f,
            onClick = {
                if (isSelectionMode) {
                    haptics.tick()
                    onToggleSelection(note.id)
                } else {
                    onNoteClick(note)
                }
            },
            onLongClick = {
                haptics.confirm()
                onToggleSelection(note.id)
            },
            onTagClick = { tag ->
                haptics.tick()
                onSelectTag(tag)
            },
            onTogglePin = {
                onTogglePin(note)
            },
            onArchiveNote = {
                onArchiveNote(note)
            },
            onTrashNote = {
                onTrashNote(note)
            },
            onRestoreNote = {
                onRestoreNote(note)
            },
            onRequestPermanentDelete = {
                onRequestPermanentDelete(note)
            },
            onToggleSelection = {
                haptics.tick()
                onToggleSelection(note.id)
            },
            onToggleChecklistLine = { lineIndex ->
                onToggleChecklistLine(note.id, lineIndex)
            },
            onMoveUp = { onMoveNote(note.id, -1) },
            onMoveDown = { onMoveNote(note.id, 1) },
            onDragStart = { onDragStart(note.id) },
            onDragDelta = { dy, cardHeightPx -> onDragDelta(note.id, dy, cardHeightPx) },
            onDragEnd = onDragEnd,
            onDragCancel = onDragCancel
        )
    }
}

private fun LazyStaggeredGridScope.noteGridCardItems(
    notes: List<NoteItem>,
    keyPrefix: String,
    filterMode: NoteFilterMode,
    searchQuery: String,
    selectedTag: String?,
    selectedNoteIds: Set<Long>,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    nowMillis: Long,
    isRussianLocale: Boolean,
    canManualReorder: Boolean,
    draggedNoteId: Long?,
    dragOffsetY: Float,
    haptics: PharosHaptics,
    onNoteClick: (NoteItem) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onSelectTag: (String?) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchiveNote: (NoteItem) -> Unit,
    onTrashNote: (NoteItem) -> Unit,
    onRestoreNote: (NoteItem) -> Unit,
    onToggleChecklistLine: (Long, Int) -> Unit,
    onMoveNote: (noteId: Long, delta: Int) -> Unit,
    onDragStart: (noteId: Long) -> Unit,
    onDragDelta: (noteId: Long, deltaY: Float, cardHeightPx: Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onRequestPermanentDelete: (NoteItem) -> Unit
) {
    val indexByKey = HashMap<Pair<Long, String>, Int>(notes.size)
    notes.forEachIndexed { idx, item -> indexByKey[item.id to item.uid] = idx }
    val showReorder = canManualReorder && notes.size > 1
    staggeredItems(
        items = notes,
        key = { "${keyPrefix}_${it.id}_${it.uid}" },
        contentType = { if (it.isLocked || it.hasEncryptedPayload) "note_grid_locked" else "note_grid_card" }
    ) { note ->
        val noteIndex = indexByKey[note.id to note.uid] ?: -1
        val isDragged = draggedNoteId != null && draggedNoteId == note.id
        NoteListCard(
            note = note,
            filterMode = filterMode,
            searchQuery = searchQuery,
            selectedTag = selectedTag,
            isSelected = note.id in selectedNoteIds,
            isSelectionMode = isSelectionMode,
            dateFormatters = dateFormatters,
            nowMillis = nowMillis,
            isRussianLocale = isRussianLocale,
            showManualReorderControls = showReorder,
            canMoveUp = noteIndex > 0,
            canMoveDown = noteIndex in 0 until notes.lastIndex,
            isDragged = isDragged,
            dragTranslationY = if (isDragged) dragOffsetY else 0f,
            compactMode = true,
            onClick = {
                if (isSelectionMode) {
                    haptics.tick()
                    onToggleSelection(note.id)
                } else {
                    onNoteClick(note)
                }
            },
            onLongClick = {
                haptics.confirm()
                onToggleSelection(note.id)
            },
            onTagClick = { tag ->
                haptics.tick()
                onSelectTag(tag)
            },
            onTogglePin = {
                onTogglePin(note)
            },
            onArchiveNote = {
                onArchiveNote(note)
            },
            onTrashNote = {
                onTrashNote(note)
            },
            onRestoreNote = {
                onRestoreNote(note)
            },
            onRequestPermanentDelete = {
                onRequestPermanentDelete(note)
            },
            onToggleSelection = {
                haptics.tick()
                onToggleSelection(note.id)
            },
            onToggleChecklistLine = { lineIndex ->
                onToggleChecklistLine(note.id, lineIndex)
            },
            onMoveUp = { onMoveNote(note.id, -1) },
            onMoveDown = { onMoveNote(note.id, 1) },
            onDragStart = { onDragStart(note.id) },
            onDragDelta = { dy, cardHeightPx -> onDragDelta(note.id, dy, cardHeightPx) },
            onDragEnd = onDragEnd,
            onDragCancel = onDragCancel
        )
    }
}

@Composable
private fun NotesSearchAndSortBar(
    query: String,
    sortOrder: NoteSortOrder,
    useMasonryGrid: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectSortOrder: (NoteSortOrder) -> Unit,
    onToggleMasonryGrid: () -> Unit,
    onOpenOcr: (() -> Unit)? = null,
    onCreateNote: (() -> Unit)? = null
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.sm, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        PharosSearchBar(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.notes_list_search_placeholder),
            clearContentDescription = stringResource(R.string.notes_list_clear_search),
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleMasonryGrid,
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = if (useMasonryGrid) {
                                Icons.Rounded.ViewAgenda
                            } else {
                                Icons.Rounded.GridView
                            },
                            contentDescription = stringResource(
                                if (useMasonryGrid) {
                                    R.string.notes_list_view_list
                                } else {
                                    R.string.notes_list_view_grid
                                }
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(ActionIconSize)
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { sortMenuExpanded = true },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = stringResource(R.string.notes_list_sort_menu),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_updated),
                                selected = sortOrder == NoteSortOrder.UPDATED_DESC,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.UPDATED_DESC)
                                }
                            )
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_created),
                                selected = sortOrder == NoteSortOrder.CREATED_DESC,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.CREATED_DESC)
                                }
                            )
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_title),
                                selected = sortOrder == NoteSortOrder.TITLE_ASC,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.TITLE_ASC)
                                }
                            )
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_manual),
                                selected = sortOrder == NoteSortOrder.MANUAL,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.MANUAL)
                                }
                            )
                        }
                    }
                }
            },
            modifier = Modifier.weight(1f)
        )
        if (onOpenOcr != null) {
            Box {
                IconButton(
                    onClick = { overflowMenuExpanded = true },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.notes_list_action_more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(ActionIconSize)
                    )
                }
                DropdownMenu(
                    expanded = overflowMenuExpanded,
                    onDismissRequest = { overflowMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.notes_ocr_action),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DocumentScanner,
                                contentDescription = null,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        },
                        onClick = {
                            overflowMenuExpanded = false
                            onOpenOcr()
                        }
                    )
                    if (onCreateNote != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.notes_list_create_note),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                            },
                            onClick = {
                                overflowMenuExpanded = false
                                onCreateNote()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ActionIconSize)
                )
            }
        } else {
            null
        },
        onClick = onClick
    )
}

@Composable
private fun MultiSelectBar(
    selectedCount: Int,
    showBulkTrash: Boolean,
    onClearSelection: () -> Unit,
    onBulkTrash: () -> Unit
) {
    val isDark = PharosTheme.colors.isDark
    val border = if (!isDark) {
        BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.sm, bottom = PharosSpacing.xs),
        shape = ControlShape,
        color = PharosTheme.colors.accentSoft,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PharosSpacing.minTouchTarget)
                .padding(horizontal = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClearSelection,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.notes_list_clear_selection),
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ActionIconSize)
                )
            }

            Text(
                text = stringResource(R.string.notes_list_selected_count, selectedCount),
                style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.SemiBold),
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (showBulkTrash) {
                IconButton(
                    onClick = onBulkTrash,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.notes_list_bulk_trash),
                        tint = PharosTheme.colors.danger,
                        modifier = Modifier.size(ActionIconSize + 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NotesFilterStrip(
    isArchiveTab: Boolean,
    filterMode: NoteFilterMode,
    notebooks: List<Notebook>,
    selectedNotebookId: Long?,
    selectedTag: String?,
    onSelectFilterMode: (NoteFilterMode) -> Unit,
    onSelectNotebook: (Long?) -> Unit,
    onClearTag: () -> Unit
) {
    val showNotebooks = !isArchiveTab &&
        notebooks.size > 1 &&
        filterMode != NoteFilterMode.TRASH &&
        filterMode != NoteFilterMode.ARCHIVED &&
        filterMode != NoteFilterMode.LOCKED

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectedTag != null) {
            item(key = "active_tag_chip", contentType = "active_tag_chip") {
                ActiveTagClearChip(
                    tag = selectedTag,
                    onClear = onClearTag
                )
            }
        }

        if (!isArchiveTab) {
            item(key = "filter_all", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_all),
                    selected = filterMode == NoteFilterMode.ALL,
                    onClick = { onSelectFilterMode(NoteFilterMode.ALL) }
                )
            }
            item(key = "filter_pinned", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_pinned),
                    selected = filterMode == NoteFilterMode.PINNED,
                    onClick = { onSelectFilterMode(NoteFilterMode.PINNED) }
                )
            }
            item(key = "filter_locked", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_locked),
                    selected = filterMode == NoteFilterMode.LOCKED,
                    onClick = { onSelectFilterMode(NoteFilterMode.LOCKED) }
                )
            }
            item(key = "filter_trash", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_trash),
                    selected = filterMode == NoteFilterMode.TRASH,
                    onClick = { onSelectFilterMode(NoteFilterMode.TRASH) }
                )
            }
        }

        if (showNotebooks) {
            item(key = "notebook_divider", contentType = "divider") {
                VerticalDivider(
                    modifier = Modifier.height(FilterDividerHeight),
                    thickness = HairlineBorderWidth,
                    color = PharosTheme.colors.hairline
                )
            }
            items(
                items = notebooks,
                key = { "notebook_${it.id}" },
                contentType = { "notebook_chip" }
            ) { notebook ->
                val isSelected = notebook.id == selectedNotebookId
                FilterPillChip(
                    label = notebook.name,
                    selected = isSelected,
                    leadingDotColor = if (notebook.colorArgb != 0) Color(notebook.colorArgb) else null,
                    onClick = {
                        onSelectNotebook(if (isSelected) null else notebook.id)
                    }
                )
            }
        }
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    leadingDotColor: Color? = null
) {
    val isDark = PharosTheme.colors.isDark
    val backgroundColor = if (selected) {
        PharosTheme.colors.accentSoft
    } else {
        PharosTheme.colors.surfaceSubtle
    }
    val contentColor = if (selected) {
        PharosTheme.colors.accentInk
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val border = if (!selected && !isDark) {
        BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Box(
        modifier = Modifier
            .defaultMinSize(
                minWidth = FilterChipMinTouchTarget,
                minHeight = FilterChipMinTouchTarget
            )
            .widthIn(max = FilterChipMaxWidth)
            .clip(PillShape)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = PillShape,
            color = backgroundColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.heightIn(min = FilterChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (leadingDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(NotebookDotSize)
                            .clip(CircleShape)
                            .background(leadingDotColor)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ActiveTagClearChip(
    tag: String,
    onClear: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(
                minWidth = FilterChipMinTouchTarget,
                minHeight = FilterChipMinTouchTarget
            )
            .widthIn(max = FilterChipMaxWidth)
            .clip(PillShape)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.notes_list_clear_tag),
                onClick = onClear
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = PillShape,
            color = MaterialTheme.colorScheme.primary,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.heightIn(min = FilterChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(start = PharosSpacing.sm, end = PharosSpacing.xs, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.notes_list_tag_chip, tag),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.notes_list_clear_tag),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(SmallIconSize)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun NoteListCard(
    note: NoteItem,
    filterMode: NoteFilterMode,
    searchQuery: String = "",
    selectedTag: String?,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    nowMillis: Long = System.currentTimeMillis(),
    isRussianLocale: Boolean = false,
    showManualReorderControls: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    isDragged: Boolean = false,
    dragTranslationY: Float = 0f,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onTagClick: (String) -> Unit,
    onTogglePin: () -> Unit,
    onArchiveNote: () -> Unit,
    onTrashNote: () -> Unit,
    onRestoreNote: () -> Unit,
    onRequestPermanentDelete: () -> Unit,
    onToggleSelection: () -> Unit,
    onToggleChecklistLine: (Int) -> Unit = {},
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onDragStart: () -> Unit = {},
    onDragDelta: (deltaY: Float, cardHeightPx: Float) -> Unit = { _, _ -> },
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {},
    compactMode: Boolean = false
) {
    val isEncrypted = note.isLocked || note.hasEncryptedPayload
    val isSearching = searchQuery.isNotBlank()
    val allChecklistItems = remember(note.contentMarkdown, isEncrypted) {
        if (isEncrypted) emptyList()
        else extractCardChecklistItems(note.contentMarkdown, maxItems = Int.MAX_VALUE)
    }
    val visibleChecklistItems = remember(allChecklistItems) {
        allChecklistItems.take(MAX_CARD_CHECKLIST_ITEMS)
    }
    val checklistOverflowCount = (allChecklistItems.size - visibleChecklistItems.size).coerceAtLeast(0)
    val visibleChecklistHasSearchMatch = remember(visibleChecklistItems, searchQuery) {
        if (searchQuery.isBlank() || visibleChecklistItems.isEmpty()) {
            false
        } else {
            visibleChecklistItems.any { item ->
                findSearchHighlightRanges(item.text, searchQuery).isNotEmpty()
            }
        }
    }
    val snippetMaxChars = if (compactMode) COMPACT_SEARCH_SNIPPET_MAX_CHARS else SEARCH_SNIPPET_MAX_CHARS
    val snippetResult = remember(
        note.contentMarkdown,
        isEncrypted,
        visibleChecklistItems.isNotEmpty(),
        visibleChecklistHasSearchMatch,
        searchQuery,
        snippetMaxChars
    ) {
        when {
            isEncrypted -> "" to emptyList()
            visibleChecklistItems.isNotEmpty() -> {
                if (searchQuery.isNotBlank() && !visibleChecklistHasSearchMatch) {
                    val rawSearchText = buildSearchSnippetSource(note.contentMarkdown, searchQuery)
                    val highlighted = buildHighlightedSnippet(
                        rawSnippet = rawSearchText,
                        query = searchQuery,
                        maxChars = snippetMaxChars
                    )
                    if (highlighted.second.isNotEmpty()) highlighted else ("" to emptyList())
                } else {
                    "" to emptyList()
                }
            }
            searchQuery.isNotBlank() -> {
                val rawSearchText = buildSearchSnippetSource(note.contentMarkdown, searchQuery)
                buildHighlightedSnippet(
                    rawSnippet = rawSearchText,
                    query = searchQuery,
                    maxChars = snippetMaxChars
                )
            }
            else -> buildMarkdownSnippet(note.contentMarkdown) to emptyList()
        }
    }
    val snippet = snippetResult.first
    val snippetHighlightRanges = snippetResult.second
    val checklistStats = remember(note.contentMarkdown, isEncrypted) {
        if (isEncrypted) ChecklistStats(checked = 0, total = 0)
        else WikilinkParser.countChecklist(note.contentMarkdown)
    }
    val timestampMillis = if (filterMode == NoteFilterMode.TRASH) {
        note.trashedAtMillis ?: note.updatedAtMillis.takeIf { it > 0L } ?: note.createdAtMillis
    } else {
        note.updatedAtMillis.takeIf { it > 0L } ?: note.createdAtMillis
    }
    val formattedDate = remember(timestampMillis, dateFormatters) {
        formatNoteTimestamp(timestampMillis, dateFormatters)
    }

    val isDark = PharosTheme.colors.isDark
    val cardShape = NoteCardShape
    val baseCardSurface = MaterialTheme.colorScheme.surface
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val selectedContainerColor = PharosTheme.colors.accentSoft
    val accentInkColor = PharosTheme.colors.accentInk
    val hasColorTint = note.colorArgb != 0
    val containerColor = remember(
        isSelected,
        hasColorTint,
        note.colorArgb,
        isDark,
        baseCardSurface,
        selectedContainerColor
    ) {
        when {
            isSelected -> selectedContainerColor
            hasColorTint -> {
                val tintAlpha = if (isDark) NOTE_TINT_DARK_ALPHA else NOTE_TINT_LIGHT_ALPHA
                Color(note.colorArgb).copy(alpha = tintAlpha).compositeOver(baseCardSurface)
            }
            else -> baseCardSurface
        }
    }
    val highlightBg = remember(
        isDark,
        isSelected,
        hasColorTint,
        primaryColor,
        selectedContainerColor,
        containerColor
    ) {
        if (!isSelected && !hasColorTint) {
            selectedContainerColor
        } else {
            primaryColor.copy(
                alpha = if (isDark) SEARCH_HIGHLIGHT_DARK_ALPHA else SEARCH_HIGHLIGHT_LIGHT_ALPHA
            ).compositeOver(containerColor)
        }
    }
    val highlightColor = if (!isSelected && !hasColorTint) {
        accentInkColor
    } else {
        onSurfaceColor
    }
    val highlightStyle = remember(highlightBg, highlightColor) {
        SpanStyle(
            background = highlightBg,
            color = highlightColor,
            fontWeight = FontWeight.SemiBold
        )
    }
    val border = when {
        isSelected || isDragged -> BorderStroke(SelectedBorderWidth, primaryColor)
        hasColorTint -> BorderStroke(
            HairlineBorderWidth,
            Color(note.colorArgb).copy(
                alpha = if (isDark) TINTED_BORDER_DARK_ALPHA else TINTED_BORDER_LIGHT_ALPHA
            )
        )
        !isDark -> BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline)
        else -> null
    }
    val isTintedCard = hasColorTint && !isSelected
    val hasColorRail = hasColorTint
    val trimmedTitle = remember(note.title) { note.title.trim() }
    val hasTitle = trimmedTitle.isNotEmpty()
    val untitledLabel = stringResource(R.string.notes_list_untitled)
    val titleDisplayText = if (hasTitle) trimmedTitle else untitledLabel
    val titleHighlightRanges = remember(trimmedTitle, hasTitle, searchQuery) {
        if (hasTitle && searchQuery.isNotBlank()) {
            findSearchHighlightRanges(trimmedTitle, searchQuery)
        } else {
            emptyList()
        }
    }
    val highlightedTitle = remember(titleDisplayText, titleHighlightRanges, highlightStyle) {
        buildHighlightedAnnotatedString(titleDisplayText, titleHighlightRanges, highlightStyle)
    }
    val highlightedSnippet = remember(snippet, snippetHighlightRanges, highlightStyle) {
        buildHighlightedAnnotatedString(snippet, snippetHighlightRanges, highlightStyle)
    }
    val activeReminderMillis = note.reminderAtMillis?.takeIf { it > nowMillis }
    val hasVisibleBadge = !isEncrypted && note.badgeKey.isNotEmpty()
    val cardFontFamily = remember(isEncrypted, note.fontStyle) {
        if (isEncrypted || note.fontStyle == NoteFontStyle.DEFAULT) {
            null
        } else {
            note.fontStyle.toFontFamily()
        }
    }
    val showMetadataRow = activeReminderMillis != null ||
        hasVisibleBadge ||
        (!isEncrypted && (checklistStats.total > 0 || note.tags.isNotEmpty())) ||
        formattedDate.isNotEmpty()

    var overflowExpanded by remember { mutableStateOf(false) }
    var cardHeightPx by remember { mutableFloatStateOf(0f) }
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragDelta by rememberUpdatedState(onDragDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)

    Surface(
        shape = cardShape,
        color = containerColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragged) 1f else 0f)
            .graphicsLayer {
                translationY = if (isDragged) dragTranslationY else 0f
                val scale = if (isDragged) CARD_DRAG_SCALE else 1f
                scaleX = scale
                scaleY = scale
            }
            .onSizeChanged { cardHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .clip(cardShape)
            .semantics { this.selected = isSelected }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            if (hasColorRail) {
                Box(
                    modifier = Modifier
                        .width(ColorRailWidth)
                        .fillMaxHeight()
                        .background(Color(note.colorArgb))
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = PharosSpacing.md,
                        end = if (isSelectionMode) PharosSpacing.md else PharosSpacing.xxs,
                        top = PharosSpacing.sm,
                        bottom = PharosSpacing.sm
                    ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSelectionMode) {
                        SelectionIndicator(
                            isSelected = isSelected,
                            modifier = Modifier.padding(end = PharosSpacing.sm)
                        )
                    }

                    Text(
                        text = highlightedTitle,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (hasTitle) FontWeight.SemiBold else FontWeight.Medium,
                            fontFamily = cardFontFamily ?: MaterialTheme.typography.titleMedium.fontFamily
                        ),
                        color = if (hasTitle) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = if (compactMode) 3 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = if (compactMode && !isSelectionMode) PharosSpacing.xs else 0.dp)
                    )

                    if (!isSelectionMode) {
                        if (filterMode == NoteFilterMode.TRASH) {
                            IconButton(
                                onClick = onRestoreNote,
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestoreFromTrash,
                                    contentDescription = stringResource(R.string.notes_list_action_restore),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                            }
                            if (!compactMode) {
                                IconButton(
                                    onClick = onRequestPermanentDelete,
                                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteForever,
                                        contentDescription = stringResource(R.string.notes_list_action_delete_permanently),
                                        tint = PharosTheme.colors.danger,
                                        modifier = Modifier.size(ActionIconSize)
                                    )
                                }
                            }
                        } else {
                            if (!compactMode) {
                                IconButton(
                                    onClick = onTogglePin,
                                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = if (note.isPinned) {
                                            Icons.Rounded.PushPin
                                        } else {
                                            Icons.Outlined.PushPin
                                        },
                                        contentDescription = stringResource(
                                            if (note.isPinned) {
                                                R.string.notes_list_action_unpin
                                            } else {
                                                R.string.notes_list_action_pin
                                            }
                                        ),
                                        tint = if (note.isPinned) {
                                            PharosTheme.colors.accentInk
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(ActionIconSize)
                                    )
                                }
                            } else if (note.isPinned) {
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = null,
                                    tint = PharosTheme.colors.accentInk,
                                    modifier = Modifier
                                        .padding(end = 2.dp)
                                        .size(SmallIconSize)
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { overflowExpanded = true },
                                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.notes_list_action_more),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(ActionIconSize)
                                    )
                                }
                                DropdownMenu(
                                    expanded = overflowExpanded,
                                    onDismissRequest = { overflowExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(
                                                    if (note.isPinned) {
                                                        R.string.notes_list_action_unpin
                                                    } else {
                                                        R.string.notes_list_action_pin
                                                    }
                                                ),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (note.isPinned) {
                                                    Icons.Rounded.PushPin
                                                } else {
                                                    Icons.Outlined.PushPin
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onTogglePin()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(
                                                    if (note.isArchived) {
                                                        R.string.notes_list_action_unarchive
                                                    } else {
                                                        R.string.notes_list_action_archive
                                                    }
                                                ),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (note.isArchived) {
                                                    Icons.Rounded.Unarchive
                                                } else {
                                                    Icons.Rounded.Archive
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onArchiveNote()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.notes_list_action_select),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onToggleSelection()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.notes_list_action_trash),
                                                color = PharosTheme.colors.danger,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = null,
                                                tint = PharosTheme.colors.danger,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onTrashNote()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (isEncrypted) {
                    Row(
                        modifier = Modifier.padding(end = PharosSpacing.sm, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(SmallIconSize)
                        )
                        Text(
                            text = stringResource(R.string.notes_list_encrypted_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else if (visibleChecklistItems.isNotEmpty()) {
                    CardChecklistPreview(
                        items = visibleChecklistItems,
                        overflowCount = checklistOverflowCount,
                        interactive = !isSelectionMode && filterMode != NoteFilterMode.TRASH,
                        searchQuery = searchQuery,
                        highlightStyle = highlightStyle,
                        onToggleLine = onToggleChecklistLine
                    )
                    if (isSearching && snippet.isNotEmpty()) {
                        Text(
                            text = highlightedSnippet,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = cardFontFamily ?: MaterialTheme.typography.bodySmall.fontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (compactMode) 3 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(end = PharosSpacing.sm, top = 2.dp)
                        )
                    }
                } else if (snippet.isNotEmpty()) {
                    Text(
                        text = highlightedSnippet,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = cardFontFamily ?: MaterialTheme.typography.bodyMedium.fontFamily
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (compactMode) 6 else if (isSearching) 4 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = PharosSpacing.sm)
                    )
                }

                if (showMetadataRow) {
                    val stackMetadata = compactMode ||
                        LocalConfiguration.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
                    val hasBadges = activeReminderMillis != null ||
                        hasVisibleBadge ||
                        (!isEncrypted && (checklistStats.total > 0 || note.tags.isNotEmpty()))
                    val badgesContent: @Composable (Modifier) -> Unit = { flowModifier ->
                        FlowRow(
                            modifier = flowModifier,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (hasVisibleBadge) {
                                NoteBadgeChip(
                                    badgeKey = note.badgeKey,
                                    isRussian = isRussianLocale
                                )
                            }
                            if (activeReminderMillis != null) {
                                ReminderBadge(
                                    triggerAtMillis = activeReminderMillis,
                                    isEncrypted = isEncrypted,
                                    isTintedCard = isTintedCard,
                                    dateFormatters = dateFormatters
                                )
                            }
                            if (!isEncrypted && checklistStats.total > 0) {
                                ChecklistBadge(
                                    stats = checklistStats,
                                    isTintedCard = isTintedCard
                                )
                            }
                            if (!isEncrypted && note.tags.isNotEmpty()) {
                                val visibleTags = note.tags.take(MAX_VISIBLE_TAGS)
                                val remainingCount = note.tags.size - visibleTags.size
                                visibleTags.forEach { tag ->
                                    NoteTagPill(
                                        tag = tag,
                                        isActive = tag.equals(selectedTag, ignoreCase = true),
                                        isTintedCard = isTintedCard,
                                        searchQuery = searchQuery,
                                        highlightStyle = highlightStyle,
                                        onClick = {
                                            if (isSelectionMode) {
                                                onClick()
                                            } else {
                                                onTagClick(tag)
                                            }
                                        }
                                    )
                                }
                                if (remainingCount > 0) {
                                    TagOverflowPill(
                                        remainingCount = remainingCount,
                                        isTintedCard = isTintedCard
                                    )
                                }
                            }
                        }
                    }

                    if (stackMetadata) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = PharosSpacing.sm, top = PharosSpacing.xxs),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (hasBadges) {
                                badgesContent(Modifier.fillMaxWidth())
                            }
                            if (formattedDate.isNotEmpty()) {
                                Text(
                                    text = formattedDate,
                                    style = PharosTextStyles.tabularNumberCaption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = PharosSpacing.sm, top = PharosSpacing.xxs),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                        ) {
                            badgesContent(Modifier.weight(1f))
                            if (formattedDate.isNotEmpty()) {
                                Text(
                                    text = formattedDate,
                                    style = PharosTextStyles.tabularNumberCaption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (showManualReorderControls) {
                    val dragHandleDesc = stringResource(R.string.notes_list_drag_handle_cd)
                    val moveUpDesc = stringResource(R.string.notes_list_move_up)
                    val moveDownDesc = stringResource(R.string.notes_list_move_down)
                    HorizontalDivider(
                        thickness = HairlineBorderWidth,
                        color = PharosTheme.colors.hairline,
                        modifier = Modifier.padding(end = PharosSpacing.sm, top = PharosSpacing.xxs)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(PharosSpacing.minTouchTarget)
                                .pointerInput(note.id, showManualReorderControls) {
                                    detectVerticalDragGestures(
                                        onDragStart = { latestOnDragStart() },
                                        onDragEnd = { latestOnDragEnd() },
                                        onDragCancel = { latestOnDragCancel() },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            latestOnDragDelta(dragAmount, cardHeightPx)
                                        }
                                    )
                                }
                                .semantics { contentDescription = dragHandleDesc },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragHandle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = moveUpDesc,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = moveDownDesc,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardChecklistPreview(
    items: List<CardChecklistPreviewItem>,
    overflowCount: Int,
    interactive: Boolean,
    searchQuery: String,
    highlightStyle: SpanStyle,
    onToggleLine: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items.forEach { item ->
            key(item.lineIndex) {
                CardChecklistPreviewRow(
                    item = item,
                    interactive = interactive,
                    searchQuery = searchQuery,
                    highlightStyle = highlightStyle,
                    onToggle = { onToggleLine(item.lineIndex) }
                )
            }
        }
        if (overflowCount > 0) {
            Text(
                text = stringResource(R.string.notes_list_tags_overflow, overflowCount),
                style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(
                    start = ChecklistOverflowStartPadding,
                    top = 2.dp
                )
            )
        }
    }
}

@Composable
private fun CardChecklistPreviewRow(
    item: CardChecklistPreviewItem,
    interactive: Boolean,
    searchQuery: String,
    highlightStyle: SpanStyle,
    onToggle: () -> Unit
) {
    val stateLabel = stringResource(
        if (item.checked) {
            R.string.notes_editor_checklist_checked
        } else {
            R.string.notes_editor_checklist_unchecked
        }
    )
    val textColor = if (item.checked) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = CHECKED_ITEM_TEXT_ALPHA)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val textDecoration = if (item.checked) {
        TextDecoration.LineThrough
    } else {
        TextDecoration.None
    }
    val iconTint = if (item.checked) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val itemHighlightRanges = remember(item.text, searchQuery) {
        if (searchQuery.isNotBlank()) {
            findSearchHighlightRanges(item.text, searchQuery)
        } else {
            emptyList()
        }
    }
    val highlightedItemText = remember(item.text, itemHighlightRanges, highlightStyle) {
        buildHighlightedAnnotatedString(item.text, itemHighlightRanges, highlightStyle)
    }

    val rowModifier = if (interactive) {
        Modifier
            .fillMaxWidth()
            .heightIn(min = ChecklistRowMinHeight)
            .clip(ChipShape)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { stateDescription = stateLabel }
            .padding(horizontal = 2.dp, vertical = 6.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .heightIn(min = ChecklistRowCompactHeight)
            .semantics { stateDescription = stateLabel }
            .padding(horizontal = 2.dp, vertical = 4.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = if (item.checked) {
                Icons.Rounded.CheckBox
            } else {
                Icons.Outlined.CheckBoxOutlineBlank
            },
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(ChecklistIconSize)
        )
        Text(
            text = highlightedItemText,
            style = MaterialTheme.typography.bodyMedium.copy(
                textDecoration = textDecoration
            ),
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SelectionIndicator(
    isSelected: Boolean,
    modifier: Modifier = Modifier
) {
    if (isSelected) {
        Box(
            modifier = modifier
                .size(SelectionBadgeSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(SelectionIconSize)
            )
        }
    } else {
        Surface(
            modifier = modifier.size(SelectionBadgeSize),
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(SelectedBorderWidth, MaterialTheme.colorScheme.outline)
        ) {}
    }
}

@Composable
private fun ReminderBadge(
    triggerAtMillis: Long,
    isEncrypted: Boolean,
    isTintedCard: Boolean = false,
    dateFormatters: NoteDateFormatters
) {
    val isDark = PharosTheme.colors.isDark
    val bgColor = if (isTintedCard) {
        MaterialTheme.colorScheme.surface.copy(
            alpha = if (isDark) TINTED_CHIP_DARK_ALPHA else TINTED_CHIP_LIGHT_ALPHA
        )
    } else {
        PharosTheme.colors.accentSoft
    }
    val fgColor = PharosTheme.colors.accentInk
    val label = if (isEncrypted) {
        stringResource(R.string.notes_list_reminder_masked)
    } else {
        remember(triggerAtMillis, dateFormatters) {
            formatReminderTimestamp(triggerAtMillis, dateFormatters)
        }
    }

    Row(
        modifier = Modifier
            .clip(ChipShape)
            .background(bgColor)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
            color = fgColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ChecklistBadge(
    stats: ChecklistStats,
    isTintedCard: Boolean = false
) {
    val complete = stats.isComplete
    val isDark = PharosTheme.colors.isDark
    val bgColor = when {
        complete -> PharosTheme.colors.success.copy(alpha = SUCCESS_TINT_ALPHA)
        isTintedCard -> MaterialTheme.colorScheme.surface.copy(
            alpha = if (isDark) TINTED_CHIP_DARK_ALPHA else TINTED_CHIP_LIGHT_ALPHA
        )
        else -> PharosTheme.colors.surfaceSubtle
    }
    val fgColor = if (complete) {
        PharosTheme.colors.success
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .clip(ChipShape)
            .background(bgColor)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = if (complete) Icons.Rounded.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = stringResource(R.string.notes_list_checklist_progress, stats.checked, stats.total),
            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
            color = fgColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun NoteTagPill(
    tag: String,
    isActive: Boolean,
    isTintedCard: Boolean = false,
    searchQuery: String = "",
    highlightStyle: SpanStyle? = null,
    onClick: () -> Unit
) {
    val isDark = PharosTheme.colors.isDark
    val bgColor = when {
        isActive -> PharosTheme.colors.accentSoft
        isTintedCard -> MaterialTheme.colorScheme.surface.copy(
            alpha = if (isDark) TINTED_CHIP_DARK_ALPHA else TINTED_CHIP_LIGHT_ALPHA
        )
        else -> PharosTheme.colors.surfaceSubtle
    }
    val fgColor = if (isActive) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
    val tagLabel = stringResource(R.string.notes_list_tag_chip, tag)
    val tagText = remember(tagLabel, isActive, searchQuery, highlightStyle) {
        if (!isActive && searchQuery.isNotBlank() && highlightStyle != null) {
            val ranges = findSearchHighlightRanges(tagLabel, searchQuery)
            buildHighlightedAnnotatedString(tagLabel, ranges, highlightStyle)
        } else {
            AnnotatedString(tagLabel)
        }
    }

    Box(
        modifier = Modifier
            .clip(ChipShape)
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = tagText,
            style = MaterialTheme.typography.labelSmall,
            color = fgColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TagOverflowPill(
    remainingCount: Int,
    isTintedCard: Boolean = false
) {
    val isDark = PharosTheme.colors.isDark
    val bgColor = if (isTintedCard) {
        MaterialTheme.colorScheme.surface.copy(
            alpha = if (isDark) TINTED_CHIP_DARK_ALPHA else TINTED_CHIP_LIGHT_ALPHA
        )
    } else {
        PharosTheme.colors.surfaceSubtle
    }
    Box(
        modifier = Modifier
            .clip(ChipShape)
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Text(
            text = stringResource(R.string.notes_list_tags_overflow, remainingCount),
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun NotesEmptyStateView(
    filterMode: NoteFilterMode,
    isArchiveTab: Boolean,
    searchQuery: String,
    selectedTag: String?,
    hasSelectedNotebook: Boolean,
    isRussianLocale: Boolean,
    onClearSearch: () -> Unit,
    onClearTag: () -> Unit,
    onResetSearchFilters: () -> Unit,
    onCreateNote: () -> Unit
) {
    if (searchQuery.isNotBlank()) {
        val hasNonTagFilters = hasSelectedNotebook || (!isArchiveTab && filterMode != NoteFilterMode.ALL)
        val hasExtraFilters = selectedTag != null || hasNonTagFilters
        val secondaryLabel = when {
            !hasExtraFilters -> null
            selectedTag != null && !hasNonTagFilters -> stringResource(R.string.notes_list_clear_tag)
            isRussianLocale -> "Сбросить фильтры"
            else -> "Reset filters"
        }
        val onSecondaryAction: (() -> Unit)? = when {
            !hasExtraFilters -> null
            selectedTag != null && !hasNonTagFilters -> onClearTag
            else -> onResetSearchFilters
        }
        NotesSearchEmptyState(
            query = searchQuery,
            secondaryLabel = secondaryLabel,
            onClearSearch = onClearSearch,
            onSecondaryAction = onSecondaryAction
        )
        return
    }

    val icon: ImageVector
    val title: String
    val description: String
    val actionLabel: String?
    val onAction: (() -> Unit)?

    when {
        selectedTag != null -> {
            icon = Icons.Rounded.Tag
            title = stringResource(R.string.notes_list_empty_tag_title, selectedTag)
            description = stringResource(R.string.notes_list_empty_tag_desc)
            actionLabel = stringResource(R.string.notes_list_clear_tag)
            onAction = onClearTag
        }

        filterMode == NoteFilterMode.PINNED -> {
            icon = Icons.Outlined.PushPin
            title = stringResource(R.string.notes_list_empty_pinned_title)
            description = stringResource(R.string.notes_list_empty_pinned_desc)
            actionLabel = null
            onAction = null
        }

        filterMode == NoteFilterMode.ARCHIVED -> {
            icon = Icons.Outlined.Archive
            title = stringResource(R.string.notes_list_empty_archived_title)
            description = stringResource(R.string.notes_list_empty_archived_desc)
            actionLabel = null
            onAction = null
        }

        filterMode == NoteFilterMode.LOCKED -> {
            icon = Icons.Outlined.Lock
            title = stringResource(R.string.notes_list_empty_locked_title)
            description = stringResource(R.string.notes_list_empty_locked_desc)
            actionLabel = null
            onAction = null
        }

        filterMode == NoteFilterMode.TRASH -> {
            icon = Icons.Outlined.DeleteOutline
            title = stringResource(R.string.notes_list_empty_trash_title)
            description = stringResource(R.string.notes_list_empty_trash_desc)
            actionLabel = null
            onAction = null
        }

        else -> {
            icon = Icons.Outlined.Description
            title = stringResource(R.string.notes_list_empty_all_title)
            description = stringResource(R.string.notes_list_empty_all_desc)
            actionLabel = stringResource(R.string.notes_list_create_note)
            onAction = onCreateNote
        }
    }

    PharosEmptyState(
        icon = icon,
        title = title,
        description = description,
        actionLabel = actionLabel,
        onAction = onAction,
        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    )
}

@Composable
private fun NotesSearchEmptyState(
    query: String,
    secondaryLabel: String?,
    onClearSearch: () -> Unit,
    onSecondaryAction: (() -> Unit)?
) {
    val isDark = PharosTheme.colors.isDark
    val chipBorder = if (!isDark) {
        BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xxl, vertical = EmptySearchVerticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(EmptySearchIconPlateSize)
                .clip(CircleShape)
                .background(PharosTheme.colors.surfaceSubtle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.SearchOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EmptySearchIconSize)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.md))

        Text(
            text = stringResource(R.string.notes_list_empty_search_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        Surface(
            shape = PillShape,
            color = PharosTheme.colors.surfaceSubtle,
            border = chipBorder,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.widthIn(max = SearchQueryChipMaxWidth)
        ) {
            Text(
                text = "«$query»",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        Text(
            text = stringResource(R.string.notes_list_empty_search_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(PharosSpacing.lg))

        Button(
            onClick = onClearSearch,
            shape = ControlShape,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.notes_list_clear_search),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!secondaryLabel.isNullOrBlank() && onSecondaryAction != null) {
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
            TextButton(
                onClick = onSecondaryAction,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun splitNoteSections(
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

private fun buildSearchSnippetSource(markdown: String, query: String): String {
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

private fun buildMarkdownSnippet(markdown: String): String {
    val collapsed = cleanMarkdownToPlainText(markdown)
    return if (collapsed.length <= SNIPPET_MAX_CHARS) {
        collapsed
    } else {
        collapsed.substring(0, SNIPPET_MAX_CHARS).trimEnd()
    }
}

private fun formatNoteTimestamp(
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

private fun formatReminderTimestamp(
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

private fun applyManualOrderOverride(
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

private fun moveNoteIdByDelta(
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
