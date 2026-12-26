package team.pharos.calendar.ui

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import java.time.YearMonth
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.PositionedTimeBlock
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.sync.model.SyncConflict

enum class CalendarViewMode {
    AGENDA,
    MONTH,
    GRID,
    YEAR
}

enum class PharosCalendarTab {
    AGENDA,
    MONTH,
    GRID,
    SETTINGS
}

@Immutable
data class CalendarPreferences(
    val startOnMonday: Boolean = true,
    val showWeekNumbers: Boolean = true,
    val highlightWeekends: Boolean = true,
    val showBirthdays: Boolean = true,
    val showSystemCalendars: Boolean = true,
    val defaultReminderMinutes: Int = 15
)

@Immutable
data class CalendarUiState(
    val activeTab: PharosCalendarTab = PharosCalendarTab.MONTH,
    val selectedDate: LocalDate = LocalDate.now(),
    val displayedMonth: YearMonth = YearMonth.now(),
    val displayedYear: Int = LocalDate.now().year,
    val calendars: List<CalendarDescriptor> = emptyList(),
    val allEvents: List<CalendarEvent> = emptyList(),
    val expandedOccurrences: List<ExpandedOccurrence> = emptyList(),
    val occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>> = emptyMap(),
    val filteredAgendaEvents: List<CalendarEvent> = emptyList(),
    val searchResults: List<ExpandedOccurrence> = emptyList(),
    val templates: List<EventTemplateEntity> = emptyList(),
    val searchQuery: String = "",
    val preferences: CalendarPreferences = CalendarPreferences(),
    val isLoading: Boolean = false,
    val hasCalendarPermission: Boolean = false,
    val hasContactsPermission: Boolean = false,
    val syncConflicts: List<SyncConflict> = emptyList(),
    val pendingSnackbarMessage: String? = null,
    val monthOccurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>> = emptyMap(),
    val weekLayoutByDate: Map<LocalDate, List<PositionedTimeBlock>> = emptyMap(),
    val yearHeatmapCounts: Map<LocalDate, Int> = emptyMap()
)
