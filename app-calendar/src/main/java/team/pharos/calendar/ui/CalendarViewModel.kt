package team.pharos.calendar.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.IcsCodec
import team.pharos.calendar.core.PositionedTimeBlock
import team.pharos.calendar.core.TimeGridLayoutEngine
import team.pharos.calendar.core.TimeGridMode
import team.pharos.calendar.core.expandAll
import team.pharos.calendar.data.CalendarRepository
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.calendar.data.PharosCalendarDatabase
import team.pharos.calendar.data.formatLocalCalendarId
import team.pharos.calendar.data.parseLocalCalendarId
import team.pharos.calendar.data.parseLocalEventId
import team.pharos.calendar.reminder.CalendarReminderScheduler
import team.pharos.calendar.sync.CalendarSyncController
import team.pharos.calendar.widget.CalendarWidgetUpdater
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

private const val PREFS_NAME = "pharos_calendar_prefs"
private const val KEY_START_ON_MONDAY = "pref_start_on_monday"
private const val KEY_SHOW_WEEK_NUMBERS = "pref_show_week_numbers"
private const val KEY_HIGHLIGHT_WEEKENDS = "pref_highlight_weekends"
private const val KEY_SHOW_BIRTHDAYS = "pref_show_birthdays"
private const val KEY_SHOW_SYSTEM_CALENDARS = "pref_show_system_calendars"
private const val KEY_DEFAULT_REMINDER_MINUTES = "pref_default_reminder_minutes"

private const val MIN_SUPPORTED_YEAR = 1970
private const val MAX_SUPPORTED_YEAR = 2100
private const val IO_BUFFER_BYTES = 8192
private const val AUDIT_FLOW_STOP_TIMEOUT_MS = 5_000L
private const val MAX_CACHED_YEAR_RANGES = 5
private const val MAX_CACHED_MONTH_GRIDS = 12
private const val MAX_CACHED_WEEK_LAYOUTS = 8
private const val MAX_CACHED_YEAR_HEATMAPS = 5

private data class YearRangeKey(
    val year: Int,
    val zoneId: String
)

private data class MonthGridKey(
    val yearMonth: YearMonth,
    val startOnMonday: Boolean,
    val zoneId: String
)

private data class WeekLayoutKey(
    val weekStart: LocalDate,
    val startOnMonday: Boolean,
    val zoneId: String
)

private data class CachedExpansion(
    val expandedOccurrences: List<ExpandedOccurrence>,
    val occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>
)

private class BoundedLruCache<K, V>(private val maxEntries: Int) {
    private val map = object : LinkedHashMap<K, V>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun put(key: K, value: V) {
        map[key] = value
    }

    @Synchronized
    fun clear() {
        map.clear()
    }
}

class CalendarViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = CalendarRepository(appContext)
    private val dao = PharosCalendarDatabase.getInstance(appContext).calendarDao()
    val syncController = CalendarSyncController(appContext)

    private val _uiState = MutableStateFlow(
        CalendarUiState(
            preferences = loadPreferences(),
            hasCalendarPermission = hasPermission(Manifest.permission.READ_CALENDAR),
            hasContactsPermission = hasPermission(Manifest.permission.READ_CONTACTS)
        )
    )
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    private val _syncSetupState = MutableStateFlow(SyncSetupUiState())
    val syncSetupState: StateFlow<SyncSetupUiState> = _syncSetupState.asStateFlow()

    val auditEntries: StateFlow<List<NetworkAuditEntry>> = syncController
        .observeAuditEntries()
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(AUDIT_FLOW_STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    private var refreshJob: Job? = null
    private var expansionJob: Job? = null
    private var derivedRangeJob: Job? = null
    private var searchJob: Job? = null
    private var dataGeneration: Long = 0L
    private var expansionVersion: Long = 0L
    private var derivedRangeVersion: Long = 0L
    private var searchVersion: Long = 0L

    private val visibleEventsCacheLock = Any()
    private var cachedVisibleEventsGeneration: Long = -1L
    private var cachedVisibleEvents: List<CalendarEvent>? = null

    private val yearRangeCache = BoundedLruCache<YearRangeKey, CachedExpansion>(MAX_CACHED_YEAR_RANGES)
    private val yearHeatmapCache = BoundedLruCache<YearRangeKey, Map<LocalDate, Int>>(MAX_CACHED_YEAR_HEATMAPS)
    private val monthGridCache = BoundedLruCache<MonthGridKey, Map<LocalDate, List<ExpandedOccurrence>>>(MAX_CACHED_MONTH_GRIDS)
    private val weekLayoutCache = BoundedLruCache<WeekLayoutKey, Map<LocalDate, List<PositionedTimeBlock>>>(MAX_CACHED_WEEK_LAYOUTS)

    private val eventSaveGuard = IdempotentActionGuard()
    private val eventDeleteGuard = KeyedActionGuard<Long>()
    private val eventRescheduleGuard = KeyedActionGuard<Long>()
    private val eventDuplicateGuard = KeyedActionGuard<Long>()
    private val taskToggleGuard = KeyedActionGuard<Long>()
    private val calendarSaveGuard = IdempotentActionGuard()
    private val calendarDeleteGuard = KeyedActionGuard<Long>()
    private val templateSaveGuard = IdempotentActionGuard()
    private val templateDeleteGuard = KeyedActionGuard<Long>()
    private val icsImportGuard = IdempotentActionGuard()
    private val icsExportGuard = IdempotentActionGuard()
    private val vaultExportGuard = IdempotentActionGuard()
    private val vaultImportGuard = IdempotentActionGuard()
    private val syncGuard = IdempotentActionGuard()

    init {
        observeTemplates()
        refreshAll()
        refreshSyncState()
    }

    fun selectTab(tab: PharosCalendarTab) {
        val current = _uiState.value
        if (current.activeTab == tab) return
        _uiState.update { state ->
            if (state.activeTab == tab) state else state.copy(activeTab = tab)
        }
        when (tab) {
            PharosCalendarTab.MONTH -> scheduleDerivedRangeRefresh(updateMonth = true, updateWeek = false)
            PharosCalendarTab.GRID -> scheduleDerivedRangeRefresh(updateMonth = false, updateWeek = true)
            PharosCalendarTab.AGENDA, PharosCalendarTab.SETTINGS -> Unit
        }
    }

    fun selectDate(date: LocalDate) {
        val boundedYear = date.year.coerceIn(MIN_SUPPORTED_YEAR, MAX_SUPPORTED_YEAR)
        val normalizedDate = if (date.year == boundedYear) date else date.withYear(boundedYear)
        val targetMonth = YearMonth.from(normalizedDate)
        val previous = _uiState.value
        val startOnMonday = previous.preferences.startOnMonday
        val yearChanged = previous.displayedYear != normalizedDate.year
        val monthChanged = previous.displayedMonth != targetMonth
        val weekChanged = weekStartFor(previous.selectedDate, startOnMonday) !=
            weekStartFor(normalizedDate, startOnMonday)
        _uiState.update { current ->
            current.copy(
                selectedDate = normalizedDate,
                displayedMonth = targetMonth,
                displayedYear = normalizedDate.year
            )
        }
        when {
            yearChanged -> scheduleExpansion()
            monthChanged || weekChanged -> scheduleDerivedRangeRefresh(
                updateMonth = monthChanged,
                updateWeek = weekChanged
            )
        }
    }

    fun goToToday() {
        selectDate(LocalDate.now())
    }

    fun navigateMonth(delta: Int) {
        if (delta == 0) return
        val current = _uiState.value
        val candidate = current.displayedMonth.plusMonths(delta.toLong())
        val boundedYear = candidate.year.coerceIn(MIN_SUPPORTED_YEAR, MAX_SUPPORTED_YEAR)
        val nextMonth = if (candidate.year == boundedYear) candidate else YearMonth.of(boundedYear, candidate.month)
        val yearChanged = current.displayedYear != nextMonth.year
        val monthChanged = current.displayedMonth != nextMonth
        _uiState.update { state ->
            state.copy(
                displayedMonth = nextMonth,
                displayedYear = nextMonth.year
            )
        }
        when {
            yearChanged -> scheduleExpansion()
            monthChanged -> scheduleDerivedRangeRefresh(updateMonth = true, updateWeek = false)
        }
    }

    fun navigateYear(delta: Int) {
        if (delta == 0) return
        val current = _uiState.value
        val nextYear = (current.displayedYear + delta).coerceIn(MIN_SUPPORTED_YEAR, MAX_SUPPORTED_YEAR)
        if (nextYear == current.displayedYear) return
        _uiState.update { state ->
            state.copy(
                displayedYear = nextYear,
                displayedMonth = state.displayedMonth.withYear(nextYear)
            )
        }
        scheduleExpansion()
    }

    fun onSearchQueryChange(query: String) {
        if (_uiState.value.searchQuery == query) return
        _uiState.update { current -> current.copy(searchQuery = query) }
        scheduleSearchFilter()
    }

    fun updatePermissions(hasCalendar: Boolean, hasContacts: Boolean) {
        val current = _uiState.value
        val changed = current.hasCalendarPermission != hasCalendar ||
            current.hasContactsPermission != hasContacts
        _uiState.update { state ->
            state.copy(
                hasCalendarPermission = hasCalendar,
                hasContactsPermission = hasContacts
            )
        }
        if (changed) {
            refreshAll()
        }
    }

    fun refreshAll() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val result = runCatchingCancellable {
                val currentPrefs = _uiState.value.preferences
                val calendars = repository.loadCalendars()
                val events = repository.loadAllEvents(
                    includeSystem = currentPrefs.showSystemCalendars,
                    includeBirthdays = currentPrefs.showBirthdays
                )
                calendars to events
            }
            result.onSuccess { (calendars, events) ->
                invalidateAllCaches()
                _uiState.update { state ->
                    state.copy(
                        calendars = calendars,
                        allEvents = events,
                        isLoading = false,
                        hasCalendarPermission = hasPermission(Manifest.permission.READ_CALENDAR),
                        hasContactsPermission = hasPermission(Manifest.permission.READ_CONTACTS)
                    )
                }
                scheduleExpansion()
            }.onFailure {
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        pendingSnackbarMessage = text(
                            ru = "Не удалось обновить календарь",
                            en = "Failed to refresh calendar"
                        )
                    )
                }
            }
        }
    }

    fun updatePreferences(next: CalendarPreferences) {
        val sanitized = next.copy(defaultReminderMinutes = next.defaultReminderMinutes.coerceAtLeast(-1))
        val previous = _uiState.value.preferences
        if (previous == sanitized) return
        persistPreferences(sanitized)
        _uiState.update { state -> state.copy(preferences = sanitized) }
        val sourcesChanged = previous.showBirthdays != sanitized.showBirthdays ||
            previous.showSystemCalendars != sanitized.showSystemCalendars
        if (sourcesChanged) {
            refreshAll()
        } else if (previous.startOnMonday != sanitized.startOnMonday) {
            monthGridCache.clear()
            weekLayoutCache.clear()
            scheduleDerivedRangeRefresh(updateMonth = true, updateWeek = true)
        }
    }

    fun saveEvent(event: CalendarEvent) {
        if (event.source != CalendarSource.LOCAL) {
            postSnackbar(
                ru = "Это событие доступно только для чтения",
                en = "This event is read-only"
            )
            return
        }
        viewModelScope.launch {
            eventSaveGuard.runOrSkip {
                val result = runCatchingCancellable {
                    val trimmedTitle = event.title.trim().ifEmpty {
                        text(ru = "Без названия", en = "Untitled")
                    }
                    val normalized = event.copy(
                        title = trimmedTitle,
                        endEpochMillis = event.endEpochMillis.coerceAtLeast(event.startEpochMillis)
                    )
                    repository.saveLocalEvent(normalized)
                }
                result.onSuccess {
                    refreshAll()
                    refreshWidgets()
                    postSnackbar(
                        ru = if (event.isTask) "Задача сохранена" else "Событие сохранено",
                        en = if (event.isTask) "Task saved" else "Event saved"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось сохранить событие",
                        en = "Failed to save event"
                    )
                }
            }
        }
    }

    fun deleteEvent(event: CalendarEvent) {
        val localId = if (event.source == CalendarSource.LOCAL) parseLocalEventId(event.id) else null
        if (localId == null) {
            postSnackbar(
                ru = "Это событие нельзя удалить",
                en = "This event cannot be deleted"
            )
            return
        }
        viewModelScope.launch {
            eventDeleteGuard.runOrSkip(localId) {
                val result = runCatchingCancellable {
                    repository.deleteLocalEvent(localId)
                }
                result.onSuccess {
                    refreshAll()
                    refreshWidgets()
                    postSnackbar(
                        ru = if (event.isTask) "Задача удалена" else "Событие удалено",
                        en = if (event.isTask) "Task deleted" else "Event deleted"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось удалить событие",
                        en = "Failed to delete event"
                    )
                }
            }
        }
    }

    fun rescheduleEvent(event: CalendarEvent, newStartEpochMillis: Long, newEndEpochMillis: Long) {
        if (event.source != CalendarSource.LOCAL) {
            postSnackbar(
                ru = "Это событие доступно только для чтения",
                en = "This event is read-only"
            )
            return
        }
        val guardKey = parseLocalEventId(event.id) ?: event.uid.hashCode().toLong()
        val safeEnd = newEndEpochMillis.coerceAtLeast(newStartEpochMillis)
        viewModelScope.launch {
            eventRescheduleGuard.runOrSkip(guardKey) {
                val result = runCatchingCancellable {
                    repository.saveLocalEvent(
                        event.copy(
                            startEpochMillis = newStartEpochMillis,
                            endEpochMillis = safeEnd
                        )
                    )
                }
                result.onSuccess {
                    refreshAll()
                    refreshWidgets()
                    postSnackbar(
                        ru = "Событие перенесено",
                        en = "Event rescheduled"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось перенести событие",
                        en = "Failed to reschedule event"
                    )
                }
            }
        }
    }

    fun duplicateEvent(event: CalendarEvent) {
        if (event.source != CalendarSource.LOCAL) {
            postSnackbar(
                ru = "Это событие доступно только для чтения",
                en = "This event is read-only"
            )
            return
        }
        val guardKey = parseLocalEventId(event.id) ?: event.uid.hashCode().toLong()
        viewModelScope.launch {
            eventDuplicateGuard.runOrSkip(guardKey) {
                val result = runCatchingCancellable {
                    repository.saveLocalEvent(
                        event.copy(
                            id = "",
                            uid = "${UUID.randomUUID()}@pharos.local",
                            isCompleted = false
                        )
                    )
                }
                result.onSuccess {
                    refreshAll()
                    refreshWidgets()
                    postSnackbar(
                        ru = "Событие продублировано",
                        en = "Event duplicated"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось продублировать событие",
                        en = "Failed to duplicate event"
                    )
                }
            }
        }
    }

    fun toggleTaskCompleted(event: CalendarEvent) {
        val localId = if (event.source == CalendarSource.LOCAL) parseLocalEventId(event.id) else null
        if (localId == null) {
            postSnackbar(
                ru = "Эту задачу нельзя изменить",
                en = "This task cannot be updated"
            )
            return
        }
        val nextCompleted = !event.isCompleted
        viewModelScope.launch {
            taskToggleGuard.runOrSkip(localId) {
                val result = runCatchingCancellable {
                    repository.setTaskCompleted(localId, nextCompleted)
                }
                result.onSuccess {
                    refreshAll()
                    refreshWidgets()
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось обновить статус задачи",
                        en = "Failed to update task status"
                    )
                }
            }
        }
    }

    fun createLocalCalendar(name: String, colorArgb: Int) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            postSnackbar(
                ru = "Введите название календаря",
                en = "Enter a calendar name"
            )
            return
        }
        viewModelScope.launch {
            calendarSaveGuard.runOrSkip {
                val result = runCatchingCancellable {
                    repository.createLocalCalendar(trimmed, colorArgb)
                }
                result.onSuccess {
                    refreshAll()
                    refreshWidgets()
                    postSnackbar(
                        ru = "Календарь создан",
                        en = "Calendar created"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось создать календарь",
                        en = "Failed to create calendar"
                    )
                }
            }
        }
    }

    fun updateLocalCalendar(calendar: CalendarDescriptor, name: String, colorArgb: Int) {
        if (calendar.source != CalendarSource.LOCAL) {
            postSnackbar(
                ru = "Этот календарь доступен только для чтения",
                en = "This calendar is read-only"
            )
            return
        }
        val localId = calendar.localId ?: parseLocalCalendarId(calendar.id) ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            postSnackbar(
                ru = "Введите название календаря",
                en = "Enter a calendar name"
            )
            return
        }
        viewModelScope.launch {
            calendarSaveGuard.runOrSkip {
                val result = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val existing = dao.getCalendarById(localId) ?: return@withContext false
                        dao.updateCalendar(existing.copy(name = trimmed, colorArgb = colorArgb))
                        true
                    }
                }
                result.onSuccess { updated ->
                    if (!updated) {
                        postSnackbar(
                            ru = "Календарь не найден",
                            en = "Calendar not found"
                        )
                        refreshAll()
                    } else {
                        refreshAll()
                        refreshWidgets()
                        postSnackbar(
                            ru = "Календарь обновлён",
                            en = "Calendar updated"
                        )
                    }
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось обновить календарь",
                        en = "Failed to update calendar"
                    )
                }
            }
        }
    }

    fun deleteLocalCalendar(calendar: CalendarDescriptor) {
        if (calendar.source != CalendarSource.LOCAL) {
            postSnackbar(
                ru = "Этот календарь нельзя удалить",
                en = "This calendar cannot be deleted"
            )
            return
        }
        if (calendar.isDefault) {
            postSnackbar(
                ru = "Нельзя удалить основной календарь",
                en = "Cannot delete the default calendar"
            )
            return
        }
        val localId = calendar.localId ?: parseLocalCalendarId(calendar.id) ?: return
        viewModelScope.launch {
            calendarDeleteGuard.runOrSkip(localId) {
                val result = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val localCalendars = dao.getCalendars()
                        if (localCalendars.size <= 1) {
                            return@withContext text(
                                ru = "Нельзя удалить единственный локальный календарь",
                                en = "Cannot delete the last local calendar"
                            )
                        }
                        val target = localCalendars.firstOrNull { it.id == localId }
                            ?: return@withContext text(
                                ru = "Календарь не найден",
                                en = "Calendar not found"
                            )
                        if (target.isDefault) {
                            return@withContext text(
                                ru = "Нельзя удалить основной календарь",
                                en = "Cannot delete the default calendar"
                            )
                        }
                        dao.getEvents()
                            .asSequence()
                            .filter { it.calendarId == localId }
                            .forEach { entity ->
                                CalendarReminderScheduler.cancelReminder(appContext, entity.id)
                            }
                        dao.deleteEventsForCalendar(localId)
                        dao.deleteCalendar(localId)
                        null
                    }
                }
                result.onSuccess { deletionError ->
                    if (deletionError != null) {
                        postInfoMessage(deletionError)
                        refreshAll()
                    } else {
                        refreshAll()
                        refreshWidgets()
                        postSnackbar(
                            ru = "Календарь удалён",
                            en = "Calendar deleted"
                        )
                    }
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось удалить календарь",
                        en = "Failed to delete calendar"
                    )
                }
            }
        }
    }

    fun toggleCalendarVisibility(calendar: CalendarDescriptor, visible: Boolean) {
        invalidateAllCaches()
        _uiState.update { state ->
            state.copy(
                calendars = state.calendars.map { item ->
                    if (item.id == calendar.id) item.copy(isVisible = visible) else item
                }
            )
        }
        scheduleExpansion()
        viewModelScope.launch {
            runCatchingCancellable {
                repository.setCalendarVisible(calendar, visible)
                refreshWidgets()
            }.onFailure {
                postSnackbar(
                    ru = "Не удалось обновить видимость календаря",
                    en = "Failed to update calendar visibility"
                )
                refreshAll()
            }
        }
    }

    fun exportIcsToUri(uri: Uri) {
        viewModelScope.launch {
            icsExportGuard.runOrSkip {
                val eventsToExport = _uiState.value.allEvents.filter { it.source == CalendarSource.LOCAL }
                val result = repository.exportEventsToIcs(uri, eventsToExport)
                result.onSuccess { count ->
                    postSnackbar(
                        ru = "Экспортировано событий: $count",
                        en = "Exported $count events"
                    )
                }.onFailure { error ->
                    val message = if (error is IllegalArgumentException) {
                        text(
                            ru = "Файл экспорта превышает допустимый размер",
                            en = "Export file exceeds the maximum allowed size"
                        )
                    } else {
                        text(
                            ru = "Не удалось экспортировать календарь",
                            en = "Failed to export calendar"
                        )
                    }
                    _uiState.update { it.copy(pendingSnackbarMessage = message) }
                }
            }
        }
    }

    fun importIcsFromUri(uri: Uri) {
        viewModelScope.launch {
            icsImportGuard.runOrSkip {
                _uiState.update { it.copy(isLoading = true) }
                val outcome = withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        val bytes = readBoundedUriBytes(uri)
                        val calendars = repository.loadCalendars()
                        val defaultLocalId = calendars
                            .firstOrNull { it.source == CalendarSource.LOCAL && it.isDefault }?.localId
                            ?: calendars.firstOrNull { it.source == CalendarSource.LOCAL }?.localId
                            ?: 1L
                        val parsedEvents = IcsCodec.parse(
                            bytes = bytes,
                            defaultCalendarId = formatLocalCalendarId(defaultLocalId),
                            defaultZone = ZoneId.systemDefault()
                        )
                        var savedCount = 0
                        val untitled = text(ru = "Без названия", en = "Untitled")
                        for (parsed in parsedEvents) {
                            val existing = dao.getEventByUid(parsed.uid)
                            val candidate = parsed.copy(
                                id = existing?.let { "local:${it.id}" } ?: "",
                                title = parsed.title.trim().ifEmpty { untitled },
                                endEpochMillis = parsed.endEpochMillis.coerceAtLeast(parsed.startEpochMillis),
                                source = CalendarSource.LOCAL
                            )
                            repository.saveLocalEvent(candidate)
                            savedCount++
                        }
                        savedCount
                    }
                }
                outcome.onSuccess { count ->
                    refreshAll()
                    refreshWidgets()
                    postSnackbar(
                        ru = "Импортировано событий: $count",
                        en = "Imported $count events"
                    )
                }.onFailure { error ->
                    val message = if (error is IllegalArgumentException) {
                        text(
                            ru = "Файл слишком большой для импорта (макс. 4 МБ)",
                            en = "File is too large to import (max 4 MB)"
                        )
                    } else {
                        text(
                            ru = "Не удалось импортировать файл календаря",
                            en = "Failed to import calendar file"
                        )
                    }
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            pendingSnackbarMessage = message
                        )
                    }
                }
            }
        }
    }

    fun saveTemplate(template: EventTemplateEntity) {
        val trimmed = template.title.trim()
        if (trimmed.isEmpty()) {
            postSnackbar(
                ru = "Введите название шаблона",
                en = "Enter a template title"
            )
            return
        }
        viewModelScope.launch {
            templateSaveGuard.runOrSkip {
                val result = runCatchingCancellable {
                    repository.saveTemplate(
                        template.copy(
                            title = trimmed,
                            durationMinutes = template.durationMinutes.coerceAtLeast(15)
                        )
                    )
                }
                result.onSuccess {
                    postSnackbar(
                        ru = "Шаблон сохранён",
                        en = "Template saved"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось сохранить шаблон",
                        en = "Failed to save template"
                    )
                }
            }
        }
    }

    fun deleteTemplate(template: EventTemplateEntity) {
        if (template.id <= 0L) return
        viewModelScope.launch {
            templateDeleteGuard.runOrSkip(template.id) {
                val result = runCatchingCancellable {
                    repository.deleteTemplate(template.id)
                }
                result.onSuccess {
                    postSnackbar(
                        ru = "Шаблон удалён",
                        en = "Template deleted"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось удалить шаблон",
                        en = "Failed to delete template"
                    )
                }
            }
        }
    }

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (passphraseCopy.size < CalendarSyncController.MIN_PASSPHRASE_LENGTH) {
            passphraseCopy.fill('\u0000')
            postSnackbar(
                ru = "Парольная фраза должна содержать не менее ${CalendarSyncController.MIN_PASSPHRASE_LENGTH} символов",
                en = "Passphrase must be at least ${CalendarSyncController.MIN_PASSPHRASE_LENGTH} characters"
            )
            return
        }
        if (vaultExportGuard.isRunning) {
            passphraseCopy.fill('\u0000')
            return
        }
        viewModelScope.launch {
            try {
                vaultExportGuard.runOrSkip {
                    val result = runCatchingCancellable {
                        syncController.exportToSaf(uri, passphraseCopy)
                    }.getOrElse { Result.failure(it) }
                    result.onSuccess { count ->
                        postSnackbar(
                            ru = "Резервная копия сохранена (записей: $count)",
                            en = "Backup saved ($count items)"
                        )
                    }.onFailure {
                        postSnackbar(
                            ru = "Не удалось сохранить резервную копию",
                            en = "Failed to save backup"
                        )
                    }
                }
            } finally {
                passphraseCopy.fill('\u0000')
            }
        }
    }

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (passphraseCopy.isEmpty()) {
            passphraseCopy.fill('\u0000')
            postSnackbar(
                ru = "Введите парольную фразу",
                en = "Enter the backup passphrase"
            )
            return
        }
        if (vaultImportGuard.isRunning) {
            passphraseCopy.fill('\u0000')
            return
        }
        viewModelScope.launch {
            try {
                vaultImportGuard.runOrSkip {
                    _uiState.update { it.copy(isLoading = true) }
                    val result = runCatchingCancellable {
                        syncController.importFromSaf(uri, passphraseCopy)
                    }.getOrElse { Result.failure(it) }
                    result.onSuccess { count ->
                        refreshAll()
                        refreshWidgets()
                        postSnackbar(
                            ru = "Восстановлено записей: $count",
                            en = "Restored $count items"
                        )
                    }.onFailure { error ->
                        val message = if (error is DecryptionAuthException) {
                            text(
                                ru = "Неверная парольная фраза или повреждённый файл",
                                en = "Wrong passphrase or corrupted backup file"
                            )
                        } else {
                            text(
                                ru = "Не удалось восстановить резервную копию",
                                en = "Failed to restore backup"
                            )
                        }
                        _uiState.update { state ->
                            state.copy(
                                isLoading = false,
                                pendingSnackbarMessage = message
                            )
                        }
                    }
                }
            } finally {
                passphraseCopy.fill('\u0000')
            }
        }
    }

    fun refreshSyncState(
        passphraseConfigured: Boolean = false,
        isBusy: Boolean = false,
        inlineError: String? = null
    ) {
        viewModelScope.launch {
            val state = syncController.buildSyncSetupUiState(
                passphraseConfigured = passphraseConfigured,
                isBusy = isBusy,
                inlineError = inlineError
            )
            _syncSetupState.value = state
        }
    }

    fun saveSafFolder(uri: Uri) {
        syncController.saveSafFolderUri(uri)
        refreshSyncState(passphraseConfigured = _syncSetupState.value.passphraseConfigured)
        postSnackbar(
            ru = "Папка синхронизации выбрана",
            en = "Sync folder selected"
        )
    }

    fun disconnectSync() {
        syncController.saveSafFolderUri(null)
        syncController.saveProvider(null)
        refreshSyncState(passphraseConfigured = false)
        postSnackbar(
            ru = "Синхронизация отключена",
            en = "Sync disconnected"
        )
    }

    fun toggleWifiOnly(enabled: Boolean) {
        syncController.setWifiOnly(enabled)
        refreshSyncState(passphraseConfigured = _syncSetupState.value.passphraseConfigured)
    }

    fun toggleChargingOnly(enabled: Boolean) {
        syncController.setChargingOnly(enabled)
        refreshSyncState(passphraseConfigured = _syncSetupState.value.passphraseConfigured)
    }

    fun syncNowWithSaf(passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (passphraseCopy.isEmpty()) {
            passphraseCopy.fill('\u0000')
            postSnackbar(
                ru = "Введите парольную фразу",
                en = "Enter a sync passphrase"
            )
            return
        }
        if (syncGuard.isRunning) {
            passphraseCopy.fill('\u0000')
            return
        }
        viewModelScope.launch {
            try {
                syncGuard.runOrSkip {
                    refreshSyncState(passphraseConfigured = true, isBusy = true)
                    val syncOutcome = runCatchingCancellable {
                        syncController.syncWithSafBridge(passphraseCopy)
                    }
                    syncOutcome.onSuccess { (result, itemCount) ->
                        when (result) {
                            is SyncResult.Success -> {
                                val conflictCount = result.conflicts.size
                                _uiState.update { state -> state.copy(syncConflicts = result.conflicts) }
                                refreshAll()
                                refreshWidgets()
                                refreshSyncState(passphraseConfigured = true, isBusy = false)
                                if (conflictCount > 0) {
                                    postSnackbar(
                                        ru = "Синхронизация завершена (записей: $itemCount, конфликтов: $conflictCount)",
                                        en = "Sync completed ($itemCount items, $conflictCount conflicts)"
                                    )
                                } else {
                                    postSnackbar(
                                        ru = "Синхронизация завершена (записей: $itemCount)",
                                        en = "Sync completed ($itemCount items)"
                                    )
                                }
                            }
                            is SyncResult.Skipped -> {
                                refreshSyncState(passphraseConfigured = true, isBusy = false)
                                postInfoMessage(result.reason)
                            }
                            is SyncResult.Failure -> {
                                refreshSyncState(
                                    passphraseConfigured = true,
                                    isBusy = false,
                                    inlineError = result.message
                                )
                                postInfoMessage(result.message)
                            }
                        }
                    }.onFailure {
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        postSnackbar(
                            ru = "Не удалось выполнить синхронизацию",
                            en = "Failed to sync calendar"
                        )
                    }
                }
            } finally {
                passphraseCopy.fill('\u0000')
            }
        }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            runCatchingCancellable {
                syncController.clearAuditLog()
            }.onSuccess {
                postSnackbar(
                    ru = "Журнал сети очищен",
                    en = "Network audit log cleared"
                )
            }.onFailure {
                postSnackbar(
                    ru = "Не удалось очистить журнал сети",
                    en = "Failed to clear network audit log"
                )
            }
        }
    }

    fun showOAuthNotConfiguredMessage() {
        if (syncController.isOfflineFlavor()) {
            postSnackbar(
                ru = "Облачная синхронизация недоступна в офлайн-версии. Используйте локальную папку или файл резервной копии.",
                en = "Cloud sync isn't available in the offline edition. Use a local folder or a backup file."
            )
        } else {
            postSnackbar(
                ru = "Облачное подключение пока недоступно. Используйте локальную папку или файл резервной копии.",
                en = "Cloud connection isn't available yet. Use a local folder or a backup file."
            )
        }
    }

    fun postInfoMessage(message: String) {
        if (message.isBlank()) return
        _uiState.update { state -> state.copy(pendingSnackbarMessage = message) }
    }

    fun clearSnackbar() {
        _uiState.update { current ->
            if (current.pendingSnackbarMessage == null) current
            else current.copy(pendingSnackbarMessage = null)
        }
    }

    private fun observeTemplates() {
        viewModelScope.launch {
            dao.observeTemplates()
                .catch { /* Keep last known templates if observation fails. */ }
                .collect { templates ->
                    _uiState.update { state -> state.copy(templates = templates) }
                }
        }
    }

    private fun invalidateAllCaches() {
        dataGeneration += 1L
        expansionJob?.cancel()
        derivedRangeJob?.cancel()
        synchronized(visibleEventsCacheLock) {
            cachedVisibleEventsGeneration = -1L
            cachedVisibleEvents = null
        }
        yearRangeCache.clear()
        yearHeatmapCache.clear()
        monthGridCache.clear()
        weekLayoutCache.clear()
    }

    private fun resolveVisibleEvents(
        events: List<CalendarEvent>,
        calendars: List<CalendarDescriptor>,
        preferences: CalendarPreferences,
        generation: Long
    ): List<CalendarEvent> {
        synchronized(visibleEventsCacheLock) {
            val cached = cachedVisibleEvents
            if (cached != null && cachedVisibleEventsGeneration == generation) {
                return cached
            }
        }
        val computed = filterVisibleEvents(events, calendars, preferences)
        synchronized(visibleEventsCacheLock) {
            if (generation == dataGeneration) {
                cachedVisibleEventsGeneration = generation
                cachedVisibleEvents = computed
            }
        }
        return computed
    }

    private fun weekStartFor(date: LocalDate, startOnMonday: Boolean): LocalDate =
        TimeGridLayoutEngine.visibleDates(date, TimeGridMode.FULL_WEEK, startOnMonday).first()

    private fun scheduleExpansion() {
        val snapshot = _uiState.value
        val version = ++expansionVersion
        val generation = dataGeneration
        val displayZone = ZoneId.systemDefault()
        val yearKey = YearRangeKey(snapshot.displayedYear, displayZone.id)
        val monthKey = MonthGridKey(
            yearMonth = snapshot.displayedMonth,
            startOnMonday = snapshot.preferences.startOnMonday,
            zoneId = displayZone.id
        )
        val weekStart = weekStartFor(snapshot.selectedDate, snapshot.preferences.startOnMonday)
        val weekKey = WeekLayoutKey(
            weekStart = weekStart,
            startOnMonday = snapshot.preferences.startOnMonday,
            zoneId = displayZone.id
        )

        expansionJob?.cancel()
        val cachedExpansion = yearRangeCache.get(yearKey)
        if (cachedExpansion != null) {
            val cachedHeatmap = yearHeatmapCache.get(yearKey)
            val cachedMonth = monthGridCache.get(monthKey)
            val cachedWeek = weekLayoutCache.get(weekKey)
            _uiState.update { state ->
                state.copy(
                    expandedOccurrences = cachedExpansion.expandedOccurrences,
                    occurrencesByDate = cachedExpansion.occurrencesByDate,
                    yearHeatmapCounts = cachedHeatmap ?: state.yearHeatmapCounts,
                    monthOccurrencesByDate = cachedMonth ?: state.monthOccurrencesByDate,
                    weekLayoutByDate = cachedWeek ?: state.weekLayoutByDate
                )
            }
            if (cachedHeatmap == null || cachedMonth == null || cachedWeek == null) {
                scheduleDerivedRangeRefresh(
                    updateMonth = cachedMonth == null,
                    updateWeek = cachedWeek == null,
                    updateHeatmap = cachedHeatmap == null
                )
            }
            scheduleSearchFilter()
            return
        }

        val windowStart = LocalDate.of(snapshot.displayedYear, 1, 1).minusMonths(1)
        val windowEnd = LocalDate.of(snapshot.displayedYear, 12, 31).plusMonths(1)

        expansionJob = viewModelScope.launch {
            val (expanded, byDate, heatmapCounts, monthSlice, weekLayout) = withContext(Dispatchers.Default) {
                // Keep searchQuery strictly out of shared occurrences so FreeSlotFinder,
                // MonthView, TimeGrid, and YearHeatmap always see every visible busy event.
                val visibleEvents = resolveVisibleEvents(
                    events = snapshot.allEvents,
                    calendars = snapshot.calendars,
                    preferences = snapshot.preferences,
                    generation = generation
                )
                val occurrences = expandAll(visibleEvents, windowStart, windowEnd, displayZone)
                val grouped = occurrences.groupBy { it.displayDate }
                val heatmap = computeYearHeatmapCounts(snapshot.displayedYear, grouped)
                val monthGrid = computeMonthGridSlice(
                    month = snapshot.displayedMonth,
                    startOnMonday = snapshot.preferences.startOnMonday,
                    byDate = grouped
                )
                val weekBlocks = computeWeekLayoutIfInRange(
                    weekStart = weekStart,
                    startOnMonday = snapshot.preferences.startOnMonday,
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    byDate = grouped,
                    zone = displayZone
                )
                ExpansionPayload(occurrences, grouped, heatmap, monthGrid, weekBlocks)
            }
            if (version != expansionVersion || generation != dataGeneration) return@launch
            yearRangeCache.put(yearKey, CachedExpansion(expanded, byDate))
            yearHeatmapCache.put(yearKey, heatmapCounts)
            monthGridCache.put(monthKey, monthSlice)
            if (weekLayout != null) {
                weekLayoutCache.put(weekKey, weekLayout)
            }
            _uiState.update { state ->
                state.copy(
                    expandedOccurrences = expanded,
                    occurrencesByDate = byDate,
                    yearHeatmapCounts = heatmapCounts,
                    monthOccurrencesByDate = monthSlice,
                    weekLayoutByDate = weekLayout ?: emptyMap()
                )
            }
            scheduleSearchFilter()
        }
    }

    private fun scheduleDerivedRangeRefresh(
        updateMonth: Boolean,
        updateWeek: Boolean,
        updateHeatmap: Boolean = false
    ) {
        if (!updateMonth && !updateWeek && !updateHeatmap) return
        val snapshot = _uiState.value
        val displayZone = ZoneId.systemDefault()
        val yearKey = YearRangeKey(snapshot.displayedYear, displayZone.id)
        val startOnMonday = snapshot.preferences.startOnMonday
        val monthKey = MonthGridKey(snapshot.displayedMonth, startOnMonday, displayZone.id)
        val weekStart = weekStartFor(snapshot.selectedDate, startOnMonday)
        val weekKey = WeekLayoutKey(weekStart, startOnMonday, displayZone.id)

        val cachedMonth = if (updateMonth) monthGridCache.get(monthKey) else null
        val cachedWeek = if (updateWeek) weekLayoutCache.get(weekKey) else null
        val cachedHeatmap = if (updateHeatmap) yearHeatmapCache.get(yearKey) else null

        if (cachedMonth != null || cachedWeek != null || cachedHeatmap != null) {
            _uiState.update { state ->
                state.copy(
                    monthOccurrencesByDate = cachedMonth ?: state.monthOccurrencesByDate,
                    weekLayoutByDate = cachedWeek ?: state.weekLayoutByDate,
                    yearHeatmapCounts = cachedHeatmap ?: state.yearHeatmapCounts
                )
            }
        }

        val needMonth = updateMonth && cachedMonth == null
        val needWeek = updateWeek && cachedWeek == null
        val needHeatmap = updateHeatmap && cachedHeatmap == null
        if (!needMonth && !needWeek && !needHeatmap) return

        val generation = dataGeneration
        val version = ++derivedRangeVersion
        val sourceByDate = yearRangeCache.get(yearKey)?.occurrencesByDate ?: snapshot.occurrencesByDate
        val weekRangeKey = YearRangeKey(weekStart.year, displayZone.id)
        val weekSourceByDate = yearRangeCache.get(weekRangeKey)?.occurrencesByDate ?: sourceByDate
        val weekWindowStart = LocalDate.of(weekStart.year, 1, 1).minusMonths(1)
        val weekWindowEnd = LocalDate.of(weekStart.year, 12, 31).plusMonths(1)
        val weekSourceAvailable = yearRangeCache.get(weekRangeKey) != null ||
            (weekStart.year == snapshot.displayedYear && sourceByDate.isNotEmpty())

        derivedRangeJob?.cancel()
        derivedRangeJob = viewModelScope.launch {
            val (nextMonth, nextWeek, nextHeatmap) = withContext(Dispatchers.Default) {
                val monthResult = if (needMonth) {
                    computeMonthGridSlice(snapshot.displayedMonth, startOnMonday, sourceByDate)
                } else {
                    null
                }
                val weekResult = if (needWeek && weekSourceAvailable) {
                    computeWeekLayoutIfInRange(
                        weekStart = weekStart,
                        startOnMonday = startOnMonday,
                        windowStart = weekWindowStart,
                        windowEnd = weekWindowEnd,
                        byDate = weekSourceByDate,
                        zone = displayZone
                    )
                } else {
                    null
                }
                val heatmapResult = if (needHeatmap) {
                    computeYearHeatmapCounts(snapshot.displayedYear, sourceByDate)
                } else {
                    null
                }
                Triple(monthResult, weekResult, heatmapResult)
            }
            if (version != derivedRangeVersion || generation != dataGeneration) return@launch
            if (nextMonth != null && yearRangeCache.get(yearKey) != null) {
                monthGridCache.put(monthKey, nextMonth)
            }
            if (nextWeek != null) {
                weekLayoutCache.put(weekKey, nextWeek)
            }
            if (nextHeatmap != null && yearRangeCache.get(yearKey) != null) {
                yearHeatmapCache.put(yearKey, nextHeatmap)
            }
            _uiState.update { state ->
                state.copy(
                    monthOccurrencesByDate = nextMonth ?: state.monthOccurrencesByDate,
                    weekLayoutByDate = nextWeek ?: state.weekLayoutByDate,
                    yearHeatmapCounts = nextHeatmap ?: state.yearHeatmapCounts
                )
            }
        }
    }

    private data class ExpansionPayload(
        val expanded: List<ExpandedOccurrence>,
        val byDate: Map<LocalDate, List<ExpandedOccurrence>>,
        val heatmapCounts: Map<LocalDate, Int>,
        val monthSlice: Map<LocalDate, List<ExpandedOccurrence>>,
        val weekLayout: Map<LocalDate, List<PositionedTimeBlock>>?
    )

    private fun computeYearHeatmapCounts(
        year: Int,
        byDate: Map<LocalDate, List<ExpandedOccurrence>>
    ): Map<LocalDate, Int> {
        val counts = HashMap<LocalDate, Int>()
        for ((date, list) in byDate) {
            if (date.year == year && list.isNotEmpty()) {
                counts[date] = list.size
            }
        }
        return counts
    }

    private fun computeMonthGridSlice(
        month: YearMonth,
        startOnMonday: Boolean,
        byDate: Map<LocalDate, List<ExpandedOccurrence>>
    ): Map<LocalDate, List<ExpandedOccurrence>> {
        val firstDay = month.atDay(1)
        val lastDay = month.atEndOfMonth()
        val gridStart = weekStartFor(firstDay, startOnMonday)
        val gridEnd = TimeGridLayoutEngine.visibleDates(lastDay, TimeGridMode.FULL_WEEK, startOnMonday).last()
        val slice = LinkedHashMap<LocalDate, List<ExpandedOccurrence>>()
        var cursor = gridStart
        while (!cursor.isAfter(gridEnd)) {
            val dayItems = byDate[cursor]
            if (!dayItems.isNullOrEmpty()) {
                slice[cursor] = dayItems
            }
            cursor = cursor.plusDays(1)
        }
        return slice
    }

    private fun computeWeekLayoutIfInRange(
        weekStart: LocalDate,
        startOnMonday: Boolean,
        windowStart: LocalDate,
        windowEnd: LocalDate,
        byDate: Map<LocalDate, List<ExpandedOccurrence>>,
        zone: ZoneId
    ): Map<LocalDate, List<PositionedTimeBlock>>? {
        val weekDates = TimeGridLayoutEngine.visibleDates(weekStart, TimeGridMode.FULL_WEEK, startOnMonday)
        val weekEnd = weekDates.last()
        if (weekStart.isBefore(windowStart) || weekEnd.isAfter(windowEnd)) {
            return null
        }
        val layout = LinkedHashMap<LocalDate, List<PositionedTimeBlock>>(weekDates.size)
        for (date in weekDates) {
            val dayOccurrences = byDate[date].orEmpty()
            layout[date] = TimeGridLayoutEngine.layoutDay(date, dayOccurrences, zone)
        }
        return layout
    }

    private fun scheduleSearchFilter() {
        val snapshot = _uiState.value
        val version = ++searchVersion
        val generation = dataGeneration
        val locale = Locale.getDefault()

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val (filteredAgenda, matchingOccurrences) = withContext(Dispatchers.Default) {
                val visibleEvents = resolveVisibleEvents(
                    events = snapshot.allEvents,
                    calendars = snapshot.calendars,
                    preferences = snapshot.preferences,
                    generation = generation
                )
                val normalizedQuery = snapshot.searchQuery.trim().lowercase(locale)
                if (normalizedQuery.isEmpty()) {
                    visibleEvents to emptyList()
                } else {
                    val matchedEvents = visibleEvents.filter { event ->
                        matchesSearchQuery(event, normalizedQuery, locale)
                    }
                    val matchedOccurrences = snapshot.expandedOccurrences.filter { occurrence ->
                        matchesSearchQuery(occurrence.event, normalizedQuery, locale)
                    }
                    matchedEvents to matchedOccurrences
                }
            }
            if (version != searchVersion || generation != dataGeneration) return@launch
            _uiState.update { state ->
                state.copy(
                    filteredAgendaEvents = filteredAgenda,
                    searchResults = matchingOccurrences
                )
            }
        }
    }

    private fun filterVisibleEvents(
        events: List<CalendarEvent>,
        calendars: List<CalendarDescriptor>,
        preferences: CalendarPreferences
    ): List<CalendarEvent> {
        val visibleCalendarIds = calendars.asSequence()
            .filter { it.isVisible }
            .mapTo(HashSet()) { it.id }
        val filterByCalendars = calendars.isNotEmpty()

        return events.filter { event ->
            if (event.source == CalendarSource.BIRTHDAY && !preferences.showBirthdays) return@filter false
            if (event.source == CalendarSource.SYSTEM && !preferences.showSystemCalendars) return@filter false
            if (filterByCalendars && event.calendarId !in visibleCalendarIds) return@filter false
            true
        }
    }

    private fun matchesSearchQuery(
        event: CalendarEvent,
        normalizedQuery: String,
        locale: Locale
    ): Boolean = event.title.lowercase(locale).contains(normalizedQuery) ||
        event.description.lowercase(locale).contains(normalizedQuery) ||
        event.location.lowercase(locale).contains(normalizedQuery) ||
        event.attendees.any { it.lowercase(locale).contains(normalizedQuery) }

    private fun readBoundedUriBytes(uri: Uri): ByteArray {
        val stream = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open input stream")
        return stream.use { input -> readBoundedBytes(input, IcsCodec.MAX_ICS_BYTES) }
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            require(total <= maxBytes) { "ICS payload exceeds $maxBytes bytes" }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun loadPreferences(): CalendarPreferences = CalendarPreferences(
        startOnMonday = prefs.getBoolean(KEY_START_ON_MONDAY, true),
        showWeekNumbers = prefs.getBoolean(KEY_SHOW_WEEK_NUMBERS, true),
        highlightWeekends = prefs.getBoolean(KEY_HIGHLIGHT_WEEKENDS, true),
        showBirthdays = prefs.getBoolean(KEY_SHOW_BIRTHDAYS, true),
        showSystemCalendars = prefs.getBoolean(KEY_SHOW_SYSTEM_CALENDARS, true),
        defaultReminderMinutes = prefs.getInt(KEY_DEFAULT_REMINDER_MINUTES, 15).coerceAtLeast(-1)
    )

    private fun persistPreferences(next: CalendarPreferences) {
        prefs.edit()
            .putBoolean(KEY_START_ON_MONDAY, next.startOnMonday)
            .putBoolean(KEY_SHOW_WEEK_NUMBERS, next.showWeekNumbers)
            .putBoolean(KEY_HIGHLIGHT_WEEKENDS, next.highlightWeekends)
            .putBoolean(KEY_SHOW_BIRTHDAYS, next.showBirthdays)
            .putBoolean(KEY_SHOW_SYSTEM_CALENDARS, next.showSystemCalendars)
            .putInt(KEY_DEFAULT_REMINDER_MINUTES, next.defaultReminderMinutes)
            .apply()
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun refreshWidgets() {
        runCatching { CalendarWidgetUpdater.refreshAll(appContext) }
    }

    private fun postSnackbar(ru: String, en: String) {
        _uiState.update { state -> state.copy(pendingSnackbarMessage = text(ru = ru, en = en)) }
    }

    private fun text(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en
}
