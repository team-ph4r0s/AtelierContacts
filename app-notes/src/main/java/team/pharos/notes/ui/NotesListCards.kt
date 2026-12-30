package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.ChecklistStats
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.WikilinkParser

private val ActionIconSize = 18.dp
private val SelectedBorderWidth = 1.5.dp

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun NoteListCard(
    note: NoteItem,
    filterMode: NoteFilterMode,
    searchQuery: String = "",
    selectedTag: String?,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    dateFormatters: NoteDateFormatters,
    nowMillis: Long = System.currentTimeMillis(),
    isRussianLocale: Boolean = false,
    showManualReorderControls: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    isDragged: Boolean = false,
    dragTranslationY: Float = 0f,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onTagClick: (String) -> Unit,
    onTogglePin: () -> Unit,
    onArchiveNote: () -> Unit,
    onTrashNote: () -> Unit,
    onRestoreNote: () -> Unit,
    onRequestPermanentDelete: () -> Unit,
    onToggleSelection: () -> Unit,
    onToggleChecklistLine: (Int) -> Unit = {},
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onDragStart: () -> Unit = {},
    onDragDelta: (deltaY: Float, cardHeightPx: Float) -> Unit = { _, _ -> },
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {},
    compactMode: Boolean = false
) {
    val isEncrypted = note.isLocked || note.hasEncryptedPayload
    val isSearching = searchQuery.isNotBlank()
    val allChecklistItems = remember(note.contentMarkdown, isEncrypted) {
        if (isEncrypted) emptyList()
        else extractCardChecklistItems(note.contentMarkdown, maxItems = Int.MAX_VALUE)
    }
    val visibleChecklistItems = remember(allChecklistItems) {
        allChecklistItems.take(MAX_CARD_CHECKLIST_ITEMS)
    }
    val checklistOverflowCount = (allChecklistItems.size - visibleChecklistItems.size).coerceAtLeast(0)
    val visibleChecklistHasSearchMatch = remember(visibleChecklistItems, searchQuery) {
        if (searchQuery.isBlank() || visibleChecklistItems.isEmpty()) {
            false
        } else {
            visibleChecklistItems.any { item ->
                findSearchHighlightRanges(item.text, searchQuery).isNotEmpty()
            }
        }
    }
    val snippetMaxChars = if (compactMode) COMPACT_SEARCH_SNIPPET_MAX_CHARS else SEARCH_SNIPPET_MAX_CHARS
    val snippetResult = remember(
        note.contentMarkdown,
        isEncrypted,
        visibleChecklistItems.isNotEmpty(),
        visibleChecklistHasSearchMatch,
        searchQuery,
        snippetMaxChars
    ) {
        when {
            isEncrypted -> "" to emptyList()
            visibleChecklistItems.isNotEmpty() -> {
                if (searchQuery.isNotBlank() && !visibleChecklistHasSearchMatch) {
                    val rawSearchText = buildSearchSnippetSource(note.contentMarkdown, searchQuery)
                    val highlighted = buildHighlightedSnippet(
                        rawSnippet = rawSearchText,
                        query = searchQuery,
                        maxChars = snippetMaxChars
                    )
                    if (highlighted.second.isNotEmpty()) highlighted else ("" to emptyList())
                } else {
                    "" to emptyList()
                }
            }
            searchQuery.isNotBlank() -> {
                val rawSearchText = buildSearchSnippetSource(note.contentMarkdown, searchQuery)
                buildHighlightedSnippet(
                    rawSnippet = rawSearchText,
                    query = searchQuery,
                    maxChars = snippetMaxChars
                )
            }
            else -> buildMarkdownSnippet(note.contentMarkdown) to emptyList()
        }
    }
    val snippet = snippetResult.first
    val snippetHighlightRanges = snippetResult.second
    val checklistStats = remember(note.contentMarkdown, isEncrypted) {
        if (isEncrypted) ChecklistStats(checked = 0, total = 0)
        else WikilinkParser.countChecklist(note.contentMarkdown)
    }
    val timestampMillis = if (filterMode == NoteFilterMode.TRASH) {
        note.trashedAtMillis ?: note.updatedAtMillis.takeIf { it > 0L } ?: note.createdAtMillis
    } else {
        note.updatedAtMillis.takeIf { it > 0L } ?: note.createdAtMillis
    }
    val formattedDate = remember(timestampMillis, dateFormatters) {
        formatNoteTimestamp(timestampMillis, dateFormatters)
    }

    val isDark = PharosTheme.colors.isDark
    val cardShape = NoteCardShape
    val baseCardSurface = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val selectedContainerColor = PharosTheme.colors.accentSoft
    val accentInkColor = PharosTheme.colors.accentInk
    val hasColorTint = note.colorArgb != 0
    val containerColor = remember(
        isSelected,
        hasColorTint,
        note.colorArgb,
        isDark,
        baseCardSurface,
        selectedContainerColor
    ) {
        when {
            isSelected -> selectedContainerColor
            hasColorTint -> {
                val tintAlpha = if (isDark) NOTE_TINT_DARK_ALPHA else NOTE_TINT_LIGHT_ALPHA
                Color(note.colorArgb).copy(alpha = tintAlpha).compositeOver(baseCardSurface)
            }
            else -> baseCardSurface
        }
    }
    val highlightBg = remember(
        isDark,
        isSelected,
        hasColorTint,
        primaryColor,
        selectedContainerColor,
        containerColor
    ) {
        if (!isSelected && !hasColorTint) {
            selectedContainerColor
        } else {
            primaryColor.copy(
                alpha = if (isDark) SEARCH_HIGHLIGHT_DARK_ALPHA else SEARCH_HIGHLIGHT_LIGHT_ALPHA
            ).compositeOver(containerColor)
        }
    }
    val highlightColor = if (!isSelected && !hasColorTint) {
        accentInkColor
    } else {
        onSurfaceColor
    }
    val highlightStyle = remember(highlightBg, highlightColor) {
        SpanStyle(
            background = highlightBg,
            color = highlightColor,
            fontWeight = FontWeight.SemiBold
        )
    }
    val border = when {
        isSelected || isDragged -> BorderStroke(SelectedBorderWidth, primaryColor)
        hasColorTint -> BorderStroke(
            HairlineBorderWidth,
            Color(note.colorArgb).copy(
                alpha = if (isDark) TINTED_BORDER_DARK_ALPHA else TINTED_BORDER_LIGHT_ALPHA
            )
        )
        else -> BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline)
    }
    val isTintedCard = hasColorTint && !isSelected
    val hasColorRail = hasColorTint
    val trimmedTitle = remember(note.title) { note.title.trim() }
    val hasTitle = trimmedTitle.isNotEmpty()
    val untitledLabel = stringResource(R.string.notes_list_untitled)
    val titleDisplayText = if (hasTitle) trimmedTitle else untitledLabel
    val titleHighlightRanges = remember(trimmedTitle, hasTitle, searchQuery) {
        if (hasTitle && searchQuery.isNotBlank()) {
            findSearchHighlightRanges(trimmedTitle, searchQuery)
        } else {
            emptyList()
        }
    }
    val highlightedTitle = remember(titleDisplayText, titleHighlightRanges, highlightStyle) {
        buildHighlightedAnnotatedString(titleDisplayText, titleHighlightRanges, highlightStyle)
    }
    val highlightedSnippet = remember(snippet, snippetHighlightRanges, highlightStyle) {
        buildHighlightedAnnotatedString(snippet, snippetHighlightRanges, highlightStyle)
    }
    val activeReminderMillis = note.reminderAtMillis?.takeIf { it > nowMillis }
    val hasVisibleBadge = !isEncrypted && note.badgeKey.isNotEmpty()
    val cardFontFamily = remember(isEncrypted, note.fontStyle) {
        if (isEncrypted || note.fontStyle == NoteFontStyle.DEFAULT) {
            null
        } else {
            note.fontStyle.toFontFamily()
        }
    }
    val showMetadataRow = activeReminderMillis != null ||
        hasVisibleBadge ||
        (!isEncrypted && (checklistStats.total > 0 || note.tags.isNotEmpty())) ||
        formattedDate.isNotEmpty()

    var overflowExpanded by remember { mutableStateOf(false) }
    var cardHeightPx by remember { mutableFloatStateOf(0f) }
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragDelta by rememberUpdatedState(onDragDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)

    Surface(
        shape = cardShape,
        color = containerColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragged) 1f else 0f)
            .graphicsLayer {
                translationY = if (isDragged) dragTranslationY else 0f
                val scale = if (isDragged) CARD_DRAG_SCALE else 1f
                scaleX = scale
                scaleY = scale
            }
            .onSizeChanged { cardHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .clip(cardShape)
            .semantics { this.selected = isSelected }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            if (hasColorRail) {
                Box(
                    modifier = Modifier
                        .width(ColorRailWidth)
                        .fillMaxHeight()
                        .background(Color(note.colorArgb))
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = PharosSpacing.md,
                        end = if (isSelectionMode) PharosSpacing.md else PharosSpacing.xxs,
                        top = PharosSpacing.sm,
                        bottom = PharosSpacing.sm
                    ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isSelectionMode) {
                        SelectionIndicator(
                            isSelected = isSelected,
                            modifier = Modifier.padding(end = PharosSpacing.sm)
                        )
                    }

                    Text(
                        text = highlightedTitle,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (hasTitle) FontWeight.SemiBold else FontWeight.Medium,
                            fontFamily = cardFontFamily ?: MaterialTheme.typography.titleMedium.fontFamily
                        ),
                        color = if (hasTitle) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = if (compactMode) 3 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = if (compactMode && !isSelectionMode) PharosSpacing.xs else 0.dp)
                    )

                    if (!isSelectionMode) {
                        if (filterMode == NoteFilterMode.TRASH) {
                            IconButton(
                                onClick = onRestoreNote,
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestoreFromTrash,
                                    contentDescription = stringResource(R.string.notes_list_action_restore),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                            }
                            if (!compactMode) {
                                IconButton(
                                    onClick = onRequestPermanentDelete,
                                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteForever,
                                        contentDescription = stringResource(R.string.notes_list_action_delete_permanently),
                                        tint = PharosTheme.colors.danger,
                                        modifier = Modifier.size(ActionIconSize)
                                    )
                                }
                            }
                        } else {
                            if (!compactMode) {
                                IconButton(
                                    onClick = onTogglePin,
                                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = if (note.isPinned) {
                                            Icons.Rounded.PushPin
                                        } else {
                                            Icons.Outlined.PushPin
                                        },
                                        contentDescription = stringResource(
                                            if (note.isPinned) {
                                                R.string.notes_list_action_unpin
                                            } else {
                                                R.string.notes_list_action_pin
                                            }
                                        ),
                                        tint = if (note.isPinned) {
                                            PharosTheme.colors.accentInk
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(ActionIconSize)
                                    )
                                }
                            } else if (note.isPinned) {
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = null,
                                    tint = PharosTheme.colors.accentInk,
                                    modifier = Modifier
                                        .padding(end = 2.dp)
                                        .size(SmallIconSize)
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { overflowExpanded = true },
                                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.notes_list_action_more),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(ActionIconSize)
                                    )
                                }
                                DropdownMenu(
                                    expanded = overflowExpanded,
                                    onDismissRequest = { overflowExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(
                                                    if (note.isPinned) {
                                                        R.string.notes_list_action_unpin
                                                    } else {
                                                        R.string.notes_list_action_pin
                                                    }
                                                ),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (note.isPinned) {
                                                    Icons.Rounded.PushPin
                                                } else {
                                                    Icons.Outlined.PushPin
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onTogglePin()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(
                                                    if (note.isArchived) {
                                                        R.string.notes_list_action_unarchive
                                                    } else {
                                                        R.string.notes_list_action_archive
                                                    }
                                                ),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (note.isArchived) {
                                                    Icons.Rounded.Unarchive
                                                } else {
                                                    Icons.Rounded.Archive
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onArchiveNote()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.notes_list_action_select),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onToggleSelection()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.notes_list_action_trash),
                                                color = PharosTheme.colors.danger,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = null,
                                                tint = PharosTheme.colors.danger,
                                                modifier = Modifier.size(ActionIconSize)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onTrashNote()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (isEncrypted) {
                    Row(
                        modifier = Modifier.padding(end = PharosSpacing.sm, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(SmallIconSize)
                        )
                        Text(
                            text = stringResource(R.string.notes_list_encrypted_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else if (visibleChecklistItems.isNotEmpty()) {
                    CardChecklistPreview(
                        items = visibleChecklistItems,
                        overflowCount = checklistOverflowCount,
                        interactive = !isSelectionMode && filterMode != NoteFilterMode.TRASH,
                        searchQuery = searchQuery,
                        highlightStyle = highlightStyle,
                        onToggleLine = onToggleChecklistLine
                    )
                    if (isSearching && snippet.isNotEmpty()) {
                        Text(
                            text = highlightedSnippet,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = cardFontFamily ?: MaterialTheme.typography.bodySmall.fontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (compactMode) 3 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(end = PharosSpacing.sm, top = 2.dp)
                        )
                    }
                } else if (snippet.isNotEmpty()) {
                    Text(
                        text = highlightedSnippet,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = cardFontFamily ?: MaterialTheme.typography.bodyMedium.fontFamily
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (compactMode) 6 else if (isSearching) 4 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = PharosSpacing.sm)
                    )
                }

                if (showMetadataRow) {
                    val stackMetadata = compactMode ||
                        LocalConfiguration.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
                    val hasBadges = activeReminderMillis != null ||
                        hasVisibleBadge ||
                        (!isEncrypted && (checklistStats.total > 0 || note.tags.isNotEmpty()))
                    val badgesContent: @Composable (Modifier) -> Unit = { flowModifier ->
                        FlowRow(
                            modifier = flowModifier,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (hasVisibleBadge) {
                                NoteBadgeChip(
                                    badgeKey = note.badgeKey,
                                    isRussian = isRussianLocale
                                )
                            }
                            if (activeReminderMillis != null) {
                                ReminderBadge(
                                    triggerAtMillis = activeReminderMillis,
                                    isEncrypted = isEncrypted,
                                    isTintedCard = isTintedCard,
                                    dateFormatters = dateFormatters
                                )
                            }
                            if (!isEncrypted && checklistStats.total > 0) {
                                ChecklistBadge(
                                    stats = checklistStats,
                                    isTintedCard = isTintedCard
                                )
                            }
                            if (!isEncrypted && note.tags.isNotEmpty()) {
                                val visibleTags = note.tags.take(MAX_VISIBLE_TAGS)
                                val remainingCount = note.tags.size - visibleTags.size
                                visibleTags.forEach { tag ->
                                    NoteTagPill(
                                        tag = tag,
                                        isActive = tag.equals(selectedTag, ignoreCase = true),
                                        isTintedCard = isTintedCard,
                                        searchQuery = searchQuery,
                                        highlightStyle = highlightStyle,
                                        onClick = {
                                            if (isSelectionMode) {
                                                onClick()
                                            } else {
                                                onTagClick(tag)
                                            }
                                        }
                                    )
                                }
                                if (remainingCount > 0) {
                                    TagOverflowPill(
                                        remainingCount = remainingCount,
                                        isTintedCard = isTintedCard
                                    )
                                }
                            }
                        }
                    }

                    if (stackMetadata) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = PharosSpacing.sm, top = PharosSpacing.xxs),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (hasBadges) {
                                badgesContent(Modifier.fillMaxWidth())
                            }
                            if (formattedDate.isNotEmpty()) {
                                Text(
                                    text = formattedDate,
                                    style = PharosTextStyles.tabularNumberCaption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = PharosSpacing.sm, top = PharosSpacing.xxs),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                        ) {
                            badgesContent(Modifier.weight(1f))
                            if (formattedDate.isNotEmpty()) {
                                Text(
                                    text = formattedDate,
                                    style = PharosTextStyles.tabularNumberCaption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (showManualReorderControls) {
                    val dragHandleDesc = stringResource(R.string.notes_list_drag_handle_cd)
                    val moveUpDesc = stringResource(R.string.notes_list_move_up)
                    val moveDownDesc = stringResource(R.string.notes_list_move_down)
                    HorizontalDivider(
                        thickness = HairlineBorderWidth,
                        color = PharosTheme.colors.hairline,
                        modifier = Modifier.padding(end = PharosSpacing.sm, top = PharosSpacing.xxs)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(PharosSpacing.minTouchTarget)
                                .pointerInput(note.id, showManualReorderControls) {
                                    detectVerticalDragGestures(
                                        onDragStart = { latestOnDragStart() },
                                        onDragEnd = { latestOnDragEnd() },
                                        onDragCancel = { latestOnDragCancel() },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            latestOnDragDelta(dragAmount, cardHeightPx)
                                        }
                                    )
                                }
                                .semantics { contentDescription = dragHandleDesc },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragHandle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = moveUpDesc,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = moveDownDesc,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
