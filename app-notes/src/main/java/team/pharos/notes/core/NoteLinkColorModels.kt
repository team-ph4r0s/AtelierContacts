package team.pharos.notes.core

import java.util.Locale

const val MAX_EDGE_RELATION_LABEL_LENGTH: Int = 24

enum class NoteLinkColorPreset(
    val key: String,
    val colorArgb: Int,
    val labelEn: String,
    val labelRu: String,
) {
    SLATE("slate", 0xFF64748B.toInt(), "Default", "Обычный"),
    COBALT("cobalt", 0xFF1D5BD6.toInt(), "Contact", "Контакт"),
    EMERALD("emerald", 0xFF0B7550.toInt(), "Project", "Проект"),
    AMBER("amber", 0xFF9C580C.toInt(), "Idea", "Идея"),
    TEAL("teal", 0xFF0B7A8C.toInt(), "Task", "Задача"),
    INDIGO("indigo", 0xFF3B4FD8.toInt(), "Reference", "Справка"),
    ROSE("rose", 0xFFC23B5A.toInt(), "Important", "Важное");

    fun label(isRussian: Boolean): String = if (isRussian) labelRu else labelEn

    companion object {
        fun fromKey(key: String?): NoteLinkColorPreset? {
            if (key.isNullOrBlank()) return null
            val normalized = key.trim().lowercase(Locale.ROOT)
            return entries.firstOrNull { it.key == normalized }
        }

        fun fromColorArgb(colorArgb: Int): NoteLinkColorPreset? =
            if (colorArgb == 0) null else entries.firstOrNull { it.colorArgb == colorArgb }
    }
}

enum class NoteLinkColorMode {
    CUSTOM_OR_TAG,
    BY_TAG,
    BY_NOTEBOOK,
    DIRECTION;

    fun label(isRussian: Boolean): String = when (this) {
        CUSTOM_OR_TAG -> if (isRussian) "Авто" else "Auto"
        BY_TAG -> if (isRussian) "По тегу" else "By Tag"
        BY_NOTEBOOK -> if (isRussian) "По блокноту" else "By Notebook"
        DIRECTION -> if (isRussian) "Направление" else "Direction"
    }

    companion object {
        fun fromNameOrDefault(raw: String?): NoteLinkColorMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: CUSTOM_OR_TAG
    }
}

data class NoteEdgeStyle(
    val colorArgb: Int = 0,
    val relationLabel: String = "",
) {
    val isEmpty: Boolean
        get() = colorArgb == 0 && relationLabel.isBlank()
}

data class NoteLinkColorState(
    val mode: NoteLinkColorMode = NoteLinkColorMode.CUSTOM_OR_TAG,
    val edgeStyles: Map<String, NoteEdgeStyle> = emptyMap(),
    val tagColors: Map<String, Int> = emptyMap(),
) {
    val isDefault: Boolean
        get() = mode == NoteLinkColorMode.CUSTOM_OR_TAG &&
            edgeStyles.isEmpty() &&
            tagColors.isEmpty()
}

val DEFAULT_LINK_TAG_COLORS: Map<String, Int> = linkedMapOf(
    "contact" to NoteLinkColorPreset.COBALT.colorArgb,
    "call" to NoteLinkColorPreset.TEAL.colorArgb,
    "sms" to NoteLinkColorPreset.INDIGO.colorArgb,
    "event" to NoteLinkColorPreset.EMERALD.colorArgb,
)

fun canonicalEdgeKey(fromId: Long, toId: Long): String = "$fromId->$toId"

fun uidEdgeKey(fromUid: String, toUid: String): String = "${fromUid.trim()}->${toUid.trim()}"

fun preferredEdgeKey(
    fromNoteId: Long,
    toNoteId: Long,
    fromUid: String?,
    toUid: String?,
): String {
    val cleanFrom = fromUid?.trim().orEmpty()
    val cleanTo = toUid?.trim().orEmpty()
    return if (cleanFrom.isNotEmpty() && cleanTo.isNotEmpty()) {
        uidEdgeKey(cleanFrom, cleanTo)
    } else {
        canonicalEdgeKey(fromNoteId, toNoteId)
    }
}

fun edgeLookupKeys(
    fromNoteId: Long,
    toNoteId: Long,
    fromUid: String?,
    toUid: String?,
): List<String> {
    val keys = ArrayList<String>(2)
    val cleanFrom = fromUid?.trim().orEmpty()
    val cleanTo = toUid?.trim().orEmpty()
    if (cleanFrom.isNotEmpty() && cleanTo.isNotEmpty()) {
        keys.add(uidEdgeKey(cleanFrom, cleanTo))
    }
    keys.add(canonicalEdgeKey(fromNoteId, toNoteId))
    return keys
}

fun normalizeLinkTag(raw: String): String =
    raw.trim().removePrefix("#").trim().lowercase(Locale.ROOT)

fun sanitizeRelationLabel(raw: String): String {
    val cleaned = buildString(raw.length) {
        for (ch in raw) {
            if (ch == '\r' || ch == '\n' || ch == '\t' || ch < ' ' || ch == '\u007F') {
                append(' ')
            } else {
                append(ch)
            }
        }
    }
    return cleaned.trim().take(MAX_EDGE_RELATION_LABEL_LENGTH)
}

fun parseDeepLinkTags(rawTags: String?, rawLabel: String? = null): List<String> {
    val merged = LinkedHashSet<String>()
    if (!rawTags.isNullOrBlank()) {
        for (part in rawTags.split(',')) {
            val normalized = normalizeLinkTag(part)
            if (normalized.isNotEmpty()) {
                merged.add(normalized)
            }
        }
    }
    if (!rawLabel.isNullOrBlank()) {
        val normalizedLabel = normalizeLinkTag(rawLabel)
        if (normalizedLabel.isNotEmpty()) {
            merged.add(normalizedLabel)
        }
    }
    return merged.toList()
}

fun findCustomEdgeStyle(
    fromNoteId: Long,
    toNoteId: Long,
    customEdgeStyles: Map<String, NoteEdgeStyle>,
    sourceUid: String? = null,
    targetUid: String? = null,
): NoteEdgeStyle? {
    if (customEdgeStyles.isEmpty()) return null
    val cleanFrom = sourceUid?.trim().orEmpty()
    val cleanTo = targetUid?.trim().orEmpty()
    if (cleanFrom.isNotEmpty() && cleanTo.isNotEmpty()) {
        customEdgeStyles[uidEdgeKey(cleanFrom, cleanTo)]?.let { return it }
    }
    return customEdgeStyles[canonicalEdgeKey(fromNoteId, toNoteId)]
}

private fun resolveTagColor(
    sourceTags: List<String>,
    targetTags: List<String>,
    tagColors: Map<String, Int>,
): Int {
    if (tagColors.isEmpty()) return 0
    val normalizedSource = sourceTags.map(::normalizeLinkTag).filter { it.isNotEmpty() }
    val normalizedTarget = targetTags.map(::normalizeLinkTag).filter { it.isNotEmpty() }
    if (normalizedSource.isEmpty() && normalizedTarget.isEmpty()) return 0

    // Prefer a shared tag when both notes carry it, then target tags, then source tags.
    val sourceSet = normalizedSource.toHashSet()
    for (tag in normalizedTarget) {
        if (tag in sourceSet) {
            val color = tagColors[tag] ?: 0
            if (color != 0) return color
        }
    }
    for (tag in normalizedTarget) {
        val color = tagColors[tag] ?: 0
        if (color != 0) return color
    }
    for (tag in normalizedSource) {
        val color = tagColors[tag] ?: 0
        if (color != 0) return color
    }
    return 0
}

fun resolveEdgeStyle(
    edge: NoteGraphEdge,
    sourceTags: List<String> = emptyList(),
    targetTags: List<String> = emptyList(),
    sourceNotebookColor: Int = 0,
    customEdgeStyles: Map<String, NoteEdgeStyle> = emptyMap(),
    tagColors: Map<String, Int> = emptyMap(),
    mode: NoteLinkColorMode = NoteLinkColorMode.CUSTOM_OR_TAG,
    sourceUid: String? = null,
    targetUid: String? = null,
    directionColorArgb: Int = 0,
): NoteEdgeStyle {
    val custom = findCustomEdgeStyle(
        fromNoteId = edge.fromNoteId,
        toNoteId = edge.toNoteId,
        customEdgeStyles = customEdgeStyles,
        sourceUid = sourceUid,
        targetUid = targetUid,
    )
    val resolvedLabel = custom?.relationLabel?.takeIf { it.isNotBlank() } ?: edge.relationLabel
    val resolvedColor = when (mode) {
        NoteLinkColorMode.CUSTOM_OR_TAG -> when {
            custom != null && custom.colorArgb != 0 -> custom.colorArgb
            edge.colorArgb != 0 -> edge.colorArgb
            else -> resolveTagColor(sourceTags, targetTags, tagColors)
        }

        NoteLinkColorMode.BY_TAG -> resolveTagColor(sourceTags, targetTags, tagColors)

        NoteLinkColorMode.BY_NOTEBOOK -> sourceNotebookColor

        NoteLinkColorMode.DIRECTION -> directionColorArgb
    }
    return NoteEdgeStyle(colorArgb = resolvedColor, relationLabel = resolvedLabel)
}

fun resolveWikilinkColorArgb(
    targetTitle: String,
    sourceNoteId: Long,
    sourceUid: String?,
    sourceTags: List<String>,
    sourceNotebookColor: Int,
    allNotes: List<NoteItem>,
    linkColorState: NoteLinkColorState,
): Int {
    val key = targetTitle.trim().lowercase(Locale.ROOT)
    if (key.isEmpty()) return 0
    val targetNote = allNotes.firstOrNull {
        !it.isTrashed && it.title.trim().lowercase(Locale.ROOT) == key
    } ?: return 0

    val resolved = resolveEdgeStyle(
        edge = NoteGraphEdge(fromNoteId = sourceNoteId, toNoteId = targetNote.id),
        sourceTags = sourceTags,
        targetTags = targetNote.tags,
        sourceNotebookColor = sourceNotebookColor,
        customEdgeStyles = linkColorState.edgeStyles,
        tagColors = linkColorState.tagColors,
        mode = linkColorState.mode,
        sourceUid = sourceUid,
        targetUid = targetNote.uid,
        directionColorArgb = NoteLinkColorPreset.AMBER.colorArgb,
    )
    return resolved.colorArgb
}
