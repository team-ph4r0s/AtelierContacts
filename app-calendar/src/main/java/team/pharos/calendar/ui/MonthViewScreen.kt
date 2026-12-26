package team.pharos.calendar.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val DAYS_PER_WEEK = 7
private const val MONTH_TRANSITION_MS = 220
private const val OUT_OF_MONTH_DAY_ALPHA = 0.36f
private const val OUT_OF_MONTH_BAR_ALPHA = 0.45f
private const val COMPLETED_BAR_ALPHA = 0.56f
private const val WEEKEND_BG_ALPHA_LIGHT = 0.58f
private const val WEEKEND_BG_ALPHA_DARK = 0.34f
private const val SELECTED_BG_ALPHA_LIGHT = 0.34f
private const val SELECTED_BG_ALPHA_DARK = 0.22f
private const val PILL_BG_ALPHA_LIGHT = 0.14f
private const val PILL_BG_ALPHA_DARK = 0.26f
private const val PILL_INK_BLEND_LIGHT = 0.42f
private const val PILL_INK_BLEND_DARK = 0.58f
private const val MAX_BARS_TALL_CELL = 3
private const val MAX_BARS_COMPACT_CELL = 2
private const val MAX_BARS_MIN_CELL = 1

private val GridHairlineWidth = 0.5.dp
private val SelectedBorderWidth = 1.5.dp
private val WeekNumberColumnWidth = 22.dp
private val DayBadgeSize = 18.dp
private val EventBarHeight = 13.dp
private val EventBarStripeWidth = 2.dp
private val EventBarCornerRadius = 3.dp
private val CellCornerRadius = 6.dp
private val TallCellThreshold = 62.dp
private val CompactCellThreshold = 48.dp
private val AgendaBarWidth = 3.dp
private val AgendaTimeColumnWidth = 54.dp
private val SwipeThresholdDp = 56.dp
private val MonthGridWeight = 0.60f
private val AgendaPaneWeight = 0.40f
private const val ACTION_DEBOUNCE_MS = 450L
private const val TASK_TOGGLE_DEBOUNCE_MS = 350L
private const val MAX_FORMATTER_CACHE_SIZE = 48

private val CellShape = RoundedCornerShape(CellCornerRadius)
private val EventBarShape = RoundedCornerShape(EventBarCornerRadius)
private val HeaderChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val MonthFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

private fun cachedMonthFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    MonthFormatterCache[key]?.let { return it }
    if (MonthFormatterCache.size >= MAX_FORMATTER_CACHE_SIZE) {
        MonthFormatterCache.clear()
    }
    return MonthFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

@Composable
fun MonthViewScreen(
    uiState: CalendarUiState,
    onSelectDate: (LocalDate) -> Unit,
    onNavigateMonth: (Int) -> Unit,
    onOpenDatePicker: () -> Unit,
    onOpenYearHeatmap: () -> Unit,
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
    val today = remember(displayZone) { LocalDate.now(displayZone) }
    val haptics = rememberPharosHaptics()
    var lastAddEventMs by remember { mutableLongStateOf(0L) }
    var lastToggledTaskId by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var lastToggledTaskMs by remember { mutableLongStateOf(0L) }

    val displayedMonth = uiState.displayedMonth
    val selectedDate = uiState.selectedDate
    val preferences = uiState.preferences

    val selectedDayOccurrences = remember(uiState.occurrencesByDate, selectedDate) {
        sortOccurrencesForDisplay(uiState.occurrencesByDate[selectedDate].orEmpty())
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

        WeekdayHeaderRow(
            startOnMonday = preferences.startOnMonday,
            showWeekNumbers = preferences.showWeekNumbers,
            highlightWeekends = preferences.highlightWeekends,
            locale = locale
        )

        HorizontalDivider(
            thickness = GridHairlineWidth,
            color = PharosTheme.colors.hairline
        )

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
                .weight(MonthGridWeight)
        )

        HorizontalDivider(
            thickness = 1.dp,
            color = PharosTheme.colors.hairline
        )

        InlineDayAgendaPane(
            selectedDate = selectedDate,
            today = today,
            occurrences = selectedDayOccurrences,
            isLoading = uiState.isLoading,
            is24Hour = is24Hour,
            displayZone = displayZone,
            locale = locale,
            onEventClick = onEventClick,
            onToggleTask = { event ->
                val now = SystemClock.elapsedRealtime()
                if (event.id == lastToggledTaskId && now - lastToggledTaskMs < TASK_TOGGLE_DEBOUNCE_MS) {
                    return@InlineDayAgendaPane
                }
                lastToggledTaskId = event.id
                lastToggledTaskMs = now
                haptics.tick()
                onToggleTask(event)
            },
            onAddEvent = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastAddEventMs < ACTION_DEBOUNCE_MS) return@InlineDayAgendaPane
                lastAddEventMs = now
                onAddEventForDate(selectedDate)
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(AgendaPaneWeight)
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
    val monthTitle = remember(displayedMonth, locale) {
        formatMonthYearTitle(displayedMonth, locale)
    }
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
                imageVector = Icons.Rounded.ChevronLeft,
                contentDescription = stringResource(R.string.calendar_month_prev),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .clip(HeaderChipShape)
                .clickable(role = Role.Button, onClick = onOpenDatePicker)
                .semantics {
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
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = stringResource(R.string.calendar_month_next),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun WeekdayHeaderRow(
    startOnMonday: Boolean,
    showWeekNumbers: Boolean,
    highlightWeekends: Boolean,
    locale: Locale
) {
    val weekdays = remember(startOnMonday) { orderedWeekdays(startOnMonday) }
    val weekendTint = if (PharosTheme.colors.isDark) {
        PharosTheme.colors.surfaceSubtle.copy(alpha = WEEKEND_BG_ALPHA_DARK)
    } else {
        PharosTheme.colors.surfaceSubtle.copy(alpha = WEEKEND_BG_ALPHA_LIGHT)
    }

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
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.width(WeekNumberColumnWidth)
            )
        }

        weekdays.forEach { dayOfWeek ->
            val isWeekend = isWeekendDay(dayOfWeek)
            val label = remember(dayOfWeek, locale) { formatShortWeekday(dayOfWeek, locale) }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (highlightWeekends && isWeekend) {
                            Modifier.background(weekendTint)
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isWeekend && highlightWeekends) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Medium
                        }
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
    val swipeThresholdPx = remember(density) { with(density) { SwipeThresholdDp.toPx() } }
    val currentNavigateMonth by rememberUpdatedState(onNavigateMonth)

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(swipeThresholdPx) {
                var accumulatedDragX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { accumulatedDragX = 0f },
                    onDragCancel = { accumulatedDragX = 0f },
                    onDragEnd = {
                        if (abs(accumulatedDragX) >= swipeThresholdPx) {
                            val delta = if (accumulatedDragX < 0f) 1 else -1
                            currentNavigateMonth(delta)
                        }
                        accumulatedDragX = 0f
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        accumulatedDragX += dragAmount
                    }
                )
            }
    ) {
        AnimatedContent(
            targetState = displayedMonth,
            transitionSpec = {
                val direction = if (targetState.isAfter(initialState)) 1 else -1
                val enter = slideInHorizontally(tween(MONTH_TRANSITION_MS)) { width ->
                    direction * (width / 5)
                } + fadeIn(tween(MONTH_TRANSITION_MS))
                val exit = slideOutHorizontally(tween(MONTH_TRANSITION_MS)) { width ->
                    -direction * (width / 5)
                } + fadeOut(tween(MONTH_TRANSITION_MS / 2))
                (enter togetherWith exit).using(SizeTransform(clip = true))
            },
            label = "month_grid_transition"
        ) { targetMonth ->
            val weeks = remember(targetMonth, startOnMonday) {
                buildMonthWeeks(targetMonth, startOnMonday)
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
    val dateA11yFormatter = remember(locale) {
        cachedMonthFormatter("d MMMM", locale)
    }
    val weekNumbers = remember(weeks) { weeks.map(::isoWeekNumberForRow) }
    val sortedEventsByDate = remember(weeks, occurrencesByDate) {
        buildMap(capacity = weeks.size * DAYS_PER_WEEK) {
            weeks.forEach { weekDates ->
                weekDates.forEach { date ->
                    put(date, sortOccurrencesForDisplay(occurrencesByDate[date].orEmpty()))
                }
            }
        }
    }

    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val approxRowHeight = maxHeight / rowCount
        val maxBars = resolveMaxBars(approxRowHeight / fontScale)
        val hairline = PharosTheme.colors.hairline
        val verticalHairline = remember(hairline) { hairline.copy(alpha = 0.45f) }

        Column(modifier = Modifier.fillMaxSize()) {
            weeks.forEachIndexed { rowIndex, weekDates ->
                val isoWeekNumber = weekNumbers[rowIndex]

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    if (showWeekNumbers) {
                        Box(
                            modifier = Modifier
                                .width(WeekNumberColumnWidth)
                                .fillMaxHeight()
                                .padding(top = 5.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = isoWeekNumber.toString(),
                                style = PharosTextStyles.tabularNumberCaption.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(GridHairlineWidth)
                                .fillMaxHeight()
                                .background(verticalHairline)
                        )
                    }

                    weekDates.forEachIndexed { colIndex, date ->
                        val dayEvents = sortedEventsByDate[date].orEmpty()
                        val isCurrentMonth = date.year == displayedMonth.year &&
                            date.month == displayedMonth.month
                        val isSelected = date == selectedDate
                        val isToday = date == today
                        val isWeekend = isWeekendDay(date.dayOfWeek)

                        MonthDayCell(
                            date = date,
                            occurrences = dayEvents,
                            maxBars = maxBars,
                            isCurrentMonth = isCurrentMonth,
                            isSelected = isSelected,
                            isToday = isToday,
                            highlightWeekend = highlightWeekends && isWeekend,
                            dateA11yFormatter = dateA11yFormatter,
                            onClick = { onSelectDate(date) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )

                        if (colIndex < weekDates.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .width(GridHairlineWidth)
                                    .fillMaxHeight()
                                    .background(verticalHairline)
                            )
                        }
                    }
                }

                if (rowIndex < weeks.lastIndex) {
                    HorizontalDivider(
                        thickness = GridHairlineWidth,
                        color = hairline
                    )
                }
            }
        }
    }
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
            alpha = if (isDark) SELECTED_BG_ALPHA_DARK else SELECTED_BG_ALPHA_LIGHT
        )
        highlightWeekend -> PharosTheme.colors.surfaceSubtle.copy(
            alpha = if (isDark) WEEKEND_BG_ALPHA_DARK else WEEKEND_BG_ALPHA_LIGHT
        )
        else -> Color.Transparent
    }

    val formattedDate = remember(date, dateA11yFormatter) { date.format(dateA11yFormatter) }
    val cellA11y = if (occurrences.isEmpty()) {
        formattedDate
    } else {
        stringResource(
            R.string.calendar_month_day_a11y_events,
            formattedDate,
            occurrences.size
        )
    }

    val hasOverflow = occurrences.size > maxBars
    val visibleCount = if (hasOverflow) (maxBars - 1).coerceAtLeast(1) else occurrences.size
    val overflowCount = (occurrences.size - visibleCount).coerceAtLeast(0)
    val untitledLabel = stringResource(R.string.calendar_untitled_event)

    Column(
        modifier = modifier
            .background(backgroundColor)
            .then(
                if (isSelected) {
                    Modifier
                        .border(
                            width = SelectedBorderWidth,
                            color = MaterialTheme.colorScheme.primary,
                            shape = CellShape
                        )
                        .clip(CellShape)
                } else {
                    Modifier
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                selected = isSelected
                contentDescription = cellA11y
            }
            .padding(horizontal = 2.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = DayBadgeSize, minHeight = DayBadgeSize)
                .then(
                    if (isToday) {
                        Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 13.sp,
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
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = OUT_OF_MONTH_DAY_ALPHA)
                },
                maxLines = 1,
                softWrap = false
            )
        }

        if (visibleCount > 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isCurrentMonth) 1f else OUT_OF_MONTH_BAR_ALPHA),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                for (index in 0 until visibleCount) {
                    val occ = occurrences[index]
                    EventTitleBar(
                        event = occ.event,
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
                    fontSize = 8.5.sp,
                    lineHeight = 9.5.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = if (isCurrentMonth) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = OUT_OF_MONTH_BAR_ALPHA)
                },
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
            )
        }
    }
}

@Composable
private fun EventTitleBar(
    event: CalendarEvent,
    fallbackTitle: String,
    isDark: Boolean
) {
    val fallbackColor = MaterialTheme.colorScheme.primary
    val baseColor = remember(event.colorArgb, fallbackColor) {
        resolveEventColor(event.colorArgb, fallbackColor)
    }
    val pillBackground = remember(baseColor, isDark) {
        baseColor.copy(alpha = if (isDark) PILL_BG_ALPHA_DARK else PILL_BG_ALPHA_LIGHT)
    }
    val textColor = remember(baseColor, isDark) {
        if (isDark) {
            lerp(baseColor, Color.White, PILL_INK_BLEND_DARK)
        } else {
            lerp(baseColor, Color(0xFF0F1419), PILL_INK_BLEND_LIGHT)
        }
    }
    val displayTitle = remember(event.title, fallbackTitle) {
        event.title.trim().ifEmpty { fallbackTitle }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = EventBarHeight)
            .height(IntrinsicSize.Min)
            .alpha(if (event.isCompleted) COMPLETED_BAR_ALPHA else 1f)
            .clip(EventBarShape)
            .background(pillBackground),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(EventBarStripeWidth)
                .fillMaxHeight()
                .background(baseColor)
        )
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Medium,
                textDecoration = if (event.isCompleted) TextDecoration.LineThrough else TextDecoration.None
            ),
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 2.5.dp)
        )
    }
}

@Composable
private fun InlineDayAgendaPane(
    selectedDate: LocalDate,
    today: LocalDate,
    occurrences: List<ExpandedOccurrence>,
    isLoading: Boolean,
    is24Hour: Boolean,
    displayZone: ZoneId,
    locale: Locale,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onToggleTask: (CalendarEvent) -> Unit,
    onAddEvent: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateHeaderText = remember(selectedDate, locale) {
        formatAgendaDateHeader(selectedDate, locale)
    }
    val isToday = selectedDate == today

    Column(
        modifier = modifier.background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .padding(start = PharosSpacing.md, end = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = dateHeaderText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .semantics { heading() }
                )
                if (isToday) {
                    Box(
                        modifier = Modifier
                            .clip(PillShape)
                            .background(PharosTheme.colors.accentSoft)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.calendar_today),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            TextButton(
                onClick = onAddEvent,
                contentPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = 6.dp),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.calendar_month_add_event),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = PharosTheme.colors.accentInk,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)

        if (occurrences.isEmpty() && isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else if (occurrences.isEmpty()) {
            AgendaEmptyState(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = PharosSpacing.lg)
            ) {
                itemsIndexed(
                    items = occurrences,
                    key = { _, occ -> occ.instanceKey },
                    contentType = { _, _ -> "agenda_occurrence" }
                ) { index, occ ->
                    AgendaOccurrenceRow(
                        occurrence = occ,
                        is24Hour = is24Hour,
                        displayZone = displayZone,
                        locale = locale,
                        onClick = { onEventClick(occ) },
                        onToggleTask = { onToggleTask(occ.event) }
                    )
                    if (index < occurrences.lastIndex) {
                        PharosInsetDivider(
                            startIndent = PharosSpacing.md + AgendaTimeColumnWidth + PharosSpacing.sm,
                            endIndent = PharosSpacing.md
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaOccurrenceRow(
    occurrence: ExpandedOccurrence,
    is24Hour: Boolean,
    displayZone: ZoneId,
    locale: Locale,
    onClick: () -> Unit,
    onToggleTask: () -> Unit
) {
    val event = occurrence.event
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentColor = remember(event.colorArgb, fallbackColor) {
        resolveEventColor(event.colorArgb, fallbackColor)
    }
    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val allDayLabel = stringResource(R.string.calendar_all_day)
    val timeRange = remember(occurrence, is24Hour, displayZone, locale, allDayLabel) {
        if (occurrence.isAllDay) {
            allDayLabel to null
        } else {
            formatOccurrenceTimeRange(
                startEpochMillis = occurrence.startEpochMillis,
                endEpochMillis = occurrence.endEpochMillis,
                is24Hour = is24Hour,
                displayZone = displayZone,
                locale = locale
            )
        }
    }
    val startTimeLabel = timeRange.first
    val endTimeLabel = timeRange.second
    val titleText = remember(event.title, untitledLabel) {
        event.title.trim().ifEmpty { untitledLabel }
    }
    val trimmedLocation = remember(event.location) { event.location.trim() }
    val hasLocation = trimmedLocation.isNotEmpty()
    val hasRecurrence = !event.rrule.isNullOrBlank()
    val contentAlpha = if (event.isCompleted) COMPLETED_BAR_ALPHA else 1f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .height(IntrinsicSize.Min)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.width(AgendaTimeColumnWidth),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center
        ) {
            if (occurrence.isAllDay) {
                Text(
                    text = allDayLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = accentColor,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = startTimeLabel,
                    style = PharosTextStyles.tabularNumberBody.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                    maxLines = 1,
                    softWrap = false
                )
                if (endTimeLabel != null) {
                    Text(
                        text = endTimeLabel,
                        style = PharosTextStyles.tabularNumberCaption.copy(
                            fontSize = 11.sp,
                            lineHeight = 14.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Box(
            modifier = Modifier
                .width(AgendaBarWidth)
                .fillMaxHeight()
                .padding(vertical = 2.dp)
                .clip(PillShape)
                .background(accentColor.copy(alpha = contentAlpha))
        )

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier
                .weight(1f)
                .alpha(contentAlpha),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (event.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            if (hasLocation || hasRecurrence) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (hasLocation) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = trimmedLocation,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    if (hasRecurrence) {
                        Icon(
                            imageVector = Icons.Rounded.Repeat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }

        if (event.isTask) {
            val toggleDescription = stringResource(
                if (event.isCompleted) R.string.calendar_task_mark_undone else R.string.calendar_task_mark_done
            )
            IconButton(
                onClick = onToggleTask,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = if (event.isCompleted) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.RadioButtonUnchecked
                    },
                    contentDescription = toggleDescription,
                    tint = if (event.isCompleted) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun AgendaEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(start = PharosSpacing.xl, end = PharosSpacing.xl, top = PharosSpacing.sm, bottom = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.EventAvailable,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.height(PharosSpacing.xs))
        Text(
            text = stringResource(R.string.calendar_month_no_events),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.calendar_month_no_events_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

private fun resolveMaxBars(rowHeight: Dp): Int = when {
    rowHeight >= TallCellThreshold -> MAX_BARS_TALL_CELL
    rowHeight >= CompactCellThreshold -> MAX_BARS_COMPACT_CELL
    else -> MAX_BARS_MIN_CELL
}

private fun orderedWeekdays(startOnMonday: Boolean): List<DayOfWeek> = if (startOnMonday) {
    listOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
        DayOfWeek.SATURDAY,
        DayOfWeek.SUNDAY
    )
} else {
    listOf(
        DayOfWeek.SUNDAY,
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
        DayOfWeek.SATURDAY
    )
}

private fun isWeekendDay(dayOfWeek: DayOfWeek): Boolean =
    dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY

private fun buildMonthWeeks(month: YearMonth, startOnMonday: Boolean): List<List<LocalDate>> {
    val firstOfMonth = month.atDay(1)
    val leadingDays = if (startOnMonday) {
        firstOfMonth.dayOfWeek.value - 1
    } else {
        firstOfMonth.dayOfWeek.value % DAYS_PER_WEEK
    }
    val totalDays = leadingDays + month.lengthOfMonth()
    val weekCount = (totalDays + DAYS_PER_WEEK - 1) / DAYS_PER_WEEK
    val gridStart = firstOfMonth.minusDays(leadingDays.toLong())

    return List(weekCount) { weekIdx ->
        List(DAYS_PER_WEEK) { dayIdx ->
            gridStart.plusDays((weekIdx * DAYS_PER_WEEK + dayIdx).toLong())
        }
    }
}

private fun isoWeekNumberForRow(weekDates: List<LocalDate>): Int {
    val anchor = weekDates.firstOrNull { it.dayOfWeek == DayOfWeek.THURSDAY } ?: weekDates.last()
    return anchor.get(WeekFields.ISO.weekOfWeekBasedYear())
}

private fun sortOccurrencesForDisplay(items: List<ExpandedOccurrence>): List<ExpandedOccurrence> {
    if (items.size <= 1) return items
    return items.sortedWith(
        compareBy<ExpandedOccurrence>(
            { !it.isAllDay },
            { it.event.isCompleted },
            { it.startEpochMillis }
        ).thenBy(String.CASE_INSENSITIVE_ORDER) { it.event.title }
    )
}

private fun formatMonthYearTitle(month: YearMonth, locale: Locale): String {
    val formatter = cachedMonthFormatter("LLLL yyyy", locale)
    val raw = month.format(formatter)
    return raw.replaceFirstChar { ch -> ch.titlecase(locale) }
}

private fun formatShortWeekday(dayOfWeek: DayOfWeek, locale: Locale): String {
    val raw = dayOfWeek.getDisplayName(TextStyle.SHORT, locale).trimEnd('.')
    return raw.replaceFirstChar { ch -> ch.titlecase(locale) }
}

private fun formatAgendaDateHeader(date: LocalDate, locale: Locale): String {
    val formatter = cachedMonthFormatter("EEE, d MMMM", locale)
    val raw = date.format(formatter)
    return raw.replaceFirstChar { ch -> ch.titlecase(locale) }
}

private fun formatOccurrenceTimeRange(
    startEpochMillis: Long,
    endEpochMillis: Long,
    is24Hour: Boolean,
    displayZone: ZoneId,
    locale: Locale
): Pair<String, String?> {
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    val formatter = cachedMonthFormatter(pattern, locale)
    val startStr = Instant.ofEpochMilli(startEpochMillis).atZone(displayZone).format(formatter)
    val endStr = if (endEpochMillis > startEpochMillis) {
        Instant.ofEpochMilli(endEpochMillis).atZone(displayZone).format(formatter)
    } else {
        null
    }
    return startStr to endStr
}

private fun resolveEventColor(colorArgb: Int, fallback: Color): Color {
    val alpha = (colorArgb ushr 24) and 0xFF
    return if (alpha == 0) fallback else Color(colorArgb)
}
