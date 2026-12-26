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
import team.pharos.calendar.core.IcsCodec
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
    private var expansionVersion: Long = 0L

    init {
        observeTemplates()
        refreshAll()
        refreshSyncState()
    }

    fun selectTab(tab: PharosCalendarTab) {
        _uiState.update { current ->
            if (current.activeTab == tab) current else current.copy(activeTab = tab)
        }
    }

    fun selectDate(date: LocalDate) {
        val boundedYear = date.year.coerceIn(MIN_SUPPORTED_YEAR, MAX_SUPPORTED_YEAR)
        val normalizedDate = if (date.year == boundedYear) date else date.withYear(boundedYear)
        val targetMonth = YearMonth.from(normalizedDate)
        val yearChanged = _uiState.value.displayedYear != normalizedDate.year
        _uiState.update { current ->
            current.copy(
                selectedDate = normalizedDate,
                displayedMonth = targetMonth,
                displayedYear = normalizedDate.year
            )
        }
        if (yearChanged) {
            scheduleExpansion()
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
        _uiState.update { state ->
            state.copy(
                displayedMonth = nextMonth,
                displayedYear = nextMonth.year
            )
        }
        if (yearChanged) {
            scheduleExpansion()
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
        scheduleExpansion()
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
            try {
                val currentPrefs = _uiState.value.preferences
                val calendars = repository.loadCalendars()
                val events = repository.loadAllEvents(
                    includeSystem = currentPrefs.showSystemCalendars,
                    includeBirthdays = currentPrefs.showBirthdays
                )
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
            } catch (_: Exception) {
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
            try {
                val trimmedTitle = event.title.trim().ifEmpty {
                    text(ru = "Без названия", en = "Untitled")
                }
                val normalized = event.copy(
                    title = trimmedTitle,
                    endEpochMillis = event.endEpochMillis.coerceAtLeast(event.startEpochMillis)
                )
                repository.saveLocalEvent(normalized)
                refreshAll()
                refreshWidgets()
                postSnackbar(
                    ru = if (event.isTask) "Задача сохранена" else "Событие сохранено",
                    en = if (event.isTask) "Task saved" else "Event saved"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось сохранить событие",
                    en = "Failed to save event"
                )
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
            try {
                repository.deleteLocalEvent(localId)
                refreshAll()
                refreshWidgets()
                postSnackbar(
                    ru = if (event.isTask) "Задача удалена" else "Событие удалено",
                    en = if (event.isTask) "Task deleted" else "Event deleted"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось удалить событие",
                    en = "Failed to delete event"
                )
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
        val safeEnd = newEndEpochMillis.coerceAtLeast(newStartEpochMillis)
        viewModelScope.launch {
            try {
                repository.saveLocalEvent(
                    event.copy(
                        startEpochMillis = newStartEpochMillis,
                        endEpochMillis = safeEnd
                    )
                )
                refreshAll()
                refreshWidgets()
                postSnackbar(
                    ru = "Событие перенесено",
                    en = "Event rescheduled"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось перенести событие",
                    en = "Failed to reschedule event"
                )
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
        viewModelScope.launch {
            try {
                repository.saveLocalEvent(
                    event.copy(
                        id = "",
                        uid = "${UUID.randomUUID()}@pharos.local",
                        isCompleted = false
                    )
                )
                refreshAll()
                refreshWidgets()
                postSnackbar(
                    ru = "Событие продублировано",
                    en = "Event duplicated"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось продублировать событие",
                    en = "Failed to duplicate event"
                )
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
            try {
                repository.setTaskCompleted(localId, nextCompleted)
                refreshAll()
                refreshWidgets()
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось обновить статус задачи",
                    en = "Failed to update task status"
                )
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
            try {
                repository.createLocalCalendar(trimmed, colorArgb)
                refreshAll()
                refreshWidgets()
                postSnackbar(
                    ru = "Календарь создан",
                    en = "Calendar created"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось создать календарь",
                    en = "Failed to create calendar"
                )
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
            try {
                val updated = withContext(Dispatchers.IO) {
                    val existing = dao.getCalendarById(localId) ?: return@withContext false
                    dao.updateCalendar(existing.copy(name = trimmed, colorArgb = colorArgb))
                    true
                }
                if (!updated) {
                    postSnackbar(
                        ru = "Календарь не найден",
                        en = "Calendar not found"
                    )
                    refreshAll()
                    return@launch
                }
                refreshAll()
                refreshWidgets()
                postSnackbar(
                    ru = "Календарь обновлён",
                    en = "Calendar updated"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось обновить календарь",
                    en = "Failed to update calendar"
                )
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
            try {
                val deletionError = withContext(Dispatchers.IO) {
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
                if (deletionError != null) {
                    postInfoMessage(deletionError)
                    refreshAll()
                    return@launch
                }
                refreshAll()
                refreshWidgets()
                postSnackbar(
                    ru = "Календарь удалён",
                    en = "Calendar deleted"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось удалить календарь",
                    en = "Failed to delete calendar"
                )
            }
        }
    }

    fun toggleCalendarVisibility(calendar: CalendarDescriptor, visible: Boolean) {
        _uiState.update { state ->
            state.copy(
                calendars = state.calendars.map { item ->
                    if (item.id == calendar.id) item.copy(isVisible = visible) else item
                }
            )
        }
        scheduleExpansion()
        viewModelScope.launch {
            try {
                repository.setCalendarVisible(calendar, visible)
                refreshWidgets()
            } catch (_: Exception) {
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
            val snapshot = _uiState.value
            val eventsToExport = snapshot.allEvents.filter { it.source == CalendarSource.LOCAL }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = IcsCodec.serialize(eventsToExport)
                    val stream = appContext.contentResolver.openOutputStream(uri)
                        ?: throw IOException("Unable to open output stream")
                    stream.use { output ->
                        output.write(payload)
                        output.flush()
                    }
                    eventsToExport.size
                }
            }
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

    fun importIcsFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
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
                        en = "ICS file is too large to import (max 4 MB)"
                    )
                } else {
                    text(
                        ru = "Не удалось импортировать файл ICS",
                        en = "Failed to import ICS file"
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
            try {
                dao.upsertTemplate(
                    template.copy(
                        title = trimmed,
                        durationMinutes = template.durationMinutes.coerceAtLeast(15)
                    )
                )
                postSnackbar(
                    ru = "Шаблон сохранён",
                    en = "Template saved"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось сохранить шаблон",
                    en = "Failed to save template"
                )
            }
        }
    }

    fun deleteTemplate(template: EventTemplateEntity) {
        if (template.id <= 0L) return
        viewModelScope.launch {
            try {
                dao.deleteTemplate(template.id)
                postSnackbar(
                    ru = "Шаблон удалён",
                    en = "Template deleted"
                )
            } catch (_: Exception) {
                postSnackbar(
                    ru = "Не удалось удалить шаблон",
                    en = "Failed to delete template"
                )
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
        viewModelScope.launch {
            try {
                val result = syncController.exportToSaf(uri, passphraseCopy)
                result.onSuccess { count ->
                    postSnackbar(
                        ru = "Резервная копия сохранена (объектов: $count)",
                        en = "Encrypted backup saved ($count items)"
                    )
                }.onFailure {
                    postSnackbar(
                        ru = "Не удалось сохранить резервную копию",
                        en = "Failed to save encrypted backup"
                    )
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
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val result = syncController.importFromSaf(uri, passphraseCopy)
                result.onSuccess { count ->
                    refreshAll()
                    refreshWidgets()
                    postSnackbar(
                        ru = "Восстановлено объектов: $count",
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
                            en = "Failed to restore encrypted backup"
                        )
                    }
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            pendingSnackbarMessage = message
                        )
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
        viewModelScope.launch {
            try {
                refreshSyncState(passphraseConfigured = true, isBusy = true)
                val (result, itemCount) = syncController.syncWithSafBridge(passphraseCopy)
                when (result) {
                    is SyncResult.Success -> {
                        refreshAll()
                        refreshWidgets()
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        postSnackbar(
                            ru = "Синхронизация завершена (объектов: $itemCount)",
                            en = "Sync completed ($itemCount items)"
                        )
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
            } finally {
                passphraseCopy.fill('\u0000')
            }
        }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            try {
                syncController.clearAuditLog()
                postSnackbar(
                    ru = "Журнал сети очищен",
                    en = "Network audit log cleared"
                )
            } catch (_: Exception) {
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
                ru = "Облачная синхронизация отключена в офлайн-версии. Используйте папку SAF или .phvault.",
                en = "Cloud sync is disabled in Offline edition. Use a SAF folder or .phvault backup."
            )
        } else {
            postSnackbar(
                ru = "Облачный OAuth не настроен в этой сборке. Используйте папку SAF или .phvault.",
                en = "Cloud OAuth is not configured in this build. Use a SAF folder or .phvault backup."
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

    private fun scheduleExpansion() {
        val snapshot = _uiState.value
        val version = ++expansionVersion
        val windowStart = LocalDate.of(snapshot.displayedYear, 1, 1).minusMonths(1)
        val windowEnd = LocalDate.of(snapshot.displayedYear, 12, 31).plusMonths(1)
        val displayZone = ZoneId.systemDefault()

        expansionJob?.cancel()
        expansionJob = viewModelScope.launch {
            val (expanded, byDate) = withContext(Dispatchers.Default) {
                val filtered = filterEventsForDisplay(
                    events = snapshot.allEvents,
                    calendars = snapshot.calendars,
                    preferences = snapshot.preferences,
                    query = snapshot.searchQuery
                )
                val occurrences = expandAll(filtered, windowStart, windowEnd, displayZone)
                occurrences to occurrences.groupBy { it.displayDate }
            }
            if (version != expansionVersion) return@launch
            _uiState.update { state ->
                state.copy(
                    expandedOccurrences = expanded,
                    occurrencesByDate = byDate
                )
            }
        }
    }

    private fun filterEventsForDisplay(
        events: List<CalendarEvent>,
        calendars: List<CalendarDescriptor>,
        preferences: CalendarPreferences,
        query: String
    ): List<CalendarEvent> {
        val visibleCalendarIds = calendars.asSequence()
            .filter { it.isVisible }
            .mapTo(HashSet()) { it.id }
        val normalizedQuery = query.trim().lowercase(Locale.ROOT)
        val filterByCalendars = calendars.isNotEmpty()

        return events.filter { event ->
            if (event.source == CalendarSource.BIRTHDAY && !preferences.showBirthdays) return@filter false
            if (event.source == CalendarSource.SYSTEM && !preferences.showSystemCalendars) return@filter false
            if (filterByCalendars && event.calendarId !in visibleCalendarIds) return@filter false
            if (normalizedQuery.isNotEmpty()) {
                val matches = event.title.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    event.description.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    event.location.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    event.attendees.any { it.lowercase(Locale.ROOT).contains(normalizedQuery) }
                if (!matches) return@filter false
            }
            true
        }
    }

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
