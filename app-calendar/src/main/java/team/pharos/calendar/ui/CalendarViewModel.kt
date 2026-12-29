package team.pharos.calendar.ui

import android.Manifest
import android.app.Application
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.data.CalendarRepository
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.calendar.data.PharosCalendarDatabase
import team.pharos.calendar.data.parseLocalCalendarId
import team.pharos.calendar.data.parseLocalEventId
import team.pharos.calendar.reminder.CalendarReminderScheduler
import team.pharos.calendar.sync.CalendarSyncController
import team.pharos.calendar.widget.CalendarWidgetUpdater
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.runCatchingCancellable
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

internal const val CALENDAR_OBSERVER_DEBOUNCE_MS: Long = 300L

internal fun shouldApplyCalendarSnapshot(
    requestGeneration: Long,
    latestGeneration: Long
): Boolean = requestGeneration > 0L && requestGeneration == latestGeneration

internal fun shouldRegisterCalendarObserver(
    hasPermission: Boolean,
    isAlreadyRegistered: Boolean,
    isCleared: Boolean = false
): Boolean = hasPermission && !isAlreadyRegistered && !isCleared

private const val MIN_SUPPORTED_YEAR = 1970
private const val MAX_SUPPORTED_YEAR = 2100
private const val AUDIT_FLOW_STOP_TIMEOUT_MS = 5_000L

class CalendarViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val preferencesStore = CalendarVmPreferencesStore(appContext)
    private val repository = CalendarRepository(appContext)
    private val dao = PharosCalendarDatabase.getInstance(appContext).calendarDao()
    val syncController = CalendarSyncController(appContext)

    private val _uiState = MutableStateFlow(
        CalendarUiState(
            preferences = preferencesStore.load(),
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

    private val projectionEngine = CalendarVmProjectionEngine(viewModelScope, _uiState)
    private val transferAndSync = CalendarVmTransferAndSyncCoordinator(
        appContext = appContext,
        scope = viewModelScope,
        repository = repository,
        dao = dao,
        syncController = syncController,
        uiState = _uiState,
        syncSetupState = _syncSetupState,
        onDataMutated = {
            refreshAll()
            refreshWidgets()
        },
        onPostSnackbar = ::postSnackbar,
        onPostInfoMessage = ::postInfoMessage
    )

    private val observerLock = Any()
    private val loadGeneration = AtomicLong(0L)
    @Volatile
    private var isCleared = false
    @Volatile
    private var calendarEventsObserver: ContentObserver? = null
    @Volatile
    private var contactsContentObserver: ContentObserver? = null
    private var observerDebounceJob: Job? = null
    private var refreshJob: Job? = null

    private val eventSaveGuard = IdempotentActionGuard()
    private val eventDeleteGuard = KeyedActionGuard<Long>()
    private val eventRescheduleGuard = KeyedActionGuard<Long>()
    private val eventDuplicateGuard = KeyedActionGuard<Long>()
    private val taskToggleGuard = KeyedActionGuard<Long>()
    private val calendarSaveGuard = IdempotentActionGuard()
    private val calendarDeleteGuard = KeyedActionGuard<Long>()
    private val templateSaveGuard = IdempotentActionGuard()
    private val templateDeleteGuard = KeyedActionGuard<Long>()

    init {
        observeTemplates()
        ensureObserversRegistered()
        refreshAll()
        refreshSyncState()
    }

    override fun onCleared() {
        isCleared = true
        loadGeneration.incrementAndGet()
        cancelPendingObserverRefresh()
        refreshJob?.cancel()
        refreshJob = null
        projectionEngine.cancelAllJobs()
        unregisterCalendarEventsObserver()
        unregisterContactsObserver()
        super.onCleared()
    }

    fun ensureObserversRegistered() {
        if (isCleared) return
        val hasCalendar = hasPermission(Manifest.permission.READ_CALENDAR)
        val hasContacts = hasPermission(Manifest.permission.READ_CONTACTS)

        if (!hasCalendar && calendarEventsObserver != null) unregisterCalendarEventsObserver()
        if (!hasContacts && contactsContentObserver != null) unregisterContactsObserver()
        if (!hasCalendar && !hasContacts) {
            cancelPendingObserverRefresh()
            return
        }

        val needsCalendar = shouldRegisterCalendarObserver(hasCalendar, calendarEventsObserver != null, isCleared)
        val needsContacts = shouldRegisterCalendarObserver(hasContacts, contactsContentObserver != null, isCleared)
        if (!needsCalendar && !needsContacts) return

        synchronized(observerLock) {
            if (isCleared) return
            val resolver = appContext.contentResolver
            val handler = Handler(Looper.getMainLooper())

            val liveHasCalendar = hasPermission(Manifest.permission.READ_CALENDAR)
            if (!liveHasCalendar) {
                unregisterCalendarEventsObserverLocked()
            } else if (shouldRegisterCalendarObserver(true, calendarEventsObserver != null, isCleared)) {
                calendarEventsObserver = registerObserverSafely(resolver, handler, CalendarContract.Events.CONTENT_URI)
            }

            val liveHasContacts = hasPermission(Manifest.permission.READ_CONTACTS)
            if (!liveHasContacts) {
                unregisterContactsObserverLocked()
            } else if (shouldRegisterCalendarObserver(true, contactsContentObserver != null, isCleared)) {
                contactsContentObserver = registerObserverSafely(resolver, handler, ContactsContract.Contacts.CONTENT_URI)
            }

            if (!liveHasCalendar && !liveHasContacts) cancelPendingObserverRefreshLocked()
        }
    }

    fun selectTab(tab: PharosCalendarTab) {
        if (_uiState.value.activeTab == tab) return
        _uiState.update { state -> if (state.activeTab == tab) state else state.copy(activeTab = tab) }
        when (tab) {
            PharosCalendarTab.MONTH -> projectionEngine.scheduleDerivedRangeRefresh(updateMonth = true, updateWeek = false)
            PharosCalendarTab.GRID -> projectionEngine.scheduleDerivedRangeRefresh(updateMonth = false, updateWeek = true)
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
        val weekChanged = calendarVmWeekStartFor(previous.selectedDate, startOnMonday) !=
            calendarVmWeekStartFor(normalizedDate, startOnMonday)
        _uiState.update { current ->
            current.copy(
                selectedDate = normalizedDate,
                displayedMonth = targetMonth,
                displayedYear = normalizedDate.year
            )
        }
        when {
            yearChanged -> projectionEngine.scheduleExpansion()
            monthChanged || weekChanged -> projectionEngine.scheduleDerivedRangeRefresh(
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
        _uiState.update { state -> state.copy(displayedMonth = nextMonth, displayedYear = nextMonth.year) }
        when {
            yearChanged -> projectionEngine.scheduleExpansion()
            monthChanged -> projectionEngine.scheduleDerivedRangeRefresh(updateMonth = true, updateWeek = false)
        }
    }

    fun navigateYear(delta: Int) {
        if (delta == 0) return
        val current = _uiState.value
        val nextYear = (current.displayedYear + delta).coerceIn(MIN_SUPPORTED_YEAR, MAX_SUPPORTED_YEAR)
        if (nextYear == current.displayedYear) return
        _uiState.update { state ->
            state.copy(displayedYear = nextYear, displayedMonth = state.displayedMonth.withYear(nextYear))
        }
        projectionEngine.scheduleExpansion()
    }

    fun onSearchQueryChange(query: String) {
        if (_uiState.value.searchQuery == query) return
        _uiState.update { current -> current.copy(searchQuery = query) }
        projectionEngine.scheduleSearchFilter()
    }

    fun updatePermissions(hasCalendar: Boolean, hasContacts: Boolean) {
        val current = _uiState.value
        val changed = current.hasCalendarPermission != hasCalendar ||
            current.hasContactsPermission != hasContacts
        _uiState.update { state ->
            state.copy(hasCalendarPermission = hasCalendar, hasContactsPermission = hasContacts)
        }
        ensureObserversRegistered()
        if (changed) refreshAll()
    }

    fun refreshAll() {
        cancelPendingObserverRefresh()
        launchCalendarLoad(showLoadingIndicator = true)
    }

    fun updatePreferences(next: CalendarPreferences) {
        val sanitized = next.copy(defaultReminderMinutes = next.defaultReminderMinutes.coerceAtLeast(-1))
        val previous = _uiState.value.preferences
        if (previous == sanitized) return
        preferencesStore.persist(sanitized)
        _uiState.update { state -> state.copy(preferences = sanitized) }
        val sourcesChanged = previous.showBirthdays != sanitized.showBirthdays ||
            previous.showSystemCalendars != sanitized.showSystemCalendars
        if (sourcesChanged) {
            refreshAll()
        } else if (previous.startOnMonday != sanitized.startOnMonday) {
            projectionEngine.clearLayoutCaches()
            projectionEngine.scheduleDerivedRangeRefresh(updateMonth = true, updateWeek = true)
        }
    }

    fun saveEvent(event: CalendarEvent) {
        if (event.source != CalendarSource.LOCAL) {
            postSnackbar("Это событие доступно только для чтения", "This event is read-only")
            return
        }
        launchLocalMutation(
            eventSaveGuard,
            errorRu = "Не удалось сохранить событие",
            errorEn = "Failed to save event",
            successRu = if (event.isTask) "Задача сохранена" else "Событие сохранено",
            successEn = if (event.isTask) "Task saved" else "Event saved"
        ) {
            val trimmedTitle = event.title.trim().ifEmpty { calendarVmLocalizedText("Без названия", "Untitled") }
            repository.saveLocalEvent(
                event.copy(title = trimmedTitle, endEpochMillis = event.endEpochMillis.coerceAtLeast(event.startEpochMillis))
            )
        }
    }

    fun deleteEvent(event: CalendarEvent) {
        val localId = if (event.source == CalendarSource.LOCAL) parseLocalEventId(event.id) else null
        if (localId == null) {
            postSnackbar("Это событие нельзя удалить", "This event cannot be deleted")
            return
        }
        launchKeyedMutation(
            eventDeleteGuard,
            localId,
            errorRu = "Не удалось удалить событие",
            errorEn = "Failed to delete event",
            successRu = if (event.isTask) "Задача удалена" else "Событие удалено",
            successEn = if (event.isTask) "Task deleted" else "Event deleted"
        ) { repository.deleteLocalEvent(localId) }
    }

    fun rescheduleEvent(event: CalendarEvent, newStartEpochMillis: Long, newEndEpochMillis: Long) {
        if (event.source != CalendarSource.LOCAL) {
            postSnackbar("Это событие доступно только для чтения", "This event is read-only")
            return
        }
        val guardKey = parseLocalEventId(event.id) ?: event.uid.hashCode().toLong()
        val safeEnd = newEndEpochMillis.coerceAtLeast(newStartEpochMillis)
        launchKeyedMutation(
            eventRescheduleGuard,
            guardKey,
            errorRu = "Не удалось перенести событие",
            errorEn = "Failed to reschedule event",
            successRu = "Событие перенесено",
            successEn = "Event rescheduled"
        ) { repository.saveLocalEvent(event.copy(startEpochMillis = newStartEpochMillis, endEpochMillis = safeEnd)) }
    }

    fun duplicateEvent(event: CalendarEvent) {
        if (event.source != CalendarSource.LOCAL) {
            postSnackbar("Это событие доступно только для чтения", "This event is read-only")
            return
        }
        val guardKey = parseLocalEventId(event.id) ?: event.uid.hashCode().toLong()
        launchKeyedMutation(
            eventDuplicateGuard,
            guardKey,
            errorRu = "Не удалось продублировать событие",
            errorEn = "Failed to duplicate event",
            successRu = "Событие продублировано",
            successEn = "Event duplicated"
        ) { repository.saveLocalEvent(event.copy(id = "", uid = "${UUID.randomUUID()}@pharos.local", isCompleted = false)) }
    }

    fun toggleTaskCompleted(event: CalendarEvent) {
        val localId = if (event.source == CalendarSource.LOCAL) parseLocalEventId(event.id) else null
        if (localId == null) {
            postSnackbar("Эту задачу нельзя изменить", "This task cannot be updated")
            return
        }
        val nextCompleted = !event.isCompleted
        launchKeyedMutation(
            taskToggleGuard,
            localId,
            errorRu = "Не удалось обновить статус задачи",
            errorEn = "Failed to update task status"
        ) { repository.setTaskCompleted(localId, nextCompleted) }
    }

    fun createLocalCalendar(name: String, colorArgb: Int) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            postSnackbar("Введите название календаря", "Enter a calendar name")
            return
        }
        launchLocalMutation(
            calendarSaveGuard,
            errorRu = "Не удалось создать календарь",
            errorEn = "Failed to create calendar",
            successRu = "Календарь создан",
            successEn = "Calendar created"
        ) { repository.createLocalCalendar(trimmed, colorArgb) }
    }

    fun updateLocalCalendar(calendar: CalendarDescriptor, name: String, colorArgb: Int) {
        if (calendar.source != CalendarSource.LOCAL) {
            postSnackbar("Этот календарь доступен только для чтения", "This calendar is read-only")
            return
        }
        val localId = calendar.localId ?: parseLocalCalendarId(calendar.id) ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            postSnackbar("Введите название календаря", "Enter a calendar name")
            return
        }
        viewModelScope.launch {
            calendarSaveGuard.runOrSkip {
                runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val existing = dao.getCalendarById(localId) ?: return@withContext false
                        dao.updateCalendar(existing.copy(name = trimmed, colorArgb = colorArgb))
                        true
                    }
                }.onSuccess { updated ->
                    if (!updated) {
                        postSnackbar("Календарь не найден", "Calendar not found")
                        refreshAll()
                    } else {
                        refreshAll()
                        refreshWidgets()
                        postSnackbar("Календарь обновлён", "Calendar updated")
                    }
                }.onFailure {
                    postSnackbar("Не удалось обновить календарь", "Failed to update calendar")
                }
            }
        }
    }

    fun deleteLocalCalendar(calendar: CalendarDescriptor) {
        if (calendar.source != CalendarSource.LOCAL) {
            postSnackbar("Этот календарь нельзя удалить", "This calendar cannot be deleted")
            return
        }
        if (calendar.isDefault) {
            postSnackbar("Нельзя удалить основной календарь", "Cannot delete the default calendar")
            return
        }
        val localId = calendar.localId ?: parseLocalCalendarId(calendar.id) ?: return
        viewModelScope.launch {
            calendarDeleteGuard.runOrSkip(localId) {
                runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val localCalendars = dao.getCalendars()
                        if (localCalendars.size <= 1) {
                            return@withContext calendarVmLocalizedText(
                                "Нельзя удалить единственный локальный календарь",
                                "Cannot delete the last local calendar"
                            )
                        }
                        val target = localCalendars.firstOrNull { it.id == localId }
                            ?: return@withContext calendarVmLocalizedText("Календарь не найден", "Calendar not found")
                        if (target.isDefault) {
                            return@withContext calendarVmLocalizedText(
                                "Нельзя удалить основной календарь",
                                "Cannot delete the default calendar"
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
                }.onSuccess { deletionError ->
                    if (deletionError != null) {
                        postInfoMessage(deletionError)
                        refreshAll()
                    } else {
                        refreshAll()
                        refreshWidgets()
                        postSnackbar("Календарь удалён", "Calendar deleted")
                    }
                }.onFailure {
                    postSnackbar("Не удалось удалить календарь", "Failed to delete calendar")
                }
            }
        }
    }

    fun toggleCalendarVisibility(calendar: CalendarDescriptor, visible: Boolean) {
        projectionEngine.invalidateAllCaches()
        _uiState.update { state ->
            state.copy(
                calendars = state.calendars.map { item ->
                    if (item.id == calendar.id) item.copy(isVisible = visible) else item
                }
            )
        }
        projectionEngine.scheduleExpansion()
        viewModelScope.launch {
            runCatchingCancellable {
                repository.setCalendarVisible(calendar, visible)
                refreshWidgets()
            }.onFailure {
                postSnackbar("Не удалось обновить видимость календаря", "Failed to update calendar visibility")
                refreshAll()
            }
        }
    }

    fun saveTemplate(template: EventTemplateEntity) {
        val trimmed = template.title.trim()
        if (trimmed.isEmpty()) {
            postSnackbar("Введите название шаблона", "Enter a template title")
            return
        }
        launchLocalMutation(
            templateSaveGuard,
            errorRu = "Не удалось сохранить шаблон",
            errorEn = "Failed to save template",
            successRu = "Шаблон сохранён",
            successEn = "Template saved",
            refreshData = false
        ) {
            repository.saveTemplate(
                template.copy(title = trimmed, durationMinutes = template.durationMinutes.coerceAtLeast(15))
            )
        }
    }

    fun deleteTemplate(template: EventTemplateEntity) {
        if (template.id <= 0L) return
        launchKeyedMutation(
            templateDeleteGuard,
            template.id,
            errorRu = "Не удалось удалить шаблон",
            errorEn = "Failed to delete template",
            successRu = "Шаблон удалён",
            successEn = "Template deleted",
            refreshData = false
        ) { repository.deleteTemplate(template.id) }
    }

    fun exportIcsToUri(uri: Uri) = transferAndSync.exportIcsToUri(uri)
    fun importIcsFromUri(uri: Uri) = transferAndSync.importIcsFromUri(uri)
    fun exportVaultToUri(uri: Uri, passphrase: CharArray) = transferAndSync.exportVaultToUri(uri, passphrase)
    fun importVaultFromUri(uri: Uri, passphrase: CharArray) = transferAndSync.importVaultFromUri(uri, passphrase)
    fun refreshSyncState(passphraseConfigured: Boolean = false, isBusy: Boolean = false, inlineError: String? = null) =
        transferAndSync.refreshSyncState(passphraseConfigured, isBusy, inlineError)
    fun saveSafFolder(uri: Uri) = transferAndSync.saveSafFolder(uri)
    fun disconnectSync() = transferAndSync.disconnectSync()
    fun toggleWifiOnly(enabled: Boolean) = transferAndSync.toggleWifiOnly(enabled)
    fun toggleChargingOnly(enabled: Boolean) = transferAndSync.toggleChargingOnly(enabled)
    fun syncNowWithSaf(passphrase: CharArray) = transferAndSync.syncNowWithSaf(passphrase)
    fun clearAuditLog() = transferAndSync.clearAuditLog()
    fun showOAuthNotConfiguredMessage() = transferAndSync.showOAuthNotConfiguredMessage()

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

    private fun launchLocalMutation(
        guard: IdempotentActionGuard,
        errorRu: String,
        errorEn: String,
        successRu: String? = null,
        successEn: String? = null,
        refreshData: Boolean = true,
        block: suspend () -> Unit
    ) {
        viewModelScope.launch {
            guard.runOrSkip {
                executeMutation(errorRu, errorEn, successRu, successEn, refreshData, block)
            }
        }
    }

    private fun launchKeyedMutation(
        guard: KeyedActionGuard<Long>,
        key: Long,
        errorRu: String,
        errorEn: String,
        successRu: String? = null,
        successEn: String? = null,
        refreshData: Boolean = true,
        block: suspend () -> Unit
    ) {
        viewModelScope.launch {
            guard.runOrSkip(key) {
                executeMutation(errorRu, errorEn, successRu, successEn, refreshData, block)
            }
        }
    }

    private suspend fun executeMutation(
        errorRu: String,
        errorEn: String,
        successRu: String?,
        successEn: String?,
        refreshData: Boolean,
        block: suspend () -> Unit
    ) {
        runCatchingCancellable { block() }.onSuccess {
            if (refreshData) {
                refreshAll()
                refreshWidgets()
            }
            if (successRu != null && successEn != null) postSnackbar(successRu, successEn)
        }.onFailure {
            postSnackbar(errorRu, errorEn)
        }
    }

    private fun registerObserverSafely(
        resolver: ContentResolver,
        handler: Handler,
        contentUri: Uri
    ): ContentObserver? {
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                scheduleObserverRefresh()
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleObserverRefresh()
            }
        }
        return try {
            resolver.registerContentObserver(contentUri, true, observer)
            observer
        } catch (_: SecurityException) {
            null
        }
    }

    private fun scheduleObserverRefresh() {
        if (isCleared) return
        synchronized(observerLock) {
            if (isCleared) return
            observerDebounceJob?.cancel()
            observerDebounceJob = viewModelScope.launch {
                delay(CALENDAR_OBSERVER_DEBOUNCE_MS)
                if (isCleared) return@launch
                val hasCalendar = hasPermission(Manifest.permission.READ_CALENDAR)
                val hasContacts = hasPermission(Manifest.permission.READ_CONTACTS)
                if (!hasCalendar) unregisterCalendarEventsObserver()
                if (!hasContacts) unregisterContactsObserver()
                if (!hasCalendar && !hasContacts) return@launch
                launchCalendarLoad(showLoadingIndicator = false)
            }
        }
    }

    private fun cancelPendingObserverRefresh() = synchronized(observerLock) { cancelPendingObserverRefreshLocked() }

    private fun cancelPendingObserverRefreshLocked() {
        observerDebounceJob?.cancel()
        observerDebounceJob = null
    }

    private fun unregisterCalendarEventsObserver() = synchronized(observerLock) { unregisterCalendarEventsObserverLocked() }

    private fun unregisterContactsObserver() = synchronized(observerLock) { unregisterContactsObserverLocked() }

    private fun unregisterCalendarEventsObserverLocked() {
        val observer = calendarEventsObserver ?: return
        calendarEventsObserver = null
        runCatching { appContext.contentResolver.unregisterContentObserver(observer) }
    }

    private fun unregisterContactsObserverLocked() {
        val observer = contactsContentObserver ?: return
        contactsContentObserver = null
        runCatching { appContext.contentResolver.unregisterContentObserver(observer) }
    }

    private fun launchCalendarLoad(showLoadingIndicator: Boolean) {
        if (isCleared) return
        val requestGeneration = loadGeneration.incrementAndGet()
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (showLoadingIndicator) {
                _uiState.update { state ->
                    if (!shouldApplyCalendarSnapshot(requestGeneration, loadGeneration.get())) state
                    else state.copy(isLoading = true)
                }
            }
            val result = runCatchingCancellable {
                val currentPrefs = _uiState.value.preferences
                val calendars = repository.loadCalendars()
                val events = repository.loadAllEvents(
                    includeSystem = currentPrefs.showSystemCalendars,
                    includeBirthdays = currentPrefs.showBirthdays
                )
                calendars to events
            }
            if (isCleared || !isActive ||
                !shouldApplyCalendarSnapshot(requestGeneration, loadGeneration.get())
            ) {
                return@launch
            }
            result.onSuccess { (calendars, events) ->
                ensureObserversRegistered()
                var applied = false
                _uiState.update { state ->
                    applied = false
                    if (isCleared || !shouldApplyCalendarSnapshot(requestGeneration, loadGeneration.get())) {
                        return@update state
                    }
                    applied = true
                    state.copy(
                        calendars = calendars,
                        allEvents = events,
                        isLoading = false,
                        hasCalendarPermission = hasPermission(Manifest.permission.READ_CALENDAR),
                        hasContactsPermission = hasPermission(Manifest.permission.READ_CONTACTS)
                    )
                }
                if (!applied) return@launch
                projectionEngine.invalidateAllCaches()
                projectionEngine.scheduleExpansion()
                if (!showLoadingIndicator) refreshWidgets()
            }.onFailure {
                if (!shouldApplyCalendarSnapshot(requestGeneration, loadGeneration.get())) return@launch
                _uiState.update { state ->
                    if (!shouldApplyCalendarSnapshot(requestGeneration, loadGeneration.get())) {
                        state
                    } else if (showLoadingIndicator) {
                        state.copy(
                            isLoading = false,
                            pendingSnackbarMessage = calendarVmLocalizedText(
                                "Не удалось обновить календарь",
                                "Failed to refresh calendar"
                            )
                        )
                    } else if (state.isLoading) {
                        state.copy(isLoading = false)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun refreshWidgets() {
        runCatching { CalendarWidgetUpdater.refreshAll(appContext) }
    }

    private fun postSnackbar(ru: String, en: String) {
        _uiState.update { state ->
            state.copy(pendingSnackbarMessage = calendarVmLocalizedText(ru = ru, en = en))
        }
    }
}
