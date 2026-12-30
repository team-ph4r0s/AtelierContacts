package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.ChecklistStats
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem

private val SelectedBorderWidth = 1.5.dp

@Composable
internal fun NoteSectionLabel(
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

internal fun LazyListScope.noteCardItems(
    notes: List<NoteItem>,
    keyPrefix: String,
    filterMode: NoteFilterMode,
    searchQuery: String,
    selectedTag: String?,
    selectedNoteIds: Set<Long>,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    nowMillis: Long,
    isRussianLocale: Boolean,
    canManualReorder: Boolean,
    draggedNoteId: Long?,
    dragOffsetY: Float,
    haptics: PharosHaptics,
    onNoteClick: (NoteItem) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onSelectTag: (String?) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchiveNote: (NoteItem) -> Unit,
    onTrashNote: (NoteItem) -> Unit,
    onRestoreNote: (NoteItem) -> Unit,
    onToggleChecklistLine: (Long, Int) -> Unit,
    onMoveNote: (noteId: Long, delta: Int) -> Unit,
    onDragStart: (noteId: Long) -> Unit,
    onDragDelta: (noteId: Long, deltaY: Float, cardHeightPx: Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onRequestPermanentDelete: (NoteItem) -> Unit
) {
    val indexByKey = HashMap<Pair<Long, String>, Int>(notes.size)
    notes.forEachIndexed { idx, item -> indexByKey[item.id to item.uid] = idx }
    val showReorder = canManualReorder && notes.size > 1
    items(
        items = notes,
        key = { "${keyPrefix}_${it.id}_${it.uid}" },
        contentType = { if (it.isLocked || it.hasEncryptedPayload) "note_locked" else "note_card" }
    ) { note ->
        val noteIndex = indexByKey[note.id to note.uid] ?: -1
        val isDragged = draggedNoteId != null && draggedNoteId == note.id
        NoteListCard(
            note = note,
            filterMode = filterMode,
            searchQuery = searchQuery,
            selectedTag = selectedTag,
            isSelected = note.id in selectedNoteIds,
            isSelectionMode = isSelectionMode,
            dateFormatters = dateFormatters,
            nowMillis = nowMillis,
            isRussianLocale = isRussianLocale,
            showManualReorderControls = showReorder,
            canMoveUp = noteIndex > 0,
            canMoveDown = noteIndex in 0 until notes.lastIndex,
            isDragged = isDragged,
            dragTranslationY = if (isDragged) dragOffsetY else 0f,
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
            },
            onMoveUp = { onMoveNote(note.id, -1) },
            onMoveDown = { onMoveNote(note.id, 1) },
            onDragStart = { onDragStart(note.id) },
            onDragDelta = { dy, cardHeightPx -> onDragDelta(note.id, dy, cardHeightPx) },
            onDragEnd = onDragEnd,
            onDragCancel = onDragCancel
        )
    }
}

internal fun LazyStaggeredGridScope.noteGridCardItems(
    notes: List<NoteItem>,
    keyPrefix: String,
    filterMode: NoteFilterMode,
    searchQuery: String,
    selectedTag: String?,
    selectedNoteIds: Set<Long>,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    nowMillis: Long,
    isRussianLocale: Boolean,
    canManualReorder: Boolean,
    draggedNoteId: Long?,
    dragOffsetY: Float,
    haptics: PharosHaptics,
    onNoteClick: (NoteItem) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onSelectTag: (String?) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchiveNote: (NoteItem) -> Unit,
    onTrashNote: (NoteItem) -> Unit,
    onRestoreNote: (NoteItem) -> Unit,
    onToggleChecklistLine: (Long, Int) -> Unit,
    onMoveNote: (noteId: Long, delta: Int) -> Unit,
    onDragStart: (noteId: Long) -> Unit,
    onDragDelta: (noteId: Long, deltaY: Float, cardHeightPx: Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onRequestPermanentDelete: (NoteItem) -> Unit
) {
    val indexByKey = HashMap<Pair<Long, String>, Int>(notes.size)
    notes.forEachIndexed { idx, item -> indexByKey[item.id to item.uid] = idx }
    val showReorder = canManualReorder && notes.size > 1
    staggeredItems(
        items = notes,
        key = { "${keyPrefix}_${it.id}_${it.uid}" },
        contentType = { if (it.isLocked || it.hasEncryptedPayload) "note_grid_locked" else "note_grid_card" }
    ) { note ->
        val noteIndex = indexByKey[note.id to note.uid] ?: -1
        val isDragged = draggedNoteId != null && draggedNoteId == note.id
        NoteListCard(
            note = note,
            filterMode = filterMode,
            searchQuery = searchQuery,
            selectedTag = selectedTag,
            isSelected = note.id in selectedNoteIds,
            isSelectionMode = isSelectionMode,
            dateFormatters = dateFormatters,
            nowMillis = nowMillis,
            isRussianLocale = isRussianLocale,
            showManualReorderControls = showReorder,
            canMoveUp = noteIndex > 0,
            canMoveDown = noteIndex in 0 until notes.lastIndex,
            isDragged = isDragged,
            dragTranslationY = if (isDragged) dragOffsetY else 0f,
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
            },
            onMoveUp = { onMoveNote(note.id, -1) },
            onMoveDown = { onMoveNote(note.id, 1) },
            onDragStart = { onDragStart(note.id) },
            onDragDelta = { dy, cardHeightPx -> onDragDelta(note.id, dy, cardHeightPx) },
            onDragEnd = onDragEnd,
            onDragCancel = onDragCancel
        )
    }
}

@Composable
internal fun CardChecklistPreview(
    items: List<CardChecklistPreviewItem>,
    overflowCount: Int,
    interactive: Boolean,
    searchQuery: String,
    highlightStyle: SpanStyle,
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
                    searchQuery = searchQuery,
                    highlightStyle = highlightStyle,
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
    searchQuery: String,
    highlightStyle: SpanStyle,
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
    val itemHighlightRanges = remember(item.text, searchQuery) {
        if (searchQuery.isNotBlank()) {
            findSearchHighlightRanges(item.text, searchQuery)
        } else {
            emptyList()
        }
    }
    val highlightedItemText = remember(item.text, itemHighlightRanges, highlightStyle) {
        buildHighlightedAnnotatedString(item.text, itemHighlightRanges, highlightStyle)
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
            text = highlightedItemText,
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
internal fun SelectionIndicator(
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
internal fun ReminderBadge(
    triggerAtMillis: Long,
    isEncrypted: Boolean,
    isTintedCard: Boolean = false,
    dateFormatters: NoteDateFormatters
) {
    val isDark = PharosTheme.colors.isDark
    val bgColor = if (isTintedCard) {
        MaterialTheme.colorScheme.surface.copy(
            alpha = if (isDark) TINTED_CHIP_DARK_ALPHA else TINTED_CHIP_LIGHT_ALPHA
        )
    } else {
        PharosTheme.colors.accentSoft
    }
    val fgColor = PharosTheme.colors.accentInk
    val label = if (isEncrypted) {
        stringResource(R.string.notes_list_reminder_masked)
    } else {
        remember(triggerAtMillis, dateFormatters) {
            formatReminderTimestamp(triggerAtMillis, dateFormatters)
        }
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
            imageVector = Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
            color = fgColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun ChecklistBadge(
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
internal fun NoteTagPill(
    tag: String,
    isActive: Boolean,
    isTintedCard: Boolean = false,
    searchQuery: String = "",
    highlightStyle: SpanStyle? = null,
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
    val tagLabel = stringResource(R.string.notes_list_tag_chip, tag)
    val tagText = remember(tagLabel, isActive, searchQuery, highlightStyle) {
        if (!isActive && searchQuery.isNotBlank() && highlightStyle != null) {
            val ranges = findSearchHighlightRanges(tagLabel, searchQuery)
            buildHighlightedAnnotatedString(tagLabel, ranges, highlightStyle)
        } else {
            AnnotatedString(tagLabel)
        }
    }

    Box(
        modifier = Modifier
            .clip(ChipShape)
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = tagText,
            style = MaterialTheme.typography.labelSmall,
            color = fgColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TagOverflowPill(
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
