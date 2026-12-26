package team.pharos.notes.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.crypto.DecryptionAuthException
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook
import team.pharos.notes.crypto.LockedNoteCrypto
import team.pharos.notes.data.NotesRepository
import team.pharos.notes.export.NoteExportEngine
import team.pharos.notes.export.NotePdfExporter
import team.pharos.notes.media.NoteAttachmentHelper
import team.pharos.notes.sync.NotesSyncController
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

private const val PREFS_NAME = "pharos_notes_prefs"
private const val KEY_USE_MASONRY_GRID = "pref_use_masonry_grid"
private const val SEARCH_DEBOUNCE_MS = 150L
private const val TRASH_RETENTION_DAYS = 30L
private const val AUDIT_FLOW_STOP_TIMEOUT_MS = 5_000L

enum class NoteExportFormat {
    MARKDOWN,
    PLAIN_TEXT,
    HTML,
    PDF,
}

fun computeDisplayedNotes(state: NotesUiState): List<NoteItem> {
    val isSearching = state.searchQuery.isNotBlank()
    val base = if (isSearching) {
        val normalizedQuery = state.searchQuery.trim().lowercase(Locale.ROOT)
        when (state.filterMode) {
            NoteFilterMode.ALL -> state.searchResults.filter {
                !it.isArchived && !it.isTrashed && !it.isLocked
            }
            NoteFilterMode.PINNED -> state.searchResults.filter {
                it.isPinned && !it.isArchived && !it.isTrashed && !it.isLocked
            }
            NoteFilterMode.ARCHIVED -> state.searchResults.filter {
                it.isArchived && !it.isTrashed && !it.isLocked
            }
            NoteFilterMode.TRASH -> state.trashedNotes.filter { note ->
                note.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    (!note.isLocked && note.contentMarkdown.lowercase(Locale.ROOT).contains(normalizedQuery))
            }
            NoteFilterMode.LOCKED -> state.lockedNotes.filter { note ->
                note.title.lowercase(Locale.ROOT).contains(normalizedQuery)
            }
        }
    } else {
        when (state.filterMode) {
            NoteFilterMode.ALL -> state.activeNotes
            NoteFilterMode.PINNED -> state.activeNotes.filter { it.isPinned }
            NoteFilterMode.ARCHIVED -> state.archivedNotes
            NoteFilterMode.TRASH -> state.trashedNotes
            NoteFilterMode.LOCKED -> state.lockedNotes
        }
    }

    val byNotebook = state.selectedNotebookId?.let { notebookId ->
        base.filter { it.notebookId == notebookId }
    } ?: base

    val normalizedTag = normalizeTag(state.selectedTag)
    val byTag = if (normalizedTag != null) {
        byNotebook.filter { note ->
            !note.isLocked && note.tags.any { normalizeTag(it) == normalizedTag }
        }
    } else {
        byNotebook
    }

    val secondaryComparator: Comparator<NoteItem> = when (state.sortOrder) {
        NoteSortOrder.UPDATED_DESC -> compareByDescending<NoteItem> { it.updatedAtMillis }
            .thenByDescending { it.id }
        NoteSortOrder.CREATED_DESC -> compareByDescending<NoteItem> { it.createdAtMillis }
            .thenByDescending { it.id }
        NoteSortOrder.TITLE_ASC -> compareBy<NoteItem> { it.title.lowercase(Locale.ROOT) }
            .thenByDescending { it.updatedAtMillis }
            .thenByDescending { it.id }
    }

    val pinFirst = state.filterMode == NoteFilterMode.ALL || state.filterMode == NoteFilterMode.PINNED
    val comparator = if (pinFirst) {
        compareByDescending<NoteItem> { it.isPinned }.then(secondaryComparator)
    } else {
        secondaryComparator
    }

    return byTag.sortedWith(comparator)
}

private fun normalizeTag(raw: String?): String? =
    raw?.trim()?.removePrefix("#")?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

private fun deriveAllTags(notes: List<NoteItem>): List<String> =
    notes.asSequence()
        .filter { !it.isTrashed && !it.isLocked }
        .flatMap { it.tags.asSequence() }
        .mapNotNull { normalizeTag(it) }
        .distinct()
        .sorted()
        .toList()

class NotesViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = NotesRepository(appContext)
    val syncController = NotesSyncController(appContext)

    private val _uiState = MutableStateFlow(NotesUiState())
    val uiState: StateFlow<NotesUiState> = _uiState.asStateFlow()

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
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            runSafely {
                repository.ensureDefaultNotebook()
                repository.purgeOldTrash(TRASH_RETENTION_DAYS)
            }
        }
        observeRepository()
        refreshSyncState()
    }

    fun setUseMasonryGrid(enabled: Boolean) {
        if (_useMasonryGrid.value == enabled) return
        prefs.edit { putBoolean(KEY_USE_MASONRY_GRID, enabled) }
        _useMasonryGrid.value = enabled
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
        _uiState.update { current ->
            if (query.isBlank()) {
                current.copy(searchQuery = query, searchResults = emptyList())
            } else {
                current.copy(searchQuery = query)
            }
        }
        searchJob?.cancel()
        if (query.isBlank()) {
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            executeSearch(query)
        }
    }

    fun saveNote(
        note: NoteItem,
        plaintext: String,
        createRevision: Boolean = true,
    ) {
        viewModelScope.launch {
            if (note.isLocked) {
                val sessionCopy = copySessionPassphrase(note.id)
                if (sessionCopy == null) {
                    showSnackbar(
                        ru = "Разблокируйте заметку перед редактированием",
                        en = "Unlock the note before editing",
                    )
                    return@launch
                }
                val result = try {
                    repository.saveLockedNoteContent(
                        noteId = note.id,
                        newPlaintext = plaintext,
                        passphrase = sessionCopy,
                    )
                } finally {
                    LockedNoteCrypto.wipeChars(sessionCopy)
                }
                result.onSuccess {
                    val metadataOnly = note.copy(contentMarkdown = "", tags = emptyList())
                    runSafely {
                        repository.saveNote(metadataOnly, createRevisionSnapshot = false)
                    }
                    refreshSearchIfActive()
                }.onFailure { error ->
                    showCryptoErrorSnackbar(error)
                }
                return@launch
            }

            val updated = note.copy(contentMarkdown = plaintext)
            runSafely {
                repository.saveNote(updated, createRevisionSnapshot = createRevision)
                refreshSearchIfActive()
            }
        }
    }

    fun toggleChecklistLine(note: NoteItem, lineIndex: Int) {
        if (note.isLocked) return
        val updatedMarkdown = MarkdownBlockParser.toggleChecklistAtLine(note.contentMarkdown, lineIndex)
        if (updatedMarkdown == note.contentMarkdown) return
        saveNote(note = note, plaintext = updatedMarkdown, createRevision = false)
    }

    fun togglePin(note: NoteItem) {
        if (note.id <= 0L) return
        val nextPinned = !note.isPinned
        viewModelScope.launch {
            runSafely {
                repository.setPinned(note.id, nextPinned)
                refreshSearchIfActive()
            }
        }
    }

    fun archiveNote(noteId: Long) {
        if (noteId <= 0L) return
        viewModelScope.launch {
            runSafely {
                repository.setArchived(noteId, archived = true)
                removeFromSelection(noteId)
                refreshSearchIfActive()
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
                refreshSearchIfActive()
                showSnackbar(ru = "Заметка возвращена из архива", en = "Note unarchived")
            }
        }
    }

    fun trashNote(noteId: Long) {
        if (noteId <= 0L) return
        clearUnlockedSession(noteId)
        viewModelScope.launch {
            runSafely {
                repository.moveToTrash(noteId)
                removeFromSelection(noteId)
                refreshSearchIfActive()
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
                refreshSearchIfActive()
                showSnackbar(ru = "Заметка восстановлена", en = "Note restored")
            }
        }
    }

    fun deleteNotePermanently(noteId: Long) {
        if (noteId <= 0L) return
        clearUnlockedSession(noteId)
        viewModelScope.launch {
            runSafely {
                repository.deletePermanently(noteId)
                removeFromSelection(noteId)
                refreshSearchIfActive()
                showSnackbar(ru = "Заметка удалена навсегда", en = "Note permanently deleted")
            }
        }
    }

    fun emptyTrash() {
        val trashedIds = _uiState.value.trashedNotes.map { it.id }
        trashedIds.forEach(::clearUnlockedSession)
        viewModelScope.launch {
            runSafely {
                val removedCount = repository.emptyTrash()
                clearSelection()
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
        if (passphraseCopy.size < LockedNoteCrypto.MIN_PASSPHRASE_LENGTH) {
            LockedNoteCrypto.wipeChars(passphraseCopy)
            showSnackbar(
                ru = "Пароль должен содержать минимум ${LockedNoteCrypto.MIN_PASSPHRASE_LENGTH} символа",
                en = "Passphrase must be at least ${LockedNoteCrypto.MIN_PASSPHRASE_LENGTH} characters",
            )
            return
        }
        clearUnlockedSession(noteId)
        viewModelScope.launch {
            val result = try {
                repository.lockNote(noteId, passphraseCopy)
            } finally {
                LockedNoteCrypto.wipeChars(passphraseCopy)
            }
            result.onSuccess {
                refreshSearchIfActive()
                showSnackbar(ru = "Заметка защищена паролем", en = "Note locked")
            }.onFailure { error ->
                showCryptoErrorSnackbar(error)
            }
        }
    }

    suspend fun unlockNoteContent(noteId: Long, passphrase: CharArray): Result<String> {
        val decryptCopy = passphrase.copyOf()
        val sessionCandidate = passphrase.copyOf()
        LockedNoteCrypto.wipeChars(passphrase)
        return try {
            val result = repository.unlockNoteContent(noteId, decryptCopy)
            if (result.isSuccess) {
                storeSessionPassphrase(noteId, sessionCandidate)
            } else {
                LockedNoteCrypto.wipeChars(sessionCandidate)
            }
            result
        } catch (ce: CancellationException) {
            LockedNoteCrypto.wipeChars(sessionCandidate)
            throw ce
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
        viewModelScope.launch {
            val result = try {
                repository.removeLock(noteId, passphraseCopy)
            } finally {
                LockedNoteCrypto.wipeChars(passphraseCopy)
            }
            result.onSuccess {
                clearUnlockedSession(noteId)
                refreshSearchIfActive()
                showSnackbar(ru = "Блокировка снята", en = "Lock removed")
            }.onFailure { error ->
                showCryptoErrorSnackbar(error)
            }
            onResult(result)
        }
    }

    fun clearUnlockedSession(noteId: Long) {
        val removed = synchronized(sessionLock) {
            unlockedSessionPassphrases.remove(noteId)
        }
        if (removed != null) {
            LockedNoteCrypto.wipeChars(removed)
        }
    }

    fun createNotebook(name: String, colorArgb: Int = DEFAULT_NOTEBOOK_COLOR_ARGB) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            showSnackbar(ru = "Введите название блокнота", en = "Enter a notebook name")
            return
        }
        viewModelScope.launch {
            runSafely {
                repository.createNotebook(name = trimmed, colorArgb = colorArgb)
                showSnackbar(ru = "Блокнот создан", en = "Notebook created")
            }
        }
    }

    fun updateNotebook(id: Long, name: String, colorArgb: Int) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            showSnackbar(ru = "Введите название блокнота", en = "Enter a notebook name")
            return
        }
        viewModelScope.launch {
            runSafely {
                repository.updateNotebook(id = id, name = trimmed, colorArgb = colorArgb)
                showSnackbar(ru = "Блокнот обновлён", en = "Notebook updated")
            }
        }
    }

    fun deleteNotebook(id: Long) {
        viewModelScope.launch {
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
        ids.forEach(::clearUnlockedSession)
        viewModelScope.launch {
            runSafely {
                for (id in ids) {
                    repository.moveToTrash(id)
                }
                refreshSearchIfActive()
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
        repository.observeAttachments(noteId)

    fun attachPhotoFromUri(noteId: Long, uri: Uri) {
        if (noteId <= 0L) return
        viewModelScope.launch {
            val result = NoteAttachmentHelper.copyPhotoStrippingExif(appContext, uri)
            result.onSuccess { saved ->
                try {
                    repository.addAttachment(
                        noteId = noteId,
                        kind = AttachmentKind.IMAGE,
                        relativePath = saved.relativePath,
                        mimeType = saved.mimeType,
                        sizeBytes = saved.sizeBytes,
                    )
                    showSnackbar(ru = "Фото добавлено", en = "Photo added")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    NoteAttachmentHelper.deleteAttachmentFile(appContext, saved.relativePath)
                    showSnackbar(ru = "Не удалось добавить фото", en = "Could not add photo")
                }
            }.onFailure {
                showSnackbar(ru = "Не удалось добавить фото", en = "Could not add photo")
            }
        }
    }

    fun addSketchAttachment(noteId: Long, relativePath: String, sizeBytes: Long) {
        if (noteId <= 0L) return
        viewModelScope.launch {
            runSafely {
                repository.addAttachment(
                    noteId = noteId,
                    kind = AttachmentKind.SKETCH,
                    relativePath = relativePath,
                    mimeType = "image/png",
                    sizeBytes = sizeBytes,
                )
                showSnackbar(ru = "Набросок сохранён", en = "Sketch saved")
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
        val normalizedPath = relativePath.trim().removePrefix("attachments/")
        viewModelScope.launch {
            runSafely {
                repository.addAttachment(
                    noteId = noteId,
                    kind = AttachmentKind.VOICE,
                    relativePath = normalizedPath,
                    mimeType = "audio/mp4",
                    sizeBytes = sizeBytes,
                    durationMillis = durationMillis,
                )
                showSnackbar(ru = "Голосовая заметка добавлена", en = "Voice memo added")
            }
        }
    }

    fun deleteAttachment(attachment: NoteAttachment) {
        if (attachment.id <= 0L) return
        viewModelScope.launch {
            runSafely {
                repository.deleteAttachment(attachment.id)
                showSnackbar(ru = "Вложение удалено", en = "Attachment removed")
            }
        }
    }

    fun exportAllNotesZipToUri(uri: Uri) {
        val snapshot = _uiState.value.allNonTrashedNotes
        val exportableCount = snapshot.count { !it.isLocked && !it.hasEncryptedPayload }
            .coerceAtMost(NoteExportEngine.MAX_ZIP_NOTES)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val zipBytes = NoteExportEngine.exportZipBytes(snapshot)
                    writeBytesToUri(uri, zipBytes)
                    Result.success(exportableCount)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (error: Throwable) {
                    Result.failure(error)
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
                try {
                    val resolver = appContext.contentResolver
                    val stream = try {
                        resolver.openOutputStream(uri, "wt")
                    } catch (_: IllegalArgumentException) {
                        resolver.openOutputStream(uri, "w")
                    } catch (_: UnsupportedOperationException) {
                        resolver.openOutputStream(uri, "w")
                    } ?: throw IOException("Unable to open output stream")

                    stream.use { output ->
                        when (format) {
                            NoteExportFormat.MARKDOWN -> {
                                output.write(NoteExportEngine.exportMarkdown(exportNote).toByteArray(Charsets.UTF_8))
                                output.flush()
                            }
                            NoteExportFormat.PLAIN_TEXT -> {
                                output.write(NoteExportEngine.exportPlainText(exportNote).toByteArray(Charsets.UTF_8))
                                output.flush()
                            }
                            NoteExportFormat.HTML -> {
                                output.write(NoteExportEngine.exportHtml(exportNote).toByteArray(Charsets.UTF_8))
                                output.flush()
                            }
                            NoteExportFormat.PDF -> {
                                NotePdfExporter.writeNotePdf(exportNote, output).getOrThrow()
                            }
                        }
                    }
                    Result.success(Unit)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (error: Throwable) {
                    Result.failure(error)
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
                val result = syncController.exportToSaf(uri, passphraseCopy)
                result.onSuccess { count ->
                    showSnackbar(
                        ru = "Резервная копия сохранена (объектов: $count)",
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
                val result = syncController.importFromSaf(uri, passphraseCopy)
                result.onSuccess { count ->
                    refreshSearchIfActive()
                    _uiState.update { it.copy(isLoading = false) }
                    showSnackbar(
                        ru = "Восстановлено объектов: $count",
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
        }
    }

    fun refreshSyncState(
        passphraseConfigured: Boolean = false,
        isBusy: Boolean = false,
        inlineError: String? = null,
    ) {
        viewModelScope.launch {
            val state = syncController.buildSyncSetupUiState(
                passphraseConfigured = passphraseConfigured,
                isBusy = isBusy,
                inlineError = inlineError,
            )
            _syncSetupState.value = state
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
        viewModelScope.launch {
            try {
                refreshSyncState(passphraseConfigured = true, isBusy = true)
                val (result, itemCount) = syncController.syncWithSafBridge(passphraseCopy)
                when (result) {
                    is SyncResult.Success -> {
                        refreshSearchIfActive()
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        showSnackbar(
                            ru = "Синхронизация завершена (объектов: $itemCount)",
                            en = "Sync completed ($itemCount items)",
                        )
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
            } finally {
                LockedNoteCrypto.wipeChars(passphraseCopy)
            }
        }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            try {
                syncController.clearAuditLog()
                showSnackbar(
                    ru = "Журнал сети очищен",
                    en = "Network audit log cleared",
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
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
                ru = "Вход в облачные сервисы не настроен в этой сборке. Используйте локальную папку или копию .phvault.",
                en = "Cloud sign-in is not configured in this build. Use a local folder or .phvault backup.",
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
        val toWipe = synchronized(sessionLock) {
            val snapshot = unlockedSessionPassphrases.values.toList()
            unlockedSessionPassphrases.clear()
            snapshot
        }
        toWipe.forEach(LockedNoteCrypto::wipeChars)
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
                primary to secondary
            }.catch {
                _uiState.update { current ->
                    current.copy(
                        isLoading = false,
                        pendingSnackbarMessage = localized(
                            ru = "Не удалось загрузить заметки",
                            en = "Failed to load notes",
                        ),
                    )
                }
            }.collect { (primary, secondary) ->
                val validNoteIds = HashSet<Long>(
                    secondary.allNonTrashedNotes.size + secondary.trashedNotes.size
                )
                secondary.allNonTrashedNotes.forEach { validNoteIds.add(it.id) }
                secondary.trashedNotes.forEach { validNoteIds.add(it.id) }
                val validNotebookIds = primary.notebooks.mapTo(HashSet()) { it.id }

                _uiState.update { current ->
                    val prunedSelection = current.selectedNoteIds.filterTo(HashSet()) { it in validNoteIds }
                    val validSelectedNotebookId = current.selectedNotebookId?.takeIf { it in validNotebookIds }
                    val nextTags = deriveAllTags(secondary.allNonTrashedNotes)
                    val validSelectedTag = current.selectedTag?.takeIf { it in nextTags }
                    current.copy(
                        notebooks = primary.notebooks,
                        activeNotes = primary.activeNotes,
                        archivedNotes = primary.archivedNotes,
                        trashedNotes = secondary.trashedNotes,
                        lockedNotes = secondary.lockedNotes,
                        allNonTrashedNotes = secondary.allNonTrashedNotes,
                        allTags = nextTags,
                        selectedNotebookId = validSelectedNotebookId,
                        selectedTag = validSelectedTag,
                        selectedNoteIds = prunedSelection,
                        isLoading = false,
                    )
                }
            }
        }
    }

    private suspend fun executeSearch(query: String) {
        try {
            val results = repository.searchNotes(query)
            if (_uiState.value.searchQuery == query) {
                _uiState.update { it.copy(searchResults = results) }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (_uiState.value.searchQuery == query) {
                _uiState.update {
                    it.copy(
                        searchResults = emptyList(),
                        pendingSnackbarMessage = localized(
                            ru = "Ошибка поиска по заметкам",
                            en = "Failed to search notes",
                        ),
                    )
                }
            }
        }
    }

    private suspend fun refreshSearchIfActive() {
        val activeQuery = _uiState.value.searchQuery
        if (activeQuery.isNotBlank()) {
            executeSearch(activeQuery)
        }
    }

    private fun storeSessionPassphrase(noteId: Long, passphraseCopy: CharArray) {
        val previous = synchronized(sessionLock) {
            unlockedSessionPassphrases.put(noteId, passphraseCopy)
        }
        if (previous != null) {
            LockedNoteCrypto.wipeChars(previous)
        }
    }

    private fun copySessionPassphrase(noteId: Long): CharArray? =
        synchronized(sessionLock) {
            unlockedSessionPassphrases[noteId]?.copyOf()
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
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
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
        val resolver = appContext.contentResolver
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        } catch (_: UnsupportedOperationException) {
            resolver.openOutputStream(uri, "w")
        } ?: throw IOException("Unable to open output stream")
        stream.use { output ->
            output.write(payload)
            output.flush()
        }
    }

    private fun showSnackbar(ru: String, en: String) {
        _uiState.update { it.copy(pendingSnackbarMessage = localized(ru, en)) }
    }

    private fun localized(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en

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
}
