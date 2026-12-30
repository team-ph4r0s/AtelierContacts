package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.Notebook

private val NotebookDotSize = 8.dp
private val FilterChipVisualHeight = 36.dp
private val FilterChipMinTouchTarget = PharosSpacing.minTouchTarget
private val FilterChipMaxWidth = 220.dp
private val FilterDividerHeight = 20.dp
private val EmptySearchIconPlateSize = 56.dp
private val EmptySearchIconSize = 26.dp
private val EmptySearchVerticalPadding = 32.dp
private val SearchQueryChipMaxWidth = 280.dp
private val ActionIconSize = 18.dp
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)

@Composable
internal fun NotesSearchAndSortBar(
    query: String,
    sortOrder: NoteSortOrder,
    useMasonryGrid: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectSortOrder: (NoteSortOrder) -> Unit,
    onToggleMasonryGrid: () -> Unit,
    onOpenOcr: (() -> Unit)? = null,
    onCreateNote: (() -> Unit)? = null
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.sm, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        PharosSearchBar(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.notes_list_search_placeholder),
            clearContentDescription = stringResource(R.string.notes_list_clear_search),
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleMasonryGrid,
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = if (useMasonryGrid) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                            contentDescription = stringResource(
                                if (useMasonryGrid) R.string.notes_list_view_list else R.string.notes_list_view_grid
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(ActionIconSize)
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { sortMenuExpanded = true },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = stringResource(R.string.notes_list_sort_menu),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false }
                        ) {
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_updated),
                                selected = sortOrder == NoteSortOrder.UPDATED_DESC,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.UPDATED_DESC)
                                }
                            )
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_created),
                                selected = sortOrder == NoteSortOrder.CREATED_DESC,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.CREATED_DESC)
                                }
                            )
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_title),
                                selected = sortOrder == NoteSortOrder.TITLE_ASC,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.TITLE_ASC)
                                }
                            )
                            SortMenuItem(
                                label = stringResource(R.string.notes_list_sort_manual),
                                selected = sortOrder == NoteSortOrder.MANUAL,
                                onClick = {
                                    sortMenuExpanded = false
                                    onSelectSortOrder(NoteSortOrder.MANUAL)
                                }
                            )
                        }
                    }
                }
            },
            modifier = Modifier.weight(1f)
        )
        if (onOpenOcr != null) {
            Box {
                IconButton(
                    onClick = { overflowMenuExpanded = true },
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
                    expanded = overflowMenuExpanded,
                    onDismissRequest = { overflowMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.notes_ocr_action),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DocumentScanner,
                                contentDescription = null,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        },
                        onClick = {
                            overflowMenuExpanded = false
                            onOpenOcr()
                        }
                    )
                    if (onCreateNote != null) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.notes_list_create_note),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                            },
                            onClick = {
                                overflowMenuExpanded = false
                                onCreateNote()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ActionIconSize)
                )
            }
        } else {
            null
        },
        onClick = onClick
    )
}

@Composable
internal fun MultiSelectBar(
    selectedCount: Int,
    showBulkTrash: Boolean,
    onClearSelection: () -> Unit,
    onBulkTrash: () -> Unit
) {
    val isDark = PharosTheme.colors.isDark
    val border = if (!isDark) BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline) else null

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.sm, bottom = PharosSpacing.xs),
        shape = ControlShape,
        color = PharosTheme.colors.accentSoft,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PharosSpacing.minTouchTarget)
                .padding(horizontal = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClearSelection,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.notes_list_clear_selection),
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ActionIconSize)
                )
            }

            Text(
                text = stringResource(R.string.notes_list_selected_count, selectedCount),
                style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.SemiBold),
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (showBulkTrash) {
                IconButton(
                    onClick = onBulkTrash,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.notes_list_bulk_trash),
                        tint = PharosTheme.colors.danger,
                        modifier = Modifier.size(ActionIconSize + 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun NotesFilterStrip(
    isArchiveTab: Boolean,
    filterMode: NoteFilterMode,
    notebooks: List<Notebook>,
    selectedNotebookId: Long?,
    selectedTag: String?,
    onSelectFilterMode: (NoteFilterMode) -> Unit,
    onSelectNotebook: (Long?) -> Unit,
    onClearTag: () -> Unit
) {
    val showNotebooks = !isArchiveTab &&
        notebooks.size > 1 &&
        filterMode != NoteFilterMode.TRASH &&
        filterMode != NoteFilterMode.ARCHIVED &&
        filterMode != NoteFilterMode.LOCKED

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectedTag != null) {
            item(key = "active_tag_chip", contentType = "active_tag_chip") {
                ActiveTagClearChip(tag = selectedTag, onClear = onClearTag)
            }
        }

        if (!isArchiveTab) {
            item(key = "filter_all", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_all),
                    selected = filterMode == NoteFilterMode.ALL,
                    onClick = { onSelectFilterMode(NoteFilterMode.ALL) }
                )
            }
            item(key = "filter_pinned", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_pinned),
                    selected = filterMode == NoteFilterMode.PINNED,
                    onClick = { onSelectFilterMode(NoteFilterMode.PINNED) }
                )
            }
            item(key = "filter_locked", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_locked),
                    selected = filterMode == NoteFilterMode.LOCKED,
                    onClick = { onSelectFilterMode(NoteFilterMode.LOCKED) }
                )
            }
            item(key = "filter_trash", contentType = "filter_chip") {
                FilterPillChip(
                    label = stringResource(R.string.notes_list_filter_trash),
                    selected = filterMode == NoteFilterMode.TRASH,
                    onClick = { onSelectFilterMode(NoteFilterMode.TRASH) }
                )
            }
        }

        if (showNotebooks) {
            item(key = "notebook_divider", contentType = "divider") {
                VerticalDivider(
                    modifier = Modifier.height(FilterDividerHeight),
                    thickness = HairlineBorderWidth,
                    color = PharosTheme.colors.hairline
                )
            }
            items(
                items = notebooks,
                key = { "notebook_${it.id}" },
                contentType = { "notebook_chip" }
            ) { notebook ->
                val isSelected = notebook.id == selectedNotebookId
                FilterPillChip(
                    label = notebook.name,
                    selected = isSelected,
                    leadingDotColor = if (notebook.colorArgb != 0) Color(notebook.colorArgb) else null,
                    onClick = { onSelectNotebook(if (isSelected) null else notebook.id) }
                )
            }
        }
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    leadingDotColor: Color? = null
) {
    val isDark = PharosTheme.colors.isDark
    val backgroundColor = if (selected) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle
    val contentColor = if (selected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
    val border = if (!selected && !isDark) BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline) else null

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = FilterChipMinTouchTarget, minHeight = FilterChipMinTouchTarget)
            .widthIn(max = FilterChipMaxWidth)
            .clip(PillShape)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = PillShape,
            color = backgroundColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.heightIn(min = FilterChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (leadingDotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(NotebookDotSize)
                            .clip(CircleShape)
                            .background(leadingDotColor)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ActiveTagClearChip(
    tag: String,
    onClear: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = FilterChipMinTouchTarget, minHeight = FilterChipMinTouchTarget)
            .widthIn(max = FilterChipMaxWidth)
            .clip(PillShape)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.notes_list_clear_tag),
                onClick = onClear
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = PillShape,
            color = MaterialTheme.colorScheme.primary,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.heightIn(min = FilterChipVisualHeight)
        ) {
            Row(
                modifier = Modifier.padding(
                    start = PharosSpacing.sm,
                    end = PharosSpacing.xs,
                    top = 6.dp,
                    bottom = 6.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.notes_list_tag_chip, tag),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.notes_list_clear_tag),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(SmallIconSize)
                )
            }
        }
    }
}

@Composable
internal fun NotesEmptyStateView(
    filterMode: NoteFilterMode,
    isArchiveTab: Boolean,
    searchQuery: String,
    selectedTag: String?,
    hasSelectedNotebook: Boolean,
    isRussianLocale: Boolean,
    onClearSearch: () -> Unit,
    onClearTag: () -> Unit,
    onResetSearchFilters: () -> Unit,
    onCreateNote: () -> Unit
) {
    if (searchQuery.isNotBlank()) {
        val hasNonTagFilters = hasSelectedNotebook || (!isArchiveTab && filterMode != NoteFilterMode.ALL)
        val hasExtraFilters = selectedTag != null || hasNonTagFilters
        val secondaryLabel = when {
            !hasExtraFilters -> null
            selectedTag != null && !hasNonTagFilters -> stringResource(R.string.notes_list_clear_tag)
            isRussianLocale -> "Сбросить фильтры"
            else -> "Reset filters"
        }
        val onSecondaryAction: (() -> Unit)? = when {
            !hasExtraFilters -> null
            selectedTag != null && !hasNonTagFilters -> onClearTag
            else -> onResetSearchFilters
        }
        NotesSearchEmptyState(
            query = searchQuery,
            secondaryLabel = secondaryLabel,
            onClearSearch = onClearSearch,
            onSecondaryAction = onSecondaryAction
        )
        return
    }

    val icon: ImageVector
    val title: String
    val description: String
    val actionLabel: String?
    val onAction: (() -> Unit)?

    when {
        selectedTag != null -> {
            icon = Icons.Rounded.Tag
            title = stringResource(R.string.notes_list_empty_tag_title, selectedTag)
            description = stringResource(R.string.notes_list_empty_tag_desc)
            actionLabel = stringResource(R.string.notes_list_clear_tag)
            onAction = onClearTag
        }
        filterMode == NoteFilterMode.PINNED -> {
            icon = Icons.Outlined.PushPin
            title = stringResource(R.string.notes_list_empty_pinned_title)
            description = stringResource(R.string.notes_list_empty_pinned_desc)
            actionLabel = null
            onAction = null
        }
        filterMode == NoteFilterMode.ARCHIVED -> {
            icon = Icons.Outlined.Archive
            title = stringResource(R.string.notes_list_empty_archived_title)
            description = stringResource(R.string.notes_list_empty_archived_desc)
            actionLabel = null
            onAction = null
        }
        filterMode == NoteFilterMode.LOCKED -> {
            icon = Icons.Outlined.Lock
            title = stringResource(R.string.notes_list_empty_locked_title)
            description = stringResource(R.string.notes_list_empty_locked_desc)
            actionLabel = null
            onAction = null
        }
        filterMode == NoteFilterMode.TRASH -> {
            icon = Icons.Outlined.DeleteOutline
            title = stringResource(R.string.notes_list_empty_trash_title)
            description = stringResource(R.string.notes_list_empty_trash_desc)
            actionLabel = null
            onAction = null
        }
        else -> {
            icon = Icons.Outlined.Description
            title = stringResource(R.string.notes_list_empty_all_title)
            description = stringResource(R.string.notes_list_empty_all_desc)
            actionLabel = stringResource(R.string.notes_list_create_note)
            onAction = onCreateNote
        }
    }

    PharosEmptyState(
        icon = icon,
        title = title,
        description = description,
        actionLabel = actionLabel,
        onAction = onAction,
        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    )
}

@Composable
private fun NotesSearchEmptyState(
    query: String,
    secondaryLabel: String?,
    onClearSearch: () -> Unit,
    onSecondaryAction: (() -> Unit)?
) {
    val isDark = PharosTheme.colors.isDark
    val chipBorder = if (!isDark) BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline) else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xxl, vertical = EmptySearchVerticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(EmptySearchIconPlateSize)
                .clip(CircleShape)
                .background(PharosTheme.colors.surfaceSubtle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.SearchOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EmptySearchIconSize)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.md))

        Text(
            text = stringResource(R.string.notes_list_empty_search_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        Surface(
            shape = PillShape,
            color = PharosTheme.colors.surfaceSubtle,
            border = chipBorder,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.widthIn(max = SearchQueryChipMaxWidth)
        ) {
            Text(
                text = "«$query»",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        Text(
            text = stringResource(R.string.notes_list_empty_search_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(PharosSpacing.lg))

        Button(
            onClick = onClearSearch,
            shape = ControlShape,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.notes_list_clear_search),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!secondaryLabel.isNullOrBlank() && onSecondaryAction != null) {
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
            TextButton(
                onClick = onSecondaryAction,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
