package team.pharos.dialer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.common.DateTimeFormatters
import team.pharos.common.PhoneNormalizer
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.CallRecordingEntity

enum class RecordingsFilter { ALL, STARRED, WITH_NOTES, INCOMING, OUTGOING }
enum class RecordingsSort { NEWEST, LONGEST, LARGEST }

private const val DIRECTION_INCOMING = "INCOMING"
private const val DIRECTION_OUTGOING = "OUTGOING"
private const val MILLIS_PER_SECOND = 1000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L
private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
private const val PHONE_CANONICAL_SUFFIX_LENGTH = 10
private const val TABULAR_NUMBERS = "tnum"
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val RowAvatarSize = 42.dp
private val RowSlotSpacing = 12.dp
private val RowMinHeight = 68.dp
private val RowDividerIndent = 70.dp
private val DirectionIconSize = 14.dp
private val LockIconSize = 12.dp
private val SummaryLockIconSize = 13.dp
private val TrailingIconSize = 20.dp
private val SortIconSize = 16.dp
private val DropdownArrowSize = 18.dp
private val ChipDividerWidth = 1.dp
private val ChipDividerHeight = 20.dp
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)

@Composable
fun RecordingsScreen(
    recordings: List<CallRecordingEntity>,
    onOpenRecording: (CallRecordingEntity) -> Unit,
    onToggleStar: (CallRecordingEntity) -> Unit,
    onDeleteRecording: (CallRecordingEntity) -> Unit,
    onOpenDiagnostic: () -> Unit,
    modifier: Modifier = Modifier,
    filterPhone: String? = null,
    onClearFilterPhone: () -> Unit = {}
) {
    val haptics = rememberPharosHaptics()
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(RecordingsFilter.ALL) }
    var selectedSort by rememberSaveable { mutableStateOf(RecordingsSort.NEWEST) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    val activeFilterPhone = remember(filterPhone) {
        filterPhone?.trim()?.takeIf { it.isNotEmpty() }
    }

    if (recordings.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center
        ) {
            PharosEmptyState(
                icon = Icons.Rounded.Mic,
                title = stringResource(R.string.recordings_empty_title),
                description = stringResource(R.string.recordings_empty_desc),
                actionLabel = stringResource(R.string.recordings_open_diagnostic),
                onAction = onOpenDiagnostic
            )
        }
        return
    }

    val filteredRecordings = remember(recordings, query, selectedFilter, selectedSort, activeFilterPhone) {
        filterAndSortRecordings(
            recordings = recordings,
            query = query,
            filter = selectedFilter,
            sort = selectedSort,
            filterPhone = activeFilterPhone
        )
    }
    val totalSizeBytes = remember(recordings) {
        recordings.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
    }
    val hasActiveFilter = selectedFilter != RecordingsFilter.ALL ||
        query.isNotBlank() ||
        activeFilterPhone != null

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = stringResource(R.string.recordings_search_hint),
            clearContentDescription = stringResource(R.string.search_clear),
            modifier = Modifier.padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = PharosSpacing.xs
            )
        )

        RecordingsControlsRow(
            selectedSort = selectedSort,
            selectedFilter = selectedFilter,
            activeFilterPhone = activeFilterPhone,
            onClearFilterPhone = {
                haptics.tick()
                onClearFilterPhone()
            },
            onSelectSort = { sort ->
                haptics.tick()
                selectedSort = sort
            },
            onSelectFilter = { filter ->
                haptics.tick()
                selectedFilter = filter
            },
            modifier = Modifier.padding(top = PharosSpacing.xs)
        )

        RecordingsStorageSummaryRow(
            count = recordings.size,
            totalSizeBytes = totalSizeBytes,
            onOpenDiagnostic = onOpenDiagnostic,
            modifier = Modifier.padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.xs,
                top = 2.dp
            )
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (filteredRecordings.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    PharosEmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = stringResource(R.string.recordings_no_results_title),
                        description = stringResource(R.string.recordings_no_results_desc),
                        actionLabel = if (hasActiveFilter) {
                            stringResource(R.string.recordings_reset_filters)
                        } else {
                            null
                        },
                        onAction = if (hasActiveFilter) {
                            {
                                haptics.tick()
                                query = ""
                                selectedFilter = RecordingsFilter.ALL
                                if (activeFilterPhone != null) {
                                    onClearFilterPhone()
                                }
                            }
                        } else {
                            null
                        }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = PharosSpacing.screenHorizontal,
                        end = PharosSpacing.screenHorizontal,
                        top = PharosSpacing.xxs,
                        bottom = PharosSpacing.lg
                    )
                ) {
                    item(key = "recordings_group") {
                        PharosGroupedSection {
                            filteredRecordings.forEachIndexed { index, recording ->
                                key(recording.id) {
                                    RecordingRow(
                                        recording = recording,
                                        onOpen = { onOpenRecording(recording) },
                                        onToggleStar = {
                                            haptics.tick()
                                            onToggleStar(recording)
                                        },
                                        onRequestDelete = {
                                            haptics.warning()
                                            pendingDeleteId = recording.id
                                        }
                                    )
                                }
                                if (index < filteredRecordings.lastIndex) {
                                    PharosInsetDivider(startIndent = RowDividerIndent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val deleteTarget = remember(pendingDeleteId, recordings) {
        val targetId = pendingDeleteId ?: return@remember null
        recordings.firstOrNull { it.id == targetId }
    }
    if (deleteTarget != null) {
        DeleteRecordingConfirmDialog(
            recording = deleteTarget,
            onConfirm = {
                haptics.warning()
                onDeleteRecording(deleteTarget)
                pendingDeleteId = null
            },
            onDismiss = { pendingDeleteId = null }
        )
    }
}

@Composable
private fun RecordingsControlsRow(
    selectedSort: RecordingsSort,
    selectedFilter: RecordingsFilter,
    activeFilterPhone: String?,
    onClearFilterPhone: () -> Unit,
    onSelectSort: (RecordingsSort) -> Unit,
    onSelectFilter: (RecordingsFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val filters = remember {
        listOf(
            RecordingsFilter.ALL to R.string.filter_all,
            RecordingsFilter.STARRED to R.string.recordings_filter_starred,
            RecordingsFilter.WITH_NOTES to R.string.recordings_filter_with_notes,
            RecordingsFilter.INCOMING to R.string.filter_incoming,
            RecordingsFilter.OUTGOING to R.string.filter_outgoing
        )
    }

    if (isLargeFontScale) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            SortDropdownChip(
                selectedSort = selectedSort,
                onSelectSort = onSelectSort
            )
            Box(
                modifier = Modifier
                    .width(ChipDividerWidth)
                    .height(ChipDividerHeight)
                    .background(PharosTheme.colors.hairline)
            )
            RecordingsFilterChipsContent(
                filters = filters,
                selectedFilter = selectedFilter,
                activeFilterPhone = activeFilterPhone,
                onClearFilterPhone = onClearFilterPhone,
                onSelectFilter = onSelectFilter
            )
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.padding(start = PharosSpacing.screenHorizontal)) {
                SortDropdownChip(
                    selectedSort = selectedSort,
                    onSelectSort = onSelectSort
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Box(
                modifier = Modifier
                    .width(ChipDividerWidth)
                    .height(ChipDividerHeight)
                    .background(PharosTheme.colors.hairline)
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(start = PharosSpacing.xs, end = PharosSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                RecordingsFilterChipsContent(
                    filters = filters,
                    selectedFilter = selectedFilter,
                    activeFilterPhone = activeFilterPhone,
                    onClearFilterPhone = onClearFilterPhone,
                    onSelectFilter = onSelectFilter
                )
            }
        }
    }
}

@Composable
private fun RecordingsFilterChipsContent(
    filters: List<Pair<RecordingsFilter, Int>>,
    selectedFilter: RecordingsFilter,
    activeFilterPhone: String?,
    onClearFilterPhone: () -> Unit,
    onSelectFilter: (RecordingsFilter) -> Unit
) {
    if (activeFilterPhone != null) {
        val formattedPhone = remember(activeFilterPhone) {
            PhoneNormalizer.format(activeFilterPhone)
        }
        FilterChip(
            selected = true,
            onClick = onClearFilterPhone,
            label = {
                Text(
                    text = formattedPhone,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = TABULAR_NUMBERS
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_clear),
                    modifier = Modifier.size(SortIconSize)
                )
            },
            shape = ChipShape,
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = PharosTheme.colors.accentSoft,
                selectedLabelColor = PharosTheme.colors.accentInk,
                selectedTrailingIconColor = PharosTheme.colors.accentInk
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = true,
                borderColor = Color.Transparent,
                selectedBorderColor = Color.Transparent
            )
        )
    }
    filters.forEach { (filter, labelRes) ->
        val selected = filter == selectedFilter
        FilterChip(
            selected = selected,
            onClick = { onSelectFilter(filter) },
            label = {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false
                )
            },
            shape = ChipShape,
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = PharosTheme.colors.accentSoft,
                selectedLabelColor = PharosTheme.colors.accentInk,
                selectedLeadingIconColor = PharosTheme.colors.accentInk
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = PharosTheme.colors.hairline,
                selectedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun SortDropdownChip(
    selectedSort: RecordingsSort,
    onSelectSort: (RecordingsSort) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val isRu = Locale.getDefault().language.equals("ru", ignoreCase = true)
    val isNonDefault = selectedSort != RecordingsSort.NEWEST
    val sortOptions = remember {
        listOf(
            RecordingsSort.NEWEST,
            RecordingsSort.LONGEST,
            RecordingsSort.LARGEST
        )
    }

    Box {
        FilterChip(
            selected = isNonDefault,
            onClick = { expanded = true },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = stringResource(R.string.recordings_sort_cd),
                    modifier = Modifier.size(SortIconSize)
                )
            },
            label = {
                Text(
                    text = sortLabel(selectedSort, isRu),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(DropdownArrowSize)
                )
            },
            shape = ChipShape,
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = PharosTheme.colors.accentSoft,
                selectedLabelColor = PharosTheme.colors.accentInk,
                selectedLeadingIconColor = PharosTheme.colors.accentInk,
                selectedTrailingIconColor = PharosTheme.colors.accentInk
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = isNonDefault,
                borderColor = PharosTheme.colors.hairline,
                selectedBorderColor = Color.Transparent
            )
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            sortOptions.forEach { sort ->
                val isCurrent = sort == selectedSort
                DropdownMenuItem(
                    text = {
                        Text(
                            text = sortLabel(sort, isRu),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCurrent) {
                                PharosTheme.colors.accentInk
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    },
                    trailingIcon = if (isCurrent) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = PharosTheme.colors.accentInk,
                                modifier = Modifier.size(DropdownArrowSize)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        if (!isCurrent) {
                            onSelectSort(sort)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun RecordingsStorageSummaryRow(
    count: Int,
    totalSizeBytes: Long,
    onOpenDiagnostic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val locale = Locale.getDefault()
    val formattedSize = remember(totalSizeBytes, locale) {
        formatStorageSize(totalSizeBytes, locale)
    }

    if (isLargeFontScale) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.recordings_encrypted_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(SummaryLockIconSize)
                )
                Text(
                    text = stringResource(R.string.recordings_storage_summary, count, formattedSize),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onOpenDiagnostic,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.recordings_open_diagnostic),
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.recordings_encrypted_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(SummaryLockIconSize)
                )
                Text(
                    text = stringResource(R.string.recordings_storage_summary, count, formattedSize),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            TextButton(
                onClick = onOpenDiagnostic,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.recordings_open_diagnostic),
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecordingRow(
    recording: CallRecordingEntity,
    onOpen: () -> Unit,
    onToggleStar: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val unknownLabel = stringResource(R.string.recents_unknown)
    val displayTitle = remember(recording.contactName, recording.phoneNumber, unknownLabel) {
        recordingDisplayTitle(recording, unknownLabel)
    }
    val (directionIcon, directionTint) = recordingDirectionVisuals(recording.direction)
    val directionDescription = stringResource(recordingDirectionLabelRes(recording.direction))
    val metaText = remember(recording.startedAtMillis, recording.durationMs) {
        buildRecordingMeta(recording.startedAtMillis, recording.durationMs)
    }
    val formatLabel = remember(recording.format) {
        recording.format.trim().uppercase(Locale.ROOT)
    }
    val trimmedNote = remember(recording.note) { recording.note.trim() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = RowMinHeight)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = 10.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PharosAvatar(
            name = displayTitle,
            size = RowAvatarSize,
            isStarred = recording.isStarred
        )

        Spacer(modifier = Modifier.width(RowSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (isLargeFontScale) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = directionIcon,
                    contentDescription = directionDescription,
                    tint = directionTint,
                    modifier = Modifier.size(DirectionIconSize)
                )
                Text(
                    text = metaText,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLargeFontScale) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.recordings_encrypted_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(LockIconSize)
                )
                if (formatLabel.isNotEmpty()) {
                    Text(
                        text = formatLabel,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (trimmedNote.isNotEmpty()) {
                Text(
                    text = trimmedNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLargeFontScale) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onToggleStar,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = if (recording.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                contentDescription = stringResource(
                    if (recording.isStarred) R.string.recordings_unstar else R.string.recordings_star
                ),
                tint = if (recording.isStarred) {
                    PharosTheme.colors.warning
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(TrailingIconSize)
            )
        }

        IconButton(
            onClick = onRequestDelete,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.recordings_delete_action),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(TrailingIconSize)
            )
        }
    }
}

@Composable
private fun DeleteRecordingConfirmDialog(
    recording: CallRecordingEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val unknownLabel = stringResource(R.string.recents_unknown)
    val displayTitle = remember(recording.contactName, recording.phoneNumber, unknownLabel) {
        recordingDisplayTitle(recording, unknownLabel)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.recordings_delete_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = stringResource(R.string.recordings_delete_dialog_desc, displayTitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.recordings_delete_confirm),
                    color = PharosTheme.colors.danger
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun recordingDirectionVisuals(direction: String): Pair<ImageVector, Color> = when {
    direction.equals(DIRECTION_INCOMING, ignoreCase = true) ->
        Icons.AutoMirrored.Rounded.CallReceived to PharosTheme.colors.success
    direction.equals(DIRECTION_OUTGOING, ignoreCase = true) ->
        Icons.AutoMirrored.Rounded.CallMade to MaterialTheme.colorScheme.onSurfaceVariant
    else ->
        Icons.Rounded.Call to MaterialTheme.colorScheme.onSurfaceVariant
}

private fun recordingDirectionLabelRes(direction: String): Int = when {
    direction.equals(DIRECTION_INCOMING, ignoreCase = true) ->
        R.string.recording_player_direction_incoming
    direction.equals(DIRECTION_OUTGOING, ignoreCase = true) ->
        R.string.recording_player_direction_outgoing
    else ->
        R.string.recording_player_direction_call
}

private fun sortLabel(sort: RecordingsSort, isRu: Boolean): String = when (sort) {
    RecordingsSort.NEWEST -> if (isRu) "По дате" else "By date"
    RecordingsSort.LONGEST -> if (isRu) "По длительности" else "By duration"
    RecordingsSort.LARGEST -> if (isRu) "По размеру" else "By size"
}

private fun filterAndSortRecordings(
    recordings: List<CallRecordingEntity>,
    query: String,
    filter: RecordingsFilter,
    sort: RecordingsSort,
    filterPhone: String? = null
): List<CallRecordingEntity> {
    val trimmedQuery = query.trim()
    val lowercaseQuery = trimmedQuery.lowercase(Locale.getDefault())
    val queryDigits = PhoneNormalizer.searchableDigits(trimmedQuery)
    val trimmedFilterPhone = filterPhone?.trim().orEmpty()
    val filterPhoneLower = trimmedFilterPhone.lowercase(Locale.getDefault())
    val filterPhoneKey = if (trimmedFilterPhone.isNotEmpty()) {
        PhoneNormalizer.canonicalComparisonKey(trimmedFilterPhone)
    } else {
        null
    }
    val filterPhoneDigits = if (trimmedFilterPhone.isNotEmpty()) {
        PhoneNormalizer.searchableDigits(trimmedFilterPhone)
    } else {
        ""
    }

    val filtered = recordings.filter { recording ->
        matchesRecordingPhoneFilter(recording.phoneNumber, filterPhoneKey, filterPhoneDigits, filterPhoneLower) &&
            matchesRecordingFilter(recording, filter) &&
            (trimmedQuery.isEmpty() || matchesRecordingQuery(recording, lowercaseQuery, queryDigits))
    }

    val comparator = when (sort) {
        RecordingsSort.NEWEST ->
            compareByDescending<CallRecordingEntity> { it.startedAtMillis }
                .thenByDescending { it.id }
        RecordingsSort.LONGEST ->
            compareByDescending<CallRecordingEntity> { it.durationMs }
                .thenByDescending { it.startedAtMillis }
                .thenByDescending { it.id }
        RecordingsSort.LARGEST ->
            compareByDescending<CallRecordingEntity> { it.fileSizeBytes }
                .thenByDescending { it.startedAtMillis }
                .thenByDescending { it.id }
    }
    return filtered.sortedWith(comparator)
}

private fun matchesRecordingPhoneFilter(
    recordingPhone: String,
    filterKey: String?,
    filterDigits: String,
    trimmedFilterLower: String
): Boolean {
    if (trimmedFilterLower.isEmpty()) return true
    val recordingKey = PhoneNormalizer.canonicalComparisonKey(recordingPhone)
    if (filterKey != null && recordingKey != null) {
        return recordingKey == filterKey
    }
    val recordingDigits = PhoneNormalizer.searchableDigits(recordingPhone)
    if (filterDigits.isNotEmpty() && recordingDigits.isNotEmpty()) {
        if (recordingDigits == filterDigits) return true
        if (filterDigits.length >= PHONE_CANONICAL_SUFFIX_LENGTH &&
            recordingDigits.length >= PHONE_CANONICAL_SUFFIX_LENGTH
        ) {
            return recordingDigits.takeLast(PHONE_CANONICAL_SUFFIX_LENGTH) ==
                filterDigits.takeLast(PHONE_CANONICAL_SUFFIX_LENGTH)
        }
    }
    return recordingPhone.trim().equals(trimmedFilterLower, ignoreCase = true)
}

private fun matchesRecordingFilter(
    recording: CallRecordingEntity,
    filter: RecordingsFilter
): Boolean = when (filter) {
    RecordingsFilter.ALL -> true
    RecordingsFilter.STARRED -> recording.isStarred
    RecordingsFilter.WITH_NOTES -> recording.note.isNotBlank()
    RecordingsFilter.INCOMING -> recording.direction.equals(DIRECTION_INCOMING, ignoreCase = true)
    RecordingsFilter.OUTGOING -> recording.direction.equals(DIRECTION_OUTGOING, ignoreCase = true)
}

private fun matchesRecordingQuery(
    recording: CallRecordingEntity,
    lowercaseQuery: String,
    queryDigits: String
): Boolean {
    val locale = Locale.getDefault()
    if (recording.contactName.lowercase(locale).contains(lowercaseQuery)) return true
    if (recording.phoneNumber.lowercase(locale).contains(lowercaseQuery)) return true
    if (recording.note.lowercase(locale).contains(lowercaseQuery)) return true
    if (queryDigits.isNotEmpty() && PhoneNormalizer.searchableDigits(recording.phoneNumber).contains(queryDigits)) {
        return true
    }
    return false
}

private fun recordingDisplayTitle(
    recording: CallRecordingEntity,
    unknownLabel: String
): String {
    val name = recording.contactName.trim()
    if (name.isNotEmpty()) return name
    val phone = recording.phoneNumber.trim()
    if (phone.isNotEmpty()) return PhoneNormalizer.format(phone)
    return unknownLabel
}

private fun buildRecordingMeta(startedAtMillis: Long, durationMs: Long): String {
    val timeText = formatRecordingTimestamp(startedAtMillis)
    val durationText = formatRecordingDuration(durationMs)
    return if (timeText.isEmpty()) durationText else "$timeText · $durationText"
}

private fun formatRecordingDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / MILLIS_PER_SECOND
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

private fun formatRecordingTimestamp(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return ""
    val locale = Locale.getDefault()
    val zone = ZoneId.systemDefault()
    val zoned = Instant.ofEpochMilli(timestampMillis).atZone(zone)
    val date = zoned.toLocalDate()
    val today = LocalDate.now(zone)
    val timeText = DateTimeFormatter.ofPattern("HH:mm", locale).format(zoned.toLocalTime())
    return when (date) {
        today -> timeText
        today.minusDays(1) -> "${DateTimeFormatters.formatRelativeDay(date, today, locale)}, $timeText"
        else -> {
            val pattern = if (date.year == today.year) "d MMM, HH:mm" else "d MMM yyyy"
            DateTimeFormatter.ofPattern(pattern, locale).format(zoned)
        }
    }
}

private fun formatStorageSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    val isRu = locale.language.equals("ru", ignoreCase = true)
    val mbUnit = if (isRu) "МБ" else "MB"
    val kbUnit = if (isRu) "КБ" else "KB"
    return when {
        safeBytes >= BYTES_PER_MB -> String.format(
            locale,
            "%.1f %s",
            safeBytes.toDouble() / BYTES_PER_MB,
            mbUnit
        )
        safeBytes >= BYTES_PER_KB -> String.format(
            locale,
            "%.1f %s",
            safeBytes.toDouble() / BYTES_PER_KB,
            kbUnit
        )
        else -> String.format(locale, "%d %s", if (safeBytes == 0L) 0L else 1L, kbUnit)
    }
}
