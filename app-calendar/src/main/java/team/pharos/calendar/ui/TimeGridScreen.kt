package team.pharos.calendar.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.os.ConfigurationCompat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.PositionedTimeBlock
import team.pharos.calendar.core.TimeGridLayoutEngine
import team.pharos.calendar.core.TimeGridMode
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val HOURS_PER_DAY = 24
private const val SNAP_STEP_MINUTES = 15
private const val MIN_EVENT_DURATION_MINUTES = 15
private const val DEFAULT_INITIAL_SCROLL_MINUTES = 7 * 60 + 30
private const val NOW_SCROLL_LEAD_MINUTES = 60
private const val MAX_ALL_DAY_ROWS = 2
private const val MINUTE_MILLIS = 60_000L
private const val MIN_HOUR_HEIGHT_DP = 36f
private const val MAX_HOUR_HEIGHT_DP = 120f
private const val DEFAULT_HOUR_HEIGHT_DP = 60f
private const val HALF_HOUR_DASH_THRESHOLD_DP = 42f
private const val ZOOM_DEADZONE_EPSILON = 0.002f
private const val COMPLETED_BLOCK_ALPHA = 0.54f
private const val DRAGGING_ORIGIN_ALPHA = 0.30f
private const val WEEKEND_BG_ALPHA_LIGHT = 0.50f
private const val WEEKEND_BG_ALPHA_DARK = 0.28f
private const val SELECTED_BG_ALPHA_LIGHT = 0.32f
private const val SELECTED_BG_ALPHA_DARK = 0.20f
private const val BLOCK_BG_ALPHA_LIGHT = 0.14f
private const val BLOCK_BG_ALPHA_DARK = 0.26f
private const val BLOCK_BORDER_ALPHA_LIGHT = 0.28f
private const val BLOCK_BORDER_ALPHA_DARK = 0.44f
private const val BLOCK_INK_BLEND_LIGHT = 0.42f
private const val BLOCK_INK_BLEND_DARK = 0.60f

private val TimeGutterWidth = 52.dp
private val HairlineWidth = 0.5.dp
private val NowIndicatorDotSize = 8.dp
private val NowIndicatorLineHeight = 1.5.dp
private val EventBlockCornerRadius = 5.dp
private val EventBlockRailWidth = 3.dp
private val EventBlockGap = 1.5.dp
private val MinEventBlockHeight = 18.dp
private val TimeVisibleBlockHeight = 34.dp
private val LocationVisibleBlockHeight = 52.dp
private val ResizeHandleVisibleHeight = 28.dp
private val ResizeHandleTouchHeight = 48.dp
private val MinResizeHandleTouchHeight = 14.dp
private const val MAX_RESIZE_HANDLE_HEIGHT_FRACTION = 0.45f
private val ResizeHandlePillWidth = 22.dp
private val ResizeHandlePillHeight = 2.5.dp
private val AllDayChipHeight = 18.dp
private val DayNumberCircleSize = 26.dp
private val ModeChipVisualHeight = 32.dp
private val PreviewElevation = 6.dp
private val HalfHourDashIntervals = floatArrayOf(6f, 6f)
private val HalfHourDashEffect = PathEffect.dashPathEffect(HalfHourDashIntervals, 0f)
private const val MAX_FORMATTER_CACHE_SIZE = 48

private val EventBlockShape = RoundedCornerShape(EventBlockCornerRadius)
private val AllDayChipShape = RoundedCornerShape(4.dp)
private val DayChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val GridModeChipItems = listOf(
    TimeGridMode.DAY to R.string.timegrid_mode_day,
    TimeGridMode.THREE_DAY to R.string.timegrid_mode_three_day,
    TimeGridMode.WORK_WEEK to R.string.timegrid_mode_work_week,
    TimeGridMode.FULL_WEEK to R.string.timegrid_mode_full_week
)
private val TimeGridFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

private fun cachedTimeGridFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    TimeGridFormatterCache[key]?.let { return it }
    if (TimeGridFormatterCache.size >= MAX_FORMATTER_CACHE_SIZE) {
        TimeGridFormatterCache.clear()
    }
    return TimeGridFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

private enum class DragKind {
    MOVE,
    RESIZE_END
}

private data class ActiveDragState(
    val occurrence: ExpandedOccurrence,
    val kind: DragKind,
    val originDate: LocalDate,
    val originStartMinute: Int,
    val originEndMinute: Int,
    val currentDate: LocalDate,
    val currentStartMinute: Int,
    val currentEndMinute: Int,
    val cumulativeDeltaX: Float,
    val cumulativeDeltaY: Float
)

private data class AllDayOverflowSelection(
    val date: LocalDate,
    val occurrences: List<ExpandedOccurrence>
)

private data class DayGridPartition(
    val date: LocalDate,
    val allDay: List<ExpandedOccurrence>,
    val timedBlocks: List<PositionedTimeBlock>
)

@OptIn(ExperimentalMaterial3Api::class)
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
    var hourHeightDpFloat by rememberSaveable { mutableFloatStateOf(DEFAULT_HOUR_HEIGHT_DP) }
    var didInitialScroll by rememberSaveable { mutableStateOf(false) }
    var overflowSelection by remember { mutableStateOf<AllDayOverflowSelection?>(null) }

    var currentInstant by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            val nowMs = System.currentTimeMillis()
            val delayToNextMinuteMs = (MINUTE_MILLIS - (nowMs % MINUTE_MILLIS)).coerceAtLeast(1_000L)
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
            DayGridPartition(
                date = date,
                allDay = sortAllDayOccurrences(allDay),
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
                (nowMinutes - NOW_SCROLL_LEAD_MINUTES).coerceIn(0, (HOURS_PER_DAY - 1) * 60)
            } else {
                DEFAULT_INITIAL_SCROLL_MINUTES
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
                onSelectDate(shiftAnchorDate(selectedDate, gridMode, direction = -1))
            },
            onNextWindow = {
                haptics.tick()
                onSelectDate(shiftAnchorDate(selectedDate, gridMode, direction = 1))
            },
            onJumpToday = {
                haptics.tick()
                onSelectDate(today)
                val targetMinutes = (nowMinutes - NOW_SCROLL_LEAD_MINUTES)
                    .coerceIn(0, (HOURS_PER_DAY - 1) * 60)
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
            thickness = HairlineWidth,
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

        androidx.compose.animation.AnimatedVisibility(
            visible = hasAnyAllDay,
            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
        ) {
            AllDayStrip(
                partitions = dayPartitions,
                onEventClick = { occ ->
                    haptics.tick()
                    onEventClick(occ)
                },
                onOverflowClick = { date, items ->
                    haptics.tick()
                    overflowSelection = AllDayOverflowSelection(date = date, occurrences = items)
                }
            )
        }

        HorizontalDivider(
            thickness = HairlineWidth,
            color = PharosTheme.colors.hairline
        )

        ScrollableTimeGridBody(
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
                val newHeight = (oldHeight * zoomFactor).coerceIn(MIN_HOUR_HEIGHT_DP, MAX_HOUR_HEIGHT_DP)
                if (abs(newHeight - oldHeight) > ZOOM_DEADZONE_EPSILON) {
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
        AllDayOverflowSheet(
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
private fun TimeGridHeaderBar(
    visibleDates: List<LocalDate>,
    isTodayVisible: Boolean,
    locale: Locale,
    onPrevWindow: () -> Unit,
    onNextWindow: () -> Unit,
    onJumpToday: () -> Unit
) {
    val rangeTitle = remember(visibleDates, locale) {
        formatDateRangeHeader(visibleDates, locale)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xxs, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onPrevWindow,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronLeft,
                contentDescription = stringResource(R.string.timegrid_prev_period),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        Text(
            text = rangeTitle,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PharosSpacing.xxs)
                .semantics { heading() }
        )

        if (!isTodayVisible) {
            TextButton(
                onClick = onJumpToday,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.calendar_today),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onNextWindow,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = stringResource(R.string.timegrid_next_period),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun TimeGridModeStrip(
    selectedMode: TimeGridMode,
    onSelectMode: (TimeGridMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GridModeChipItems.forEach { (mode, labelRes) ->
            val isSelected = mode == selectedMode
            val bgColor = if (isSelected) {
                PharosTheme.colors.accentSoft
            } else {
                PharosTheme.colors.surfaceSubtle
            }
            val borderColor = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
            } else {
                PharosTheme.colors.hairline
            }
            val inkColor = if (isSelected) {
                PharosTheme.colors.accentInk
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }

            Box(
                modifier = Modifier
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelectMode(mode) }
                    )
                    .semantics { selected = isSelected },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(min = ModeChipVisualHeight)
                        .clip(RoundedCornerShape(PharosCornerRadius.pill))
                        .background(bgColor)
                        .border(
                            width = if (isSelected) 1.dp else HairlineWidth,
                            color = borderColor,
                            shape = RoundedCornerShape(PharosCornerRadius.pill)
                        )
                        .padding(horizontal = PharosSpacing.sm, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = inkColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeGridDayHeaderRow(
    visibleDates: List<LocalDate>,
    selectedDate: LocalDate,
    today: LocalDate,
    showWeekNumbers: Boolean,
    highlightWeekends: Boolean,
    locale: Locale,
    onSelectDate: (LocalDate) -> Unit
) {
    val weekLabel = remember(visibleDates, showWeekNumbers) {
        if (showWeekNumbers && visibleDates.isNotEmpty()) {
            val anchor = visibleDates.firstOrNull { it.dayOfWeek == DayOfWeek.THURSDAY } ?: visibleDates.first()
            anchor.get(WeekFields.ISO.weekOfWeekBasedYear()).toString()
        } else {
            null
        }
    }
    val weekPrefix = stringResource(R.string.calendar_week_number_short)
    val a11yDateFormatter = remember(locale) {
        cachedTimeGridFormatter("EEEE, d MMMM", locale)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.width(TimeGutterWidth),
            contentAlignment = Alignment.Center
        ) {
            if (weekLabel != null) {
                Text(
                    text = "$weekPrefix$weekLabel",
                    style = PharosTextStyles.tabularNumberCaption.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        visibleDates.forEach { date ->
            val isToday = date == today
            val isSelected = date == selectedDate
            val isWeekend = isWeekendDay(date.dayOfWeek)
            val shortWeekday = remember(date.dayOfWeek, locale) {
                formatShortWeekday(date.dayOfWeek, locale)
            }
            val dateDescription = remember(date, a11yDateFormatter) {
                date.format(a11yDateFormatter)
            }
            val circleColor = when {
                isToday -> MaterialTheme.colorScheme.primary
                isSelected -> PharosTheme.colors.accentSoft
                else -> Color.Transparent
            }
            val numberColor = when {
                isToday -> MaterialTheme.colorScheme.onPrimary
                isSelected -> PharosTheme.colors.accentInk
                isWeekend && highlightWeekends -> PharosTheme.colors.accentInk.copy(alpha = 0.85f)
                else -> MaterialTheme.colorScheme.onSurface
            }
            val weekdayColor = when {
                isToday -> MaterialTheme.colorScheme.primary
                isWeekend && highlightWeekends -> PharosTheme.colors.accentInk.copy(alpha = 0.82f)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(DayChipShape)
                    .clickable(role = Role.Button, onClick = { onSelectDate(date) })
                    .semantics {
                        selected = isSelected
                        contentDescription = dateDescription
                    }
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
            ) {
                Text(
                    text = shortWeekday,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = weekdayColor,
                    maxLines = 1,
                    softWrap = false
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = DayNumberCircleSize,
                            minHeight = DayNumberCircleSize
                        )
                        .clip(CircleShape)
                        .background(circleColor)
                        .padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = date.dayOfMonth.toString(),
                        style = PharosTextStyles.tabularNumberBody.copy(
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = numberColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun AllDayStrip(
    partitions: List<DayGridPartition>,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onOverflowClick: (LocalDate, List<ExpandedOccurrence>) -> Unit
) {
    val isDark = PharosTheme.colors.isDark
    val fallbackColor = MaterialTheme.colorScheme.primary
    val untitledLabel = stringResource(R.string.calendar_untitled_event)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .height(IntrinsicSize.Min)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(TimeGutterWidth)
                .padding(end = 6.dp, top = 2.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            Text(
                text = stringResource(R.string.calendar_all_day),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        partitions.forEach { partition ->
            val items = partition.allDay
            val visibleItems = items.take(MAX_ALL_DAY_ROWS)
            val overflowCount = items.size - visibleItems.size

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 1.5.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                visibleItems.forEach { occurrence ->
                    val event = occurrence.event
                    val accent = remember(event.colorArgb, fallbackColor) {
                        resolveEventColor(event.colorArgb, fallbackColor)
                    }
                    val bg = remember(accent, isDark) {
                        accent.copy(alpha = if (isDark) BLOCK_BG_ALPHA_DARK else BLOCK_BG_ALPHA_LIGHT)
                    }
                    val ink = remember(accent, isDark) {
                        if (isDark) {
                            lerp(accent, Color.White, BLOCK_INK_BLEND_DARK)
                        } else {
                            lerp(accent, Color.Black, BLOCK_INK_BLEND_LIGHT)
                        }
                    }
                    val title = remember(event.title, untitledLabel) {
                        event.title.trim().ifEmpty { untitledLabel }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = AllDayChipHeight)
                            .height(IntrinsicSize.Min)
                            .clip(AllDayChipShape)
                            .background(bg)
                            .alpha(if (event.isCompleted) COMPLETED_BLOCK_ALPHA else 1f)
                            .clickable(role = Role.Button, onClick = { onEventClick(occurrence) }),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .fillMaxHeight()
                                .background(accent)
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textDecoration = if (event.isCompleted) {
                                    TextDecoration.LineThrough
                                } else {
                                    TextDecoration.None
                                }
                            ),
                            color = ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 2.5.dp, end = 3.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }
                }

                if (overflowCount > 0) {
                    Text(
                        text = stringResource(R.string.calendar_month_more_events, overflowCount),
                        style = PharosTextStyles.tabularNumberCaption.copy(
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(AllDayChipShape)
                            .clickable(
                                role = Role.Button,
                                onClick = { onOverflowClick(partition.date, items) }
                            )
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ScrollableTimeGridBody(
    partitions: List<DayGridPartition>,
    visibleDates: List<LocalDate>,
    selectedDate: LocalDate,
    today: LocalDate,
    nowMinutes: Int,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    highlightWeekends: Boolean,
    displayZone: ZoneId,
    locale: Locale,
    scrollState: androidx.compose.foundation.ScrollState,
    haptics: PharosHaptics,
    onZoomChange: (zoomFactor: Float, centroidY: Float) -> Unit,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onCreateEventAt: (LocalDate, Int) -> Unit,
    onRescheduleEvent: (CalendarEvent, Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val totalGridHeight = hourHeightDp * HOURS_PER_DAY
    val currentOnZoom by rememberUpdatedState(onZoomChange)

    val activeDragState = remember { mutableStateOf<ActiveDragState?>(null) }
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
                        if (abs(zoom - 1f) > ZOOM_DEADZONE_EPSILON) {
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
                TimeGutter(
                    hourHeightDp = hourHeightDp,
                    is24Hour = is24Hour,
                    locale = locale,
                    modifier = Modifier
                        .width(TimeGutterWidth)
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

@Composable
private fun TimeGutter(
    hourHeightDp: Dp,
    is24Hour: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val formatter = remember(is24Hour, locale) {
        cachedTimeGridFormatter(if (is24Hour) "HH:mm" else "h a", locale)
    }
    val labels = remember(formatter) {
        List(HOURS_PER_DAY) { hour ->
            if (hour == 0) "" else LocalTime.of(hour, 0).format(formatter)
        }
    }
    val density = LocalDensity.current
    val hourHeightPx = remember(density, hourHeightDp) { with(density) { hourHeightDp.toPx() } }
    val halfLabelHeightPx = remember(density) { with(density) { 7.dp.roundToPx() } }

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
    ) {
        for (hour in 1 until HOURS_PER_DAY) {
            val yOffset = (hour * hourHeightPx).roundToInt() - halfLabelHeightPx
            Text(
                text = labels[hour],
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, yOffset) }
                    .padding(end = 6.dp)
            )
        }
    }
}

@Composable
private fun TimeGridColumnsArea(
    partitions: List<DayGridPartition>,
    visibleDates: List<LocalDate>,
    selectedDate: LocalDate,
    today: LocalDate,
    nowMinutes: Int,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    highlightWeekends: Boolean,
    displayZone: ZoneId,
    locale: Locale,
    activeDragState: MutableState<ActiveDragState?>,
    haptics: PharosHaptics,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onCreateEventAt: (LocalDate, Int) -> Unit,
    onRescheduleEvent: (CalendarEvent, Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeDrag = activeDragState.value
    val density = LocalDensity.current
    val isDark = PharosTheme.colors.isDark
    val hairlineColor = PharosTheme.colors.hairline
    val halfHourColor = remember(hairlineColor) { hairlineColor.copy(alpha = 0.55f) }
    val nowColor = MaterialTheme.colorScheme.primary
    val weekendTint = PharosTheme.colors.surfaceSubtle.copy(
        alpha = if (isDark) WEEKEND_BG_ALPHA_DARK else WEEKEND_BG_ALPHA_LIGHT
    )
    val selectedTint = PharosTheme.colors.accentSoft.copy(
        alpha = if (isDark) SELECTED_BG_ALPHA_DARK else SELECTED_BG_ALPHA_LIGHT
    )
    val showHalfHourDashes = hourHeightDp.value >= HALF_HOUR_DASH_THRESHOLD_DP

    BoxWithConstraints(modifier = modifier) {
        val columnCount = visibleDates.size.coerceAtLeast(1)
        val columnWidthDp = maxWidth / columnCount
        val columnWidthPx = with(density) { columnWidthDp.toPx() }
        val hourHeightPx = with(density) { hourHeightDp.toPx() }

        val currentDates by rememberUpdatedState(visibleDates)
        val currentColWidthPx by rememberUpdatedState(columnWidthPx)
        val currentHourHeightPx by rememberUpdatedState(hourHeightPx)
        val currentOnCreate by rememberUpdatedState(onCreateEventAt)
        val currentOnReschedule by rememberUpdatedState(onRescheduleEvent)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (activeDragState.value != null) return@detectTapGestures
                        val dates = currentDates
                        val colWidth = currentColWidthPx
                        val hourPx = currentHourHeightPx
                        if (dates.isEmpty() || colWidth <= 0f || hourPx <= 0f) return@detectTapGestures
                        val dayIndex = (offset.x / colWidth).toInt().coerceIn(0, dates.lastIndex)
                        val rawMinutes = ((offset.y / hourPx) * 60f)
                            .toInt()
                            .coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY - 1)
                        val snapped = TimeGridLayoutEngine.snapMinutes(rawMinutes, step = SNAP_STEP_MINUTES)
                            .coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY - SNAP_STEP_MINUTES)
                        currentOnCreate(dates[dayIndex], snapped)
                    }
                }
        ) {
            val width = size.width
            val colW = width / columnCount
            val hourPx = hourHeightDp.toPx()
            val hairlinePx = HairlineWidth.toPx()

            visibleDates.forEachIndexed { idx, date ->
                val left = idx * colW
                if (date == selectedDate) {
                    drawRect(
                        color = selectedTint,
                        topLeft = Offset(left, 0f),
                        size = androidx.compose.ui.geometry.Size(colW, size.height)
                    )
                } else if (highlightWeekends && isWeekendDay(date.dayOfWeek)) {
                    drawRect(
                        color = weekendTint,
                        topLeft = Offset(left, 0f),
                        size = androidx.compose.ui.geometry.Size(colW, size.height)
                    )
                }

                drawLine(
                    color = hairlineColor,
                    start = Offset(left, 0f),
                    end = Offset(left, size.height),
                    strokeWidth = hairlinePx
                )
            }

            for (hour in 0 until HOURS_PER_DAY) {
                val y = hour * hourPx
                drawLine(
                    color = hairlineColor,
                    start = Offset(0f, y),
                    end = Offset(width, y),
                    strokeWidth = hairlinePx
                )
                if (showHalfHourDashes) {
                    val halfY = y + hourPx * 0.5f
                    drawLine(
                        color = halfHourColor,
                        start = Offset(0f, halfY),
                        end = Offset(width, halfY),
                        strokeWidth = hairlinePx,
                        pathEffect = HalfHourDashEffect
                    )
                }
            }
        }

        partitions.forEachIndexed { dayIndex, partition ->
            val dayLeftDp = columnWidthDp * dayIndex

            partition.timedBlocks.forEach { block ->
                val isOriginDragging = activeDrag != null &&
                    activeDrag.occurrence.instanceKey == block.occurrence.instanceKey &&
                    activeDrag.originDate == block.date

                TimeGridEventBlock(
                    block = block,
                    dayLeftDp = dayLeftDp,
                    columnWidthDp = columnWidthDp,
                    hourHeightDp = hourHeightDp,
                    is24Hour = is24Hour,
                    locale = locale,
                    isDraggingOrigin = isOriginDragging,
                    onClick = { onEventClick(block.occurrence) },
                    onStartMoveDrag = {
                        if (activeDragState.value != null) return@TimeGridEventBlock
                        haptics.confirm()
                        activeDragState.value = ActiveDragState(
                            occurrence = block.occurrence,
                            kind = DragKind.MOVE,
                            originDate = block.date,
                            originStartMinute = block.startMinute,
                            originEndMinute = block.endMinute,
                            currentDate = block.date,
                            currentStartMinute = block.startMinute,
                            currentEndMinute = block.endMinute,
                            cumulativeDeltaX = 0f,
                            cumulativeDeltaY = 0f
                        )
                    },
                    onUpdateMoveDrag = { dx, dy ->
                        val drag = activeDragState.value ?: return@TimeGridEventBlock
                        if (drag.kind != DragKind.MOVE ||
                            drag.occurrence.instanceKey != block.occurrence.instanceKey ||
                            drag.originDate != block.date
                        ) {
                            return@TimeGridEventBlock
                        }
                        val dates = currentDates
                        val colW = currentColWidthPx
                        val hourPx = currentHourHeightPx
                        if (dates.isEmpty() || colW <= 0f || hourPx <= 0f) return@TimeGridEventBlock

                        val totalDx = drag.cumulativeDeltaX + dx
                        val totalDy = drag.cumulativeDeltaY + dy
                        val deltaMinutes = ((totalDy / hourPx) * 60f).roundToInt()
                        val duration = (drag.originEndMinute - drag.originStartMinute)
                            .coerceIn(MIN_EVENT_DURATION_MINUTES, TimeGridLayoutEngine.MINUTES_PER_DAY)
                        val maxStart = (TimeGridLayoutEngine.MINUTES_PER_DAY - duration).coerceAtLeast(0)
                        val snappedStart = TimeGridLayoutEngine.snapMinutes(
                            drag.originStartMinute + deltaMinutes,
                            step = SNAP_STEP_MINUTES
                        ).coerceIn(0, maxStart)
                        val snappedEnd = (snappedStart + duration)
                            .coerceAtMost(TimeGridLayoutEngine.MINUTES_PER_DAY)

                        val originIdx = dates.indexOf(drag.originDate).coerceAtLeast(0)
                        val colShift = (totalDx / colW).roundToInt()
                        val targetIdx = (originIdx + colShift).coerceIn(0, dates.lastIndex)
                        val targetDate = dates[targetIdx]

                        if (targetDate != drag.currentDate || snappedStart != drag.currentStartMinute) {
                            haptics.dragDetent()
                        }

                        activeDragState.value = drag.copy(
                            currentDate = targetDate,
                            currentStartMinute = snappedStart,
                            currentEndMinute = snappedEnd,
                            cumulativeDeltaX = totalDx,
                            cumulativeDeltaY = totalDy
                        )
                    },
                    onStartResizeDrag = {
                        if (activeDragState.value != null) return@TimeGridEventBlock
                        haptics.tick()
                        activeDragState.value = ActiveDragState(
                            occurrence = block.occurrence,
                            kind = DragKind.RESIZE_END,
                            originDate = block.date,
                            originStartMinute = block.startMinute,
                            originEndMinute = block.endMinute,
                            currentDate = block.date,
                            currentStartMinute = block.startMinute,
                            currentEndMinute = block.endMinute,
                            cumulativeDeltaX = 0f,
                            cumulativeDeltaY = 0f
                        )
                    },
                    onUpdateResizeDrag = { dy ->
                        val drag = activeDragState.value ?: return@TimeGridEventBlock
                        if (drag.kind != DragKind.RESIZE_END ||
                            drag.occurrence.instanceKey != block.occurrence.instanceKey ||
                            drag.originDate != block.date
                        ) {
                            return@TimeGridEventBlock
                        }
                        val hourPx = currentHourHeightPx
                        if (hourPx <= 0f) return@TimeGridEventBlock

                        val totalDy = drag.cumulativeDeltaY + dy
                        val deltaMinutes = ((totalDy / hourPx) * 60f).roundToInt()
                        val snappedEnd = TimeGridLayoutEngine.snapMinutes(
                            drag.originEndMinute + deltaMinutes,
                            step = SNAP_STEP_MINUTES
                        ).coerceIn(
                            drag.originStartMinute + MIN_EVENT_DURATION_MINUTES,
                            TimeGridLayoutEngine.MINUTES_PER_DAY
                        )

                        if (snappedEnd != drag.currentEndMinute) {
                            haptics.dragDetent()
                        }

                        activeDragState.value = drag.copy(
                            currentEndMinute = snappedEnd,
                            cumulativeDeltaY = totalDy
                        )
                    },
                    onFinishDrag = { expectedKind ->
                        val drag = activeDragState.value ?: return@TimeGridEventBlock
                        if (drag.kind != expectedKind ||
                            drag.occurrence.instanceKey != block.occurrence.instanceKey ||
                            drag.originDate != block.date
                        ) {
                            return@TimeGridEventBlock
                        }
                        activeDragState.value = null
                        val changed = drag.currentDate != drag.originDate ||
                            drag.currentStartMinute != drag.originStartMinute ||
                            drag.currentEndMinute != drag.originEndMinute
                        if (changed) {
                            val (newStartMs, newEndMs) = computeRescheduledMillis(
                                event = drag.occurrence.event,
                                originDate = drag.originDate,
                                originStartMinute = drag.originStartMinute,
                                newDate = drag.currentDate,
                                newStartMinute = drag.currentStartMinute,
                                newEndMinute = drag.currentEndMinute,
                                isResize = drag.kind == DragKind.RESIZE_END,
                                displayZone = displayZone
                            )
                            haptics.confirm()
                            currentOnReschedule(drag.occurrence.event, newStartMs, newEndMs)
                        }
                    },
                    onCancelDrag = { expectedKind ->
                        val drag = activeDragState.value ?: return@TimeGridEventBlock
                        if (drag.kind == expectedKind &&
                            drag.occurrence.instanceKey == block.occurrence.instanceKey &&
                            drag.originDate == block.date
                        ) {
                            activeDragState.value = null
                        }
                    }
                )
            }
        }

        val todayColumnIndex = visibleDates.indexOf(today)
        if (todayColumnIndex >= 0) {
            val nowOffsetDp = hourHeightDp * (nowMinutes / 60f)
            val nowLeftDp = columnWidthDp * todayColumnIndex
            val dotOffsetY = nowOffsetDp - (NowIndicatorDotSize / 2)
            val lineOffsetY = nowOffsetDp - (NowIndicatorLineHeight / 2)

            Box(
                modifier = Modifier
                    .offset(x = nowLeftDp, y = lineOffsetY)
                    .width(columnWidthDp)
                    .height(NowIndicatorLineHeight)
                    .zIndex(3f)
                    .background(nowColor)
            )
            Box(
                modifier = Modifier
                    .offset(x = nowLeftDp - (NowIndicatorDotSize / 2), y = dotOffsetY)
                    .size(NowIndicatorDotSize)
                    .zIndex(4f)
                    .clip(CircleShape)
                    .background(nowColor)
            )
        }

        if (activeDrag != null) {
            val targetIdx = visibleDates.indexOf(activeDrag.currentDate)
            if (targetIdx >= 0) {
                DragPreviewBlock(
                    dragState = activeDrag,
                    dayLeftDp = columnWidthDp * targetIdx,
                    columnWidthDp = columnWidthDp,
                    hourHeightDp = hourHeightDp,
                    is24Hour = is24Hour,
                    locale = locale
                )
            }
        }
    }
}

@Composable
private fun TimeGridEventBlock(
    block: PositionedTimeBlock,
    dayLeftDp: Dp,
    columnWidthDp: Dp,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    locale: Locale,
    isDraggingOrigin: Boolean,
    onClick: () -> Unit,
    onStartMoveDrag: () -> Unit,
    onUpdateMoveDrag: (dx: Float, dy: Float) -> Unit,
    onStartResizeDrag: () -> Unit,
    onUpdateResizeDrag: (dy: Float) -> Unit,
    onFinishDrag: (DragKind) -> Unit,
    onCancelDrag: (DragKind) -> Unit
) {
    val event = block.occurrence.event
    val isLocalEditable = event.source == CalendarSource.LOCAL
    val isDark = PharosTheme.colors.isDark
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentColor = remember(event.colorArgb, fallbackColor) {
        resolveEventColor(event.colorArgb, fallbackColor)
    }
    val surfaceBase = MaterialTheme.colorScheme.surface
    val bgColor = remember(accentColor, surfaceBase, isDark) {
        lerp(
            surfaceBase,
            accentColor,
            if (isDark) BLOCK_BG_ALPHA_DARK else BLOCK_BG_ALPHA_LIGHT
        )
    }
    val borderColor = remember(accentColor, isDark) {
        accentColor.copy(alpha = if (isDark) BLOCK_BORDER_ALPHA_DARK else BLOCK_BORDER_ALPHA_LIGHT)
    }
    val inkColor = remember(accentColor, isDark) {
        if (isDark) {
            lerp(accentColor, Color.White, BLOCK_INK_BLEND_DARK)
        } else {
            lerp(accentColor, Color.Black, BLOCK_INK_BLEND_LIGHT)
        }
    }

    val totalCols = block.totalColumns.coerceAtLeast(1)
    val colIndex = block.column.coerceIn(0, totalCols - 1)
    val innerAreaWidth = (columnWidthDp - EventBlockGap * 2).coerceAtLeast(8.dp)
    val slotWidth = innerAreaWidth / totalCols
    val blockWidth = (slotWidth - EventBlockGap).coerceAtLeast(6.dp)
    val blockLeft = dayLeftDp + EventBlockGap + (slotWidth * colIndex)

    val startFraction = block.startMinute.coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY) / 60f
    val durationMinutes = (block.endMinute - block.startMinute).coerceAtLeast(MIN_EVENT_DURATION_MINUTES)
    val topOffset = hourHeightDp * startFraction
    val rawHeight = hourHeightDp * (durationMinutes / 60f)
    val blockHeight = rawHeight.coerceAtLeast(MinEventBlockHeight)

    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val titleText = remember(event.title, untitledLabel) {
        event.title.trim().ifEmpty { untitledLabel }
    }
    val trimmedLocation = remember(event.location) { event.location.trim() }
    val timeRangeText = remember(block.startMinute, block.endMinute, is24Hour, locale) {
        formatMinuteRange(block.startMinute, block.endMinute, is24Hour, locale)
    }
    val baseA11y = stringResource(R.string.timegrid_event_a11y, titleText, timeRangeText)
    val dragHintA11y = if (isLocalEditable) {
        stringResource(R.string.timegrid_event_a11y_drag_hint)
    } else {
        null
    }
    val resizeA11y = stringResource(R.string.timegrid_resize_handle_a11y)

    val blockAlpha = when {
        isDraggingOrigin -> DRAGGING_ORIGIN_ALPHA
        event.isCompleted -> COMPLETED_BLOCK_ALPHA
        else -> 1f
    }

    val currentOnStartMove by rememberUpdatedState(onStartMoveDrag)
    val currentOnUpdateMove by rememberUpdatedState(onUpdateMoveDrag)
    val currentOnStartResize by rememberUpdatedState(onStartResizeDrag)
    val currentOnUpdateResize by rememberUpdatedState(onUpdateResizeDrag)
    val currentOnFinish by rememberUpdatedState(onFinishDrag)
    val currentOnCancel by rememberUpdatedState(onCancelDrag)

    Box(
        modifier = Modifier
            .offset(x = blockLeft, y = topOffset)
            .width(blockWidth)
            .height(blockHeight)
            .zIndex(if (isDraggingOrigin) 0f else 1f)
            .alpha(blockAlpha)
            .clip(EventBlockShape)
            .background(bgColor)
            .border(width = HairlineWidth, color = borderColor, shape = EventBlockShape)
            .then(
                if (isLocalEditable) {
                    Modifier.pointerInput(block.occurrence.instanceKey, block.date) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { currentOnStartMove() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                currentOnUpdateMove(dragAmount.x, dragAmount.y)
                            },
                            onDragEnd = { currentOnFinish(DragKind.MOVE) },
                            onDragCancel = { currentOnCancel(DragKind.MOVE) }
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = if (dragHintA11y != null) {
                    "$baseA11y. $dragHintA11y"
                } else {
                    baseA11y
                }
            }
    ) {
        Box(
            modifier = Modifier
                .width(EventBlockRailWidth)
                .fillMaxHeight()
                .background(accentColor)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = EventBlockRailWidth + 4.dp,
                    end = 3.dp,
                    top = 2.dp,
                    bottom = if (isLocalEditable && blockHeight >= ResizeHandleVisibleHeight) 6.dp else 2.dp
                ),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (event.isCompleted) {
                        TextDecoration.LineThrough
                    } else {
                        TextDecoration.None
                    }
                ),
                color = inkColor,
                maxLines = when {
                    blockHeight >= LocationVisibleBlockHeight -> 3
                    blockHeight >= TimeVisibleBlockHeight -> 2
                    else -> 1
                },
                overflow = TextOverflow.Ellipsis
            )

            if (blockHeight >= TimeVisibleBlockHeight) {
                Text(
                    text = timeRangeText,
                    style = PharosTextStyles.tabularNumberCaption.copy(
                        fontSize = 9.5.sp,
                        lineHeight = 12.sp
                    ),
                    color = inkColor.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (blockHeight >= LocationVisibleBlockHeight && trimmedLocation.isNotEmpty()) {
                Text(
                    text = trimmedLocation,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Normal
                    ),
                    color = inkColor.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isLocalEditable && blockHeight >= ResizeHandleVisibleHeight) {
            val resizeTouchHeight = minOf(
                ResizeHandleTouchHeight,
                (blockHeight * MAX_RESIZE_HANDLE_HEIGHT_FRACTION).coerceAtLeast(MinResizeHandleTouchHeight)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(resizeTouchHeight)
                    .semantics { contentDescription = resizeA11y }
                    .pointerInput(block.occurrence.instanceKey, block.date) {
                        detectVerticalDragGestures(
                            onDragStart = { currentOnStartResize() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                currentOnUpdateResize(dragAmount)
                            },
                            onDragEnd = { currentOnFinish(DragKind.RESIZE_END) },
                            onDragCancel = { currentOnCancel(DragKind.RESIZE_END) }
                        )
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 2.dp)
                        .width(ResizeHandlePillWidth)
                        .height(ResizeHandlePillHeight)
                        .clip(PillShape)
                        .background(accentColor.copy(alpha = 0.55f))
                )
            }
        }
    }
}

@Composable
private fun DragPreviewBlock(
    dragState: ActiveDragState,
    dayLeftDp: Dp,
    columnWidthDp: Dp,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    locale: Locale
) {
    val event = dragState.occurrence.event
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentColor = remember(event.colorArgb, fallbackColor) {
        resolveEventColor(event.colorArgb, fallbackColor)
    }
    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val titleText = remember(event.title, untitledLabel) {
        event.title.trim().ifEmpty { untitledLabel }
    }
    val timeRangeText = remember(dragState.currentStartMinute, dragState.currentEndMinute, is24Hour, locale) {
        formatMinuteRange(
            dragState.currentStartMinute,
            dragState.currentEndMinute,
            is24Hour,
            locale
        )
    }
    val deltaMinutes = if (dragState.kind == DragKind.RESIZE_END) {
        dragState.currentEndMinute - dragState.originEndMinute
    } else {
        dragState.currentStartMinute - dragState.originStartMinute
    }
    val deltaText = formatSignedDeltaLabel(deltaMinutes)

    val topOffset = hourHeightDp * (dragState.currentStartMinute / 60f)
    val duration = (dragState.currentEndMinute - dragState.currentStartMinute)
        .coerceAtLeast(MIN_EVENT_DURATION_MINUTES)
    val previewHeight = (hourHeightDp * (duration / 60f)).coerceAtLeast(MinEventBlockHeight)
    val previewWidth = (columnWidthDp - EventBlockGap * 2).coerceAtLeast(12.dp)

    Surface(
        modifier = Modifier
            .offset(x = dayLeftDp + EventBlockGap, y = topOffset)
            .width(previewWidth)
            .height(previewHeight)
            .zIndex(5f),
        shape = EventBlockShape,
        color = accentColor.copy(alpha = 0.92f),
        shadowElevation = PreviewElevation
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .border(width = 1.5.dp, color = Color.White.copy(alpha = 0.85f), shape = EventBlockShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (deltaText != null) "$timeRangeText ($deltaText)" else timeRangeText,
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (deltaText != null) {
        val badgeOffsetY = if (dragState.currentStartMinute < 30) {
            topOffset + previewHeight + 2.dp
        } else {
            topOffset - 22.dp
        }
        Surface(
            modifier = Modifier
                .offset(x = dayLeftDp + EventBlockGap, y = badgeOffsetY)
                .zIndex(6f),
            shape = RoundedCornerShape(PharosCornerRadius.pill),
            color = MaterialTheme.colorScheme.inverseSurface,
            shadowElevation = 2.dp
        ) {
            Text(
                text = "$timeRangeText · $deltaText",
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.inverseOnSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun formatSignedDeltaLabel(deltaMinutes: Int): String? {
    if (deltaMinutes == 0) return null
    val sign = if (deltaMinutes > 0) "+" else "−"
    val absMinutes = abs(deltaMinutes)
    val hours = absMinutes / 60
    val mins = absMinutes % 60
    return when {
        hours == 0 -> stringResource(R.string.timegrid_delta_minutes, sign, mins)
        mins == 0 -> stringResource(R.string.timegrid_delta_hours, sign, hours)
        else -> stringResource(R.string.timegrid_delta_hours_minutes, sign, hours, mins)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllDayOverflowSheet(
    selection: AllDayOverflowSelection,
    locale: Locale,
    onDismiss: () -> Unit,
    onEventClick: (ExpandedOccurrence) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateLabel = remember(selection.date, locale) {
        val formatter = cachedTimeGridFormatter("EEE, d MMMM", locale)
        selection.date.format(formatter).replaceFirstChar { ch -> ch.titlecase(locale) }
    }
    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val fallbackColor = MaterialTheme.colorScheme.primary

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.md)
                .padding(bottom = PharosSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.timegrid_all_day_overflow_title, dateLabel),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            selection.occurrences.forEach { occurrence ->
                val event = occurrence.event
                val accent = remember(event.colorArgb, fallbackColor) {
                    resolveEventColor(event.colorArgb, fallbackColor)
                }
                val title = remember(event.title, untitledLabel) {
                    event.title.trim().ifEmpty { untitledLabel }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .clip(ControlShape)
                        .background(PharosTheme.colors.surfaceSubtle)
                        .clickable(role = Role.Button, onClick = { onEventClick(occurrence) })
                        .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(24.dp)
                            .clip(PillShape)
                            .background(accent)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            textDecoration = if (event.isCompleted) {
                                TextDecoration.LineThrough
                            } else {
                                TextDecoration.None
                            }
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun shiftAnchorDate(anchor: LocalDate, mode: TimeGridMode, direction: Long): LocalDate = when (mode) {
    TimeGridMode.DAY -> anchor.plusDays(direction)
    TimeGridMode.THREE_DAY -> anchor.plusDays(direction * 3L)
    TimeGridMode.WORK_WEEK, TimeGridMode.FULL_WEEK -> anchor.plusWeeks(direction)
}

private fun sortAllDayOccurrences(items: List<ExpandedOccurrence>): List<ExpandedOccurrence> {
    if (items.size <= 1) return items
    return items.sortedWith(
        compareBy<ExpandedOccurrence>(
            { it.event.isCompleted },
            { it.event.title.lowercase(Locale.ROOT) }
        )
    )
}

private fun isWeekendDay(dayOfWeek: DayOfWeek): Boolean =
    dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY

private fun formatShortWeekday(dayOfWeek: DayOfWeek, locale: Locale): String {
    val raw = dayOfWeek.getDisplayName(TextStyle.SHORT, locale).trimEnd('.')
    return raw.replaceFirstChar { ch -> ch.titlecase(locale) }
}

private fun formatDateRangeHeader(dates: List<LocalDate>, locale: Locale): String {
    if (dates.isEmpty()) return ""
    val first = dates.first()
    val last = dates.last()
    return when {
        first == last -> {
            val formatter = cachedTimeGridFormatter("d MMMM yyyy", locale)
            first.format(formatter)
        }
        first.year == last.year && first.month == last.month -> {
            val monthYear = first.format(cachedTimeGridFormatter("MMMM yyyy", locale))
            "${first.dayOfMonth}–${last.dayOfMonth} $monthYear"
        }
        first.year == last.year -> {
            val dayMonth = cachedTimeGridFormatter("d MMM", locale)
            "${first.format(dayMonth)} – ${last.format(dayMonth)} ${last.year}"
        }
        else -> {
            val dayMonthYear = cachedTimeGridFormatter("d MMM yyyy", locale)
            "${first.format(dayMonthYear)} – ${last.format(dayMonthYear)}"
        }
    }
}

private fun formatMinuteRange(
    startMinute: Int,
    endMinute: Int,
    is24Hour: Boolean,
    locale: Locale
): String {
    val startStr = formatMinuteOfDay(startMinute, is24Hour, locale)
    val endStr = formatMinuteOfDay(endMinute, is24Hour, locale)
    return "$startStr–$endStr"
}

private fun formatMinuteOfDay(
    minuteOfDay: Int,
    is24Hour: Boolean,
    locale: Locale
): String {
    val clamped = minuteOfDay.coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY)
    val hour = (clamped / 60) % 24
    val minute = clamped % 60
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    val formatter = cachedTimeGridFormatter(pattern, locale)
    return LocalTime.of(hour, minute).format(formatter)
}

private fun computeRescheduledMillis(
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

    val safeStartMinute = newStartMinute.coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY - MIN_EVENT_DURATION_MINUTES)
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
            safeStartMinute + MIN_EVENT_DURATION_MINUTES,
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
            val durationMinutes = ((event.endEpochMillis - event.startEpochMillis) / MINUTE_MILLIS)
                .coerceAtLeast(MIN_EVENT_DURATION_MINUTES.toLong())
            newStartZdt.plusMinutes(durationMinutes).toInstant().toEpochMilli()
        }
    }

    val safeEnd = newEndMillis.coerceAtLeast(newStartMillis + MIN_EVENT_DURATION_MINUTES * MINUTE_MILLIS)
    return newStartMillis to safeEnd
}

private fun resolveEventColor(colorArgb: Int, fallback: Color): Color {
    val alpha = (colorArgb ushr 24) and 0xFF
    return if (alpha == 0) fallback else Color(colorArgb)
}
