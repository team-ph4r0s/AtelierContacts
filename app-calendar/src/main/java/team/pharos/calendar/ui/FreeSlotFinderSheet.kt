package team.pharos.calendar.ui

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.calendar.R
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.FreeSlotFinder
import team.pharos.calendar.core.FreeTimeSlot
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val DURATION_OPTIONS_MINUTES = listOf(15, 30, 45, 60, 90, 120, 180)
private val SEARCH_RANGE_OPTIONS_DAYS = listOf(3, 7, 14)

private const val DEFAULT_DURATION_MINUTES = 30
private const val DEFAULT_SEARCH_RANGE_DAYS = 7
private const val MINUTES_PER_HOUR = 60
private const val DATE_PATTERN_HEADER = "EEE, d MMM"
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val HOUR_PATTERN_12H = "h a"

private val CardBorderWidth = 0.5.dp
private val SlotRowMinHeight = 56.dp
private val AddSlotIconSize = 18.dp
private val DurationPillHorizontalPadding = 10.dp
private val DurationPillVerticalPadding = 4.dp

@Immutable
private enum class WorkHoursPreset(
    @StringRes val labelResId: Int,
    val startHour: Int,
    val endHour: Int
) {
    STANDARD(R.string.free_slots_preset_standard, 9, 18),
    MORNING(R.string.free_slots_preset_morning, 8, 12),
    AFTERNOON(R.string.free_slots_preset_afternoon, 12, 18),
    EVENING(R.string.free_slots_preset_evening, 18, 22)
}

@Immutable
private data class FreeSlotDayGroup(
    val date: LocalDate,
    val slots: List<FreeTimeSlot>
)

@Composable
fun FreeSlotFinderSheetContent(
    occurrences: List<ExpandedOccurrence>,
    anchorDate: LocalDate,
    onSelectSlot: (FreeTimeSlot) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val haptics = rememberPharosHaptics()
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val zone = remember { ZoneId.systemDefault() }

    var selectedDurationMinutes by rememberSaveable { mutableIntStateOf(DEFAULT_DURATION_MINUTES) }
    var selectedPresetName by rememberSaveable { mutableStateOf(WorkHoursPreset.STANDARD.name) }
    var selectedRangeDays by rememberSaveable { mutableIntStateOf(DEFAULT_SEARCH_RANGE_DAYS) }

    val selectedPreset = remember(selectedPresetName) {
        WorkHoursPreset.entries.firstOrNull { it.name == selectedPresetName }
            ?: WorkHoursPreset.STANDARD
    }

    val nowEpochMillis = remember(
        occurrences,
        anchorDate,
        selectedDurationMinutes,
        selectedPreset,
        selectedRangeDays
    ) {
        System.currentTimeMillis()
    }
    val today = remember(nowEpochMillis, zone) {
        Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
    }

    val matchingSlots = remember(
        occurrences,
        anchorDate,
        selectedRangeDays,
        selectedDurationMinutes,
        selectedPreset,
        zone,
        nowEpochMillis
    ) {
        FreeSlotFinder.findSlots(
            occurrences = occurrences,
            startDate = anchorDate,
            daysToSearch = selectedRangeDays,
            durationMinutes = selectedDurationMinutes,
            workStartHour = selectedPreset.startHour,
            workEndHour = selectedPreset.endHour,
            zone = zone,
            nowEpochMillis = nowEpochMillis
        )
    }

    val groupedSlots = remember(matchingSlots) {
        matchingSlots
            .groupBy { it.date }
            .entries
            .map { (date, slots) -> FreeSlotDayGroup(date = date, slots = slots) }
    }

    val timeFormatter = remember(locale, use24Hour) {
        val pattern = if (use24Hour) TIME_PATTERN_24H else TIME_PATTERN_12H
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    val presetHourFormatter = remember(locale, use24Hour) {
        val pattern = if (use24Hour) TIME_PATTERN_24H else HOUR_PATTERN_12H
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    val dateHeaderFormatter = remember(locale) {
        DateTimeFormatter.ofPattern(DATE_PATTERN_HEADER, locale)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        FreeSlotSheetHeader(onDismiss = onDismiss)

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = PaddingValues(
                bottom = PharosSpacing.lg
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            item(key = "filters") {
                FreeSlotFiltersSection(
                    selectedDurationMinutes = selectedDurationMinutes,
                    selectedPreset = selectedPreset,
                    selectedRangeDays = selectedRangeDays,
                    presetHourFormatter = presetHourFormatter,
                    onSelectDuration = { minutes ->
                        if (minutes != selectedDurationMinutes) {
                            haptics.tick()
                            selectedDurationMinutes = minutes
                        }
                    },
                    onSelectPreset = { preset ->
                        if (preset != selectedPreset) {
                            haptics.tick()
                            selectedPresetName = preset.name
                        }
                    },
                    onSelectRange = { days ->
                        if (days != selectedRangeDays) {
                            haptics.tick()
                            selectedRangeDays = days
                        }
                    }
                )
            }

            if (groupedSlots.isEmpty()) {
                item(key = "empty") {
                    val maxRange = SEARCH_RANGE_OPTIONS_DAYS.last()
                    val canExpandRange = selectedRangeDays < maxRange
                    PharosEmptyState(
                        icon = Icons.Rounded.EventBusy,
                        title = stringResource(R.string.free_slots_empty_title),
                        description = stringResource(R.string.free_slots_empty_description),
                        actionLabel = if (canExpandRange) {
                            stringResource(R.string.free_slots_empty_expand_range)
                        } else {
                            null
                        },
                        onAction = if (canExpandRange) {
                            {
                                haptics.tick()
                                selectedRangeDays = maxRange
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }
            } else {
                item(key = "results-header") {
                    SectionLabel(
                        text = stringResource(R.string.free_slots_section_results),
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }

                items(
                    items = groupedSlots,
                    key = { it.date.toEpochDay() }
                ) { group ->
                    FreeSlotDayGroupCard(
                        group = group,
                        today = today,
                        zone = zone,
                        dateHeaderFormatter = dateHeaderFormatter,
                        timeFormatter = timeFormatter,
                        onSelectSlot = onSelectSlot,
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }
            }
        }
    }
}

@Composable
private fun FreeSlotSheetHeader(
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.xs,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = PharosSpacing.xxs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = stringResource(R.string.free_slots_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = stringResource(R.string.free_slots_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.free_slots_close_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FreeSlotFiltersSection(
    selectedDurationMinutes: Int,
    selectedPreset: WorkHoursPreset,
    selectedRangeDays: Int,
    presetHourFormatter: DateTimeFormatter,
    onSelectDuration: (Int) -> Unit,
    onSelectPreset: (WorkHoursPreset) -> Unit,
    onSelectRange: (Int) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        FilterGroup(
            label = stringResource(R.string.free_slots_section_duration)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PharosSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DURATION_OPTIONS_MINUTES.forEach { minutes ->
                    val isSelected = minutes == selectedDurationMinutes
                    SlotFilterChip(
                        label = stringResource(R.string.free_slots_duration_minutes, minutes),
                        selected = isSelected,
                        tabular = true,
                        onClick = { onSelectDuration(minutes) }
                    )
                }
            }
        }

        FilterGroup(
            label = stringResource(R.string.free_slots_section_hours)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PharosSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WorkHoursPreset.entries.forEach { preset ->
                    val isSelected = preset == selectedPreset
                    val startLabel = LocalTime.of(preset.startHour, 0).format(presetHourFormatter)
                    val endLabel = LocalTime.of(preset.endHour, 0).format(presetHourFormatter)
                    val rangeText = stringResource(R.string.free_slots_time_range, startLabel, endLabel)
                    val presetName = stringResource(preset.labelResId)
                    SlotFilterChip(
                        label = stringResource(R.string.free_slots_preset_chip_label, presetName, rangeText),
                        selected = isSelected,
                        tabular = true,
                        onClick = { onSelectPreset(preset) }
                    )
                }
            }
        }

        FilterGroup(
            label = stringResource(R.string.free_slots_section_range)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PharosSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SEARCH_RANGE_OPTIONS_DAYS.forEach { days ->
                    val isSelected = days == selectedRangeDays
                    SlotFilterChip(
                        label = stringResource(R.string.free_slots_range_days, days),
                        selected = isSelected,
                        tabular = true,
                        onClick = { onSelectRange(days) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterGroup(
    label: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        SectionLabel(
            text = label,
            modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
        )
        content()
    }
}

@Composable
private fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun SlotFilterChip(
    label: String,
    selected: Boolean,
    tabular: Boolean,
    onClick: () -> Unit
) {
    val baseStyle = if (tabular) PharosTextStyles.tabularNumberCaption else MaterialTheme.typography.labelLarge
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
        label = {
            Text(
                text = label,
                style = baseStyle.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        },
        shape = RoundedCornerShape(PharosCornerRadius.chip),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PharosTheme.colors.accentSoft,
            selectedLabelColor = PharosTheme.colors.accentInk
        )
    )
}

@Composable
private fun FreeSlotDayGroupCard(
    group: FreeSlotDayGroup,
    today: LocalDate,
    zone: ZoneId,
    dateHeaderFormatter: DateTimeFormatter,
    timeFormatter: DateTimeFormatter,
    onSelectSlot: (FreeTimeSlot) -> Unit,
    modifier: Modifier = Modifier
) {
    val dayLabel = formatDayLabel(group.date, today, dateHeaderFormatter)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = dayLabel,
            style = MaterialTheme.typography.titleSmall.copy(
                color = if (group.date == today) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(PharosCornerRadius.surface),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(CardBorderWidth, PharosTheme.colors.hairline)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                group.slots.forEachIndexed { index, slot ->
                    FreeSlotRow(
                        dayLabel = dayLabel,
                        slot = slot,
                        zone = zone,
                        timeFormatter = timeFormatter,
                        onClick = { onSelectSlot(slot) }
                    )
                    if (index < group.slots.lastIndex) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                    }
                }
            }
        }
    }
}

@Composable
private fun FreeSlotRow(
    dayLabel: String,
    slot: FreeTimeSlot,
    zone: ZoneId,
    timeFormatter: DateTimeFormatter,
    onClick: () -> Unit
) {
    val startTime = remember(slot.startEpochMillis, zone, timeFormatter) {
        Instant.ofEpochMilli(slot.startEpochMillis).atZone(zone).toLocalTime().format(timeFormatter)
    }
    val endTime = remember(slot.endEpochMillis, zone, timeFormatter) {
        Instant.ofEpochMilli(slot.endEpochMillis).atZone(zone).toLocalTime().format(timeFormatter)
    }
    val timeRangeText = stringResource(R.string.free_slots_time_range, startTime, endTime)
    val durationText = formatSlotDuration(slot.durationMinutes)
    val rowA11y = stringResource(R.string.free_slots_slot_a11y, dayLabel, timeRangeText, durationText)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SlotRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = rowA11y
            }
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Text(
            text = timeRangeText,
            style = PharosTextStyles.tabularNumberBody.copy(
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Surface(
            shape = RoundedCornerShape(PharosCornerRadius.pill),
            color = PharosTheme.colors.accentSoft
        ) {
            Text(
                text = durationText,
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = PharosTheme.colors.accentInk,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    horizontal = DurationPillHorizontalPadding,
                    vertical = DurationPillVerticalPadding
                )
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xxs))

        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(AddSlotIconSize)
        )
    }
}

@Composable
private fun formatDayLabel(
    date: LocalDate,
    today: LocalDate,
    formatter: DateTimeFormatter
): String {
    return when (date) {
        today -> stringResource(R.string.free_slots_today)
        today.plusDays(1) -> stringResource(R.string.free_slots_tomorrow)
        else -> date.format(formatter)
    }
}

@Composable
private fun formatSlotDuration(durationMinutes: Int): String {
    val safeMinutes = durationMinutes.coerceAtLeast(0)
    val hours = safeMinutes / MINUTES_PER_HOUR
    val minutes = safeMinutes % MINUTES_PER_HOUR
    return when {
        hours > 0 && minutes > 0 ->
            stringResource(R.string.free_slots_duration_hours_minutes, hours, minutes)
        hours > 0 ->
            stringResource(R.string.free_slots_duration_hours, hours)
        else ->
            stringResource(R.string.free_slots_duration_minutes, minutes)
    }
}
