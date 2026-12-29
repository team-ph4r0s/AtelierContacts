package team.pharos.calendar.ui

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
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
import team.pharos.calendar.data.PharosCalendarDao
import team.pharos.calendar.data.formatLocalCalendarId
import team.pharos.calendar.sync.CalendarSyncController
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.sync.model.SyncResult
import team.pharos.sync.ui.SyncSetupUiState

private const val CALENDAR_PREFS_NAME = "pharos_calendar_prefs"
private const val KEY_START_ON_MONDAY = "pref_start_on_monday"
private const val KEY_SHOW_WEEK_NUMBERS = "pref_show_week_numbers"
private const val KEY_HIGHLIGHT_WEEKENDS = "pref_highlight_weekends"
private const val KEY_SHOW_BIRTHDAYS = "pref_show_birthdays"
private const val KEY_SHOW_SYSTEM_CALENDARS = "pref_show_system_calendars"
private const val KEY_DEFAULT_REMINDER_MINUTES = "pref_default_reminder_minutes"

private const val IO_BUFFER_BYTES = 8192
private const val MAX_CACHED_YEAR_RANGES = 5
private const val MAX_CACHED_MONTH_GRIDS = 12
private const val MAX_CACHED_WEEK_LAYOUTS = 8
private const val MAX_CACHED_YEAR_HEATMAPS = 5

private data class CalendarVmYearRangeKey(val year: Int, val zoneId: String)

private data class CalendarVmMonthGridKey(
    val yearMonth: YearMonth,
    val startOnMonday: Boolean,
    val zoneId: String
)

private data class CalendarVmWeekLayoutKey(
    val weekStart: LocalDate,
    val startOnMonday: Boolean,
    val zoneId: String
)

private data class CalendarVmCachedExpansion(
    val expandedOccurrences: List<ExpandedOccurrence>,
    val occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>
)

private data class CalendarVmExpansionPayload(
    val expanded: List<ExpandedOccurrence>,
    val byDate: Map<LocalDate, List<ExpandedOccurrence>>,
    val heatmapCounts: Map<LocalDate, Int>,
    val monthSlice: Map<LocalDate, List<ExpandedOccurrence>>,
    val weekLayout: Map<LocalDate, List<PositionedTimeBlock>>?
)

private class CalendarVmBoundedLruCache<K, V>(private val maxEntries: Int) {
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

internal fun calendarVmLocalizedText(
    ru: String,
    en: String,
    locale: Locale = Locale.getDefault()
): String = if (locale.language == "ru") ru else en

internal fun calendarVmWeekStartFor(date: LocalDate, startOnMonday: Boolean): LocalDate =
    TimeGridLayoutEngine.visibleDates(date, TimeGridMode.FULL_WEEK, startOnMonday).first()

internal fun calendarVmFilterVisibleEvents(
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

internal fun calendarVmMatchesSearchQuery(
    event: CalendarEvent,
    normalizedQuery: String,
    locale: Locale
): Boolean = event.title.lowercase(locale).contains(normalizedQuery) ||
    event.description.lowercase(locale).contains(normalizedQuery) ||
    event.location.lowercase(locale).contains(normalizedQuery) ||
    event.attendees.any { it.lowercase(locale).contains(normalizedQuery) }

internal fun calendarVmComputeYearHeatmapCounts(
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

internal fun calendarVmComputeMonthGridSlice(
    month: YearMonth,
    startOnMonday: Boolean,
    byDate: Map<LocalDate, List<ExpandedOccurrence>>
): Map<LocalDate, List<ExpandedOccurrence>> {
    val gridStart = calendarVmWeekStartFor(month.atDay(1), startOnMonday)
    val gridEnd = TimeGridLayoutEngine.visibleDates(month.atEndOfMonth(), TimeGridMode.FULL_WEEK, startOnMonday).last()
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

internal fun calendarVmComputeWeekLayoutIfInRange(
    weekStart: LocalDate,
    startOnMonday: Boolean,
    windowStart: LocalDate,
    windowEnd: LocalDate,
    byDate: Map<LocalDate, List<ExpandedOccurrence>>,
    zone: ZoneId
): Map<LocalDate, List<PositionedTimeBlock>>? {
    val weekDates = TimeGridLayoutEngine.visibleDates(weekStart, TimeGridMode.FULL_WEEK, startOnMonday)
    val weekEnd = weekDates.last()
    if (weekStart.isBefore(windowStart) || weekEnd.isAfter(windowEnd)) return null
    val layout = LinkedHashMap<LocalDate, List<PositionedTimeBlock>>(weekDates.size)
    for (date in weekDates) {
        layout[date] = TimeGridLayoutEngine.layoutDay(date, byDate[date].orEmpty(), zone)
    }
    return layout
}

internal fun calendarVmReadBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray {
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

internal class CalendarVmPreferencesStore(context: Context) {
    private val prefs = context.getSharedPreferences(CALENDAR_PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): CalendarPreferences = CalendarPreferences(
        startOnMonday = prefs.getBoolean(KEY_START_ON_MONDAY, true),
        showWeekNumbers = prefs.getBoolean(KEY_SHOW_WEEK_NUMBERS, true),
        highlightWeekends = prefs.getBoolean(KEY_HIGHLIGHT_WEEKENDS, true),
        showBirthdays = prefs.getBoolean(KEY_SHOW_BIRTHDAYS, true),
        showSystemCalendars = prefs.getBoolean(KEY_SHOW_SYSTEM_CALENDARS, true),
        defaultReminderMinutes = prefs.getInt(KEY_DEFAULT_REMINDER_MINUTES, 15).coerceAtLeast(-1)
    )

    fun persist(next: CalendarPreferences) {
        prefs.edit()
            .putBoolean(KEY_START_ON_MONDAY, next.startOnMonday)
            .putBoolean(KEY_SHOW_WEEK_NUMBERS, next.showWeekNumbers)
            .putBoolean(KEY_HIGHLIGHT_WEEKENDS, next.highlightWeekends)
            .putBoolean(KEY_SHOW_BIRTHDAYS, next.showBirthdays)
            .putBoolean(KEY_SHOW_SYSTEM_CALENDARS, next.showSystemCalendars)
            .putInt(KEY_DEFAULT_REMINDER_MINUTES, next.defaultReminderMinutes)
            .apply()
    }
}

internal class CalendarVmProjectionEngine(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<CalendarUiState>
) {
    private var expansionJob: Job? = null
    private var derivedRangeJob: Job? = null
    private var searchJob: Job? = null
    private val dataGeneration = AtomicLong(0L)
    private var expansionVersion: Long = 0L
    private var derivedRangeVersion: Long = 0L
    private var searchVersion: Long = 0L

    private val visibleEventsCacheLock = Any()
    private var cachedVisibleEventsGeneration: Long = -1L
    private var cachedVisibleEvents: List<CalendarEvent>? = null

    private val yearRangeCache = CalendarVmBoundedLruCache<CalendarVmYearRangeKey, CalendarVmCachedExpansion>(MAX_CACHED_YEAR_RANGES)
    private val yearHeatmapCache = CalendarVmBoundedLruCache<CalendarVmYearRangeKey, Map<LocalDate, Int>>(MAX_CACHED_YEAR_HEATMAPS)
    private val monthGridCache = CalendarVmBoundedLruCache<CalendarVmMonthGridKey, Map<LocalDate, List<ExpandedOccurrence>>>(MAX_CACHED_MONTH_GRIDS)
    private val weekLayoutCache = CalendarVmBoundedLruCache<CalendarVmWeekLayoutKey, Map<LocalDate, List<PositionedTimeBlock>>>(MAX_CACHED_WEEK_LAYOUTS)

    fun invalidateAllCaches() {
        dataGeneration.incrementAndGet()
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

    fun clearLayoutCaches() {
        monthGridCache.clear()
        weekLayoutCache.clear()
    }

    fun cancelAllJobs() {
        expansionJob?.cancel()
        expansionJob = null
        derivedRangeJob?.cancel()
        derivedRangeJob = null
        searchJob?.cancel()
        searchJob = null
    }

    fun scheduleExpansion() {
        val snapshot = uiState.value
        val version = ++expansionVersion
        val generation = dataGeneration.get()
        val displayZone = ZoneId.systemDefault()
        val yearKey = CalendarVmYearRangeKey(snapshot.displayedYear, displayZone.id)
        val monthKey = CalendarVmMonthGridKey(snapshot.displayedMonth, snapshot.preferences.startOnMonday, displayZone.id)
        val weekStart = calendarVmWeekStartFor(snapshot.selectedDate, snapshot.preferences.startOnMonday)
        val weekKey = CalendarVmWeekLayoutKey(weekStart, snapshot.preferences.startOnMonday, displayZone.id)

        expansionJob?.cancel()
        val cachedExpansion = yearRangeCache.get(yearKey)
        if (cachedExpansion != null) {
            val cachedHeatmap = yearHeatmapCache.get(yearKey)
            val cachedMonth = monthGridCache.get(monthKey)
            val cachedWeek = weekLayoutCache.get(weekKey)
            uiState.update { state ->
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

        expansionJob = scope.launch {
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
                val heatmap = calendarVmComputeYearHeatmapCounts(snapshot.displayedYear, grouped)
                val monthGrid = calendarVmComputeMonthGridSlice(
                    month = snapshot.displayedMonth,
                    startOnMonday = snapshot.preferences.startOnMonday,
                    byDate = grouped
                )
                val weekBlocks = calendarVmComputeWeekLayoutIfInRange(
                    weekStart = weekStart,
                    startOnMonday = snapshot.preferences.startOnMonday,
                    windowStart = windowStart,
                    windowEnd = windowEnd,
                    byDate = grouped,
                    zone = displayZone
                )
                CalendarVmExpansionPayload(occurrences, grouped, heatmap, monthGrid, weekBlocks)
            }
            if (version != expansionVersion || generation != dataGeneration.get()) return@launch
            yearRangeCache.put(yearKey, CalendarVmCachedExpansion(expanded, byDate))
            yearHeatmapCache.put(yearKey, heatmapCounts)
            monthGridCache.put(monthKey, monthSlice)
            if (weekLayout != null) weekLayoutCache.put(weekKey, weekLayout)
            uiState.update { state ->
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

    fun scheduleDerivedRangeRefresh(
        updateMonth: Boolean,
        updateWeek: Boolean,
        updateHeatmap: Boolean = false
    ) {
        if (!updateMonth && !updateWeek && !updateHeatmap) return
        val snapshot = uiState.value
        val displayZone = ZoneId.systemDefault()
        val yearKey = CalendarVmYearRangeKey(snapshot.displayedYear, displayZone.id)
        val startOnMonday = snapshot.preferences.startOnMonday
        val monthKey = CalendarVmMonthGridKey(snapshot.displayedMonth, startOnMonday, displayZone.id)
        val weekStart = calendarVmWeekStartFor(snapshot.selectedDate, startOnMonday)
        val weekKey = CalendarVmWeekLayoutKey(weekStart, startOnMonday, displayZone.id)

        val cachedMonth = if (updateMonth) monthGridCache.get(monthKey) else null
        val cachedWeek = if (updateWeek) weekLayoutCache.get(weekKey) else null
        val cachedHeatmap = if (updateHeatmap) yearHeatmapCache.get(yearKey) else null

        if (cachedMonth != null || cachedWeek != null || cachedHeatmap != null) {
            uiState.update { state ->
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

        val generation = dataGeneration.get()
        val version = ++derivedRangeVersion
        val sourceByDate = yearRangeCache.get(yearKey)?.occurrencesByDate ?: snapshot.occurrencesByDate
        val weekRangeKey = CalendarVmYearRangeKey(weekStart.year, displayZone.id)
        val weekSourceByDate = yearRangeCache.get(weekRangeKey)?.occurrencesByDate ?: sourceByDate
        val weekWindowStart = LocalDate.of(weekStart.year, 1, 1).minusMonths(1)
        val weekWindowEnd = LocalDate.of(weekStart.year, 12, 31).plusMonths(1)
        val weekSourceAvailable = yearRangeCache.get(weekRangeKey) != null ||
            (weekStart.year == snapshot.displayedYear && sourceByDate.isNotEmpty())

        derivedRangeJob?.cancel()
        derivedRangeJob = scope.launch {
            val (nextMonth, nextWeek, nextHeatmap) = withContext(Dispatchers.Default) {
                val monthResult = if (needMonth) {
                    calendarVmComputeMonthGridSlice(snapshot.displayedMonth, startOnMonday, sourceByDate)
                } else null
                val weekResult = if (needWeek && weekSourceAvailable) {
                    calendarVmComputeWeekLayoutIfInRange(
                        weekStart = weekStart,
                        startOnMonday = startOnMonday,
                        windowStart = weekWindowStart,
                        windowEnd = weekWindowEnd,
                        byDate = weekSourceByDate,
                        zone = displayZone
                    )
                } else null
                val heatmapResult = if (needHeatmap) {
                    calendarVmComputeYearHeatmapCounts(snapshot.displayedYear, sourceByDate)
                } else null
                Triple(monthResult, weekResult, heatmapResult)
            }
            if (version != derivedRangeVersion || generation != dataGeneration.get()) return@launch
            if (nextMonth != null && yearRangeCache.get(yearKey) != null) monthGridCache.put(monthKey, nextMonth)
            if (nextWeek != null) weekLayoutCache.put(weekKey, nextWeek)
            if (nextHeatmap != null && yearRangeCache.get(yearKey) != null) yearHeatmapCache.put(yearKey, nextHeatmap)
            uiState.update { state ->
                state.copy(
                    monthOccurrencesByDate = nextMonth ?: state.monthOccurrencesByDate,
                    weekLayoutByDate = nextWeek ?: state.weekLayoutByDate,
                    yearHeatmapCounts = nextHeatmap ?: state.yearHeatmapCounts
                )
            }
        }
    }

    fun scheduleSearchFilter() {
        val snapshot = uiState.value
        val version = ++searchVersion
        val generation = dataGeneration.get()
        val locale = Locale.getDefault()

        searchJob?.cancel()
        searchJob = scope.launch {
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
                    val matchedEvents = visibleEvents.filter { calendarVmMatchesSearchQuery(it, normalizedQuery, locale) }
                    val matchedOccurrences = snapshot.expandedOccurrences.filter {
                        calendarVmMatchesSearchQuery(it.event, normalizedQuery, locale)
                    }
                    matchedEvents to matchedOccurrences
                }
            }
            if (version != searchVersion || generation != dataGeneration.get()) return@launch
            uiState.update { state ->
                state.copy(filteredAgendaEvents = filteredAgenda, searchResults = matchingOccurrences)
            }
        }
    }

    private fun resolveVisibleEvents(
        events: List<CalendarEvent>,
        calendars: List<CalendarDescriptor>,
        preferences: CalendarPreferences,
        generation: Long
    ): List<CalendarEvent> {
        synchronized(visibleEventsCacheLock) {
            val cached = cachedVisibleEvents
            if (cached != null && cachedVisibleEventsGeneration == generation) return cached
        }
        val computed = calendarVmFilterVisibleEvents(events, calendars, preferences)
        synchronized(visibleEventsCacheLock) {
            if (generation == dataGeneration.get()) {
                cachedVisibleEventsGeneration = generation
                cachedVisibleEvents = computed
            }
        }
        return computed
    }
}

internal class CalendarVmTransferAndSyncCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val repository: CalendarRepository,
    private val dao: PharosCalendarDao,
    private val syncController: CalendarSyncController,
    private val uiState: MutableStateFlow<CalendarUiState>,
    private val syncSetupState: MutableStateFlow<SyncSetupUiState>,
    private val onDataMutated: () -> Unit,
    private val onPostSnackbar: (ru: String, en: String) -> Unit,
    private val onPostInfoMessage: (String) -> Unit
) {
    private val icsImportGuard = IdempotentActionGuard()
    private val icsExportGuard = IdempotentActionGuard()
    private val vaultExportGuard = IdempotentActionGuard()
    private val vaultImportGuard = IdempotentActionGuard()
    private val syncGuard = IdempotentActionGuard()

    fun exportIcsToUri(uri: Uri) {
        scope.launch {
            icsExportGuard.runOrSkip {
                val eventsToExport = uiState.value.allEvents.filter { it.source == CalendarSource.LOCAL }
                repository.exportEventsToIcs(uri, eventsToExport).onSuccess { count ->
                    onPostSnackbar("Экспортировано событий: $count", "Exported $count events")
                }.onFailure { error ->
                    val message = if (error is IllegalArgumentException) {
                        calendarVmLocalizedText(
                            "Файл экспорта превышает допустимый размер",
                            "Export file exceeds the maximum allowed size"
                        )
                    } else {
                        calendarVmLocalizedText("Не удалось экспортировать календарь", "Failed to export calendar")
                    }
                    uiState.update { it.copy(pendingSnackbarMessage = message) }
                }
            }
        }
    }

    fun importIcsFromUri(uri: Uri) {
        scope.launch {
            icsImportGuard.runOrSkip {
                uiState.update { it.copy(isLoading = true) }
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
                        val untitled = calendarVmLocalizedText("Без названия", "Untitled")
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
                    onDataMutated()
                    onPostSnackbar("Импортировано событий: $count", "Imported $count events")
                }.onFailure { error ->
                    val message = if (error is IllegalArgumentException) {
                        calendarVmLocalizedText(
                            "Файл слишком большой для импорта (макс. 4 МБ)",
                            "File is too large to import (max 4 MB)"
                        )
                    } else {
                        calendarVmLocalizedText(
                            "Не удалось импортировать файл календаря",
                            "Failed to import calendar file"
                        )
                    }
                    uiState.update { state -> state.copy(isLoading = false, pendingSnackbarMessage = message) }
                }
            }
        }
    }

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) {
        launchWithWipedPassphrase(
            passphrase = passphrase,
            guard = vaultExportGuard,
            minLength = CalendarSyncController.MIN_PASSPHRASE_LENGTH,
            invalidRu = "Парольная фраза должна содержать не менее ${CalendarSyncController.MIN_PASSPHRASE_LENGTH} символов",
            invalidEn = "Passphrase must be at least ${CalendarSyncController.MIN_PASSPHRASE_LENGTH} characters"
        ) { safePassphrase ->
            val result = runCatchingCancellable {
                syncController.exportToSaf(uri, safePassphrase)
            }.getOrElse { Result.failure(it) }
            result.onSuccess { count ->
                onPostSnackbar("Резервная копия сохранена (записей: $count)", "Backup saved ($count items)")
            }.onFailure {
                onPostSnackbar("Не удалось сохранить резервную копию", "Failed to save backup")
            }
        }
    }

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) {
        launchWithWipedPassphrase(
            passphrase = passphrase,
            guard = vaultImportGuard,
            minLength = 1,
            invalidRu = "Введите парольную фразу",
            invalidEn = "Enter the backup passphrase"
        ) { safePassphrase ->
            uiState.update { it.copy(isLoading = true) }
            val result = runCatchingCancellable {
                syncController.importFromSaf(uri, safePassphrase)
            }.getOrElse { Result.failure(it) }
            result.onSuccess { count ->
                onDataMutated()
                onPostSnackbar("Восстановлено записей: $count", "Restored $count items")
            }.onFailure { error ->
                val message = if (error is DecryptionAuthException) {
                    calendarVmLocalizedText(
                        "Неверная парольная фраза или повреждённый файл",
                        "Wrong passphrase or corrupted backup file"
                    )
                } else {
                    calendarVmLocalizedText("Не удалось восстановить резервную копию", "Failed to restore backup")
                }
                uiState.update { state -> state.copy(isLoading = false, pendingSnackbarMessage = message) }
            }
        }
    }

    fun refreshSyncState(
        passphraseConfigured: Boolean = false,
        isBusy: Boolean = false,
        inlineError: String? = null
    ) {
        scope.launch {
            syncSetupState.value = syncController.buildSyncSetupUiState(
                passphraseConfigured = passphraseConfigured,
                isBusy = isBusy,
                inlineError = inlineError
            )
        }
    }

    fun saveSafFolder(uri: Uri) {
        syncController.saveSafFolderUri(uri)
        refreshSyncState(passphraseConfigured = syncSetupState.value.passphraseConfigured)
        onPostSnackbar("Папка синхронизации выбрана", "Sync folder selected")
    }

    fun disconnectSync() {
        syncController.saveSafFolderUri(null)
        syncController.saveProvider(null)
        refreshSyncState(passphraseConfigured = false)
        onPostSnackbar("Синхронизация отключена", "Sync disconnected")
    }

    fun toggleWifiOnly(enabled: Boolean) {
        syncController.setWifiOnly(enabled)
        refreshSyncState(passphraseConfigured = syncSetupState.value.passphraseConfigured)
    }

    fun toggleChargingOnly(enabled: Boolean) {
        syncController.setChargingOnly(enabled)
        refreshSyncState(passphraseConfigured = syncSetupState.value.passphraseConfigured)
    }

    fun syncNowWithSaf(passphrase: CharArray) {
        launchWithWipedPassphrase(
            passphrase = passphrase,
            guard = syncGuard,
            minLength = 1,
            invalidRu = "Введите парольную фразу",
            invalidEn = "Enter a sync passphrase"
        ) { safePassphrase ->
            refreshSyncState(passphraseConfigured = true, isBusy = true)
            runCatchingCancellable {
                syncController.syncWithSafBridge(safePassphrase)
            }.onSuccess { (result, itemCount) ->
                when (result) {
                    is SyncResult.Success -> {
                        val conflictCount = result.conflicts.size
                        uiState.update { state -> state.copy(syncConflicts = result.conflicts) }
                        onDataMutated()
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        if (conflictCount > 0) {
                            onPostSnackbar(
                                "Синхронизация завершена (записей: $itemCount, конфликтов: $conflictCount)",
                                "Sync completed ($itemCount items, $conflictCount conflicts)"
                            )
                        } else {
                            onPostSnackbar(
                                "Синхронизация завершена (записей: $itemCount)",
                                "Sync completed ($itemCount items)"
                            )
                        }
                    }
                    is SyncResult.Skipped -> {
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        onPostInfoMessage(result.reason)
                    }
                    is SyncResult.Failure -> {
                        refreshSyncState(passphraseConfigured = true, isBusy = false, inlineError = result.message)
                        onPostInfoMessage(result.message)
                    }
                }
            }.onFailure {
                refreshSyncState(passphraseConfigured = true, isBusy = false)
                onPostSnackbar("Не удалось выполнить синхронизацию", "Failed to sync calendar")
            }
        }
    }

    fun clearAuditLog() {
        scope.launch {
            runCatchingCancellable {
                syncController.clearAuditLog()
            }.onSuccess {
                onPostSnackbar("Журнал сети очищен", "Network audit log cleared")
            }.onFailure {
                onPostSnackbar("Не удалось очистить журнал сети", "Failed to clear network audit log")
            }
        }
    }

    fun showOAuthNotConfiguredMessage() {
        if (syncController.isOfflineFlavor()) {
            onPostSnackbar(
                "Облачная синхронизация недоступна в офлайн-версии. Используйте локальную папку или файл резервной копии.",
                "Cloud sync isn't available in the offline edition. Use a local folder or a backup file."
            )
        } else {
            onPostSnackbar(
                "Облачное подключение пока недоступно. Используйте локальную папку или файл резервной копии.",
                "Cloud connection isn't available yet. Use a local folder or a backup file."
            )
        }
    }

    private fun launchWithWipedPassphrase(
        passphrase: CharArray,
        guard: IdempotentActionGuard,
        minLength: Int,
        invalidRu: String,
        invalidEn: String,
        block: suspend (CharArray) -> Unit
    ) {
        val copy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (copy.size < minLength) {
            copy.fill('\u0000')
            onPostSnackbar(invalidRu, invalidEn)
            return
        }
        if (guard.isRunning || !scope.isActive) {
            copy.fill('\u0000')
            return
        }
        val job = scope.launch {
            try {
                guard.runOrSkip { block(copy) }
            } finally {
                copy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { copy.fill('\u0000') }
    }

    private fun readBoundedUriBytes(uri: Uri): ByteArray {
        val stream = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open input stream")
        return stream.use { input -> calendarVmReadBoundedBytes(input, IcsCodec.MAX_ICS_BYTES) }
    }
}
