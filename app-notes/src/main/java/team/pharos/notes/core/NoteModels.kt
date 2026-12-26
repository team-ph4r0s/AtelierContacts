package team.pharos.notes.core

const val DEFAULT_NOTEBOOK_COLOR_ARGB: Int = 0xFF9C580C.toInt()

enum class AttachmentKind {
    IMAGE,
    SKETCH,
    VOICE,
}

enum class NoteSortOrder {
    UPDATED_DESC,
    CREATED_DESC,
    TITLE_ASC,
}

enum class NoteFilterMode {
    ALL,
    PINNED,
    ARCHIVED,
    TRASH,
    LOCKED,
}

data class Notebook(
    val id: Long = 0L,
    val name: String,
    val colorArgb: Int = DEFAULT_NOTEBOOK_COLOR_ARGB,
    val isDefault: Boolean = false,
    val createdAtMillis: Long = 0L,
)

data class NoteItem(
    val id: Long = 0L,
    val uid: String,
    val notebookId: Long,
    val title: String,
    val contentMarkdown: String,
    val tags: List<String> = emptyList(),
    val colorArgb: Int = 0,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isTrashed: Boolean = false,
    val isLocked: Boolean = false,
    val hasEncryptedPayload: Boolean = false,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val trashedAtMillis: Long? = null,
)

data class NoteRevision(
    val id: Long = 0L,
    val noteId: Long,
    val title: String,
    val contentMarkdown: String,
    val createdAtMillis: Long,
)

data class NoteAttachment(
    val id: Long = 0L,
    val noteId: Long,
    val kind: AttachmentKind,
    val relativePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMillis: Long? = null,
    val createdAtMillis: Long = 0L,
)

data class NoteBacklink(
    val sourceNoteId: Long,
    val sourceTitle: String,
    val targetTitle: String,
    val excerpt: String = "",
)

data class NoteGraphNode(
    val noteId: Long,
    val title: String,
    val linkCount: Int,
)

data class NoteGraphEdge(
    val fromNoteId: Long,
    val toNoteId: Long,
    val colorArgb: Int = 0,
    val relationLabel: String = "",
)

data class NoteGraph(
    val nodes: List<NoteGraphNode>,
    val edges: List<NoteGraphEdge>,
)
