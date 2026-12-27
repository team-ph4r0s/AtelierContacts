package team.pharos.notes.ui

import androidx.compose.runtime.Immutable
import team.pharos.interop.ArcaInstallStatus
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook
import team.pharos.sync.model.SyncConflict

enum class PharosNotesTab {
    NOTES,
    NOTEBOOKS,
    ARCHIVE,
    SETTINGS,
}

@Immutable
data class NotesUiState(
    val activeTab: PharosNotesTab = PharosNotesTab.NOTES,
    val filterMode: NoteFilterMode = NoteFilterMode.ALL,
    val sortOrder: NoteSortOrder = NoteSortOrder.UPDATED_DESC,
    val selectedNotebookId: Long? = null,
    val selectedTag: String? = null,
    val searchQuery: String = "",
    val notebooks: List<Notebook> = emptyList(),
    val activeNotes: List<NoteItem> = emptyList(),
    val archivedNotes: List<NoteItem> = emptyList(),
    val trashedNotes: List<NoteItem> = emptyList(),
    val lockedNotes: List<NoteItem> = emptyList(),
    val allNonTrashedNotes: List<NoteItem> = emptyList(),
    val searchResults: List<NoteItem> = emptyList(),
    val allTags: List<String> = emptyList(),
    val selectedNoteIds: Set<Long> = emptySet(),
    val activeDraft: NoteItem? = null,
    val currentNote: NoteItem? = null,
    val editorSessionKey: String? = null,
    val persistedNoteId: Long = 0L,
    val isSaving: Boolean = false,
    val isRecordingVoiceMemo: Boolean = false,
    val voiceRecordingLegalConsentAcknowledged: Boolean = false,
    val openAttachmentsOnlyInArca: Boolean = true,
    val arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    val attachmentRefCounts: Map<String, Int> = emptyMap(),
    val syncConflicts: List<SyncConflict> = emptyList(),
    val isLoading: Boolean = true,
    val pendingSnackbarMessage: String? = null,
)
