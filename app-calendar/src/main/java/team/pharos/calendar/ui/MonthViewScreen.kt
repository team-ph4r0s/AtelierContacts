package team.pharos.calendar.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosMotion
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val MONTH_TRANSITION_MS = 210
private const val MONTH_EXIT_FADE_MS = 110
private const val MONTH_OUT_OF_MONTH_DAY_ALPHA = 0.56f
private const val MONTH_OUT_OF_MONTH_BAR_ALPHA = 0.45f
private const val MONTH_WEEKEND_BG_ALPHA_LIGHT = 0.58f
private const val MONTH_WEEKEND_BG_ALPHA_DARK = 0.34f
private const val MONTH_SELECTED_BG_ALPHA_LIGHT = 0.34f
private const val MONTH_SELECTED_BG_ALPHA_DARK = 0.22f
private const val MONTH_PILL_BG_ALPHA_LIGHT = 0.12f
private const val MONTH_PILL_BG_ALPHA_DARK = 0.20f
private const val MONTH_PILL_INK_BLEND_LIGHT = 0.42f
private const val MONTH_PILL_INK_BLEND_DARK = 0.58f
private const val MONTH_ACTION_DEBOUNCE_MS = 450L
private const val MONTH_TASK_TOGGLE_DEBOUNCE_MS = 350L
private const val MONTH_DRAG_FEEDBACK_DAMPING = 0.28f
private const val MONTH_GRID_WEIGHT = 0.60f
private const val MONTH_AGENDA_PANE_WEIGHT = 0.40f

private val MonthGridHairlineWidth = 0.5.dp
private val MonthSelectedBorderWidth = 1.5.dp
private val MonthWeekNumberColumnWidth = 24.dp
private val MonthDayBadgeSize = 24.dp
private val MonthEventBarHeight = 17.dp
private val MonthEventBarStripeWidth = 2.dp
private val MonthSwipeThresholdDp = 56.dp
private val MonthMaxLiveDragShiftDp = 36.dp

private val MonthCellShape by lazy { RoundedCornerShape(6.dp) }
private val MonthEventBarShape by lazy { RoundedCornerShape(3.dp) }
private val MonthHeaderChipShape by lazy { RoundedCornerShape(PharosCornerRadius.chip) }

@Composable
fun MonthViewScreen(
    uiState: CalendarUiState,
    onSelectDate: (LocalDate) -> Unit,
    onNavigateMonth: (Int) -> Unit,
    onOpenDatePicker: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenYearHeatmap: () -> Unit,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onToggleTask: (CalendarEvent) -> Unit,
    onAddEventForDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val displayZone = remember { ZoneId.systemDefault() }
    val is24Hour = remember(context, configuration) { DateFormat.is24HourFormat(context) }
    val displayedMonth = uiState.displayedMonth
    val selectedDate = uiState.selectedDate
    val preferences = uiState.preferences
    val today = remember(displayZone, selectedDate, displayedMonth) { LocalDate.now(displayZone) }
    val haptics = rememberPharosHaptics()
    var lastAddEventMs by remember { mutableLongStateOf(0L) }
    var lastToggledTaskId by remember { mutableStateOf<String?>(null) }
    var lastToggledTaskMs by remember { mutableLongStateOf(0L) }

    val selectedDayOccurrences = remember(uiState.occurrencesByDate, selectedDate) {
        sortMonthOccurrencesForDisplay(uiState.occurrencesByDate[selectedDate].orEmpty())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        MonthHeaderRow(
            displayedMonth = displayedMonth,
            locale = locale,
            onPrevMonth = {
                haptics.tick()
                onNavigateMonth(-1)
            },
            onNextMonth = {
                haptics.tick()
                onNavigateMonth(1)
            },
            onOpenDatePicker = onOpenDatePicker
        )

        MonthWeekdayHeaderRow(
            startOnMonday = preferences.startOnMonday,
            showWeekNumbers = preferences.showWeekNumbers,
            highlightWeekends = preferences.highlightWeekends,
            locale = locale
        )

        HorizontalDivider(thickness = MonthGridHairlineWidth, color = PharosTheme.colors.hairline)

        MonthGridContainer(
            displayedMonth = displayedMonth,
            selectedDate = selectedDate,
            today = today,
            occurrencesByDate = uiState.occurrencesByDate,
            startOnMonday = preferences.startOnMonday,
            showWeekNumbers = preferences.showWeekNumbers,
            highlightWeekends = preferences.highlightWeekends,
            locale = locale,
            onSelectDate = { date ->
                haptics.tick()
                onSelectDate(date)
            },
            onNavigateMonth = { delta ->
                haptics.tick()
                onNavigateMonth(delta)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(MONTH_GRID_WEIGHT)
        )

        HorizontalDivider(thickness = 1.dp, color = PharosTheme.colors.hairline)

        MonthDayAgendaPane(
            selectedDate = selectedDate,
            today = today,
            occurrences = selectedDayOccurrences,
            isLoading = uiState.isLoading,
            is24Hour = is24Hour,
            displayZone = displayZone,
            locale = locale,
            hasFloatingCreateButton = selectedDayOccurrences.isNotEmpty(),
            onEventClick = onEventClick,
            onToggleTask = { event ->
                val now = SystemClock.elapsedRealtime()
                if (event.id == lastToggledTaskId && now - lastToggledTaskMs < MONTH_TASK_TOGGLE_DEBOUNCE_MS) {
                    return@MonthDayAgendaPane
                }
                lastToggledTaskId = event.id
                lastToggledTaskMs = now
                haptics.tick()
                onToggleTask(event)
            },
            onAddEvent = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastAddEventMs < MONTH_ACTION_DEBOUNCE_MS) return@MonthDayAgendaPane
                lastAddEventMs = now
                onAddEventForDate(selectedDate)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(MONTH_AGENDA_PANE_WEIGHT)
        )
    }
}

@Composable
private fun MonthHeaderRow(
    displayedMonth: YearMonth,
    locale: Locale,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenDatePicker: () -> Unit
) {
    val monthTitle = remember(displayedMonth, locale) { formatMonthYearTitle(displayedMonth, locale) }
    val pickDateDescription = stringResource(R.string.calendar_month_pick_date)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xxs, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onPrevMonth,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.calendar_month_prev),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .clip(MonthHeaderChipShape)
                .clickable(role = Role.Button, onClick = onOpenDatePicker)
                .semantics(mergeDescendants = true) {
                    heading()
                    contentDescription = "$monthTitle, $pickDateDescription"
                }
                .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Text(
                text = monthTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(
            onClick = onNextMonth,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.calendar_month_next),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun MonthWeekdayHeaderRow(
    startOnMonday: Boolean,
    showWeekNumbers: Boolean,
    highlightWeekends: Boolean,
    locale: Locale
) {
    val weekdays = remember(startOnMonday) { orderedMonthWeekdays(startOnMonday) }
    val weekendTint = PharosTheme.colors.surfaceSubtle.copy(
        alpha = if (PharosTheme.colors.isDark) MONTH_WEEKEND_BG_ALPHA_DARK else MONTH_WEEKEND_BG_ALPHA_LIGHT
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showWeekNumbers) {
            Text(
                text = stringResource(R.string.calendar_week_number_short),
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.width(MonthWeekNumberColumnWidth)
            )
        }

        weekdays.forEach { dayOfWeek ->
            val isWeekend = isMonthWeekendDay(dayOfWeek)
            val label = remember(dayOfWeek, locale) { formatMonthShortWeekday(dayOfWeek, locale) }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(if (highlightWeekends && isWeekend) Modifier.background(weekendTint) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isWeekend && highlightWeekends) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isWeekend && highlightWeekends) {
                        PharosTheme.colors.accentInk.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun MonthGridContainer(
    displayedMonth: YearMonth,
    selectedDate: LocalDate,
    today: LocalDate,
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>,
    startOnMonday: Boolean,
    showWeekNumbers: Boolean,
    highlightWeekends: Boolean,
    locale: Locale,
    onSelectDate: (LocalDate) -> Unit,
    onNavigateMonth: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { MonthSwipeThresholdDp.toPx() } }
    val maxLiveShiftPx = remember(density) { with(density) { MonthMaxLiveDragShiftDp.toPx() } }
    val currentNavigateMonth by rememberUpdatedState(onNavigateMonth)
    var rawDragOffsetPx by remember { mutableFloatStateOf(0f) }
    val animatedDragShiftPx by animateFloatAsState(
        targetValue = (rawDragOffsetPx * MONTH_DRAG_FEEDBACK_DAMPING).coerceIn(-maxLiveShiftPx, maxLiveShiftPx),
        animationSpec = PharosMotion.contentSpring,
        label = "month_drag_feedback"
    )

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(swipeThresholdPx) {
                var accumulatedDragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        accumulatedDragX = 0f
                        rawDragOffsetPx = 0f
                    },
                    onDragCancel = {
                        accumulatedDragX = 0f
                        rawDragOffsetPx = 0f
                    },
                    onDragEnd = {
                        if (abs(accumulatedDragX) >= swipeThresholdPx) {
                            currentNavigateMonth(if (accumulatedDragX < 0f) 1 else -1)
                        }
                        accumulatedDragX = 0f
                        rawDragOffsetPx = 0f
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        accumulatedDragX += dragAmount
                        rawDragOffsetPx = accumulatedDragX
                    }
                )
            }
    ) {
        AnimatedContent(
            targetState = displayedMonth,
            transitionSpec = {
                val direction = if (targetState.isAfter(initialState)) 1 else -1
                val enter = slideInHorizontally(
                    tween(MONTH_TRANSITION_MS, easing = PharosMotion.standardEasing)
                ) { width -> direction * (width / 5) } +
                    fadeIn(tween(MONTH_TRANSITION_MS, easing = PharosMotion.standardEasing))
                val exit = slideOutHorizontally(
                    tween(MONTH_TRANSITION_MS, easing = PharosMotion.exitEasing)
                ) { width -> -direction * (width / 5) } +
                    fadeOut(tween(MONTH_EXIT_FADE_MS, easing = PharosMotion.exitEasing))
                (enter togetherWith exit).using(SizeTransform(clip = true))
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = animatedDragShiftPx },
            label = "month_grid_transition"
        ) { targetMonth ->
            val weeks = remember(targetMonth, startOnMonday) {
                buildMonthGridWeeks(targetMonth, startOnMonday)
            }
            MonthGridRows(
                displayedMonth = targetMonth,
                weeks = weeks,
                selectedDate = selectedDate,
                today = today,
                occurrencesByDate = occurrencesByDate,
                showWeekNumbers = showWeekNumbers,
                highlightWeekends = highlightWeekends,
                locale = locale,
                onSelectDate = onSelectDate
            )
        }
    }
}

@Composable
private fun MonthGridRows(
    displayedMonth: YearMonth,
    weeks: List<List<LocalDate>>,
    selectedDate: LocalDate,
    today: LocalDate,
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>,
    showWeekNumbers: Boolean,
    highlightWeekends: Boolean,
    locale: Locale,
    onSelectDate: (LocalDate) -> Unit
) {
    val rowCount = weeks.size.coerceAtLeast(1)
    val dateA11yFormatter = remember(locale) { monthCachedFormatter("d MMMM", locale) }
    val weekNumbers = remember(weeks) { weeks.map(::isoWeekNumberForMonthRow) }
    val sortedEventsByDate = remember(weeks, occurrencesByDate) {
        buildMap(capacity = weeks.size * MONTH_DAYS_PER_WEEK) {
            weeks.forEach { weekDates ->
                weekDates.forEach { date ->
                    put(date, sortMonthOccurrencesForDisplay(occurrencesByDate[date].orEmpty()))
                }
            }
        }
    }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val approxRowHeightDp = (maxHeight / rowCount).value / fontScale
        val maxBars = resolveMonthCellMaxBars(approxRowHeightDp)
        val hairline = PharosTheme.colors.hairline
        val verticalHairline = remember(hairline) { hairline.copy(alpha = 0.45f) }

        Column(modifier = Modifier.fillMaxSize()) {
            weeks.forEachIndexed { rowIndex, weekDates ->
                val isoWeekNumber = weekNumbers[rowIndex]
                Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    if (showWeekNumbers) {
                        Box(
                            modifier = Modifier
                                .width(MonthWeekNumberColumnWidth)
                                .fillMaxHeight()
                                .padding(top = 5.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = isoWeekNumber.toString(),
                                style = PharosTextStyles.tabularNumberCaption.copy(
                                    fontSize = 12.sp,
                                    lineHeight = 15.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        MonthVerticalGridHairline(verticalHairline)
                    }

                    weekDates.forEachIndexed { colIndex, date ->
                        val isCurrentMonth = date.year == displayedMonth.year && date.month == displayedMonth.month
                        MonthDayCell(
                            date = date,
                            occurrences = sortedEventsByDate[date].orEmpty(),
                            maxBars = maxBars,
                            isCurrentMonth = isCurrentMonth,
                            isSelected = date == selectedDate,
                            isToday = date == today,
                            highlightWeekend = highlightWeekends && isMonthWeekendDay(date.dayOfWeek),
                            dateA11yFormatter = dateA11yFormatter,
                            onClick = { onSelectDate(date) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        if (colIndex < weekDates.lastIndex) {
                            MonthVerticalGridHairline(verticalHairline)
                        }
                    }
                }
                if (rowIndex < weeks.lastIndex) {
                    HorizontalDivider(thickness = MonthGridHairlineWidth, color = hairline)
                }
            }
        }
    }
}

@Composable
private fun MonthVerticalGridHairline(color: Color) {
    Box(
        modifier = Modifier
            .width(MonthGridHairlineWidth)
            .fillMaxHeight()
            .background(color)
    )
}

@Composable
private fun MonthDayCell(
    date: LocalDate,
    occurrences: List<ExpandedOccurrence>,
    maxBars: Int,
    isCurrentMonth: Boolean,
    isSelected: Boolean,
    isToday: Boolean,
    highlightWeekend: Boolean,
    dateA11yFormatter: DateTimeFormatter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = PharosTheme.colors.isDark
    val backgroundColor = when {
        isSelected -> PharosTheme.colors.accentSoft.copy(
            alpha = if (isDark) MONTH_SELECTED_BG_ALPHA_DARK else MONTH_SELECTED_BG_ALPHA_LIGHT
        )
        highlightWeekend -> PharosTheme.colors.surfaceSubtle.copy(
            alpha = if (isDark) MONTH_WEEKEND_BG_ALPHA_DARK else MONTH_WEEKEND_BG_ALPHA_LIGHT
        )
        else -> Color.Transparent
    }
    val formattedDate = remember(date, dateA11yFormatter) { date.format(dateA11yFormatter) }
    val cellA11y = if (occurrences.isEmpty()) {
        formattedDate
    } else {
        pluralStringResource(
            R.plurals.calendar_month_day_a11y_events,
            occurrences.size,
            formattedDate,
            occurrences.size
        )
    }

    val hasOverflow = occurrences.size > maxBars
    val visibleCount = if (hasOverflow) (maxBars - 1).coerceAtLeast(1) else occurrences.size
    val overflowCount = (occurrences.size - visibleCount).coerceAtLeast(0)
    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val dayBadgeSize = MonthDayBadgeSize * LocalDensity.current.fontScale.coerceIn(1f, 1.3f)

    Column(
        modifier = modifier
            .then(if (isSelected) Modifier.clip(MonthCellShape) else Modifier)
            .background(backgroundColor)
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = MonthSelectedBorderWidth,
                        color = MaterialTheme.colorScheme.primary,
                        shape = MonthCellShape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                selected = isSelected
                contentDescription = cellA11y
            }
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = dayBadgeSize, minHeight = dayBadgeSize)
                .then(
                    if (isToday) {
                        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = when {
                        isToday || isSelected -> FontWeight.Bold
                        isCurrentMonth -> FontWeight.Medium
                        else -> FontWeight.Normal
                    }
                ),
                color = when {
                    isToday -> MaterialTheme.colorScheme.onPrimary
                    isSelected -> PharosTheme.colors.accentInk
                    isCurrentMonth -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = MONTH_OUT_OF_MONTH_DAY_ALPHA)
                },
                maxLines = 1,
                softWrap = false
            )
        }

        if (visibleCount > 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isCurrentMonth) 1f else MONTH_OUT_OF_MONTH_BAR_ALPHA),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                for (index in 0 until visibleCount) {
                    MonthEventTitleBar(
                        event = occurrences[index].event,
                        fallbackTitle = untitledLabel,
                        isDark = isDark
                    )
                }
            }
        }

        if (overflowCount > 0) {
            Text(
                text = stringResource(R.string.calendar_month_more_events, overflowCount),
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = if (isCurrentMonth) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = MONTH_OUT_OF_MONTH_BAR_ALPHA)
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
            )
        }
    }
}

@Composable
private fun MonthEventTitleBar(
    event: CalendarEvent,
    fallbackTitle: String,
    isDark: Boolean
) {
    val fallbackColor = MaterialTheme.colorScheme.primary
    val baseColor = remember(event.colorArgb, fallbackColor) {
        resolveMonthEventColor(event.colorArgb, fallbackColor)
    }
    val pillBackground = remember(baseColor, isDark) {
        baseColor.copy(alpha = if (isDark) MONTH_PILL_BG_ALPHA_DARK else MONTH_PILL_BG_ALPHA_LIGHT)
    }
    val textColor = remember(baseColor, isDark) {
        if (isDark) {
            lerp(baseColor, Color.White, MONTH_PILL_INK_BLEND_DARK)
        } else {
            lerp(baseColor, Color(0xFF0F1419), MONTH_PILL_INK_BLEND_LIGHT)
        }
    }
    val displayTitle = remember(event.title, fallbackTitle) {
        event.title.trim().ifEmpty { fallbackTitle }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MonthEventBarHeight)
            .height(IntrinsicSize.Min)
            .alpha(if (event.isCompleted) MONTH_COMPLETED_BAR_ALPHA else 1f)
            .clip(MonthEventBarShape)
            .background(pillBackground),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(MonthEventBarStripeWidth)
                .fillMaxHeight()
                .background(baseColor)
        )
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                textDecoration = if (event.isCompleted) TextDecoration.LineThrough else TextDecoration.None
            ),
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp, end = 3.dp, top = 1.dp, bottom = 1.dp)
        )
    }
}
