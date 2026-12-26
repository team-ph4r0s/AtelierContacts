package team.pharos.contacts.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import team.pharos.common.ContactRecord
import team.pharos.common.ContactSuggestion
import team.pharos.common.NameAndNoteNormalizer
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.R
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val MAX_PREVIEW_ITEMS = 12
private const val MAX_PHONE_CHANGES_PER_ROW = 2
private const val TRANSFORM_ARROW = " \u2192 "
private const val DEFAULT_UNNAMED_RU = "Без имени"
private const val DEFAULT_UNNAMED_EN = "Unnamed"
private const val ACTION_COOLDOWN_MS = 800L

private val OverviewIconSize = 22.dp
private val IconSlotSpacing = 14.dp
private val IconDividerIndent = 52.dp
private val PreviewAvatarSize = 38.dp
private val PreviewRowDividerIndent = PharosSpacing.md + PreviewAvatarSize + IconSlotSpacing
private val ExpandIconSize = 20.dp
private val GroupedBorderWidth = 0.5.dp
private val FullCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val TopCardShape = RoundedCornerShape(
    topStart = PharosCornerRadius.surface,
    topEnd = PharosCornerRadius.surface
)
private val BottomCardShape = RoundedCornerShape(
    bottomStart = PharosCornerRadius.surface,
    bottomEnd = PharosCornerRadius.surface
)

private enum class PendingBatchApply {
    PHONE_FORMAT,
    NAME_CLEANUP
}

private data class PhoneFormatChange(
    val raw: String,
    val normalized: String
)

private data class PhoneFixItem(
    val contact: ContactRecord,
    val changes: List<PhoneFormatChange>
)

private data class NameSuggestionItem(
    val contact: ContactRecord,
    val rawName: String,
    val suggestion: ContactSuggestion
)

private data class IncompleteContactItem(
    val contact: ContactRecord,
    val missingInfo: Boolean,
    val unnamed: Boolean
)

@Composable
fun HygieneScreen(
    contacts: List<ContactRecord>,
    duplicateClusterCount: Int,
    trashCount: Int,
    undoCount: Int,
    onOpenDuplicates: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenContact: (ContactRecord) -> Unit,
    onApplyPhoneFormatFixes: (List<ContactRecord>) -> Unit,
    onApplyNameSuggestions: (List<ContactRecord>) -> Unit,
    onApplySinglePhoneFix: (ContactRecord) -> Unit,
    onApplySingleNameFix: (ContactRecord) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val configuration = LocalConfiguration.current
    val isRussian = remember(configuration) {
        val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
        locale.language.equals("ru", ignoreCase = true)
    }

    val phoneFixItems = remember(contacts) { collectPhoneFixItems(contacts) }
    val nameSuggestionItems = remember(contacts) { collectNameSuggestionItems(contacts) }
    val incompleteContacts = remember(contacts) { collectIncompleteContacts(contacts) }
    val attentionContactCount = remember(phoneFixItems, nameSuggestionItems, incompleteContacts) {
        buildSet {
            phoneFixItems.forEach { add(it.contact.id) }
            nameSuggestionItems.forEach { add(it.contact.id) }
            incompleteContacts.forEach { add(it.contact.id) }
        }.size
    }

    val isAllClean = duplicateClusterCount == 0 && attentionContactCount == 0

    var phoneListExpanded by rememberSaveable { mutableStateOf(true) }
    var nameListExpanded by rememberSaveable { mutableStateOf(true) }
    var incompleteListExpanded by rememberSaveable { mutableStateOf(true) }
    var showAllPhoneItems by rememberSaveable { mutableStateOf(false) }
    var showAllNameItems by rememberSaveable { mutableStateOf(false) }
    var showAllIncompleteItems by rememberSaveable { mutableStateOf(false) }
    var pendingBatchApply by rememberSaveable { mutableStateOf<PendingBatchApply?>(null) }
    var lastBatchApplyMs by remember { mutableLongStateOf(0L) }
    val lastSinglePhoneApplyMs = remember { mutableStateMapOf<Long, Long>() }
    val lastSingleNameApplyMs = remember { mutableStateMapOf<Long, Long>() }

    LaunchedEffect(pendingBatchApply, phoneFixItems.size, nameSuggestionItems.size) {
        when (pendingBatchApply) {
            PendingBatchApply.PHONE_FORMAT -> if (phoneFixItems.isEmpty()) pendingBatchApply = null
            PendingBatchApply.NAME_CLEANUP -> if (nameSuggestionItems.isEmpty()) pendingBatchApply = null
            null -> Unit
        }
    }

    val visiblePhoneItems = remember(phoneFixItems, showAllPhoneItems) {
        if (showAllPhoneItems) phoneFixItems else phoneFixItems.take(MAX_PREVIEW_ITEMS)
    }
    val visibleNameItems = remember(nameSuggestionItems, showAllNameItems) {
        if (showAllNameItems) nameSuggestionItems else nameSuggestionItems.take(MAX_PREVIEW_ITEMS)
    }
    val visibleIncompleteItems = remember(incompleteContacts, showAllIncompleteItems) {
        if (showAllIncompleteItems) incompleteContacts else incompleteContacts.take(MAX_PREVIEW_ITEMS)
    }

    val cleanTitle = stringResource(R.string.hygiene_clean_title)
    val cleanDesc = stringResource(R.string.hygiene_clean_desc)
    val trashTitle = stringResource(R.string.hygiene_title_trash)
    val duplicatesTitle = stringResource(R.string.hygiene_title_duplicates)
    val phoneFormatTitle = stringResource(R.string.hygiene_title_phone_format)
    val nameCleanupTitle = stringResource(R.string.hygiene_title_name_cleanup)
    val incompleteTitle = stringResource(R.string.hygiene_title_incomplete)
    val applyAllLabel = stringResource(R.string.hygiene_apply_all)
    val applyLabel = stringResource(R.string.hygiene_apply)
    val phoneSectionTitle = stringResource(R.string.hygiene_section_phone_items)
    val nameSectionTitle = stringResource(R.string.hygiene_section_name_items)
    val incompleteSectionTitle = stringResource(R.string.hygiene_section_incomplete_items)
    val notePrefix = stringResource(R.string.hygiene_note_prefix)
    val missingSubtitle = stringResource(R.string.hygiene_missing_contact_info)
    val missingNameLabel = if (isRussian) "Нет имени" else "Missing name"
    val overviewBaseTitle = stringResource(R.string.hygiene_section_overview)
    val overviewTitle = if (attentionContactCount > 0) {
        val suffix = if (isRussian) {
            "внимание: $attentionContactCount"
        } else {
            "$attentionContactCount need attention"
        }
        "$overviewBaseTitle · $suffix"
    } else {
        overviewBaseTitle
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            horizontal = PharosSpacing.screenHorizontal,
            vertical = PharosSpacing.md
        )
    ) {
        if (isAllClean) {
            item(key = "hygiene_clean_state", contentType = "empty_state") {
                PharosEmptyState(
                    icon = Icons.Rounded.VerifiedUser,
                    title = cleanTitle,
                    description = cleanDesc,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (trashCount > 0 || undoCount > 0) {
                item(key = "hygiene_clean_trash", contentType = "overview_card") {
                    Spacer(modifier = Modifier.height(PharosSpacing.lg))
                    PharosGroupedSection {
                        OverviewNavigationRow(
                            icon = Icons.Rounded.RestoreFromTrash,
                            title = trashTitle,
                            countText = "$trashCount / $undoCount",
                            onClick = onOpenTrash
                        )
                    }
                }
            }
            return@LazyColumn
        }

        item(key = "hygiene_overview", contentType = "overview_card") {
            PharosGroupedSection(title = overviewTitle) {
                OverviewNavigationRow(
                    icon = Icons.Rounded.ContentCopy,
                    title = duplicatesTitle,
                    countText = duplicateClusterCount.toString(),
                    onClick = onOpenDuplicates
                )
                PharosInsetDivider(startIndent = IconDividerIndent)

                OverviewActionRow(
                    icon = Icons.Rounded.Call,
                    title = phoneFormatTitle,
                    countText = phoneFixItems.size.toString(),
                    actionLabel = if (phoneFixItems.isNotEmpty()) applyAllLabel else null,
                    onAction = {
                        haptics.tick()
                        pendingBatchApply = PendingBatchApply.PHONE_FORMAT
                    }
                )
                PharosInsetDivider(startIndent = IconDividerIndent)

                OverviewActionRow(
                    icon = Icons.Rounded.DriveFileRenameOutline,
                    title = nameCleanupTitle,
                    countText = nameSuggestionItems.size.toString(),
                    actionLabel = if (nameSuggestionItems.isNotEmpty()) applyAllLabel else null,
                    onAction = {
                        haptics.tick()
                        pendingBatchApply = PendingBatchApply.NAME_CLEANUP
                    }
                )
                PharosInsetDivider(startIndent = IconDividerIndent)

                OverviewCountRow(
                    icon = Icons.Rounded.PersonOutline,
                    title = incompleteTitle,
                    countText = incompleteContacts.size.toString()
                )
                PharosInsetDivider(startIndent = IconDividerIndent)

                OverviewNavigationRow(
                    icon = Icons.Rounded.RestoreFromTrash,
                    title = trashTitle,
                    countText = "$trashCount / $undoCount",
                    onClick = onOpenTrash
                )
            }
        }

        if (phoneFixItems.isNotEmpty()) {
            val hasMore = phoneFixItems.size > MAX_PREVIEW_ITEMS
            item(key = "phone_header", contentType = "section_header") {
                Spacer(modifier = Modifier.height(PharosSpacing.lg))
                CollapsibleSectionHeader(
                    title = phoneSectionTitle,
                    count = phoneFixItems.size,
                    expanded = phoneListExpanded,
                    onToggle = { phoneListExpanded = !phoneListExpanded }
                )
            }
            if (phoneListExpanded) {
                itemsIndexed(
                    items = visiblePhoneItems,
                    key = { _, item -> "phone_${item.contact.id}" },
                    contentType = { _, _ -> "phone_row" }
                ) { index, item ->
                    val isFirst = index == 0
                    val isLast = index == visiblePhoneItems.lastIndex && !hasMore
                    HygieneGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                        PhoneFixPreviewRow(
                            item = item,
                            unnamedLabel = unnamedLabel,
                            applyLabel = applyLabel,
                            onOpen = { onOpenContact(item.contact) },
                            onApply = {
                                val now = SystemClock.elapsedRealtime()
                                val prev = lastSinglePhoneApplyMs[item.contact.id] ?: 0L
                                if (now - prev >= ACTION_COOLDOWN_MS) {
                                    lastSinglePhoneApplyMs[item.contact.id] = now
                                    haptics.confirm()
                                    onApplySinglePhoneFix(item.contact)
                                }
                            }
                        )
                        if (index < visiblePhoneItems.lastIndex) {
                            PharosInsetDivider(startIndent = PreviewRowDividerIndent)
                        } else if (hasMore) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
                    }
                }
                if (hasMore) {
                    item(key = "phone_toggle", contentType = "toggle_row") {
                        HygieneGroupedItemSurface(isFirst = false, isLast = true) {
                            ShowAllToggleRow(
                                totalCount = phoneFixItems.size,
                                showingAll = showAllPhoneItems,
                                isRussian = isRussian,
                                onToggle = {
                                    haptics.tick()
                                    showAllPhoneItems = !showAllPhoneItems
                                }
                            )
                        }
                    }
                }
            }
        }

        if (nameSuggestionItems.isNotEmpty()) {
            val hasMore = nameSuggestionItems.size > MAX_PREVIEW_ITEMS
            item(key = "name_header", contentType = "section_header") {
                Spacer(modifier = Modifier.height(PharosSpacing.lg))
                CollapsibleSectionHeader(
                    title = nameSectionTitle,
                    count = nameSuggestionItems.size,
                    expanded = nameListExpanded,
                    onToggle = { nameListExpanded = !nameListExpanded }
                )
            }
            if (nameListExpanded) {
                itemsIndexed(
                    items = visibleNameItems,
                    key = { _, item -> "name_${item.contact.id}" },
                    contentType = { _, _ -> "name_row" }
                ) { index, item ->
                    val isFirst = index == 0
                    val isLast = index == visibleNameItems.lastIndex && !hasMore
                    HygieneGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                        NameSuggestionPreviewRow(
                            item = item,
                            unnamedLabel = unnamedLabel,
                            notePrefix = notePrefix,
                            applyLabel = applyLabel,
                            onOpen = { onOpenContact(item.contact) },
                            onApply = {
                                val now = SystemClock.elapsedRealtime()
                                val prev = lastSingleNameApplyMs[item.contact.id] ?: 0L
                                if (now - prev >= ACTION_COOLDOWN_MS) {
                                    lastSingleNameApplyMs[item.contact.id] = now
                                    haptics.confirm()
                                    onApplySingleNameFix(item.contact)
                                }
                            }
                        )
                        if (index < visibleNameItems.lastIndex) {
                            PharosInsetDivider(startIndent = PreviewRowDividerIndent)
                        } else if (hasMore) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
                    }
                }
                if (hasMore) {
                    item(key = "name_toggle", contentType = "toggle_row") {
                        HygieneGroupedItemSurface(isFirst = false, isLast = true) {
                            ShowAllToggleRow(
                                totalCount = nameSuggestionItems.size,
                                showingAll = showAllNameItems,
                                isRussian = isRussian,
                                onToggle = {
                                    haptics.tick()
                                    showAllNameItems = !showAllNameItems
                                }
                            )
                        }
                    }
                }
            }
        }

        if (incompleteContacts.isNotEmpty()) {
            val hasMore = incompleteContacts.size > MAX_PREVIEW_ITEMS
            item(key = "incomplete_header", contentType = "section_header") {
                Spacer(modifier = Modifier.height(PharosSpacing.lg))
                CollapsibleSectionHeader(
                    title = incompleteSectionTitle,
                    count = incompleteContacts.size,
                    expanded = incompleteListExpanded,
                    onToggle = { incompleteListExpanded = !incompleteListExpanded }
                )
            }
            if (incompleteListExpanded) {
                itemsIndexed(
                    items = visibleIncompleteItems,
                    key = { _, item -> "incomplete_${item.contact.id}" },
                    contentType = { _, _ -> "incomplete_row" }
                ) { index, item ->
                    val contact = item.contact
                    val resolvedName = contact.displayName.trim().ifBlank { unnamedLabel }
                    val photo = rememberContactPhotoBitmap(contact.photoUri)
                    val subtitle = when {
                        item.missingInfo && item.unnamed -> "$missingSubtitle · $missingNameLabel"
                        item.missingInfo -> missingSubtitle
                        else -> missingNameLabel
                    }
                    val isFirst = index == 0
                    val isLast = index == visibleIncompleteItems.lastIndex && !hasMore
                    HygieneGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                        PharosListRow(
                            title = resolvedName,
                            subtitle = subtitle,
                            leading = {
                                PharosAvatar(
                                    name = resolvedName,
                                    size = PreviewAvatarSize,
                                    photo = photo,
                                    isStarred = contact.favorite
                                )
                            },
                            trailing = {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            onClick = { onOpenContact(contact) }
                        )
                        if (index < visibleIncompleteItems.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                        } else if (hasMore) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
                    }
                }
                if (hasMore) {
                    item(key = "incomplete_toggle", contentType = "toggle_row") {
                        HygieneGroupedItemSurface(isFirst = false, isLast = true) {
                            ShowAllToggleRow(
                                totalCount = incompleteContacts.size,
                                showingAll = showAllIncompleteItems,
                                isRussian = isRussian,
                                onToggle = {
                                    haptics.tick()
                                    showAllIncompleteItems = !showAllIncompleteItems
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val activeBatchApply = pendingBatchApply
    if (activeBatchApply != null) {
        val targetCount = when (activeBatchApply) {
            PendingBatchApply.PHONE_FORMAT -> phoneFixItems.size
            PendingBatchApply.NAME_CLEANUP -> nameSuggestionItems.size
        }
        if (targetCount > 0) {
            val title = when (activeBatchApply) {
                PendingBatchApply.PHONE_FORMAT -> if (isRussian) {
                    "Форматировать все номера?"
                } else {
                    "Format all phone numbers?"
                }
                PendingBatchApply.NAME_CLEANUP -> if (isRussian) {
                    "Очистить все имена?"
                } else {
                    "Clean up all names?"
                }
            }
            val message = when (activeBatchApply) {
                PendingBatchApply.PHONE_FORMAT -> if (isRussian) {
                    "Изменения будут применены к контактам: $targetCount. Исходные значения сохранятся в истории отмен."
                } else {
                    "Formatting changes will be applied to $targetCount contacts. Original values are saved in undo history."
                }
                PendingBatchApply.NAME_CLEANUP -> if (isRussian) {
                    "Предложения будут применены к контактам: $targetCount. Исходные значения сохранятся в истории отмен."
                } else {
                    "Name suggestions will be applied to $targetCount contacts. Original values are saved in undo history."
                }
            }
            AlertDialog(
                onDismissRequest = { pendingBatchApply = null },
                title = { Text(text = title) },
                text = { Text(text = message) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val current = pendingBatchApply ?: return@TextButton
                            pendingBatchApply = null
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastBatchApplyMs < ACTION_COOLDOWN_MS) return@TextButton
                            lastBatchApplyMs = now
                            haptics.confirm()
                            when (current) {
                                PendingBatchApply.PHONE_FORMAT -> {
                                    if (phoneFixItems.isNotEmpty()) {
                                        onApplyPhoneFormatFixes(phoneFixItems.map { it.contact })
                                    }
                                }
                                PendingBatchApply.NAME_CLEANUP -> {
                                    if (nameSuggestionItems.isNotEmpty()) {
                                        onApplyNameSuggestions(nameSuggestionItems.map { it.contact })
                                    }
                                }
                            }
                        }
                    ) {
                        Text(
                            text = applyAllLabel,
                            color = PharosTheme.colors.accentInk
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingBatchApply = null }) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun HygieneGroupedItemSurface(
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
private fun OverviewNavigationRow(
    icon: ImageVector,
    title: String,
    countText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(OverviewIconSize)
        )
        Spacer(modifier = Modifier.width(IconSlotSpacing))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Text(
            text = countText,
            style = PharosTextStyles.tabularNumberBody,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun OverviewActionRow(
    icon: ImageVector,
    title: String,
    countText: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = if (actionLabel != null) PharosSpacing.xs else PharosSpacing.md,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(OverviewIconSize)
        )
        Spacer(modifier = Modifier.width(IconSlotSpacing))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = countText,
            style = PharosTextStyles.tabularNumberBody,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        if (actionLabel != null) {
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            TextButton(
                onClick = onAction,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OverviewCountRow(
    icon: ImageVector,
    title: String,
    countText: String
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
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(OverviewIconSize)
        )
        Spacer(modifier = Modifier.width(IconSlotSpacing))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Text(
            text = countText,
            style = PharosTextStyles.tabularNumberBody,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun CollapsibleSectionHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = PharosSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = count.toString(),
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(ExpandIconSize)
        )
    }
}

@Composable
private fun ShowAllToggleRow(
    totalCount: Int,
    showingAll: Boolean,
    isRussian: Boolean,
    onToggle: () -> Unit
) {
    val label = if (showingAll) {
        if (isRussian) "Свернуть" else "Show less"
    } else {
        if (isRussian) "Показать все ($totalCount)" else "Show all ($totalCount)"
    }
    TextButton(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.xs)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = PharosTheme.colors.accentInk,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PhoneFixPreviewRow(
    item: PhoneFixItem,
    unnamedLabel: String,
    applyLabel: String,
    onOpen: () -> Unit,
    onApply: () -> Unit
) {
    val resolvedName = item.contact.displayName.trim().ifBlank { unnamedLabel }
    val photo = rememberContactPhotoBitmap(item.contact.photoUri)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xs,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PharosAvatar(
            name = resolvedName,
            size = PreviewAvatarSize,
            photo = photo,
            isStarred = item.contact.favorite
        )
        Spacer(modifier = Modifier.width(IconSlotSpacing))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = resolvedName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            item.changes.take(MAX_PHONE_CHANGES_PER_ROW).forEach { change ->
                Text(
                    text = "${change.raw}$TRANSFORM_ARROW${change.normalized}",
                    style = PharosTextStyles.tabularNumberBody,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        TextButton(
            onClick = onApply,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = applyLabel,
                style = MaterialTheme.typography.labelLarge,
                color = PharosTheme.colors.accentInk,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NameSuggestionPreviewRow(
    item: NameSuggestionItem,
    unnamedLabel: String,
    notePrefix: String,
    applyLabel: String,
    onOpen: () -> Unit,
    onApply: () -> Unit
) {
    val resolvedName = item.contact.displayName.trim().ifBlank { unnamedLabel }
    val photo = rememberContactPhotoBitmap(item.contact.photoUri)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xs,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PharosAvatar(
            name = resolvedName,
            size = PreviewAvatarSize,
            photo = photo,
            isStarred = item.contact.favorite
        )
        Spacer(modifier = Modifier.width(IconSlotSpacing))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "${item.rawName}$TRANSFORM_ARROW${item.suggestion.cleanName}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (item.suggestion.note.isNotBlank()) {
                Text(
                    text = "$notePrefix: ${item.suggestion.note}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        TextButton(
            onClick = onApply,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = applyLabel,
                style = MaterialTheme.typography.labelLarge,
                color = PharosTheme.colors.accentInk,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun collectPhoneFixItems(contacts: List<ContactRecord>): List<PhoneFixItem> =
    contacts.mapNotNull { contact ->
        val changes = contact.effectivePhones().mapNotNull { entry ->
            val trimmed = entry.number.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val normalized = PhoneNormalizer.normalize(trimmed) ?: return@mapNotNull null
            if (normalized == trimmed) return@mapNotNull null
            PhoneFormatChange(raw = trimmed, normalized = normalized)
        }
        if (changes.isEmpty()) null else PhoneFixItem(contact = contact, changes = changes)
    }

private fun collectNameSuggestionItems(contacts: List<ContactRecord>): List<NameSuggestionItem> =
    contacts.mapNotNull { contact ->
        val trimmedName = contact.displayName.trim()
        if (isUnnamedDisplayName(trimmedName)) return@mapNotNull null
        val suggestion = NameAndNoteNormalizer.suggest(trimmedName)
        if (suggestion.score > 0) {
            NameSuggestionItem(contact = contact, rawName = trimmedName, suggestion = suggestion)
        } else {
            null
        }
    }

private fun collectIncompleteContacts(contacts: List<ContactRecord>): List<IncompleteContactItem> =
    contacts.mapNotNull { contact ->
        val unnamed = isUnnamedDisplayName(contact.displayName)
        val missingInfo = hasNoContactInfo(contact)
        if (unnamed || missingInfo) {
            IncompleteContactItem(
                contact = contact,
                missingInfo = missingInfo,
                unnamed = unnamed
            )
        } else {
            null
        }
    }

private fun isUnnamedDisplayName(rawName: String): Boolean {
    val trimmed = rawName.trim()
    return trimmed.isEmpty() ||
        trimmed.equals(DEFAULT_UNNAMED_RU, ignoreCase = true) ||
        trimmed.equals(DEFAULT_UNNAMED_EN, ignoreCase = true)
}

private fun hasNoContactInfo(contact: ContactRecord): Boolean =
    contact.effectivePhones().none { it.number.isNotBlank() } &&
        contact.effectiveEmails().none { it.address.isNotBlank() }
