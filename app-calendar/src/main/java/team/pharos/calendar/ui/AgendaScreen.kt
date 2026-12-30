package team.pharos.calendar.ui

import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.style.TextAlign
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
private val TimeColumnWidth = 82.dp
private val EventDividerIndent =
    PharosSpacing.screenHorizontal + TimeColumnWidth + PharosSpacing.sm + CalendarBarWidth + PharosSpacing.sm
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

internal const val AGENDA_CONTENT_TYPE_HEADER = "agenda_header"
internal const val AGENDA_CONTENT_TYPE_EMPTY_STATE = "agenda_empty_state"
internal const val AGENDA_CONTENT_TYPE_EMPTY_DAY = "agenda_empty_day"
internal const val AGENDA_CONTENT_TYPE_EVENT = "agenda_event"
internal const val AGENDA_CONTENT_TYPE_TASK = "agenda_task"
internal const val AGENDA_CONTENT_TYPE_DIVIDER = "agenda_divider"

internal data class AgendaDaySection(
    val date: LocalDate,
    val occurrences: List<ExpandedOccurrence>,
    val isToday: Boolean,
    val rowKeys: List<String> = buildAgendaRowKeys(date, occurrences)
)

internal data class AgendaLayoutModel(
    val sections: List<AgendaDaySection>,
    val todayHeaderIndex: Int,
    val todaySectionEndIndex: Int,
    val hasUpcomingEvents: Boolean,
    val totalFilteredEvents: Int
)

internal enum class AgendaTodayDirection { ABOVE, BELOW, VISIBLE }

private class AgendaDateFormatters(locale: Locale) {
    private val fullSameYear = DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)
    private val fullOtherYear = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale)
    private val shortSameYear = DateTimeFormatter.ofPattern("d MMMM", locale)
    private val shortOtherYear = DateTimeFormatter.ofPattern("d MMMM yyyy", locale)

    fun format(date: LocalDate, today: LocalDate, hasRelativeLabel: Boolean, locale: Locale): String {
        val formatter = when {
            hasRelativeLabel && date.year == today.year -> shortSameYear
            hasRelativeLabel -> shortOtherYear
            date.year == today.year -> fullSameYear
            else -> fullOtherYear
        }
        return formatSentenceCase(formatter.format(date), locale)
    }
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
    val locale = remember(configuration) { ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault() }
    val use24HourFormat = remember(context, configuration) { DateFormat.is24HourFormat(context) }
    val displayZone = remember(configuration) { ZoneId.systemDefault() }
    val today = remember(displayZone, uiState.selectedDate) { LocalDate.now(displayZone) }
    val haptics = rememberPharosHaptics()
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val timeFormatter = remember(locale, use24HourFormat) {
        DateTimeFormatter.ofPattern(if (use24HourFormat) EVENT_TIME_PATTERN_24H else EVENT_TIME_PATTERN_12H, locale)
    }
    val dateFormatters = remember(locale) { AgendaDateFormatters(locale) }
    val normalizedQuery = remember(uiState.searchQuery, locale) { uiState.searchQuery.trim().lowercase(locale) }
    val isSearching = normalizedQuery.isNotEmpty()
    val agendaModel = remember(uiState.occurrencesByDate, normalizedQuery, today, locale) {
        buildAgendaLayoutModel(uiState.occurrencesByDate, normalizedQuery, today, locale)
    }

    val todayDirection by remember(listState, agendaModel.todayHeaderIndex, agendaModel.todaySectionEndIndex) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) AgendaTodayDirection.VISIBLE else resolveAgendaTodayDirection(
                visible.first().index, visible.last().index,
                agendaModel.todayHeaderIndex, agendaModel.todaySectionEndIndex
            )
        }
    }
    val showJumpToTodayPill =
        !isSearching && agendaModel.todayHeaderIndex >= 0 && todayDirection != AgendaTodayDirection.VISIBLE

    var didInitialScrollToToday by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(uiState.isLoading, agendaModel.todayHeaderIndex, isSearching) {
        if (!didInitialScrollToToday && !uiState.isLoading && !isSearching && agendaModel.todayHeaderIndex >= 0) {
            listState.scrollToItem(agendaModel.todayHeaderIndex)
            didInitialScrollToToday = true
        }
    }

    var previousSelectedDate by remember { mutableStateOf(uiState.selectedDate) }
    LaunchedEffect(uiState.selectedDate, agendaModel.todayHeaderIndex, isSearching) {
        val dateChanged = uiState.selectedDate != previousSelectedDate
        previousSelectedDate = uiState.selectedDate
        if (dateChanged && !isSearching && uiState.selectedDate == today && agendaModel.todayHeaderIndex >= 0) {
            listState.animateScrollToItem(agendaModel.todayHeaderIndex)
        }
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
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
                    PharosLoadingListSkeleton(rowCount = 6, modifier = Modifier.fillMaxSize())
                }

                isSearching && agendaModel.totalFilteredEvents == 0 -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        PharosEmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = stringResource(R.string.agenda_search_empty_title),
                            description = stringResource(R.string.agenda_search_empty_description),
                            actionLabel = stringResource(R.string.agenda_clear_search),
                            onAction = { haptics.tick(); onSearchQueryChange("") }
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = ListBottomPadding)
                    ) {
                        agendaModel.sections.forEachIndexed { sectionIndex, section ->
                            val showHeaderAdd = shouldShowAgendaHeaderAddAction(
                                section, agendaModel.hasUpcomingEvents, isSearching
                            )
                            stickyHeader(key = agendaHeaderKey(section.date), contentType = AGENDA_CONTENT_TYPE_HEADER) {
                                AgendaDayHeader(
                                    date = section.date,
                                    today = today,
                                    isToday = section.isToday,
                                    locale = locale,
                                    dateFormatters = dateFormatters,
                                    showAddAction = showHeaderAdd,
                                    onAddClick = { onAddEventForDate(section.date) }
                                )
                            }

                            if (section.occurrences.isEmpty()) {
                                val isFullEmptyState = !agendaModel.hasUpcomingEvents && !isSearching
                                val emptyType = if (isFullEmptyState) {
                                    AGENDA_CONTENT_TYPE_EMPTY_STATE
                                } else {
                                    AGENDA_CONTENT_TYPE_EMPTY_DAY
                                }
                                item(key = agendaEmptyKey(section.date), contentType = emptyType) {
                                    if (isFullEmptyState) {
                                        PharosEmptyState(
                                            icon = Icons.Rounded.CalendarToday,
                                            title = stringResource(R.string.agenda_empty_title),
                                            description = stringResource(R.string.agenda_empty_description),
                                            actionLabel = stringResource(R.string.agenda_add_event),
                                            onAction = { onAddEventForDate(today) }
                                        )
                                    } else {
                                        EmptyDayStatusRow()
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = section.occurrences,
                                    key = { index, _ -> section.rowKeys[index] },
                                    contentType = { _, occurrence -> agendaEventContentType(occurrence) }
                                ) { index, occurrence ->
                                    AgendaEventRow(
                                        occurrence = occurrence,
                                        displayZone = displayZone,
                                        timeFormatter = timeFormatter,
                                        onEventClick = { haptics.tick(); onEventClick(occurrence) },
                                        onToggleTask = { event -> haptics.tick(); onToggleTask(event) }
                                    )
                                    if (index < section.occurrences.lastIndex) {
                                        PharosInsetDivider(startIndent = EventDividerIndent)
                                    }
                                }
                            }

                            if (sectionIndex < agendaModel.sections.lastIndex) {
                                item(key = agendaDividerKey(section.date), contentType = AGENDA_CONTENT_TYPE_DIVIDER) {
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
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showJumpToTodayPill,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = PharosSpacing.md)
            ) {
                JumpToTodayPill(
                    direction = todayDirection,
                    onClick = {
                        haptics.tick()
                        onJumpToToday()
                        val targetIndex = agendaModel.todayHeaderIndex
                        if (targetIndex >= 0) {
                            coroutineScope.launch { listState.animateScrollToItem(targetIndex) }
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
    dateFormatters: AgendaDateFormatters,
    showAddAction: Boolean,
    onAddClick: () -> Unit
) {
    val relativeLabel = when (date) {
        today -> stringResource(R.string.agenda_today)
        today.plusDays(1) -> stringResource(R.string.agenda_tomorrow)
        today.minusDays(1) -> stringResource(R.string.agenda_yesterday)
        else -> null
    }
    val dateLabel = remember(date, today, relativeLabel, locale, dateFormatters) {
        dateFormatters.format(date, today, relativeLabel != null, locale)
    }
    val headingStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = if (showAddAction) PharosSpacing.xxs else PharosSpacing.screenHorizontal
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f).semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            if (relativeLabel != null) {
                val badgeModifier = if (isToday) {
                    Modifier.clip(RoundedCornerShape(PharosCornerRadius.pill))
                        .background(PharosTheme.colors.accentSoft)
                        .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs)
                } else {
                    Modifier
                }
                Text(
                    text = relativeLabel,
                    style = headingStyle,
                    color = if (isToday) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = badgeModifier
                )
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            } else {
                Text(
                    text = dateLabel,
                    style = headingStyle,
                    color = onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showAddAction) {
            IconButton(onClick = onAddClick, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.agenda_add_event),
                    tint = if (isToday) PharosTheme.colors.accentInk else onSurfaceVariant,
                    modifier = Modifier.size(AddIconSize)
                )
            }
        }
    }
}

@Composable
private fun EmptyDayStatusRow() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = stringResource(R.string.calendar_month_no_events),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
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
    val colors = MaterialTheme.colorScheme
    val accentBarColor = remember(event.colorArgb, colors.primary, isCompletedTask) {
        val base = resolveEventColor(event.colorArgb, colors.primary)
        if (isCompletedTask) base.copy(alpha = COMPLETED_BAR_ALPHA) else base
    }
    val titleText = event.title.ifBlank { stringResource(R.string.agenda_event_untitled) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onEventClick)
            .height(IntrinsicSize.Min)
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = if (event.isTask) PharosSpacing.xxs else PharosSpacing.screenHorizontal,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        EventTimeColumn(occurrence, displayZone, timeFormatter, isMuted = isCompletedTask)

        Box(
            modifier = Modifier
                .width(CalendarBarWidth)
                .fillMaxHeight()
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(PharosCornerRadius.pill))
                .background(accentBarColor)
        )

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (isCompletedTask) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = if (isCompletedTask) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!event.rrule.isNullOrBlank()) {
                    Icon(
                        Icons.Rounded.Repeat,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(RepeatIconSize)
                    )
                }
            }

            if (event.location.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Icon(
                        Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(LocationIconSize)
                    )
                    Text(
                        text = event.location.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (event.isTask) {
            val toggleDescription = stringResource(R.string.agenda_task_toggle_cd)
            Checkbox(
                checked = event.isCompleted,
                onCheckedChange = { onToggleTask(event) },
                colors = CheckboxDefaults.colors(
                    checkedColor = colors.primary,
                    checkmarkColor = colors.onPrimary,
                    uncheckedColor = colors.onSurfaceVariant
                ),
                modifier = Modifier
                    .defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
                    .semantics { contentDescription = toggleDescription }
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
    val colors = MaterialTheme.colorScheme
    val primaryColor = if (isMuted) colors.onSurfaceVariant else colors.onSurface
    val startZoned = remember(occurrence.startEpochMillis, displayZone) {
        Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(displayZone)
    }
    val endZoned = remember(occurrence.endEpochMillis, displayZone) {
        Instant.ofEpochMilli(occurrence.endEpochMillis).atZone(displayZone)
    }
    val startsBefore = occurrence.isMultiDay && startZoned.toLocalDate().isBefore(occurrence.displayDate)
    val endsAfter = occurrence.isMultiDay && endZoned.toLocalDate().isAfter(occurrence.displayDate)

    Box(modifier = Modifier.width(TimeColumnWidth), contentAlignment = Alignment.CenterStart) {
        when {
            occurrence.isAllDay || (startsBefore && endsAfter) -> {
                Text(
                    text = stringResource(R.string.agenda_all_day),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(PharosTheme.colors.surfaceSubtle)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }

            startsBefore || endsAfter -> {
                val label = stringResource(
                    if (startsBefore) R.string.agenda_until_time else R.string.agenda_from_time,
                    timeFormatter.format(if (startsBefore) endZoned else startZoned)
                )
                Text(
                    text = label,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = primaryColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = timeFormatter.format(startZoned),
                        style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
                        color = primaryColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (occurrence.endEpochMillis > occurrence.startEpochMillis) {
                        Text(
                            text = timeFormatter.format(endZoned),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpToTodayPill(direction: AgendaTodayDirection, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val icon = when (direction) {
        AgendaTodayDirection.ABOVE -> Icons.Rounded.KeyboardArrowUp
        AgendaTodayDirection.BELOW -> Icons.Rounded.KeyboardArrowDown
        AgendaTodayDirection.VISIBLE -> Icons.Rounded.CalendarToday
    }
    val jumpDescription = stringResource(R.string.action_jump_today)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(PharosCornerRadius.pill),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        tonalElevation = 0.dp,
        shadowElevation = TodayPillElevation,
        border = BorderStroke(HairlineThickness, colors.primary.copy(alpha = TODAY_PILL_BORDER_ALPHA)),
        modifier = Modifier
            .defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
            .semantics { contentDescription = jumpDescription }
    ) {
        Row(
            modifier = Modifier.padding(start = PharosSpacing.md, end = PharosSpacing.sm, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = stringResource(R.string.agenda_today),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onPrimaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Icon(icon, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(PillIconSize))
        }
    }
}

internal fun agendaHeaderKey(date: LocalDate): String = "header_$date"
internal fun agendaEmptyKey(date: LocalDate): String = "empty_$date"
internal fun agendaDividerKey(date: LocalDate): String = "divider_after_$date"

internal fun agendaEventRowKey(
    date: LocalDate,
    occurrence: ExpandedOccurrence,
    duplicateOrdinal: Int = 0
): String {
    val base = occurrence.instanceKey.ifBlank {
        "${occurrence.event.id}@${occurrence.startEpochMillis}:${occurrence.endEpochMillis}"
    }
    return if (duplicateOrdinal == 0) "event_${date}_$base" else "event_${date}_${base}#$duplicateOrdinal"
}

internal fun buildAgendaRowKeys(date: LocalDate, occurrences: List<ExpandedOccurrence>): List<String> {
    val seenCounts = HashMap<String, Int>(occurrences.size)
    return occurrences.map { occurrence ->
        val rawKey = agendaEventRowKey(date, occurrence)
        val ordinal = seenCounts[rawKey] ?: 0
        seenCounts[rawKey] = ordinal + 1
        if (ordinal == 0) rawKey else agendaEventRowKey(date, occurrence, ordinal)
    }
}

internal fun agendaEventContentType(occurrence: ExpandedOccurrence): String =
    if (occurrence.event.isTask) AGENDA_CONTENT_TYPE_TASK else AGENDA_CONTENT_TYPE_EVENT

internal fun shouldShowAgendaHeaderAddAction(
    section: AgendaDaySection,
    hasUpcomingEvents: Boolean,
    isSearching: Boolean
): Boolean = !(section.occurrences.isEmpty() && !hasUpcomingEvents && !isSearching)

internal fun buildAgendaLayoutModel(
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>,
    normalizedQuery: String,
    today: LocalDate,
    locale: Locale = Locale.getDefault()
): AgendaLayoutModel {
    val filteredByDate = sortedMapOf<LocalDate, List<ExpandedOccurrence>>()
    var totalEvents = 0
    var hasUpcomingEvents = false

    for ((date, occurrences) in occurrencesByDate) {
        val matching = if (normalizedQuery.isEmpty()) {
            occurrences
        } else {
            occurrences.filter { matchesQuery(it.event, normalizedQuery, locale) }
        }
        if (matching.isEmpty()) continue
        val sorted = matching.sortedWith(
            compareBy<ExpandedOccurrence>(
                { !it.isAllDay }, { it.startEpochMillis }, { it.endEpochMillis },
                { it.event.title.lowercase(locale) }, { it.instanceKey }
            )
        )
        filteredByDate[date] = sorted
        totalEvents += sorted.size
        if (!date.isBefore(today)) hasUpcomingEvents = true
    }

    if (normalizedQuery.isEmpty() && !filteredByDate.containsKey(today)) {
        filteredByDate[today] = emptyList()
    }

    val sections = filteredByDate.entries.map { (date, occurrences) ->
        AgendaDaySection(date = date, occurrences = occurrences, isToday = date == today)
    }

    var cursor = 0
    var todayHeaderIndex = -1
    var todaySectionEndIndex = -1
    sections.forEachIndexed { index, section ->
        val rowCount = if (section.occurrences.isEmpty()) 1 else section.occurrences.size
        if (section.isToday) {
            todayHeaderIndex = cursor
            todaySectionEndIndex = cursor + rowCount
        }
        cursor += 1 + rowCount + if (index < sections.lastIndex) 1 else 0
    }

    return AgendaLayoutModel(sections, todayHeaderIndex, todaySectionEndIndex, hasUpcomingEvents, totalEvents)
}

internal fun resolveAgendaTodayDirection(
    firstVisibleIndex: Int,
    lastVisibleIndex: Int,
    todayHeaderIndex: Int,
    todaySectionEndIndex: Int = todayHeaderIndex
): AgendaTodayDirection {
    if (todayHeaderIndex < 0 || firstVisibleIndex < 0 || lastVisibleIndex < firstVisibleIndex) {
        return AgendaTodayDirection.VISIBLE
    }
    val sectionEnd = maxOf(todayHeaderIndex, todaySectionEndIndex)
    return when {
        firstVisibleIndex <= sectionEnd && lastVisibleIndex >= todayHeaderIndex -> AgendaTodayDirection.VISIBLE
        sectionEnd < firstVisibleIndex -> AgendaTodayDirection.ABOVE
        else -> AgendaTodayDirection.BELOW
    }
}

private fun matchesQuery(event: CalendarEvent, normalizedQuery: String, locale: Locale): Boolean =
    event.title.lowercase(locale).contains(normalizedQuery) ||
        event.location.lowercase(locale).contains(normalizedQuery) ||
        event.description.lowercase(locale).contains(normalizedQuery) ||
        event.attendees.any { it.lowercase(locale).contains(normalizedQuery) }

private fun resolveEventColor(colorArgb: Int, fallback: Color): Color =
    if ((colorArgb ushr 24) == 0) fallback else Color(colorArgb)

private fun formatSentenceCase(value: String, locale: Locale): String =
    value.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString() }
