package team.pharos.notes.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import java.util.Locale
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.core.NoteItem

internal fun filterArchiveTabNotes(
    archivedNotes: List<NoteItem>,
    searchQuery: String,
    selectedTag: String?
): List<NoteItem> {
    val queryTokens = searchQuery.trim()
        .split(whitespaceRunRegex)
        .filter { it.isNotEmpty() }
    val normalizedTag = selectedTag?.trim()?.removePrefix("#")?.trim()
        ?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
    return archivedNotes.filter { note ->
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
}

internal class NotesListReorderController(private val haptics: PharosHaptics) {
    var draggedSectionKey by mutableStateOf<String?>(null)
        private set
    var draggedNoteId by mutableStateOf<Long?>(null)
        private set
    var dragOffsetY by mutableFloatStateOf(0f)
        private set
    var localOrderBySection by mutableStateOf<Map<String, List<Long>>>(emptyMap())
        private set

    internal var sections: NotesListSections = NotesListSections(emptyList(), emptyList(), false)
    internal var canManualReorder: Boolean = false
    internal var onReorderNotes: (List<Long>) -> Unit = {}

    fun draggedNoteIdFor(sectionKey: String): Long? =
        if (draggedSectionKey == sectionKey) draggedNoteId else null

    fun reset() {
        localOrderBySection = emptyMap()
        draggedSectionKey = null
        draggedNoteId = null
        dragOffsetY = 0f
    }

    private fun commitSectionOrder(sectionKey: String, orderedSectionIds: List<Long>) {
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
        onReorderNotes(fullOrder)
    }

    fun moveNoteByDelta(sectionKey: String, sectionNotes: List<NoteItem>, noteId: Long, delta: Int) {
        val nextIds = moveNoteIdByDelta(sectionNotes.map { it.id }, noteId, delta) ?: return
        haptics.tick()
        commitSectionOrder(sectionKey, nextIds)
    }

    fun startDrag(sectionKey: String, sectionNotes: List<NoteItem>, noteId: Long) {
        if (!canManualReorder) return
        haptics.tick()
        draggedSectionKey = sectionKey
        draggedNoteId = noteId
        dragOffsetY = 0f
        localOrderBySection = mapOf(sectionKey to sectionNotes.map { it.id })
    }

    fun dragDelta(sectionKey: String, noteId: Long, deltaY: Float, cardHeightPx: Float) {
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

    fun endDrag(sectionKey: String, originalSectionNotes: List<NoteItem>) {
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

    fun cancelDrag() {
        reset()
    }
}

@Composable
internal fun rememberNotesListReorderController(
    effectiveNotes: List<NoteItem>,
    sections: NotesListSections,
    canManualReorder: Boolean,
    haptics: PharosHaptics,
    onReorderNotes: (List<Long>) -> Unit
): NotesListReorderController {
    val controller = remember(haptics) { NotesListReorderController(haptics) }
    controller.sections = sections
    controller.canManualReorder = canManualReorder
    controller.onReorderNotes = onReorderNotes
    LaunchedEffect(effectiveNotes, canManualReorder) {
        controller.reset()
    }
    return controller
}

@Composable
internal fun NotePermanentDeleteDialog(
    target: NoteItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val displayTitle = target.title.trim().ifEmpty {
        stringResource(R.string.notes_list_untitled)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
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
                onClick = onConfirm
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
                onClick = onDismiss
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
