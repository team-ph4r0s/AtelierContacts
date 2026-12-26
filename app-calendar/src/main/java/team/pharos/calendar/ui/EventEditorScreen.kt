package team.pharos.calendar.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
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
import androidx.core.os.ConfigurationCompat
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ParsedRRule
import team.pharos.calendar.core.RRuleFreq
import team.pharos.calendar.core.RRuleWeekday
import team.pharos.calendar.core.formatRRule
import team.pharos.calendar.core.humanSummary
import team.pharos.calendar.core.parseRRule
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val DEFAULT_LOCAL_CALENDAR_ID = "local:1"
private const val DEFAULT_LOCAL_CALENDAR_COLOR_ARGB: Int = 0xFF0F766E.toInt()
private const val DEFAULT_DURATION_HOURS = 1L
private const val MIN_SHIFT_DURATION_MINUTES = 30L
private const val FALLBACK_START_HOUR = 9
private const val MAX_START_MINUTE_OF_DAY = 1439
private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = 1440
private const val MIN_RECURRENCE_INTERVAL = 1
private const val MAX_RECURRENCE_INTERVAL = 99
private const val MIN_RECURRENCE_COUNT = 1
private const val MAX_RECURRENCE_COUNT = 999
private const val DEFAULT_RECURRENCE_COUNT = 10
private const val DEFAULT_UNTIL_DAYS_AHEAD = 30L
private const val END_OF_DAY_HOUR = 23
private const val END_OF_DAY_MINUTE = 59
private const val END_OF_DAY_SECOND = 59
private const val TABULAR_NUMBERS = "tnum"
private const val RRULE_DAILY = "FREQ=DAILY"
private const val RRULE_WEEKDAYS = "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
private const val RRULE_WEEKLY = "FREQ=WEEKLY"
private const val RRULE_MONTHLY = "FREQ=MONTHLY"
private const val RRULE_YEARLY = "FREQ=YEARLY"
private const val NOTES_MIN_LINES = 3
private const val NOTES_MAX_LINES = 6

private val TopBarMinHeight = 64.dp
private val HairlineThickness = 0.5.dp
private val CalendarDotSize = 10.dp
private val LeadingIconSize = 20.dp
private val TrailingChevronSize = 20.dp
private val WeekdayChipVisualSize = 36.dp
private val ReadOnlyBorderWidth = 0.5.dp

private val ORDERED_WEEKDAYS = listOf(
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY,
    DayOfWeek.SATURDAY,
    DayOfWeek.SUNDAY
)

private val REMINDER_OFFSETS: List<Int?> = listOf(null, 0, 5, 10, 15, 30, 60, 1440)

private enum class ActiveDateTarget {
    START,
    END,
    RECURRENCE_UNTIL
}

private enum class ActiveTimeTarget {
    START,
    END
}

private enum class RecurrenceEndMode {
    NEVER,
    COUNT,
    UNTIL
}

private data class EditorSnapshot(
    val isTask: Boolean,
    val title: String,
    val calendarId: String,
    val isAllDay: Boolean,
    val startDate: LocalDate,
    val startTime: LocalTime,
    val endDate: LocalDate,
    val endTime: LocalTime,
    val rrule: String?,
    val reminderMinutes: Int?,
    val location: String,
    val description: String,
    val attendees: List<String>
)

private data class InitialSchedule(
    val isAllDay: Boolean,
    val startDate: LocalDate,
    val startTime: LocalTime,
    val endDate: LocalDate,
    val endTime: LocalTime
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EventEditorScreen(
    initialEvent: CalendarEvent?,
    initialDate: LocalDate,
    initialStartMinutes: Int?,
    calendars: List<CalendarDescriptor>,
    defaultReminderMinutes: Int,
    onSave: (CalendarEvent) -> Unit,
    onDelete: ((CalendarEvent) -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val focusManager = LocalFocusManager.current
    val haptics = rememberPharosHaptics()
    val displayZone = remember { ZoneId.systemDefault() }
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }

    val dateFormatter = remember(locale) {
        DateTimeFormatter.ofPattern(if (isRu) "EEE, d MMM yyyy" else "EEE, MMM d, yyyy", locale)
    }
    val compactDateFormatter = remember(locale) {
        DateTimeFormatter.ofPattern(if (isRu) "dd.MM.yyyy" else "MMM d, yyyy", locale)
    }
    val timeFormatter = remember(locale, is24Hour) {
        DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale)
    }

    val isReadOnly = initialEvent != null && initialEvent.source != CalendarSource.LOCAL
    val isEditing = initialEvent != null && initialEvent.id.isNotEmpty()
    val canDelete = isEditing && initialEvent?.source == CalendarSource.LOCAL && onDelete != null

    val defaultCalendarName = stringResource(R.string.editor_default_calendar_name)
    val fallbackLocalCalendar = remember(defaultCalendarName) {
        CalendarDescriptor(
            id = DEFAULT_LOCAL_CALENDAR_ID,
            name = defaultCalendarName,
            colorArgb = DEFAULT_LOCAL_CALENDAR_COLOR_ARGB,
            source = CalendarSource.LOCAL,
            isWritable = true,
            isVisible = true,
            isDefault = true,
            localId = 1L
        )
    }

    val writableLocalCalendars = remember(calendars, fallbackLocalCalendar) {
        calendars
            .filter { it.source == CalendarSource.LOCAL && it.isWritable }
            .ifEmpty { listOf(fallbackLocalCalendar) }
    }

    val displayCalendars = remember(initialEvent, calendars, writableLocalCalendars, defaultCalendarName) {
        if (isReadOnly && initialEvent != null) {
            val matching = calendars.find { it.id == initialEvent.calendarId }
            listOf(
                matching ?: CalendarDescriptor(
                    id = initialEvent.calendarId,
                    name = defaultCalendarName,
                    colorArgb = initialEvent.colorArgb,
                    source = initialEvent.source,
                    isWritable = false,
                    isVisible = true,
                    isDefault = false
                )
            )
        } else {
            writableLocalCalendars
        }
    }

    val sessionKey = remember(initialEvent?.id, initialEvent?.uid, initialDate, initialStartMinutes) {
        initialEvent?.let { "${it.id}:${it.uid}" } ?: "new:$initialDate:${initialStartMinutes ?: -1}"
    }

    val initialSchedule = remember(sessionKey, displayZone) {
        computeInitialSchedule(
            initialEvent = initialEvent,
            initialDate = initialDate,
            initialStartMinutes = initialStartMinutes,
            displayZone = displayZone
        )
    }

    val initialCalendarId = remember(sessionKey, displayCalendars) {
        val requestedId = initialEvent?.calendarId
        when {
            requestedId != null && displayCalendars.any { it.id == requestedId } -> requestedId
            else -> (displayCalendars.find { it.isDefault } ?: displayCalendars.first()).id
        }
    }

    val initialReminder = remember(sessionKey, defaultReminderMinutes) {
        initialEvent?.reminderMinutes ?: defaultReminderMinutes.takeIf { it >= 0 }
    }

    val initialSnapshot = remember(sessionKey, initialSchedule, initialCalendarId, initialReminder) {
        EditorSnapshot(
            isTask = initialEvent?.isTask ?: false,
            title = initialEvent?.title.orEmpty(),
            calendarId = initialCalendarId,
            isAllDay = initialSchedule.isAllDay,
            startDate = initialSchedule.startDate,
            startTime = initialSchedule.startTime,
            endDate = initialSchedule.endDate,
            endTime = initialSchedule.endTime,
            rrule = initialEvent?.rrule?.trim()?.takeIf { it.isNotEmpty() },
            reminderMinutes = initialReminder,
            location = initialEvent?.location.orEmpty(),
            description = initialEvent?.description.orEmpty(),
            attendees = initialEvent?.attendees.orEmpty()
        )
    }

    var isTask by remember(sessionKey) { mutableStateOf(initialSnapshot.isTask) }
    var title by remember(sessionKey) { mutableStateOf(initialSnapshot.title) }
    var titleError by remember(sessionKey) { mutableStateOf(false) }
    var selectedCalendarId by remember(sessionKey) { mutableStateOf(initialSnapshot.calendarId) }
    var isAllDay by remember(sessionKey) { mutableStateOf(initialSnapshot.isAllDay) }
    var startDate by remember(sessionKey) { mutableStateOf(initialSnapshot.startDate) }
    var startTime by remember(sessionKey) { mutableStateOf(initialSnapshot.startTime) }
    var endDate by remember(sessionKey) { mutableStateOf(initialSnapshot.endDate) }
    var endTime by remember(sessionKey) { mutableStateOf(initialSnapshot.endTime) }
    var rrule by remember(sessionKey) { mutableStateOf(initialSnapshot.rrule) }
    var reminderMinutes by remember(sessionKey) { mutableStateOf(initialSnapshot.reminderMinutes) }
    var location by remember(sessionKey) { mutableStateOf(initialSnapshot.location) }
    var description by remember(sessionKey) { mutableStateOf(initialSnapshot.description) }
    var attendees by remember(sessionKey) { mutableStateOf(initialSnapshot.attendees) }
    var attendeeInput by remember(sessionKey) { mutableStateOf("") }

    var showDiscardDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showRecurrenceSheet by remember { mutableStateOf(false) }
    var activeDateTarget by remember { mutableStateOf<ActiveDateTarget?>(null) }
    var activeTimeTarget by remember { mutableStateOf<ActiveTimeTarget?>(null) }
    var customUntilDateDraft by remember(sessionKey) { mutableStateOf(initialSchedule.startDate.plusDays(DEFAULT_UNTIL_DAYS_AHEAD)) }
    var onCustomUntilPicked by remember { mutableStateOf<((LocalDate) -> Unit)?>(null) }

    val titleFocusRequester = remember { FocusRequester() }
    LaunchedEffect(sessionKey, isEditing, isReadOnly) {
        if (!isEditing && !isReadOnly) {
            runCatching { titleFocusRequester.requestFocus() }
        }
    }

    val currentSnapshot = EditorSnapshot(
        isTask = isTask,
        title = title,
        calendarId = selectedCalendarId,
        isAllDay = isAllDay,
        startDate = startDate,
        startTime = startTime,
        endDate = endDate,
        endTime = endTime,
        rrule = rrule,
        reminderMinutes = reminderMinutes,
        location = location,
        description = description,
        attendees = attendees
    )
    val hasUnsavedChanges = !isReadOnly && (currentSnapshot != initialSnapshot || attendeeInput.isNotBlank())

    val requestClose = {
        if (hasUnsavedChanges) {
            showDiscardDialog = true
        } else {
            onDismiss()
        }
    }

    BackHandler(enabled = true) {
        requestClose()
    }

    val applyStartChange: (LocalDate, LocalTime) -> Unit = { newStartDate, newStartTime ->
        if (isAllDay) {
            startDate = newStartDate
            if (endDate.isBefore(newStartDate)) {
                endDate = newStartDate
            }
        } else {
            val oldStart = LocalDateTime.of(startDate, startTime)
            val oldEnd = LocalDateTime.of(endDate, endTime)
            val previousDuration = Duration.between(oldStart, oldEnd)
                .takeIf { !it.isNegative && !it.isZero }
                ?: Duration.ofMinutes(MIN_SHIFT_DURATION_MINUTES)
            val newStart = LocalDateTime.of(newStartDate, newStartTime)
            startDate = newStartDate
            startTime = newStartTime
            if (newStart.isAfter(oldEnd)) {
                val shiftedEnd = newStart.plus(previousDuration)
                endDate = shiftedEnd.toLocalDate()
                endTime = shiftedEnd.toLocalTime()
            }
        }
    }

    val applyEndChange: (LocalDate, LocalTime) -> Unit = { newEndDate, newEndTime ->
        if (isAllDay) {
            endDate = if (newEndDate.isBefore(startDate)) startDate else newEndDate
        } else {
            val currentStart = LocalDateTime.of(startDate, startTime)
            val proposedEnd = LocalDateTime.of(newEndDate, newEndTime)
            if (proposedEnd.isBefore(currentStart)) {
                endDate = startDate
                endTime = startTime
            } else {
                endDate = newEndDate
                endTime = newEndTime
            }
        }
    }

    val addAttendee: () -> Unit = {
        val candidate = attendeeInput.trim()
        if (candidate.isNotEmpty()) {
            val exists = attendees.any { it.equals(candidate, ignoreCase = true) }
            if (!exists) {
                haptics.tick()
                attendees = attendees + candidate
            }
            attendeeInput = ""
        }
    }

    val selectedCalendar = displayCalendars.find { it.id == selectedCalendarId } ?: displayCalendars.first()

    val saveEvent: () -> Unit = {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) {
            haptics.warning()
            titleError = true
            runCatching { titleFocusRequester.requestFocus() }
        } else {
            val startMillis: Long
            val endMillis: Long
            val timeZoneId: String

            if (isAllDay) {
                val normalizedEndDate = if (endDate.isBefore(startDate)) startDate else endDate
                startMillis = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                endMillis = normalizedEndDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                timeZoneId = "UTC"
            } else {
                val startDt = LocalDateTime.of(startDate, startTime)
                val endDt = LocalDateTime.of(endDate, endTime).let { if (it.isBefore(startDt)) startDt else it }
                startMillis = startDt.atZone(displayZone).toInstant().toEpochMilli()
                endMillis = endDt.atZone(displayZone).toInstant().toEpochMilli()
                timeZoneId = if (initialEvent != null && !initialEvent.isAllDay && initialEvent.timeZoneId.isNotBlank()) {
                    initialEvent.timeZoneId
                } else {
                    displayZone.id
                }
            }

            val eventToSave = CalendarEvent(
                id = initialEvent?.id.orEmpty(),
                uid = initialEvent?.uid?.takeIf { it.isNotBlank() } ?: "${UUID.randomUUID()}@pharos.local",
                calendarId = selectedCalendar.id,
                title = trimmedTitle,
                description = description.trim(),
                location = location.trim(),
                startEpochMillis = startMillis,
                endEpochMillis = endMillis,
                timeZoneId = timeZoneId,
                isAllDay = isAllDay,
                rrule = rrule?.trim()?.takeIf { it.isNotEmpty() },
                exdates = initialEvent?.exdates.orEmpty(),
                rdates = initialEvent?.rdates.orEmpty(),
                reminderMinutes = reminderMinutes,
                isTask = isTask,
                isCompleted = initialEvent?.isCompleted ?: false,
                attendees = attendees.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) },
                linkedNoteId = initialEvent?.linkedNoteId,
                colorArgb = selectedCalendar.colorArgb,
                source = initialEvent?.source ?: CalendarSource.LOCAL
            )
            onSave(eventToSave)
        }
    }

    val topBarTitle = stringResource(
        when {
            isEditing && isTask -> R.string.editor_title_edit_task
            isEditing -> R.string.editor_title_edit_event
            isTask -> R.string.editor_title_new_task
            else -> R.string.editor_title_new_event
        }
    )

    val repeatSummary = remember(rrule, isRu) {
        humanSummary(rrule, isRu)
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            EditorTopBar(
                title = topBarTitle,
                saveEnabled = !isReadOnly,
                onClose = requestClose,
                onSave = saveEvent
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                if (isReadOnly) {
                    ReadOnlyNoticeBanner()
                }

                TypeSegmentedToggle(
                    isTask = isTask,
                    enabled = !isReadOnly,
                    onSelectTask = { nextIsTask ->
                        if (nextIsTask != isTask) {
                            haptics.tick()
                            isTask = nextIsTask
                        }
                    }
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { value ->
                        title = value
                        if (titleError && value.isNotBlank()) {
                            titleError = false
                        }
                    },
                    enabled = !isReadOnly,
                    singleLine = false,
                    maxLines = 3,
                    isError = titleError,
                    label = { Text(stringResource(R.string.editor_field_title_label)) },
                    placeholder = { Text(stringResource(R.string.editor_field_title_placeholder)) },
                    supportingText = if (titleError) {
                        { Text(stringResource(R.string.editor_title_required)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    ),
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(titleFocusRequester)
                )

                PharosGroupedSection(title = stringResource(R.string.editor_section_calendar)) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        displayCalendars.forEach { calendar ->
                            val selected = calendar.id == selectedCalendarId
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (!isReadOnly && calendar.id != selectedCalendarId) {
                                        haptics.tick()
                                        selectedCalendarId = calendar.id
                                    }
                                },
                                enabled = !isReadOnly,
                                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                                label = {
                                    Text(
                                        text = calendar.name,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(CalendarDotSize)
                                            .clip(CircleShape)
                                            .background(Color(calendar.colorArgb))
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PharosTheme.colors.accentSoft,
                                    selectedLabelColor = PharosTheme.colors.accentInk
                                ),
                                shape = RoundedCornerShape(PharosCornerRadius.chip)
                            )
                        }
                    }
                }

                PharosGroupedSection(title = stringResource(R.string.editor_section_schedule)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PharosSpacing.listRowMinHeight)
                            .clickable(enabled = !isReadOnly) {
                                haptics.tick()
                                val nextAllDay = !isAllDay
                                isAllDay = nextAllDay
                                if (nextAllDay) {
                                    if (endDate.isBefore(startDate)) endDate = startDate
                                } else {
                                    val startDt = LocalDateTime.of(startDate, startTime)
                                    val endDt = LocalDateTime.of(endDate, endTime)
                                    if (endDt.isBefore(startDt)) {
                                        val shifted = startDt.plusHours(DEFAULT_DURATION_HOURS)
                                        endDate = shifted.toLocalDate()
                                        endTime = shifted.toLocalTime()
                                    }
                                }
                            }
                            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(LeadingIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.sm))
                        Text(
                            text = stringResource(R.string.editor_all_day),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = isAllDay,
                            enabled = !isReadOnly,
                            onCheckedChange = { checked ->
                                haptics.tick()
                                isAllDay = checked
                                if (checked) {
                                    if (endDate.isBefore(startDate)) endDate = startDate
                                } else {
                                    val startDt = LocalDateTime.of(startDate, startTime)
                                    val endDt = LocalDateTime.of(endDate, endTime)
                                    if (endDt.isBefore(startDt)) {
                                        val shifted = startDt.plusHours(DEFAULT_DURATION_HOURS)
                                        endDate = shifted.toLocalDate()
                                        endTime = shifted.toLocalTime()
                                    }
                                }
                            }
                        )
                    }

                    PharosInsetDivider(startIndent = PharosSpacing.md)

                    ScheduleEndpointRow(
                        label = stringResource(R.string.editor_start_label),
                        dateText = startDate.format(dateFormatter),
                        timeText = if (isAllDay) null else startTime.format(timeFormatter),
                        enabled = !isReadOnly,
                        onDateClick = { activeDateTarget = ActiveDateTarget.START },
                        onTimeClick = { activeTimeTarget = ActiveTimeTarget.START }
                    )

                    PharosInsetDivider(startIndent = PharosSpacing.md)

                    ScheduleEndpointRow(
                        label = stringResource(R.string.editor_end_label),
                        dateText = endDate.format(dateFormatter),
                        timeText = if (isAllDay) null else endTime.format(timeFormatter),
                        enabled = !isReadOnly,
                        onDateClick = { activeDateTarget = ActiveDateTarget.END },
                        onTimeClick = { activeTimeTarget = ActiveTimeTarget.END }
                    )
                }

                PharosGroupedSection(title = stringResource(R.string.editor_section_repeat)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PharosSpacing.listRowMinHeight)
                            .clickable(enabled = !isReadOnly, role = Role.Button) {
                                showRecurrenceSheet = true
                            }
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
                            modifier = Modifier.size(LeadingIconSize)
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
                        if (!isReadOnly) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(TrailingChevronSize)
                            )
                        }
                    }
                }

                PharosGroupedSection(title = stringResource(R.string.editor_section_reminder)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PharosSpacing.md,
                                end = PharosSpacing.md,
                                top = PharosSpacing.sm,
                                bottom = PharosSpacing.xs
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsNone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(LeadingIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.sm))
                        Text(
                            text = reminderLabel(reminderMinutes),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFeatureSettings = TABULAR_NUMBERS
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PharosSpacing.md,
                                end = PharosSpacing.md,
                                bottom = PharosSpacing.sm
                            ),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        REMINDER_OFFSETS.forEach { offset ->
                            val selected = reminderMinutes == offset
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (!isReadOnly && reminderMinutes != offset) {
                                        haptics.tick()
                                        reminderMinutes = offset
                                    }
                                },
                                enabled = !isReadOnly,
                                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                                label = {
                                    Text(
                                        text = reminderLabel(offset),
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFeatureSettings = TABULAR_NUMBERS
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PharosTheme.colors.accentSoft,
                                    selectedLabelColor = PharosTheme.colors.accentInk
                                ),
                                shape = RoundedCornerShape(PharosCornerRadius.chip)
                            )
                        }
                    }
                }

                PharosGroupedSection(title = stringResource(R.string.editor_section_details)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PharosSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                    ) {
                        OutlinedTextField(
                            value = location,
                            onValueChange = { location = it },
                            enabled = !isReadOnly,
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    modifier = Modifier.size(LeadingIconSize)
                                )
                            },
                            label = { Text(stringResource(R.string.editor_field_location_label)) },
                            placeholder = { Text(stringResource(R.string.editor_field_location_placeholder)) },
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            enabled = !isReadOnly,
                            minLines = NOTES_MIN_LINES,
                            maxLines = NOTES_MAX_LINES,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Notes,
                                    contentDescription = null,
                                    modifier = Modifier.size(LeadingIconSize)
                                )
                            },
                            label = { Text(stringResource(R.string.editor_field_notes_label)) },
                            placeholder = { Text(stringResource(R.string.editor_field_notes_placeholder)) },
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Default
                            ),
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                PharosGroupedSection(title = stringResource(R.string.editor_section_attendees)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PharosSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                    ) {
                        if (!isReadOnly) {
                            OutlinedTextField(
                                value = attendeeInput,
                                onValueChange = { attendeeInput = it },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.PersonAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(LeadingIconSize)
                                    )
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = addAttendee,
                                        enabled = attendeeInput.isNotBlank(),
                                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = stringResource(R.string.editor_attendee_add_cd)
                                        )
                                    }
                                },
                                placeholder = { Text(stringResource(R.string.editor_attendee_placeholder)) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Email,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { addAttendee() }
                                ),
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
                                        onClick = {
                                            if (!isReadOnly) {
                                                haptics.tick()
                                                attendees = attendees.filterNot { it == attendee }
                                            }
                                        },
                                        enabled = !isReadOnly,
                                        modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                                        label = {
                                            Text(
                                                text = attendee,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        trailingIcon = if (!isReadOnly) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = stringResource(
                                                        R.string.editor_attendee_remove_cd,
                                                        attendee
                                                    ),
                                                    modifier = Modifier.size(16.dp)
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

                if (canDelete) {
                    Spacer(modifier = Modifier.height(PharosSpacing.xxs))
                    OutlinedButton(
                        onClick = { showDeleteDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = PharosTheme.colors.danger
                        ),
                        border = BorderStroke(HairlineThickness, PharosTheme.colors.danger.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(LeadingIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        Text(
                            text = stringResource(
                                if (isTask) R.string.editor_delete_task else R.string.editor_delete_event
                            ),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(PharosSpacing.lg))
            }
        }
    }

    val currentDateTarget = activeDateTarget
    if (currentDateTarget != null) {
        val initialPickerDate = when (currentDateTarget) {
            ActiveDateTarget.START -> startDate
            ActiveDateTarget.END -> endDate
            ActiveDateTarget.RECURRENCE_UNTIL -> customUntilDateDraft
        }
        EditorDatePickerDialog(
            initialDate = initialPickerDate,
            onDismiss = { activeDateTarget = null },
            onConfirm = { picked ->
                when (currentDateTarget) {
                    ActiveDateTarget.START -> applyStartChange(picked, startTime)
                    ActiveDateTarget.END -> applyEndChange(picked, endTime)
                    ActiveDateTarget.RECURRENCE_UNTIL -> {
                        customUntilDateDraft = picked
                        onCustomUntilPicked?.invoke(picked)
                    }
                }
                activeDateTarget = null
            }
        )
    }

    val currentTimeTarget = activeTimeTarget
    if (currentTimeTarget != null) {
        val initialPickerTime = when (currentTimeTarget) {
            ActiveTimeTarget.START -> startTime
            ActiveTimeTarget.END -> endTime
        }
        EditorTimePickerDialog(
            title = stringResource(
                if (currentTimeTarget == ActiveTimeTarget.START) {
                    R.string.editor_pick_start_time_title
                } else {
                    R.string.editor_pick_end_time_title
                }
            ),
            initialTime = initialPickerTime,
            is24Hour = is24Hour,
            onDismiss = { activeTimeTarget = null },
            onConfirm = { picked ->
                when (currentTimeTarget) {
                    ActiveTimeTarget.START -> applyStartChange(startDate, picked)
                    ActiveTimeTarget.END -> applyEndChange(endDate, picked)
                }
                activeTimeTarget = null
            }
        )
    }

    if (showRecurrenceSheet) {
        RecurrencePickerSheet(
            currentRRule = rrule,
            anchorDate = startDate,
            locale = locale,
            dateFormatter = compactDateFormatter,
            untilDateOverride = customUntilDateDraft,
            onPickUntilDate = { initialUntil, onPicked ->
                customUntilDateDraft = initialUntil
                onCustomUntilPicked = onPicked
                activeDateTarget = ActiveDateTarget.RECURRENCE_UNTIL
            },
            onSelectRRule = { newRule ->
                haptics.tick()
                rrule = newRule
                showRecurrenceSheet = false
            },
            onDismiss = { showRecurrenceSheet = false }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.editor_discard_dialog_title),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.editor_discard_dialog_message),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.editor_action_discard),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.editor_action_keep_editing),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }

    if (showDeleteDialog && initialEvent != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.editor_delete_dialog_title),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.editor_delete_dialog_message),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete(initialEvent)
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.editor_action_delete),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.editor_action_cancel),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }
}

@Composable
private fun EditorTopBar(
    title: String,
    saveEnabled: Boolean,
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TopBarMinHeight)
                    .padding(horizontal = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close)
                    )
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

            HorizontalDivider(
                thickness = HairlineThickness,
                color = PharosTheme.colors.hairline
            )
        }
    }
}

@Composable
private fun ReadOnlyNoticeBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = PharosTheme.colors.surfaceSubtle,
        shape = RoundedCornerShape(PharosCornerRadius.control),
        border = BorderStroke(ReadOnlyBorderWidth, PharosTheme.colors.hairline)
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
                modifier = Modifier.size(LeadingIconSize)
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
private fun TypeSegmentedToggle(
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
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            colors = segmentColors,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Event,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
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
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            colors = segmentColors,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.TaskAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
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
private fun ScheduleEndpointRow(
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
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = TABULAR_NUMBERS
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
                                fontFeatureSettings = TABULAR_NUMBERS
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorDatePickerDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialDate.toEditorUtcEpochMillis()
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val chosen = datePickerState.selectedDateMillis?.toEditorUtcLocalDate() ?: initialDate
                    onConfirm(chosen)
                },
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.editor_action_confirm),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.editor_action_cancel),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    ) {
        DatePicker(
            state = datePickerState,
            showModeToggle = true
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorTimePickerDialog(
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
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                TimePicker(state = timePickerState)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(LocalTime.of(timePickerState.hour, timePickerState.minute))
                },
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.editor_action_confirm),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.editor_action_cancel),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RecurrencePickerSheet(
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

    val isPresetMatch: (String?) -> Boolean = { preset ->
        if (preset == null) {
            parsedInitial == null
        } else {
            val target = parseRRule(preset)
            parsedInitial != null && target != null &&
                parsedInitial.freq == target.freq &&
                parsedInitial.interval == target.interval &&
                parsedInitial.count == null &&
                parsedInitial.untilEpochMillis == null &&
                parsedInitial.byDay.map { it.dayOfWeek }.toSet() == target.byDay.map { it.dayOfWeek }.toSet() &&
                parsedInitial.byMonthDay.isEmpty() &&
                parsedInitial.byMonth.isEmpty()
        }
    }

    val startsInCustom = remember(currentRRule) {
        parsedInitial != null &&
            !isPresetMatch(RRULE_DAILY) &&
            !isPresetMatch(RRULE_WEEKDAYS) &&
            !isPresetMatch(RRULE_WEEKLY) &&
            !isPresetMatch(RRULE_MONTHLY) &&
            !isPresetMatch(RRULE_YEARLY)
    }

    var showCustom by remember { mutableStateOf(startsInCustom) }
    var customFreq by remember { mutableStateOf(parsedInitial?.freq ?: RRuleFreq.WEEKLY) }
    var customInterval by remember {
        mutableIntStateOf((parsedInitial?.interval ?: 1).coerceIn(MIN_RECURRENCE_INTERVAL, MAX_RECURRENCE_INTERVAL))
    }
    var customWeekdays by remember {
        mutableStateOf(
            parsedInitial?.byDay
                ?.map { it.dayOfWeek }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
                ?: setOf(anchorDate.dayOfWeek)
        )
    }
    var endMode by remember {
        mutableStateOf(
            when {
                parsedInitial?.count != null -> RecurrenceEndMode.COUNT
                parsedInitial?.untilEpochMillis != null -> RecurrenceEndMode.UNTIL
                else -> RecurrenceEndMode.NEVER
            }
        )
    }
    var customCountText by remember {
        mutableStateOf((parsedInitial?.count ?: DEFAULT_RECURRENCE_COUNT).toString())
    }
    var customUntilDate by remember {
        mutableStateOf(
            parsedInitial?.untilEpochMillis?.let {
                Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
            } ?: untilDateOverride
        )
    }

    val presets = listOf(
        null to R.string.editor_repeat_none,
        RRULE_DAILY to R.string.editor_repeat_daily,
        RRULE_WEEKDAYS to R.string.editor_repeat_weekdays,
        RRULE_WEEKLY to R.string.editor_repeat_weekly,
        RRULE_MONTHLY to R.string.editor_repeat_monthly,
        RRULE_YEARLY to R.string.editor_repeat_yearly
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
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
                modifier = Modifier
                    .padding(bottom = PharosSpacing.sm)
                    .semantics { heading() }
            )

            if (!showCustom) {
                presets.forEach { (presetRule, labelRes) ->
                    val selected = isPresetMatch(presetRule)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PharosSpacing.listRowMinHeight)
                            .clip(RoundedCornerShape(PharosCornerRadius.control))
                            .clickable(role = Role.RadioButton) { onSelectRRule(presetRule) }
                            .padding(horizontal = PharosSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(LeadingIconSize)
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
                        .clickable(role = Role.Button) { showCustom = true }
                        .padding(horizontal = PharosSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.editor_repeat_custom),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(TrailingChevronSize)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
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
                                onClick = {
                                    customInterval = (customInterval - 1).coerceAtLeast(MIN_RECURRENCE_INTERVAL)
                                },
                                enabled = customInterval > MIN_RECURRENCE_INTERVAL,
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Remove,
                                    contentDescription = stringResource(R.string.editor_repeat_decrease_interval_cd)
                                )
                            }
                            Text(
                                text = customInterval.toString(),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFeatureSettings = TABULAR_NUMBERS
                                ),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = PharosSpacing.xs)
                            )
                            IconButton(
                                onClick = {
                                    customInterval = (customInterval + 1).coerceAtMost(MAX_RECURRENCE_INTERVAL)
                                },
                                enabled = customInterval < MAX_RECURRENCE_INTERVAL,
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.editor_repeat_increase_interval_cd)
                                )
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        listOf(
                            RRuleFreq.DAILY to R.string.editor_repeat_freq_daily,
                            RRuleFreq.WEEKLY to R.string.editor_repeat_freq_weekly,
                            RRuleFreq.MONTHLY to R.string.editor_repeat_freq_monthly,
                            RRuleFreq.YEARLY to R.string.editor_repeat_freq_yearly
                        ).forEach { (freq, labelRes) ->
                            FilterChip(
                                selected = customFreq == freq,
                                onClick = { customFreq = freq },
                                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                                label = {
                                    Text(
                                        text = stringResource(labelRes),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PharosTheme.colors.accentSoft,
                                    selectedLabelColor = PharosTheme.colors.accentInk
                                ),
                                shape = RoundedCornerShape(PharosCornerRadius.chip)
                            )
                        }
                    }

                    if (customFreq == RRuleFreq.WEEKLY) {
                        Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                            Text(
                                text = stringResource(R.string.editor_repeat_weekdays_label),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ORDERED_WEEKDAYS.forEach { day ->
                                    val selected = day in customWeekdays
                                    val label = day.getDisplayName(TextStyle.NARROW, locale)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = PharosSpacing.minTouchTarget)
                                            .clip(CircleShape)
                                            .clickable(role = Role.Checkbox) {
                                                customWeekdays = if (selected && customWeekdays.size > 1) {
                                                    customWeekdays - day
                                                } else {
                                                    customWeekdays + day
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(WeekdayChipVisualSize)
                                                .clip(CircleShape)
                                                .background(
                                                    if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        PharosTheme.colors.surfaceSubtle
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                        Text(
                            text = stringResource(R.string.editor_repeat_ends_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                        ) {
                            listOf(
                                RecurrenceEndMode.NEVER to R.string.editor_repeat_end_never,
                                RecurrenceEndMode.COUNT to R.string.editor_repeat_end_count,
                                RecurrenceEndMode.UNTIL to R.string.editor_repeat_end_until
                            ).forEach { (mode, labelRes) ->
                                FilterChip(
                                    selected = endMode == mode,
                                    onClick = { endMode = mode },
                                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                                    label = {
                                        Text(
                                            text = stringResource(labelRes),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = PharosTheme.colors.accentSoft,
                                        selectedLabelColor = PharosTheme.colors.accentInk
                                    ),
                                    shape = RoundedCornerShape(PharosCornerRadius.chip)
                                )
                            }
                        }

                        if (endMode == RecurrenceEndMode.COUNT) {
                            OutlinedTextField(
                                value = customCountText,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }.take(3)
                                    customCountText = digits
                                },
                                singleLine = true,
                                label = { Text(stringResource(R.string.editor_repeat_count_label)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(PharosCornerRadius.control),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (endMode == RecurrenceEndMode.UNTIL) {
                            OutlinedButton(
                                onClick = {
                                    onPickUntilDate(customUntilDate) { picked ->
                                        customUntilDate = picked
                                    }
                                },
                                shape = RoundedCornerShape(PharosCornerRadius.control),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarToday,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                                Text(
                                    text = stringResource(
                                        R.string.editor_repeat_until_date_label,
                                        customUntilDate.format(dateFormatter)
                                    ),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFeatureSettings = TABULAR_NUMBERS
                                    ),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End)
                    ) {
                        TextButton(
                            onClick = { showCustom = false },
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
                            onClick = {
                                val count = if (endMode == RecurrenceEndMode.COUNT) {
                                    (customCountText.toIntOrNull() ?: DEFAULT_RECURRENCE_COUNT)
                                        .coerceIn(MIN_RECURRENCE_COUNT, MAX_RECURRENCE_COUNT)
                                } else {
                                    null
                                }
                                val untilMillis = if (endMode == RecurrenceEndMode.UNTIL) {
                                    customUntilDate
                                        .atTime(END_OF_DAY_HOUR, END_OF_DAY_MINUTE, END_OF_DAY_SECOND)
                                        .toInstant(ZoneOffset.UTC)
                                        .toEpochMilli()
                                } else {
                                    null
                                }
                                val byDay = if (customFreq == RRuleFreq.WEEKLY) {
                                    ORDERED_WEEKDAYS
                                        .filter { it in customWeekdays }
                                        .map { RRuleWeekday(ordinal = null, dayOfWeek = it) }
                                } else {
                                    emptyList()
                                }
                                val formatted = formatRRule(
                                    ParsedRRule(
                                        freq = customFreq,
                                        interval = customInterval.coerceIn(MIN_RECURRENCE_INTERVAL, MAX_RECURRENCE_INTERVAL),
                                        count = count,
                                        untilEpochMillis = untilMillis,
                                        byDay = byDay
                                    )
                                )
                                onSelectRRule(formatted)
                            },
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
            }
        }
    }
}

@Composable
private fun reminderLabel(offsetMinutes: Int?): String = when (offsetMinutes) {
    null -> stringResource(R.string.editor_reminder_none)
    0 -> stringResource(R.string.editor_reminder_at_time)
    in 1 until MINUTES_PER_HOUR -> stringResource(R.string.editor_reminder_minutes, offsetMinutes)
    else -> {
        if (offsetMinutes % MINUTES_PER_DAY == 0) {
            stringResource(R.string.editor_reminder_days, offsetMinutes / MINUTES_PER_DAY)
        } else if (offsetMinutes % MINUTES_PER_HOUR == 0) {
            stringResource(R.string.editor_reminder_hours, offsetMinutes / MINUTES_PER_HOUR)
        } else {
            stringResource(R.string.editor_reminder_minutes, offsetMinutes)
        }
    }
}

private fun computeInitialSchedule(
    initialEvent: CalendarEvent?,
    initialDate: LocalDate,
    initialStartMinutes: Int?,
    displayZone: ZoneId
): InitialSchedule {
    if (initialEvent != null) {
        if (initialEvent.isAllDay) {
            val eventZone = runCatching { ZoneId.of(initialEvent.timeZoneId) }.getOrDefault(ZoneOffset.UTC)
            val startDate = Instant.ofEpochMilli(initialEvent.startEpochMillis).atZone(eventZone).toLocalDate()
            val endZdt = Instant.ofEpochMilli(initialEvent.endEpochMillis).atZone(eventZone)
            val inclusiveEndDate = when {
                initialEvent.endEpochMillis <= initialEvent.startEpochMillis -> startDate
                endZdt.toLocalTime() == LocalTime.MIDNIGHT -> endZdt.toLocalDate().minusDays(1)
                else -> endZdt.toLocalDate()
            }.let { if (it.isBefore(startDate)) startDate else it }

            return InitialSchedule(
                isAllDay = true,
                startDate = startDate,
                startTime = LocalTime.of(FALLBACK_START_HOUR, 0),
                endDate = inclusiveEndDate,
                endTime = LocalTime.of(FALLBACK_START_HOUR + DEFAULT_DURATION_HOURS.toInt(), 0)
            )
        }

        val startDt = Instant.ofEpochMilli(initialEvent.startEpochMillis).atZone(displayZone).toLocalDateTime()
        val endDt = Instant.ofEpochMilli(initialEvent.endEpochMillis).atZone(displayZone).toLocalDateTime()
            .let { if (it.isBefore(startDt)) startDt else it }
        return InitialSchedule(
            isAllDay = false,
            startDate = startDt.toLocalDate(),
            startTime = startDt.toLocalTime().withSecond(0).withNano(0),
            endDate = endDt.toLocalDate(),
            endTime = endDt.toLocalTime().withSecond(0).withNano(0)
        )
    }

    val startTime = if (initialStartMinutes != null) {
        val clamped = initialStartMinutes.coerceIn(0, MAX_START_MINUTE_OF_DAY)
        LocalTime.of(clamped / MINUTES_PER_HOUR, clamped % MINUTES_PER_HOUR)
    } else {
        val nowHour = LocalTime.now(displayZone).hour
        if (nowHour < 23) LocalTime.of(nowHour + 1, 0) else LocalTime.of(FALLBACK_START_HOUR, 0)
    }
    val startDt = LocalDateTime.of(initialDate, startTime)
    val endDt = startDt.plusHours(DEFAULT_DURATION_HOURS)

    return InitialSchedule(
        isAllDay = false,
        startDate = startDt.toLocalDate(),
        startTime = startDt.toLocalTime(),
        endDate = endDt.toLocalDate(),
        endTime = endDt.toLocalTime()
    )
}

private fun LocalDate.toEditorUtcEpochMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toEditorUtcLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
