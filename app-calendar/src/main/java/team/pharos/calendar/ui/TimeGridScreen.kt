package team.pharos.calendar.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.PositionedTimeBlock
import team.pharos.calendar.core.TimeGridLayoutEngine
import team.pharos.calendar.core.TimeGridMode
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius

internal const val TIME_GRID_HOURS_PER_DAY = 24
internal const val TIME_GRID_SNAP_STEP_MINUTES = 15
internal const val TIME_GRID_MIN_EVENT_DURATION_MINUTES = 15
private const val TIME_GRID_DEFAULT_INITIAL_SCROLL_MINUTES = 7 * 60 + 30
private const val TIME_GRID_NOW_SCROLL_LEAD_MINUTES = 60
internal const val TIME_GRID_MAX_ALL_DAY_ROWS = 2
private const val TIME_GRID_MINUTE_MILLIS = 60_000L
private const val TIME_GRID_MIN_HOUR_HEIGHT_DP = 36f
private const val TIME_GRID_MAX_HOUR_HEIGHT_DP = 120f
private const val TIME_GRID_DEFAULT_HOUR_HEIGHT_DP = 60f
internal const val TIME_GRID_HALF_HOUR_DASH_THRESHOLD_DP = 42f
private const val TIME_GRID_ZOOM_DEADZONE_EPSILON = 0.002f
internal const val TIME_GRID_COMPLETED_BLOCK_ALPHA = 0.54f
internal const val TIME_GRID_DRAGGING_ORIGIN_ALPHA = 0.30f
internal const val TIME_GRID_WEEKEND_BG_ALPHA_LIGHT = 0.50f
internal const val TIME_GRID_WEEKEND_BG_ALPHA_DARK = 0.28f
internal const val TIME_GRID_SELECTED_BG_ALPHA_LIGHT = 0.32f
internal const val TIME_GRID_SELECTED_BG_ALPHA_DARK = 0.20f
internal const val TIME_GRID_BLOCK_BG_ALPHA_LIGHT = 0.14f
internal const val TIME_GRID_BLOCK_BG_ALPHA_DARK = 0.26f
internal const val TIME_GRID_BLOCK_BORDER_ALPHA_LIGHT = 0.28f
internal const val TIME_GRID_BLOCK_BORDER_ALPHA_DARK = 0.44f
internal const val TIME_GRID_BLOCK_INK_BLEND_LIGHT = 0.42f
internal const val TIME_GRID_BLOCK_INK_BLEND_DARK = 0.60f
internal const val TIME_GRID_MAX_RESIZE_HANDLE_HEIGHT_FRACTION = 0.45f

internal val TimeGridGutterWidth = 52.dp
internal val TimeGridHairlineWidth = 0.5.dp
internal val TimeGridNowIndicatorDotSize = 8.dp
internal val TimeGridNowIndicatorLineHeight = 1.5.dp
internal val TimeGridEventBlockCornerRadius = 5.dp
internal val TimeGridEventBlockRailWidth = 3.dp
internal val TimeGridEventBlockGap = 1.5.dp
internal val TimeGridMinEventBlockHeight = 18.dp
internal val TimeGridTwoLineTitleHeight = 28.dp
internal val TimeGridTimeVisibleBlockHeight = 36.dp
internal val TimeGridLocationVisibleBlockHeight = 52.dp
internal val TimeGridResizeHandleVisibleHeight = 28.dp
internal val TimeGridResizeHandleTouchHeight = 48.dp
internal val TimeGridMinResizeHandleTouchHeight = 14.dp
internal val TimeGridResizeHandlePillWidth = 22.dp
internal val TimeGridResizeHandlePillHeight = 2.5.dp
internal val TimeGridAllDayChipVisualHeight = 22.dp
internal val TimeGridDayNumberCircleSize = 26.dp
internal val TimeGridModeChipVisualHeight = 32.dp
internal val TimeGridPreviewElevation = 6.dp

internal val TimeGridHalfHourDashEffect: PathEffect by lazy {
    PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
}

internal val TimeGridEventBlockShape = RoundedCornerShape(TimeGridEventBlockCornerRadius)
internal val TimeGridAllDayChipShape = RoundedCornerShape(4.dp)
internal val TimeGridDayChipShape = RoundedCornerShape(PharosCornerRadius.chip)
internal val TimeGridPillShape = RoundedCornerShape(PharosCornerRadius.pill)
internal val TimeGridControlShape = RoundedCornerShape(PharosCornerRadius.control)

internal enum class TimeGridDragKind {
    MOVE,
    RESIZE_END
}

internal data class TimeGridActiveDragState(
    val occurrence: ExpandedOccurrence,
    val kind: TimeGridDragKind,
    val originDate: LocalDate,
    val originStartMinute: Int,
    val originEndMinute: Int,
    val currentDate: LocalDate,
    val currentStartMinute: Int,
    val currentEndMinute: Int,
    val cumulativeDeltaX: Float,
    val cumulativeDeltaY: Float
)

internal data class TimeGridAllDayOverflowSelection(
    val date: LocalDate,
    val occurrences: List<ExpandedOccurrence>
)

internal data class TimeGridDayPartition(
    val date: LocalDate,
    val allDay: List<ExpandedOccurrence>,
    val timedBlocks: List<PositionedTimeBlock>
)

@Composable
fun TimeGridScreen(
    uiState: CalendarUiState,
    onSelectDate: (LocalDate) -> Unit,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onCreateEventAt: (date: LocalDate, startMinutes: Int) -> Unit,
    onRescheduleEvent: (event: CalendarEvent, newStartEpochMillis: Long, newEndEpochMillis: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val haptics = rememberPharosHaptics()
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val displayZone = remember { ZoneId.systemDefault() }
    val is24Hour = remember(context, configuration) { DateFormat.is24HourFormat(context) }
    val density = LocalDensity.current

    var modeName by rememberSaveable { mutableStateOf(TimeGridMode.THREE_DAY.name) }
    val gridMode = remember(modeName) {
        TimeGridMode.entries.firstOrNull { it.name == modeName } ?: TimeGridMode.THREE_DAY
    }
    var hourHeightDpFloat by rememberSaveable { mutableFloatStateOf(TIME_GRID_DEFAULT_HOUR_HEIGHT_DP) }
    var didInitialScroll by rememberSaveable { mutableStateOf(false) }
    var overflowSelection by remember { mutableStateOf<TimeGridAllDayOverflowSelection?>(null) }

    var currentInstant by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            val nowMs = System.currentTimeMillis()
            val delayToNextMinuteMs =
                (TIME_GRID_MINUTE_MILLIS - (nowMs % TIME_GRID_MINUTE_MILLIS)).coerceAtLeast(1_000L)
            delay(delayToNextMinuteMs)
            currentInstant = Instant.now()
        }
    }

    val nowZdt = remember(currentInstant, displayZone) { currentInstant.atZone(displayZone) }
    val today = remember(nowZdt) { nowZdt.toLocalDate() }
    val nowMinutes = remember(nowZdt) { nowZdt.hour * 60 + nowZdt.minute }

    val preferences = uiState.preferences
    val selectedDate = uiState.selectedDate
    val visibleDates = remember(selectedDate, gridMode, preferences.startOnMonday) {
        TimeGridLayoutEngine.visibleDates(
            anchor = selectedDate,
            mode = gridMode,
            startOnMonday = preferences.startOnMonday
        )
    }

    val dayPartitions = remember(visibleDates, uiState.occurrencesByDate, displayZone) {
        visibleDates.map { date ->
            val dayOccurrences = uiState.occurrencesByDate[date].orEmpty()
            val allDay = TimeGridLayoutEngine.partitionAllDay(dayOccurrences)
            val blocks = TimeGridLayoutEngine.layoutDay(date, dayOccurrences, displayZone)
            TimeGridDayPartition(
                date = date,
                allDay = timeGridSortAllDayOccurrences(allDay),
                timedBlocks = blocks
            )
        }
    }

    val hasAnyAllDay = remember(dayPartitions) {
        dayPartitions.any { it.allDay.isNotEmpty() }
    }
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    val hourHeightDp = hourHeightDpFloat.dp
    val isTodayVisible = remember(visibleDates, today) { visibleDates.contains(today) }

    LaunchedEffect(Unit) {
        if (!didInitialScroll) {
            val targetMinutes = if (isTodayVisible) {
                (nowMinutes - TIME_GRID_NOW_SCROLL_LEAD_MINUTES)
                    .coerceIn(0, (TIME_GRID_HOURS_PER_DAY - 1) * 60)
            } else {
                TIME_GRID_DEFAULT_INITIAL_SCROLL_MINUTES
            }
            val targetPx = with(density) { (hourHeightDp * (targetMinutes / 60f)).roundToPx() }
            scrollState.scrollTo(targetPx)
            didInitialScroll = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TimeGridHeaderBar(
            visibleDates = visibleDates,
            isTodayVisible = isTodayVisible,
            locale = locale,
            onPrevWindow = {
                haptics.tick()
                onSelectDate(timeGridShiftAnchorDate(selectedDate, gridMode, direction = -1L))
            },
            onNextWindow = {
                haptics.tick()
                onSelectDate(timeGridShiftAnchorDate(selectedDate, gridMode, direction = 1L))
            },
            onJumpToday = {
                haptics.tick()
                onSelectDate(today)
                val targetMinutes = (nowMinutes - TIME_GRID_NOW_SCROLL_LEAD_MINUTES)
                    .coerceIn(0, (TIME_GRID_HOURS_PER_DAY - 1) * 60)
                val targetPx = with(density) { (hourHeightDp * (targetMinutes / 60f)).roundToPx() }
                coroutineScope.launch {
                    scrollState.animateScrollTo(targetPx)
                }
            }
        )

        TimeGridModeStrip(
            selectedMode = gridMode,
            onSelectMode = { mode ->
                if (mode != gridMode) {
                    haptics.tick()
                    modeName = mode.name
                }
            }
        )

        HorizontalDivider(
            thickness = TimeGridHairlineWidth,
            color = PharosTheme.colors.hairline
        )

        TimeGridDayHeaderRow(
            visibleDates = visibleDates,
            selectedDate = selectedDate,
            today = today,
            showWeekNumbers = preferences.showWeekNumbers && visibleDates.size >= 5,
            highlightWeekends = preferences.highlightWeekends,
            locale = locale,
            onSelectDate = { date ->
                haptics.tick()
                onSelectDate(date)
            }
        )

        AnimatedVisibility(
            visible = hasAnyAllDay,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
        ) {
            TimeGridAllDayStrip(
                partitions = dayPartitions,
                onEventClick = { occ ->
                    haptics.tick()
                    onEventClick(occ)
                },
                onOverflowClick = { date, items ->
                    haptics.tick()
                    overflowSelection = TimeGridAllDayOverflowSelection(date = date, occurrences = items)
                }
            )
        }

        HorizontalDivider(
            thickness = TimeGridHairlineWidth,
            color = PharosTheme.colors.hairline
        )

        TimeGridScrollableBody(
            partitions = dayPartitions,
            visibleDates = visibleDates,
            selectedDate = selectedDate,
            today = today,
            nowMinutes = nowMinutes,
            hourHeightDp = hourHeightDp,
            is24Hour = is24Hour,
            highlightWeekends = preferences.highlightWeekends,
            displayZone = displayZone,
            locale = locale,
            scrollState = scrollState,
            haptics = haptics,
            onZoomChange = { zoomFactor, centroidY ->
                val oldHeight = hourHeightDpFloat
                val newHeight = (oldHeight * zoomFactor)
                    .coerceIn(TIME_GRID_MIN_HOUR_HEIGHT_DP, TIME_GRID_MAX_HOUR_HEIGHT_DP)
                if (abs(newHeight - oldHeight) > TIME_GRID_ZOOM_DEADZONE_EPSILON) {
                    val ratio = newHeight / oldHeight
                    hourHeightDpFloat = newHeight
                    val targetScroll = (scrollState.value + centroidY) * ratio - centroidY
                    val delta = targetScroll - scrollState.value
                    scrollState.dispatchRawDelta(delta)
                }
            },
            onEventClick = { occ ->
                haptics.tick()
                onEventClick(occ)
            },
            onCreateEventAt = onCreateEventAt,
            onRescheduleEvent = onRescheduleEvent,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }

    val activeOverflow = overflowSelection
    if (activeOverflow != null) {
        TimeGridAllDayOverflowSheet(
            selection = activeOverflow,
            locale = locale,
            onDismiss = { overflowSelection = null },
            onEventClick = { occ ->
                overflowSelection = null
                haptics.tick()
                onEventClick(occ)
            }
        )
    }
}

@Composable
private fun TimeGridScrollableBody(
    partitions: List<TimeGridDayPartition>,
    visibleDates: List<LocalDate>,
    selectedDate: LocalDate,
    today: LocalDate,
    nowMinutes: Int,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    highlightWeekends: Boolean,
    displayZone: ZoneId,
    locale: Locale,
    scrollState: ScrollState,
    haptics: PharosHaptics,
    onZoomChange: (zoomFactor: Float, centroidY: Float) -> Unit,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onCreateEventAt: (LocalDate, Int) -> Unit,
    onRescheduleEvent: (CalendarEvent, Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val totalGridHeight = hourHeightDp * TIME_GRID_HOURS_PER_DAY
    val currentOnZoom by rememberUpdatedState(onZoomChange)

    val activeDragState = remember { mutableStateOf<TimeGridActiveDragState?>(null) }
    val activeDrag = activeDragState.value

    LaunchedEffect(visibleDates) {
        if (activeDragState.value != null) {
            activeDragState.value = null
        }
    }

    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressedCount = event.changes.count { it.pressed }
                    if (pressedCount >= 2) {
                        val zoom = event.calculateZoom()
                        if (abs(zoom - 1f) > TIME_GRID_ZOOM_DEADZONE_EPSILON) {
                            val centroid = event.calculateCentroid(useCurrent = true)
                            currentOnZoom(zoom, centroid.y)
                        }
                        event.changes.forEach { change ->
                            if (change.positionChanged()) {
                                change.consume()
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState, enabled = activeDrag == null)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(totalGridHeight)
            ) {
                TimeGridTimeGutter(
                    hourHeightDp = hourHeightDp,
                    is24Hour = is24Hour,
                    locale = locale,
                    modifier = Modifier
                        .width(TimeGridGutterWidth)
                        .fillMaxHeight()
                )

                TimeGridColumnsArea(
                    partitions = partitions,
                    visibleDates = visibleDates,
                    selectedDate = selectedDate,
                    today = today,
                    nowMinutes = nowMinutes,
                    hourHeightDp = hourHeightDp,
                    is24Hour = is24Hour,
                    highlightWeekends = highlightWeekends,
                    displayZone = displayZone,
                    locale = locale,
                    activeDragState = activeDragState,
                    haptics = haptics,
                    onEventClick = onEventClick,
                    onCreateEventAt = onCreateEventAt,
                    onRescheduleEvent = onRescheduleEvent,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }
    }
}

internal fun timeGridShiftAnchorDate(
    anchor: LocalDate,
    mode: TimeGridMode,
    direction: Long
): LocalDate = when (mode) {
    TimeGridMode.DAY -> anchor.plusDays(direction)
    TimeGridMode.THREE_DAY -> anchor.plusDays(direction * 3L)
    TimeGridMode.WORK_WEEK, TimeGridMode.FULL_WEEK -> anchor.plusWeeks(direction)
}

internal fun timeGridSortAllDayOccurrences(
    items: List<ExpandedOccurrence>
): List<ExpandedOccurrence> {
    if (items.size <= 1) return items
    return items.sortedWith(
        compareBy<ExpandedOccurrence>(
            { it.event.isCompleted },
            { it.event.title.lowercase(Locale.ROOT) }
        )
    )
}

internal fun timeGridIsWeekendDay(dayOfWeek: DayOfWeek): Boolean =
    dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY

internal fun timeGridBuildWeekendMask(
    dates: List<LocalDate>,
    highlightWeekends: Boolean
): Int {
    if (!highlightWeekends || dates.isEmpty()) return 0
    var mask = 0
    val limit = minOf(dates.size, Int.SIZE_BITS)
    for (idx in 0 until limit) {
        if (timeGridIsWeekendDay(dates[idx].dayOfWeek)) {
            mask = mask or (1 shl idx)
        }
    }
    return mask
}

internal fun timeGridResolveEventColor(colorArgb: Int, fallback: Color): Color {
    val alpha = (colorArgb ushr 24) and 0xFF
    return if (alpha == 0) fallback else Color(colorArgb)
}

internal fun timeGridEventInkColor(accent: Color, isDark: Boolean): Color =
    if (isDark) {
        lerp(accent, Color.White, TIME_GRID_BLOCK_INK_BLEND_DARK)
    } else {
        lerp(accent, Color.Black, TIME_GRID_BLOCK_INK_BLEND_LIGHT)
    }

internal fun timeGridBeginDrag(
    block: PositionedTimeBlock,
    kind: TimeGridDragKind
): TimeGridActiveDragState = TimeGridActiveDragState(
    occurrence = block.occurrence,
    kind = kind,
    originDate = block.date,
    originStartMinute = block.startMinute,
    originEndMinute = block.endMinute,
    currentDate = block.date,
    currentStartMinute = block.startMinute,
    currentEndMinute = block.endMinute,
    cumulativeDeltaX = 0f,
    cumulativeDeltaY = 0f
)

internal fun timeGridApplyMoveDrag(
    drag: TimeGridActiveDragState,
    dx: Float,
    dy: Float,
    dates: List<LocalDate>,
    colWidthPx: Float,
    hourHeightPx: Float
): TimeGridActiveDragState? {
    if (dates.isEmpty() || colWidthPx <= 0f || hourHeightPx <= 0f) return null
    val totalDx = drag.cumulativeDeltaX + dx
    val totalDy = drag.cumulativeDeltaY + dy
    val deltaMinutes = ((totalDy / hourHeightPx) * 60f).roundToInt()
    val duration = (drag.originEndMinute - drag.originStartMinute)
        .coerceIn(TIME_GRID_MIN_EVENT_DURATION_MINUTES, TimeGridLayoutEngine.MINUTES_PER_DAY)
    val maxStart = (TimeGridLayoutEngine.MINUTES_PER_DAY - duration).coerceAtLeast(0)
    val snappedStart = TimeGridLayoutEngine.snapMinutes(
        drag.originStartMinute + deltaMinutes,
        step = TIME_GRID_SNAP_STEP_MINUTES
    ).coerceIn(0, maxStart)
    val snappedEnd = (snappedStart + duration)
        .coerceAtMost(TimeGridLayoutEngine.MINUTES_PER_DAY)

    val originIdx = dates.indexOf(drag.originDate).coerceAtLeast(0)
    val colShift = (totalDx / colWidthPx).roundToInt()
    val targetIdx = (originIdx + colShift).coerceIn(0, dates.lastIndex)
    val targetDate = dates[targetIdx]

    return drag.copy(
        currentDate = targetDate,
        currentStartMinute = snappedStart,
        currentEndMinute = snappedEnd,
        cumulativeDeltaX = totalDx,
        cumulativeDeltaY = totalDy
    )
}

internal fun timeGridApplyResizeDrag(
    drag: TimeGridActiveDragState,
    dy: Float,
    hourHeightPx: Float
): TimeGridActiveDragState? {
    if (hourHeightPx <= 0f) return null
    val totalDy = drag.cumulativeDeltaY + dy
    val deltaMinutes = ((totalDy / hourHeightPx) * 60f).roundToInt()
    val snappedEnd = TimeGridLayoutEngine.snapMinutes(
        drag.originEndMinute + deltaMinutes,
        step = TIME_GRID_SNAP_STEP_MINUTES
    ).coerceIn(
        drag.originStartMinute + TIME_GRID_MIN_EVENT_DURATION_MINUTES,
        TimeGridLayoutEngine.MINUTES_PER_DAY
    )
    return drag.copy(
        currentEndMinute = snappedEnd,
        cumulativeDeltaY = totalDy
    )
}

internal fun timeGridComputeRescheduledMillis(
    event: CalendarEvent,
    originDate: LocalDate,
    originStartMinute: Int,
    newDate: LocalDate,
    newStartMinute: Int,
    newEndMinute: Int,
    isResize: Boolean,
    displayZone: ZoneId
): Pair<Long, Long> {
    val eventZone = runCatching {
        if (event.timeZoneId.isNotBlank()) ZoneId.of(event.timeZoneId) else displayZone
    }.getOrDefault(displayZone)

    val safeStartMinute = newStartMinute.coerceIn(
        0,
        TimeGridLayoutEngine.MINUTES_PER_DAY - TIME_GRID_MIN_EVENT_DURATION_MINUTES
    )
    val newStartTime = LocalTime.of(safeStartMinute / 60, safeStartMinute % 60)
    val newStartZdt = ZonedDateTime.of(newDate, newStartTime, displayZone)
        .withZoneSameInstant(eventZone)
    val preserveOriginalStart = isResize &&
        newDate == originDate &&
        safeStartMinute == originStartMinute &&
        event.rrule.isNullOrBlank()
    val newStartMillis = if (preserveOriginalStart) {
        event.startEpochMillis
    } else {
        newStartZdt.toInstant().toEpochMilli()
    }

    val newEndMillis = if (isResize) {
        val clampedEndMin = newEndMinute.coerceIn(
            safeStartMinute + TIME_GRID_MIN_EVENT_DURATION_MINUTES,
            TimeGridLayoutEngine.MINUTES_PER_DAY
        )
        val endZdt = if (clampedEndMin >= TimeGridLayoutEngine.MINUTES_PER_DAY) {
            ZonedDateTime.of(newDate.plusDays(1), LocalTime.MIDNIGHT, displayZone)
        } else {
            val endTime = LocalTime.of(clampedEndMin / 60, clampedEndMin % 60)
            ZonedDateTime.of(newDate, endTime, displayZone)
        }
        endZdt.toInstant().toEpochMilli()
    } else {
        if (newDate == originDate && safeStartMinute == originStartMinute) {
            event.endEpochMillis
        } else {
            val durationMinutes = ((event.endEpochMillis - event.startEpochMillis) / TIME_GRID_MINUTE_MILLIS)
                .coerceAtLeast(TIME_GRID_MIN_EVENT_DURATION_MINUTES.toLong())
            newStartZdt.plusMinutes(durationMinutes).toInstant().toEpochMilli()
        }
    }

    val safeEnd = newEndMillis.coerceAtLeast(
        newStartMillis + TIME_GRID_MIN_EVENT_DURATION_MINUTES * TIME_GRID_MINUTE_MILLIS
    )
    return newStartMillis to safeEnd
}
