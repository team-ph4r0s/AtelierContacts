package team.pharos.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

internal const val MONTH_DAYS_PER_WEEK = 7
internal const val MONTH_COMPLETED_BAR_ALPHA = 0.56f
private const val MONTH_MAX_BARS_TALL_CELL = 3
private const val MONTH_MAX_BARS_COMPACT_CELL = 2
private const val MONTH_MAX_BARS_MIN_CELL = 1
private const val MONTH_TALL_CELL_THRESHOLD_DP = 62f
private const val MONTH_COMPACT_CELL_THRESHOLD_DP = 48f
private const val MONTH_MAX_FORMATTER_CACHE_SIZE = 48

private val MonthAgendaBarWidth = 3.dp
private val MonthAgendaTimeColumnWidth = 60.dp
private val MonthAgendaFabBottomClearance = 88.dp

private val MonthAgendaPillShape by lazy { RoundedCornerShape(PharosCornerRadius.pill) }
private val MonthAgendaActionShape by lazy { RoundedCornerShape(PharosCornerRadius.control) }
private val MonthFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

internal fun monthCachedFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    MonthFormatterCache[key]?.let { return it }
    if (MonthFormatterCache.size >= MONTH_MAX_FORMATTER_CACHE_SIZE) {
        MonthFormatterCache.clear()
    }
    return MonthFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

internal fun shouldShowInlineDayAddHint(
    hasInlineCreateButton: Boolean,
    hasFloatingCreateButton: Boolean
): Boolean = !hasInlineCreateButton && !hasFloatingCreateButton

internal fun shouldShowInlineDayHeaderAddAction(
    hasEvents: Boolean,
    hasFloatingCreateButton: Boolean
): Boolean = hasEvents && !hasFloatingCreateButton

internal fun resolveMonthCellMaxBars(availableRowHeightDp: Float): Int = when {
    availableRowHeightDp >= MONTH_TALL_CELL_THRESHOLD_DP -> MONTH_MAX_BARS_TALL_CELL
    availableRowHeightDp >= MONTH_COMPACT_CELL_THRESHOLD_DP -> MONTH_MAX_BARS_COMPACT_CELL
    else -> MONTH_MAX_BARS_MIN_CELL
}

internal fun orderedMonthWeekdays(startOnMonday: Boolean): List<DayOfWeek> = if (startOnMonday) {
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

internal fun isMonthWeekendDay(dayOfWeek: DayOfWeek): Boolean =
    dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY

internal fun buildMonthGridWeeks(month: YearMonth, startOnMonday: Boolean): List<List<LocalDate>> {
    val firstOfMonth = month.atDay(1)
    val leadingDays = if (startOnMonday) {
        firstOfMonth.dayOfWeek.value - 1
    } else {
        firstOfMonth.dayOfWeek.value % MONTH_DAYS_PER_WEEK
    }
    val totalDays = leadingDays + month.lengthOfMonth()
    val weekCount = (totalDays + MONTH_DAYS_PER_WEEK - 1) / MONTH_DAYS_PER_WEEK
    val gridStart = firstOfMonth.minusDays(leadingDays.toLong())

    return List(weekCount) { weekIdx ->
        List(MONTH_DAYS_PER_WEEK) { dayIdx ->
            gridStart.plusDays((weekIdx * MONTH_DAYS_PER_WEEK + dayIdx).toLong())
        }
    }
}

internal fun isoWeekNumberForMonthRow(weekDates: List<LocalDate>): Int {
    val anchor = weekDates.firstOrNull { it.dayOfWeek == DayOfWeek.THURSDAY } ?: weekDates.last()
    return anchor.get(WeekFields.ISO.weekOfWeekBasedYear())
}

internal fun sortMonthOccurrencesForDisplay(items: List<ExpandedOccurrence>): List<ExpandedOccurrence> {
    if (items.size <= 1) return items
    return items.sortedWith(
        compareBy<ExpandedOccurrence>(
            { !it.isAllDay },
            { it.event.isCompleted },
            { it.startEpochMillis }
        ).thenBy(String.CASE_INSENSITIVE_ORDER) { it.event.title }
    )
}

internal fun formatMonthYearTitle(month: YearMonth, locale: Locale): String {
    val formatter = monthCachedFormatter("LLLL yyyy", locale)
    return month.format(formatter).replaceFirstChar { ch -> ch.titlecase(locale) }
}

internal fun formatMonthShortWeekday(dayOfWeek: DayOfWeek, locale: Locale): String {
    val raw = dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.')
    return raw.replaceFirstChar { ch -> ch.titlecase(locale) }
}

internal fun formatMonthAgendaDateHeader(date: LocalDate, locale: Locale): String {
    val formatter = monthCachedFormatter("EEE, d MMMM", locale)
    return date.format(formatter).replaceFirstChar { ch -> ch.titlecase(locale) }
}

internal fun formatMonthOccurrenceTimeRange(
    startEpochMillis: Long,
    endEpochMillis: Long,
    is24Hour: Boolean,
    displayZone: ZoneId,
    locale: Locale
): Pair<String, String?> {
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    val formatter = monthCachedFormatter(pattern, locale)
    val startStr = Instant.ofEpochMilli(startEpochMillis).atZone(displayZone).format(formatter)
    val endStr = if (endEpochMillis > startEpochMillis) {
        Instant.ofEpochMilli(endEpochMillis).atZone(displayZone).format(formatter)
    } else {
        null
    }
    return startStr to endStr
}

internal fun resolveMonthEventColor(colorArgb: Int, fallback: Color): Color {
    val alpha = (colorArgb ushr 24) and 0xFF
    return if (alpha == 0) fallback else Color(colorArgb)
}

@Composable
internal fun MonthDayAgendaPane(
    selectedDate: LocalDate,
    today: LocalDate,
    occurrences: List<ExpandedOccurrence>,
    isLoading: Boolean,
    is24Hour: Boolean,
    displayZone: ZoneId,
    locale: Locale,
    hasFloatingCreateButton: Boolean,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onToggleTask: (CalendarEvent) -> Unit,
    onAddEvent: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateHeaderText = remember(selectedDate, locale) {
        formatMonthAgendaDateHeader(selectedDate, locale)
    }
    val isToday = selectedDate == today
    val showHeaderAddAction = shouldShowInlineDayHeaderAddAction(
        hasEvents = occurrences.isNotEmpty(),
        hasFloatingCreateButton = hasFloatingCreateButton
    )

    Column(
        modifier = modifier.background(MaterialTheme.colorScheme.background)
    ) {
        MonthDayAgendaHeader(
            dateHeaderText = dateHeaderText,
            isToday = isToday,
            showAddAction = showHeaderAddAction,
            onAddEvent = onAddEvent
        )

        PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)

        when {
            occurrences.isEmpty() && isLoading -> {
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
            }

            occurrences.isEmpty() -> {
                MonthDayAgendaEmptyState(
                    onAddEvent = onAddEvent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        bottom = if (hasFloatingCreateButton) {
                            MonthAgendaFabBottomClearance
                        } else {
                            PharosSpacing.lg
                        }
                    )
                ) {
                    itemsIndexed(
                        items = occurrences,
                        key = { _, occ -> occ.instanceKey },
                        contentType = { _, occ ->
                            if (occ.event.isTask) "month_agenda_task" else "month_agenda_event"
                        }
                    ) { index, occ ->
                        MonthDayOccurrenceRow(
                            occurrence = occ,
                            is24Hour = is24Hour,
                            displayZone = displayZone,
                            locale = locale,
                            onClick = { onEventClick(occ) },
                            onToggleTask = { onToggleTask(occ.event) }
                        )
                        if (index < occurrences.lastIndex) {
                            PharosInsetDivider(
                                startIndent = PharosSpacing.md + MonthAgendaTimeColumnWidth + PharosSpacing.sm,
                                endIndent = PharosSpacing.md
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthDayAgendaHeader(
    dateHeaderText: String,
    isToday: Boolean,
    showAddAction: Boolean,
    onAddEvent: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(
                start = PharosSpacing.md,
                end = if (showAddAction) PharosSpacing.xs else PharosSpacing.md,
                top = PharosSpacing.xxs,
                bottom = PharosSpacing.xxs
            ),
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
                        .clip(MonthAgendaPillShape)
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

        if (showAddAction) {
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
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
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
    }
}

@Composable
private fun MonthDayOccurrenceRow(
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
        resolveMonthEventColor(event.colorArgb, fallbackColor)
    }
    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val allDayLabel = stringResource(R.string.calendar_all_day)
    val timeRange = remember(occurrence, is24Hour, displayZone, locale, allDayLabel) {
        if (occurrence.isAllDay) {
            allDayLabel to null
        } else {
            formatMonthOccurrenceTimeRange(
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
    val contentAlpha = if (event.isCompleted) MONTH_COMPLETED_BAR_ALPHA else 1f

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
            modifier = Modifier.width(MonthAgendaTimeColumnWidth),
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
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (endTimeLabel != null) {
                    Text(
                        text = endTimeLabel,
                        style = PharosTextStyles.tabularNumberCaption.copy(
                            fontSize = 12.sp,
                            lineHeight = 15.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                        textAlign = TextAlign.End,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Box(
            modifier = Modifier
                .width(MonthAgendaBarWidth)
                .fillMaxHeight()
                .padding(vertical = 2.dp)
                .clip(MonthAgendaPillShape)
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
                maxLines = 2,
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
private fun MonthDayAgendaEmptyState(
    onAddEvent: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.xl, vertical = PharosSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.EventAvailable,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.height(PharosSpacing.xs))
        Text(
            text = stringResource(R.string.calendar_month_no_events),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(PharosSpacing.sm))
        Button(
            onClick = onAddEvent,
            shape = MonthAgendaActionShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = PharosTheme.colors.accentSoft,
                contentColor = PharosTheme.colors.accentInk
            ),
            contentPadding = PaddingValues(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.action_add_event),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
