package team.pharos.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import team.pharos.calendar.R
import team.pharos.calendar.core.ParsedRRule
import team.pharos.calendar.core.RRuleFreq
import team.pharos.calendar.core.RRuleWeekday
import team.pharos.calendar.core.formatRRule
import team.pharos.calendar.core.parseRRule
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

internal const val RECURRENCE_RULE_DAILY = "FREQ=DAILY"
internal const val RECURRENCE_RULE_WEEKDAYS = "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
internal const val RECURRENCE_RULE_WEEKLY = "FREQ=WEEKLY"
internal const val RECURRENCE_RULE_MONTHLY = "FREQ=MONTHLY"
internal const val RECURRENCE_RULE_YEARLY = "FREQ=YEARLY"

internal const val RECURRENCE_MIN_INTERVAL = 1
internal const val RECURRENCE_MAX_INTERVAL = 99
internal const val RECURRENCE_MIN_COUNT = 1
internal const val RECURRENCE_MAX_COUNT = 999
internal const val RECURRENCE_DEFAULT_COUNT = 10

private const val RECURRENCE_COUNT_MAX_DIGITS = 3
private const val RECURRENCE_END_OF_DAY_HOUR = 23
private const val RECURRENCE_END_OF_DAY_MINUTE = 59
private const val RECURRENCE_END_OF_DAY_SECOND = 59

private val RecurrenceWeekdayChipVisualSize = 36.dp
private val RecurrenceUntilIconSize = 16.dp

internal val RECURRENCE_ORDERED_WEEKDAYS: List<DayOfWeek> = listOf(
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY,
    DayOfWeek.SATURDAY,
    DayOfWeek.SUNDAY
)

private val RECURRENCE_STANDARD_PRESETS: List<Pair<String?, Int>> by lazy {
    listOf(
        null to R.string.editor_repeat_none,
        RECURRENCE_RULE_DAILY to R.string.editor_repeat_daily,
        RECURRENCE_RULE_WEEKDAYS to R.string.editor_repeat_weekdays,
        RECURRENCE_RULE_WEEKLY to R.string.editor_repeat_weekly,
        RECURRENCE_RULE_MONTHLY to R.string.editor_repeat_monthly,
        RECURRENCE_RULE_YEARLY to R.string.editor_repeat_yearly
    )
}

private val RECURRENCE_FREQ_OPTIONS: List<Pair<RRuleFreq, Int>> by lazy {
    listOf(
        RRuleFreq.DAILY to R.string.editor_repeat_freq_daily,
        RRuleFreq.WEEKLY to R.string.editor_repeat_freq_weekly,
        RRuleFreq.MONTHLY to R.string.editor_repeat_freq_monthly,
        RRuleFreq.YEARLY to R.string.editor_repeat_freq_yearly
    )
}

private val RECURRENCE_END_MODE_OPTIONS: List<Pair<RecurrenceEndMode, Int>> by lazy {
    listOf(
        RecurrenceEndMode.NEVER to R.string.editor_repeat_end_never,
        RecurrenceEndMode.COUNT to R.string.editor_repeat_end_count,
        RecurrenceEndMode.UNTIL to R.string.editor_repeat_end_until
    )
}

internal enum class RecurrenceEndMode {
    NEVER,
    COUNT,
    UNTIL
}

internal fun recurrenceResolveUntilDate(parsed: ParsedRRule?): LocalDate? = when {
    parsed == null -> null
    parsed.untilLocalDate != null -> parsed.untilLocalDate
    parsed.untilLocalDateTime != null -> parsed.untilLocalDateTime.toLocalDate()
    parsed.untilEpochMillis != null ->
        Instant.ofEpochMilli(parsed.untilEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
    else -> null
}

internal fun recurrenceMatchesPreset(parsed: ParsedRRule?, presetRRule: String?): Boolean {
    if (presetRRule == null) return parsed == null
    val target = parseRRule(presetRRule) ?: return false
    return parsed != null &&
        parsed.freq == target.freq &&
        parsed.interval == target.interval &&
        parsed.count == null &&
        recurrenceResolveUntilDate(parsed) == null &&
        parsed.byDay.map { it.dayOfWeek }.toSet() == target.byDay.map { it.dayOfWeek }.toSet() &&
        parsed.byMonthDay.isEmpty() &&
        parsed.byMonth.isEmpty() &&
        parsed.bySetPos.isEmpty()
}

internal fun recurrenceStartsInCustomMode(parsed: ParsedRRule?): Boolean {
    if (parsed == null) return false
    return !recurrenceMatchesPreset(parsed, RECURRENCE_RULE_DAILY) &&
        !recurrenceMatchesPreset(parsed, RECURRENCE_RULE_WEEKDAYS) &&
        !recurrenceMatchesPreset(parsed, RECURRENCE_RULE_WEEKLY) &&
        !recurrenceMatchesPreset(parsed, RECURRENCE_RULE_MONTHLY) &&
        !recurrenceMatchesPreset(parsed, RECURRENCE_RULE_YEARLY)
}

internal fun recurrenceResolveEndMode(parsed: ParsedRRule?): RecurrenceEndMode = when {
    parsed?.count != null -> RecurrenceEndMode.COUNT
    recurrenceResolveUntilDate(parsed) != null -> RecurrenceEndMode.UNTIL
    else -> RecurrenceEndMode.NEVER
}

internal fun recurrenceSanitizeCountInput(raw: String): String =
    raw.filter { it.isDigit() }.take(RECURRENCE_COUNT_MAX_DIGITS)

internal fun recurrenceToggleWeekday(current: Set<DayOfWeek>, day: DayOfWeek): Set<DayOfWeek> =
    if (day in current && current.size > 1) current - day else current + day

internal fun recurrenceBuildCustomRRule(
    freq: RRuleFreq,
    interval: Int,
    weekdays: Set<DayOfWeek>,
    endMode: RecurrenceEndMode,
    countText: String,
    untilDate: LocalDate,
    fallbackWeekday: DayOfWeek = DayOfWeek.MONDAY
): String {
    val safeInterval = interval.coerceIn(RECURRENCE_MIN_INTERVAL, RECURRENCE_MAX_INTERVAL)
    val count = if (endMode == RecurrenceEndMode.COUNT) {
        (countText.toIntOrNull() ?: RECURRENCE_DEFAULT_COUNT)
            .coerceIn(RECURRENCE_MIN_COUNT, RECURRENCE_MAX_COUNT)
    } else {
        null
    }
    val untilMillis = if (endMode == RecurrenceEndMode.UNTIL) {
        untilDate
            .atTime(RECURRENCE_END_OF_DAY_HOUR, RECURRENCE_END_OF_DAY_MINUTE, RECURRENCE_END_OF_DAY_SECOND)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
    } else {
        null
    }
    val byDay = if (freq == RRuleFreq.WEEKLY) {
        val effectiveDays = weekdays.ifEmpty { setOf(fallbackWeekday) }
        RECURRENCE_ORDERED_WEEKDAYS
            .filter { it in effectiveDays }
            .map { RRuleWeekday(ordinal = null, dayOfWeek = it) }
    } else {
        emptyList()
    }
    return formatRRule(
        ParsedRRule(
            freq = freq,
            interval = safeInterval,
            count = count,
            untilEpochMillis = untilMillis,
            byDay = byDay
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventRecurrencePickerSheet(
    currentRRule: String?,
    anchorDate: LocalDate,
    locale: Locale,
    dateFormatter: DateTimeFormatter,
    untilDateOverride: LocalDate,
    onPickUntilDate: (LocalDate, (LocalDate) -> Unit) -> Unit,
    onSelectRRule: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val parsedInitial = remember(currentRRule) { parseRRule(currentRRule) }

    var showCustom by remember(currentRRule) { mutableStateOf(recurrenceStartsInCustomMode(parsedInitial)) }
    var customFreq by remember(currentRRule) { mutableStateOf(parsedInitial?.freq ?: RRuleFreq.WEEKLY) }
    var customInterval by remember(currentRRule) {
        mutableIntStateOf(
            (parsedInitial?.interval ?: RECURRENCE_MIN_INTERVAL)
                .coerceIn(RECURRENCE_MIN_INTERVAL, RECURRENCE_MAX_INTERVAL)
        )
    }
    var customWeekdays by remember(currentRRule, anchorDate) {
        mutableStateOf(
            parsedInitial?.byDay
                ?.map { it.dayOfWeek }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
                ?: setOf(anchorDate.dayOfWeek)
        )
    }
    var endMode by remember(currentRRule) { mutableStateOf(recurrenceResolveEndMode(parsedInitial)) }
    var customCountText by remember(currentRRule) {
        mutableStateOf((parsedInitial?.count ?: RECURRENCE_DEFAULT_COUNT).toString())
    }
    var customUntilDate by remember(currentRRule) {
        mutableStateOf(recurrenceResolveUntilDate(parsedInitial) ?: untilDateOverride)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .padding(bottom = PharosSpacing.md)
        ) {
            Text(
                text = stringResource(R.string.editor_section_repeat),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(bottom = PharosSpacing.sm)
                    .semantics { heading() }
            )

            if (!showCustom) {
                RecurrencePresetsSection(
                    parsedInitial = parsedInitial,
                    onSelectPreset = onSelectRRule,
                    onOpenCustom = { showCustom = true }
                )
            } else {
                RecurrenceCustomSection(
                    customInterval = customInterval,
                    customFreq = customFreq,
                    customWeekdays = customWeekdays,
                    endMode = endMode,
                    customCountText = customCountText,
                    customUntilDate = customUntilDate,
                    locale = locale,
                    dateFormatter = dateFormatter,
                    onIntervalChange = { next ->
                        customInterval = next.coerceIn(RECURRENCE_MIN_INTERVAL, RECURRENCE_MAX_INTERVAL)
                    },
                    onFreqChange = { customFreq = it },
                    onToggleWeekday = { day ->
                        customWeekdays = recurrenceToggleWeekday(customWeekdays, day)
                    },
                    onEndModeChange = { endMode = it },
                    onCountTextChange = { raw -> customCountText = recurrenceSanitizeCountInput(raw) },
                    onRequestPickUntilDate = {
                        onPickUntilDate(customUntilDate) { picked -> customUntilDate = picked }
                    },
                    onCancelCustom = { showCustom = false },
                    onApplyCustom = {
                        onSelectRRule(
                            recurrenceBuildCustomRRule(
                                freq = customFreq,
                                interval = customInterval,
                                weekdays = customWeekdays,
                                endMode = endMode,
                                countText = customCountText,
                                untilDate = customUntilDate,
                                fallbackWeekday = anchorDate.dayOfWeek
                            )
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun RecurrencePresetsSection(
    parsedInitial: ParsedRRule?,
    onSelectPreset: (String?) -> Unit,
    onOpenCustom: () -> Unit
) {
    RECURRENCE_STANDARD_PRESETS.forEach { (presetRule, labelRes) ->
        val selected = recurrenceMatchesPreset(parsedInitial, presetRule)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PharosSpacing.listRowMinHeight)
                .clip(RoundedCornerShape(PharosCornerRadius.control))
                .clickable(role = Role.RadioButton) { onSelectPreset(presetRule) }
                .padding(horizontal = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(EventEditorLeadingIconSize)
                )
            }
        }
    }

    PharosInsetDivider(startIndent = PharosSpacing.sm)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.listRowMinHeight)
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .clickable(role = Role.Button) { onOpenCustom() }
            .padding(horizontal = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.editor_repeat_custom),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(EventEditorTrailingChevronSize)
        )
    }
}

@Composable
private fun RecurrenceCustomSection(
    customInterval: Int,
    customFreq: RRuleFreq,
    customWeekdays: Set<DayOfWeek>,
    endMode: RecurrenceEndMode,
    customCountText: String,
    customUntilDate: LocalDate,
    locale: Locale,
    dateFormatter: DateTimeFormatter,
    onIntervalChange: (Int) -> Unit,
    onFreqChange: (RRuleFreq) -> Unit,
    onToggleWeekday: (DayOfWeek) -> Unit,
    onEndModeChange: (RecurrenceEndMode) -> Unit,
    onCountTextChange: (String) -> Unit,
    onRequestPickUntilDate: () -> Unit,
    onCancelCustom: () -> Unit,
    onApplyCustom: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
        RecurrenceIntervalRow(interval = customInterval, onIntervalChange = onIntervalChange)
        RecurrenceFrequencyChips(selectedFreq = customFreq, onSelectFreq = onFreqChange)
        if (customFreq == RRuleFreq.WEEKLY) {
            RecurrenceWeekdayStrip(
                selectedWeekdays = customWeekdays,
                locale = locale,
                onToggleWeekday = onToggleWeekday
            )
        }
        RecurrenceEndSection(
            endMode = endMode,
            customCountText = customCountText,
            customUntilDate = customUntilDate,
            dateFormatter = dateFormatter,
            onSelectEndMode = onEndModeChange,
            onCountTextChange = onCountTextChange,
            onRequestPickUntilDate = onRequestPickUntilDate
        )
        RecurrenceCustomActionsRow(onCancel = onCancelCustom, onDone = onApplyCustom)
    }
}

@Composable
private fun RecurrenceIntervalRow(
    interval: Int,
    onIntervalChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.editor_repeat_interval_label),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            IconButton(
                onClick = { onIntervalChange(interval - 1) },
                enabled = interval > RECURRENCE_MIN_INTERVAL,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = stringResource(R.string.editor_repeat_decrease_interval_cd)
                )
            }
            Text(
                text = interval.toString(),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = EVENT_EDITOR_TABULAR_NUMBERS
                ),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = PharosSpacing.xs)
            )
            IconButton(
                onClick = { onIntervalChange(interval + 1) },
                enabled = interval < RECURRENCE_MAX_INTERVAL,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.editor_repeat_increase_interval_cd)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecurrenceFrequencyChips(
    selectedFreq: RRuleFreq,
    onSelectFreq: (RRuleFreq) -> Unit
) {
    val chipColors = eventEditorFilterChipColors()
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        RECURRENCE_FREQ_OPTIONS.forEach { (freq, labelRes) ->
            FilterChip(
                selected = selectedFreq == freq,
                onClick = { onSelectFreq(freq) },
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                label = {
                    Text(stringResource(labelRes), maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                colors = chipColors,
                shape = RoundedCornerShape(PharosCornerRadius.chip)
            )
        }
    }
}

@Composable
private fun RecurrenceWeekdayStrip(
    selectedWeekdays: Set<DayOfWeek>,
    locale: Locale,
    onToggleWeekday: (DayOfWeek) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        Text(
            text = stringResource(R.string.editor_repeat_weekdays_label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RECURRENCE_ORDERED_WEEKDAYS.forEach { day ->
                val selected = day in selectedWeekdays
                val shortLabel = day.getDisplayName(TextStyle.NARROW, locale)
                val fullName = day.getDisplayName(TextStyle.FULL, locale)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .clip(CircleShape)
                        .semantics { contentDescription = fullName }
                        .toggleable(
                            value = selected,
                            role = Role.Checkbox,
                            onValueChange = { onToggleWeekday(day) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(RecurrenceWeekdayChipVisualSize)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else PharosTheme.colors.surfaceSubtle
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = shortLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecurrenceEndSection(
    endMode: RecurrenceEndMode,
    customCountText: String,
    customUntilDate: LocalDate,
    dateFormatter: DateTimeFormatter,
    onSelectEndMode: (RecurrenceEndMode) -> Unit,
    onCountTextChange: (String) -> Unit,
    onRequestPickUntilDate: () -> Unit
) {
    val chipColors = eventEditorFilterChipColors()
    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        Text(
            text = stringResource(R.string.editor_repeat_ends_label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            RECURRENCE_END_MODE_OPTIONS.forEach { (mode, labelRes) ->
                FilterChip(
                    selected = endMode == mode,
                    onClick = { onSelectEndMode(mode) },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    label = {
                        Text(stringResource(labelRes), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    colors = chipColors,
                    shape = RoundedCornerShape(PharosCornerRadius.chip)
                )
            }
        }

        if (endMode == RecurrenceEndMode.COUNT) {
            OutlinedTextField(
                value = customCountText,
                onValueChange = onCountTextChange,
                singleLine = true,
                label = {
                    Text(
                        text = stringResource(R.string.editor_repeat_count_label),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (endMode == RecurrenceEndMode.UNTIL) {
            OutlinedButton(
                onClick = onRequestPickUntilDate,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(RecurrenceUntilIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = stringResource(
                        R.string.editor_repeat_until_date_label,
                        customUntilDate.format(dateFormatter)
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFeatureSettings = EVENT_EDITOR_TABULAR_NUMBERS
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecurrenceCustomActionsRow(
    onCancel: () -> Unit,
    onDone: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End)
    ) {
        TextButton(
            onClick = onCancel,
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.editor_action_cancel),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Button(
            onClick = onDone,
            shape = RoundedCornerShape(PharosCornerRadius.control),
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.editor_action_done),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
