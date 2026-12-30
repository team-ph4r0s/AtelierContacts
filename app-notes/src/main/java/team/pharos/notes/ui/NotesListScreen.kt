package team.pharos.notes.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import team.pharos.design.components.PharosLoadingListSkeleton
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteSortOrder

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
            filterArchiveTabNotes(
                archivedNotes = uiState.archivedNotes,
                searchQuery = uiState.searchQuery,
                selectedTag = uiState.selectedTag
            )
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

    val reorderController = rememberNotesListReorderController(
        effectiveNotes = effectiveNotes,
        sections = sections,
        canManualReorder = canManualReorder,
        haptics = haptics,
        onReorderNotes = resolvedOnReorderNotes
    )

    val displayedPinned = remember(sections.pinned, reorderController.localOrderBySection) {
        applyManualOrderOverride(sections.pinned, reorderController.localOrderBySection["pinned"])
    }
    val displayedOther = remember(sections.other, reorderController.localOrderBySection) {
        applyManualOrderOverride(sections.other, reorderController.localOrderBySection["note"])
    }
    val displayedFlat = remember(effectiveNotes, reorderController.localOrderBySection) {
        applyManualOrderOverride(effectiveNotes, reorderController.localOrderBySection["flat"])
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
                                draggedNoteId = reorderController.draggedNoteIdFor("pinned"),
                                dragOffsetY = reorderController.dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> reorderController.moveNoteByDelta("pinned", displayedPinned, noteId, delta) },
                                onDragStart = { noteId -> reorderController.startDrag("pinned", displayedPinned, noteId) },
                                onDragDelta = { noteId, dy, h -> reorderController.dragDelta("pinned", noteId, dy, h) },
                                onDragEnd = { reorderController.endDrag("pinned", sections.pinned) },
                                onDragCancel = reorderController::cancelDrag,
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
                                    draggedNoteId = reorderController.draggedNoteIdFor("note"),
                                    dragOffsetY = reorderController.dragOffsetY,
                                    haptics = haptics,
                                    onNoteClick = safeNoteClick,
                                    onToggleSelection = onToggleSelection,
                                    onSelectTag = onSelectTag,
                                    onTogglePin = safeTogglePin,
                                    onArchiveNote = safeArchiveNote,
                                    onTrashNote = safeTrashNote,
                                    onRestoreNote = safeRestoreNote,
                                    onToggleChecklistLine = safeToggleChecklistLine,
                                    onMoveNote = { noteId, delta -> reorderController.moveNoteByDelta("note", displayedOther, noteId, delta) },
                                    onDragStart = { noteId -> reorderController.startDrag("note", displayedOther, noteId) },
                                    onDragDelta = { noteId, dy, h -> reorderController.dragDelta("note", noteId, dy, h) },
                                    onDragEnd = { reorderController.endDrag("note", sections.other) },
                                    onDragCancel = reorderController::cancelDrag,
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
                                draggedNoteId = reorderController.draggedNoteIdFor("flat"),
                                dragOffsetY = reorderController.dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> reorderController.moveNoteByDelta("flat", displayedFlat, noteId, delta) },
                                onDragStart = { noteId -> reorderController.startDrag("flat", displayedFlat, noteId) },
                                onDragDelta = { noteId, dy, h -> reorderController.dragDelta("flat", noteId, dy, h) },
                                onDragEnd = { reorderController.endDrag("flat", effectiveNotes) },
                                onDragCancel = reorderController::cancelDrag,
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
                                draggedNoteId = reorderController.draggedNoteIdFor("pinned"),
                                dragOffsetY = reorderController.dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> reorderController.moveNoteByDelta("pinned", displayedPinned, noteId, delta) },
                                onDragStart = { noteId -> reorderController.startDrag("pinned", displayedPinned, noteId) },
                                onDragDelta = { noteId, dy, h -> reorderController.dragDelta("pinned", noteId, dy, h) },
                                onDragEnd = { reorderController.endDrag("pinned", sections.pinned) },
                                onDragCancel = reorderController::cancelDrag,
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
                                    draggedNoteId = reorderController.draggedNoteIdFor("note"),
                                    dragOffsetY = reorderController.dragOffsetY,
                                    haptics = haptics,
                                    onNoteClick = safeNoteClick,
                                    onToggleSelection = onToggleSelection,
                                    onSelectTag = onSelectTag,
                                    onTogglePin = safeTogglePin,
                                    onArchiveNote = safeArchiveNote,
                                    onTrashNote = safeTrashNote,
                                    onRestoreNote = safeRestoreNote,
                                    onToggleChecklistLine = safeToggleChecklistLine,
                                    onMoveNote = { noteId, delta -> reorderController.moveNoteByDelta("note", displayedOther, noteId, delta) },
                                    onDragStart = { noteId -> reorderController.startDrag("note", displayedOther, noteId) },
                                    onDragDelta = { noteId, dy, h -> reorderController.dragDelta("note", noteId, dy, h) },
                                    onDragEnd = { reorderController.endDrag("note", sections.other) },
                                    onDragCancel = reorderController::cancelDrag,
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
                                draggedNoteId = reorderController.draggedNoteIdFor("flat"),
                                dragOffsetY = reorderController.dragOffsetY,
                                haptics = haptics,
                                onNoteClick = safeNoteClick,
                                onToggleSelection = onToggleSelection,
                                onSelectTag = onSelectTag,
                                onTogglePin = safeTogglePin,
                                onArchiveNote = safeArchiveNote,
                                onTrashNote = safeTrashNote,
                                onRestoreNote = safeRestoreNote,
                                onToggleChecklistLine = safeToggleChecklistLine,
                                onMoveNote = { noteId, delta -> reorderController.moveNoteByDelta("flat", displayedFlat, noteId, delta) },
                                onDragStart = { noteId -> reorderController.startDrag("flat", displayedFlat, noteId) },
                                onDragDelta = { noteId, dy, h -> reorderController.dragDelta("flat", noteId, dy, h) },
                                onDragEnd = { reorderController.endDrag("flat", effectiveNotes) },
                                onDragCancel = reorderController::cancelDrag,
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
        NotePermanentDeleteDialog(
            target = deleteTarget,
            onConfirm = {
                if (tapGuard.allow("delete:${deleteTarget.id}")) {
                    haptics.warning()
                    pendingPermanentDelete = null
                    onDeletePermanently(deleteTarget)
                }
            },
            onDismiss = { pendingPermanentDelete = null }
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
