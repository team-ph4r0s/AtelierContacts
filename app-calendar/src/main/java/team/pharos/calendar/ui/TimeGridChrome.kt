package team.pharos.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import team.pharos.calendar.R
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.TimeGridLayoutEngine
import team.pharos.calendar.core.TimeGridMode
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val TIME_GRID_MAX_FORMATTER_CACHE_SIZE = 48

private val TimeGridModeChipItems = listOf(
    TimeGridMode.DAY to R.string.timegrid_mode_day,
    TimeGridMode.THREE_DAY to R.string.timegrid_mode_three_day,
    TimeGridMode.WORK_WEEK to R.string.timegrid_mode_work_week,
    TimeGridMode.FULL_WEEK to R.string.timegrid_mode_full_week
)

private val TimeGridFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

internal fun timeGridCachedFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    TimeGridFormatterCache[key]?.let { return it }
    if (TimeGridFormatterCache.size >= TIME_GRID_MAX_FORMATTER_CACHE_SIZE) {
        TimeGridFormatterCache.clear()
    }
    return TimeGridFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

@Composable
internal fun TimeGridHeaderBar(
    visibleDates: List<LocalDate>,
    isTodayVisible: Boolean,
    locale: Locale,
    onPrevWindow: () -> Unit,
    onNextWindow: () -> Unit,
    onJumpToday: () -> Unit
) {
    val rangeTitle = remember(visibleDates, locale) {
        timeGridFormatDateRangeHeader(visibleDates, locale)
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
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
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
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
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
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.timegrid_next_period),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun TimeGridModeStrip(
    selectedMode: TimeGridMode,
    onSelectMode: (TimeGridMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .selectableGroup()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TimeGridModeChipItems.forEach { (mode, labelRes) ->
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
                    .defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                    .clip(TimeGridPillShape)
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
                        .heightIn(min = TimeGridModeChipVisualHeight)
                        .clip(TimeGridPillShape)
                        .background(bgColor)
                        .border(
                            width = if (isSelected) 1.dp else TimeGridHairlineWidth,
                            color = borderColor,
                            shape = TimeGridPillShape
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
internal fun TimeGridDayHeaderRow(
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
            val anchor = visibleDates.firstOrNull { it.dayOfWeek == DayOfWeek.THURSDAY }
                ?: visibleDates.first()
            anchor.get(WeekFields.ISO.weekOfWeekBasedYear()).toString()
        } else {
            null
        }
    }
    val weekPrefix = stringResource(R.string.calendar_week_number_short)
    val a11yDateFormatter = remember(locale) {
        timeGridCachedFormatter("EEEE, d MMMM", locale)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.width(TimeGridGutterWidth),
            contentAlignment = Alignment.Center
        ) {
            if (weekLabel != null) {
                Text(
                    text = "$weekPrefix$weekLabel",
                    style = PharosTextStyles.tabularNumberCaption.copy(
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        visibleDates.forEach { date ->
            val isToday = date == today
            val isSelected = date == selectedDate
            val isWeekend = timeGridIsWeekendDay(date.dayOfWeek)
            val shortWeekday = remember(date.dayOfWeek, locale) {
                timeGridFormatShortWeekday(date.dayOfWeek, locale)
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
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .clip(TimeGridDayChipShape)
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
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = weekdayColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = TimeGridDayNumberCircleSize,
                            minHeight = TimeGridDayNumberCircleSize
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
                            fontWeight = if (isToday || isSelected) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Medium
                            }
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
internal fun TimeGridAllDayStrip(
    partitions: List<TimeGridDayPartition>,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onOverflowClick: (LocalDate, List<ExpandedOccurrence>) -> Unit
) {
    val isDark = PharosTheme.colors.isDark
    val fallbackColor = MaterialTheme.colorScheme.primary
    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val activeChipTextStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            textDecoration = TextDecoration.None
        )
    }
    val completedChipTextStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            textDecoration = TextDecoration.LineThrough
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(TimeGridGutterWidth)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .padding(end = 6.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            Text(
                text = stringResource(R.string.calendar_all_day),
                style = baseLabelSmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 14.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        partitions.forEach { partition ->
            val items = partition.allDay
            val visibleItems = items.take(TIME_GRID_MAX_ALL_DAY_ROWS)
            val overflowCount = items.size - visibleItems.size

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 1.5.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                visibleItems.forEach { occurrence ->
                    key(occurrence.instanceKey) {
                        val event = occurrence.event
                        val accent = remember(event.colorArgb, fallbackColor) {
                            timeGridResolveEventColor(event.colorArgb, fallbackColor)
                        }
                        val bg = remember(accent, isDark) {
                            accent.copy(
                                alpha = if (isDark) {
                                    TIME_GRID_BLOCK_BG_ALPHA_DARK
                                } else {
                                    TIME_GRID_BLOCK_BG_ALPHA_LIGHT
                                }
                            )
                        }
                        val ink = remember(accent, isDark) {
                            timeGridEventInkColor(accent, isDark)
                        }
                        val title = remember(event.title, untitledLabel) {
                            event.title.trim().ifEmpty { untitledLabel }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                                .clip(TimeGridAllDayChipShape)
                                .clickable(
                                    role = Role.Button,
                                    onClick = { onEventClick(occurrence) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = TimeGridAllDayChipVisualHeight)
                                    .height(IntrinsicSize.Min)
                                    .clip(TimeGridAllDayChipShape)
                                    .background(bg)
                                    .alpha(
                                        if (event.isCompleted) TIME_GRID_COMPLETED_BLOCK_ALPHA else 1f
                                    ),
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
                                    style = if (event.isCompleted) {
                                        completedChipTextStyle
                                    } else {
                                        activeChipTextStyle
                                    },
                                    color = ink,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(
                                            start = 3.dp,
                                            end = 3.dp,
                                            top = 2.dp,
                                            bottom = 2.dp
                                        )
                                )
                            }
                        }
                    }
                }

                if (overflowCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            .clip(TimeGridAllDayChipShape)
                            .clickable(
                                role = Role.Button,
                                onClick = { onOverflowClick(partition.date, items) }
                            ),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = stringResource(R.string.calendar_month_more_events, overflowCount),
                            style = PharosTextStyles.tabularNumberCaption.copy(
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeGridAllDayOverflowSheet(
    selection: TimeGridAllDayOverflowSelection,
    locale: Locale,
    onDismiss: () -> Unit,
    onEventClick: (ExpandedOccurrence) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateLabel = remember(selection.date, locale) {
        val formatter = timeGridCachedFormatter("EEE, d MMMM", locale)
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
                key(occurrence.instanceKey) {
                    val event = occurrence.event
                    val accent = remember(event.colorArgb, fallbackColor) {
                        timeGridResolveEventColor(event.colorArgb, fallbackColor)
                    }
                    val title = remember(event.title, untitledLabel) {
                        event.title.trim().ifEmpty { untitledLabel }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            .clip(TimeGridControlShape)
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
                                .clip(TimeGridPillShape)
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
}

internal fun timeGridFormatShortWeekday(dayOfWeek: DayOfWeek, locale: Locale): String {
    val raw = dayOfWeek.getDisplayName(TextStyle.SHORT, locale).trimEnd('.')
    return raw.replaceFirstChar { ch -> ch.titlecase(locale) }
}

internal fun timeGridFormatDateRangeHeader(dates: List<LocalDate>, locale: Locale): String {
    if (dates.isEmpty()) return ""
    val first = dates.first()
    val last = dates.last()
    return when {
        first == last -> {
            val formatter = timeGridCachedFormatter("d MMMM yyyy", locale)
            first.format(formatter)
        }
        first.year == last.year && first.month == last.month -> {
            val monthYear = first.format(timeGridCachedFormatter("MMMM yyyy", locale))
            "${first.dayOfMonth}–${last.dayOfMonth} $monthYear"
        }
        first.year == last.year -> {
            val dayMonth = timeGridCachedFormatter("d MMM", locale)
            "${first.format(dayMonth)} – ${last.format(dayMonth)} ${last.year}"
        }
        else -> {
            val dayMonthYear = timeGridCachedFormatter("d MMM yyyy", locale)
            "${first.format(dayMonthYear)} – ${last.format(dayMonthYear)}"
        }
    }
}

internal fun timeGridFormatMinuteRange(
    startMinute: Int,
    endMinute: Int,
    is24Hour: Boolean,
    locale: Locale
): String {
    val startStr = timeGridFormatMinuteOfDay(startMinute, is24Hour, locale)
    val endStr = timeGridFormatMinuteOfDay(endMinute, is24Hour, locale)
    return "$startStr–$endStr"
}

internal fun timeGridFormatMinuteOfDay(
    minuteOfDay: Int,
    is24Hour: Boolean,
    locale: Locale
): String {
    val clamped = minuteOfDay.coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY)
    val hour = (clamped / 60) % 24
    val minute = clamped % 60
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    val formatter = timeGridCachedFormatter(pattern, locale)
    return LocalTime.of(hour, minute).format(formatter)
}
