package team.pharos.files.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.FileTab

private val HairlineWidth = 0.5.dp
private val TinyIconSize = 14.dp
private val TabPillHeight = 44.dp

@Composable
internal fun RootModeSwitchBar(
    showRecents: Boolean,
    isRu: Boolean,
    onSelectRecents: () -> Unit,
    onSelectFolders: () -> Unit
) {
    val recentsLabel = stringResource(R.string.files_recents_title)
    val foldersLabel = if (isRu) "Обзор папок" else "Browse folders"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = PharosSpacing.screenHorizontal,
                vertical = PharosSpacing.xs
            )
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        RootModeSegment(
            label = recentsLabel,
            icon = Icons.Rounded.Schedule,
            selected = showRecents,
            onClick = onSelectRecents,
            modifier = Modifier.weight(1f)
        )
        RootModeSegment(
            label = foldersLabel,
            icon = Icons.Rounded.Folder,
            selected = !showRecents,
            onClick = onSelectFolders,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun RootModeSegment(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val containerColor = when {
        !selected -> Color.Transparent
        colors.isDark -> colors.accentSoft
        else -> MaterialTheme.colorScheme.surface
    }
    val borderStroke = when {
        !selected -> null
        colors.isDark -> BorderStroke(HairlineWidth, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        else -> BorderStroke(HairlineWidth, colors.hairline)
    }
    val contentColor = if (selected) colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(PharosCornerRadius.chip)

    Surface(
        modifier = modifier
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(shape)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick
            ),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = borderStroke,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = contentColor,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun InlineTabsAndBreadcrumbBar(
    tabs: List<FileTab>,
    activeTabIndex: Int,
    rootPath: String,
    rootLabel: String,
    currentDirectoryPath: String,
    canNavigateUp: Boolean,
    onSwitchTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit,
    onNavigateUp: () -> Unit,
    onNavigateTo: (String) -> Unit,
    onOpenDrawer: () -> Unit,
    tabCloseTouchTargetSize: Dp = 44.dp
) {
    val showTabs = tabs.size > 1
    val segments = remember(rootPath, currentDirectoryPath, rootLabel) {
        buildBreadcrumbSegments(rootPath, currentDirectoryPath, rootLabel)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(segments.size, currentDirectoryPath, showTabs, tabs.size) {
        val totalItems = (if (showTabs) tabs.size + 1 else 0) + segments.size
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (canNavigateUp) PharosSpacing.xxs else PharosSpacing.sm,
                end = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (canNavigateUp) {
            IconButton(
                onClick = onNavigateUp,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = stringResource(R.string.files_navigate_up_cd),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        LazyRow(
            state = listState,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(end = PharosSpacing.sm),
            modifier = Modifier.weight(1f)
        ) {
            if (showTabs) {
                itemsIndexed(
                    items = tabs,
                    key = { _, tab -> "tab_${tab.id}" },
                    contentType = { _, _ -> "inline_tab_pill" }
                ) { index, tab ->
                    val isActive = index == activeTabIndex
                    val closeCd = stringResource(R.string.files_tab_close_cd, tab.title)
                    val containerColor = if (isActive) {
                        PharosTheme.colors.accentSoft
                    } else {
                        PharosTheme.colors.surfaceSubtle
                    }
                    val contentColor = if (isActive) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val border = if (!isActive && !PharosTheme.colors.isDark) {
                        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
                    } else {
                        null
                    }

                    Box(
                        modifier = Modifier
                            .heightIn(min = PharosSpacing.minTouchTarget)
                            .semantics { selected = isActive }
                            .clip(RoundedCornerShape(PharosCornerRadius.pill))
                            .clickable(role = Role.Tab) { onSwitchTab(index) }
                            .padding(end = PharosSpacing.xxs),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(PharosCornerRadius.pill),
                            color = containerColor,
                            contentColor = contentColor,
                            border = border,
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                            modifier = Modifier.heightIn(min = TabPillHeight)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = PharosSpacing.sm, end = PharosSpacing.xxs)
                            ) {
                                Text(
                                    text = tab.title,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Box(
                                    modifier = Modifier
                                        .size(tabCloseTouchTargetSize)
                                        .clip(CircleShape)
                                        .clickable(
                                            role = Role.Button,
                                            onClick = { onCloseTab(index) }
                                        )
                                        .semantics { contentDescription = closeCd },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(TinyIconSize)
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "tabs_breadcrumb_sep", contentType = "inline_sep") {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = PharosSpacing.xxs)
                            .width(1.dp)
                            .height(20.dp)
                            .background(PharosTheme.colors.hairline)
                    )
                }
            }

            itemsIndexed(
                items = segments,
                key = { idx, seg -> "bc_${idx}_${seg.path}" },
                contentType = { _, _ -> "breadcrumb_segment" }
            ) { index, segment ->
                val isLast = index == segments.lastIndex
                val isClickableRootOnly = segments.size == 1 && index == 0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.animateItem()
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 44.dp, minHeight = PharosSpacing.minTouchTarget)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .clickable(
                                enabled = !isLast || isClickableRootOnly,
                                role = Role.Button
                            ) {
                                if (isClickableRootOnly) {
                                    onOpenDrawer()
                                } else {
                                    onNavigateTo(segment.path)
                                }
                            }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = segment.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isLast) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (!isLast) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(TinyIconSize)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BrowserToolbar(
    useGridView: Boolean,
    showHiddenFiles: Boolean,
    sortBy: FileSortBy,
    sortDir: FileSortDir,
    isBusy: Boolean,
    isRu: Boolean,
    onToggleGridView: () -> Unit,
    onSortChange: (FileSortBy, FileSortDir) -> Unit,
    onToggleShowHidden: () -> Unit,
    onAddTab: () -> Unit,
    onRefresh: () -> Unit
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleGridView,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = if (useGridView) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                    contentDescription = stringResource(
                        if (useGridView) R.string.files_view_list_cd else R.string.files_view_grid_cd
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box(modifier = Modifier.weight(1f, fill = false)) {
                val sortCd = stringResource(R.string.files_sort_cd)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .clickable(role = Role.Button) { sortMenuExpanded = true }
                        .semantics { contentDescription = sortCd }
                        .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = sortByLabel(sortBy),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = if (sortDir == FileSortDir.ASC) {
                            Icons.Rounded.ArrowUpward
                        } else {
                            Icons.Rounded.ArrowDownward
                        },
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(TinyIconSize)
                    )
                }

                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    FileSortBy.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = sortByLabel(option),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = if (option == sortBy) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSortChange(option, sortDir)
                            }
                        )
                    }
                    HorizontalDivider(
                        thickness = HairlineWidth,
                        color = PharosTheme.colors.hairline,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    FileSortDir.entries.forEach { dir ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(
                                        if (dir == FileSortDir.ASC) R.string.files_sort_asc else R.string.files_sort_desc
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = if (dir == sortDir) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSortChange(sortBy, dir)
                            }
                        )
                    }
                }
            }
        }

        Box {
            IconButton(
                onClick = { moreMenuExpanded = true },
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = if (isRu) "Дополнительные действия" else "More options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            DropdownMenu(
                expanded = moreMenuExpanded,
                onDismissRequest = { moreMenuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.files_settings_show_hidden),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (showHiddenFiles) {
                                Icons.Rounded.Visibility
                            } else {
                                Icons.Rounded.VisibilityOff
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = if (showHiddenFiles) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = PharosTheme.colors.accentInk,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        moreMenuExpanded = false
                        onToggleShowHidden()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.files_tab_add_cd),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Tab,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        moreMenuExpanded = false
                        onAddTab()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.files_refresh_cd),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    enabled = !isBusy,
                    onClick = {
                        moreMenuExpanded = false
                        onRefresh()
                    }
                )
            }
        }
    }
}

@Composable
internal fun PendingTransferBar(
    itemCount: Int,
    isMove: Boolean,
    isBusy: Boolean,
    isRu: Boolean,
    onPasteHere: () -> Unit,
    onCancel: () -> Unit
) {
    val label = if (isMove) {
        if (isRu) "Перемещение: $itemCount" else "Moving: $itemCount"
    } else {
        if (isRu) "Копирование: $itemCount" else "Copying: $itemCount"
    }
    val pasteLabel = if (isRu) "Вставить сюда" else "Paste here"
    val cancelCd = stringResource(R.string.files_dialog_cancel)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PharosTheme.colors.accentSoft)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.xxs, bottom = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isMove) {
                Icons.AutoMirrored.Rounded.DriveFileMove
            } else {
                Icons.Rounded.ContentCopy
            },
            contentDescription = null,
            tint = PharosTheme.colors.accentInk,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
            color = PharosTheme.colors.accentInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        FilledTonalButton(
            onClick = onPasteHere,
            enabled = !isBusy,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = PharosTheme.colors.accentInk
            ),
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentPaste,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = pasteLabel,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onCancel,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = cancelCd,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
internal fun SelectionModeTopStrip(
    isAllSelected: Boolean,
    isRu: Boolean,
    onToggleSelectAll: () -> Unit
) {
    val toggleLabel = if (isAllSelected) {
        if (isRu) "Снять все" else "Deselect all"
    } else {
        if (isRu) "Выбрать все" else "Select all"
    }
    val statusLabel = if (isAllSelected) {
        if (isRu) "Выбраны все элементы" else "All items selected"
    } else {
        if (isRu) "Режим выбора" else "Selection mode"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PharosTheme.colors.accentSoft)
            .heightIn(min = PharosSpacing.minTouchTarget)
            .padding(start = PharosSpacing.screenHorizontal, end = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = PharosTheme.colors.accentInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = onToggleSelectAll,
            colors = ButtonDefaults.textButtonColors(contentColor = PharosTheme.colors.accentInk),
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.SelectAll,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = toggleLabel,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
