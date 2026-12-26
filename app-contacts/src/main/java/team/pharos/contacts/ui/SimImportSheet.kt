package team.pharos.contacts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SimCardAlert
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.contacts.R
import team.pharos.contacts.data.SimContactItem
import team.pharos.contacts.data.SimReadResult
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val ChecklistMaxHeight = 380.dp
private val StateIconPlateSize = 56.dp
private val StateIconSize = 26.dp
private val LoadingIndicatorSize = 32.dp
private val LoadingStrokeWidth = 3.dp
private val HairlineThickness = 0.5.dp
private val CheckboxToTextSpacing = 12.dp
private val RowDividerIndent = PharosSpacing.md + 40.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val BadgeShape = RoundedCornerShape(PharosCornerRadius.chip)
private const val WARNING_BG_ALPHA = 0.12f

private val StringSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() }
)

@Composable
fun SimImportSheetContent(
    simReadResult: SimReadResult?,
    isLoading: Boolean,
    onImportSelected: (List<SimContactItem>) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(top = PharosSpacing.sm, bottom = PharosSpacing.md)
    ) {
        Text(
            text = stringResource(R.string.sim_import_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.lg)
        )

        when {
            isLoading || simReadResult == null -> {
                SimLoadingContent()
            }

            simReadResult is SimReadResult.Unavailable -> {
                SimUnavailableContent(
                    reason = simReadResult.reason,
                    onRetry = onRetry,
                    onDismiss = onDismiss
                )
            }

            simReadResult is SimReadResult.Empty ||
                (simReadResult is SimReadResult.Success && simReadResult.contacts.isEmpty()) -> {
                SimEmptyContent(onDismiss = onDismiss)
            }

            simReadResult is SimReadResult.Success -> {
                SimContactsChecklistContent(
                    contacts = simReadResult.contacts,
                    existingCount = simReadResult.existingCount,
                    newCount = simReadResult.newCount,
                    skippedDuplicateCount = simReadResult.skippedDuplicateCount,
                    onImportSelected = onImportSelected,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

@Composable
private fun SimLoadingContent() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xl, vertical = PharosSpacing.xxl)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(LoadingIndicatorSize),
            strokeWidth = LoadingStrokeWidth
        )
        Text(
            text = stringResource(R.string.sim_import_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SimUnavailableContent(
    reason: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val description = reason.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.sim_import_unavailable_desc)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xl, vertical = PharosSpacing.xl)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(StateIconPlateSize)
                .clip(CircleShape)
                .background(PharosTheme.colors.warning.copy(alpha = WARNING_BG_ALPHA)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.SimCardAlert,
                contentDescription = null,
                tint = PharosTheme.colors.warning,
                modifier = Modifier.size(StateIconSize)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.md))

        Text(
            text = stringResource(R.string.sim_import_unavailable_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(PharosSpacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = ControlShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onRetry,
                shape = ControlShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.contacts_retry),
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SimEmptyContent(onDismiss: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PharosEmptyState(
            icon = Icons.Rounded.SimCard,
            title = stringResource(R.string.sim_import_empty_title),
            description = stringResource(R.string.sim_import_empty_desc)
        )
        TextButton(
            onClick = onDismiss,
            modifier = Modifier
                .padding(horizontal = PharosSpacing.lg)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(text = stringResource(R.string.action_close))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimContactsChecklistContent(
    contacts: List<SimContactItem>,
    existingCount: Int,
    newCount: Int,
    skippedDuplicateCount: Int,
    onImportSelected: (List<SimContactItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val isRussian = remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }

    val safeExistingCount = existingCount.coerceAtLeast(0)
    val safeNewCount = newCount.coerceAtLeast(0)
    val safeSkippedDuplicates = skippedDuplicateCount.coerceAtLeast(0)
    val canFilterNewOnly = safeExistingCount > 0 && safeNewCount > 0

    val newIds = remember(contacts) {
        contacts.asSequence()
            .filterNot(SimContactItem::alreadyExists)
            .map(SimContactItem::id)
            .toSet()
    }
    val validIds = remember(contacts) {
        contacts.mapTo(HashSet(contacts.size), SimContactItem::id)
    }
    val contactsSignature = remember(contacts) {
        "${contacts.size}:${contacts.joinToString("|") { it.id }.hashCode()}"
    }

    var showOnlyNew by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable(contactsSignature, stateSaver = StringSetSaver) {
        mutableStateOf(newIds)
    }

    val effectiveSelectedIds = remember(selectedIds, validIds) {
        selectedIds.filterTo(LinkedHashSet()) { it in validIds }
    }
    val visibleContacts = remember(contacts, showOnlyNew, canFilterNewOnly) {
        if (showOnlyNew && canFilterNewOnly) {
            contacts.filterNot(SimContactItem::alreadyExists)
        } else {
            contacts
        }
    }

    val selectedCount = effectiveSelectedIds.size
    val allSelectableAreSelected = if (newIds.isNotEmpty()) {
        newIds.all { it in effectiveSelectedIds }
    } else {
        effectiveSelectedIds.size == contacts.size
    }

    Spacer(modifier = Modifier.height(PharosSpacing.xxs))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PharosSpacing.lg, end = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Text(
            text = formatSimSummary(
                newCount = safeNewCount,
                existingCount = safeExistingCount,
                skippedDuplicateCount = safeSkippedDuplicates,
                isRussian = isRussian
            ),
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            verticalArrangement = Arrangement.Center
        ) {
            if (canFilterNewOnly) {
                FilterChip(
                    selected = showOnlyNew,
                    onClick = {
                        haptics.tick()
                        showOnlyNew = !showOnlyNew
                    },
                    label = {
                        Text(
                            text = if (isRussian) "Только новые" else "Only new",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            TextButton(
                onClick = {
                    haptics.tick()
                    selectedIds = if (allSelectableAreSelected) {
                        emptySet()
                    } else if (newIds.isNotEmpty()) {
                        newIds
                    } else {
                        contacts.map(SimContactItem::id).toSet()
                    }
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (allSelectableAreSelected) {
                        stringResource(R.string.sim_import_clear_selection)
                    } else {
                        stringResource(R.string.action_select_all)
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    HorizontalDivider(thickness = HairlineThickness, color = PharosTheme.colors.hairline)

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = ChecklistMaxHeight),
        contentPadding = PaddingValues(vertical = PharosSpacing.xxs)
    ) {
        itemsIndexed(
            items = visibleContacts,
            key = { _, item -> item.id }
        ) { index, item ->
            val isSelected = item.id in effectiveSelectedIds
            SimContactRow(
                item = item,
                isSelected = isSelected,
                onToggle = { checked ->
                    haptics.tick()
                    selectedIds = if (checked) {
                        effectiveSelectedIds + item.id
                    } else {
                        effectiveSelectedIds - item.id
                    }
                }
            )
            if (index < visibleContacts.lastIndex) {
                PharosInsetDivider(startIndent = RowDividerIndent)
            }
        }
    }

    HorizontalDivider(thickness = HairlineThickness, color = PharosTheme.colors.hairline)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.lg,
                end = PharosSpacing.lg,
                top = PharosSpacing.md
            ),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        OutlinedButton(
            onClick = onDismiss,
            shape = ControlShape,
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.action_cancel),
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            onClick = {
                haptics.confirm()
                onImportSelected(contacts.filter { it.id in effectiveSelectedIds })
            },
            enabled = selectedCount > 0,
            shape = ControlShape,
            modifier = Modifier
                .weight(1.35f)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.sim_import_action_count, selectedCount),
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatSimSummary(
    newCount: Int,
    existingCount: Int,
    skippedDuplicateCount: Int,
    isRussian: Boolean
): String {
    val parts = buildList {
        if (isRussian) {
            add("Новых: $newCount")
            if (existingCount > 0) add("Уже есть: $existingCount")
            if (skippedDuplicateCount > 0) add("Дубликатов: $skippedDuplicateCount")
        } else {
            add("$newCount new")
            if (existingCount > 0) add("$existingCount saved")
            if (skippedDuplicateCount > 0) {
                add(if (skippedDuplicateCount == 1) "1 duplicate skipped" else "$skippedDuplicateCount duplicates skipped")
            }
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun SimContactRow(
    item: SimContactItem,
    isSelected: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val displayName = item.name.ifBlank { stringResource(R.string.contacts_unnamed) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .toggleable(
                value = isSelected,
                role = Role.Checkbox,
                onValueChange = onToggle
            )
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = isSelected,
            onCheckedChange = null
        )

        Spacer(modifier = Modifier.width(CheckboxToTextSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = if (item.alreadyExists) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.phone,
                style = PharosTextStyles.tabularNumberBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (item.alreadyExists) {
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.sim_import_already_exists),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(BadgeShape)
                    .background(PharosTheme.colors.surfaceSubtle)
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
            )
        }
    }
}
