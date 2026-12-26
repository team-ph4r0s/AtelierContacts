package team.pharos.calendar.core

import java.time.LocalDate

enum class CalendarSource {
    LOCAL,
    SYSTEM,
    BIRTHDAY
}

data class CalendarDescriptor(
    val id: String,
    val name: String,
    val colorArgb: Int,
    val source: CalendarSource,
    val isWritable: Boolean = true,
    val isVisible: Boolean = true,
    val isDefault: Boolean = false,
    val localId: Long? = null,
    val systemCalendarId: Long? = null
)

data class CalendarEvent(
    val id: String,
    val uid: String,
    val calendarId: String,
    val title: String,
    val description: String = "",
    val location: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val timeZoneId: String = "UTC",
    val isAllDay: Boolean = false,
    val rrule: String? = null,
    val exdates: List<Long> = emptyList(),
    val rdates: List<Long> = emptyList(),
    val reminderMinutes: Int? = null,
    val isTask: Boolean = false,
    val isCompleted: Boolean = false,
    val attendees: List<String> = emptyList(),
    val linkedNoteId: String? = null,
    val colorArgb: Int = 0xFF0F766E.toInt(),
    val source: CalendarSource = CalendarSource.LOCAL,
    val isPrivate: Boolean = false
)

data class ExpandedOccurrence(
    val event: CalendarEvent,
    val instanceKey: String,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val displayDate: LocalDate,
    val isAllDay: Boolean,
    val isMultiDay: Boolean,
    val isContinuation: Boolean
)

data class FreeTimeSlot(
    val date: LocalDate,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val durationMinutes: Int
)
