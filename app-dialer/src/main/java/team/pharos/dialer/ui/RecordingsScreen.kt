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
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import team.pharos.common.DateTimeFormatters
import team.pharos.common.PhoneNormalizer
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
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
private const val RECORDINGS_ACTION_COOLDOWN_MS = 450L
private const val RECORDINGS_STAR_COOLDOWN_MS = 350L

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
private val GroupedCardBorderWidth = 0.5.dp
private val GroupedCardShapeSingle = RoundedCornerShape(PharosCornerRadius.surface)
private val GroupedCardShapeTop = RoundedCornerShape(
    topStart = PharosCornerRadius.surface,
    topEnd = PharosCornerRadius.surface
)
private val GroupedCardShapeBottom = RoundedCornerShape(
    bottomStart = PharosCornerRadius.surface,
    bottomEnd = PharosCornerRadius.surface
)

@Immutable
private class RecordingTimeFormatters(
    val time: DateTimeFormatter,
    val monthDayTime: DateTimeFormatter,
    val fullDate: DateTimeFormatter
)

private val recordingFormatterCache = ConcurrentHashMap<Locale, RecordingTimeFormatters>()

private fun recordingFormattersFor(locale: Locale): RecordingTimeFormatters =
    recordingFormatterCache.getOrPut(locale) {
        RecordingTimeFormatters(
            time = DateTimeFormatter.ofPattern("HH:mm", locale),
            monthDayTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale),
            fullDate = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        )
    }

private fun tryAcquireRecordingCooldown(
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

private fun Modifier.groupedRecordingItemChrome(
    isFirst: Boolean,
    isLast: Boolean,
    backgroundColor: Color,
    borderColor: Color?
): Modifier {
    val shape = when {
        isFirst && isLast -> GroupedCardShapeSingle
        isFirst -> GroupedCardShapeTop
        isLast -> GroupedCardShapeBottom
        else -> RectangleShape
    }
    val base = this
        .clip(shape)
        .background(backgroundColor)
    if (borderColor == null) return base
    return base.drawWithContent {
        drawContent()
        val strokePx = GroupedCardBorderWidth.toPx()
        val half = strokePx / 2f
        val w = size.width
        val h = size.height
        val radiusPx = PharosCornerRadius.surface.toPx().coerceAtMost(minOf(w, h) / 2f)
        val diameter = (radiusPx - half).coerceAtLeast(0f) * 2f
        val stroke = Stroke(width = strokePx)
        when {
            isFirst && isLast -> {
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(half, half),
                    size = Size((w - strokePx).coerceAtLeast(0f), (h - strokePx).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(
                        (radiusPx - half).coerceAtLeast(0f),
                        (radiusPx - half).coerceAtLeast(0f)
                    ),
                    style = stroke
                )
            }
            isFirst -> {
                val path = Path().apply {
                    moveTo(half, h)
                    lineTo(half, radiusPx)
                    arcTo(Rect(half, half, half + diameter, half + diameter), 180f, 90f, false)
                    lineTo(w - radiusPx, half)
                    arcTo(Rect(w - half - diameter, half, w - half, half + diameter), 270f, 90f, false)
                    lineTo(w - half, h)
                }
                drawPath(path = path, color = borderColor, style = stroke)
            }
            isLast -> {
                val path = Path().apply {
                    moveTo(half, 0f)
                    lineTo(half, h - radiusPx)
                    arcTo(Rect(half, h - half - diameter, half + diameter, h - half), 180f, -90f, false)
                    lineTo(w - radiusPx, h - half)
                    arcTo(Rect(w - half - diameter, h - half - diameter, w - half, h - half), 90f, -90f, false)
                    lineTo(w - half, 0f)
                }
                drawPath(path = path, color = borderColor, style = stroke)
            }
            else -> {
                drawLine(color = borderColor, start = Offset(half, 0f), end = Offset(half, h), strokeWidth = strokePx)
                drawLine(color = borderColor, start = Offset(w - half, 0f), end = Offset(w - half, h), strokeWidth = strokePx)
            }
        }
    }
}

@Composable
fun RecordingsScreen(
    recordings: List<CallRecordingEntity>,
    onOpenRecording: (CallRecordingEntity) -> Unit,
    onToggleStar: (CallRecordingEntity) -> Unit,
    onDeleteRecording: (CallRecordingEntity) -> Unit,
    onOpenDiagnostic: () -> Unit,
    modifier: Modifier = Modifier,
    filterPhone: String? = null,
    onClearFilterPhone: () -> Unit = {},
    onOpenContact: ((phone: String, name: String?) -> Unit)? = null,
    onCreateCalendarEvent: ((title: String) -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { Locale.getDefault() }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember(zone, recordings) { LocalDate.now(zone) }
    val lastActionTimeMs = remember { mutableLongStateOf(0L) }
    val lastStarTimes = remember { HashMap<Long, Long>() }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(RecordingsFilter.ALL) }
    var selectedSort by rememberSaveable { mutableStateOf(RecordingsSort.NEWEST) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }

    val latestOnOpenRecording by rememberUpdatedState(onOpenRecording)
    val latestOnToggleStar by rememberUpdatedState(onToggleStar)
    val latestOnDeleteRecording by rememberUpdatedState(onDeleteRecording)
    val latestOnOpenDiagnostic by rememberUpdatedState(onOpenDiagnostic)
    val latestOnClearFilterPhone by rememberUpdatedState(onClearFilterPhone)
    val latestOnOpenContact by rememberUpdatedState(onOpenContact)
    val latestOnCreateCalendarEvent by rememberUpdatedState(onCreateCalendarEvent)

    val guardedOnOpenRecording = remember(lastActionTimeMs) {
        { recording: CallRecordingEntity ->
            if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                latestOnOpenRecording(recording)
            }
        }
    }
    val guardedOnToggleStar = remember(lastStarTimes, haptics) {
        { recording: CallRecordingEntity ->
            val now = SystemClock.elapsedRealtime()
            val last = lastStarTimes[recording.id] ?: 0L
            if (last == 0L || (now - last) !in 0L until RECORDINGS_STAR_COOLDOWN_MS) {
                lastStarTimes[recording.id] = now
                haptics.tick()
                latestOnToggleStar(recording)
            }
        }
    }
    val guardedOnRequestDelete = remember(haptics) {
        { recording: CallRecordingEntity ->
            if (pendingDeleteId == null) {
                haptics.warning()
                pendingDeleteId = recording.id
            }
        }
    }
    val guardedOnOpenDiagnostic = remember(lastActionTimeMs) {
        {
            if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                latestOnOpenDiagnostic()
            }
        }
    }
    val guardedOnClearFilterPhone = remember(lastActionTimeMs, haptics) {
        {
            if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                haptics.tick()
                latestOnClearFilterPhone()
            }
        }
    }
    val hasOpenContactCallback = onOpenContact != null
    val guardedOnOpenContact = remember(hasOpenContactCallback, lastActionTimeMs, haptics) {
        if (hasOpenContactCallback) {
            { recording: CallRecordingEntity ->
                if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                    val phone = recording.phoneNumber.trim()
                    if (phone.isNotEmpty()) {
                        haptics.tick()
                        val name = recording.contactName.trim().takeIf { it.isNotEmpty() }
                        latestOnOpenContact?.invoke(phone, name)
                    }
                }
            }
        } else {
            null
        }
    }
    val hasCreateCalendarEventCallback = onCreateCalendarEvent != null
    val guardedOnCreateCalendarEvent = remember(hasCreateCalendarEventCallback, lastActionTimeMs, haptics) {
        if (hasCreateCalendarEventCallback) {
            { title: String ->
                if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                    haptics.tick()
                    latestOnCreateCalendarEvent?.invoke(title)
                }
            }
        } else {
            null
        }
    }
    val stableOnQueryChange = remember { { value: String -> query = value } }
    val stableOnSelectSort = remember(haptics) {
        { sort: RecordingsSort ->
            haptics.tick()
            selectedSort = sort
        }
    }
    val stableOnSelectFilter = remember(haptics) {
        { filter: RecordingsFilter ->
            haptics.tick()
            selectedFilter = filter
        }
    }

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
                onAction = guardedOnOpenDiagnostic
            )
        }
        return
    }

    val filteredRecordings = remember(recordings, query, selectedFilter, selectedSort, activeFilterPhone, locale) {
        filterAndSortRecordings(
            recordings = recordings,
            query = query,
            filter = selectedFilter,
            sort = selectedSort,
            filterPhone = activeFilterPhone,
            locale = locale
        )
    }
    val totalSizeBytes = remember(recordings) {
        recordings.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
    }
    val hasActiveFilter = selectedFilter != RecordingsFilter.ALL ||
        query.isNotBlank() ||
        activeFilterPhone != null
    val onResetFilters = remember(hasActiveFilter, activeFilterPhone, lastActionTimeMs, haptics) {
        if (hasActiveFilter) {
            {
                if (tryAcquireRecordingCooldown(lastActionTimeMs, RECORDINGS_ACTION_COOLDOWN_MS)) {
                    haptics.tick()
                    query = ""
                    selectedFilter = RecordingsFilter.ALL
                    if (activeFilterPhone != null) {
                        latestOnClearFilterPhone()
                    }
                }
            }
        } else {
            null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosSearchBar(
            query = query,
            onQueryChange = stableOnQueryChange,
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
            isRu = isRu,
            onClearFilterPhone = guardedOnClearFilterPhone,
            onSelectSort = stableOnSelectSort,
            onSelectFilter = stableOnSelectFilter,
            modifier = Modifier.padding(top = PharosSpacing.xs)
        )

        RecordingsStorageSummaryRow(
            count = recordings.size,
            totalSizeBytes = totalSizeBytes,
            locale = locale,
            onOpenDiagnostic = guardedOnOpenDiagnostic,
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
                        onAction = onResetFilters
                    )
                }
            } else {
                val cardSurfaceColor = MaterialTheme.colorScheme.surface
                val cardBorderColor = if (!PharosTheme.colors.isDark) PharosTheme.colors.hairline else null
                val lastIndex = filteredRecordings.lastIndex
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = PharosSpacing.screenHorizontal,
                        end = PharosSpacing.screenHorizontal,
                        top = PharosSpacing.xxs,
                        bottom = PharosSpacing.lg
                    )
                ) {
                    itemsIndexed(
                        items = filteredRecordings,
                        key = { _, recording -> recording.id },
                        contentType = { _, _ -> "recording_row" }
                    ) { index, recording ->
                        val isFirst = index == 0
                        val isLast = index == lastIndex
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .groupedRecordingItemChrome(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    backgroundColor = cardSurfaceColor,
                                    borderColor = cardBorderColor
                                )
                        ) {
                            RecordingRow(
                                recording = recording,
                                locale = locale,
                                isRu = isRu,
                                zone = zone,
                                today = today,
                                onOpenRecording = guardedOnOpenRecording,
                                onToggleStarRecording = guardedOnToggleStar,
                                onRequestDeleteRecording = guardedOnRequestDelete,
                                onOpenContact = guardedOnOpenContact,
                                onCreateCalendarEvent = guardedOnCreateCalendarEvent
                            )
                            if (!isLast) {
                                PharosInsetDivider(startIndent = RowDividerIndent)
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
                pendingDeleteId = null
                latestOnDeleteRecording(deleteTarget)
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
    isRu: Boolean,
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
                isRu = isRu,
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
                    isRu = isRu,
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
    isRu: Boolean,
    onSelectSort: (RecordingsSort) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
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
    locale: Locale,
    onOpenDiagnostic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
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
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecordingRow(
    recording: CallRecordingEntity,
    locale: Locale,
    isRu: Boolean,
    zone: ZoneId,
    today: LocalDate,
    onOpenRecording: (CallRecordingEntity) -> Unit,
    onToggleStarRecording: (CallRecordingEntity) -> Unit,
    onRequestDeleteRecording: (CallRecordingEntity) -> Unit,
    onOpenContact: ((CallRecordingEntity) -> Unit)? = null,
    onCreateCalendarEvent: ((String) -> Unit)? = null
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val unknownLabel = stringResource(R.string.recents_unknown)
    val displayTitle = remember(recording.contactName, recording.phoneNumber, unknownLabel) {
        recordingDisplayTitle(recording, unknownLabel)
    }
    val (directionIcon, directionTint) = recordingDirectionVisuals(recording.direction)
    val directionDescription = stringResource(recordingDirectionLabelRes(recording.direction))
    val metaText = remember(recording.startedAtMillis, recording.durationMs, locale, zone, today) {
        buildRecordingMeta(recording.startedAtMillis, recording.durationMs, locale, zone, today)
    }
    val formatLabel = remember(recording.format) {
        recording.format.trim().uppercase(Locale.ROOT)
    }
    val trimmedNote = remember(recording.note) { recording.note.trim() }
    val onOpen = remember(onOpenRecording, recording) { { onOpenRecording(recording) } }
    val onToggleStar = remember(onToggleStarRecording, recording) { { onToggleStarRecording(recording) } }
    val onRequestDelete = remember(onRequestDeleteRecording, recording) { { onRequestDeleteRecording(recording) } }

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
                maxLines = 2,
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
                    maxLines = 2,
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
                    maxLines = if (isLargeFontScale) 3 else 2,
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

        val hasContactAction = onOpenContact != null && recording.phoneNumber.isNotBlank()
        val hasEventAction = onCreateCalendarEvent != null
        if (hasContactAction || hasEventAction) {
            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = if (isRu) "Ещё действия" else "More options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    if (hasContactAction) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isRu) "Открыть в PharosContacts" else "Open in PharosContacts",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(TrailingIconSize)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenContact?.invoke(recording)
                            }
                        )
                    }
                    if (hasEventAction) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isRu) "Событие в PharosCalendar" else "Event in PharosCalendar",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Event,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(TrailingIconSize)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onCreateCalendarEvent?.invoke(displayTitle)
                            }
                        )
                    }
                }
            }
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
    var actionCommitted by remember(recording.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (!actionCommitted) onDismiss()
        },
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
                enabled = !actionCommitted,
                onClick = {
                    if (actionCommitted) return@TextButton
                    actionCommitted = true
                    onConfirm()
                },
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
                enabled = !actionCommitted,
                onClick = {
                    if (!actionCommitted) onDismiss()
                },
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
    filterPhone: String? = null,
    locale: Locale = Locale.getDefault()
): List<CallRecordingEntity> {
    val trimmedQuery = query.trim()
    val lowercaseQuery = trimmedQuery.lowercase(locale)
    val queryDigits = PhoneNormalizer.searchableDigits(trimmedQuery)
    val trimmedFilterPhone = filterPhone?.trim().orEmpty()
    val filterPhoneLower = trimmedFilterPhone.lowercase(locale)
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
            (trimmedQuery.isEmpty() || matchesRecordingQuery(recording, lowercaseQuery, queryDigits, locale))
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
    queryDigits: String,
    locale: Locale
): Boolean {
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

private fun buildRecordingMeta(
    startedAtMillis: Long,
    durationMs: Long,
    locale: Locale,
    zone: ZoneId,
    today: LocalDate
): String {
    val timeText = formatRecordingTimestamp(startedAtMillis, locale, zone, today)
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

private fun formatRecordingTimestamp(
    timestampMillis: Long,
    locale: Locale,
    zone: ZoneId,
    today: LocalDate
): String {
    if (timestampMillis <= 0L) return ""
    val zoned = Instant.ofEpochMilli(timestampMillis).atZone(zone)
    val date = zoned.toLocalDate()
    val formatters = recordingFormattersFor(locale)
    val timeText = formatters.time.format(zoned.toLocalTime())
    return when (date) {
        today -> timeText
        today.minusDays(1) -> "${DateTimeFormatters.formatRelativeDay(date, today, locale)}, $timeText"
        else -> {
            val formatter = if (date.year == today.year) formatters.monthDayTime else formatters.fullDate
            formatter.format(zoned)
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
