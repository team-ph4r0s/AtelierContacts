package team.pharos.calendar.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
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

internal const val FREE_SLOT_CONTENT_TYPE_FILTERS = "free_slot_filters"
internal const val FREE_SLOT_CONTENT_TYPE_EMPTY = "free_slot_empty"
internal const val FREE_SLOT_CONTENT_TYPE_RESULTS_HEADER = "free_slot_results_header"
internal const val FREE_SLOT_CONTENT_TYPE_DAY_GROUP = "free_slot_day_group"

private val DURATION_OPTIONS_MINUTES = listOf(15, 30, 45, 60, 90, 120, 180)
private val SEARCH_RANGE_OPTIONS_DAYS = listOf(3, 7, 14)

private const val DEFAULT_DURATION_MINUTES = 30
private const val DEFAULT_SEARCH_RANGE_DAYS = 7
private const val MINUTES_PER_HOUR = 60
private const val ACTION_DEBOUNCE_MS = 450L
private const val DATE_PATTERN_HEADER = "EEE, d MMM"
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val HOUR_PATTERN_12H = "h a"

private val CardBorderWidth = 0.5.dp
private val SlotRowMinHeight = 56.dp
private val AddSlotIconSize = 18.dp
private val DurationPillHorizontalPadding = 10.dp
private val DurationPillVerticalPadding = 4.dp

private val FilterChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val SlotGroupCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val DurationPillShape = RoundedCornerShape(PharosCornerRadius.pill)

private val TabularChipSelectedStyle = PharosTextStyles.tabularNumberCaption.copy(
    fontWeight = FontWeight.SemiBold
)
private val TabularChipUnselectedStyle = PharosTextStyles.tabularNumberCaption.copy(
    fontWeight = FontWeight.Medium
)
private val SlotTimeRangeStyle = PharosTextStyles.tabularNumberBody.copy(
    fontWeight = FontWeight.SemiBold
)
private val SlotDurationPillStyle = PharosTextStyles.tabularNumberCaption.copy(
    fontWeight = FontWeight.SemiBold
)

@Immutable
private enum class WorkHoursPreset(
    @param:StringRes @get:StringRes val labelResId: Int,
    val startHour: Int,
    val endHour: Int
) {
    STANDARD(R.string.free_slots_preset_standard, 9, 18),
    MORNING(R.string.free_slots_preset_morning, 8, 12),
    AFTERNOON(R.string.free_slots_preset_afternoon, 12, 18),
    EVENING(R.string.free_slots_preset_evening, 18, 22)
}

internal enum class FreeSlotDayRelation {
    TODAY,
    TOMORROW,
    OTHER
}

@Immutable
internal data class FreeSlotDurationParts(
    val hours: Int,
    val minutes: Int
)

@Immutable
internal data class FreeSlotDayGroup(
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
    val use24Hour = remember(context, configuration) { DateFormat.is24HourFormat(context) }
    val zone = remember { ZoneId.systemDefault() }

    var rawDurationMinutes by rememberSaveable { mutableIntStateOf(DEFAULT_DURATION_MINUTES) }
    var selectedPresetName by rememberSaveable { mutableStateOf(WorkHoursPreset.STANDARD.name) }
    var rawRangeDays by rememberSaveable { mutableIntStateOf(DEFAULT_SEARCH_RANGE_DAYS) }

    val selectedDurationMinutes = freeSlotClampDurationMinutes(rawDurationMinutes)
    val selectedRangeDays = freeSlotClampRangeDays(rawRangeDays)
    val selectedPreset = remember(selectedPresetName) {
        WorkHoursPreset.entries.firstOrNull { it.name == selectedPresetName }
            ?: WorkHoursPreset.STANDARD
    }

    var lastActionMs by remember { mutableLongStateOf(-ACTION_DEBOUNCE_MS) }
    val latestOnSelectSlot by rememberUpdatedState(onSelectSlot)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val debouncedSelectSlot = remember {
        { slot: FreeTimeSlot ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastActionMs >= ACTION_DEBOUNCE_MS) {
                lastActionMs = now
                latestOnSelectSlot(slot)
            }
        }
    }
    val debouncedDismiss = remember {
        {
            val now = SystemClock.elapsedRealtime()
            if (now - lastActionMs >= ACTION_DEBOUNCE_MS) {
                lastActionMs = now
                latestOnDismiss()
            }
        }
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
        freeSlotGroupByDate(matchingSlots)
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

    val hairlineColor = PharosTheme.colors.hairline
    val cardBorder = remember(hairlineColor) {
        BorderStroke(CardBorderWidth, hairlineColor)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        FreeSlotSheetHeader(
            showSubtitle = groupedSlots.isNotEmpty(),
            onDismiss = debouncedDismiss
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = PaddingValues(
                bottom = PharosSpacing.lg
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            item(
                key = "filters",
                contentType = FREE_SLOT_CONTENT_TYPE_FILTERS
            ) {
                FreeSlotFiltersSection(
                    selectedDurationMinutes = selectedDurationMinutes,
                    selectedPreset = selectedPreset,
                    selectedRangeDays = selectedRangeDays,
                    presetHourFormatter = presetHourFormatter,
                    onSelectDuration = { minutes ->
                        if (minutes != selectedDurationMinutes) {
                            haptics.tick()
                            rawDurationMinutes = minutes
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
                            rawRangeDays = days
                        }
                    }
                )
            }

            if (groupedSlots.isEmpty()) {
                item(
                    key = "empty",
                    contentType = FREE_SLOT_CONTENT_TYPE_EMPTY
                ) {
                    val maxRange = freeSlotMaxRangeDays()
                    val canExpandRange = freeSlotCanExpandRange(selectedRangeDays)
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
                                rawRangeDays = maxRange
                            }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .padding(horizontal = PharosSpacing.screenHorizontal)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            } else {
                item(
                    key = "results-header",
                    contentType = FREE_SLOT_CONTENT_TYPE_RESULTS_HEADER
                ) {
                    SectionLabel(
                        text = stringResource(R.string.free_slots_section_results),
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }

                items(
                    items = groupedSlots,
                    key = { it.date.toEpochDay() },
                    contentType = { FREE_SLOT_CONTENT_TYPE_DAY_GROUP }
                ) { group ->
                    FreeSlotDayGroupCard(
                        group = group,
                        today = today,
                        zone = zone,
                        locale = locale,
                        dateHeaderFormatter = dateHeaderFormatter,
                        timeFormatter = timeFormatter,
                        cardBorder = cardBorder,
                        onSelectSlot = debouncedSelectSlot,
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }
            }
        }
    }
}

@Composable
private fun FreeSlotSheetHeader(
    showSubtitle: Boolean,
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            if (showSubtitle) {
                Text(
                    text = stringResource(R.string.free_slots_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = PharosTheme.colors.accentSoft,
        selectedLabelColor = PharosTheme.colors.accentInk
    )
    val presetHourBounds = remember(presetHourFormatter) {
        WorkHoursPreset.entries.map { preset ->
            LocalTime.of(preset.startHour, 0).format(presetHourFormatter) to
                LocalTime.of(preset.endHour, 0).format(presetHourFormatter)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        FilterChipGroup(label = stringResource(R.string.free_slots_section_duration)) {
            DURATION_OPTIONS_MINUTES.forEach { minutes ->
                SlotFilterChip(
                    label = stringResource(R.string.free_slots_duration_minutes, minutes),
                    selected = minutes == selectedDurationMinutes,
                    chipColors = chipColors,
                    onClick = { onSelectDuration(minutes) }
                )
            }
        }

        FilterChipGroup(label = stringResource(R.string.free_slots_section_hours)) {
            WorkHoursPreset.entries.forEach { preset ->
                val (startLabel, endLabel) = presetHourBounds[preset.ordinal]
                val rangeText = stringResource(R.string.free_slots_time_range, startLabel, endLabel)
                val presetName = stringResource(preset.labelResId)
                SlotFilterChip(
                    label = stringResource(R.string.free_slots_preset_chip_label, presetName, rangeText),
                    selected = preset == selectedPreset,
                    chipColors = chipColors,
                    onClick = { onSelectPreset(preset) }
                )
            }
        }

        FilterChipGroup(label = stringResource(R.string.free_slots_section_range)) {
            SEARCH_RANGE_OPTIONS_DAYS.forEach { days ->
                SlotFilterChip(
                    label = pluralStringResource(R.plurals.free_slots_range_days, days, days),
                    selected = days == selectedRangeDays,
                    chipColors = chipColors,
                    onClick = { onSelectRange(days) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChipGroup(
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
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.screenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            content()
        }
    }
}

@Composable
private fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    val labelLarge = MaterialTheme.typography.labelLarge
    val sectionStyle = remember(labelLarge) {
        labelLarge.copy(fontWeight = FontWeight.SemiBold)
    }
    Text(
        text = text,
        style = sectionStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() }
    )
}

@Composable
private fun SlotFilterChip(
    label: String,
    selected: Boolean,
    chipColors: SelectableChipColors,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.defaultMinSize(
            minWidth = PharosSpacing.minTouchTarget,
            minHeight = PharosSpacing.minTouchTarget
        ),
        label = {
            Text(
                text = label,
                style = if (selected) TabularChipSelectedStyle else TabularChipUnselectedStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        shape = FilterChipShape,
        colors = chipColors
    )
}

@Composable
private fun FreeSlotDayGroupCard(
    group: FreeSlotDayGroup,
    today: LocalDate,
    zone: ZoneId,
    locale: Locale,
    dateHeaderFormatter: DateTimeFormatter,
    timeFormatter: DateTimeFormatter,
    cardBorder: BorderStroke,
    onSelectSlot: (FreeTimeSlot) -> Unit,
    modifier: Modifier = Modifier
) {
    val dayRelation = remember(group.date, today) { freeSlotDayRelation(group.date, today) }
    val formattedOtherDate = remember(group.date, dateHeaderFormatter, locale, dayRelation) {
        if (dayRelation == FreeSlotDayRelation.OTHER) {
            freeSlotFormatHeaderDate(group.date, dateHeaderFormatter, locale)
        } else {
            ""
        }
    }
    val dayLabel = when (dayRelation) {
        FreeSlotDayRelation.TODAY -> stringResource(R.string.free_slots_today)
        FreeSlotDayRelation.TOMORROW -> stringResource(R.string.free_slots_tomorrow)
        FreeSlotDayRelation.OTHER -> formattedOtherDate
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = dayLabel,
            style = MaterialTheme.typography.titleSmall,
            color = if (dayRelation == FreeSlotDayRelation.TODAY) {
                PharosTheme.colors.accentInk
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = SlotGroupCardShape,
            color = MaterialTheme.colorScheme.surface,
            border = cardBorder
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                group.slots.forEachIndexed { index, slot ->
                    key(slot.startEpochMillis, slot.endEpochMillis) {
                        val onRowClick = remember(slot, onSelectSlot) {
                            { onSelectSlot(slot) }
                        }
                        FreeSlotRow(
                            dayLabel = dayLabel,
                            slot = slot,
                            zone = zone,
                            timeFormatter = timeFormatter,
                            onClick = onRowClick
                        )
                        if (index < group.slots.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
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
    val formattedBounds = remember(slot.startEpochMillis, slot.endEpochMillis, zone, timeFormatter) {
        freeSlotFormatTime(slot.startEpochMillis, zone, timeFormatter) to
            freeSlotFormatTime(slot.endEpochMillis, zone, timeFormatter)
    }
    val timeRangeText = stringResource(
        R.string.free_slots_time_range,
        formattedBounds.first,
        formattedBounds.second
    )
    val durationText = formatSlotDuration(slot.durationMinutes)
    val rowA11y = stringResource(R.string.free_slots_slot_a11y, dayLabel, timeRangeText, durationText)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = SlotRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = rowA11y
            }
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Text(
            text = timeRangeText,
            style = SlotTimeRangeStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Surface(
            shape = DurationPillShape,
            color = PharosTheme.colors.accentSoft
        ) {
            Text(
                text = durationText,
                style = SlotDurationPillStyle,
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    horizontal = DurationPillHorizontalPadding,
                    vertical = DurationPillVerticalPadding
                )
            )
        }

        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(AddSlotIconSize)
        )
    }
}

@Composable
private fun formatSlotDuration(durationMinutes: Int): String {
    val parts = freeSlotDurationParts(durationMinutes)
    return when {
        parts.hours > 0 && parts.minutes > 0 ->
            stringResource(R.string.free_slots_duration_hours_minutes, parts.hours, parts.minutes)
        parts.hours > 0 ->
            stringResource(R.string.free_slots_duration_hours, parts.hours)
        else ->
            stringResource(R.string.free_slots_duration_minutes, parts.minutes)
    }
}

internal fun freeSlotDurationParts(durationMinutes: Int): FreeSlotDurationParts {
    val safeMinutes = durationMinutes.coerceAtLeast(0)
    return FreeSlotDurationParts(
        hours = safeMinutes / MINUTES_PER_HOUR,
        minutes = safeMinutes % MINUTES_PER_HOUR
    )
}

internal fun freeSlotDayRelation(date: LocalDate, today: LocalDate): FreeSlotDayRelation = when {
    date == today -> FreeSlotDayRelation.TODAY
    today != LocalDate.MAX && date == today.plusDays(1) -> FreeSlotDayRelation.TOMORROW
    else -> FreeSlotDayRelation.OTHER
}

internal fun freeSlotFormatHeaderDate(
    date: LocalDate,
    formatter: DateTimeFormatter,
    locale: Locale
): String = date.format(formatter).replaceFirstChar { ch ->
    if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
}

internal fun freeSlotFormatTime(
    epochMillis: Long,
    zone: ZoneId,
    formatter: DateTimeFormatter
): String = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalTime().format(formatter)

internal fun freeSlotGroupByDate(slots: List<FreeTimeSlot>): List<FreeSlotDayGroup> {
    if (slots.isEmpty()) return emptyList()
    if (slots.size == 1) return listOf(FreeSlotDayGroup(date = slots[0].date, slots = slots))
    val sorted = slots.sortedWith(
        compareBy<FreeTimeSlot> { it.date }
            .thenBy { it.startEpochMillis }
            .thenBy { it.endEpochMillis }
    )
    return sorted
        .groupBy { it.date }
        .entries
        .map { (date, daySlots) -> FreeSlotDayGroup(date = date, slots = daySlots) }
}

internal fun freeSlotMaxRangeDays(): Int = SEARCH_RANGE_OPTIONS_DAYS.last()

internal fun freeSlotCanExpandRange(selectedRangeDays: Int): Boolean =
    selectedRangeDays < SEARCH_RANGE_OPTIONS_DAYS.last()

internal fun freeSlotClampDurationMinutes(minutes: Int): Int =
    minutes.coerceIn(DURATION_OPTIONS_MINUTES.first(), DURATION_OPTIONS_MINUTES.last())

internal fun freeSlotClampRangeDays(days: Int): Int =
    days.coerceIn(SEARCH_RANGE_OPTIONS_DAYS.first(), SEARCH_RANGE_OPTIONS_DAYS.last())
