package team.pharos.calendar.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.humanSummary
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val EVENT_EDITOR_DEFAULT_LOCAL_CALENDAR_ID = "local:1"
private const val EVENT_EDITOR_DEFAULT_LOCAL_CALENDAR_COLOR_ARGB: Int = 0xFF0F766E.toInt()
private const val EVENT_EDITOR_DEFAULT_DURATION_HOURS = 1L
private const val EVENT_EDITOR_MIN_SHIFT_DURATION_MINUTES = 30L
private const val EVENT_EDITOR_FALLBACK_START_HOUR = 9
private const val EVENT_EDITOR_MAX_START_MINUTE_OF_DAY = 1439
private const val EVENT_EDITOR_TITLE_MAX_LINES = 3

internal const val EVENT_EDITOR_MINUTES_PER_HOUR = 60
internal const val EVENT_EDITOR_MINUTES_PER_DAY = 1440
internal const val EVENT_EDITOR_DEFAULT_UNTIL_DAYS_AHEAD = 30L
internal const val EVENT_EDITOR_TABULAR_NUMBERS = "tnum"

internal val EventEditorHairlineThickness = 0.5.dp
internal val EventEditorLeadingIconSize = 20.dp
internal val EventEditorTrailingChevronSize = 20.dp

internal enum class EventEditorActiveDateTarget { START, END, RECURRENCE_UNTIL }
internal enum class EventEditorActiveTimeTarget { START, END }

internal data class EventEditorScheduleState(
    val isAllDay: Boolean,
    val startDate: LocalDate,
    val startTime: LocalTime,
    val endDate: LocalDate,
    val endTime: LocalTime
)

internal data class EventEditorSnapshot(
    val isTask: Boolean,
    val title: String,
    val calendarId: String,
    val schedule: EventEditorScheduleState,
    val rrule: String?,
    val reminderMinutes: Int?,
    val location: String,
    val description: String,
    val attendees: List<String>
)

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
            id = EVENT_EDITOR_DEFAULT_LOCAL_CALENDAR_ID,
            name = defaultCalendarName,
            colorArgb = EVENT_EDITOR_DEFAULT_LOCAL_CALENDAR_COLOR_ARGB,
            source = CalendarSource.LOCAL,
            isWritable = true,
            isVisible = true,
            isDefault = true,
            localId = 1L
        )
    }
    val displayCalendars = remember(initialEvent, calendars, fallbackLocalCalendar, defaultCalendarName, isReadOnly) {
        eventEditorResolveDisplayCalendars(initialEvent, calendars, fallbackLocalCalendar, defaultCalendarName, isReadOnly)
    }

    val sessionKey = remember(initialEvent?.id, initialEvent?.uid, initialDate, initialStartMinutes) {
        initialEvent?.let { "${it.id}:${it.uid}" } ?: "new:$initialDate:${initialStartMinutes ?: -1}"
    }
    val initialSchedule = remember(sessionKey, displayZone) {
        eventEditorComputeInitialSchedule(initialEvent, initialDate, initialStartMinutes, displayZone)
    }
    val initialCalendarId = remember(sessionKey, displayCalendars) {
        val requestedId = initialEvent?.calendarId
        if (requestedId != null && displayCalendars.any { it.id == requestedId }) {
            requestedId
        } else {
            (displayCalendars.find { it.isDefault } ?: displayCalendars.first()).id
        }
    }
    val initialSnapshot = remember(sessionKey, initialSchedule, initialCalendarId, defaultReminderMinutes) {
        EventEditorSnapshot(
            isTask = initialEvent?.isTask ?: false,
            title = initialEvent?.title.orEmpty(),
            calendarId = initialCalendarId,
            schedule = initialSchedule,
            rrule = initialEvent?.rrule?.trim()?.takeIf { it.isNotEmpty() },
            reminderMinutes = initialEvent?.reminderMinutes ?: defaultReminderMinutes.takeIf { it >= 0 },
            location = initialEvent?.location.orEmpty(),
            description = initialEvent?.description.orEmpty(),
            attendees = initialEvent?.attendees.orEmpty()
        )
    }

    var draft by remember(sessionKey) { mutableStateOf(initialSnapshot) }
    var titleError by remember(sessionKey) { mutableStateOf(false) }
    var attendeeInput by remember(sessionKey) { mutableStateOf("") }
    var isSubmitting by remember(sessionKey) { mutableStateOf(false) }
    var showDiscardDialog by remember(sessionKey) { mutableStateOf(false) }
    var showDeleteDialog by remember(sessionKey) { mutableStateOf(false) }
    var showRecurrenceSheet by remember(sessionKey) { mutableStateOf(false) }
    var activeDateTarget by remember(sessionKey) { mutableStateOf<EventEditorActiveDateTarget?>(null) }
    var activeTimeTarget by remember(sessionKey) { mutableStateOf<EventEditorActiveTimeTarget?>(null) }
    var customUntilDateDraft by remember(sessionKey) {
        mutableStateOf(initialSchedule.startDate.plusDays(EVENT_EDITOR_DEFAULT_UNTIL_DAYS_AHEAD))
    }
    var onCustomUntilPicked by remember(sessionKey) { mutableStateOf<((LocalDate) -> Unit)?>(null) }

    val titleFocusRequester = remember { FocusRequester() }
    LaunchedEffect(sessionKey, isEditing, isReadOnly) {
        if (!isEditing && !isReadOnly) runCatching { titleFocusRequester.requestFocus() }
    }

    val hasUnsavedChanges = eventEditorHasUnsavedChanges(isReadOnly, initialSnapshot, draft, attendeeInput)
    val editable = !isReadOnly && !isSubmitting

    val requestClose: () -> Unit = {
        if (!isSubmitting) {
            if (hasUnsavedChanges) {
                showDiscardDialog = true
            } else {
                isSubmitting = true
                onDismiss()
            }
        }
    }

    BackHandler(enabled = true, onBack = requestClose)

    val addAttendee: () -> Unit = {
        val nextAttendees = eventEditorAppendAttendee(draft.attendees, attendeeInput)
        if (nextAttendees.size > draft.attendees.size) {
            haptics.tick()
            draft = draft.copy(attendees = nextAttendees)
        }
        if (attendeeInput.isNotBlank()) attendeeInput = ""
    }

    val selectedCalendar = displayCalendars.find { it.id == draft.calendarId } ?: displayCalendars.first()

    val saveEvent: () -> Unit = {
        if (!isReadOnly && !isSubmitting) {
            if (!eventEditorCanSubmitSave(isReadOnly, isSubmitting, draft.title)) {
                haptics.warning()
                titleError = true
                runCatching { titleFocusRequester.requestFocus() }
            } else {
                isSubmitting = true
                val finalSnapshot = draft.copy(attendees = eventEditorAppendAttendee(draft.attendees, attendeeInput))
                onSave(eventEditorBuildCalendarEvent(initialEvent, selectedCalendar, finalSnapshot, displayZone))
            }
        }
    }

    val topBarTitle = stringResource(
        when {
            isEditing && draft.isTask -> R.string.editor_title_edit_task
            isEditing -> R.string.editor_title_edit_event
            draft.isTask -> R.string.editor_title_new_task
            else -> R.string.editor_title_new_event
        }
    )
    val repeatSummary = remember(draft.rrule, isRu) { humanSummary(draft.rrule, isRu) }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            EventEditorTopBar(
                title = topBarTitle,
                saveEnabled = editable,
                closeEnabled = !isSubmitting,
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
                if (isReadOnly) EventEditorReadOnlyBanner()

                EventEditorTypeToggle(
                    isTask = draft.isTask,
                    enabled = editable,
                    onSelectTask = { nextIsTask ->
                        if (nextIsTask != draft.isTask) {
                            haptics.tick()
                            draft = draft.copy(isTask = nextIsTask)
                        }
                    }
                )

                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { value ->
                        draft = draft.copy(title = value)
                        if (titleError && value.isNotBlank()) titleError = false
                    },
                    enabled = editable,
                    singleLine = false,
                    maxLines = EVENT_EDITOR_TITLE_MAX_LINES,
                    isError = titleError,
                    label = { Text(stringResource(R.string.editor_field_title_label), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text(stringResource(R.string.editor_field_title_placeholder), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingText = if (titleError) {
                        { Text(stringResource(R.string.editor_title_required), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth().focusRequester(titleFocusRequester)
                )

                EventEditorCalendarSection(
                    calendars = displayCalendars,
                    selectedCalendarId = draft.calendarId,
                    enabled = editable,
                    onSelectCalendar = { nextId ->
                        haptics.tick()
                        draft = draft.copy(calendarId = nextId)
                    }
                )

                EventEditorScheduleSection(
                    isAllDay = draft.schedule.isAllDay,
                    startDateText = draft.schedule.startDate.format(dateFormatter),
                    startTimeText = if (draft.schedule.isAllDay) null else draft.schedule.startTime.format(timeFormatter),
                    endDateText = draft.schedule.endDate.format(dateFormatter),
                    endTimeText = if (draft.schedule.isAllDay) null else draft.schedule.endTime.format(timeFormatter),
                    enabled = editable,
                    onToggleAllDay = { checked ->
                        haptics.tick()
                        draft = draft.copy(schedule = eventEditorToggleAllDay(draft.schedule, checked))
                    },
                    onStartDateClick = { activeDateTarget = EventEditorActiveDateTarget.START },
                    onStartTimeClick = { activeTimeTarget = EventEditorActiveTimeTarget.START },
                    onEndDateClick = { activeDateTarget = EventEditorActiveDateTarget.END },
                    onEndTimeClick = { activeTimeTarget = EventEditorActiveTimeTarget.END }
                )

                EventEditorRepeatRow(
                    repeatSummary = repeatSummary,
                    enabled = editable,
                    onClick = { showRecurrenceSheet = true }
                )

                EventEditorReminderSection(
                    reminderMinutes = draft.reminderMinutes,
                    enabled = editable,
                    onSelectReminder = { nextReminder ->
                        haptics.tick()
                        draft = draft.copy(reminderMinutes = nextReminder)
                    }
                )

                EventEditorDetailsSection(
                    location = draft.location,
                    description = draft.description,
                    enabled = editable,
                    onLocationChange = { draft = draft.copy(location = it) },
                    onDescriptionChange = { draft = draft.copy(description = it) },
                    onLocationNext = { focusManager.moveFocus(FocusDirection.Down) }
                )

                EventEditorAttendeesSection(
                    attendees = draft.attendees,
                    attendeeInput = attendeeInput,
                    enabled = editable,
                    isReadOnly = isReadOnly,
                    onAttendeeInputChange = { attendeeInput = it },
                    onAddAttendee = addAttendee,
                    onRemoveAttendee = { attendee ->
                        haptics.tick()
                        draft = draft.copy(attendees = draft.attendees.filterNot { it == attendee })
                    }
                )

                if (canDelete) {
                    Spacer(modifier = Modifier.height(PharosSpacing.xxs))
                    EventEditorDeleteButton(
                        isTask = draft.isTask,
                        enabled = !isSubmitting,
                        onClick = { showDeleteDialog = true }
                    )
                }

                Spacer(modifier = Modifier.height(PharosSpacing.lg))
            }
        }
    }

    activeDateTarget?.let { target ->
        val initialPickerDate = when (target) {
            EventEditorActiveDateTarget.START -> draft.schedule.startDate
            EventEditorActiveDateTarget.END -> draft.schedule.endDate
            EventEditorActiveDateTarget.RECURRENCE_UNTIL -> customUntilDateDraft
        }
        EventEditorDatePickerDialog(
            initialDate = initialPickerDate,
            onDismiss = { activeDateTarget = null },
            onConfirm = { picked ->
                when (target) {
                    EventEditorActiveDateTarget.START ->
                        draft = draft.copy(schedule = eventEditorApplyStartChange(draft.schedule, picked, draft.schedule.startTime))
                    EventEditorActiveDateTarget.END ->
                        draft = draft.copy(schedule = eventEditorApplyEndChange(draft.schedule, picked, draft.schedule.endTime))
                    EventEditorActiveDateTarget.RECURRENCE_UNTIL -> {
                        customUntilDateDraft = picked
                        onCustomUntilPicked?.invoke(picked)
                    }
                }
                activeDateTarget = null
            }
        )
    }

    activeTimeTarget?.let { target ->
        val isStart = target == EventEditorActiveTimeTarget.START
        EventEditorTimePickerDialog(
            title = stringResource(if (isStart) R.string.editor_pick_start_time_title else R.string.editor_pick_end_time_title),
            initialTime = if (isStart) draft.schedule.startTime else draft.schedule.endTime,
            is24Hour = is24Hour,
            onDismiss = { activeTimeTarget = null },
            onConfirm = { picked ->
                val nextSchedule = if (isStart) {
                    eventEditorApplyStartChange(draft.schedule, draft.schedule.startDate, picked)
                } else {
                    eventEditorApplyEndChange(draft.schedule, draft.schedule.endDate, picked)
                }
                draft = draft.copy(schedule = nextSchedule)
                activeTimeTarget = null
            }
        )
    }

    if (showRecurrenceSheet) {
        EventRecurrencePickerSheet(
            currentRRule = draft.rrule,
            anchorDate = draft.schedule.startDate,
            locale = locale,
            dateFormatter = compactDateFormatter,
            untilDateOverride = customUntilDateDraft,
            onPickUntilDate = { initialUntil, onPicked ->
                customUntilDateDraft = initialUntil
                onCustomUntilPicked = onPicked
                activeDateTarget = EventEditorActiveDateTarget.RECURRENCE_UNTIL
            },
            onSelectRRule = { newRule ->
                haptics.tick()
                draft = draft.copy(rrule = newRule)
                showRecurrenceSheet = false
            },
            onDismiss = { showRecurrenceSheet = false }
        )
    }

    if (showDiscardDialog) {
        EventEditorConfirmDialog(
            titleRes = R.string.editor_discard_dialog_title,
            messageRes = R.string.editor_discard_dialog_message,
            confirmLabelRes = R.string.editor_action_discard,
            dismissLabelRes = R.string.editor_action_keep_editing,
            confirmEnabled = !isSubmitting,
            onConfirm = {
                if (!isSubmitting) {
                    isSubmitting = true
                    showDiscardDialog = false
                    onDismiss()
                }
            },
            onDismiss = { showDiscardDialog = false }
        )
    }

    if (showDeleteDialog && initialEvent != null && onDelete != null) {
        EventEditorConfirmDialog(
            titleRes = R.string.editor_delete_dialog_title,
            messageRes = R.string.editor_delete_dialog_message,
            confirmLabelRes = R.string.editor_action_delete,
            dismissLabelRes = R.string.editor_action_cancel,
            confirmEnabled = !isSubmitting,
            onConfirm = {
                if (!isSubmitting) {
                    isSubmitting = true
                    showDeleteDialog = false
                    onDelete(initialEvent)
                }
            },
            onDismiss = { showDeleteDialog = false }
        )
    }
}

@Composable
private fun EventEditorDeleteButton(isTask: Boolean, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PharosTheme.colors.danger),
        border = BorderStroke(EventEditorHairlineThickness, PharosTheme.colors.danger.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        modifier = Modifier.fillMaxWidth().heightIn(min = PharosSpacing.minTouchTarget)
    ) {
        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(EventEditorLeadingIconSize))
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = stringResource(if (isTask) R.string.editor_delete_task else R.string.editor_delete_event),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EventEditorConfirmDialog(
    @StringRes titleRes: Int,
    @StringRes messageRes: Int,
    @StringRes confirmLabelRes: Int,
    @StringRes dismissLabelRes: Int,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = { Text(stringResource(messageRes), modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = confirmEnabled,
                colors = ButtonDefaults.textButtonColors(contentColor = PharosTheme.colors.danger),
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(confirmLabelRes), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)) {
                Text(stringResource(dismissLabelRes), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

internal fun eventEditorCanSubmitSave(isReadOnly: Boolean, isSubmitting: Boolean, title: String): Boolean =
    !isReadOnly && !isSubmitting && title.trim().isNotEmpty()

internal fun eventEditorHasUnsavedChanges(
    isReadOnly: Boolean,
    initial: EventEditorSnapshot,
    current: EventEditorSnapshot,
    attendeeInput: String
): Boolean = !isReadOnly && (current != initial || attendeeInput.isNotBlank())

internal fun eventEditorAppendAttendee(attendees: List<String>, rawInput: String): List<String> {
    val candidate = rawInput.trim()
    if (candidate.isEmpty()) return attendees
    return if (attendees.any { it.equals(candidate, ignoreCase = true) }) attendees else attendees + candidate
}

internal fun eventEditorResolveDisplayCalendars(
    initialEvent: CalendarEvent?,
    calendars: List<CalendarDescriptor>,
    fallbackLocalCalendar: CalendarDescriptor,
    defaultCalendarName: String,
    isReadOnly: Boolean
): List<CalendarDescriptor> {
    val writableLocalCalendars = calendars
        .filter { it.source == CalendarSource.LOCAL && it.isWritable }
        .ifEmpty { listOf(fallbackLocalCalendar) }

    if (!isReadOnly || initialEvent == null) return writableLocalCalendars

    val matching = calendars.find { it.id == initialEvent.calendarId }
    return listOf(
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
}

internal fun eventEditorComputeInitialSchedule(
    initialEvent: CalendarEvent?,
    initialDate: LocalDate,
    initialStartMinutes: Int?,
    displayZone: ZoneId,
    fallbackNowHour: Int = LocalTime.now(displayZone).hour
): EventEditorScheduleState {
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

            return EventEditorScheduleState(
                isAllDay = true,
                startDate = startDate,
                startTime = LocalTime.of(EVENT_EDITOR_FALLBACK_START_HOUR, 0),
                endDate = inclusiveEndDate,
                endTime = LocalTime.of(EVENT_EDITOR_FALLBACK_START_HOUR + EVENT_EDITOR_DEFAULT_DURATION_HOURS.toInt(), 0)
            )
        }

        val startDt = Instant.ofEpochMilli(initialEvent.startEpochMillis).atZone(displayZone).toLocalDateTime()
        val endDt = Instant.ofEpochMilli(initialEvent.endEpochMillis).atZone(displayZone).toLocalDateTime()
            .let { if (it.isBefore(startDt)) startDt else it }
        return EventEditorScheduleState(
            isAllDay = false,
            startDate = startDt.toLocalDate(),
            startTime = startDt.toLocalTime().withSecond(0).withNano(0),
            endDate = endDt.toLocalDate(),
            endTime = endDt.toLocalTime().withSecond(0).withNano(0)
        )
    }

    val startTime = if (initialStartMinutes != null) {
        val clamped = initialStartMinutes.coerceIn(0, EVENT_EDITOR_MAX_START_MINUTE_OF_DAY)
        LocalTime.of(clamped / EVENT_EDITOR_MINUTES_PER_HOUR, clamped % EVENT_EDITOR_MINUTES_PER_HOUR)
    } else if (fallbackNowHour < 23) {
        LocalTime.of(fallbackNowHour + 1, 0)
    } else {
        LocalTime.of(EVENT_EDITOR_FALLBACK_START_HOUR, 0)
    }
    val startDt = LocalDateTime.of(initialDate, startTime)
    val endDt = startDt.plusHours(EVENT_EDITOR_DEFAULT_DURATION_HOURS)
    return EventEditorScheduleState(false, startDt.toLocalDate(), startDt.toLocalTime(), endDt.toLocalDate(), endDt.toLocalTime())
}

internal fun eventEditorApplyStartChange(
    current: EventEditorScheduleState,
    newStartDate: LocalDate,
    newStartTime: LocalTime
): EventEditorScheduleState {
    if (current.isAllDay) {
        val nextEndDate = if (current.endDate.isBefore(newStartDate)) newStartDate else current.endDate
        return current.copy(startDate = newStartDate, endDate = nextEndDate)
    }
    val oldStart = LocalDateTime.of(current.startDate, current.startTime)
    val oldEnd = LocalDateTime.of(current.endDate, current.endTime)
    val previousDuration = Duration.between(oldStart, oldEnd)
        .takeIf { !it.isNegative && !it.isZero }
        ?: Duration.ofMinutes(EVENT_EDITOR_MIN_SHIFT_DURATION_MINUTES)
    val newStart = LocalDateTime.of(newStartDate, newStartTime)
    return if (newStart.isAfter(oldEnd)) {
        val shiftedEnd = newStart.plus(previousDuration)
        current.copy(startDate = newStartDate, startTime = newStartTime, endDate = shiftedEnd.toLocalDate(), endTime = shiftedEnd.toLocalTime())
    } else {
        current.copy(startDate = newStartDate, startTime = newStartTime)
    }
}

internal fun eventEditorApplyEndChange(
    current: EventEditorScheduleState,
    newEndDate: LocalDate,
    newEndTime: LocalTime
): EventEditorScheduleState {
    if (current.isAllDay) {
        return current.copy(endDate = if (newEndDate.isBefore(current.startDate)) current.startDate else newEndDate)
    }
    val currentStart = LocalDateTime.of(current.startDate, current.startTime)
    val proposedEnd = LocalDateTime.of(newEndDate, newEndTime)
    return if (proposedEnd.isBefore(currentStart)) {
        current.copy(endDate = current.startDate, endTime = current.startTime)
    } else {
        current.copy(endDate = newEndDate, endTime = newEndTime)
    }
}

internal fun eventEditorToggleAllDay(current: EventEditorScheduleState, nextAllDay: Boolean): EventEditorScheduleState {
    if (nextAllDay) {
        val clampedEndDate = if (current.endDate.isBefore(current.startDate)) current.startDate else current.endDate
        return current.copy(isAllDay = true, endDate = clampedEndDate)
    }
    val startDt = LocalDateTime.of(current.startDate, current.startTime)
    val endDt = LocalDateTime.of(current.endDate, current.endTime)
    return if (endDt.isBefore(startDt)) {
        val shifted = startDt.plusHours(EVENT_EDITOR_DEFAULT_DURATION_HOURS)
        current.copy(isAllDay = false, endDate = shifted.toLocalDate(), endTime = shifted.toLocalTime())
    } else {
        current.copy(isAllDay = false)
    }
}

internal fun eventEditorBuildCalendarEvent(
    initialEvent: CalendarEvent?,
    selectedCalendar: CalendarDescriptor,
    snapshot: EventEditorSnapshot,
    displayZone: ZoneId,
    generatedUid: String = "${UUID.randomUUID()}@pharos.local"
): CalendarEvent {
    val schedule = snapshot.schedule
    val startMillis: Long
    val endMillis: Long
    val timeZoneId: String

    if (schedule.isAllDay) {
        val normalizedEndDate = if (schedule.endDate.isBefore(schedule.startDate)) schedule.startDate else schedule.endDate
        startMillis = schedule.startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        endMillis = normalizedEndDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        timeZoneId = "UTC"
    } else {
        val startDt = LocalDateTime.of(schedule.startDate, schedule.startTime)
        val endDt = LocalDateTime.of(schedule.endDate, schedule.endTime).let { if (it.isBefore(startDt)) startDt else it }
        startMillis = startDt.atZone(displayZone).toInstant().toEpochMilli()
        endMillis = endDt.atZone(displayZone).toInstant().toEpochMilli()
        timeZoneId = if (initialEvent != null && !initialEvent.isAllDay && initialEvent.timeZoneId.isNotBlank()) {
            initialEvent.timeZoneId
        } else {
            displayZone.id
        }
    }

    return CalendarEvent(
        id = initialEvent?.id.orEmpty(),
        uid = initialEvent?.uid?.takeIf { it.isNotBlank() } ?: generatedUid,
        calendarId = selectedCalendar.id,
        title = snapshot.title.trim(),
        description = snapshot.description.trim(),
        location = snapshot.location.trim(),
        startEpochMillis = startMillis,
        endEpochMillis = endMillis,
        timeZoneId = timeZoneId,
        isAllDay = schedule.isAllDay,
        rrule = snapshot.rrule?.trim()?.takeIf { it.isNotEmpty() },
        exdates = initialEvent?.exdates.orEmpty(),
        rdates = initialEvent?.rdates.orEmpty(),
        reminderMinutes = snapshot.reminderMinutes,
        isTask = snapshot.isTask,
        isCompleted = initialEvent?.isCompleted ?: false,
        attendees = snapshot.attendees
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) },
        linkedNoteId = initialEvent?.linkedNoteId,
        colorArgb = selectedCalendar.colorArgb,
        source = initialEvent?.source ?: CalendarSource.LOCAL,
        isPrivate = initialEvent?.isPrivate ?: false
    )
}
