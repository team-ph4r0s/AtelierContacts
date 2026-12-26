package team.pharos.contacts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.common.DateTimeFormatters
import team.pharos.contacts.R
import team.pharos.contacts.data.TrashedContactEntity
import team.pharos.contacts.data.UndoOperationLogEntity
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val TIME_PATTERN = "HH:mm"
private val TrashAvatarSize = 38.dp
private val UndoIconSize = 20.dp
private val UndoDividerIndent = 50.dp
private val IconSlotSpacing = 14.dp

private data class UndoOperationDescriptor(
    val labelRes: Int,
    val icon: ImageVector,
    val iconTint: Color
)

@Composable
fun TrashAndUndoScreen(
    trashedItems: List<TrashedContactEntity>,
    undoHistory: List<UndoOperationLogEntity>,
    onBack: () -> Unit,
    onRestoreTrash: (Long) -> Unit,
    onPurgeTrashItem: (Long) -> Unit,
    onEmptyTrash: () -> Unit,
    onUndoLatest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    var showEmptyDialog by remember { mutableStateOf(false) }
    var pendingPurgeItem by remember { mutableStateOf<TrashedContactEntity?>(null) }

    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val restoreLabel = stringResource(R.string.trash_restore)
    val deleteForeverDescription = stringResource(R.string.trash_delete_forever)

    val locale = remember { Locale.getDefault() }
    val isRussian = locale.language.equals("ru", ignoreCase = true)
    val today = remember { LocalDate.now() }
    val timeFormatter = remember(locale) { DateTimeFormatter.ofPattern(TIME_PATTERN, locale) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosTopBar(
            title = stringResource(R.string.trash_title),
            onBack = onBack,
            backContentDescription = stringResource(R.string.detail_back),
            showBottomHairline = true,
            actions = {
                if (trashedItems.isNotEmpty()) {
                    TextButton(
                        onClick = { showEmptyDialog = true },
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.trash_empty_action),
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.danger,
                            maxLines = 1
                        )
                    }
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
        ) {
            PharosGroupedSection(title = stringResource(R.string.trash_section_deleted)) {
                if (trashedItems.isEmpty()) {
                    PharosEmptyState(
                        icon = Icons.Rounded.DeleteOutline,
                        title = stringResource(R.string.trash_none_title),
                        description = stringResource(R.string.trash_none_desc),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    trashedItems.forEachIndexed { index, item ->
                        val resolvedName = item.displayName.trim().ifBlank { unnamedLabel }
                        val deletedTimestamp = remember(item.deletedAtMillis, today, locale) {
                            formatRelativeTimestamp(item.deletedAtMillis, today, timeFormatter, locale)
                        }
                        TrashItemRow(
                            displayName = resolvedName,
                            deletedTimestamp = deletedTimestamp,
                            restoreLabel = restoreLabel,
                            deleteForeverDescription = deleteForeverDescription,
                            onRestore = {
                                haptics.confirm()
                                onRestoreTrash(item.trashId)
                            },
                            onPurge = {
                                haptics.tick()
                                pendingPurgeItem = item
                            }
                        )
                        if (index < trashedItems.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                        }
                    }
                }
            }

            if (undoHistory.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PharosSectionHeader(
                        title = stringResource(R.string.trash_section_undo),
                        actionLabel = stringResource(R.string.trash_undo_latest),
                        onAction = {
                            haptics.confirm()
                            onUndoLatest()
                        }
                    )
                    PharosGroupedSection {
                        undoHistory.forEachIndexed { index, entry ->
                            val descriptor = resolveUndoDescriptor(entry.operationType)
                            val timestamp = remember(entry.createdAt, today, locale) {
                                formatRelativeTimestamp(entry.createdAt, today, timeFormatter, locale)
                            }
                            UndoHistoryRow(
                                label = stringResource(descriptor.labelRes),
                                timestamp = timestamp,
                                icon = descriptor.icon,
                                iconTint = descriptor.iconTint
                            )
                            if (index < undoHistory.lastIndex) {
                                PharosInsetDivider(startIndent = UndoDividerIndent)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEmptyDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyDialog = false },
            title = { Text(text = stringResource(R.string.trash_empty_confirm_title)) },
            text = { Text(text = stringResource(R.string.trash_empty_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyDialog = false
                        haptics.warning()
                        onEmptyTrash()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.trash_empty_action),
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }

    val itemToPurge = pendingPurgeItem
    if (itemToPurge != null) {
        val targetName = itemToPurge.displayName.trim().ifBlank { unnamedLabel }
        val purgeTitle = if (isRussian) "Удалить навсегда?" else "Delete permanently?"
        val purgeMessage = if (isRussian) {
            "«$targetName» будет удалён безвозвратно. Это действие нельзя отменить."
        } else {
            "\"$targetName\" will be permanently removed. This action cannot be undone."
        }
        AlertDialog(
            onDismissRequest = { pendingPurgeItem = null },
            title = { Text(text = purgeTitle) },
            text = { Text(text = purgeMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPurgeItem = null
                        haptics.warning()
                        onPurgeTrashItem(itemToPurge.trashId)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.trash_delete_forever),
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPurgeItem = null }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun TrashItemRow(
    displayName: String,
    deletedTimestamp: String,
    restoreLabel: String,
    deleteForeverDescription: String,
    onRestore: () -> Unit,
    onPurge: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PharosAvatar(
            name = displayName,
            size = TrashAvatarSize
        )
        Spacer(modifier = Modifier.width(IconSlotSpacing))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (deletedTimestamp.isNotBlank()) {
                Text(
                    text = deletedTimestamp,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
        TextButton(
            onClick = onRestore,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = restoreLabel,
                style = MaterialTheme.typography.labelLarge,
                color = PharosTheme.colors.accentInk,
                maxLines = 1
            )
        }
        IconButton(
            onClick = onPurge,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteForever,
                contentDescription = deleteForeverDescription,
                tint = PharosTheme.colors.danger
            )
        }
    }
}

@Composable
private fun UndoHistoryRow(
    label: String,
    timestamp: String,
    icon: ImageVector,
    iconTint: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(UndoIconSize)
        )
        Spacer(modifier = Modifier.width(IconSlotSpacing))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (timestamp.isNotBlank()) {
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Text(
                text = timestamp,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun resolveUndoDescriptor(operationType: String): UndoOperationDescriptor =
    when (operationType.trim().lowercase(Locale.ROOT)) {
        "edit" -> UndoOperationDescriptor(
            labelRes = R.string.undo_op_edit,
            icon = Icons.Rounded.Edit,
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        "delete" -> UndoOperationDescriptor(
            labelRes = R.string.undo_op_delete,
            icon = Icons.Rounded.DeleteOutline,
            iconTint = PharosTheme.colors.danger
        )
        "merge" -> UndoOperationDescriptor(
            labelRes = R.string.undo_op_merge,
            icon = Icons.AutoMirrored.Rounded.MergeType,
            iconTint = PharosTheme.colors.accentInk
        )
        "cleanup" -> UndoOperationDescriptor(
            labelRes = R.string.undo_op_cleanup,
            icon = Icons.Rounded.CleaningServices,
            iconTint = PharosTheme.colors.accentInk
        )
        "favorite" -> UndoOperationDescriptor(
            labelRes = R.string.undo_op_favorite,
            icon = Icons.Rounded.StarOutline,
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        else -> UndoOperationDescriptor(
            labelRes = R.string.undo_op_generic,
            icon = Icons.Rounded.History,
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

private fun formatRelativeTimestamp(
    millis: Long,
    today: LocalDate,
    timeFormatter: DateTimeFormatter,
    locale: Locale
): String = runCatching {
    val zoned = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val dayLabel = DateTimeFormatters.formatRelativeDay(zoned.toLocalDate(), today, locale)
    val timeLabel = timeFormatter.format(zoned.toLocalTime())
    "$dayLabel, $timeLabel"
}.getOrDefault("")
