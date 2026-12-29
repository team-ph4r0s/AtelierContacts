package team.pharos.calendar.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val EVENT_EDITOR_NOTES_MIN_LINES = 3
private const val EVENT_EDITOR_NOTES_MAX_LINES = 6

private val EventEditorTopBarMinHeight = 64.dp
private val EventEditorCalendarDotSize = 10.dp
private val EventEditorReadOnlyBorderWidth = 0.5.dp
private val EventEditorTypeIconSize = 18.dp
private val EventEditorDateChipIconSize = 14.dp
private val EventEditorAttendeeRemoveIconSize = 16.dp

internal val EVENT_EDITOR_REMINDER_OFFSETS: List<Int?> = listOf(null, 0, 5, 10, 15, 30, 60, 1440)

internal fun eventEditorReminderOptions(selectedMinutes: Int?): List<Int?> {
    if (selectedMinutes == null || selectedMinutes < 0 || selectedMinutes in EVENT_EDITOR_REMINDER_OFFSETS) {
        return EVENT_EDITOR_REMINDER_OFFSETS
    }
    val sortedNumeric = (EVENT_EDITOR_REMINDER_OFFSETS.filterNotNull() + selectedMinutes)
        .distinct()
        .sorted()
    return listOf<Int?>(null) + sortedNumeric
}

internal fun LocalDate.toEventEditorUtcEpochMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun Long.toEventEditorUtcLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
internal fun eventEditorFilterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = PharosTheme.colors.accentSoft,
    selectedLabelColor = PharosTheme.colors.accentInk
)

@Composable
internal fun EventEditorTopBar(
    title: String,
    saveEnabled: Boolean,
    closeEnabled: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = EventEditorTopBarMinHeight)
                    .padding(horizontal = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    enabled = closeEnabled,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = PharosSpacing.xs)
                        .semantics { heading() }
                )
                Button(
                    onClick = onSave,
                    enabled = saveEnabled,
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .padding(end = PharosSpacing.xxs)
                ) {
                    Text(
                        text = stringResource(R.string.editor_action_save),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(thickness = EventEditorHairlineThickness, color = PharosTheme.colors.hairline)
        }
    }
}

@Composable
internal fun EventEditorReadOnlyBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = PharosTheme.colors.surfaceSubtle,
        shape = RoundedCornerShape(PharosCornerRadius.control),
        border = BorderStroke(EventEditorReadOnlyBorderWidth, PharosTheme.colors.hairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EventEditorLeadingIconSize)
            )
            Text(
                text = stringResource(R.string.editor_readonly_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun EventEditorTypeToggle(
    isTask: Boolean,
    enabled: Boolean,
    onSelectTask: (Boolean) -> Unit
) {
    val segmentColors = SegmentedButtonDefaults.colors(
        activeContainerColor = PharosTheme.colors.accentSoft,
        activeContentColor = PharosTheme.colors.accentInk
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = !isTask,
            onClick = { onSelectTask(false) },
            enabled = enabled,
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            colors = segmentColors,
            icon = { Icon(Icons.Rounded.Event, null, Modifier.size(EventEditorTypeIconSize)) },
            label = {
                Text(
                    text = stringResource(R.string.editor_type_event),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        )
        SegmentedButton(
            selected = isTask,
            onClick = { onSelectTask(true) },
            enabled = enabled,
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            colors = segmentColors,
            icon = { Icon(Icons.Rounded.TaskAlt, null, Modifier.size(EventEditorTypeIconSize)) },
            label = {
                Text(
                    text = stringResource(R.string.editor_type_task),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventEditorCalendarSection(
    calendars: List<CalendarDescriptor>,
    selectedCalendarId: String,
    enabled: Boolean,
    onSelectCalendar: (String) -> Unit
) {
    val chipColors = eventEditorFilterChipColors()
    PharosGroupedSection(title = stringResource(R.string.editor_section_calendar)) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            calendars.forEach { calendar ->
                FilterChip(
                    selected = calendar.id == selectedCalendarId,
                    onClick = {
                        if (enabled && calendar.id != selectedCalendarId) onSelectCalendar(calendar.id)
                    },
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    label = { Text(calendar.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(EventEditorCalendarDotSize)
                                .clip(CircleShape)
                                .background(Color(calendar.colorArgb))
                        )
                    },
                    colors = chipColors,
                    shape = RoundedCornerShape(PharosCornerRadius.chip)
                )
            }
        }
    }
}

@Composable
internal fun EventEditorScheduleSection(
    isAllDay: Boolean,
    startDateText: String,
    startTimeText: String?,
    endDateText: String,
    endTimeText: String?,
    enabled: Boolean,
    onToggleAllDay: (Boolean) -> Unit,
    onStartDateClick: () -> Unit,
    onStartTimeClick: () -> Unit,
    onEndDateClick: () -> Unit,
    onEndTimeClick: () -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.editor_section_schedule)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PharosSpacing.listRowMinHeight)
                .toggleable(
                    value = isAllDay,
                    enabled = enabled,
                    role = Role.Switch,
                    onValueChange = onToggleAllDay
                )
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EventEditorLeadingIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Text(
                text = stringResource(R.string.editor_all_day),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = isAllDay, enabled = enabled, onCheckedChange = null)
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)

        EventEditorScheduleEndpointRow(
            label = stringResource(R.string.editor_start_label),
            dateText = startDateText,
            timeText = startTimeText,
            enabled = enabled,
            onDateClick = onStartDateClick,
            onTimeClick = onStartTimeClick
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)

        EventEditorScheduleEndpointRow(
            label = stringResource(R.string.editor_end_label),
            dateText = endDateText,
            timeText = endTimeText,
            enabled = enabled,
            onDateClick = onEndDateClick,
            onTimeClick = onEndTimeClick
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventEditorScheduleEndpointRow(
    label: String,
    dateText: String,
    timeText: String?,
    enabled: Boolean,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.listRowMinHeight)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Surface(
                onClick = onDateClick,
                enabled = enabled,
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                color = PharosTheme.colors.surfaceSubtle,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarToday,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(EventEditorDateChipIconSize)
                    )
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = EVENT_EDITOR_TABULAR_NUMBERS
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (timeText != null) {
                Surface(
                    onClick = onTimeClick,
                    enabled = enabled,
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = PharosTheme.colors.surfaceSubtle,
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = timeText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = EVENT_EDITOR_TABULAR_NUMBERS
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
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
internal fun EventEditorRepeatRow(
    repeatSummary: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.editor_section_repeat)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PharosSpacing.listRowMinHeight)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Repeat,
                contentDescription = null,
                tint = if (repeatSummary.isNotEmpty()) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(EventEditorLeadingIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Text(
                text = repeatSummary.ifEmpty { stringResource(R.string.editor_repeat_none) },
                style = MaterialTheme.typography.bodyLarge,
                color = if (repeatSummary.isNotEmpty()) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (enabled) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(EventEditorTrailingChevronSize)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventEditorReminderSection(
    reminderMinutes: Int?,
    enabled: Boolean,
    onSelectReminder: (Int?) -> Unit
) {
    val reminderOptions = remember(reminderMinutes) { eventEditorReminderOptions(reminderMinutes) }
    val chipColors = eventEditorFilterChipColors()
    PharosGroupedSection(title = stringResource(R.string.editor_section_reminder)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.md, end = PharosSpacing.md, top = PharosSpacing.sm, bottom = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsNone,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EventEditorLeadingIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Text(
                text = eventEditorReminderLabel(reminderMinutes),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = EVENT_EDITOR_TABULAR_NUMBERS),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.md, end = PharosSpacing.md, bottom = PharosSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            reminderOptions.forEach { offset ->
                FilterChip(
                    selected = reminderMinutes == offset,
                    onClick = { if (enabled && reminderMinutes != offset) onSelectReminder(offset) },
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    label = {
                        Text(
                            text = eventEditorReminderLabel(offset),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFeatureSettings = EVENT_EDITOR_TABULAR_NUMBERS
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = chipColors,
                    shape = RoundedCornerShape(PharosCornerRadius.chip)
                )
            }
        }
    }
}

@Composable
internal fun EventEditorDetailsSection(
    location: String,
    description: String,
    enabled: Boolean,
    onLocationChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onLocationNext: () -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.editor_section_details)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            OutlinedTextField(
                value = location,
                onValueChange = onLocationChange,
                enabled = enabled,
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.LocationOn, null, Modifier.size(EventEditorLeadingIconSize)) },
                label = { Text(stringResource(R.string.editor_field_location_label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                placeholder = { Text(stringResource(R.string.editor_field_location_placeholder), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { onLocationNext() }),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description,
                onValueChange = onDescriptionChange,
                enabled = enabled,
                minLines = EVENT_EDITOR_NOTES_MIN_LINES,
                maxLines = EVENT_EDITOR_NOTES_MAX_LINES,
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Notes, null, Modifier.size(EventEditorLeadingIconSize)) },
                label = { Text(stringResource(R.string.editor_field_notes_label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                placeholder = { Text(stringResource(R.string.editor_field_notes_placeholder), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventEditorAttendeesSection(
    attendees: List<String>,
    attendeeInput: String,
    enabled: Boolean,
    isReadOnly: Boolean,
    onAttendeeInputChange: (String) -> Unit,
    onAddAttendee: () -> Unit,
    onRemoveAttendee: (String) -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.editor_section_attendees)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            if (!isReadOnly) {
                OutlinedTextField(
                    value = attendeeInput,
                    onValueChange = onAttendeeInputChange,
                    enabled = enabled,
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.PersonAdd, null, Modifier.size(EventEditorLeadingIconSize)) },
                    trailingIcon = {
                        IconButton(
                            onClick = onAddAttendee,
                            enabled = enabled && attendeeInput.isNotBlank(),
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.editor_attendee_add_cd))
                        }
                    },
                    placeholder = { Text(stringResource(R.string.editor_attendee_placeholder), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddAttendee() }),
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (attendees.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    attendees.forEach { attendee ->
                        InputChip(
                            selected = false,
                            onClick = { if (enabled) onRemoveAttendee(attendee) },
                            enabled = enabled,
                            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                            label = { Text(attendee, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            trailingIcon = if (!isReadOnly) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.editor_attendee_remove_cd, attendee),
                                        modifier = Modifier.size(EventEditorAttendeeRemoveIconSize)
                                    )
                                }
                            } else {
                                null
                            },
                            shape = RoundedCornerShape(PharosCornerRadius.chip)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun eventEditorReminderLabel(offsetMinutes: Int?): String = when {
    offsetMinutes == null || offsetMinutes < 0 -> stringResource(R.string.editor_reminder_none)
    offsetMinutes == 0 -> stringResource(R.string.editor_reminder_at_time)
    offsetMinutes < EVENT_EDITOR_MINUTES_PER_HOUR -> stringResource(R.string.editor_reminder_minutes, offsetMinutes)
    offsetMinutes % EVENT_EDITOR_MINUTES_PER_DAY == 0 ->
        stringResource(R.string.editor_reminder_days, offsetMinutes / EVENT_EDITOR_MINUTES_PER_DAY)
    offsetMinutes % EVENT_EDITOR_MINUTES_PER_HOUR == 0 ->
        stringResource(R.string.editor_reminder_hours, offsetMinutes / EVENT_EDITOR_MINUTES_PER_HOUR)
    else -> stringResource(R.string.editor_reminder_minutes, offsetMinutes)
}

@Composable
private fun EventEditorDialogActionButton(@StringRes labelRes: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)) {
        Text(
            text = stringResource(labelRes),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventEditorDatePickerDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialDate.toEventEditorUtcEpochMillis())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            EventEditorDialogActionButton(R.string.editor_action_confirm) {
                onConfirm(datePickerState.selectedDateMillis?.toEventEditorUtcLocalDate() ?: initialDate)
            }
        },
        dismissButton = { EventEditorDialogActionButton(R.string.editor_action_cancel, onDismiss) }
    ) {
        DatePicker(state = datePickerState, showModeToggle = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventEditorTimePickerDialog(
    title: String,
    initialTime: LocalTime,
    is24Hour: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialTime.hour,
        initialMinute = initialTime.minute,
        is24Hour = is24Hour
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                TimePicker(state = timePickerState)
            }
        },
        confirmButton = {
            EventEditorDialogActionButton(R.string.editor_action_confirm) {
                onConfirm(LocalTime.of(timePickerState.hour, timePickerState.minute))
            }
        },
        dismissButton = { EventEditorDialogActionButton(R.string.editor_action_cancel, onDismiss) }
    )
}
