package team.pharos.calendar.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosLoadingListSkeleton
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val CalendarBarWidth = 3.dp
private val TimeColumnWidth = 74.dp
private val EventDividerIndent = PharosSpacing.screenHorizontal + TimeColumnWidth + PharosSpacing.sm + CalendarBarWidth + PharosSpacing.sm
private val HairlineThickness = 0.5.dp
private val AddIconSize = 20.dp
private val LocationIconSize = 14.dp
private val RepeatIconSize = 13.dp
private val PillIconSize = 18.dp
private val TodayPillElevation = 4.dp
private val ListBottomPadding = 88.dp
private const val COMPLETED_BAR_ALPHA = 0.45f
private const val TODAY_PILL_BORDER_ALPHA = 0.22f
private const val DAY_HEADER_DIVIDER_ALPHA = 0.8f
private const val EVENT_TIME_PATTERN_24H = "HH:mm"
private const val EVENT_TIME_PATTERN_12H = "h:mm a"

private data class AgendaDaySection(
    val date: LocalDate,
    val occurrences: List<ExpandedOccurrence>,
    val isToday: Boolean
)

private data class AgendaLayoutModel(
    val sections: List<AgendaDaySection>,
    val todayHeaderIndex: Int,
    val hasUpcomingEvents: Boolean,
    val totalFilteredEvents: Int
)

private enum class TodayDirection {
    ABOVE,
    BELOW,
    VISIBLE
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AgendaScreen(
    uiState: CalendarUiState,
    onSearchQueryChange: (String) -> Unit,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onToggleTask: (CalendarEvent) -> Unit,
    onJumpToToday: () -> Unit,
    onAddEventForDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val use24HourFormat = remember(context) { DateFormat.is24HourFormat(context) }
    val displayZone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(displayZone) }
    val haptics = rememberPharosHaptics()
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val timeFormatter = remember(locale, use24HourFormat) {
        val pattern = if (use24HourFormat) EVENT_TIME_PATTERN_24H else EVENT_TIME_PATTERN_12H
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    val daySameYearFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)
    }
    val dayOtherYearFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale)
    }
    val shortSameYearFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("d MMMM", locale)
    }
    val shortOtherYearFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("d MMMM yyyy", locale)
    }

    val normalizedQuery = remember(uiState.searchQuery, locale) {
        uiState.searchQuery.trim().lowercase(locale)
    }
    val isSearching = normalizedQuery.isNotEmpty()

    val agendaModel = remember(uiState.occurrencesByDate, normalizedQuery, today, locale) {
        buildAgendaModel(
            occurrencesByDate = uiState.occurrencesByDate,
            normalizedQuery = normalizedQuery,
            today = today,
            locale = locale
        )
    }

    val todayDirection by remember(listState, agendaModel.todayHeaderIndex) {
        derivedStateOf {
            resolveTodayDirection(listState, agendaModel.todayHeaderIndex)
        }
    }

    val showJumpToTodayPill = !isSearching &&
        agendaModel.todayHeaderIndex >= 0 &&
        todayDirection != TodayDirection.VISIBLE

    var didInitialScrollToToday by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(uiState.isLoading, agendaModel.todayHeaderIndex, isSearching) {
        if (!didInitialScrollToToday && !uiState.isLoading && !isSearching && agendaModel.todayHeaderIndex >= 0) {
            listState.scrollToItem(agendaModel.todayHeaderIndex)
            didInitialScrollToToday = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosSearchBar(
            query = uiState.searchQuery,
            onQueryChange = onSearchQueryChange,
            placeholder = stringResource(R.string.agenda_search_placeholder),
            clearContentDescription = stringResource(R.string.agenda_clear_search),
            modifier = Modifier
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .padding(top = PharosSpacing.sm, bottom = PharosSpacing.xs)
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                uiState.isLoading && uiState.occurrencesByDate.isEmpty() -> {
                    PharosLoadingListSkeleton(
                        rowCount = 6,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                isSearching && agendaModel.totalFilteredEvents == 0 -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        PharosEmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = stringResource(R.string.agenda_search_empty_title),
                            description = stringResource(R.string.agenda_search_empty_description),
                            actionLabel = stringResource(R.string.agenda_clear_search),
                            onAction = {
                                haptics.tick()
                                onSearchQueryChange("")
                            }
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = ListBottomPadding)
                    ) {
                        agendaModel.sections.forEach { section ->
                            stickyHeader(key = "header_${section.date}") {
                                AgendaDayHeader(
                                    date = section.date,
                                    today = today,
                                    isToday = section.isToday,
                                    locale = locale,
                                    fullSameYearFormatter = daySameYearFormatter,
                                    fullOtherYearFormatter = dayOtherYearFormatter,
                                    shortSameYearFormatter = shortSameYearFormatter,
                                    shortOtherYearFormatter = shortOtherYearFormatter,
                                    onAddClick = {
                                        haptics.tick()
                                        onAddEventForDate(section.date)
                                    }
                                )
                            }

                            if (section.occurrences.isEmpty()) {
                                item(key = "empty_${section.date}") {
                                    if (!agendaModel.hasUpcomingEvents && !isSearching) {
                                        PharosEmptyState(
                                            icon = Icons.Rounded.CalendarToday,
                                            title = stringResource(R.string.agenda_empty_title),
                                            description = stringResource(R.string.agenda_empty_description),
                                            actionLabel = stringResource(R.string.agenda_add_event),
                                            onAction = {
                                                haptics.tick()
                                                onAddEventForDate(today)
                                            }
                                        )
                                    } else {
                                        EmptyTodayRow(
                                            onClick = {
                                                haptics.tick()
                                                onAddEventForDate(section.date)
                                            }
                                        )
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = section.occurrences,
                                    key = { _, occurrence ->
                                        "${section.date}_${occurrence.instanceKey}"
                                    }
                                ) { index, occurrence ->
                                    AgendaEventRow(
                                        occurrence = occurrence,
                                        displayZone = displayZone,
                                        timeFormatter = timeFormatter,
                                        onEventClick = {
                                            haptics.tick()
                                            onEventClick(occurrence)
                                        },
                                        onToggleTask = { event ->
                                            haptics.tick()
                                            onToggleTask(event)
                                        }
                                    )
                                    if (index < section.occurrences.lastIndex) {
                                        PharosInsetDivider(startIndent = EventDividerIndent)
                                    }
                                }
                            }

                            item(key = "divider_after_${section.date}") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(top = PharosSpacing.xxs),
                                    thickness = HairlineThickness,
                                    color = PharosTheme.colors.hairline.copy(alpha = DAY_HEADER_DIVIDER_ALPHA)
                                )
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showJumpToTodayPill,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = PharosSpacing.md)
            ) {
                JumpToTodayPill(
                    direction = todayDirection,
                    onClick = {
                        haptics.tick()
                        onJumpToToday()
                        val targetIndex = agendaModel.todayHeaderIndex
                        if (targetIndex >= 0) {
                            coroutineScope.launch {
                                listState.animateScrollToItem(targetIndex)
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AgendaDayHeader(
    date: LocalDate,
    today: LocalDate,
    isToday: Boolean,
    locale: Locale,
    fullSameYearFormatter: DateTimeFormatter,
    fullOtherYearFormatter: DateTimeFormatter,
    shortSameYearFormatter: DateTimeFormatter,
    shortOtherYearFormatter: DateTimeFormatter,
    onAddClick: () -> Unit
) {
    val relativeLabel = when (date) {
        today -> stringResource(R.string.agenda_today)
        today.plusDays(1) -> stringResource(R.string.agenda_tomorrow)
        today.minusDays(1) -> stringResource(R.string.agenda_yesterday)
        else -> null
    }
    val dateLabel = remember(date, today, relativeLabel, locale) {
        val formatter = when {
            relativeLabel != null && date.year == today.year -> shortSameYearFormatter
            relativeLabel != null -> shortOtherYearFormatter
            date.year == today.year -> fullSameYearFormatter
            else -> fullOtherYearFormatter
        }
        formatSentenceCase(formatter.format(date), locale)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(start = PharosSpacing.screenHorizontal, end = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            if (isToday) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(PharosCornerRadius.pill))
                        .background(PharosTheme.colors.accentSoft)
                        .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs)
                ) {
                    Text(
                        text = relativeLabel.orEmpty(),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = PharosTheme.colors.accentInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (relativeLabel != null) {
                Text(
                    text = relativeLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onAddClick,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.agenda_add_event),
                tint = if (isToday) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(AddIconSize)
            )
        }
    }
}

@Composable
private fun EmptyTodayRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.agenda_no_events_today),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AgendaEventRow(
    occurrence: ExpandedOccurrence,
    displayZone: ZoneId,
    timeFormatter: DateTimeFormatter,
    onEventClick: () -> Unit,
    onToggleTask: (CalendarEvent) -> Unit
) {
    val event = occurrence.event
    val isCompletedTask = event.isTask && event.isCompleted
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentBarColor = remember(event.colorArgb, fallbackColor, isCompletedTask) {
        val baseColor = resolveEventColor(event.colorArgb, fallbackColor)
        if (isCompletedTask) baseColor.copy(alpha = COMPLETED_BAR_ALPHA) else baseColor
    }
    val titleText = event.title.ifBlank { stringResource(R.string.agenda_event_untitled) }
    val titleColor = if (isCompletedTask) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val titleDecoration = if (isCompletedTask) TextDecoration.LineThrough else TextDecoration.None
    val hasLocation = event.location.isNotBlank()
    val hasRecurrence = !event.rrule.isNullOrBlank()
    val endHorizontalPadding = if (event.isTask) PharosSpacing.xxs else PharosSpacing.screenHorizontal

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onEventClick)
            .height(IntrinsicSize.Min)
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = endHorizontalPadding,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EventTimeColumn(
            occurrence = occurrence,
            displayZone = displayZone,
            timeFormatter = timeFormatter,
            isMuted = isCompletedTask
        )

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Box(
            modifier = Modifier
                .width(CalendarBarWidth)
                .fillMaxHeight()
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(PharosCornerRadius.pill))
                .background(accentBarColor)
        )

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Medium,
                        textDecoration = titleDecoration
                    ),
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (hasRecurrence) {
                    Icon(
                        imageVector = Icons.Rounded.Repeat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(RepeatIconSize)
                    )
                }
            }

            if (hasLocation) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(LocationIconSize)
                    )
                    Text(
                        text = event.location.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (event.isTask) {
            val toggleDescription = stringResource(R.string.agenda_task_toggle_cd)
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            Checkbox(
                checked = event.isCompleted,
                onCheckedChange = { onToggleTask(event) },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                    uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.semantics {
                    contentDescription = toggleDescription
                }
            )
        }
    }
}

@Composable
private fun EventTimeColumn(
    occurrence: ExpandedOccurrence,
    displayZone: ZoneId,
    timeFormatter: DateTimeFormatter,
    isMuted: Boolean
) {
    val primaryColor = if (isMuted) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant

    val startZoned = remember(occurrence.startEpochMillis, displayZone) {
        Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(displayZone)
    }
    val endZoned = remember(occurrence.endEpochMillis, displayZone) {
        Instant.ofEpochMilli(occurrence.endEpochMillis).atZone(displayZone)
    }
    val startDate = startZoned.toLocalDate()
    val endDate = endZoned.toLocalDate()

    val showAllDayChip = occurrence.isAllDay ||
        (occurrence.isMultiDay && startDate.isBefore(occurrence.displayDate) && endDate.isAfter(occurrence.displayDate))

    Box(
        modifier = Modifier.width(TimeColumnWidth),
        contentAlignment = Alignment.CenterStart
    ) {
        when {
            showAllDayChip -> {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(PharosTheme.colors.surfaceSubtle)
                        .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
                ) {
                    Text(
                        text = stringResource(R.string.agenda_all_day),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            occurrence.isMultiDay && startDate.isBefore(occurrence.displayDate) -> {
                val endLabel = stringResource(R.string.agenda_until_time, timeFormatter.format(endZoned))
                Text(
                    text = endLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = primaryColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            occurrence.isMultiDay && endDate.isAfter(occurrence.displayDate) -> {
                val startLabel = stringResource(R.string.agenda_from_time, timeFormatter.format(startZoned))
                Text(
                    text = startLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = primaryColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = timeFormatter.format(startZoned),
                        style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
                        color = primaryColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (occurrence.endEpochMillis > occurrence.startEpochMillis) {
                        Text(
                            text = timeFormatter.format(endZoned),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = secondaryColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpToTodayPill(
    direction: TodayDirection,
    onClick: () -> Unit
) {
    val icon = when (direction) {
        TodayDirection.ABOVE -> Icons.Rounded.KeyboardArrowUp
        TodayDirection.BELOW -> Icons.Rounded.KeyboardArrowDown
        TodayDirection.VISIBLE -> Icons.Rounded.CalendarToday
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(PharosCornerRadius.pill),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        tonalElevation = 0.dp,
        shadowElevation = TodayPillElevation,
        border = BorderStroke(
            width = HairlineThickness,
            color = MaterialTheme.colorScheme.primary.copy(alpha = TODAY_PILL_BORDER_ALPHA)
        ),
        modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
    ) {
        Row(
            modifier = Modifier.padding(
                start = PharosSpacing.md,
                end = PharosSpacing.sm,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = stringResource(R.string.agenda_today),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                softWrap = false
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(PillIconSize)
            )
        }
    }
}

private fun buildAgendaModel(
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>,
    normalizedQuery: String,
    today: LocalDate,
    locale: Locale
): AgendaLayoutModel {
    val filteredByDate = sortedMapOf<LocalDate, List<ExpandedOccurrence>>()
    var totalEvents = 0
    var hasUpcomingEvents = false

    for ((date, occurrences) in occurrencesByDate) {
        val matching = if (normalizedQuery.isEmpty()) {
            occurrences
        } else {
            occurrences.filter { occurrence -> matchesQuery(occurrence.event, normalizedQuery, locale) }
        }
        if (matching.isEmpty()) continue
        val sorted = matching.sortedWith(
            compareBy<ExpandedOccurrence>(
                { !it.isAllDay },
                { it.startEpochMillis },
                { it.endEpochMillis },
                { it.event.title.lowercase(locale) }
            )
        )
        filteredByDate[date] = sorted
        totalEvents += sorted.size
        if (!date.isBefore(today)) {
            hasUpcomingEvents = true
        }
    }

    if (normalizedQuery.isEmpty() && !filteredByDate.containsKey(today)) {
        filteredByDate[today] = emptyList()
    }

    val sections = filteredByDate.entries.map { (date, occurrences) ->
        AgendaDaySection(
            date = date,
            occurrences = occurrences,
            isToday = date == today
        )
    }

    var cursor = 0
    var todayHeaderIndex = -1
    for (section in sections) {
        if (section.isToday) {
            todayHeaderIndex = cursor
        }
        val rowCount = if (section.occurrences.isEmpty()) 1 else section.occurrences.size
        cursor += 1 + rowCount + 1
    }

    return AgendaLayoutModel(
        sections = sections,
        todayHeaderIndex = todayHeaderIndex,
        hasUpcomingEvents = hasUpcomingEvents,
        totalFilteredEvents = totalEvents
    )
}

private fun matchesQuery(
    event: CalendarEvent,
    normalizedQuery: String,
    locale: Locale
): Boolean =
    event.title.lowercase(locale).contains(normalizedQuery) ||
        event.location.lowercase(locale).contains(normalizedQuery) ||
        event.description.lowercase(locale).contains(normalizedQuery) ||
        event.attendees.any { attendee -> attendee.lowercase(locale).contains(normalizedQuery) }

private fun resolveTodayDirection(
    listState: LazyListState,
    todayHeaderIndex: Int
): TodayDirection {
    if (todayHeaderIndex < 0) return TodayDirection.VISIBLE
    val visibleItems = listState.layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return TodayDirection.VISIBLE
    val firstVisible = visibleItems.first().index
    val lastVisible = visibleItems.last().index
    return when {
        todayHeaderIndex in firstVisible..lastVisible -> TodayDirection.VISIBLE
        todayHeaderIndex < firstVisible -> TodayDirection.ABOVE
        else -> TodayDirection.BELOW
    }
}

private fun resolveEventColor(colorArgb: Int, fallback: Color): Color =
    if ((colorArgb ushr 24) == 0) fallback else Color(colorArgb)

private fun formatSentenceCase(value: String, locale: Locale): String =
    value.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }
