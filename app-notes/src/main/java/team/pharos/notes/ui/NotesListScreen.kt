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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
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
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser

private val ColorRailWidth = 3.dp
private val NotebookDotSize = 8.dp
private val HairlineBorderWidth = 0.5.dp
private val SelectedBorderWidth = 1.5.dp
private val FilterChipVisualHeight = 36.dp
private val FilterChipMinTouchTarget = 44.dp
private val FilterDividerHeight = 20.dp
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
    modifier: Modifier = Modifier
) {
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
            val normalizedQuery = uiState.searchQuery.trim().lowercase(Locale.ROOT)
            val normalizedTag = uiState.selectedTag?.trim()?.removePrefix("#")?.trim()
                ?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            uiState.archivedNotes.filter { note ->
                val matchesSearch = normalizedQuery.isEmpty() ||
                    note.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    (!note.isLocked && note.contentMarkdown.lowercase(Locale.ROOT).contains(normalizedQuery))
                val matchesTag = normalizedTag == null ||
                    (!note.isLocked && note.tags.any { it.trim().removePrefix("#").lowercase(Locale.ROOT) == normalizedTag })
                matchesSearch && matchesTag
            }
        } else {
            displayedNotes
        }
    }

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
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        NotesEmptyStateView(
                            filterMode = effectiveFilterMode,
                            searchQuery = uiState.searchQuery,
                            selectedTag = uiState.selectedTag,
                            onClearSearch = {
                                haptics.tick()
                                onSearchQueryChange("")
                            },
                            onClearTag = {
                                haptics.tick()
                                onSelectTag(null)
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
                                notes = sections.pinned,
                                keyPrefix = "pinned",
                                filterMode = effectiveFilterMode,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onRequestPermanentDelete = {
                                    haptics.tick()
                                    pendingPermanentDelete = it
                                }
                            )

                            if (sections.other.isNotEmpty()) {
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
                                    notes = sections.other,
                                    keyPrefix = "note",
                                    filterMode = effectiveFilterMode,
                                    selectedTag = uiState.selectedTag,
                                    selectedNoteIds = uiState.selectedNoteIds,
                                    isSelectionMode = isSelectionMode,
                                    dateFormatters = dateFormatters,
                                    haptics = haptics,
                                    onNoteClick = safeNoteClick,
                                    onToggleSelection = onToggleSelection,
                                    onSelectTag = onSelectTag,
                                    onTogglePin = safeTogglePin,
                                    onArchiveNote = safeArchiveNote,
                                    onTrashNote = safeTrashNote,
                                    onRestoreNote = safeRestoreNote,
                                    onToggleChecklistLine = safeToggleChecklistLine,
                                    onRequestPermanentDelete = {
                                        haptics.tick()
                                        pendingPermanentDelete = it
                                    }
                                )
                            }
                        } else {
                            noteGridCardItems(
                                notes = effectiveNotes,
                                keyPrefix = "note",
                                filterMode = effectiveFilterMode,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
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
                                notes = sections.pinned,
                                keyPrefix = "pinned",
                                filterMode = effectiveFilterMode,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onRequestPermanentDelete = {
                                    haptics.tick()
                                    pendingPermanentDelete = it
                                }
                            )

                            if (sections.other.isNotEmpty()) {
                                item(key = "section_notes", contentType = "section_header") {
                                    NoteSectionLabel(
                                        title = stringResource(R.string.notes_list_section_notes),
                                        modifier = Modifier.padding(top = PharosSpacing.xs)
                                    )
                                }
                                noteCardItems(
                                    notes = sections.other,
                                    keyPrefix = "note",
                                    filterMode = effectiveFilterMode,
                                    selectedTag = uiState.selectedTag,
                                    selectedNoteIds = uiState.selectedNoteIds,
                                    isSelectionMode = isSelectionMode,
                                    dateFormatters = dateFormatters,
                                    haptics = haptics,
                                    onNoteClick = safeNoteClick,
                                    onToggleSelection = onToggleSelection,
                                    onSelectTag = onSelectTag,
                                    onTogglePin = safeTogglePin,
                                    onArchiveNote = safeArchiveNote,
                                    onTrashNote = safeTrashNote,
                                    onRestoreNote = safeRestoreNote,
                                    onToggleChecklistLine = safeToggleChecklistLine,
                                    onRequestPermanentDelete = {
                                        haptics.tick()
                                        pendingPermanentDelete = it
                                    }
                                )
                            }
                        } else {
                            noteCardItems(
                                notes = effectiveNotes,
                                keyPrefix = "note",
                                filterMode = effectiveFilterMode,
                                selectedTag = uiState.selectedTag,
                                selectedNoteIds = uiState.selectedNoteIds,
                                isSelectionMode = isSelectionMode,
                                dateFormatters = dateFormatters,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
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
    selectedTag: String?,
    selectedNoteIds: Set<Long>,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    haptics: PharosHaptics,
    onNoteClick: (NoteItem) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onSelectTag: (String?) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchiveNote: (NoteItem) -> Unit,
    onTrashNote: (NoteItem) -> Unit,
    onRestoreNote: (NoteItem) -> Unit,
    onToggleChecklistLine: (Long, Int) -> Unit,
    onRequestPermanentDelete: (NoteItem) -> Unit
) {
    items(
        items = notes,
        key = { "${keyPrefix}_${it.id}_${it.uid}" },
        contentType = { if (it.isLocked || it.hasEncryptedPayload) "note_locked" else "note_card" }
    ) { note ->
        NoteListCard(
            note = note,
            filterMode = filterMode,
            selectedTag = selectedTag,
            isSelected = note.id in selectedNoteIds,
            isSelectionMode = isSelectionMode,
            dateFormatters = dateFormatters,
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
            }
        )
    }
}

private fun LazyStaggeredGridScope.noteGridCardItems(
    notes: List<NoteItem>,
    keyPrefix: String,
    filterMode: NoteFilterMode,
    selectedTag: String?,
    selectedNoteIds: Set<Long>,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    haptics: PharosHaptics,
    onNoteClick: (NoteItem) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onSelectTag: (String?) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchiveNote: (NoteItem) -> Unit,
    onTrashNote: (NoteItem) -> Unit,
    onRestoreNote: (NoteItem) -> Unit,
    onToggleChecklistLine: (Long, Int) -> Unit,
    onRequestPermanentDelete: (NoteItem) -> Unit
) {
    staggeredItems(
        items = notes,
        key = { "${keyPrefix}_${it.id}_${it.uid}" },
        contentType = { if (it.isLocked || it.hasEncryptedPayload) "note_grid_locked" else "note_grid_card" }
    ) { note ->
        NoteListCard(
            note = note,
            filterMode = filterMode,
            selectedTag = selectedTag,
            isSelected = note.id in selectedNoteIds,
            isSelectionMode = isSelectionMode,
            dateFormatters = dateFormatters,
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
            }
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
    onToggleMasonryGrid: () -> Unit
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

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
                    }
                }
            }
        },
        modifier = Modifier
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.sm, bottom = PharosSpacing.xs)
    )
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
                    maxLines = 1,
                    softWrap = false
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
                    maxLines = 1,
                    softWrap = false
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
    selectedTag: String?,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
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
    compactMode: Boolean = false
) {
    val isEncrypted = note.isLocked || note.hasEncryptedPayload
    val allChecklistItems = remember(note.contentMarkdown, isEncrypted) {
        if (isEncrypted) emptyList()
        else extractCardChecklistItems(note.contentMarkdown, maxItems = Int.MAX_VALUE)
    }
    val visibleChecklistItems = remember(allChecklistItems) {
        allChecklistItems.take(MAX_CARD_CHECKLIST_ITEMS)
    }
    val checklistOverflowCount = (allChecklistItems.size - visibleChecklistItems.size).coerceAtLeast(0)
    val snippet = remember(note.contentMarkdown, isEncrypted, visibleChecklistItems.isNotEmpty()) {
        if (isEncrypted || visibleChecklistItems.isNotEmpty()) "" else buildMarkdownSnippet(note.contentMarkdown)
    }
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
    val selectedContainerColor = PharosTheme.colors.accentSoft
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
    val border = when {
        isSelected -> BorderStroke(SelectedBorderWidth, MaterialTheme.colorScheme.primary)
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
    val hasTitle = note.title.isNotBlank()
    val untitledLabel = stringResource(R.string.notes_list_untitled)
    val showMetadataRow = (!isEncrypted && (checklistStats.total > 0 || note.tags.isNotEmpty())) ||
        formattedDate.isNotEmpty()

    var overflowExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = cardShape,
        color = containerColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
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
                        text = if (hasTitle) note.title.trim() else untitledLabel,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (hasTitle) FontWeight.SemiBold else FontWeight.Medium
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
                        onToggleLine = onToggleChecklistLine
                    )
                } else if (snippet.isNotEmpty()) {
                    Text(
                        text = snippet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (compactMode) 6 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = PharosSpacing.sm)
                    )
                }

                if (showMetadataRow) {
                    val stackMetadata = compactMode ||
                        LocalConfiguration.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
                    val hasBadges = !isEncrypted && (checklistStats.total > 0 || note.tags.isNotEmpty())
                    val badgesContent: @Composable (Modifier) -> Unit = { flowModifier ->
                        FlowRow(
                            modifier = flowModifier,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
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
            }
        }
    }
}

@Composable
private fun CardChecklistPreview(
    items: List<CardChecklistPreviewItem>,
    overflowCount: Int,
    interactive: Boolean,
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
            text = item.text,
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

    Box(
        modifier = Modifier
            .clip(ChipShape)
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = stringResource(R.string.notes_list_tag_chip, tag),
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
    searchQuery: String,
    selectedTag: String?,
    onClearSearch: () -> Unit,
    onClearTag: () -> Unit,
    onCreateNote: () -> Unit
) {
    val icon: ImageVector
    val title: String
    val description: String
    val actionLabel: String?
    val onAction: (() -> Unit)?

    when {
        searchQuery.isNotBlank() -> {
            icon = Icons.Rounded.SearchOff
            title = stringResource(R.string.notes_list_empty_search_title)
            description = stringResource(R.string.notes_list_empty_search_desc)
            actionLabel = stringResource(R.string.notes_list_clear_search)
            onAction = onClearSearch
        }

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

private fun buildMarkdownSnippet(markdown: String): String {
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
    val collapsed = whitespaceRunRegex.replace(cleanedLines, " ").trim()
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
