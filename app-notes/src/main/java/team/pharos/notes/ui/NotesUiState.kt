package team.pharos.notes.ui

import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook

enum class PharosNotesTab {
    NOTES,
    NOTEBOOKS,
    ARCHIVE,
    SETTINGS,
}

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
    val isLoading: Boolean = true,
    val pendingSnackbarMessage: String? = null,
)
