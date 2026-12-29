package team.pharos.dialer.ui

import android.os.SystemClock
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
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
import team.pharos.dialer.data.CallLogGrouper
import team.pharos.dialer.data.CallLogPresentation
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.data.CallStatusBadge
import team.pharos.dialer.data.CallStatusBadgeKind
import team.pharos.dialer.data.DialerRepository
import team.pharos.dialer.data.GroupedCallLogItem
import team.pharos.dialer.telecom.SimAccountInfo

internal const val CONTENT_TYPE_RECENT_CALL_ROW = "recent_call_row"
internal const val RECENTS_INFO_ACTION_MIN_TOUCH_DP = 48

internal enum class RecentRowTapAction {
    CALL,
    DETAILS
}

internal fun resolveRecentRowTapAction(number: String): RecentRowTapAction =
    if (number.isNotBlank()) RecentRowTapAction.CALL else RecentRowTapAction.DETAILS

internal fun detailsActionContentDescription(isRu: Boolean): String =
    if (isRu) "Подробнее о вызове" else "Call details"

internal fun buildSimSlotLookup(simAccounts: List<SimAccountInfo>): Map<String, Int> {
    if (simAccounts.isEmpty()) return emptyMap()
    val result = HashMap<String, Int>(simAccounts.size * 2)
    simAccounts.forEachIndexed { index, account ->
        val slotNumber = (account.subInfoIndex.takeIf { it >= 0 } ?: index) + 1
        val idKey = account.id.trim().lowercase(Locale.ROOT)
        if (idKey.isNotEmpty()) {
            result[idKey] = slotNumber
        }
        val labelKey = account.label.trim().lowercase(Locale.ROOT)
        if (labelKey.isNotEmpty()) {
            result.putIfAbsent(labelKey, slotNumber)
        }
    }
    return result
}

internal fun resolveSimSlotIndicator(
    rawSimLabel: String?,
    simAccounts: List<SimAccountInfo>
): String? = CallLogPresentation.resolveSimSlotIndicator(
    rawSimLabel = rawSimLabel,
    slotNumberByAccountId = buildSimSlotLookup(simAccounts)
)

private val RowAvatarSize = 42.dp
private val SheetAvatarSize = 44.dp
private val RowSlotSpacing = 14.dp
private val DirectionIconSize = 15.dp
private val TrailingIconSize = 20.dp
private val SheetIconSize = 22.dp
private val CallRowMinHeight = 64.dp
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val CompactBadgeShape = RoundedCornerShape(6.dp)
private const val BADGE_BACKGROUND_ALPHA = 0.12f
private const val MILLIS_PER_SECOND = 1000L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val RECENTS_ACTION_COOLDOWN_MS = 450L

@Immutable
private data class GroupRecordingRef(
    val recordingId: Long,
    val timestampMillis: Long,
    val durationSeconds: Long,
    val isFromPrimary: Boolean
)

@Immutable
private class CallLogTimeFormatters(
    val time: DateTimeFormatter,
    val monthDayTime: DateTimeFormatter,
    val fullDate: DateTimeFormatter
)

private val callLogFormatterCache = ConcurrentHashMap<Locale, CallLogTimeFormatters>()

private fun callLogFormattersFor(locale: Locale): CallLogTimeFormatters =
    callLogFormatterCache.getOrPut(locale) {
        CallLogTimeFormatters(
            time = DateTimeFormatter.ofPattern("HH:mm", locale),
            monthDayTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale),
            fullDate = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        )
    }

private fun tryAcquireRecentsCooldown(
    lastActionTimeMs: androidx.compose.runtime.MutableLongState,
    cooldownMs: Long
): Boolean {
    val now = SystemClock.elapsedRealtime()
    val last = lastActionTimeMs.longValue
    if (last != 0L && (now - last) in 0L until cooldownMs) {
        return false
    }
    lastActionTimeMs.longValue = now
    return true
}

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
    modifier: Modifier = Modifier,
    recordings: List<CallRecordingEntity> = emptyList(),
    onMarkMissedRead: () -> Unit = {},
    onCreateNoteClick: (title: String, body: String, number: String) -> Unit = { _, _, _ -> },
    onOpenContact: ((phone: String, name: String?) -> Unit)? = null,
    onCreateCalendarEvent: ((title: String) -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { Locale.getDefault() }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(zone, uiState.callLog) { LocalDate.now(zone) }
    var selectedGroup by remember { mutableStateOf<GroupedCallLogItem?>(null) }
    var clearedRejectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val lastActionTimeMs = remember { mutableLongStateOf(0L) }

    val latestOnSelectFilter by rememberUpdatedState(onSelectFilter)
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    val latestOnCallClick by rememberUpdatedState(onCallClick)
    val latestOnSmsClick by rememberUpdatedState(onSmsClick)
    val latestOnAddContactClick by rememberUpdatedState(onAddContactClick)
    val latestOnBlockNumberClick by rememberUpdatedState(onBlockNumberClick)
    val latestOnDeleteGroup by rememberUpdatedState(onDeleteGroup)
    val latestOnRequestPermissions by rememberUpdatedState(onRequestPermissions)
    val latestOnOpenRecording by rememberUpdatedState(onOpenRecording)
    val latestOnCreateNoteClick by rememberUpdatedState(onCreateNoteClick)
    val latestOnOpenContact by rememberUpdatedState(onOpenContact)
    val latestOnCreateCalendarEvent by rememberUpdatedState(onCreateCalendarEvent)

    val stableOnSelectFilter = remember {
        { filter: CallLogFilter -> latestOnSelectFilter(filter) }
    }
    val stableOnQueryChange = remember {
        { query: String -> latestOnQueryChange(query) }
    }
    val guardedOnCallClick = remember(lastActionTimeMs) {
        { number: String, sim: SimAccountInfo? ->
            if (tryAcquireRecentsCooldown(lastActionTimeMs, RECENTS_ACTION_COOLDOWN_MS)) {
                latestOnCallClick(number, sim)
            }
        }
    }
    val guardedOnOpenRecording = remember(lastActionTimeMs) {
        { recordingId: Long ->
            if (tryAcquireRecentsCooldown(lastActionTimeMs, RECENTS_ACTION_COOLDOWN_MS)) {
                latestOnOpenRecording(recordingId)
            }
        }
    }
    val guardedOpenSheet = remember(lastActionTimeMs, haptics) {
        { item: GroupedCallLogItem ->
            if (selectedGroup == null && tryAcquireRecentsCooldown(lastActionTimeMs, RECENTS_ACTION_COOLDOWN_MS)) {
                haptics.tick()
                selectedGroup = item
            }
        }
    }
    val guardedRequestPermissions = remember(lastActionTimeMs, haptics) {
        {
            if (tryAcquireRecentsCooldown(lastActionTimeMs, RECENTS_ACTION_COOLDOWN_MS)) {
                haptics.confirm()
                latestOnRequestPermissions()
            }
        }
    }

    val hasUnreadMissedOrRejected = remember(uiState.callLog) {
        uiState.callLog.any { entry ->
            (entry.direction == CallDirection.MISSED || entry.direction == CallDirection.REJECTED) &&
                !entry.isRead
        }
    }

    LaunchedEffect(uiState.hasCallLogPermission, uiState.callLogFilter, hasUnreadMissedOrRejected) {
        if (!uiState.hasCallLogPermission || !hasUnreadMissedOrRejected) return@LaunchedEffect
        onMarkMissedRead()
        val unreadRejected = uiState.callLog
            .asSequence()
            .filter { it.direction == CallDirection.REJECTED && !it.isRead }
            .map { it.id }
            .toSet()
        if (unreadRejected.any { it !in clearedRejectedIds }) {
            clearedRejectedIds = clearedRejectedIds + unreadRejected
        }
    }

    val callLogById = remember(uiState.callLog) {
        uiState.callLog.associateBy { it.id }
    }
    val simSlotLookup = remember(uiState.simAccounts) {
        buildSimSlotLookup(uiState.simAccounts)
    }
    val recordingLookup = remember(recordings) {
        GroupRecordingLookup.from(recordings)
    }
    val groupRecordingsByKey = remember(uiState.groupedCallLog, callLogById, recordingLookup) {
        uiState.groupedCallLog.associate { item ->
            item.key to resolveGroupRecordings(
                item = item,
                callLogById = callLogById,
                recordingLookup = recordingLookup
            )
        }
    }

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
                onGrant = guardedRequestPermissions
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
                onQueryChange = stableOnQueryChange,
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
                onSelectFilter = stableOnSelectFilter,
                modifier = Modifier.padding(top = PharosSpacing.xs, bottom = PharosSpacing.xxs)
            )
        }

        val onResetFilters = remember(hasActiveFilter, stableOnQueryChange, stableOnSelectFilter) {
            if (hasActiveFilter) {
                {
                    stableOnQueryChange("")
                    stableOnSelectFilter(CallLogFilter.ALL)
                }
            } else {
                null
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                uiState.isLoading && uiState.groupedCallLog.isEmpty() -> {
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
                            onAction = onResetFilters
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
                            key = { _, item -> item.key },
                            contentType = { _, _ -> CONTENT_TYPE_RECENT_CALL_ROW }
                        ) { index, item ->
                            val groupRecordings = groupRecordingsByKey[item.key].orEmpty()
                            RecentCallRow(
                                item = item,
                                groupRecordings = groupRecordings,
                                simSlotLookup = simSlotLookup,
                                isRejectedCleared = item.primary.id in clearedRejectedIds,
                                locale = locale,
                                isRu = isRu,
                                zone = zone,
                                today = today,
                                onOpenSheet = guardedOpenSheet,
                                onCallClick = guardedOnCallClick,
                                onOpenRecording = guardedOnOpenRecording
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
        var actionDispatched by remember(activeGroup.key) { mutableStateOf(false) }
        val activeGroupRecordings = remember(activeGroup, groupRecordingsByKey, callLogById, recordingLookup) {
            groupRecordingsByKey[activeGroup.key]
                ?: resolveGroupRecordings(
                    item = activeGroup,
                    callLogById = callLogById,
                    recordingLookup = recordingLookup
                )
        }
        ModalBottomSheet(
            onDismissRequest = { selectedGroup = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CallLogActionsSheet(
                item = activeGroup,
                groupRecordings = activeGroupRecordings,
                simAccounts = uiState.simAccounts,
                simSlotLookup = simSlotLookup,
                locale = locale,
                isRu = isRu,
                zone = zone,
                today = today,
                onCallClick = { sim ->
                    if (actionDispatched) return@CallLogActionsSheet
                    actionDispatched = true
                    val number = activeGroup.primary.number
                    selectedGroup = null
                    guardedOnCallClick(number, sim)
                },
                onSmsClick = {
                    if (actionDispatched) return@CallLogActionsSheet
                    actionDispatched = true
                    val number = activeGroup.primary.number
                    selectedGroup = null
                    haptics.tick()
                    latestOnSmsClick(number)
                },
                onAddContactClick = {
                    if (actionDispatched) return@CallLogActionsSheet
                    actionDispatched = true
                    val number = activeGroup.primary.number
                    selectedGroup = null
                    haptics.tick()
                    latestOnAddContactClick(number)
                },
                onCreateNoteClick = { title, body ->
                    if (actionDispatched) return@CallLogActionsSheet
                    actionDispatched = true
                    val number = activeGroup.primary.number
                    selectedGroup = null
                    haptics.tick()
                    latestOnCreateNoteClick(title, body, number)
                },
                onOpenContactClick = if (onOpenContact != null) {
                    {
                        if (!actionDispatched) {
                            actionDispatched = true
                            val number = activeGroup.primary.number
                            val name = CallLogPresentation.sanitizeCallerDisplayName(
                                contactName = activeGroup.primary.contactName,
                                contactId = activeGroup.primary.contactId
                            ).takeIf { it.isNotEmpty() }
                            selectedGroup = null
                            haptics.tick()
                            latestOnOpenContact?.invoke(number, name)
                        }
                    }
                } else {
                    null
                },
                onCreateCalendarEventClick = if (onCreateCalendarEvent != null) {
                    { title ->
                        if (!actionDispatched) {
                            actionDispatched = true
                            selectedGroup = null
                            haptics.tick()
                            latestOnCreateCalendarEvent?.invoke(title)
                        }
                    }
                } else {
                    null
                },
                onOpenRecording = { recordingId ->
                    if (actionDispatched) return@CallLogActionsSheet
                    actionDispatched = true
                    selectedGroup = null
                    guardedOnOpenRecording(recordingId)
                },
                onBlockNumberClick = {
                    if (actionDispatched) return@CallLogActionsSheet
                    actionDispatched = true
                    val number = activeGroup.primary.number
                    val label = CallLogPresentation.sanitizeCallerDisplayName(
                        contactName = activeGroup.primary.contactName,
                        contactId = activeGroup.primary.contactId
                    )
                    selectedGroup = null
                    latestOnBlockNumberClick(number, label)
                },
                onDeleteGroup = {
                    if (actionDispatched) return@CallLogActionsSheet
                    actionDispatched = true
                    val ids = activeGroup.entryIds
                    selectedGroup = null
                    latestOnDeleteGroup(ids)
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
    groupRecordings: List<GroupRecordingRef>,
    simSlotLookup: Map<String, Int>,
    isRejectedCleared: Boolean,
    locale: Locale,
    isRu: Boolean,
    zone: ZoneId,
    today: LocalDate,
    onOpenSheet: (GroupedCallLogItem) -> Unit,
    onCallClick: (String, SimAccountInfo?) -> Unit,
    onOpenRecording: (Long) -> Unit
) {
    val entry = item.primary
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val unknownLabel = stringResource(R.string.recents_unknown)
    val callActionLabel = stringResource(R.string.action_call)
    val detailsCd = remember(isRu) { detailsActionContentDescription(isRu) }
    val formattedPhone = remember(entry.number) {
        CallLogGrouper.formatDisplayPhone(entry.number)
    }
    val cleanContactName = remember(entry.contactName, entry.contactId) {
        CallLogPresentation.sanitizeCallerDisplayName(entry.contactName, entry.contactId)
    }
    val hasContactName = cleanContactName.isNotEmpty()
    val displayTitle = when {
        hasContactName -> cleanContactName
        formattedPhone.isNotEmpty() -> formattedPhone
        else -> unknownLabel
    }
    val statusBadge = remember(entry.direction, entry.contactId, entry.contactName, entry.organization, isRu) {
        CallLogPresentation.resolveStatusBadge(entry, isRu)
    }
    val simSlotLabel = remember(entry.simLabel, simSlotLookup) {
        CallLogPresentation.resolveSimSlotIndicator(entry.simLabel, simSlotLookup)
    }
    val isMissedOrRejected = entry.direction == CallDirection.MISSED ||
        entry.direction == CallDirection.REJECTED
    val isUnreadMissed = isMissedOrRejected &&
        !entry.isRead &&
        !(entry.direction == CallDirection.REJECTED && isRejectedCleared)
    val titleColor = if (isMissedOrRejected) {
        PharosTheme.colors.danger
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val metaLine = remember(entry.timestampMillis, entry.durationSeconds, formattedPhone, hasContactName, locale, zone, today) {
        buildMetaSummary(
            entry = entry,
            formattedPhone = formattedPhone,
            includePhone = hasContactName,
            locale = locale,
            zone = zone,
            today = today
        )
    }
    val (directionIcon, directionTint) = directionVisuals(entry.direction)
    val directionCd = remember(entry.direction, isRu) {
        directionContentDescription(entry.direction, isRu)
    }
    val countCd = remember(isRu, item.count) {
        if (isRu) "Количество: ${item.count}" else "Count: ${item.count}"
    }
    val rowTapAction = remember(entry.number) {
        resolveRecentRowTapAction(entry.number)
    }
    val onRowPrimaryClick = remember(rowTapAction, onCallClick, onOpenSheet, item, entry.number) {
        {
            when (rowTapAction) {
                RecentRowTapAction.CALL -> onCallClick(entry.number, null)
                RecentRowTapAction.DETAILS -> onOpenSheet(item)
            }
        }
    }
    val rowClickLabel = if (rowTapAction == RecentRowTapAction.CALL) callActionLabel else detailsCd
    val onRowDetailsClick = remember(onOpenSheet, item) {
        { onOpenSheet(item) }
    }
    val recordingId = groupRecordings.firstOrNull()?.recordingId
    val onRowOpenRecording = remember(onOpenRecording, recordingId) {
        if (recordingId != null) ({ onOpenRecording(recordingId) }) else null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = CallRowMinHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = CallRowMinHeight)
                .clickable(
                    role = Role.Button,
                    onClickLabel = rowClickLabel,
                    onClick = onRowPrimaryClick
                )
                .padding(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.xs,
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.count > 1) {
                        Text(
                            text = "(${item.count})",
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.semantics { contentDescription = countCd }
                        )
                    }
                    if (!isLargeFontScale && statusBadge != null) {
                        CallStatusBadgePill(badge = statusBadge)
                    }
                }

                if (isLargeFontScale && statusBadge != null) {
                    CallStatusBadgePill(badge = statusBadge)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = directionIcon,
                        contentDescription = directionCd,
                        tint = directionTint,
                        modifier = Modifier.size(DirectionIconSize)
                    )
                    if (!isLargeFontScale && simSlotLabel != null) {
                        SimSlotIndicatorPill(label = simSlotLabel)
                    }
                    Text(
                        text = metaLine,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                if (isLargeFontScale && simSlotLabel != null) {
                    SimSlotIndicatorPill(label = simSlotLabel)
                }
            }
        }

        if (onRowOpenRecording != null) {
            IconButton(
                onClick = onRowOpenRecording,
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

        IconButton(
            onClick = onRowDetailsClick,
            modifier = Modifier
                .padding(end = PharosSpacing.xxs)
                .size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = detailsCd,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(TrailingIconSize)
            )
        }
    }
}

@Composable
private fun SimSlotIndicatorPill(label: String) {
    Box(
        modifier = Modifier
            .clip(CompactBadgeShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CallStatusBadgePill(badge: CallStatusBadge) {
    val tint = when (badge.kind) {
        CallStatusBadgeKind.BLOCKED -> PharosTheme.colors.danger
        CallStatusBadgeKind.SPAM -> PharosTheme.colors.warning
    }
    Box(
        modifier = Modifier
            .clip(CompactBadgeShape)
            .background(tint.copy(alpha = BADGE_BACKGROUND_ALPHA))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = badge.label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CallLogActionsSheet(
    item: GroupedCallLogItem,
    groupRecordings: List<GroupRecordingRef>,
    simAccounts: List<SimAccountInfo>,
    simSlotLookup: Map<String, Int>,
    locale: Locale,
    isRu: Boolean,
    zone: ZoneId,
    today: LocalDate,
    onCallClick: (SimAccountInfo?) -> Unit,
    onSmsClick: () -> Unit,
    onAddContactClick: () -> Unit,
    onCreateNoteClick: (title: String, body: String) -> Unit,
    onOpenContactClick: (() -> Unit)? = null,
    onCreateCalendarEventClick: ((title: String) -> Unit)? = null,
    onOpenRecording: (Long) -> Unit,
    onBlockNumberClick: () -> Unit,
    onDeleteGroup: () -> Unit
) {
    val entry = item.primary
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val unknownLabel = stringResource(R.string.recents_unknown)
    val formattedPhone = remember(entry.number) {
        CallLogGrouper.formatDisplayPhone(entry.number)
    }
    val cleanContactName = remember(entry.contactName, entry.contactId) {
        CallLogPresentation.sanitizeCallerDisplayName(entry.contactName, entry.contactId)
    }
    val hasNumber = entry.number.isNotBlank()
    val displayTitle = when {
        cleanContactName.isNotEmpty() -> cleanContactName
        formattedPhone.isNotEmpty() -> formattedPhone
        else -> unknownLabel
    }
    val statusBadge = remember(entry.direction, entry.contactId, entry.contactName, entry.organization, isRu) {
        CallLogPresentation.resolveStatusBadge(entry, isRu)
    }
    val simSlotLabel = remember(entry.simLabel, simSlotLookup) {
        CallLogPresentation.resolveSimSlotIndicator(entry.simLabel, simSlotLookup)
    }
    val timeSummary = remember(entry.timestampMillis, entry.durationSeconds, locale, zone, today) {
        formatCallTimestampAndDuration(
            timestampMillis = entry.timestampMillis,
            durationSeconds = entry.durationSeconds,
            locale = locale,
            zone = zone,
            today = today
        )
    }
    val createNoteLabel = remember(isRu) {
        if (isRu) "Создать заметку" else "Create note"
    }
    val openContactLabel = remember(isRu) {
        if (isRu) "Открыть в PharosContacts" else "Open in PharosContacts"
    }
    val createCalendarEventLabel = remember(isRu) {
        if (isRu) "Событие в PharosCalendar" else "Event in PharosCalendar"
    }
    val noteBody = remember(entry.direction, cleanContactName, formattedPhone, timeSummary, isRu) {
        val directionLabel = directionContentDescription(entry.direction, isRu)
        buildList {
            add(directionLabel)
            if (cleanContactName.isNotEmpty() && formattedPhone.isNotEmpty()) {
                add(formattedPhone)
            }
            if (timeSummary.isNotBlank()) {
                add(timeSummary)
            }
        }.joinToString(" · ")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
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
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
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
                    if (!isLargeFontScale && statusBadge != null) {
                        CallStatusBadgePill(badge = statusBadge)
                    }
                }
                val subtitle = when {
                    cleanContactName.isNotEmpty() && formattedPhone.isNotEmpty() ->
                        "$formattedPhone · $timeSummary"
                    else -> timeSummary
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!isLargeFontScale && simSlotLabel != null) {
                        SimSlotIndicatorPill(label = simSlotLabel)
                    }
                    Text(
                        text = subtitle,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (isLargeFontScale && (statusBadge != null || simSlotLabel != null)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (statusBadge != null) {
                            CallStatusBadgePill(badge = statusBadge)
                        }
                        if (simSlotLabel != null) {
                            SimSlotIndicatorPill(label = simSlotLabel)
                        }
                    }
                }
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

        if (hasNumber) {
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        }
        PharosListRow(
            title = createNoteLabel,
            leading = {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(SheetIconSize)
                )
            },
            onClick = { onCreateNoteClick(displayTitle, noteBody) }
        )

        if (hasNumber && onOpenContactClick != null) {
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            PharosListRow(
                title = openContactLabel,
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(SheetIconSize)
                    )
                },
                onClick = onOpenContactClick
            )
        }

        if (onCreateCalendarEventClick != null) {
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            PharosListRow(
                title = createCalendarEventLabel,
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Event,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(SheetIconSize)
                    )
                },
                onClick = { onCreateCalendarEventClick(displayTitle) }
            )
        }

        if (groupRecordings.isNotEmpty()) {
            val showTimestamps = groupRecordings.size > 1 || groupRecordings.any { !it.isFromPrimary }
            groupRecordings.forEach { rec ->
                key(rec.recordingId) {
                    val subtitle = remember(showTimestamps, rec.timestampMillis, rec.durationSeconds, locale, zone, today) {
                        if (showTimestamps) {
                            formatCallTimestampAndDuration(
                                timestampMillis = rec.timestampMillis,
                                durationSeconds = rec.durationSeconds,
                                locale = locale,
                                zone = zone,
                                today = today
                            ).takeIf { it.isNotBlank() }
                        } else {
                            null
                        }
                    }
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                    PharosListRow(
                        title = stringResource(R.string.recents_open_recording),
                        subtitle = subtitle,
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = PharosTheme.colors.accentInk,
                                modifier = Modifier.size(SheetIconSize)
                            )
                        },
                        onClick = { onOpenRecording(rec.recordingId) }
                    )
                }
            }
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

private fun directionContentDescription(direction: CallDirection, isRu: Boolean): String = when (direction) {
    CallDirection.INCOMING -> if (isRu) "Входящий вызов" else "Incoming call"
    CallDirection.OUTGOING -> if (isRu) "Исходящий вызов" else "Outgoing call"
    CallDirection.MISSED -> if (isRu) "Пропущенный вызов" else "Missed call"
    CallDirection.REJECTED -> if (isRu) "Отклонённый вызов" else "Rejected call"
    CallDirection.BLOCKED -> if (isRu) "Заблокированный вызов" else "Blocked call"
    CallDirection.VOICEMAIL -> if (isRu) "Голосовая почта" else "Voicemail"
    CallDirection.UNKNOWN -> if (isRu) "Вызов" else "Call"
}

private fun buildMetaSummary(
    entry: CallLogEntry,
    formattedPhone: String,
    includePhone: Boolean,
    locale: Locale,
    zone: ZoneId,
    today: LocalDate
): String {
    val timeAndDuration = formatCallTimestampAndDuration(
        timestampMillis = entry.timestampMillis,
        durationSeconds = entry.durationSeconds,
        locale = locale,
        zone = zone,
        today = today
    )
    return if (includePhone && formattedPhone.isNotEmpty()) {
        "$formattedPhone · $timeAndDuration"
    } else {
        timeAndDuration
    }
}

private fun formatCallTimestampAndDuration(
    timestampMillis: Long,
    durationSeconds: Long,
    locale: Locale,
    zone: ZoneId,
    today: LocalDate
): String {
    val timePart = formatCallTimestamp(
        timestampMillis = timestampMillis,
        locale = locale,
        zone = zone,
        today = today
    )
    if (durationSeconds <= 0L) return timePart
    val durationPart = DateTimeFormatters.formatDuration(durationSeconds * MILLIS_PER_SECOND)
    return "$timePart · $durationPart"
}

private fun resolveGroupRecordings(
    item: GroupedCallLogItem,
    callLogById: Map<Long, CallLogEntry>,
    recordingLookup: GroupRecordingLookup
): List<GroupRecordingRef> {
    val entries = buildList {
        val seenEntryIds = HashSet<Long>(item.entryIds.size + 1)
        if (seenEntryIds.add(item.primary.id)) {
            add(item.primary)
        }
        for (id in item.entryIds) {
            if (!seenEntryIds.add(id)) continue
            callLogById[id]?.let(::add)
        }
    }.sortedByDescending { it.timestampMillis }

    val resolved = ArrayList<GroupRecordingRef>()
    val seenRecordingIds = HashSet<Long>()
    for (entry in entries) {
        val directId = entry.recordingId
        val matchedId = if (entry.hasRecording && directId != null && directId > 0L) {
            directId
        } else {
            recordingLookup.findBestMatchId(
                number = entry.number,
                callTimestampMillis = entry.timestampMillis,
                usedRecordingIds = seenRecordingIds
            )
        }
        if (matchedId != null && matchedId > 0L && seenRecordingIds.add(matchedId)) {
            resolved.add(
                GroupRecordingRef(
                    recordingId = matchedId,
                    timestampMillis = entry.timestampMillis,
                    durationSeconds = entry.durationSeconds,
                    isFromPrimary = entry.id == item.primary.id
                )
            )
        }
    }
    return resolved
}

private class GroupRecordingLookup(
    private val byCanonicalKey: Map<String, List<CallRecordingEntity>>,
    private val bySuffix10: Map<String, List<CallRecordingEntity>>
) {
    fun findBestMatchId(
        number: String,
        callTimestampMillis: Long,
        usedRecordingIds: Set<Long>
    ): Long? {
        if (number.isBlank() || (byCanonicalKey.isEmpty() && bySuffix10.isEmpty())) return null
        val cleaned = CallLogGrouper.sanitizePhoneInput(number)
        val key = CallLogGrouper.canonicalPhoneKey(cleaned)
        val candidates = (if (key.isNotEmpty()) byCanonicalKey[key] else null)
            ?: PhoneNormalizer.suffix10(cleaned)?.let { bySuffix10[it] }
            ?: return null

        var bestId: Long? = null
        var bestDelta = Long.MAX_VALUE
        for (candidate in candidates) {
            if (candidate.id <= 0L || candidate.id in usedRecordingIds) continue
            val delta = abs(candidate.startedAtMillis - callTimestampMillis)
            if (delta <= DialerRepository.RECORDING_MATCH_TOLERANCE_MILLIS && delta < bestDelta) {
                bestDelta = delta
                bestId = candidate.id
            }
        }
        return bestId
    }

    companion object {
        private val EMPTY = GroupRecordingLookup(emptyMap(), emptyMap())

        fun from(recordings: List<CallRecordingEntity>): GroupRecordingLookup {
            if (recordings.isEmpty()) return EMPTY
            val byCanonical = HashMap<String, MutableList<CallRecordingEntity>>()
            val bySuffix10 = HashMap<String, MutableList<CallRecordingEntity>>()
            for (recording in recordings) {
                val cleaned = CallLogGrouper.sanitizePhoneInput(recording.phoneNumber)
                if (cleaned.isEmpty()) continue
                val key = CallLogGrouper.canonicalPhoneKey(cleaned)
                if (key.isNotEmpty()) {
                    byCanonical.getOrPut(key) { ArrayList(2) }.add(recording)
                }
                val suffix = PhoneNormalizer.suffix10(cleaned)
                if (!suffix.isNullOrEmpty()) {
                    bySuffix10.getOrPut(suffix) { ArrayList(2) }.add(recording)
                }
            }
            return GroupRecordingLookup(byCanonicalKey = byCanonical, bySuffix10 = bySuffix10)
        }
    }
}

private fun formatCallTimestamp(
    timestampMillis: Long,
    locale: Locale,
    zone: ZoneId,
    today: LocalDate
): String {
    if (timestampMillis <= 0L) return ""
    val zoned = Instant.ofEpochMilli(timestampMillis).atZone(zone)
    val callDate = zoned.toLocalDate()
    val formatters = callLogFormattersFor(locale)
    val timeText = formatters.time.format(zoned.toLocalTime())
    return when (callDate) {
        today -> timeText
        today.minusDays(1) -> "${DateTimeFormatters.formatRelativeDay(callDate, today, locale)}, $timeText"
        else -> {
            val formatter = if (callDate.year == today.year) formatters.monthDayTime else formatters.fullDate
            formatter.format(zoned)
        }
    }
}
