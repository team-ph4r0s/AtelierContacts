package team.pharos.sync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.sync.model.ConflictResolution
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncFieldValue

private val SheetShape = RoundedCornerShape(
    topStart = PharosCornerRadius.sheet,
    topEnd = PharosCornerRadius.sheet
)
private val ValueBlockShape = RoundedCornerShape(PharosCornerRadius.control)
private val ActionShape = RoundedCornerShape(PharosCornerRadius.control)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictResolverSheet(
    conflicts: List<SyncConflict>,
    onResolve: (conflict: SyncConflict, resolution: ConflictResolution, customValue: String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    strings: SyncStrings = remember { SyncStrings.defaultFor() }
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, bottom = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.conflictsSheetTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (conflicts.isNotEmpty()) {
                        Text(
                            text = strings.conflictsCountSubtitle(conflicts.size),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.closeContentDescription,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            PharosInsetDivider(startIndent = PharosSpacing.md)

            if (conflicts.isEmpty()) {
                PharosEmptyState(
                    icon = Icons.Rounded.CheckCircleOutline,
                    title = strings.conflictsEmptyTitle,
                    description = strings.conflictsEmptyDescription,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = PharosSpacing.lg)
                ) {
                    itemsIndexed(
                        items = conflicts,
                        key = { _, conflict -> conflict.id }
                    ) { index, conflict ->
                        ConflictItemRow(
                            conflict = conflict,
                            strings = strings,
                            onResolve = { resolution, customValue ->
                                onResolve(conflict, resolution, customValue)
                            }
                        )
                        if (index < conflicts.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConflictItemRow(
    conflict: SyncConflict,
    strings: SyncStrings,
    onResolve: (ConflictResolution, String?) -> Unit
) {
    var editingCustom by remember(conflict.id) { mutableStateOf(false) }
    var customText by remember(conflict.id) {
        val seed = when {
            !conflict.localValue.deleted && conflict.localValue.value.isNotBlank() -> conflict.localValue.value
            !conflict.remoteValue.deleted -> conflict.remoteValue.value
            else -> ""
        }
        mutableStateOf(seed)
    }

    val fieldTitle = remember(conflict.fieldName, strings) {
        strings.fieldDisplayName(conflict.fieldName)
    }
    val detectedLabel = remember(conflict.detectedAtMillis) {
        formatSyncTimestamp(conflict.detectedAtMillis)
    }
    val localTimestamp = remember(conflict.localValue.hlc) {
        formatHlcTimestamp(conflict.localValue.hlc)
    }
    val remoteTimestamp = remember(conflict.remoteValue.hlc) {
        formatHlcTimestamp(conflict.remoteValue.hlc)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = fieldTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (detectedLabel != null) {
                Text(
                    text = detectedLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            ConflictValueBlock(
                label = strings.conflictLocalLabel,
                timestamp = localTimestamp,
                fieldValue = conflict.localValue,
                strings = strings
            )
            ConflictValueBlock(
                label = strings.conflictRemoteLabel,
                timestamp = remoteTimestamp,
                fieldValue = conflict.remoteValue,
                strings = strings
            )
        }

        if (editingCustom) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it },
                    label = { Text(text = strings.conflictCustomFieldLabel) },
                    shape = ActionShape,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { editingCustom = false },
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = strings.actionCancel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = {
                            editingCustom = false
                            onResolve(ConflictResolution.MERGE_CUSTOM, customText)
                        },
                        shape = ActionShape,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(text = strings.conflictApplyCustom)
                    }
                }
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                OutlinedButton(
                    onClick = { onResolve(ConflictResolution.KEEP_LOCAL, null) },
                    shape = ActionShape,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.conflictKeepLocal,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                OutlinedButton(
                    onClick = { onResolve(ConflictResolution.KEEP_REMOTE, null) },
                    shape = ActionShape,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.conflictKeepRemote,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                TextButton(
                    onClick = { editingCustom = true },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.conflictCustomValue,
                        style = MaterialTheme.typography.labelLarge,
                        color = PharosTheme.colors.accentInk
                    )
                }
            }
        }
    }
}

@Composable
private fun ConflictValueBlock(
    label: String,
    timestamp: String?,
    fieldValue: SyncFieldValue,
    strings: SyncStrings
) {
    val displayText = when {
        fieldValue.deleted -> strings.conflictDeletedValue
        fieldValue.value.isBlank() -> strings.conflictEmptyValue
        else -> fieldValue.value
    }
    val isMuted = fieldValue.deleted || fieldValue.value.isBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ValueBlockShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (timestamp != null) {
                Text(
                    text = timestamp,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = displayText,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isMuted) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
    }
}
