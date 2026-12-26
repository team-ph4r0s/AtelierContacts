package team.pharos.contacts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val MAX_PREVIEW_ITEMS = 12
private const val MAX_PHONE_CHANGES_PER_ROW = 2
private const val TRANSFORM_ARROW = " \u2192 "
private const val DEFAULT_UNNAMED_RU = "Без имени"
private const val DEFAULT_UNNAMED_EN = "Unnamed"

private val OverviewIconSize = 22.dp
private val IconSlotSpacing = 14.dp
private val IconDividerIndent = 52.dp
private val PreviewAvatarSize = 38.dp
private val PreviewRowDividerIndent = PharosSpacing.md + PreviewAvatarSize + IconSlotSpacing
private val ExpandIconSize = 20.dp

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
            incompleteContacts.forEach { add(it.id) }
        }.size
    }

    val isAllClean = duplicateClusterCount == 0 && attentionContactCount == 0

    var phoneListExpanded by rememberSaveable { mutableStateOf(true) }
    var nameListExpanded by rememberSaveable { mutableStateOf(true) }
    var incompleteListExpanded by rememberSaveable { mutableStateOf(true) }
    var showAllPhoneItems by rememberSaveable { mutableStateOf(false) }
    var showAllNameItems by rememberSaveable { mutableStateOf(false) }
    var showAllIncompleteItems by rememberSaveable { mutableStateOf(false) }
    var pendingBatchApply by remember { mutableStateOf<PendingBatchApply?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
    ) {
        if (isAllClean) {
            PharosEmptyState(
                icon = Icons.Rounded.VerifiedUser,
                title = stringResource(R.string.hygiene_clean_title),
                description = stringResource(R.string.hygiene_clean_desc),
                modifier = Modifier.fillMaxWidth()
            )
            if (trashCount > 0 || undoCount > 0) {
                PharosGroupedSection {
                    OverviewNavigationRow(
                        icon = Icons.Rounded.RestoreFromTrash,
                        title = stringResource(R.string.hygiene_title_trash),
                        countText = "$trashCount / $undoCount",
                        onClick = onOpenTrash
                    )
                }
            }
            return@Column
        }

        val overviewTitle = if (attentionContactCount > 0) {
            val suffix = if (isRussian) {
                "внимание: $attentionContactCount"
            } else {
                "$attentionContactCount need attention"
            }
            "${stringResource(R.string.hygiene_section_overview)} · $suffix"
        } else {
            stringResource(R.string.hygiene_section_overview)
        }
        PharosGroupedSection(title = overviewTitle) {
            OverviewNavigationRow(
                icon = Icons.Rounded.ContentCopy,
                title = stringResource(R.string.hygiene_title_duplicates),
                countText = duplicateClusterCount.toString(),
                onClick = onOpenDuplicates
            )
            PharosInsetDivider(startIndent = IconDividerIndent)

            OverviewActionRow(
                icon = Icons.Rounded.Call,
                title = stringResource(R.string.hygiene_title_phone_format),
                countText = phoneFixItems.size.toString(),
                actionLabel = if (phoneFixItems.isNotEmpty()) {
                    stringResource(R.string.hygiene_apply_all)
                } else {
                    null
                },
                onAction = {
                    haptics.tick()
                    pendingBatchApply = PendingBatchApply.PHONE_FORMAT
                }
            )
            PharosInsetDivider(startIndent = IconDividerIndent)

            OverviewActionRow(
                icon = Icons.Rounded.DriveFileRenameOutline,
                title = stringResource(R.string.hygiene_title_name_cleanup),
                countText = nameSuggestionItems.size.toString(),
                actionLabel = if (nameSuggestionItems.isNotEmpty()) {
                    stringResource(R.string.hygiene_apply_all)
                } else {
                    null
                },
                onAction = {
                    haptics.tick()
                    pendingBatchApply = PendingBatchApply.NAME_CLEANUP
                }
            )
            PharosInsetDivider(startIndent = IconDividerIndent)

            OverviewCountRow(
                icon = Icons.Rounded.PersonOutline,
                title = stringResource(R.string.hygiene_title_incomplete),
                countText = incompleteContacts.size.toString()
            )
            PharosInsetDivider(startIndent = IconDividerIndent)

            OverviewNavigationRow(
                icon = Icons.Rounded.RestoreFromTrash,
                title = stringResource(R.string.hygiene_title_trash),
                countText = "$trashCount / $undoCount",
                onClick = onOpenTrash
            )
        }

        if (phoneFixItems.isNotEmpty()) {
            val hasMore = phoneFixItems.size > MAX_PREVIEW_ITEMS
            val visibleItems = remember(phoneFixItems, showAllPhoneItems) {
                if (showAllPhoneItems) phoneFixItems else phoneFixItems.take(MAX_PREVIEW_ITEMS)
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                CollapsibleSectionHeader(
                    title = stringResource(R.string.hygiene_section_phone_items),
                    count = phoneFixItems.size,
                    expanded = phoneListExpanded,
                    onToggle = { phoneListExpanded = !phoneListExpanded }
                )
                if (phoneListExpanded) {
                    PharosGroupedSection {
                        visibleItems.forEachIndexed { index, item ->
                            PhoneFixPreviewRow(
                                item = item,
                                unnamedLabel = unnamedLabel,
                                applyLabel = stringResource(R.string.hygiene_apply),
                                onOpen = { onOpenContact(item.contact) },
                                onApply = {
                                    haptics.confirm()
                                    onApplySinglePhoneFix(item.contact)
                                }
                            )
                            if (index < visibleItems.lastIndex) {
                                PharosInsetDivider(startIndent = PreviewRowDividerIndent)
                            }
                        }
                        if (hasMore) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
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
            val visibleItems = remember(nameSuggestionItems, showAllNameItems) {
                if (showAllNameItems) nameSuggestionItems else nameSuggestionItems.take(MAX_PREVIEW_ITEMS)
            }
            val notePrefix = stringResource(R.string.hygiene_note_prefix)
            Column(modifier = Modifier.fillMaxWidth()) {
                CollapsibleSectionHeader(
                    title = stringResource(R.string.hygiene_section_name_items),
                    count = nameSuggestionItems.size,
                    expanded = nameListExpanded,
                    onToggle = { nameListExpanded = !nameListExpanded }
                )
                if (nameListExpanded) {
                    PharosGroupedSection {
                        visibleItems.forEachIndexed { index, item ->
                            NameSuggestionPreviewRow(
                                item = item,
                                unnamedLabel = unnamedLabel,
                                notePrefix = notePrefix,
                                applyLabel = stringResource(R.string.hygiene_apply),
                                onOpen = { onOpenContact(item.contact) },
                                onApply = {
                                    haptics.confirm()
                                    onApplySingleNameFix(item.contact)
                                }
                            )
                            if (index < visibleItems.lastIndex) {
                                PharosInsetDivider(startIndent = PreviewRowDividerIndent)
                            }
                        }
                        if (hasMore) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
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
            val visibleItems = remember(incompleteContacts, showAllIncompleteItems) {
                if (showAllIncompleteItems) incompleteContacts else incompleteContacts.take(MAX_PREVIEW_ITEMS)
            }
            val missingSubtitle = stringResource(R.string.hygiene_missing_contact_info)
            val missingNameLabel = if (isRussian) "Нет имени" else "Missing name"
            Column(modifier = Modifier.fillMaxWidth()) {
                CollapsibleSectionHeader(
                    title = stringResource(R.string.hygiene_section_incomplete_items),
                    count = incompleteContacts.size,
                    expanded = incompleteListExpanded,
                    onToggle = { incompleteListExpanded = !incompleteListExpanded }
                )
                if (incompleteListExpanded) {
                    PharosGroupedSection {
                        visibleItems.forEachIndexed { index, contact ->
                            val resolvedName = contact.displayName.trim().ifBlank { unnamedLabel }
                            val photo = rememberContactPhotoBitmap(contact.photoUri)
                            val missingInfo = hasNoContactInfo(contact)
                            val unnamed = isUnnamedDisplayName(contact.displayName)
                            val subtitle = when {
                                missingInfo && unnamed -> "$missingSubtitle · $missingNameLabel"
                                missingInfo -> missingSubtitle
                                else -> missingNameLabel
                            }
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
                            if (index < visibleItems.lastIndex) {
                                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                            }
                        }
                        if (hasMore) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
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
                        pendingBatchApply = null
                        haptics.confirm()
                        when (activeBatchApply) {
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
                        text = stringResource(R.string.hygiene_apply_all),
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
            maxLines = 1,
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
            maxLines = 1,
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
                    maxLines = 1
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
            maxLines = 1,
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
            maxLines = 1,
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
            maxLines = 1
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            item.changes.take(MAX_PHONE_CHANGES_PER_ROW).forEach { change ->
                Text(
                    text = "${change.raw}$TRANSFORM_ARROW${change.normalized}",
                    style = PharosTextStyles.tabularNumberBody,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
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
                maxLines = 1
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (item.suggestion.note.isNotBlank()) {
                Text(
                    text = "$notePrefix: ${item.suggestion.note}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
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
                maxLines = 1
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

private fun collectIncompleteContacts(contacts: List<ContactRecord>): List<ContactRecord> =
    contacts.filter { contact ->
        isUnnamedDisplayName(contact.displayName) || hasNoContactInfo(contact)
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
