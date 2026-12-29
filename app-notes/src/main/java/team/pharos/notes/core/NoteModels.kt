package team.pharos.notes.core

import java.util.Locale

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
    MANUAL,
}

enum class NotePaperStyle {
    PLAIN,
    LINED,
    GRID,
    DOTS,
    WARM_PAPER,
    SLATE_PAPER;

    companion object {
        fun fromStorage(raw: String?): NotePaperStyle {
            val normalized = raw?.trim()?.uppercase(Locale.ROOT) ?: return PLAIN
            if (normalized.isEmpty()) return PLAIN
            return entries.firstOrNull { it.name == normalized } ?: PLAIN
        }
    }
}

enum class NoteFontStyle {
    DEFAULT,
    SERIF,
    MONO,
    ROUNDED;

    companion object {
        fun fromStorage(raw: String?): NoteFontStyle {
            val normalized = raw?.trim()?.uppercase(Locale.ROOT) ?: return DEFAULT
            if (normalized.isEmpty()) return DEFAULT
            return entries.firstOrNull { it.name == normalized } ?: DEFAULT
        }
    }
}

object NoteBadgeCatalog {
    const val KEY_BOOKMARK: String = "bookmark"
    const val KEY_STAR: String = "star"
    const val KEY_BOLT: String = "bolt"
    const val KEY_LIGHTBULB: String = "lightbulb"
    const val KEY_WORK: String = "work"
    const val KEY_HOME: String = "home"
    const val KEY_SCHOOL: String = "school"
    const val KEY_FAVORITE: String = "favorite"
    const val KEY_SHOPPING: String = "shopping"
    const val KEY_FLIGHT: String = "flight"
    const val KEY_FITNESS: String = "fitness"
    const val KEY_MUSIC: String = "music"

    val keys: List<String> = listOf(
        KEY_BOOKMARK,
        KEY_STAR,
        KEY_BOLT,
        KEY_LIGHTBULB,
        KEY_WORK,
        KEY_HOME,
        KEY_SCHOOL,
        KEY_FAVORITE,
        KEY_SHOPPING,
        KEY_FLIGHT,
        KEY_FITNESS,
        KEY_MUSIC,
    )

    private val keySet: Set<String> = keys.toSet()

    private val labelsEn: Map<String, String> = mapOf(
        KEY_BOOKMARK to "Bookmark",
        KEY_STAR to "Star",
        KEY_BOLT to "Quick",
        KEY_LIGHTBULB to "Idea",
        KEY_WORK to "Work",
        KEY_HOME to "Home",
        KEY_SCHOOL to "Study",
        KEY_FAVORITE to "Favorite",
        KEY_SHOPPING to "Shopping",
        KEY_FLIGHT to "Travel",
        KEY_FITNESS to "Fitness",
        KEY_MUSIC to "Music",
    )

    private val labelsRu: Map<String, String> = mapOf(
        KEY_BOOKMARK to "Закладка",
        KEY_STAR to "Важное",
        KEY_BOLT to "Быстрое",
        KEY_LIGHTBULB to "Идея",
        KEY_WORK to "Работа",
        KEY_HOME to "Дом",
        KEY_SCHOOL to "Учёба",
        KEY_FAVORITE to "Избранное",
        KEY_SHOPPING to "Покупки",
        KEY_FLIGHT to "Поездки",
        KEY_FITNESS to "Спорт",
        KEY_MUSIC to "Музыка",
    )

    fun isValidKey(key: String): Boolean = key in keySet

    fun normalizeKey(key: String?): String {
        val candidate = key?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (candidate in keySet) candidate else ""
    }

    fun labelFor(key: String, isRussian: Boolean): String {
        val normalized = normalizeKey(key)
        if (normalized.isEmpty()) return ""
        return if (isRussian) {
            labelsRu[normalized].orEmpty()
        } else {
            labelsEn[normalized].orEmpty()
        }
    }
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
    val reminderAtMillis: Long? = null,
    val manualSortOrder: Int = 0,
    val paperStyle: NotePaperStyle = NotePaperStyle.PLAIN,
    val fontStyle: NoteFontStyle = NoteFontStyle.DEFAULT,
    val badgeKey: String = "",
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

private data class MarkdownLineSegment(
    val content: String,
    val ending: String,
)

private val CHECKLIST_LINE_REGEX =
    Regex("""^[ \t]*(?:[-*+][ \t]+)?\[[ xX]](?:[ \t]+.*|[ \t]*)$""")

private val CODE_FENCE_OPEN_REGEX =
    Regex("""^[ \t]*(`{3,}|~{3,}).*$""")

private fun splitMarkdownLineSegments(markdown: String): List<MarkdownLineSegment> {
    if (markdown.isEmpty()) return emptyList()
    val segments = ArrayList<MarkdownLineSegment>()
    var lineStart = 0
    var i = 0
    val len = markdown.length
    while (i < len) {
        val ch = markdown[i]
        if (ch == '\r' || ch == '\n') {
            val content = markdown.substring(lineStart, i)
            val ending = if (ch == '\r' && i + 1 < len && markdown[i + 1] == '\n') {
                i += 2
                "\r\n"
            } else {
                i += 1
                ch.toString()
            }
            segments.add(MarkdownLineSegment(content = content, ending = ending))
            lineStart = i
        } else {
            i++
        }
    }
    if (lineStart < len) {
        segments.add(MarkdownLineSegment(content = markdown.substring(lineStart), ending = ""))
    }
    return segments
}

private fun findChecklistSegmentIndices(segments: List<MarkdownLineSegment>): List<Int> {
    val indices = ArrayList<Int>()
    var activeFenceChar: Char? = null
    var activeFenceLen = 0
    for (i in segments.indices) {
        val line = segments[i].content
        if (activeFenceChar != null) {
            val trimmed = line.trimStart(' ', '\t')
            var count = 0
            while (count < trimmed.length && trimmed[count] == activeFenceChar) {
                count++
            }
            if (count >= activeFenceLen && trimmed.substring(count).all { it == ' ' || it == '\t' }) {
                activeFenceChar = null
                activeFenceLen = 0
            }
            continue
        }
        val fenceMatch = CODE_FENCE_OPEN_REGEX.matchEntire(line)
        if (fenceMatch != null) {
            val marker = fenceMatch.groupValues[1]
            activeFenceChar = marker[0]
            activeFenceLen = marker.length
            continue
        }
        if (CHECKLIST_LINE_REGEX.matches(line)) {
            indices.add(i)
        }
    }
    return indices
}

/**
 * Reorders checklist lines (`[ ]` / `[x]`) inside [markdown] without altering non-checklist lines,
 * fenced code blocks, or original line endings.
 *
 * Returns [markdown] unchanged if there are fewer than 2 checklist items, if [fromChecklistIndex]
 * is out of bounds, or if clamping [toChecklistIndex] into `0 until checklistCount` yields the
 * same position as [fromChecklistIndex].
 */
fun moveChecklistLine(
    markdown: String,
    fromChecklistIndex: Int,
    toChecklistIndex: Int,
): String {
    if (markdown.isEmpty()) return markdown
    val segments = splitMarkdownLineSegments(markdown)
    val checklistIndices = findChecklistSegmentIndices(segments)
    if (checklistIndices.size < 2) return markdown
    if (fromChecklistIndex !in checklistIndices.indices) return markdown

    val targetIndex = toChecklistIndex.coerceIn(0, checklistIndices.lastIndex)
    if (targetIndex == fromChecklistIndex) return markdown

    val reorderedContents = ArrayList<String>(checklistIndices.size)
    for (segmentIdx in checklistIndices) {
        reorderedContents.add(segments[segmentIdx].content)
    }
    val moved = reorderedContents.removeAt(fromChecklistIndex)
    reorderedContents.add(targetIndex, moved)

    val updatedBySegment = HashMap<Int, String>(checklistIndices.size)
    for (i in checklistIndices.indices) {
        updatedBySegment[checklistIndices[i]] = reorderedContents[i]
    }

    val out = StringBuilder(markdown.length)
    for (i in segments.indices) {
        val segment = segments[i]
        out.append(updatedBySegment[i] ?: segment.content)
        out.append(segment.ending)
    }
    return out.toString()
}

/**
 * Assigns deterministic `0..N-1` manual sort indices to valid unique positive note IDs,
 * preserving first-occurrence order and skipping non-positive (`<= 0`) or duplicate IDs.
 */
fun computeManualSortUpdates(orderedNoteIds: List<Long>): List<Pair<Long, Int>> {
    if (orderedNoteIds.isEmpty()) return emptyList()
    val seen = LinkedHashSet<Long>(orderedNoteIds.size)
    val updates = ArrayList<Pair<Long, Int>>(orderedNoteIds.size)
    for (noteId in orderedNoteIds) {
        if (noteId > 0L && seen.add(noteId)) {
            updates.add(noteId to updates.size)
        }
    }
    return updates
}
