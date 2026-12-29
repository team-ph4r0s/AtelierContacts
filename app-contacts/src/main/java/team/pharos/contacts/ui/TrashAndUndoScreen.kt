package team.pharos.contacts.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.common.DateTimeFormatters
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.R
import team.pharos.contacts.data.ContactSnapshotCodec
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
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

internal const val TRASH_MIN_TOUCH_TARGET_DP = 48
internal const val TRASH_RETENTION_DAYS = 30
internal const val CONTENT_TYPE_TRASH_BANNER = "trash_retention_banner"
internal const val CONTENT_TYPE_TRASH_SECTION_HEADER = "trash_section_header"
internal const val CONTENT_TYPE_TRASH_EMPTY = "trash_empty_state"
internal const val CONTENT_TYPE_TRASH_ITEM = "trash_item_row"
internal const val CONTENT_TYPE_UNDO_SECTION_HEADER = "undo_section_header"
internal const val CONTENT_TYPE_UNDO_ITEM = "undo_item_row"

private const val TIME_PATTERN = "HH:mm"
private const val MILLIS_PER_DAY = 86_400_000L
private const val EXPIRING_SOON_THRESHOLD_DAYS = 3
private const val MAX_PREVIEW_SNAPSHOT_CHARS = 128 * 1024
private const val ACTION_COOLDOWN_MS = 800L

private val TrashAvatarSize = 38.dp
private val UndoIconSize = 20.dp
private val HintIconSize = 18.dp
private val IconSlotSpacing = 14.dp
private val TrashDividerIndent = PharosSpacing.md + TrashAvatarSize + IconSlotSpacing
private val UndoDividerIndent = PharosSpacing.md + UndoIconSize + IconSlotSpacing
private val GroupedBorderWidth = 0.5.dp
private val BannerShape = RoundedCornerShape(PharosCornerRadius.control)
private val FullCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val TopCardShape = RoundedCornerShape(
    topStart = PharosCornerRadius.surface,
    topEnd = PharosCornerRadius.surface
)
private val BottomCardShape = RoundedCornerShape(
    bottomStart = PharosCornerRadius.surface,
    bottomEnd = PharosCornerRadius.surface
)

internal data class UndoSnapshotPreview(
    val contactCount: Int,
    val primaryName: String?,
    val primaryPhone: String?
)

private data class UndoOperationDescriptor(
    val labelRes: Int,
    val icon: ImageVector,
    val iconTint: Color
)

internal fun trashDaysRemaining(
    deletedAtMillis: Long,
    nowMillis: Long,
    retentionDays: Int = TRASH_RETENTION_DAYS
): Int {
    if (retentionDays <= 0) return 0
    if (nowMillis <= deletedAtMillis) return retentionDays
    val elapsedMillis = nowMillis - deletedAtMillis
    if (elapsedMillis < 0L) return 0
    val elapsedDays = elapsedMillis / MILLIS_PER_DAY
    if (elapsedDays >= retentionDays.toLong()) return 0
    return (retentionDays.toLong() - elapsedDays).toInt().coerceIn(0, retentionDays)
}

internal fun formatTrashRetentionLabel(
    daysRemaining: Int,
    isRussian: Boolean
): String {
    if (daysRemaining <= 0) {
        return if (isRussian) "Удалится скоро" else "Expiring soon"
    }
    return if (isRussian) {
        val mod100 = daysRemaining % 100
        val mod10 = daysRemaining % 10
        val unit = when {
            mod100 in 11..14 -> "дней"
            mod10 == 1 -> "день"
            mod10 in 2..4 -> "дня"
            else -> "дней"
        }
        "Ещё $daysRemaining $unit"
    } else {
        if (daysRemaining == 1) "1 day left" else "$daysRemaining days left"
    }
}

internal fun trashListItemKey(trashId: Long, index: Int): String =
    if (trashId > 0L) "trash_$trashId" else "trash_idx_$index"

internal fun undoHistoryItemKey(entryId: Long, index: Int): String =
    if (entryId > 0L) "undo_$entryId" else "undo_idx_$index"

internal fun extractTrashPhonePreview(snapshotJson: String): String? {
    val trimmed = snapshotJson.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_PREVIEW_SNAPSHOT_CHARS) return null
    val record = runCatching { ContactSnapshotCodec.decode(trimmed) }.getOrNull() ?: return null
    val phones = record.effectivePhones()
    val primaryRaw = phones
        .firstOrNull { it.isPrimary && it.number.isNotBlank() }
        ?.number
        ?.trim()
        ?: phones
            .firstOrNull { it.number.isNotBlank() }
            ?.number
            ?.trim()
        ?: return null
    return PhoneNormalizer.format(primaryRaw).takeIf(String::isNotBlank)
}

internal fun extractUndoSnapshotPreview(snapshot: String): UndoSnapshotPreview? {
    val trimmed = snapshot.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_PREVIEW_SNAPSHOT_CHARS) return null
    val contacts = runCatching {
        when (trimmed[0]) {
            '[' -> ContactSnapshotCodec.decodeList(trimmed)
            '{' -> listOf(ContactSnapshotCodec.decode(trimmed))
            else -> emptyList()
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
    val first = contacts.first()
    val primaryName = first.displayName.trim().takeIf(String::isNotEmpty)
    val phones = first.effectivePhones()
    val primaryRaw = phones
        .firstOrNull { it.isPrimary && it.number.isNotBlank() }
        ?.number
        ?.trim()
        ?: phones
            .firstOrNull { it.number.isNotBlank() }
            ?.number
            ?.trim()
    val formattedPhone = primaryRaw?.let { PhoneNormalizer.format(it).takeIf(String::isNotBlank) }
    return UndoSnapshotPreview(
        contactCount = contacts.size,
        primaryName = primaryName,
        primaryPhone = formattedPhone
    )
}

internal fun formatUndoSnapshotPreviewLine(
    preview: UndoSnapshotPreview,
    unnamedFallback: String,
    isRussian: Boolean
): String {
    if (preview.contactCount <= 0) return ""
    val name = preview.primaryName?.trim()?.takeIf(String::isNotEmpty)
    val phone = preview.primaryPhone?.trim()?.takeIf(String::isNotEmpty)
    if (preview.contactCount == 1) {
        return when {
            name != null && phone != null -> "$name · $phone"
            name != null -> name
            phone != null -> phone
            else -> unnamedFallback.trim()
        }
    }
    val extraCount = preview.contactCount - 1
    val lead = name ?: phone
    return if (lead != null) {
        if (isRussian) "$lead и ещё $extraCount" else "$lead +$extraCount more"
    } else {
        if (isRussian) "Контакты: ${preview.contactCount}" else "${preview.contactCount} contacts"
    }
}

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
    var showEmptyDialog by rememberSaveable { mutableStateOf(false) }
    var pendingPurgeTrashId by rememberSaveable { mutableStateOf<Long?>(null) }
    var lastUndoMs by remember { mutableLongStateOf(0L) }
    val lastRestoreMs = remember { mutableStateMapOf<Long, Long>() }

    val itemToPurge = remember(pendingPurgeTrashId, trashedItems) {
        pendingPurgeTrashId?.let { targetId ->
            trashedItems.firstOrNull { it.trashId == targetId }
        }
    }

    LaunchedEffect(showEmptyDialog, trashedItems.isEmpty()) {
        if (showEmptyDialog && trashedItems.isEmpty()) {
            showEmptyDialog = false
        }
    }
    LaunchedEffect(pendingPurgeTrashId, itemToPurge) {
        if (pendingPurgeTrashId != null && itemToPurge == null) {
            pendingPurgeTrashId = null
        }
    }

    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val restoreLabel = stringResource(R.string.trash_restore)
    val deleteForeverLabel = stringResource(R.string.trash_delete_forever)
    val deletedSectionTitle = stringResource(R.string.trash_section_deleted)
    val undoSectionTitle = stringResource(R.string.trash_section_undo)
    val undoLatestLabel = stringResource(R.string.trash_undo_latest)

    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val isRussian = remember(locale) {
        locale.language.equals("ru", ignoreCase = true)
    }
    val nowMillis = remember(trashedItems, undoHistory) { System.currentTimeMillis() }
    val today = remember(nowMillis) {
        Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    val timeFormatter = remember(locale) { DateTimeFormatter.ofPattern(TIME_PATTERN, locale) }

    val retentionReassurance = remember(isRussian) {
        if (isRussian) {
            "Удалённые контакты хранятся в корзине $TRASH_RETENTION_DAYS дней, затем удаляются автоматически. Снимки в истории позволяют восстановить предыдущее состояние карточки в одно касание."
        } else {
            "Deleted contacts stay in trash for $TRASH_RETENTION_DAYS days before automatic removal. Undo snapshots let you restore the previous contact state in one tap."
        }
    }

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
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.trash_empty_action),
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.danger,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                horizontal = PharosSpacing.screenHorizontal,
                vertical = PharosSpacing.md
            )
        ) {
            item(key = "trash_retention_banner", contentType = CONTENT_TYPE_TRASH_BANNER) {
                TrashRetentionReassuranceBanner(
                    message = retentionReassurance,
                    modifier = Modifier.padding(bottom = PharosSpacing.sm)
                )
            }

            item(key = "trash_section_header", contentType = CONTENT_TYPE_TRASH_SECTION_HEADER) {
                val sectionTitle = if (trashedItems.isNotEmpty()) {
                    "$deletedSectionTitle (${trashedItems.size})"
                } else {
                    deletedSectionTitle
                }
                PharosSectionHeader(title = sectionTitle)
            }

            if (trashedItems.isEmpty()) {
                item(key = "trash_empty_state", contentType = CONTENT_TYPE_TRASH_EMPTY) {
                    PharosGroupedSection {
                        PharosEmptyState(
                            icon = Icons.Rounded.DeleteOutline,
                            title = stringResource(R.string.trash_none_title),
                            description = stringResource(R.string.trash_none_desc),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = trashedItems,
                    key = { index, item -> trashListItemKey(item.trashId, index) },
                    contentType = { _, _ -> CONTENT_TYPE_TRASH_ITEM }
                ) { index, item ->
                    val resolvedName = item.displayName.trim().ifBlank { unnamedLabel }
                    val phonePreview = remember(item.trashId, item.snapshotJson) {
                        extractTrashPhonePreview(item.snapshotJson)
                    }
                    val deletedTimestamp = remember(item.deletedAtMillis, today, locale) {
                        formatRelativeTimestamp(item.deletedAtMillis, today, timeFormatter, locale)
                    }
                    val daysLeft = remember(item.deletedAtMillis, nowMillis) {
                        trashDaysRemaining(item.deletedAtMillis, nowMillis)
                    }
                    val retentionLabel = remember(daysLeft, isRussian) {
                        formatTrashRetentionLabel(daysLeft, isRussian)
                    }
                    val isFirst = index == 0
                    val isLast = index == trashedItems.lastIndex
                    TrashGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                        TrashItemRow(
                            displayName = resolvedName,
                            phonePreview = phonePreview,
                            deletedTimestamp = deletedTimestamp,
                            retentionLabel = retentionLabel,
                            isExpiringSoon = daysLeft <= EXPIRING_SOON_THRESHOLD_DAYS,
                            restoreLabel = restoreLabel,
                            deleteForeverLabel = deleteForeverLabel,
                            onRestore = {
                                val now = SystemClock.elapsedRealtime()
                                val prev = lastRestoreMs[item.trashId] ?: 0L
                                if (now - prev >= ACTION_COOLDOWN_MS) {
                                    lastRestoreMs[item.trashId] = now
                                    haptics.confirm()
                                    onRestoreTrash(item.trashId)
                                }
                            },
                            onPurge = {
                                haptics.tick()
                                pendingPurgeTrashId = item.trashId
                            }
                        )
                        if (!isLast) {
                            PharosInsetDivider(startIndent = TrashDividerIndent)
                        }
                    }
                }
            }

            if (undoHistory.isNotEmpty()) {
                item(key = "undo_section_header", contentType = CONTENT_TYPE_UNDO_SECTION_HEADER) {
                    Spacer(modifier = Modifier.height(PharosSpacing.lg))
                    PharosSectionHeader(
                        title = undoSectionTitle,
                        actionLabel = undoLatestLabel,
                        onAction = {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastUndoMs >= ACTION_COOLDOWN_MS) {
                                lastUndoMs = now
                                haptics.confirm()
                                onUndoLatest()
                            }
                        }
                    )
                }

                itemsIndexed(
                    items = undoHistory,
                    key = { index, entry -> undoHistoryItemKey(entry.id, index) },
                    contentType = { _, _ -> CONTENT_TYPE_UNDO_ITEM }
                ) { index, entry ->
                    val descriptor = resolveUndoDescriptor(entry.operationType)
                    val timestamp = remember(entry.createdAt, today, locale) {
                        formatRelativeTimestamp(entry.createdAt, today, timeFormatter, locale)
                    }
                    val snapshotPreview = remember(entry.id, entry.snapshot) {
                        extractUndoSnapshotPreview(entry.snapshot)
                    }
                    val previewLine = remember(snapshotPreview, unnamedLabel, isRussian) {
                        snapshotPreview?.let {
                            formatUndoSnapshotPreviewLine(it, unnamedLabel, isRussian)
                        }.orEmpty()
                    }
                    val isFirst = index == 0
                    val isLast = index == undoHistory.lastIndex
                    TrashGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                        UndoHistoryRow(
                            label = stringResource(descriptor.labelRes),
                            previewLine = previewLine,
                            timestamp = timestamp,
                            icon = descriptor.icon,
                            iconTint = descriptor.iconTint
                        )
                        if (!isLast) {
                            PharosInsetDivider(startIndent = UndoDividerIndent)
                        }
                    }
                }
            }
        }
    }

    if (showEmptyDialog && trashedItems.isNotEmpty()) {
        val countSummary = if (isRussian) {
            "Контактов в корзине: ${trashedItems.size}."
        } else {
            "Contacts in trash: ${trashedItems.size}."
        }
        AlertDialog(
            onDismissRequest = { showEmptyDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.trash_empty_confirm_title),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    Text(text = countSummary)
                    Text(
                        text = stringResource(R.string.trash_empty_confirm_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyDialog = false
                        haptics.warning()
                        onEmptyTrash()
                    },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = stringResource(R.string.trash_empty_action),
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showEmptyDialog = false },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }

    if (itemToPurge != null) {
        val targetName = itemToPurge.displayName.trim().ifBlank { unnamedLabel }
        val targetPhone = remember(itemToPurge.trashId, itemToPurge.snapshotJson) {
            extractTrashPhonePreview(itemToPurge.snapshotJson)
        }
        val purgeTitle = if (isRussian) "Удалить навсегда?" else "Delete permanently?"
        val purgeMessage = if (isRussian) {
            "«$targetName» будет удалён безвозвратно. Это действие нельзя отменить."
        } else {
            "\"$targetName\" will be permanently removed. This action cannot be undone."
        }
        AlertDialog(
            onDismissRequest = { pendingPurgeTrashId = null },
            title = {
                Text(
                    text = purgeTitle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    Text(text = purgeMessage)
                    if (!targetPhone.isNullOrBlank()) {
                        Text(
                            text = targetPhone,
                            style = PharosTextStyles.tabularNumberBody,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPurgeTrashId = null
                        haptics.warning()
                        onPurgeTrashItem(itemToPurge.trashId)
                    },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = deleteForeverLabel,
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingPurgeTrashId = null },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }
}

@Composable
private fun TrashRetentionReassuranceBanner(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BannerShape,
        color = PharosTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(HintIconSize)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TrashGroupedItemSurface(
    isFirst: Boolean,
    isLast: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = PharosTheme.colors
    val isDark = colors.isDark
    val hairline = colors.hairline
    val itemShape = remember(isFirst, isLast) {
        when {
            isFirst && isLast -> FullCardShape
            isFirst -> TopCardShape
            isLast -> BottomCardShape
            else -> RectangleShape
        }
    }
    val borderModifier = if (isDark) {
        Modifier
    } else if (isFirst && isLast) {
        Modifier.border(GroupedBorderWidth, hairline, itemShape)
    } else {
        Modifier
            .clipToBounds()
            .drawWithContent {
                drawContent()
                val strokePx = GroupedBorderWidth.toPx()
                val halfStroke = strokePx / 2f
                val cornerPx = PharosCornerRadius.surface.toPx()
                when {
                    isFirst -> drawRoundRect(
                        color = hairline,
                        topLeft = Offset(halfStroke, halfStroke),
                        size = Size(size.width - strokePx, size.height + cornerPx),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx)
                    )
                    isLast -> drawRoundRect(
                        color = hairline,
                        topLeft = Offset(halfStroke, -cornerPx),
                        size = Size(size.width - strokePx, size.height + cornerPx - halfStroke),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx)
                    )
                    else -> {
                        drawLine(
                            color = hairline,
                            start = Offset(halfStroke, 0f),
                            end = Offset(halfStroke, size.height),
                            strokeWidth = strokePx
                        )
                        drawLine(
                            color = hairline,
                            start = Offset(size.width - halfStroke, 0f),
                            end = Offset(size.width - halfStroke, size.height),
                            strokeWidth = strokePx
                        )
                    }
                }
            }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(borderModifier),
        shape = itemShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun TrashItemRow(
    displayName: String,
    phonePreview: String?,
    deletedTimestamp: String,
    retentionLabel: String,
    isExpiringSoon: Boolean,
    restoreLabel: String,
    deleteForeverLabel: String,
    onRestore: () -> Unit,
    onPurge: () -> Unit
) {
    val metaLine = remember(deletedTimestamp, retentionLabel) {
        when {
            deletedTimestamp.isNotBlank() && retentionLabel.isNotBlank() ->
                "$deletedTimestamp · $retentionLabel"
            deletedTimestamp.isNotBlank() -> deletedTimestamp
            else -> retentionLabel
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.md,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.xxs
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!phonePreview.isNullOrBlank()) {
                    Text(
                        text = phonePreview,
                        style = PharosTextStyles.tabularNumberBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = if (isExpiringSoon) {
                            PharosTheme.colors.warning
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = PharosSpacing.xxs),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onRestore,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
            ) {
                Text(
                    text = restoreLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            TextButton(
                onClick = onPurge,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
            ) {
                Text(
                    text = deleteForeverLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.danger,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun UndoHistoryRow(
    label: String,
    previewLine: String,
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
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (previewLine.isNotBlank()) {
                Text(
                    text = previewLine,
                    style = PharosTextStyles.tabularNumberBody,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (timestamp.isNotBlank()) {
                Text(
                    text = timestamp,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
