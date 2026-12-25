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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosLoadingListSkeleton
import team.pharos.design.components.PharosPermissionState
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.CallDirection
import team.pharos.dialer.data.CallLogEntry
import team.pharos.dialer.data.CallLogFilter
import team.pharos.dialer.data.GroupedCallLogItem
import team.pharos.dialer.telecom.SimAccountInfo

private val RowAvatarSize = 42.dp
private val SheetAvatarSize = 44.dp
private val RowSlotSpacing = 14.dp
private val DirectionIconSize = 15.dp
private val TrailingIconSize = 20.dp
private val SheetIconSize = 22.dp
private val CallRowMinHeight = 64.dp
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private const val MILLIS_PER_SECOND = 1000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentsScreen(
    uiState: DialerUiState,
    onSelectFilter: (CallLogFilter) -> Unit,
    onQueryChange: (String) -> Unit,
    onCallClick: (String, SimAccountInfo?) -> Unit,
    onSmsClick: (String) -> Unit,
    onAddContactClick: (String) -> Unit,
    onBlockNumberClick: (String, String) -> Unit,
    onDeleteGroup: (List<Long>) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenRecording: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    var selectedGroup by remember { mutableStateOf<GroupedCallLogItem?>(null) }

    if (!uiState.hasCallLogPermission) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            PharosPermissionState(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.recents_permission_title),
                description = stringResource(R.string.recents_permission_desc),
                grantLabel = stringResource(R.string.permission_grant_action),
                onGrant = {
                    haptics.confirm()
                    onRequestPermissions()
                }
            )
        }
        return
    }

    val hasEntries = uiState.callLog.isNotEmpty()
    val hasActiveFilter = uiState.callLogFilter != CallLogFilter.ALL || uiState.callLogQuery.isNotBlank()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (hasEntries) {
            PharosSearchBar(
                query = uiState.callLogQuery,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.recents_search_hint),
                clearContentDescription = stringResource(R.string.search_clear),
                modifier = Modifier.padding(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.xs
                )
            )

            CallLogFilterChipRow(
                selectedFilter = uiState.callLogFilter,
                onSelectFilter = { filter ->
                    haptics.tick()
                    onSelectFilter(filter)
                },
                modifier = Modifier.padding(top = PharosSpacing.xs, bottom = PharosSpacing.xxs)
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                uiState.isLoading && !hasEntries -> {
                    PharosLoadingListSkeleton(
                        rowCount = 8,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                !hasEntries -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        PharosEmptyState(
                            icon = Icons.Rounded.History,
                            title = stringResource(R.string.recents_empty_title),
                            description = stringResource(R.string.recents_empty_desc)
                        )
                    }
                }

                uiState.groupedCallLog.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        PharosEmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = stringResource(R.string.recents_no_results_title),
                            description = stringResource(R.string.recents_no_results_desc),
                            actionLabel = if (hasActiveFilter) {
                                stringResource(R.string.recents_reset_filters)
                            } else {
                                null
                            },
                            onAction = if (hasActiveFilter) {
                                {
                                    haptics.tick()
                                    onQueryChange("")
                                    onSelectFilter(CallLogFilter.ALL)
                                }
                            } else {
                                null
                            }
                        )
                    }
                }

                else -> {
                    val items = uiState.groupedCallLog
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = PharosSpacing.lg)
                    ) {
                        itemsIndexed(
                            items = items,
                            key = { _, item -> item.key }
                        ) { index, item ->
                            RecentCallRow(
                                item = item,
                                onRowClick = {
                                    haptics.tick()
                                    selectedGroup = item
                                },
                                onCallClick = {
                                    haptics.confirm()
                                    onCallClick(item.primary.number, null)
                                },
                                onOpenRecording = { recordingId ->
                                    haptics.tick()
                                    onOpenRecording(recordingId)
                                }
                            )
                            if (index < items.lastIndex) {
                                PharosInsetDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    val activeGroup = selectedGroup
    if (activeGroup != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { selectedGroup = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CallLogActionsSheet(
                item = activeGroup,
                simAccounts = uiState.simAccounts,
                onCallClick = { sim ->
                    val number = activeGroup.primary.number
                    selectedGroup = null
                    haptics.confirm()
                    onCallClick(number, sim)
                },
                onSmsClick = {
                    val number = activeGroup.primary.number
                    selectedGroup = null
                    haptics.tick()
                    onSmsClick(number)
                },
                onAddContactClick = {
                    val number = activeGroup.primary.number
                    selectedGroup = null
                    haptics.tick()
                    onAddContactClick(number)
                },
                onOpenRecording = { recordingId ->
                    selectedGroup = null
                    haptics.tick()
                    onOpenRecording(recordingId)
                },
                onBlockNumberClick = {
                    val number = activeGroup.primary.number
                    val label = activeGroup.primary.contactName
                    selectedGroup = null
                    haptics.warning()
                    onBlockNumberClick(number, label)
                },
                onDeleteGroup = {
                    val ids = activeGroup.entryIds
                    selectedGroup = null
                    haptics.warning()
                    onDeleteGroup(ids)
                }
            )
        }
    }
}

@Composable
private fun CallLogFilterChipRow(
    selectedFilter: CallLogFilter,
    onSelectFilter: (CallLogFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val filters = remember {
        listOf(
            CallLogFilter.ALL to R.string.filter_all,
            CallLogFilter.MISSED to R.string.filter_missed,
            CallLogFilter.INCOMING to R.string.filter_incoming,
            CallLogFilter.OUTGOING to R.string.filter_outgoing,
            CallLogFilter.RECORDED to R.string.filter_recorded
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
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
}

@Composable
private fun RecentCallRow(
    item: GroupedCallLogItem,
    onRowClick: () -> Unit,
    onCallClick: () -> Unit,
    onOpenRecording: (Long) -> Unit
) {
    val entry = item.primary
    val unknownLabel = stringResource(R.string.recents_unknown)
    val formattedPhone = remember(entry.number) {
        if (entry.number.isBlank()) "" else PhoneNormalizer.format(entry.number)
    }
    val hasContactName = entry.contactName.isNotBlank()
    val displayTitle = when {
        hasContactName -> entry.contactName
        formattedPhone.isNotEmpty() -> formattedPhone
        else -> unknownLabel
    }
    val isMissedOrRejected = entry.direction == CallDirection.MISSED ||
        entry.direction == CallDirection.REJECTED
    val isUnreadMissed = isMissedOrRejected && !entry.isRead
    val titleColor = if (isMissedOrRejected) {
        PharosTheme.colors.danger
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val metaLine = remember(entry.timestampMillis, entry.durationSeconds, formattedPhone, hasContactName) {
        buildMetaSummary(
            entry = entry,
            formattedPhone = formattedPhone,
            includePhone = hasContactName
        )
    }
    val (directionIcon, directionTint) = directionVisuals(entry.direction)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = CallRowMinHeight)
            .clickable(role = Role.Button, onClick = onRowClick)
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.xxs,
                top = 10.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PharosAvatar(
            name = displayTitle,
            size = RowAvatarSize
        )

        Spacer(modifier = Modifier.width(RowSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isUnreadMissed) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.count > 1) {
                    Text(
                        text = "(${item.count})",
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = directionIcon,
                    contentDescription = null,
                    tint = directionTint,
                    modifier = Modifier.size(DirectionIconSize)
                )
                Text(
                    text = metaLine,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val recordingId = entry.recordingId
        if (entry.hasRecording && recordingId != null) {
            IconButton(
                onClick = { onOpenRecording(recordingId) },
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.recents_open_recording),
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(TrailingIconSize)
                )
            }
        }

        if (entry.number.isNotBlank()) {
            IconButton(
                onClick = onCallClick,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = stringResource(R.string.action_call),
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(TrailingIconSize)
                )
            }
        }
    }
}

@Composable
private fun CallLogActionsSheet(
    item: GroupedCallLogItem,
    simAccounts: List<SimAccountInfo>,
    onCallClick: (SimAccountInfo?) -> Unit,
    onSmsClick: () -> Unit,
    onAddContactClick: () -> Unit,
    onOpenRecording: (Long) -> Unit,
    onBlockNumberClick: () -> Unit,
    onDeleteGroup: () -> Unit
) {
    val entry = item.primary
    val unknownLabel = stringResource(R.string.recents_unknown)
    val formattedPhone = remember(entry.number) {
        if (entry.number.isBlank()) "" else PhoneNormalizer.format(entry.number)
    }
    val hasNumber = entry.number.isNotBlank()
    val displayTitle = when {
        entry.contactName.isNotBlank() -> entry.contactName
        formattedPhone.isNotEmpty() -> formattedPhone
        else -> unknownLabel
    }
    val timeSummary = remember(entry.timestampMillis, entry.durationSeconds) {
        formatCallTimestampAndDuration(entry.timestampMillis, entry.durationSeconds)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = PharosSpacing.xl)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PharosAvatar(
                name = displayTitle,
                size = SheetAvatarSize
            )
            Spacer(modifier = Modifier.width(RowSlotSpacing))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = when {
                    entry.contactName.isNotBlank() && formattedPhone.isNotEmpty() ->
                        "$formattedPhone · $timeSummary"
                    else -> timeSummary
                }
                Text(
                    text = subtitle,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xs))
        PharosInsetDivider(startIndent = PharosSpacing.md)

        if (hasNumber) {
            PharosListRow(
                title = stringResource(R.string.action_call),
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(SheetIconSize)
                    )
                },
                onClick = { onCallClick(null) }
            )

            if (simAccounts.size > 1) {
                simAccounts.forEach { sim ->
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                    PharosListRow(
                        title = stringResource(R.string.recents_call_with_sim, sim.label),
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.SimCard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(SheetIconSize)
                            )
                        },
                        onClick = { onCallClick(sim) }
                    )
                }
            }

            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            PharosListRow(
                title = stringResource(R.string.action_message),
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Sms,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(SheetIconSize)
                    )
                },
                onClick = onSmsClick
            )

            if (entry.contactId == null) {
                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                PharosListRow(
                    title = stringResource(R.string.action_add_contact),
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.PersonAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(SheetIconSize)
                        )
                    },
                    onClick = onAddContactClick
                )
            }
        }

        val recordingId = entry.recordingId
        if (entry.hasRecording && recordingId != null) {
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            PharosListRow(
                title = stringResource(R.string.recents_open_recording),
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(SheetIconSize)
                    )
                },
                onClick = { onOpenRecording(recordingId) }
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)

        if (hasNumber) {
            PharosListRow(
                title = stringResource(R.string.recents_block_number),
                titleColor = PharosTheme.colors.danger,
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Block,
                        contentDescription = null,
                        tint = PharosTheme.colors.danger,
                        modifier = Modifier.size(SheetIconSize)
                    )
                },
                onClick = onBlockNumberClick
            )
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        }

        PharosListRow(
            title = stringResource(R.string.recents_delete_entry),
            titleColor = PharosTheme.colors.danger,
            leading = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = PharosTheme.colors.danger,
                    modifier = Modifier.size(SheetIconSize)
                )
            },
            onClick = onDeleteGroup
        )
    }
}

@Composable
private fun directionVisuals(direction: CallDirection): Pair<ImageVector, Color> = when (direction) {
    CallDirection.INCOMING -> Icons.AutoMirrored.Rounded.CallReceived to PharosTheme.colors.success
    CallDirection.OUTGOING -> Icons.AutoMirrored.Rounded.CallMade to MaterialTheme.colorScheme.onSurfaceVariant
    CallDirection.MISSED,
    CallDirection.REJECTED -> Icons.AutoMirrored.Rounded.CallMissed to PharosTheme.colors.danger
    CallDirection.BLOCKED -> Icons.Rounded.Block to PharosTheme.colors.danger
    CallDirection.VOICEMAIL -> Icons.Rounded.Voicemail to PharosTheme.colors.warning
    CallDirection.UNKNOWN -> Icons.Rounded.Call to MaterialTheme.colorScheme.onSurfaceVariant
}

private fun buildMetaSummary(
    entry: CallLogEntry,
    formattedPhone: String,
    includePhone: Boolean
): String {
    val timeAndDuration = formatCallTimestampAndDuration(entry.timestampMillis, entry.durationSeconds)
    return if (includePhone && formattedPhone.isNotEmpty()) {
        "$formattedPhone · $timeAndDuration"
    } else {
        timeAndDuration
    }
}

private fun formatCallTimestampAndDuration(
    timestampMillis: Long,
    durationSeconds: Long
): String {
    val timePart = formatCallTimestamp(timestampMillis)
    if (durationSeconds <= 0L) return timePart
    val durationPart = DateTimeFormatters.formatDuration(durationSeconds * MILLIS_PER_SECOND)
    return "$timePart · $durationPart"
}

private fun formatCallTimestamp(timestampMillis: Long): String {
    if (timestampMillis <= 0L) return ""
    val locale = Locale.getDefault()
    val zone = ZoneId.systemDefault()
    val zoned = Instant.ofEpochMilli(timestampMillis).atZone(zone)
    val callDate = zoned.toLocalDate()
    val today = LocalDate.now(zone)
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale)
    val timeText = timeFormatter.format(zoned.toLocalTime())
    return when (callDate) {
        today -> timeText
        today.minusDays(1) -> "${DateTimeFormatters.formatRelativeDay(callDate, today, locale)}, $timeText"
        else -> {
            val pattern = if (callDate.year == today.year) "d MMM, HH:mm" else "d MMM yyyy"
            DateTimeFormatter.ofPattern(pattern, locale).format(zoned)
        }
    }
}
