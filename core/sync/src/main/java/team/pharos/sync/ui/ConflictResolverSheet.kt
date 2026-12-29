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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.sync.model.ConflictResolution
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncFieldValue

internal object ConflictSheetContentTypes {
    const val CONFLICT_ITEM = "conflict_resolver_item"
}

private val SheetShape = RoundedCornerShape(
    topStart = PharosCornerRadius.sheet,
    topEnd = PharosCornerRadius.sheet
)
private val ValueBlockShape = RoundedCornerShape(PharosCornerRadius.control)
private val ActionShape = RoundedCornerShape(PharosCornerRadius.control)
private val ConflictListContentPadding = PaddingValues(bottom = PharosSpacing.lg)
private val ConflictItemSpacing = Arrangement.spacedBy(PharosSpacing.sm)
private val ConflictBlocksSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val ConflictHeaderSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val ConflictBlockInnerSpacing = Arrangement.spacedBy(2.dp)
private val ConflictEditorActionEndSpacing = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End)
private val HeadingModifier = Modifier.semantics { heading() }
private val ConflictTouchTargetModifier = Modifier.defaultMinSize(
    minWidth = PharosSpacing.minTouchTarget,
    minHeight = PharosSpacing.minTouchTarget
)

internal fun seedConflictCustomText(conflict: SyncConflict): String = when {
    !conflict.localValue.deleted && conflict.localValue.value.isNotBlank() -> conflict.localValue.value
    !conflict.remoteValue.deleted -> conflict.remoteValue.value
    else -> ""
}

internal fun shouldStackConflictMetadata(fontScale: Float): Boolean =
    fontScale.isFinite() && fontScale >= SYNC_LARGE_FONT_SCALE

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictResolverSheet(
    conflicts: List<SyncConflict>,
    onResolve: (conflict: SyncConflict, resolution: ConflictResolution, customValue: String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    strings: SyncStrings = rememberSyncStrings()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val configLocale = rememberSyncLocale()
    val displayLocale = remember(configLocale, strings.isRussian) {
        resolveSyncDisplayLocale(configLocale, strings.isRussian)
    }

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
                .imePadding()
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
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = HeadingModifier
                    )
                    if (conflicts.isNotEmpty()) {
                        Text(
                            text = strings.conflictsCountSubtitle(conflicts.size),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = ConflictListContentPadding
                ) {
                    itemsIndexed(
                        items = conflicts,
                        key = { _, conflict -> conflict.id },
                        contentType = { _, _ -> ConflictSheetContentTypes.CONFLICT_ITEM }
                    ) { index, conflict ->
                        val resolveItem = remember(conflict, onResolve) {
                            { resolution: ConflictResolution, customValue: String? ->
                                onResolve(conflict, resolution, customValue)
                            }
                        }
                        ConflictItemRow(
                            conflict = conflict,
                            strings = strings,
                            displayLocale = displayLocale,
                            onResolve = resolveItem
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
    displayLocale: Locale,
    onResolve: (ConflictResolution, String?) -> Unit
) {
    val stackMetadata = shouldStackConflictMetadata(LocalDensity.current.fontScale)
    var editingCustom by remember(conflict.id) { mutableStateOf(false) }
    var customText by remember(conflict.id) {
        mutableStateOf(seedConflictCustomText(conflict))
    }

    val fieldTitle = remember(conflict.fieldName, strings) {
        strings.fieldDisplayName(conflict.fieldName)
    }
    val detectedLabel = remember(conflict.detectedAtMillis, displayLocale) {
        formatSyncTimestamp(conflict.detectedAtMillis, displayLocale)
    }
    val localTimestamp = remember(conflict.localValue.hlc, displayLocale) {
        formatHlcTimestamp(conflict.localValue.hlc, displayLocale)
    }
    val remoteTimestamp = remember(conflict.remoteValue.hlc, displayLocale) {
        formatHlcTimestamp(conflict.remoteValue.hlc, displayLocale)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md),
        verticalArrangement = ConflictItemSpacing
    ) {
        if (stackMetadata) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = ConflictBlockInnerSpacing
            ) {
                Text(
                    text = fieldTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = HeadingModifier
                )
                if (detectedLabel != null) {
                    Text(
                        text = detectedLabel,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = ConflictHeaderSpacing
            ) {
                Text(
                    text = fieldTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .then(HeadingModifier)
                )
                if (detectedLabel != null) {
                    Text(
                        text = detectedLabel,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = ConflictBlocksSpacing
        ) {
            ConflictValueBlock(
                label = strings.conflictLocalLabel,
                timestamp = localTimestamp,
                fieldValue = conflict.localValue,
                strings = strings,
                stackMetadata = stackMetadata
            )
            ConflictValueBlock(
                label = strings.conflictRemoteLabel,
                timestamp = remoteTimestamp,
                fieldValue = conflict.remoteValue,
                strings = strings,
                stackMetadata = stackMetadata
            )
        }

        if (editingCustom) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = ConflictBlocksSpacing
            ) {
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it },
                    label = {
                        Text(
                            text = strings.conflictCustomFieldLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    shape = ActionShape,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = ConflictEditorActionEndSpacing,
                    verticalArrangement = ConflictBlocksSpacing
                ) {
                    TextButton(
                        onClick = { editingCustom = false },
                        modifier = ConflictTouchTargetModifier
                    ) {
                        Text(
                            text = strings.actionCancel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = {
                            editingCustom = false
                            onResolve(ConflictResolution.MERGE_CUSTOM, customText)
                        },
                        shape = ActionShape,
                        modifier = ConflictTouchTargetModifier
                    ) {
                        Text(
                            text = strings.conflictApplyCustom,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = ConflictBlocksSpacing,
                verticalArrangement = ConflictBlocksSpacing
            ) {
                OutlinedButton(
                    onClick = { onResolve(ConflictResolution.KEEP_LOCAL, null) },
                    shape = ActionShape,
                    modifier = ConflictTouchTargetModifier
                ) {
                    Text(
                        text = strings.conflictKeepLocal,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { onResolve(ConflictResolution.KEEP_REMOTE, null) },
                    shape = ActionShape,
                    modifier = ConflictTouchTargetModifier
                ) {
                    Text(
                        text = strings.conflictKeepRemote,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = { editingCustom = true },
                    modifier = ConflictTouchTargetModifier
                ) {
                    Text(
                        text = strings.conflictCustomValue,
                        style = MaterialTheme.typography.labelLarge,
                        color = PharosTheme.colors.accentInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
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
    strings: SyncStrings,
    stackMetadata: Boolean
) {
    val labelMedium = MaterialTheme.typography.labelMedium
    val blockLabelStyle = remember(labelMedium) {
        labelMedium.copy(fontWeight = FontWeight.Medium)
    }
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
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
        verticalArrangement = ConflictBlockInnerSpacing
    ) {
        if (stackMetadata) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = ConflictBlockInnerSpacing
            ) {
                Text(
                    text = label,
                    style = blockLabelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (timestamp != null) {
                    Text(
                        text = timestamp,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = ConflictHeaderSpacing
            ) {
                Text(
                    text = label,
                    style = blockLabelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (timestamp != null) {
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
