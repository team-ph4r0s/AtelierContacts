package team.pharos.notes.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.NameAndNoteNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.interop.ArcaInstallStatus
import team.pharos.interop.ArcaSafeOpener
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteBacklink
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NoteGraph
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteLinkColorMode
import team.pharos.notes.core.NoteLinkColorState
import team.pharos.notes.core.NotePaperStyle
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.crypto.LockedNoteCrypto
import team.pharos.notes.data.NoteLinkColorStore
import team.pharos.notes.data.NotesRepository
import team.pharos.notes.export.NoteExportEngine
import team.pharos.notes.export.NotePdfExporter
import team.pharos.notes.media.NoteAttachmentHelper
import team.pharos.notes.reminder.NoteReminderScheduler
import team.pharos.notes.sync.NotesSyncController
import team.pharos.notes.widget.NotesWidgetUpdater
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

private const val PREFS_NAME = "pharos_notes_prefs"
private const val KEY_USE_MASONRY_GRID = "pref_use_masonry_grid"
private const val SEARCH_DEBOUNCE_MS = 150L
private const val TRASH_RETENTION_DAYS = 30L
private const val AUDIT_FLOW_STOP_TIMEOUT_MS = 5_000L
private const val DRAFT_UID_DOMAIN = "pharos.local"
private const val ATTACHMENTS_PREFIX = "attachments/"
private const val MIN_LAYOUT_SWAP_TOKEN_LENGTH = 3
private const val MIN_LAYOUT_SWAP_LETTERS = 2

enum class NoteExportFormat {
    MARKDOWN,
    PLAIN_TEXT,
    HTML,
    PDF,
}

private data class DisplayFilterInput(
    val searchQuery: String,
    val filterMode: NoteFilterMode,
    val sortOrder: NoteSortOrder,
    val selectedNotebookId: Long?,
    val selectedTag: String?,
    val activeNotes: List<NoteItem>,
    val archivedNotes: List<NoteItem>,
    val trashedNotes: List<NoteItem>,
    val lockedNotes: List<NoteItem>,
    val searchResults: List<NoteItem>,
) {
    companion object {
        fun from(state: NotesUiState): DisplayFilterInput = DisplayFilterInput(
            searchQuery = state.searchQuery,
            filterMode = state.filterMode,
            sortOrder = state.sortOrder,
            selectedNotebookId = state.selectedNotebookId,
            selectedTag = state.selectedTag,
            activeNotes = state.activeNotes,
            archivedNotes = state.archivedNotes,
            trashedNotes = state.trashedNotes,
            lockedNotes = state.lockedNotes,
            searchResults = state.searchResults,
        )
    }
}

private data class PreparedSearchToken(
    val lower: String,
    val swappedLower: String?,
    val tagCandidateLower: String?,
    val tagCandidateSwappedLower: String?,
)

private fun splitSearchTokens(query: String): List<String> {
    if (query.isBlank()) return emptyList()
    val tokens = ArrayList<String>()
    var start = -1
    for (i in query.indices) {
        if (query[i].isWhitespace()) {
            if (start >= 0) {
                tokens.add(query.substring(start, i))
                start = -1
            }
        } else if (start < 0) {
            start = i
        }
    }
    if (start >= 0) {
        tokens.add(query.substring(start))
    }
    return tokens
}

private fun computeLayoutSwapCandidate(lowerToken: String): String? {
    if (lowerToken.length < MIN_LAYOUT_SWAP_TOKEN_LENGTH) return null
    var letterCount = 0
    for (ch in lowerToken) {
        if (ch.isLetter()) {
            letterCount += 1
            if (letterCount >= MIN_LAYOUT_SWAP_LETTERS) break
        }
    }
    if (letterCount < MIN_LAYOUT_SWAP_LETTERS) return null
    val swapped = NameAndNoteNormalizer.swapKeyboardLayout(lowerToken).lowercase(Locale.ROOT)
    return swapped.takeIf { it != lowerToken }
}

private fun prepareSearchTokens(query: String): List<PreparedSearchToken> {
    val rawTokens = splitSearchTokens(query)
    if (rawTokens.isEmpty()) return emptyList()
    val seen = HashSet<String>(rawTokens.size)
    val prepared = ArrayList<PreparedSearchToken>(rawTokens.size)
    for (raw in rawTokens) {
        val lower = raw.lowercase(Locale.ROOT)
        if (!seen.add(lower)) continue
        val swappedLower = computeLayoutSwapCandidate(lower)
        val tagCandidateLower = if (
            lower.length > 1 &&
            lower[0] == '#' &&
            lower[1] != '#' &&
            lower.substring(1).any(Char::isLetterOrDigit)
        ) {
            lower.substring(1)
        } else {
            null
        }
        val tagCandidateSwappedLower = tagCandidateLower?.let(::computeLayoutSwapCandidate)
        prepared.add(
            PreparedSearchToken(
                lower = lower,
                swappedLower = swappedLower,
                tagCandidateLower = tagCandidateLower,
                tagCandidateSwappedLower = tagCandidateSwappedLower,
            )
        )
    }
    return prepared
}

private fun containsPreparedToken(haystackLower: String, token: PreparedSearchToken): Boolean {
    if (haystackLower.isEmpty()) return false
    if (haystackLower.contains(token.lower)) return true
    val swapped = token.swappedLower
    return swapped != null && haystackLower.contains(swapped)
}

private fun tagMatchesPreparedToken(tagLower: String, token: PreparedSearchToken): Boolean {
    if (tagLower.isEmpty()) return false
    if (tagLower.contains(token.lower)) return true
    val swapped = token.swappedLower
    if (swapped != null && tagLower.contains(swapped)) return true
    val tagCandidate = token.tagCandidateLower ?: return false
    val cleanTag = tagLower.trim().removePrefix("#").trim()
    if (cleanTag.isEmpty()) return false
    if (cleanTag.contains(tagCandidate)) return true
    val tagCandidateSwapped = token.tagCandidateSwappedLower
    return tagCandidateSwapped != null && cleanTag.contains(tagCandidateSwapped)
}

private fun matchesPreparedSearch(
    note: NoteItem,
    tokens: List<PreparedSearchToken>,
    allowBodySearch: Boolean = true,
): Boolean {
    if (tokens.isEmpty()) return true
    val canSearchBody = allowBodySearch && !note.isLocked && !note.hasEncryptedPayload
    val titleLower = note.title.lowercase(Locale.ROOT)
    var tagsLower: List<String>? = null
    var bodyLower: String? = null

    for (token in tokens) {
        if (containsPreparedToken(titleLower, token)) continue

        if (canSearchBody && note.tags.isNotEmpty()) {
            val resolvedTags = tagsLower ?: note.tags.map { it.lowercase(Locale.ROOT) }.also { tagsLower = it }
            if (resolvedTags.any { tagMatchesPreparedToken(it, token) }) continue
        }

        if (canSearchBody && note.contentMarkdown.isNotEmpty()) {
            val resolvedBody = bodyLower ?: note.contentMarkdown.lowercase(Locale.ROOT).also { bodyLower = it }
            if (containsPreparedToken(resolvedBody, token)) continue
        }

        return false
    }
    return true
}

internal fun matchesNoteSearch(note: NoteItem, query: String): Boolean {
    if (query.isBlank()) return true
    val tokens = prepareSearchTokens(query)
    if (tokens.isEmpty()) return true
    return matchesPreparedSearch(note, tokens)
}

internal fun computeToggledChecklistMarkdown(note: NoteItem, lineIndex: Int): String? {
    if (note.isLocked || note.hasEncryptedPayload || note.isTrashed) return null
    if (lineIndex < 0) return null
    val markdown = note.contentMarkdown
    if (markdown.isEmpty()) return null
    var lineCount = 1
    var i = 0
    while (i < markdown.length) {
        val ch = markdown[i]
        if (ch == '\r') {
            lineCount += 1
            if (i + 1 < markdown.length && markdown[i + 1] == '\n') {
                i += 1
            }
        } else if (ch == '\n') {
            lineCount += 1
        }
        i += 1
    }
    if (lineIndex >= lineCount) return null
    val updatedMarkdown = MarkdownBlockParser.toggleChecklistAtLine(markdown, lineIndex)
    return updatedMarkdown.takeIf { it != markdown }
}

private fun collectExcludedIds(vararg lists: List<NoteItem>): Set<Long> {
    var total = 0
    for (list in lists) total += list.size
    if (total == 0) return emptySet()
    val excluded = HashSet<Long>(total)
    for (list in lists) {
        for (note in list) {
            if (note.id > 0L) excluded.add(note.id)
        }
    }
    return excluded
}

private fun mergeSearchCandidates(
    primary: List<NoteItem>,
    secondary: List<NoteItem>,
    excludedIds: Set<Long>,
): List<NoteItem> {
    if (secondary.isEmpty()) return primary
    if (primary.isEmpty()) {
        return if (excludedIds.isEmpty()) {
            secondary
        } else {
            secondary.filter { it.id <= 0L || it.id !in excludedIds }
        }
    }
    val seenIds = HashSet<Long>(primary.size + secondary.size)
    val seenUids = HashSet<String>(primary.size + secondary.size)
    val merged = ArrayList<NoteItem>(primary.size + secondary.size)
    for (note in primary) {
        merged.add(note)
        if (note.id > 0L) seenIds.add(note.id)
        if (note.uid.isNotBlank()) seenUids.add(note.uid)
    }
    for (note in secondary) {
        if (note.id > 0L && (note.id in excludedIds || note.id in seenIds)) continue
        if (note.uid.isNotBlank() && note.uid in seenUids) continue
        merged.add(note)
        if (note.id > 0L) seenIds.add(note.id)
        if (note.uid.isNotBlank()) seenUids.add(note.uid)
    }
    return merged
}

private fun computeDisplayedNotesFromInput(input: DisplayFilterInput): List<NoteItem> {
    val searchTokens = prepareSearchTokens(input.searchQuery)
    val isSearching = searchTokens.isNotEmpty()
    val base = if (isSearching) {
        when (input.filterMode) {
            NoteFilterMode.ALL -> {
                val excludedIds = collectExcludedIds(
                    input.archivedNotes,
                    input.trashedNotes,
                    input.lockedNotes,
                )
                mergeSearchCandidates(
                    primary = input.activeNotes,
                    secondary = input.searchResults,
                    excludedIds = excludedIds,
                ).filter { note ->
                    !note.isArchived &&
                        !note.isTrashed &&
                        !note.isLocked &&
                        !note.hasEncryptedPayload &&
                        matchesPreparedSearch(note, searchTokens)
                }
            }
            NoteFilterMode.PINNED -> {
                val excludedIds = collectExcludedIds(
                    input.archivedNotes,
                    input.trashedNotes,
                    input.lockedNotes,
                )
                mergeSearchCandidates(
                    primary = input.activeNotes,
                    secondary = input.searchResults,
                    excludedIds = excludedIds,
                ).filter { note ->
                    note.isPinned &&
                        !note.isArchived &&
                        !note.isTrashed &&
                        !note.isLocked &&
                        !note.hasEncryptedPayload &&
                        matchesPreparedSearch(note, searchTokens)
                }
            }
            NoteFilterMode.ARCHIVED -> {
                val excludedIds = collectExcludedIds(
                    input.activeNotes,
                    input.trashedNotes,
                    input.lockedNotes,
                )
                mergeSearchCandidates(
                    primary = input.archivedNotes,
                    secondary = input.searchResults,
                    excludedIds = excludedIds,
                ).filter { note ->
                    note.isArchived &&
                        !note.isTrashed &&
                        !note.isLocked &&
                        !note.hasEncryptedPayload &&
                        matchesPreparedSearch(note, searchTokens)
                }
            }
            NoteFilterMode.TRASH -> input.trashedNotes.filter { note ->
                matchesPreparedSearch(note, searchTokens)
            }
            NoteFilterMode.LOCKED -> input.lockedNotes.filter { note ->
                matchesPreparedSearch(note, searchTokens, allowBodySearch = false)
            }
        }
    } else {
        when (input.filterMode) {
            NoteFilterMode.ALL -> input.activeNotes
            NoteFilterMode.PINNED -> input.activeNotes.filter { it.isPinned }
            NoteFilterMode.ARCHIVED -> input.archivedNotes
            NoteFilterMode.TRASH -> input.trashedNotes
            NoteFilterMode.LOCKED -> input.lockedNotes
        }
    }

    val byNotebook = input.selectedNotebookId?.let { notebookId ->
        base.filter { it.notebookId == notebookId }
    } ?: base

    val normalizedTag = normalizeTag(input.selectedTag)
    val byTag = if (normalizedTag != null) {
        byNotebook.filter { note ->
            !note.isLocked && !note.hasEncryptedPayload && note.tags.any { normalizeTag(it) == normalizedTag }
        }
    } else {
        byNotebook
    }

    val comparator: Comparator<NoteItem> = if (input.sortOrder == NoteSortOrder.MANUAL) {
        compareBy<NoteItem>({ !it.isPinned }, { it.manualSortOrder }, { -it.updatedAtMillis })
            .thenByDescending { it.id }
    } else {
        val secondaryComparator: Comparator<NoteItem> = when (input.sortOrder) {
            NoteSortOrder.UPDATED_DESC -> compareByDescending<NoteItem> { it.updatedAtMillis }
                .thenByDescending { it.id }
            NoteSortOrder.CREATED_DESC -> compareByDescending<NoteItem> { it.createdAtMillis }
                .thenByDescending { it.id }
            NoteSortOrder.TITLE_ASC -> compareBy<NoteItem> { it.title.lowercase(Locale.ROOT) }
                .thenByDescending { it.updatedAtMillis }
                .thenByDescending { it.id }
            NoteSortOrder.MANUAL -> compareBy<NoteItem> { it.manualSortOrder }
                .thenByDescending { it.updatedAtMillis }
                .thenByDescending { it.id }
        }
        val pinFirst = input.filterMode == NoteFilterMode.ALL || input.filterMode == NoteFilterMode.PINNED
        if (pinFirst) {
            compareByDescending<NoteItem> { it.isPinned }.then(secondaryComparator)
        } else {
            secondaryComparator
        }
    }

    return byTag.sortedWith(comparator)
}

fun computeDisplayedNotes(state: NotesUiState): List<NoteItem> =
    computeDisplayedNotesFromInput(DisplayFilterInput.from(state))

private fun normalizeTag(raw: String?): String? =
    raw?.trim()?.removePrefix("#")?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

private fun normalizeAttachmentPath(rawPath: String): String =
    rawPath.trim().removePrefix(ATTACHMENTS_PREFIX)

private fun deriveAllTags(notes: List<NoteItem>): List<String> =
    notes.asSequence()
        .filter { !it.isTrashed && !it.isLocked && !it.hasEncryptedPayload }
        .flatMap { it.tags.asSequence() }
        .mapNotNull { normalizeTag(it) }
        .distinct()
        .sorted()
        .toList()

private fun generateDraftUid(): String = "${UUID.randomUUID()}@$DRAFT_UID_DOMAIN"

class NotesViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = NotesRepository(appContext)
    private val linkColorStore = NoteLinkColorStore.getInstance(appContext)
    val syncController = NotesSyncController(appContext)

    val linkColorState: StateFlow<NoteLinkColorState> = linkColorStore.state

    private val _uiState = MutableStateFlow(
        NotesUiState(
            voiceRecordingLegalConsentAcknowledged = repository.isVoiceRecordingLegalConsentAcknowledged(),
            openAttachmentsOnlyInArca = repository.isOpenAttachmentsOnlyInArca(),
        )
    )
    val uiState: StateFlow<NotesUiState> = _uiState.asStateFlow()

    private val _displayedNotes = MutableStateFlow<List<NoteItem>>(emptyList())
    val displayedNotes: StateFlow<List<NoteItem>> = _displayedNotes.asStateFlow()

    private val _noteCountsByNotebook = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val noteCountsByNotebook: StateFlow<Map<Long, Int>> = _noteCountsByNotebook.asStateFlow()

    private val _localGraph = MutableStateFlow(NoteGraph(nodes = emptyList(), edges = emptyList()))
    val localGraph: StateFlow<NoteGraph> = _localGraph.asStateFlow()

    private val _focusedBacklinks = MutableStateFlow<List<NoteBacklink>>(emptyList())
    val focusedBacklinks: StateFlow<List<NoteBacklink>> = _focusedBacklinks.asStateFlow()

    private val _focusedOutgoingLinks = MutableStateFlow<List<NoteItem>>(emptyList())
    val focusedOutgoingLinks: StateFlow<List<NoteItem>> = _focusedOutgoingLinks.asStateFlow()

    private val _focusedGraphNoteId = MutableStateFlow<Long?>(null)

    private val _useMasonryGrid = MutableStateFlow(prefs.getBoolean(KEY_USE_MASONRY_GRID, false))
    val useMasonryGrid: StateFlow<Boolean> = _useMasonryGrid.asStateFlow()

    private val _syncSetupState = MutableStateFlow(SyncSetupUiState())
    val syncSetupState: StateFlow<SyncSetupUiState> = _syncSetupState.asStateFlow()

    val auditEntries: StateFlow<List<NetworkAuditEntry>> = syncController
        .observeAuditEntries()
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(AUDIT_FLOW_STOP_TIMEOUT_MS),
            initialValue = emptyList(),
        )

    private val sessionLock = Any()
    private val unlockedSessionPassphrases = HashMap<Long, CharArray>()
    private val _hasUnlockedLockedNote = MutableStateFlow(false)
    val hasUnlockedLockedNote: StateFlow<Boolean> = _hasUnlockedLockedNote.asStateFlow()
    private val sessionKeyToPersistedId = HashMap<String, Long>()
    private val inFlightSaveFingerprints = HashMap<String, SaveFingerprint>()
    private val lockEpochs = HashMap<Long, Long>()
    private val lockingNoteIds = HashSet<Long>()
    private var activeEditorSessionKey: String? = null
    private var inFlightSaveCount: Int = 0

    // Serializes saves with lock/unlock/removeLock transitions to prevent plaintext/ciphertext races.
    private val saveMutex = Mutex()
    private val pinActionGuard = KeyedActionGuard<Long>()
    private val checklistToggleGuard = KeyedActionGuard<String>()
    private val lockActionGuard = KeyedActionGuard<Long>()
    private val notebookCreateGuard = IdempotentActionGuard()
    private val notebookUpdateGuard = KeyedActionGuard<Long>()
    private val notebookDeleteGuard = KeyedActionGuard<Long>()
    private val voiceMemoRecordGuard = IdempotentActionGuard()
    private val voiceMemoAttachGuard = KeyedActionGuard<String>()
    private val sketchAttachGuard = KeyedActionGuard<String>()
    private val photoAttachGuard = KeyedActionGuard<String>()
    private val attachmentDeleteGuard = KeyedActionGuard<Long>()
    private val syncActionGuard = IdempotentActionGuard()
    private val voiceRecordingActive = AtomicBoolean(false)

    private val attachmentRefLock = Any()
    private val observedAttachmentsByNote = HashMap<Long, Map<String, Int>>()
    private val manualAttachmentUsageCounts = HashMap<String, Int>()
    private val trackedLocalAttachmentCounts = HashMap<String, Int>()

    private val jobStateLock = Any()
    private val displayPublishLock = Any()
    private val graphPublishLock = Any()
    private val backlinksPublishLock = Any()
    private val searchGeneration = AtomicLong(0L)
    private val displayFilterGeneration = AtomicLong(0L)
    private val graphGeneration = AtomicLong(0L)
    private val backlinksGeneration = AtomicLong(0L)
    private val arcaStatusGeneration = AtomicLong(0L)
    private val syncStateGeneration = AtomicLong(0L)

    private var searchJob: Job? = null
    private var displayFilterJob: Job? = null
    private var graphJob: Job? = null
    private var backlinksJob: Job? = null
    private var arcaStatusJob: Job? = null
    private var syncStateJob: Job? = null

    init {
        viewModelScope.launch {
            runSafely {
                repository.ensureDefaultNotebook()
                repository.purgeOldTrash(TRASH_RETENTION_DAYS)
            }
        }
        observeRepository()
        observeDisplayedNotes()
        observeGraphAndBacklinks()
        refreshSyncState()
        refreshArcaStatus()
    }

    fun setGraphFocusNoteId(noteId: Long?) {
        val normalized = noteId?.takeIf { it > 0L }
        if (_focusedGraphNoteId.value != normalized) {
            _focusedGraphNoteId.value = normalized
        }
    }

    fun setUseMasonryGrid(enabled: Boolean) {
        if (_useMasonryGrid.value == enabled) return
        prefs.edit { putBoolean(KEY_USE_MASONRY_GRID, enabled) }
        _useMasonryGrid.value = enabled
    }

    fun acknowledgeVoiceRecordingLegalConsent() {
        repository.setVoiceRecordingLegalConsentAcknowledged(true)
        _uiState.update { current ->
            if (current.voiceRecordingLegalConsentAcknowledged) {
                current
            } else {
                current.copy(voiceRecordingLegalConsentAcknowledged = true)
            }
        }
    }

    fun setOpenAttachmentsOnlyInArca(enabled: Boolean) {
        repository.setOpenAttachmentsOnlyInArca(enabled)
        _uiState.update { current ->
            if (current.openAttachmentsOnlyInArca == enabled) {
                current
            } else {
                current.copy(openAttachmentsOnlyInArca = enabled)
            }
        }
    }

    fun refreshArcaStatus() {
        val generation = arcaStatusGeneration.incrementAndGet()
        synchronized(jobStateLock) {
            arcaStatusJob?.cancel()
            arcaStatusJob = null
        }
        val job = viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    ArcaSafeOpener.inspectArca(appContext)
                }.getOrDefault(ArcaInstallStatus.NotInstalled)
            }
            ensureActive()
            if (arcaStatusGeneration.get() != generation) return@launch
            _uiState.update { current ->
                if (arcaStatusGeneration.get() != generation || current.arcaStatus == status) {
                    current
                } else {
                    current.copy(arcaStatus = status)
                }
            }
        }
        synchronized(jobStateLock) {
            if (arcaStatusGeneration.get() == generation) {
                arcaStatusJob?.cancel()
                arcaStatusJob = job
            } else {
                job.cancel()
            }
        }
    }

    fun setLinkColorMode(mode: NoteLinkColorMode) {
        linkColorStore.setMode(mode)
    }

    fun setEdgeStyle(edgeKey: String, colorArgb: Int, relationLabel: String) {
        linkColorStore.setEdgeStyle(edgeKey, colorArgb, relationLabel)
    }

    fun resetEdgeStyle(edgeKeys: List<String>) {
        if (edgeKeys.isNotEmpty()) {
            linkColorStore.resetEdgeStyle(*edgeKeys.toTypedArray())
        }
    }

    fun setTagLinkColor(tag: String, colorArgb: Int) {
        linkColorStore.setTagColor(tag, colorArgb)
    }

    fun resetTagLinkColor(tag: String) {
        linkColorStore.resetTagColor(tag)
    }

    fun ensureDefaultLinkTagColors(tags: Collection<String>) {
        linkColorStore.ensureDefaultTagColors(tags)
    }

    fun selectTab(tab: PharosNotesTab) {
        _uiState.update { current ->
            if (current.activeTab == tab) {
                current
            } else {
                current.copy(activeTab = tab, selectedNoteIds = emptySet())
            }
        }
    }

    fun selectFilterMode(mode: NoteFilterMode) {
        _uiState.update { current ->
            if (current.filterMode == mode) {
                current
            } else {
                current.copy(filterMode = mode, selectedNoteIds = emptySet())
            }
        }
    }

    fun selectSortOrder(order: NoteSortOrder) {
        _uiState.update { current ->
            if (current.sortOrder == order) current else current.copy(sortOrder = order)
        }
    }

    fun selectNotebook(notebookId: Long?) {
        _uiState.update { current ->
            if (current.selectedNotebookId == notebookId) {
                current
            } else {
                current.copy(selectedNotebookId = notebookId, selectedNoteIds = emptySet())
            }
        }
    }

    fun selectTag(tag: String?) {
        val normalized = normalizeTag(tag)
        _uiState.update { current ->
            if (current.selectedTag == normalized) {
                current
            } else {
                current.copy(selectedTag = normalized, selectedNoteIds = emptySet())
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        val generation = searchGeneration.incrementAndGet()
        cancelSearchJob()
        _uiState.update { current ->
            if (query.isBlank()) {
                current.copy(searchQuery = query, searchResults = emptyList())
            } else {
                current.copy(searchQuery = query)
            }
        }
        if (query.isBlank()) {
            return
        }
        launchTrackedSearch(
            query = query,
            debounceMs = SEARCH_DEBOUNCE_MS,
            preallocatedGeneration = generation,
        )
    }

    /**
     * Opens a new draft session with a single immutable [editorSessionKey] (`draftUid`)
     * and `persistedNoteId = 0L`. Subsequent saves update `persistedNoteId` without
     * changing `editorSessionKey`.
     */
    fun openNewNoteDraft(
        notebookId: Long = 0L,
        title: String = "",
        contentMarkdown: String = "",
        tags: List<String> = emptyList(),
    ): String {
        val draftUid = generateDraftUid()
        val draft = NoteItem(
            id = 0L,
            uid = draftUid,
            notebookId = notebookId,
            title = title,
            contentMarkdown = contentMarkdown,
            tags = tags,
        )
        val previousPersistedId = synchronized(sessionLock) {
            val prev = activeEditorSessionKey?.let { sessionKeyToPersistedId[it] } ?: 0L
            activeEditorSessionKey = draftUid
            prev
        }
        if (previousPersistedId > 0L) {
            clearUnlockedSession(previousPersistedId)
        }
        _uiState.update { current ->
            current.copy(
                editorSessionKey = draftUid,
                persistedNoteId = 0L,
                activeDraft = draft,
                currentNote = draft,
            )
        }
        return draftUid
    }

    /**
     * Opens an editor session for an existing or externally constructed [note],
     * keeping its `editorSessionKey` stable across subsequent saves.
     */
    fun openEditorSession(note: NoteItem): String {
        val sessionKey = note.uid.trim().ifBlank { generateDraftUid() }
        val sanitizedNote = if (note.isLocked || note.hasEncryptedPayload) {
            note.copy(uid = sessionKey, contentMarkdown = "", tags = emptyList())
        } else {
            note.copy(uid = sessionKey)
        }
        val previousPersistedId = synchronized(sessionLock) {
            val prev = activeEditorSessionKey?.let { sessionKeyToPersistedId[it] } ?: 0L
            activeEditorSessionKey = sessionKey
            if (note.id > 0L) {
                sessionKeyToPersistedId[sessionKey] = note.id
            }
            prev
        }
        if (previousPersistedId > 0L && previousPersistedId != note.id) {
            clearUnlockedSession(previousPersistedId)
        }
        _uiState.update { current ->
            current.copy(
                editorSessionKey = sessionKey,
                persistedNoteId = note.id.coerceAtLeast(0L),
                activeDraft = sanitizedNote,
                currentNote = sanitizedNote,
            )
        }
        return sessionKey
    }

    /**
     * Closes the current editor session and wipes any cached unlocked passphrase.
     */
    fun closeEditorSession(noteId: Long = _uiState.value.persistedNoteId) {
        if (noteId > 0L) {
            clearUnlockedSession(noteId)
        }
        synchronized(sessionLock) {
            val activeKey = activeEditorSessionKey
            if (activeKey != null) {
                sessionKeyToPersistedId.remove(activeKey)
            }
            activeEditorSessionKey = null
        }
        _uiState.update { current ->
            current.copy(
                editorSessionKey = null,
                persistedNoteId = 0L,
                activeDraft = null,
                currentNote = null,
            )
        }
    }

    fun saveNote(
        note: NoteItem,
        plaintext: String,
        createRevision: Boolean = true,
    ) {
        val now = System.currentTimeMillis()
        val prepared = synchronized(sessionLock) {
            val resolvedSessionKey = resolveEditorSessionKeyLocked(note)
            val resolvedId = resolvePersistedIdLocked(note, resolvedSessionKey)
            val noteIsLockedOrEncrypted = note.isLocked || note.hasEncryptedPayload
            val isLockingNow = resolvedId > 0L && resolvedId in lockingNoteIds
            val capturedEpoch = if (resolvedId > 0L) (lockEpochs[resolvedId] ?: 0L) else 0L
            // Snapshot unlocked key synchronously so an immediate Back/closeEditor() wipe
            // does not drop an in-flight encrypted auto-save.
            val sessionPassphraseSnapshot = if (resolvedId > 0L && !isLockingNow) {
                unlockedSessionPassphrases[resolvedId]?.copyOf()
            } else {
                null
            }
            val fingerprint = SaveFingerprint(
                sessionKey = resolvedSessionKey,
                noteId = resolvedId,
                notebookId = note.notebookId,
                title = note.title,
                plaintext = plaintext,
                tags = if (noteIsLockedOrEncrypted) emptyList() else note.tags,
                colorArgb = note.colorArgb,
                isPinned = note.isPinned,
                isArchived = note.isArchived,
                isTrashed = note.isTrashed,
                isLocked = noteIsLockedOrEncrypted,
            )
            if (inFlightSaveFingerprints[resolvedSessionKey] == fingerprint) {
                sessionPassphraseSnapshot?.let(LockedNoteCrypto::wipeChars)
                return@synchronized null
            }
            inFlightSaveFingerprints[resolvedSessionKey] = fingerprint
            inFlightSaveCount += 1
            activeEditorSessionKey = resolvedSessionKey
            if (resolvedId > 0L) {
                sessionKeyToPersistedId[resolvedSessionKey] = resolvedId
            }
            PreparedSave(
                sessionKey = resolvedSessionKey,
                initialResolvedId = resolvedId,
                note = note.copy(
                    id = resolvedId,
                    uid = resolvedSessionKey,
                    updatedAtMillis = if (note.updatedAtMillis > 0L) note.updatedAtMillis else now,
                ),
                plaintext = plaintext,
                createRevision = createRevision,
                wasLockedOrEncrypted = noteIsLockedOrEncrypted,
                capturedLockEpoch = capturedEpoch,
                sessionPassphraseSnapshot = sessionPassphraseSnapshot,
                fingerprint = fingerprint,
            )
        } ?: return

        _uiState.update { current ->
            val nextPersistedId = if (prepared.initialResolvedId > 0L) {
                prepared.initialResolvedId
            } else if (current.editorSessionKey == prepared.sessionKey) {
                current.persistedNoteId
            } else {
                0L
            }
            current.copy(
                editorSessionKey = prepared.sessionKey,
                persistedNoteId = nextPersistedId,
                isSaving = true,
            )
        }

        viewModelScope.launch {
            try {
                saveMutex.withLock {
                    executeSerializedSave(prepared)
                }
            } finally {
                prepared.sessionPassphraseSnapshot?.let(LockedNoteCrypto::wipeChars)
                val stillSaving = synchronized(sessionLock) {
                    if (inFlightSaveFingerprints[prepared.sessionKey] == prepared.fingerprint) {
                        inFlightSaveFingerprints.remove(prepared.sessionKey)
                    }
                    inFlightSaveCount = (inFlightSaveCount - 1).coerceAtLeast(0)
                    inFlightSaveCount > 0
                }
                _uiState.update { current ->
                    if (current.isSaving == stillSaving) current else current.copy(isSaving = stillSaving)
                }
            }
        }
    }

    fun toggleChecklistLine(note: NoteItem, lineIndex: Int) {
        val previewUpdated = computeToggledChecklistMarkdown(note, lineIndex) ?: return
        if (note.id <= 0L) {
            saveNote(note = note, plaintext = previewUpdated, createRevision = false)
            return
        }
        val noteId = note.id
        val guardKey = "$noteId:$lineIndex"
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            checklistToggleGuard.runOrSkip(guardKey) {
                runSafely {
                    var persistedNote: NoteItem? = null
                    saveMutex.withLock {
                        val isLockingNow = synchronized(sessionLock) {
                            noteId in lockingNoteIds
                        }
                        if (isLockingNow) return@withLock
                        val latest = repository.getNoteById(noteId) ?: return@withLock
                        val updatedMarkdown = computeToggledChecklistMarkdown(latest, lineIndex)
                            ?: return@withLock
                        val updatedNote = latest.copy(
                            contentMarkdown = updatedMarkdown,
                            isLocked = false,
                            hasEncryptedPayload = false,
                        )
                        val savedId = repository.saveNote(
                            note = updatedNote,
                            createRevisionSnapshot = false,
                        )
                        persistedNote = updatedNote.copy(id = savedId)
                    }
                    val saved = persistedNote ?: return@runSafely
                    updateActiveNoteIfMatching(saved.id) { saved }
                    refreshSearchIfActive()
                    NotesWidgetUpdater.requestRefresh(appContext)
                }
            }
        }
    }

    fun setNoteReminder(noteId: Long, triggerAtMillis: Long?) {
        if (noteId <= 0L) return
        val normalizedTrigger = triggerAtMillis?.takeIf { it > System.currentTimeMillis() }
        if (triggerAtMillis != null && normalizedTrigger == null) {
            showSnackbar(
                ru = "Выберите время в будущем",
                en = "Choose a time in the future",
            )
            return
        }
        viewModelScope.launch {
            runSafely {
                val note = repository.getNoteById(noteId) ?: return@runSafely
                if (note.isTrashed) return@runSafely
                repository.updateReminder(noteId, normalizedTrigger)
                if (normalizedTrigger != null) {
                    val isLockedNote = note.isLocked || note.hasEncryptedPayload
                    val scheduled = NoteReminderScheduler.scheduleReminder(
                        context = appContext,
                        noteId = noteId,
                        title = if (isLockedNote) "" else note.title,
                        triggerAtMillis = normalizedTrigger,
                        isLocked = isLockedNote,
                    )
                    if (scheduled) {
                        updateActiveNoteIfMatching(noteId) { it.copy(reminderAtMillis = normalizedTrigger) }
                        NotesWidgetUpdater.requestRefresh(appContext)
                        showSnackbar(ru = "Напоминание установлено", en = "Reminder set")
                    } else {
                        repository.updateReminder(noteId, null)
                        updateActiveNoteIfMatching(noteId) { it.copy(reminderAtMillis = null) }
                        NotesWidgetUpdater.requestRefresh(appContext)
                        showSnackbar(
                            ru = "Не удалось установить напоминание",
                            en = "Could not set reminder",
                        )
                    }
                } else {
                    NoteReminderScheduler.cancelReminder(appContext, noteId)
                    updateActiveNoteIfMatching(noteId) { it.copy(reminderAtMillis = null) }
                    NotesWidgetUpdater.requestRefresh(appContext)
                    showSnackbar(ru = "Напоминание убрано", en = "Reminder cleared")
                }
            }
        }
    }

    fun reorderNotesManually(orderedNoteIds: List<Long>) {
        if (orderedNoteIds.isEmpty()) return
        viewModelScope.launch {
            runSafely {
                repository.updateManualSortOrders(orderedNoteIds)
                NotesWidgetUpdater.requestRefresh(appContext)
            }
        }
    }

    fun updateNoteAppearance(
        noteId: Long,
        paperStyle: NotePaperStyle,
        fontStyle: NoteFontStyle,
        badgeKey: String,
    ) {
        if (noteId <= 0L) return
        viewModelScope.launch {
            runSafely {
                repository.updateNoteAppearance(
                    noteId = noteId,
                    paperStyle = paperStyle,
                    fontStyle = fontStyle,
                    badgeKey = badgeKey,
                )
                updateActiveNoteIfMatching(noteId) {
                    it.copy(
                        paperStyle = paperStyle,
                        fontStyle = fontStyle,
                        badgeKey = badgeKey,
                    )
                }
                NotesWidgetUpdater.requestRefresh(appContext)
            }
        }
    }

    /**
     * Toggles the pinned state against the authoritative stored value so callers that pass
     * either the previous or optimistically-updated [NoteItem] never double-invert.
     */
    fun togglePin(note: NoteItem) {
        if (note.id <= 0L) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            pinActionGuard.runOrSkip(note.id) {
                runSafely {
                    val current = repository.getNoteById(note.id) ?: return@runSafely
                    val nextPinned = !current.isPinned
                    repository.setPinned(note.id, nextPinned)
                    updateActiveNoteIfMatching(note.id) { it.copy(isPinned = nextPinned) }
                    refreshSearchIfActive()
                    NotesWidgetUpdater.requestRefresh(appContext)
                }
            }
        }
    }

    fun setNotePinned(noteId: Long, pinned: Boolean) {
        if (noteId <= 0L) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            pinActionGuard.runOrSkip(noteId) {
                runSafely {
                    repository.setPinned(noteId, pinned)
                    updateActiveNoteIfMatching(noteId) { it.copy(isPinned = pinned) }
                    refreshSearchIfActive()
                    NotesWidgetUpdater.requestRefresh(appContext)
                }
            }
        }
    }

    fun archiveNote(noteId: Long) {
        if (noteId <= 0L) return
        viewModelScope.launch {
            runSafely {
                repository.setArchived(noteId, archived = true)
                removeFromSelection(noteId)
                updateActiveNoteIfMatching(noteId) { it.copy(isArchived = true) }
                refreshSearchIfActive()
                NotesWidgetUpdater.requestRefresh(appContext)
                showSnackbar(ru = "Заметка в архиве", en = "Note archived")
            }
        }
    }

    fun unarchiveNote(noteId: Long) {
        if (noteId <= 0L) return
        viewModelScope.launch {
            runSafely {
                repository.setArchived(noteId, archived = false)
                removeFromSelection(noteId)
                updateActiveNoteIfMatching(noteId) { it.copy(isArchived = false) }
                refreshSearchIfActive()
                NotesWidgetUpdater.requestRefresh(appContext)
                showSnackbar(ru = "Заметка возвращена из архива", en = "Note unarchived")
            }
        }
    }

    fun trashNote(noteId: Long) {
        if (noteId <= 0L) return
        bumpLockEpochAndClearSession(noteId)
        viewModelScope.launch {
            runSafely {
                NoteReminderScheduler.cancelReminder(appContext, noteId)
                saveMutex.withLock {
                    repository.updateReminder(noteId, null)
                    repository.moveToTrash(noteId)
                }
                removeFromSelection(noteId)
                updateActiveNoteIfMatching(noteId) { it.copy(isTrashed = true, reminderAtMillis = null) }
                refreshSearchIfActive()
                NotesWidgetUpdater.requestRefresh(appContext)
                showSnackbar(ru = "Заметка перемещена в корзину", en = "Note moved to trash")
            }
        }
    }

    fun restoreNote(noteId: Long) {
        if (noteId <= 0L) return
        viewModelScope.launch {
            runSafely {
                repository.restoreFromTrash(noteId)
                removeFromSelection(noteId)
                updateActiveNoteIfMatching(noteId) { it.copy(isTrashed = false, trashedAtMillis = null) }
                refreshSearchIfActive()
                NotesWidgetUpdater.requestRefresh(appContext)
                showSnackbar(ru = "Заметка восстановлена", en = "Note restored")
            }
        }
    }

    fun deleteNotePermanently(noteId: Long) {
        if (noteId <= 0L) return
        bumpLockEpochAndClearSession(noteId)
        viewModelScope.launch {
            runSafely {
                NoteReminderScheduler.cancelReminder(appContext, noteId)
                saveMutex.withLock {
                    repository.deletePermanently(noteId)
                }
                removeFromSelection(noteId)
                synchronized(attachmentRefLock) {
                    observedAttachmentsByNote.remove(noteId)
                    publishAttachmentRefCountsLocked()
                }
                refreshSearchIfActive()
                NotesWidgetUpdater.requestRefresh(appContext)
                showSnackbar(ru = "Заметка удалена навсегда", en = "Note permanently deleted")
            }
        }
    }

    fun emptyTrash() {
        val trashedIds = _uiState.value.trashedNotes.map { it.id }
        trashedIds.forEach(::bumpLockEpochAndClearSession)
        viewModelScope.launch {
            runSafely {
                trashedIds.forEach { id -> NoteReminderScheduler.cancelReminder(appContext, id) }
                val removedCount = saveMutex.withLock {
                    repository.emptyTrash()
                }
                synchronized(attachmentRefLock) {
                    trashedIds.forEach(observedAttachmentsByNote::remove)
                    publishAttachmentRefCountsLocked()
                }
                clearSelection()
                NotesWidgetUpdater.requestRefresh(appContext)
                if (removedCount > 0) {
                    showSnackbar(
                        ru = "Корзина очищена ($removedCount)",
                        en = "Trash emptied ($removedCount)",
                    )
                }
            }
        }
    }

    fun lockNote(noteId: Long, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        LockedNoteCrypto.wipeChars(passphrase)
        if (noteId <= 0L) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
            return
        }
        if (passphraseCopy.size < LockedNoteCrypto.MIN_PASSPHRASE_LENGTH) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
            showSnackbar(
                ru = "Пароль должен содержать минимум ${LockedNoteCrypto.MIN_PASSPHRASE_LENGTH} символа",
                en = "Passphrase must be at least ${LockedNoteCrypto.MIN_PASSPHRASE_LENGTH} characters",
            )
            return
        }
        var acquired = false
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            lockActionGuard.runOrSkip(noteId) {
                acquired = true
                synchronized(sessionLock) {
                    lockingNoteIds.add(noteId)
                    bumpLockEpochLocked(noteId)
                }
                clearUnlockedSession(noteId)
                try {
                    val result = saveMutex.withLock {
                        runCatchingCancellable {
                            repository.lockNote(noteId, passphraseCopy)
                        }.getOrElse { error -> Result.failure(error) }
                    }
                    result.onSuccess {
                        val lockedNote = runCatchingCancellable { repository.getNoteById(noteId) }.getOrNull()
                        val futureReminder = lockedNote?.reminderAtMillis?.takeIf { it > System.currentTimeMillis() }
                        if (futureReminder != null) {
                            NoteReminderScheduler.scheduleReminder(
                                context = appContext,
                                noteId = noteId,
                                title = "",
                                triggerAtMillis = futureReminder,
                                isLocked = true,
                            )
                        }
                        updateActiveNoteIfMatching(noteId) {
                            it.copy(
                                contentMarkdown = "",
                                tags = emptyList(),
                                isLocked = true,
                                hasEncryptedPayload = true,
                            )
                        }
                        refreshSearchIfActive()
                        NotesWidgetUpdater.requestRefresh(appContext)
                        showSnackbar(ru = "Заметка защищена паролем", en = "Note locked")
                    }.onFailure { error ->
                        showCryptoErrorSnackbar(error)
                    }
                } finally {
                    LockedNoteCrypto.wipeChars(passphraseCopy)
                    synchronized(sessionLock) {
                        lockingNoteIds.remove(noteId)
                    }
                }
            }
        }
        if (!acquired) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
        }
    }

    suspend fun unlockNoteContent(noteId: Long, passphrase: CharArray): Result<String> {
        val decryptCopy = passphrase.copyOf()
        val sessionCandidate = passphrase.copyOf()
        LockedNoteCrypto.wipeChars(passphrase)
        return try {
            val guarded = lockActionGuard.runOrSkip(noteId) {
                saveMutex.withLock {
                    runCatchingCancellable {
                        repository.unlockNoteContent(noteId, decryptCopy)
                    }.getOrElse { error -> Result.failure(error) }
                }
            }
            if (guarded == null) {
                LockedNoteCrypto.wipeChars(sessionCandidate)
                return Result.failure(IllegalStateException("Lock operation already in progress"))
            }
            if (guarded.isSuccess) {
                storeSessionPassphrase(noteId, sessionCandidate)
            } else {
                LockedNoteCrypto.wipeChars(sessionCandidate)
            }
            guarded
        } catch (t: Throwable) {
            LockedNoteCrypto.wipeChars(sessionCandidate)
            throw t
        } finally {
            LockedNoteCrypto.wipeChars(decryptCopy)
        }
    }

    fun removeLock(
        noteId: Long,
        passphrase: CharArray,
        onResult: (Result<String>) -> Unit,
    ) {
        val passphraseCopy = passphrase.copyOf()
        LockedNoteCrypto.wipeChars(passphrase)
        if (noteId <= 0L) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
            onResult(Result.failure(IllegalArgumentException("Invalid note id: $noteId")))
            return
        }
        var acquired = false
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            lockActionGuard.runOrSkip(noteId) {
                acquired = true
                synchronized(sessionLock) {
                    lockingNoteIds.add(noteId)
                }
                try {
                    val result = saveMutex.withLock {
                        runCatchingCancellable {
                            repository.removeLock(noteId, passphraseCopy)
                        }.getOrElse { error -> Result.failure(error) }
                    }
                    result.onSuccess { decryptedPlaintext ->
                        bumpLockEpochAndClearSession(noteId)
                        updateActiveNoteIfMatching(noteId) {
                            it.copy(
                                contentMarkdown = decryptedPlaintext,
                                isLocked = false,
                                hasEncryptedPayload = false,
                            )
                        }
                        refreshSearchIfActive()
                        NotesWidgetUpdater.requestRefresh(appContext)
                        showSnackbar(ru = "Блокировка снята", en = "Lock removed")
                    }.onFailure { error ->
                        showCryptoErrorSnackbar(error)
                    }
                    onResult(result)
                } finally {
                    LockedNoteCrypto.wipeChars(passphraseCopy)
                    synchronized(sessionLock) {
                        lockingNoteIds.remove(noteId)
                    }
                }
            }
        }
        if (!acquired) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
        }
    }

    fun clearUnlockedSession(noteId: Long) {
        val removed = synchronized(sessionLock) {
            val prev = unlockedSessionPassphrases.remove(noteId)
            _hasUnlockedLockedNote.value = unlockedSessionPassphrases.isNotEmpty()
            prev
        }
        removed?.let(LockedNoteCrypto::wipeChars)
    }

    fun clearAllUnlockedSessions() {
        val toWipe = synchronized(sessionLock) {
            val snapshot = unlockedSessionPassphrases.values.toList()
            unlockedSessionPassphrases.clear()
            _hasUnlockedLockedNote.value = false
            snapshot
        }
        toWipe.forEach(LockedNoteCrypto::wipeChars)
    }

    fun createNotebook(name: String, colorArgb: Int = DEFAULT_NOTEBOOK_COLOR_ARGB) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            showSnackbar(ru = "Введите название блокнота", en = "Enter a notebook name")
            return
        }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notebookCreateGuard.runOrSkip {
                runSafely {
                    repository.createNotebook(name = trimmed, colorArgb = colorArgb)
                    showSnackbar(ru = "Блокнот создан", en = "Notebook created")
                }
            }
        }
    }

    fun updateNotebook(id: Long, name: String, colorArgb: Int) {
        if (id <= 0L) return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            showSnackbar(ru = "Введите название блокнота", en = "Enter a notebook name")
            return
        }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notebookUpdateGuard.runOrSkip(id) {
                runSafely {
                    repository.updateNotebook(id = id, name = trimmed, colorArgb = colorArgb)
                    showSnackbar(ru = "Блокнот обновлён", en = "Notebook updated")
                }
            }
        }
    }

    fun deleteNotebook(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notebookDeleteGuard.runOrSkip(id) {
                runSafely {
                    val deleted = repository.deleteNotebook(id)
                    if (deleted) {
                        _uiState.update { current ->
                            if (current.selectedNotebookId == id) {
                                current.copy(selectedNotebookId = null)
                            } else {
                                current
                            }
                        }
                        showSnackbar(ru = "Блокнот удалён", en = "Notebook deleted")
                    } else {
                        showSnackbar(
                            ru = "Нельзя удалить основной блокнот",
                            en = "Default notebook cannot be deleted",
                        )
                    }
                }
            }
        }
    }

    fun toggleSelection(noteId: Long) {
        if (noteId <= 0L) return
        _uiState.update { current ->
            val next = if (noteId in current.selectedNoteIds) {
                current.selectedNoteIds - noteId
            } else {
                current.selectedNoteIds + noteId
            }
            current.copy(selectedNoteIds = next)
        }
    }

    fun clearSelection() {
        _uiState.update { current ->
            if (current.selectedNoteIds.isEmpty()) current else current.copy(selectedNoteIds = emptySet())
        }
    }

    fun bulkTrashSelected() {
        val ids = _uiState.value.selectedNoteIds.toList()
        if (ids.isEmpty()) return
        clearSelection()
        ids.forEach(::bumpLockEpochAndClearSession)
        viewModelScope.launch {
            runSafely {
                saveMutex.withLock {
                    for (id in ids) {
                        NoteReminderScheduler.cancelReminder(appContext, id)
                        repository.updateReminder(id, null)
                        repository.moveToTrash(id)
                    }
                }
                refreshSearchIfActive()
                NotesWidgetUpdater.requestRefresh(appContext)
                showSnackbar(
                    ru = "Перемещено в корзину: ${ids.size}",
                    en = "Moved to trash: ${ids.size}",
                )
            }
        }
    }

    fun observeRevisions(noteId: Long): Flow<List<NoteRevision>> =
        repository.observeRevisions(noteId)

    fun observeAttachments(noteId: Long): Flow<List<NoteAttachment>> =
        repository.observeAttachments(noteId).onEach { attachments ->
            val counts = HashMap<String, Int>()
            for (attachment in attachments) {
                val normalized = normalizeAttachmentPath(attachment.relativePath)
                if (normalized.isNotEmpty()) {
                    counts[normalized] = (counts[normalized] ?: 0) + 1
                }
            }
            synchronized(attachmentRefLock) {
                observedAttachmentsByNote[noteId] = counts
                publishAttachmentRefCountsLocked()
            }
        }

    fun tryBeginVoiceMemoRecording(): Boolean {
        if (!voiceRecordingActive.compareAndSet(false, true)) {
            return false
        }
        val accepted = voiceMemoRecordGuard.runOrSkip {
            _uiState.update { current ->
                if (current.isRecordingVoiceMemo) current else current.copy(isRecordingVoiceMemo = true)
            }
            true
        } ?: false
        if (!accepted) {
            voiceRecordingActive.set(false)
        }
        return accepted
    }

    fun tryStopVoiceMemoRecording(): Boolean {
        if (!voiceRecordingActive.compareAndSet(true, false)) {
            return false
        }
        val accepted = voiceMemoRecordGuard.runOrSkip {
            _uiState.update { current ->
                if (!current.isRecordingVoiceMemo) current else current.copy(isRecordingVoiceMemo = false)
            }
            true
        } ?: false
        if (!accepted) {
            _uiState.update { current ->
                if (!current.isRecordingVoiceMemo) current else current.copy(isRecordingVoiceMemo = false)
            }
        }
        return accepted
    }

    fun registerAttachmentUsage(relativePath: String) {
        val normalized = normalizeAttachmentPath(relativePath)
        if (normalized.isEmpty()) return
        synchronized(attachmentRefLock) {
            manualAttachmentUsageCounts[normalized] = (manualAttachmentUsageCounts[normalized] ?: 0) + 1
            publishAttachmentRefCountsLocked()
        }
    }

    fun releaseAttachmentUsage(relativePath: String) {
        val normalized = normalizeAttachmentPath(relativePath)
        if (normalized.isEmpty()) return
        synchronized(attachmentRefLock) {
            val current = manualAttachmentUsageCounts[normalized] ?: return
            if (current <= 1) {
                manualAttachmentUsageCounts.remove(normalized)
            } else {
                manualAttachmentUsageCounts[normalized] = current - 1
            }
            publishAttachmentRefCountsLocked()
        }
    }

    fun getAttachmentRefCount(relativePath: String): Int {
        val normalized = normalizeAttachmentPath(relativePath)
        if (normalized.isEmpty()) return 0
        return synchronized(attachmentRefLock) {
            computeAttachmentRefCountLocked(normalized)
        }
    }

    fun attachPhotoFromUri(noteId: Long, uri: Uri) {
        if (noteId <= 0L) return
        val guardKey = "$noteId:$uri"
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            photoAttachGuard.runOrSkip(guardKey) {
                val result = NoteAttachmentHelper.copyPhotoStrippingExif(appContext, uri)
                result.onSuccess { saved ->
                    val saveAttachmentResult = runCatchingCancellable {
                        repository.addAttachment(
                            noteId = noteId,
                            kind = AttachmentKind.IMAGE,
                            relativePath = saved.relativePath,
                            mimeType = saved.mimeType,
                            sizeBytes = saved.sizeBytes,
                        )
                    }
                    saveAttachmentResult.onSuccess {
                        incrementLocalTrackedAttachment(saved.relativePath)
                        showSnackbar(ru = "Фото добавлено", en = "Photo added")
                    }.onFailure {
                        NoteAttachmentHelper.deleteAttachmentFile(appContext, saved.relativePath)
                        showSnackbar(ru = "Не удалось добавить фото", en = "Could not add photo")
                    }
                }.onFailure {
                    showSnackbar(ru = "Не удалось добавить фото", en = "Could not add photo")
                }
            }
        }
    }

    fun addSketchAttachment(noteId: Long, relativePath: String, sizeBytes: Long) {
        if (noteId <= 0L) return
        val normalizedPath = normalizeAttachmentPath(relativePath)
        if (normalizedPath.isEmpty()) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            sketchAttachGuard.runOrSkip(normalizedPath) {
                registerAttachmentUsage(normalizedPath)
                try {
                    runCatchingCancellable {
                        repository.addAttachment(
                            noteId = noteId,
                            kind = AttachmentKind.SKETCH,
                            relativePath = normalizedPath,
                            mimeType = "image/png",
                            sizeBytes = sizeBytes,
                        )
                    }.onSuccess {
                        incrementLocalTrackedAttachment(normalizedPath)
                        showSnackbar(ru = "Набросок сохранён", en = "Sketch saved")
                    }.onFailure {
                        showSnackbar(ru = "Операция не выполнена", en = "Action failed")
                    }
                } finally {
                    releaseAttachmentUsage(normalizedPath)
                }
            }
        }
    }

    fun addVoiceMemoAttachment(
        noteId: Long,
        relativePath: String,
        sizeBytes: Long,
        durationMillis: Long,
    ) {
        if (noteId <= 0L) return
        val normalizedPath = normalizeAttachmentPath(relativePath)
        if (normalizedPath.isEmpty()) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            voiceMemoAttachGuard.runOrSkip(normalizedPath) {
                registerAttachmentUsage(normalizedPath)
                try {
                    runCatchingCancellable {
                        repository.addAttachment(
                            noteId = noteId,
                            kind = AttachmentKind.VOICE,
                            relativePath = normalizedPath,
                            mimeType = "audio/mp4",
                            sizeBytes = sizeBytes,
                            durationMillis = durationMillis,
                        )
                    }.onSuccess {
                        incrementLocalTrackedAttachment(normalizedPath)
                        showSnackbar(ru = "Голосовая заметка добавлена", en = "Voice memo added")
                    }.onFailure {
                        showSnackbar(ru = "Операция не выполнена", en = "Action failed")
                    }
                } finally {
                    releaseAttachmentUsage(normalizedPath)
                }
            }
        }
    }

    fun deleteAttachment(attachment: NoteAttachment) {
        if (attachment.id <= 0L) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            attachmentDeleteGuard.runOrSkip(attachment.id) {
                runSafely {
                    val normalizedPath = normalizeAttachmentPath(attachment.relativePath)
                    if (isAttachmentStillReferenced(attachment, normalizedPath)) {
                        showSnackbar(
                            ru = "Вложение используется другой заметкой или версией",
                            en = "Attachment is still referenced by another note or revision",
                        )
                        return@runSafely
                    }
                    repository.deleteAttachment(attachment.id)
                    decrementLocalTrackedAttachment(normalizedPath)
                    showSnackbar(ru = "Вложение удалено", en = "Attachment removed")
                }
            }
        }
    }

    fun exportAllNotesZipToUri(uri: Uri) {
        val snapshot = _uiState.value.allNonTrashedNotes
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val zipResult = NoteExportEngine.exportZipWithStats(snapshot)
                    writeBytesToUri(uri, zipResult.bytes)
                    zipResult.exportedCount
                }
            }
            result.onSuccess { count ->
                showSnackbar(
                    ru = "Экспортировано заметок в ZIP: $count",
                    en = "Exported $count notes to ZIP",
                )
            }.onFailure {
                showSnackbar(
                    ru = "Не удалось экспортировать заметки в ZIP",
                    en = "Failed to export notes to ZIP",
                )
            }
        }
    }

    fun exportNoteToUri(
        uri: Uri,
        note: NoteItem,
        plaintext: String,
        format: NoteExportFormat,
    ) {
        val exportNote = note.copy(contentMarkdown = plaintext)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    when (format) {
                        NoteExportFormat.MARKDOWN ->
                            SafFileHelper.writeBytesAfterPrepare(appContext.contentResolver, uri) {
                                NoteExportEngine.exportMarkdown(exportNote, decryptedContent = plaintext).toByteArray(Charsets.UTF_8)
                            }
                        NoteExportFormat.PLAIN_TEXT ->
                            SafFileHelper.writeBytesAfterPrepare(appContext.contentResolver, uri) {
                                NoteExportEngine.exportPlainText(exportNote, decryptedContent = plaintext).toByteArray(Charsets.UTF_8)
                            }
                        NoteExportFormat.HTML ->
                            SafFileHelper.writeBytesAfterPrepare(appContext.contentResolver, uri) {
                                NoteExportEngine.exportHtml(exportNote, decryptedContent = plaintext).toByteArray(Charsets.UTF_8)
                            }
                        NoteExportFormat.PDF -> {
                            SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, uri).use { output ->
                                NotePdfExporter.writeNotePdf(exportNote, output, decryptedContent = plaintext).getOrThrow()
                            }
                        }
                    }
                }
            }
            result.onSuccess {
                showSnackbar(
                    ru = "Заметка экспортирована",
                    en = "Note exported",
                )
            }.onFailure {
                showSnackbar(
                    ru = "Не удалось экспортировать заметку",
                    en = "Failed to export note",
                )
            }
        }
    }

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        LockedNoteCrypto.wipeChars(passphrase)
        if (passphraseCopy.size < NotesSyncController.MIN_PASSPHRASE_LENGTH) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
            showSnackbar(
                ru = "Парольная фраза должна содержать не менее ${NotesSyncController.MIN_PASSPHRASE_LENGTH} символов",
                en = "Passphrase must be at least ${NotesSyncController.MIN_PASSPHRASE_LENGTH} characters",
            )
            return
        }
        viewModelScope.launch {
            try {
                val result = runCatchingCancellable {
                    syncController.exportToSaf(uri, passphraseCopy)
                }.getOrElse { error -> Result.failure(error) }
                result.onSuccess { count ->
                    showSnackbar(
                        ru = "Резервная копия сохранена (элементов: $count)",
                        en = "Encrypted backup saved ($count items)",
                    )
                }.onFailure {
                    showSnackbar(
                        ru = "Не удалось сохранить резервную копию",
                        en = "Failed to save encrypted backup",
                    )
                }
            } finally {
                LockedNoteCrypto.wipeChars(passphraseCopy)
            }
        }.invokeOnCompletion {
            LockedNoteCrypto.wipeChars(passphraseCopy)
        }
    }

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        LockedNoteCrypto.wipeChars(passphrase)
        if (passphraseCopy.isEmpty()) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
            showSnackbar(
                ru = "Введите парольную фразу",
                en = "Enter the backup passphrase",
            )
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val result = runCatchingCancellable {
                    syncController.importFromSaf(uri, passphraseCopy)
                }.getOrElse { error -> Result.failure(error) }
                result.onSuccess { count ->
                    linkColorStore.reloadFromPrefs()
                    refreshSearchIfActive()
                    _uiState.update { it.copy(isLoading = false) }
                    showSnackbar(
                        ru = "Восстановлено элементов: $count",
                        en = "Restored $count items",
                    )
                }.onFailure { error ->
                    val message = if (error is DecryptionAuthException) {
                        localized(
                            ru = "Неверная парольная фраза или повреждённый файл",
                            en = "Wrong passphrase or corrupted backup file",
                        )
                    } else {
                        localized(
                            ru = "Не удалось восстановить резервную копию",
                            en = "Failed to restore encrypted backup",
                        )
                    }
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            pendingSnackbarMessage = message,
                        )
                    }
                }
            } finally {
                LockedNoteCrypto.wipeChars(passphraseCopy)
            }
        }.invokeOnCompletion {
            LockedNoteCrypto.wipeChars(passphraseCopy)
        }
    }

    fun refreshSyncState(
        passphraseConfigured: Boolean = false,
        isBusy: Boolean = false,
        inlineError: String? = null,
    ) {
        val generation = syncStateGeneration.incrementAndGet()
        synchronized(jobStateLock) {
            syncStateJob?.cancel()
            syncStateJob = null
        }
        val job = viewModelScope.launch {
            runCatchingCancellable {
                syncController.buildSyncSetupUiState(
                    passphraseConfigured = passphraseConfigured,
                    isBusy = isBusy,
                    inlineError = inlineError,
                )
            }.onSuccess { state ->
                ensureActive()
                if (syncStateGeneration.get() == generation) {
                    _syncSetupState.value = state
                }
            }
        }
        synchronized(jobStateLock) {
            if (syncStateGeneration.get() == generation) {
                syncStateJob?.cancel()
                syncStateJob = job
            } else {
                job.cancel()
            }
        }
    }

    fun saveSafFolder(uri: Uri) {
        syncController.saveSafFolderUri(uri)
        refreshSyncState(passphraseConfigured = _syncSetupState.value.passphraseConfigured)
        showSnackbar(
            ru = "Папка синхронизации выбрана",
            en = "Sync folder selected",
        )
    }

    fun disconnectSync() {
        syncController.saveSafFolderUri(null)
        syncController.saveProvider(null)
        _uiState.update { current ->
            if (current.syncConflicts.isEmpty()) current else current.copy(syncConflicts = emptyList())
        }
        refreshSyncState(passphraseConfigured = false)
        showSnackbar(
            ru = "Синхронизация отключена",
            en = "Sync disconnected",
        )
    }

    fun toggleWifiOnly(enabled: Boolean) {
        syncController.setWifiOnly(enabled)
        refreshSyncState(passphraseConfigured = _syncSetupState.value.passphraseConfigured)
    }

    fun toggleChargingOnly(enabled: Boolean) {
        syncController.setChargingOnly(enabled)
        refreshSyncState(passphraseConfigured = _syncSetupState.value.passphraseConfigured)
    }

    fun syncNowWithSaf(passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        LockedNoteCrypto.wipeChars(passphrase)
        if (passphraseCopy.isEmpty()) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
            showSnackbar(
                ru = "Введите парольную фразу",
                en = "Enter a sync passphrase",
            )
            return
        }
        var acquired = false
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            syncActionGuard.runOrSkip {
                acquired = true
                try {
                    refreshSyncState(passphraseConfigured = true, isBusy = true)
                    val syncOutcome = runCatchingCancellable {
                        syncController.syncWithSafBridge(passphraseCopy)
                    }
                    syncOutcome.onFailure {
                        refreshSyncState(
                            passphraseConfigured = true,
                            isBusy = false,
                            inlineError = localized(
                                ru = "Не удалось выполнить синхронизацию",
                                en = "Sync failed",
                            ),
                        )
                        showSnackbar(
                            ru = "Не удалось выполнить синхронизацию",
                            en = "Sync failed",
                        )
                    }.onSuccess { (result, itemCount) ->
                        when (result) {
                            is SyncResult.Success -> {
                                linkColorStore.reloadFromPrefs()
                                val conflictList = result.conflicts
                                val conflictCount = conflictList.size
                                _uiState.update { current ->
                                    current.copy(syncConflicts = conflictList)
                                }
                                refreshSearchIfActive()
                                refreshSyncState(passphraseConfigured = true, isBusy = false)
                                if (conflictCount > 0) {
                                    showSnackbar(
                                        ru = "Синхронизация завершена (элементов: $itemCount, конфликтов: $conflictCount)",
                                        en = "Sync completed ($itemCount items, $conflictCount conflicts)",
                                    )
                                } else {
                                    showSnackbar(
                                        ru = "Синхронизация завершена (элементов: $itemCount)",
                                        en = "Sync completed ($itemCount items)",
                                    )
                                }
                            }
                            is SyncResult.Skipped -> {
                                refreshSyncState(passphraseConfigured = true, isBusy = false)
                                postInfoMessage(result.reason)
                            }
                            is SyncResult.Failure -> {
                                refreshSyncState(
                                    passphraseConfigured = true,
                                    isBusy = false,
                                    inlineError = result.message,
                                )
                                postInfoMessage(result.message)
                            }
                        }
                    }
                } finally {
                    LockedNoteCrypto.wipeChars(passphraseCopy)
                }
            }
        }
        if (!acquired) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
        }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            runCatchingCancellable {
                syncController.clearAuditLog()
            }.onSuccess {
                showSnackbar(
                    ru = "Журнал сети очищен",
                    en = "Network audit log cleared",
                )
            }.onFailure {
                showSnackbar(
                    ru = "Не удалось очистить журнал сети",
                    en = "Failed to clear network audit log",
                )
            }
        }
    }

    fun showOAuthNotConfiguredMessage() {
        if (syncController.isOfflineFlavor()) {
            showSnackbar(
                ru = "Облачная синхронизация отключена в офлайн-версии. Используйте локальную папку или копию .phvault.",
                en = "Cloud sync is disabled in Offline edition. Use a local folder or .phvault backup.",
            )
        } else {
            showSnackbar(
                ru = "Вход в облако не подключён. Используйте локальную папку или зашифрованную копию .phvault.",
                en = "Cloud sign-in is not connected. Use a local folder or encrypted .phvault backup.",
            )
        }
    }

    fun postInfoMessage(message: String) {
        if (message.isBlank()) return
        _uiState.update { state -> state.copy(pendingSnackbarMessage = message) }
    }

    fun clearSnackbar() {
        _uiState.update { current ->
            if (current.pendingSnackbarMessage == null) {
                current
            } else {
                current.copy(pendingSnackbarMessage = null)
            }
        }
    }

    override fun onCleared() {
        searchGeneration.incrementAndGet()
        displayFilterGeneration.incrementAndGet()
        graphGeneration.incrementAndGet()
        backlinksGeneration.incrementAndGet()
        arcaStatusGeneration.incrementAndGet()
        syncStateGeneration.incrementAndGet()
        synchronized(jobStateLock) {
            searchJob?.cancel()
            searchJob = null
            displayFilterJob?.cancel()
            displayFilterJob = null
            graphJob?.cancel()
            graphJob = null
            backlinksJob?.cancel()
            backlinksJob = null
            arcaStatusJob?.cancel()
            arcaStatusJob = null
            syncStateJob?.cancel()
            syncStateJob = null
        }
        val toWipe = synchronized(sessionLock) {
            val snapshot = unlockedSessionPassphrases.values.toList()
            unlockedSessionPassphrases.clear()
            _hasUnlockedLockedNote.value = false
            sessionKeyToPersistedId.clear()
            inFlightSaveFingerprints.clear()
            lockEpochs.clear()
            lockingNoteIds.clear()
            activeEditorSessionKey = null
            snapshot
        }
        toWipe.forEach(LockedNoteCrypto::wipeChars)
        voiceRecordingActive.set(false)
        super.onCleared()
    }

    private fun observeRepository() {
        val primaryFlow = combine(
            repository.observeNotebooks(),
            repository.observeActiveNotes(),
            repository.observeArchivedNotes(),
        ) { notebooks, activeNotes, archivedNotes ->
            PrimarySnapshot(
                notebooks = notebooks,
                activeNotes = activeNotes,
                archivedNotes = archivedNotes,
            )
        }

        val secondaryFlow = combine(
            repository.observeTrashedNotes(),
            repository.observeLockedNotes(),
            repository.observeAllNonTrashedNotes(),
        ) { trashedNotes, lockedNotes, allNonTrashedNotes ->
            SecondarySnapshot(
                trashedNotes = trashedNotes,
                lockedNotes = lockedNotes,
                allNonTrashedNotes = allNonTrashedNotes,
            )
        }

        viewModelScope.launch {
            combine(primaryFlow, secondaryFlow) { primary, secondary ->
                prepareRepositorySnapshot(primary, secondary)
            }.flowOn(Dispatchers.Default).catch {
                _uiState.update { current ->
                    current.copy(
                        isLoading = false,
                        pendingSnackbarMessage = localized(
                            ru = "Не удалось загрузить заметки",
                            en = "Failed to load notes",
                        ),
                    )
                }
            }.collect { snapshot ->
                val currentSnapshot = _uiState.value
                val precomputeGeneration = if (currentSnapshot.isLoading) {
                    displayFilterGeneration.incrementAndGet()
                } else {
                    -1L
                }
                val precomputedDisplayed = if (currentSnapshot.isLoading) {
                    withContext(Dispatchers.Default) {
                        val reconciledSearch = currentSnapshot.searchResults.mapNotNull { stale ->
                            snapshot.liveSearchableById[stale.id]
                        }
                        computeDisplayedNotesFromInput(
                            DisplayFilterInput(
                                searchQuery = currentSnapshot.searchQuery,
                                filterMode = currentSnapshot.filterMode,
                                sortOrder = currentSnapshot.sortOrder,
                                selectedNotebookId = currentSnapshot.selectedNotebookId?.takeIf {
                                    it in snapshot.validNotebookIds
                                },
                                selectedTag = currentSnapshot.selectedTag?.takeIf {
                                    it in snapshot.allTagsSet
                                },
                                activeNotes = snapshot.primary.activeNotes,
                                archivedNotes = snapshot.primary.archivedNotes,
                                trashedNotes = snapshot.secondary.trashedNotes,
                                lockedNotes = snapshot.secondary.lockedNotes,
                                searchResults = reconciledSearch,
                            )
                        )
                    }
                } else {
                    null
                }

                _noteCountsByNotebook.value = snapshot.noteCountsByNotebook
                if (precomputedDisplayed != null && precomputeGeneration >= 0L) {
                    publishDisplayedNotesIfCurrent(precomputeGeneration, precomputedDisplayed)
                }

                _uiState.update { current ->
                    val prunedSelection = current.selectedNoteIds.filterTo(HashSet()) {
                        it in snapshot.validNoteIds
                    }
                    val validSelectedNotebookId = current.selectedNotebookId?.takeIf {
                        it in snapshot.validNotebookIds
                    }
                    val validSelectedTag = current.selectedTag?.takeIf {
                        it in snapshot.allTagsSet
                    }
                    val reconciledSearchResults = if (current.searchResults.isEmpty()) {
                        current.searchResults
                    } else {
                        current.searchResults.mapNotNull { stale ->
                            snapshot.liveSearchableById[stale.id]
                        }
                    }
                    current.copy(
                        notebooks = snapshot.primary.notebooks,
                        activeNotes = snapshot.primary.activeNotes,
                        archivedNotes = snapshot.primary.archivedNotes,
                        trashedNotes = snapshot.secondary.trashedNotes,
                        lockedNotes = snapshot.secondary.lockedNotes,
                        allNonTrashedNotes = snapshot.secondary.allNonTrashedNotes,
                        searchResults = reconciledSearchResults,
                        allTags = snapshot.allTags,
                        selectedNotebookId = validSelectedNotebookId,
                        selectedTag = validSelectedTag,
                        selectedNoteIds = prunedSelection,
                        isLoading = false,
                    )
                }
            }
        }
    }

    private fun prepareRepositorySnapshot(
        primary: PrimarySnapshot,
        secondary: SecondarySnapshot,
    ): PreparedRepositorySnapshot {
        val validNoteIds = HashSet<Long>(
            secondary.allNonTrashedNotes.size + secondary.trashedNotes.size
        )
        secondary.allNonTrashedNotes.forEach { validNoteIds.add(it.id) }
        secondary.trashedNotes.forEach { validNoteIds.add(it.id) }
        val liveSearchableById = HashMap<Long, NoteItem>(
            primary.activeNotes.size + primary.archivedNotes.size
        )
        for (note in primary.activeNotes) {
            if (note.id > 0L && !note.isLocked && !note.hasEncryptedPayload) {
                liveSearchableById[note.id] = note
            }
        }
        for (note in primary.archivedNotes) {
            if (note.id > 0L && !note.isLocked && !note.hasEncryptedPayload) {
                liveSearchableById[note.id] = note
            }
        }
        val validNotebookIds = primary.notebooks.mapTo(HashSet()) { it.id }
        val allTags = deriveAllTags(secondary.allNonTrashedNotes)
        val allTagsSet = allTags.toHashSet()
        val noteCountsByNotebook = secondary.allNonTrashedNotes.groupingBy { it.notebookId }.eachCount()
        return PreparedRepositorySnapshot(
            primary = primary,
            secondary = secondary,
            validNoteIds = validNoteIds,
            liveSearchableById = liveSearchableById,
            validNotebookIds = validNotebookIds,
            allTags = allTags,
            allTagsSet = allTagsSet,
            noteCountsByNotebook = noteCountsByNotebook,
        )
    }

    private fun publishDisplayedNotesIfCurrent(generation: Long, notes: List<NoteItem>) {
        synchronized(displayPublishLock) {
            if (displayFilterGeneration.get() == generation) {
                _displayedNotes.value = notes
            }
        }
    }

    private fun observeDisplayedNotes() {
        viewModelScope.launch {
            _uiState
                .map { DisplayFilterInput.from(it) }
                .distinctUntilChanged()
                .collect { input ->
                    val generation = displayFilterGeneration.incrementAndGet()
                    synchronized(jobStateLock) {
                        displayFilterJob?.cancel()
                        displayFilterJob = null
                    }
                    val job = viewModelScope.launch(Dispatchers.Default) {
                        val computed = computeDisplayedNotesFromInput(input)
                        ensureActive()
                        publishDisplayedNotesIfCurrent(generation, computed)
                    }
                    synchronized(jobStateLock) {
                        if (displayFilterGeneration.get() == generation) {
                            displayFilterJob?.cancel()
                            displayFilterJob = job
                        } else {
                            job.cancel()
                        }
                    }
                }
        }
    }

    private fun observeGraphAndBacklinks() {
        val nonTrashedNotesFlow = _uiState
            .map { it.allNonTrashedNotes }
            .distinctUntilChanged()

        viewModelScope.launch {
            nonTrashedNotesFlow.collect { notes ->
                val generation = graphGeneration.incrementAndGet()
                synchronized(jobStateLock) {
                    graphJob?.cancel()
                    graphJob = null
                }
                val job = viewModelScope.launch(Dispatchers.Default) {
                    val graph = WikilinkParser.buildLocalGraph(notes)
                    ensureActive()
                    synchronized(graphPublishLock) {
                        if (graphGeneration.get() == generation) {
                            _localGraph.value = graph
                        }
                    }
                }
                synchronized(jobStateLock) {
                    if (graphGeneration.get() == generation) {
                        graphJob?.cancel()
                        graphJob = job
                    } else {
                        job.cancel()
                    }
                }
            }
        }

        viewModelScope.launch {
            combine(nonTrashedNotesFlow, _focusedGraphNoteId) { notes, targetId ->
                notes to targetId
            }.collect { (notes, targetId) ->
                val generation = backlinksGeneration.incrementAndGet()
                synchronized(jobStateLock) {
                    backlinksJob?.cancel()
                    backlinksJob = null
                }
                if (targetId == null) {
                    synchronized(backlinksPublishLock) {
                        if (backlinksGeneration.get() == generation) {
                            _focusedBacklinks.value = emptyList()
                            _focusedOutgoingLinks.value = emptyList()
                        }
                    }
                } else {
                    val job = viewModelScope.launch(Dispatchers.Default) {
                        val targetNote = notes.firstOrNull {
                            it.id == targetId && !it.isLocked && !it.hasEncryptedPayload
                        }
                        if (targetNote == null) {
                            ensureActive()
                            synchronized(backlinksPublishLock) {
                                if (backlinksGeneration.get() == generation) {
                                    _focusedBacklinks.value = emptyList()
                                    _focusedOutgoingLinks.value = emptyList()
                                }
                            }
                            return@launch
                        }
                        val backlinks = WikilinkParser.buildBacklinks(notes, targetNote)
                        ensureActive()
                        val outgoing = WikilinkParser.buildOutgoingLinks(notes, targetNote)
                            .filter { !it.isTrashed && !it.isLocked && !it.hasEncryptedPayload }
                        ensureActive()
                        synchronized(backlinksPublishLock) {
                            if (backlinksGeneration.get() == generation) {
                                _focusedBacklinks.value = backlinks
                                _focusedOutgoingLinks.value = outgoing
                            }
                        }
                    }
                    synchronized(jobStateLock) {
                        if (backlinksGeneration.get() == generation) {
                            backlinksJob?.cancel()
                            backlinksJob = job
                        } else {
                            job.cancel()
                        }
                    }
                }
            }
        }
    }

    private suspend fun executeSerializedSave(prepared: PreparedSave) {
        val resolvedId = synchronized(sessionLock) {
            resolvePersistedIdLocked(prepared.note, prepared.sessionKey)
        }
        val isTransitioningLock = synchronized(sessionLock) {
            resolvedId > 0L && (
                resolvedId in lockingNoteIds ||
                    (prepared.initialResolvedId > 0L && (lockEpochs[resolvedId] ?: 0L) != prepared.capturedLockEpoch)
                )
        }
        if (isTransitioningLock) {
            return
        }

        // Fail closed if DB lookup fails on an existing note so plaintext never overwrites ciphertext.
        val existingDbNote = if (resolvedId > 0L) {
            val lookupResult = runCatchingCancellable { repository.getNoteById(resolvedId) }
            if (lookupResult.isFailure) {
                showSnackbar(ru = "Операция не выполнена", en = "Action failed")
                return
            }
            lookupResult.getOrNull()
        } else {
            null
        }

        val effectiveLocked = prepared.wasLockedOrEncrypted ||
            existingDbNote?.isLocked == true ||
            existingDbNote?.hasEncryptedPayload == true

        if (effectiveLocked) {
            if (resolvedId <= 0L) {
                if (prepared.createRevision) {
                    showSnackbar(
                        ru = "Разблокируйте заметку перед редактированием",
                        en = "Unlock the note before editing",
                    )
                }
                return
            }
            val lockChanged = synchronized(sessionLock) {
                (lockEpochs[resolvedId] ?: 0L) != prepared.capturedLockEpoch ||
                    resolvedId in lockingNoteIds
            }
            if (lockChanged) {
                return
            }
            val sessionCopy = prepared.sessionPassphraseSnapshot?.copyOf()
                ?: copySessionPassphrase(resolvedId)
            if (sessionCopy == null) {
                // Never write plaintext over a locked/encrypted note when unlocked key is absent.
                if (prepared.createRevision) {
                    showSnackbar(
                        ru = "Разблокируйте заметку перед редактированием",
                        en = "Unlock the note before editing",
                    )
                }
                return
            }
            val encryptResult = try {
                runCatchingCancellable {
                    repository.saveLockedNoteContent(
                        noteId = resolvedId,
                        newPlaintext = prepared.plaintext,
                        passphrase = sessionCopy,
                    )
                }.getOrElse { error -> Result.failure(error) }
            } finally {
                LockedNoteCrypto.wipeChars(sessionCopy)
            }
            encryptResult.onSuccess {
                val metadataOnly = prepared.note.copy(
                    id = resolvedId,
                    uid = prepared.sessionKey,
                    contentMarkdown = "",
                    tags = emptyList(),
                    isLocked = true,
                    hasEncryptedPayload = true,
                )
                runCatchingCancellable {
                    val savedId = repository.saveNote(metadataOnly, createRevisionSnapshot = false)
                    recordPersistedNote(
                        sessionKey = prepared.sessionKey,
                        savedId = savedId,
                        savedNote = metadataOnly.copy(id = savedId),
                    )
                    refreshSearchIfActive()
                    NotesWidgetUpdater.requestRefresh(appContext)
                }.onFailure {
                    showSnackbar(ru = "Операция не выполнена", en = "Action failed")
                }
            }.onFailure { error ->
                showCryptoErrorSnackbar(error)
            }
            return
        }

        val noteToSave = prepared.note.copy(
            id = resolvedId,
            uid = prepared.sessionKey,
            contentMarkdown = prepared.plaintext,
            isLocked = false,
            hasEncryptedPayload = false,
        )
        runCatchingCancellable {
            val savedId = repository.saveNote(
                note = noteToSave,
                createRevisionSnapshot = prepared.createRevision,
            )
            recordPersistedNote(
                sessionKey = prepared.sessionKey,
                savedId = savedId,
                savedNote = noteToSave.copy(id = savedId),
            )
            refreshSearchIfActive()
            NotesWidgetUpdater.requestRefresh(appContext)
        }.onFailure {
            showSnackbar(ru = "Операция не выполнена", en = "Action failed")
        }
    }

    private fun resolveEditorSessionKeyLocked(note: NoteItem): String {
        val candidateUid = note.uid.trim()
        if (candidateUid.isNotEmpty()) {
            return candidateUid
        }
        val activeKey = activeEditorSessionKey
        if (activeKey != null && (note.id <= 0L || sessionKeyToPersistedId[activeKey] == note.id)) {
            return activeKey
        }
        return generateDraftUid()
    }

    private fun resolvePersistedIdLocked(note: NoteItem, sessionKey: String): Long {
        if (note.id > 0L) return note.id
        return sessionKeyToPersistedId[sessionKey] ?: 0L
    }

    private fun recordPersistedNote(
        sessionKey: String,
        savedId: Long,
        savedNote: NoteItem,
    ) {
        if (savedId <= 0L) return
        synchronized(sessionLock) {
            sessionKeyToPersistedId[sessionKey] = savedId
        }
        _uiState.update { current ->
            val shouldUpdateActive = current.editorSessionKey == null || current.editorSessionKey == sessionKey
            if (!shouldUpdateActive) {
                current
            } else {
                // Keep editorSessionKey unchanged so the editor never resets cursor or flickers.
                current.copy(
                    editorSessionKey = sessionKey,
                    persistedNoteId = savedId,
                    activeDraft = savedNote,
                    currentNote = savedNote,
                )
            }
        }
    }

    private fun updateActiveNoteIfMatching(
        noteId: Long,
        transform: (NoteItem) -> NoteItem,
    ) {
        _uiState.update { current ->
            val nextDraft = current.activeDraft?.takeIf { it.id == noteId }?.let(transform) ?: current.activeDraft
            val nextCurrent = current.currentNote?.takeIf { it.id == noteId }?.let(transform) ?: current.currentNote
            if (nextDraft === current.activeDraft && nextCurrent === current.currentNote) {
                current
            } else {
                current.copy(activeDraft = nextDraft, currentNote = nextCurrent)
            }
        }
    }

    private suspend fun isAttachmentStillReferenced(
        attachment: NoteAttachment,
        normalizedPath: String,
    ): Boolean {
        if (normalizedPath.isEmpty()) return false
        val refCount = synchronized(attachmentRefLock) {
            computeAttachmentRefCountLocked(normalizedPath)
        }
        if (refCount > 1) return true

        val rawPath = attachment.relativePath.trim()
        val stateSnapshot = _uiState.value
        val referencedByOtherNote = stateSnapshot.allNonTrashedNotes.any { note ->
            note.id != attachment.noteId &&
                !note.isLocked &&
                (note.contentMarkdown.contains(normalizedPath) ||
                    (rawPath.isNotEmpty() && note.contentMarkdown.contains(rawPath)))
        } || stateSnapshot.trashedNotes.any { note ->
            note.id != attachment.noteId &&
                !note.isLocked &&
                (note.contentMarkdown.contains(normalizedPath) ||
                    (rawPath.isNotEmpty() && note.contentMarkdown.contains(rawPath)))
        }
        if (referencedByOtherNote) return true

        val revisionsResult = runCatchingCancellable {
            repository.observeRevisions(attachment.noteId).first()
        }
        if (revisionsResult.isFailure) return true
        val revisions = revisionsResult.getOrNull().orEmpty()
        return revisions.any { revision ->
            revision.contentMarkdown.contains(normalizedPath) ||
                (rawPath.isNotEmpty() && revision.contentMarkdown.contains(rawPath))
        }
    }

    private fun incrementLocalTrackedAttachment(relativePath: String) {
        val normalized = normalizeAttachmentPath(relativePath)
        if (normalized.isEmpty()) return
        synchronized(attachmentRefLock) {
            trackedLocalAttachmentCounts[normalized] = (trackedLocalAttachmentCounts[normalized] ?: 0) + 1
            publishAttachmentRefCountsLocked()
        }
    }

    private fun decrementLocalTrackedAttachment(relativePath: String) {
        val normalized = normalizeAttachmentPath(relativePath)
        if (normalized.isEmpty()) return
        synchronized(attachmentRefLock) {
            val current = trackedLocalAttachmentCounts[normalized] ?: return
            if (current <= 1) {
                trackedLocalAttachmentCounts.remove(normalized)
            } else {
                trackedLocalAttachmentCounts[normalized] = current - 1
            }
            publishAttachmentRefCountsLocked()
        }
    }

    private fun computeAttachmentRefCountLocked(normalizedPath: String): Int {
        var observedCount = 0
        for (perNote in observedAttachmentsByNote.values) {
            observedCount += perNote[normalizedPath] ?: 0
        }
        val localCount = trackedLocalAttachmentCounts[normalizedPath] ?: 0
        val usageCount = manualAttachmentUsageCounts[normalizedPath] ?: 0
        return maxOf(observedCount, localCount) + usageCount
    }

    private fun publishAttachmentRefCountsLocked() {
        val allPaths = HashSet<String>()
        for (perNote in observedAttachmentsByNote.values) {
            allPaths.addAll(perNote.keys)
        }
        allPaths.addAll(trackedLocalAttachmentCounts.keys)
        allPaths.addAll(manualAttachmentUsageCounts.keys)
        val snapshot = HashMap<String, Int>(allPaths.size)
        for (path in allPaths) {
            val count = computeAttachmentRefCountLocked(path)
            if (count > 0) {
                snapshot[path] = count
            }
        }
        _uiState.update { current ->
            if (current.attachmentRefCounts == snapshot) current else current.copy(attachmentRefCounts = snapshot)
        }
    }

    private fun cancelSearchJob() {
        synchronized(jobStateLock) {
            searchJob?.cancel()
            searchJob = null
        }
    }

    private fun launchTrackedSearch(
        query: String,
        debounceMs: Long,
        preallocatedGeneration: Long? = null,
    ) {
        val generation = preallocatedGeneration ?: searchGeneration.incrementAndGet()
        if (preallocatedGeneration == null) {
            cancelSearchJob()
        }
        val job = viewModelScope.launch(Dispatchers.IO) {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            if (searchGeneration.get() != generation) return@launch
            executeSearch(query = query, generation = generation)
        }
        synchronized(jobStateLock) {
            if (searchGeneration.get() == generation) {
                searchJob?.cancel()
                searchJob = job
            } else {
                job.cancel()
            }
        }
    }

    private suspend fun executeSearch(query: String, generation: Long) {
        withContext(Dispatchers.IO) {
            if (searchGeneration.get() != generation) return@withContext
            runCatchingCancellable {
                val rawResults = repository.searchNotes(query)
                val tokens = prepareSearchTokens(query)
                rawResults.filter { note ->
                    !note.isLocked &&
                        !note.hasEncryptedPayload &&
                        matchesPreparedSearch(note, tokens)
                }
            }.onSuccess { results ->
                ensureActive()
                if (searchGeneration.get() != generation) return@onSuccess
                _uiState.update { current ->
                    if (searchGeneration.get() == generation && current.searchQuery == query) {
                        current.copy(searchResults = results)
                    } else {
                        current
                    }
                }
            }.onFailure {
                ensureActive()
                if (searchGeneration.get() != generation) return@onFailure
                _uiState.update { current ->
                    if (searchGeneration.get() == generation && current.searchQuery == query) {
                        current.copy(
                            searchResults = emptyList(),
                            pendingSnackbarMessage = localized(
                                ru = "Ошибка поиска по заметкам",
                                en = "Failed to search notes",
                            ),
                        )
                    } else {
                        current
                    }
                }
            }
        }
    }

    private fun refreshSearchIfActive() {
        val activeQuery = _uiState.value.searchQuery
        if (activeQuery.isBlank()) return
        launchTrackedSearch(query = activeQuery, debounceMs = 0L)
    }

    private fun storeSessionPassphrase(noteId: Long, passphraseCopy: CharArray) {
        val previous = synchronized(sessionLock) {
            val prev = unlockedSessionPassphrases.put(noteId, passphraseCopy)
            _hasUnlockedLockedNote.value = unlockedSessionPassphrases.isNotEmpty()
            prev
        }
        previous?.let(LockedNoteCrypto::wipeChars)
    }

    private fun copySessionPassphrase(noteId: Long): CharArray? =
        synchronized(sessionLock) {
            unlockedSessionPassphrases[noteId]?.copyOf()
        }

    private fun bumpLockEpochLocked(noteId: Long) {
        lockEpochs[noteId] = (lockEpochs[noteId] ?: 0L) + 1L
    }

    private fun bumpLockEpochAndClearSession(noteId: Long) {
        val removed = synchronized(sessionLock) {
            bumpLockEpochLocked(noteId)
            val prev = unlockedSessionPassphrases.remove(noteId)
            _hasUnlockedLockedNote.value = unlockedSessionPassphrases.isNotEmpty()
            prev
        }
        removed?.let(LockedNoteCrypto::wipeChars)
    }

    private fun removeFromSelection(noteId: Long) {
        _uiState.update { current ->
            if (noteId in current.selectedNoteIds) {
                current.copy(selectedNoteIds = current.selectedNoteIds - noteId)
            } else {
                current
            }
        }
    }

    private suspend fun runSafely(block: suspend () -> Unit) {
        runCatchingCancellable {
            block()
        }.onFailure {
            showSnackbar(
                ru = "Операция не выполнена",
                en = "Action failed",
            )
        }
    }

    private fun showCryptoErrorSnackbar(error: Throwable) {
        when {
            error is DecryptionAuthException -> showSnackbar(
                ru = "Неверный пароль",
                en = "Incorrect passphrase",
            )
            error is IllegalArgumentException && error.message?.contains("Passphrase", ignoreCase = true) == true ->
                showSnackbar(
                    ru = "Пароль должен содержать минимум ${LockedNoteCrypto.MIN_PASSPHRASE_LENGTH} символа",
                    en = "Passphrase must be at least ${LockedNoteCrypto.MIN_PASSPHRASE_LENGTH} characters",
                )
            else -> showSnackbar(
                ru = "Не удалось выполнить операцию с паролем",
                en = "Could not complete lock operation",
            )
        }
    }

    private fun writeBytesToUri(uri: Uri, payload: ByteArray) {
        SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, uri).use { output ->
            output.write(payload)
            output.flush()
        }
    }

    private fun showSnackbar(ru: String, en: String) {
        _uiState.update { it.copy(pendingSnackbarMessage = localized(ru, en)) }
    }

    private fun localized(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en

    private data class SaveFingerprint(
        val sessionKey: String,
        val noteId: Long,
        val notebookId: Long,
        val title: String,
        val plaintext: String,
        val tags: List<String>,
        val colorArgb: Int,
        val isPinned: Boolean,
        val isArchived: Boolean,
        val isTrashed: Boolean,
        val isLocked: Boolean,
    )

    private data class PreparedSave(
        val sessionKey: String,
        val initialResolvedId: Long,
        val note: NoteItem,
        val plaintext: String,
        val createRevision: Boolean,
        val wasLockedOrEncrypted: Boolean,
        val capturedLockEpoch: Long,
        val sessionPassphraseSnapshot: CharArray?,
        val fingerprint: SaveFingerprint,
    )

    private data class PrimarySnapshot(
        val notebooks: List<Notebook>,
        val activeNotes: List<NoteItem>,
        val archivedNotes: List<NoteItem>,
    )

    private data class SecondarySnapshot(
        val trashedNotes: List<NoteItem>,
        val lockedNotes: List<NoteItem>,
        val allNonTrashedNotes: List<NoteItem>,
    )

    private data class PreparedRepositorySnapshot(
        val primary: PrimarySnapshot,
        val secondary: SecondarySnapshot,
        val validNoteIds: Set<Long>,
        val liveSearchableById: Map<Long, NoteItem>,
        val validNotebookIds: Set<Long>,
        val allTags: List<String>,
        val allTagsSet: Set<String>,
        val noteCountsByNotebook: Map<Long, Int>,
    )
}
