package team.pharos.clock.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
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
import team.pharos.clock.R
import team.pharos.clock.alarm.AlarmScheduler
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.data.PharosClockDatabase
import team.pharos.clock.data.TimerPresetEntity
import team.pharos.clock.data.WorldClockEntity
import team.pharos.clock.data.toDomain
import team.pharos.clock.data.toEntity
import team.pharos.clock.sync.ClockSyncController
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.runCatchingCancellable
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

class ClockViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val preferencesStore = ClockVmPreferencesStore(appContext)
    private val dao = PharosClockDatabase.getInstance(appContext).clockDao()
    val syncController = ClockSyncController(appContext)

    private val _uiState = MutableStateFlow(
        ClockUiState(
            defaultSnoozeMinutes = preferencesStore.loadDefaultSnoozeMinutes(),
            defaultGradualVolumeSeconds = preferencesStore.loadDefaultGradualVolumeSeconds()
        )
    )
    val uiState: StateFlow<ClockUiState> = _uiState.asStateFlow()

    /** Isolated high-frequency stopwatch elapsed time stream (never triggers [uiState] emissions). */
    private val _stopwatchTickMillis = MutableStateFlow(0L)
    val stopwatchTickMillis: StateFlow<Long> = _stopwatchTickMillis.asStateFlow()

    /** Isolated high-frequency remaining time map keyed by active timer ID. */
    private val _activeTimerRemainingMillis = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val activeTimerRemainingMillis: StateFlow<Map<Long, Long>> =
        _activeTimerRemainingMillis.asStateFlow()

    private val _syncSetupState = MutableStateFlow(SyncSetupUiState())
    val syncSetupState: StateFlow<SyncSetupUiState> = _syncSetupState.asStateFlow()

    val auditEntries: StateFlow<List<NetworkAuditEntry>> = syncController
        .observeAuditEntries()
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(CLOCK_VM_AUDIT_FLOW_STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    private val alarmSaveGuard = IdempotentActionGuard()
    private val alarmDeleteGuard = KeyedActionGuard<Long>()
    private val alarmToggleGuard = KeyedActionGuard<Long>()
    private val alarmSkipGuard = KeyedActionGuard<Long>()
    private val alarmGenerationTracker = ClockVmGenerationTracker<Long>()

    private val worldClockAddGuard = IdempotentActionGuard()
    private val worldClockRemoveGuard = KeyedActionGuard<Long>()
    private val timerStartGuard = IdempotentActionGuard()
    private val timerActionGuard = KeyedActionGuard<Long>()
    private val timerPresetSaveGuard = IdempotentActionGuard()
    private val timerPresetDeleteGuard = KeyedActionGuard<Long>()
    private val timerGenerationTracker = ClockVmGenerationTracker<Long>()

    private val nextTimerId = AtomicLong(1L)
    private val stopwatchGeneration = AtomicLong(0L)
    private var timerTickerJob: Job? = null
    private var stopwatchTickerJob: Job? = null
    private var stopwatchBaseElapsedMillis: Long = 0L
    private var stopwatchBaseEpochMillis: Long = 0L
    private var stopwatchAccumulatedMillis: Long = 0L

    private val persistenceCoordinator = ClockVmPersistenceCoordinator(
        appContext = appContext,
        scope = viewModelScope,
        dao = dao,
        uiState = _uiState,
        activeTimerRemainingMillis = _activeTimerRemainingMillis,
        nextTimerId = nextTimerId,
        timerGenerationTracker = timerGenerationTracker,
        stopwatchGeneration = stopwatchGeneration,
        onEnsureTimerTicker = ::ensureTimerTicker,
        onApplyRestoredStopwatch = ::applyRestoredStopwatch
    )

    private val syncCoordinator = ClockVmSyncCoordinator(
        appContext = appContext,
        scope = viewModelScope,
        syncController = syncController,
        uiState = _uiState,
        syncSetupState = _syncSetupState,
        onPostString = { resId, args -> postString(resId, *args) },
        onPostInfoMessage = ::postInfoMessage
    )

    init {
        persistenceCoordinator.startObservers()
        persistenceCoordinator.restoreActiveTimers()
        persistenceCoordinator.restoreStopwatchState()
        refreshSyncState()
    }

    fun selectTab(tab: PharosClockTab) {
        _uiState.update { if (it.activeTab == tab) it else it.copy(activeTab = tab) }
    }

    fun selectClockSubTab(subTab: ClockSubTab) {
        _uiState.update { if (it.clockSubTab == subTab) it else it.copy(clockSubTab = subTab) }
    }

    // ---- Alarms CRUD ----

    fun saveAlarm(alarm: AlarmItem) {
        viewModelScope.launch {
            alarmSaveGuard.runOrSkip {
                val requestedKey = alarm.id.takeIf { it > 0L }
                val initialGen = requestedKey?.let { alarmGenerationTracker.nextGeneration(it) }
                runSafely(R.string.clock_msg_alarm_save_failed) {
                    if (isAlarmGenerationStale(requestedKey, initialGen)) return@runSafely
                    val existing = when {
                        alarm.id > 0L -> dao.getAlarmById(alarm.id)
                        alarm.uid.isNotBlank() -> dao.getAlarmByUid(alarm.uid.trim())
                        else -> null
                    }
                    val trackingKey = requestedKey ?: existing?.id?.takeIf { it > 0L }
                    val generation = if (requestedKey == null && trackingKey != null) {
                        alarmGenerationTracker.nextGeneration(trackingKey)
                    } else {
                        initialGen
                    }
                    if (isAlarmGenerationStale(trackingKey, generation)) return@runSafely
                    val normalized = clockVmNormalizeAlarmForSave(
                        alarm = alarm,
                        existing = existing?.toDomain(),
                        nowMillis = System.currentTimeMillis(),
                        generatedUid = UUID.randomUUID().toString()
                    )
                    val savedId = dao.upsertAlarm(normalized.toEntity())
                    val persisted = normalized.copy(id = if (normalized.id > 0L) normalized.id else savedId)
                    if (isAlarmGenerationStale(trackingKey, generation)) return@runSafely
                    syncAlarmSchedule(persisted)
                    postString(R.string.clock_msg_alarm_saved)
                }
            }
        }
    }

    fun deleteAlarm(alarmId: Long) {
        if (alarmId <= 0L) return
        viewModelScope.launch {
            alarmDeleteGuard.runOrSkip(alarmId) {
                val generation = alarmGenerationTracker.nextGeneration(alarmId)
                runSafely(R.string.clock_msg_alarm_delete_failed) {
                    if (!alarmGenerationTracker.isCurrent(alarmId, generation)) return@runSafely
                    AlarmScheduler.cancelAlarm(appContext, alarmId)
                    dao.deleteAlarmById(alarmId)
                    postString(R.string.clock_msg_alarm_deleted)
                }
            }
        }
    }

    fun toggleAlarm(alarm: AlarmItem, enabled: Boolean) {
        mutateExistingAlarm(alarm = alarm, guard = alarmToggleGuard) { current ->
            val updated = current.copy(
                isEnabled = enabled,
                skipNextTriggerEpochMillis = if (enabled) current.skipNextTriggerEpochMillis else null,
                updatedAtMillis = System.currentTimeMillis()
            )
            updated to null
        }
    }

    fun skipNextAlarm(alarm: AlarmItem) {
        if (!alarm.isEnabled) return
        mutateExistingAlarm(alarm = alarm, guard = alarmSkipGuard) { current ->
            if (!current.isEnabled) return@mutateExistingAlarm null
            val nextTrigger = computeNextTriggerMillis(
                alarm = current.copy(skipNextTriggerEpochMillis = null),
                nowEpochMillis = System.currentTimeMillis(),
                zone = ZoneId.systemDefault()
            ) ?: return@mutateExistingAlarm null
            val updated = current.copy(
                skipNextTriggerEpochMillis = nextTrigger,
                updatedAtMillis = System.currentTimeMillis()
            )
            updated to R.string.clock_msg_alarm_skipped_next
        }
    }

    fun clearSkipNext(alarm: AlarmItem) {
        if (alarm.skipNextTriggerEpochMillis == null) return
        mutateExistingAlarm(alarm = alarm, guard = alarmSkipGuard) { current ->
            if (current.skipNextTriggerEpochMillis == null) return@mutateExistingAlarm null
            val updated = current.copy(
                skipNextTriggerEpochMillis = null,
                updatedAtMillis = System.currentTimeMillis()
            )
            updated to R.string.clock_msg_alarm_skip_cleared
        }
    }

    private fun mutateExistingAlarm(
        alarm: AlarmItem,
        guard: KeyedActionGuard<Long>,
        transform: (AlarmItem) -> Pair<AlarmItem, Int?>?
    ) {
        val guardKey = clockVmAlarmGuardKey(alarm)
        viewModelScope.launch {
            guard.runOrSkip(guardKey) {
                val generation = alarmGenerationTracker.nextGeneration(guardKey)
                runSafely(R.string.clock_msg_alarm_save_failed) {
                    val current = if (alarm.id > 0L) {
                        dao.getAlarmById(alarm.id)?.toDomain() ?: return@runSafely
                    } else {
                        alarm
                    }
                    if (!alarmGenerationTracker.isCurrent(guardKey, generation)) return@runSafely
                    val (updated, successMessageResId) = transform(current) ?: return@runSafely
                    dao.upsertAlarm(updated.toEntity())
                    if (!alarmGenerationTracker.isCurrent(guardKey, generation)) return@runSafely
                    syncAlarmSchedule(updated)
                    if (successMessageResId != null) postString(successMessageResId)
                }
            }
        }
    }

    private fun syncAlarmSchedule(alarm: AlarmItem) {
        if (alarm.isEnabled) {
            AlarmScheduler.scheduleAlarm(appContext, alarm)
        } else {
            AlarmScheduler.cancelAlarm(appContext, alarm.id)
        }
    }

    private fun isAlarmGenerationStale(key: Long?, generation: Long?): Boolean =
        key != null && generation != null && !alarmGenerationTracker.isCurrent(key, generation)

    // ---- World Clock CRUD ----

    fun addWorldClock(zoneId: String, nameEn: String, nameRu: String) {
        val cleanZone = zoneId.trim()
        if (cleanZone.isEmpty()) return
        viewModelScope.launch {
            worldClockAddGuard.runOrSkip {
                runSafely(R.string.clock_msg_world_city_add_failed) {
                    val existing = dao.getWorldClocks()
                    if (existing.any { it.zoneId == cleanZone }) {
                        postString(R.string.clock_msg_world_city_exists)
                        return@runSafely
                    }
                    val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
                    val cleanEn = nameEn.trim().ifEmpty { cleanZone }
                    dao.upsertWorldClock(
                        WorldClockEntity(
                            zoneId = cleanZone,
                            displayNameEn = cleanEn,
                            displayNameRu = nameRu.trim().ifEmpty { cleanEn },
                            sortOrder = nextOrder
                        )
                    )
                    postString(R.string.clock_msg_world_city_added)
                }
            }
        }
    }

    fun removeWorldClock(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch {
            worldClockRemoveGuard.runOrSkip(id) {
                runSafely(R.string.clock_msg_world_city_remove_failed) {
                    dao.deleteWorldClockById(id)
                    postString(R.string.clock_msg_world_city_removed)
                }
            }
        }
    }

    // ---- Multi-Timer Engine (monotonic SystemClock.elapsedRealtime) ----

    fun startTimer(label: String, durationSeconds: Long) {
        timerStartGuard.runOrSkip {
            val totalMillis = clockVmClampTimerDurationSeconds(durationSeconds) * 1_000L
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            val id = nextTimerId.getAndIncrement()
            val generation = timerGenerationTracker.nextGeneration(id)
            val newTimer = ActiveTimer(
                id = id,
                label = label.trim(),
                totalMillis = totalMillis,
                remainingMillis = totalMillis,
                isRunning = true,
                endElapsedRealtimeMillis = nowElapsed + totalMillis
            )
            _activeTimerRemainingMillis.update { it + (id to totalMillis) }
            _uiState.update { it.copy(activeTimers = listOf(newTimer) + it.activeTimers) }
            AlarmScheduler.scheduleTimerAlertAtElapsed(
                appContext, id, newTimer.label, newTimer.endElapsedRealtimeMillis
            )
            persistenceCoordinator.persistTimerSnapshot(newTimer, generation, nowElapsed, nowEpoch)
            ensureTimerTicker()
        }
    }

    fun togglePauseTimer(id: Long) = mutateActiveTimer(
        id = id,
        transform = ::clockVmTogglePauseTimerItem,
        syncAlert = { target ->
            if (target.isRunning) {
                AlarmScheduler.scheduleTimerAlertAtElapsed(
                    appContext, target.id, target.label, target.endElapsedRealtimeMillis
                )
            } else {
                AlarmScheduler.cancelTimerAlert(appContext, target.id)
            }
        },
        ensureTicker = true,
        stopTickerIfIdle = true
    )

    fun addOneMinute(id: Long) = mutateActiveTimer(
        id = id,
        transform = ::clockVmAddOneMinuteTimerItem,
        syncAlert = { target ->
            if (target.isRunning) {
                AlarmScheduler.scheduleTimerAlertAtElapsed(
                    appContext, target.id, target.label, target.endElapsedRealtimeMillis
                )
            }
        },
        ensureTicker = false,
        stopTickerIfIdle = false
    )

    fun resetTimer(id: Long) = mutateActiveTimer(
        id = id,
        transform = { timer, _ -> clockVmResetTimerItem(timer) },
        syncAlert = { AlarmScheduler.cancelTimerAlert(appContext, id) },
        cancelAlertWhenMissing = true,
        ensureTicker = false,
        stopTickerIfIdle = true
    )

    fun removeTimer(id: Long) {
        timerActionGuard.runOrSkip(id) {
            val generation = timerGenerationTracker.nextGeneration(id)
            _activeTimerRemainingMillis.update { it - id }
            _uiState.update { state ->
                state.copy(activeTimers = state.activeTimers.filterNot { it.id == id })
            }
            AlarmScheduler.cancelTimerAlert(appContext, id)
            persistenceCoordinator.deletePersistedTimer(id, generation)
            stopTimerTickerIfIdle()
        }
    }

    fun addTimerPreset(label: String, durationSeconds: Long) {
        val clampedSeconds = clockVmClampTimerDurationSeconds(durationSeconds)
        viewModelScope.launch {
            timerPresetSaveGuard.runOrSkip {
                runSafely(R.string.clock_msg_timer_preset_save_failed) {
                    dao.upsertTimerPreset(
                        TimerPresetEntity(
                            label = label.trim(),
                            durationSeconds = clampedSeconds,
                            uid = clockVmGenerateTimerPresetUid()
                        )
                    )
                    postString(R.string.clock_msg_timer_preset_saved)
                }
            }
        }
    }

    fun deleteTimerPreset(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch {
            timerPresetDeleteGuard.runOrSkip(id) {
                runSafely(R.string.clock_msg_timer_preset_delete_failed) {
                    dao.deleteTimerPresetById(id)
                    postString(R.string.clock_msg_timer_preset_deleted)
                }
            }
        }
    }

    private fun mutateActiveTimer(
        id: Long,
        transform: (ActiveTimer, Long) -> ActiveTimer,
        syncAlert: (ActiveTimer) -> Unit,
        cancelAlertWhenMissing: Boolean = false,
        ensureTicker: Boolean,
        stopTickerIfIdle: Boolean
    ) {
        timerActionGuard.runOrSkip(id) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            var updatedTimer: ActiveTimer? = null
            _uiState.update { state ->
                updatedTimer = null
                val next = state.activeTimers.map { timer ->
                    if (timer.id != id) timer else transform(timer, nowElapsed).also { updatedTimer = it }
                }
                if (updatedTimer == null) state else state.copy(activeTimers = next)
            }
            val target = updatedTimer
            if (target != null) {
                val generation = timerGenerationTracker.nextGeneration(target.id)
                _activeTimerRemainingMillis.update { it + (target.id to target.remainingMillis) }
                syncAlert(target)
                persistenceCoordinator.persistTimerSnapshot(target, generation, nowElapsed, nowEpoch)
            } else if (cancelAlertWhenMissing) {
                AlarmScheduler.cancelTimerAlert(appContext, id)
            }
            if (ensureTicker) ensureTimerTicker()
            if (stopTickerIfIdle) stopTimerTickerIfIdle()
        }
    }

    private fun ensureTimerTicker() {
        if (timerTickerJob?.isActive == true) return
        if (_uiState.value.activeTimers.none { it.isRunning }) return
        timerTickerJob = viewModelScope.launch {
            try {
                while (isActive) {
                    delay(CLOCK_VM_TIMER_TICK_INTERVAL_MS)
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val nowEpoch = System.currentTimeMillis()
                    val eval = clockVmEvaluateTimerTick(_uiState.value.activeTimers, nowElapsed)
                    val currentIds = _uiState.value.activeTimers.mapTo(HashSet()) { it.id }
                    _activeTimerRemainingMillis.update { existing ->
                        LinkedHashMap<Long, Long>(currentIds.size).apply {
                            for (timerId in currentIds) {
                                put(timerId, eval.remainingById[timerId] ?: existing[timerId] ?: 0L)
                            }
                        }
                    }
                    if (eval.finishedIds.isNotEmpty()) {
                        completeFinishedTimers(eval, nowElapsed, nowEpoch)
                    }
                    if (!eval.anyStillRunning && _uiState.value.activeTimers.none { it.isRunning }) {
                        break
                    }
                }
            } finally {
                if (timerTickerJob === coroutineContext[Job]) timerTickerJob = null
            }
        }
    }

    private fun completeFinishedTimers(
        eval: ClockVmTimerTickEvaluation,
        nowElapsed: Long,
        nowEpoch: Long
    ) {
        val finishedLabel = eval.firstFinishedLabel?.ifBlank {
            appContext.getString(R.string.clock_msg_timer_default_label)
        }
        val actuallyFinished = mutableListOf<ActiveTimer>()
        _uiState.update { state ->
            actuallyFinished.clear()
            val nextTimers = state.activeTimers.map { timer ->
                if (timer.id in eval.finishedIds &&
                    timer.isRunning &&
                    (timer.endElapsedRealtimeMillis - nowElapsed) <= 0L
                ) {
                    timer.copy(remainingMillis = 0L, isRunning = false, endElapsedRealtimeMillis = 0L)
                        .also { actuallyFinished.add(it) }
                } else {
                    timer
                }
            }
            if (actuallyFinished.isEmpty()) {
                state
            } else {
                val msg = finishedLabel?.let { appContext.getString(R.string.clock_msg_timer_finished, it) }
                    ?: state.pendingSnackbarMessage
                state.copy(activeTimers = nextTimers, pendingSnackbarMessage = msg)
            }
        }
        for (finishedTimer in actuallyFinished) {
            val generation = timerGenerationTracker.nextGeneration(finishedTimer.id)
            AlarmScheduler.cancelTimerAlert(appContext, finishedTimer.id)
            persistenceCoordinator.persistTimerSnapshot(finishedTimer, generation, nowElapsed, nowEpoch)
        }
    }

    private fun stopTimerTickerIfIdle() {
        if (_uiState.value.activeTimers.none { it.isRunning }) {
            timerTickerJob?.cancel()
            timerTickerJob = null
        }
    }

    // ---- Stopwatch Engine (monotonic SystemClock.elapsedRealtime) ----

    fun toggleStopwatch() {
        val generation = stopwatchGeneration.incrementAndGet()
        val current = _uiState.value
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowEpoch = System.currentTimeMillis()
        when {
            current.stopwatchRunning -> {
                val elapsed = clockVmComputeStopwatchElapsedMillis(
                    stopwatchAccumulatedMillis, stopwatchBaseElapsedMillis, nowElapsed
                )
                stopwatchAccumulatedMillis = elapsed
                stopwatchBaseElapsedMillis = 0L
                stopwatchBaseEpochMillis = 0L
                stopwatchTickerJob?.cancel()
                stopwatchTickerJob = null
                _stopwatchTickMillis.value = elapsed
                _uiState.update { it.copy(stopwatchElapsedMillis = elapsed, stopwatchRunning = false) }
                persistCurrentStopwatchSnapshot(nowEpoch, generation)
            }
            stopwatchAccumulatedMillis >= CLOCK_VM_MAX_STOPWATCH_MILLIS -> {
                _stopwatchTickMillis.value = CLOCK_VM_MAX_STOPWATCH_MILLIS
                _uiState.update {
                    it.copy(stopwatchElapsedMillis = CLOCK_VM_MAX_STOPWATCH_MILLIS, stopwatchRunning = false)
                }
                persistCurrentStopwatchSnapshot(nowEpoch, generation)
            }
            else -> {
                stopwatchBaseElapsedMillis = nowElapsed
                stopwatchBaseEpochMillis = nowEpoch
                _stopwatchTickMillis.value = stopwatchAccumulatedMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS)
                _uiState.update { it.copy(stopwatchRunning = true) }
                persistCurrentStopwatchSnapshot(nowEpoch, generation)
                startStopwatchTicker()
            }
        }
    }

    fun resetStopwatch() {
        val generation = stopwatchGeneration.incrementAndGet()
        stopwatchTickerJob?.cancel()
        stopwatchTickerJob = null
        stopwatchBaseElapsedMillis = 0L
        stopwatchBaseEpochMillis = 0L
        stopwatchAccumulatedMillis = 0L
        _stopwatchTickMillis.value = 0L
        _uiState.update {
            it.copy(stopwatchElapsedMillis = 0L, stopwatchRunning = false, stopwatchLaps = emptyList())
        }
        persistenceCoordinator.clearPersistedStopwatch(generation)
    }

    /** Records a lap, storing newest laps first with sequential 1-based [StopwatchLap.number]. */
    fun recordLap() {
        val current = _uiState.value
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowEpoch = System.currentTimeMillis()
        val totalMillis = if (current.stopwatchRunning) {
            clockVmComputeStopwatchElapsedMillis(
                stopwatchAccumulatedMillis, stopwatchBaseElapsedMillis, nowElapsed
            )
        } else {
            current.stopwatchElapsedMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS)
        }
        val lap = clockVmCreateNextStopwatchLap(current.stopwatchLaps, totalMillis) ?: return
        val generation = stopwatchGeneration.incrementAndGet()
        _stopwatchTickMillis.value = lap.totalMillis
        _uiState.update { state ->
            state.copy(
                stopwatchElapsedMillis = lap.totalMillis,
                stopwatchLaps = listOf(lap) + state.stopwatchLaps
            )
        }
        persistCurrentStopwatchSnapshot(nowEpoch, generation)
    }

    private fun startStopwatchTicker() {
        stopwatchTickerJob?.cancel()
        stopwatchTickerJob = viewModelScope.launch {
            try {
                while (isActive) {
                    delay(CLOCK_VM_STOPWATCH_TICK_INTERVAL_MS)
                    if (!_uiState.value.stopwatchRunning) break
                    val elapsed = clockVmComputeStopwatchElapsedMillis(
                        stopwatchAccumulatedMillis, stopwatchBaseElapsedMillis, SystemClock.elapsedRealtime()
                    )
                    if (elapsed >= CLOCK_VM_MAX_STOPWATCH_MILLIS) {
                        val generation = stopwatchGeneration.incrementAndGet()
                        stopwatchAccumulatedMillis = CLOCK_VM_MAX_STOPWATCH_MILLIS
                        stopwatchBaseElapsedMillis = 0L
                        stopwatchBaseEpochMillis = 0L
                        _stopwatchTickMillis.value = CLOCK_VM_MAX_STOPWATCH_MILLIS
                        _uiState.update { state ->
                            if (!state.stopwatchRunning) state
                            else state.copy(
                                stopwatchElapsedMillis = CLOCK_VM_MAX_STOPWATCH_MILLIS,
                                stopwatchRunning = false
                            )
                        }
                        persistCurrentStopwatchSnapshot(System.currentTimeMillis(), generation)
                        break
                    }
                    if (elapsed / CLOCK_VM_STOPWATCH_CENTISECOND_MS !=
                        _stopwatchTickMillis.value / CLOCK_VM_STOPWATCH_CENTISECOND_MS
                    ) {
                        _stopwatchTickMillis.value = elapsed
                    }
                }
            } finally {
                if (stopwatchTickerJob === coroutineContext[Job]) stopwatchTickerJob = null
            }
        }
    }

    private fun applyRestoredStopwatch(
        restored: ClockVmRestoredStopwatch,
        baselineGeneration: Long,
        nowEpoch: Long
    ) {
        if (!stopwatchGeneration.compareAndSet(baselineGeneration, baselineGeneration + 1L)) return
        val appliedGeneration = baselineGeneration + 1L
        stopwatchAccumulatedMillis = restored.accumulatedMillis
        stopwatchBaseElapsedMillis = restored.baseElapsedMillis
        stopwatchBaseEpochMillis = restored.baseEpochMillis
        _stopwatchTickMillis.value = restored.currentElapsedMillis
        _uiState.update {
            it.copy(
                stopwatchElapsedMillis = restored.currentElapsedMillis,
                stopwatchRunning = restored.isRunning,
                stopwatchLaps = restored.laps
            )
        }
        when {
            restored.hitCapWhileRunning -> persistCurrentStopwatchSnapshot(nowEpoch, appliedGeneration)
            restored.isRunning -> startStopwatchTicker()
        }
    }

    private fun persistCurrentStopwatchSnapshot(nowEpoch: Long, generation: Long) {
        val state = _uiState.value
        persistenceCoordinator.persistStopwatchSnapshot(
            isRunning = state.stopwatchRunning,
            accumulatedMillis = stopwatchAccumulatedMillis,
            baseElapsedMillis = stopwatchBaseElapsedMillis,
            baseEpochMillis = stopwatchBaseEpochMillis,
            laps = state.stopwatchLaps,
            nowEpoch = nowEpoch,
            generation = generation
        )
    }

    // ---- Preferences ----

    fun setDefaultSnoozeMinutes(minutes: Int) {
        val clamped = clockVmClampSnoozeMinutes(minutes)
        if (_uiState.value.defaultSnoozeMinutes == clamped) return
        preferencesStore.saveDefaultSnoozeMinutes(clamped)
        _uiState.update { it.copy(defaultSnoozeMinutes = clamped) }
    }

    fun setDefaultGradualVolumeSeconds(seconds: Int) {
        val clamped = clockVmClampGradualVolumeSeconds(seconds)
        if (_uiState.value.defaultGradualVolumeSeconds == clamped) return
        preferencesStore.saveDefaultGradualVolumeSeconds(clamped)
        _uiState.update { it.copy(defaultGradualVolumeSeconds = clamped) }
    }

    // ---- Vault & Sync ----

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) =
        syncCoordinator.exportVaultToUri(uri, passphrase)

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) =
        syncCoordinator.importVaultFromUri(uri, passphrase)

    fun refreshSyncState(
        passphraseConfigured: Boolean = false,
        isBusy: Boolean = false,
        inlineError: String? = null
    ) = syncCoordinator.refreshSyncState(passphraseConfigured, isBusy, inlineError)

    fun saveSafFolder(uri: Uri) = syncCoordinator.saveSafFolder(uri)

    fun disconnectSync() = syncCoordinator.disconnectSync()

    fun toggleWifiOnly(enabled: Boolean) = syncCoordinator.toggleWifiOnly(enabled)

    fun toggleChargingOnly(enabled: Boolean) = syncCoordinator.toggleChargingOnly(enabled)

    fun syncNowWithSaf(passphrase: CharArray) = syncCoordinator.syncNowWithSaf(passphrase)

    fun clearAuditLog() = syncCoordinator.clearAuditLog()

    fun showOAuthNotConfiguredMessage() = syncCoordinator.showOAuthNotConfiguredMessage()

    fun postInfoMessage(message: String) {
        if (message.isBlank()) return
        _uiState.update { it.copy(pendingSnackbarMessage = message) }
    }

    fun clearSnackbar() {
        _uiState.update { if (it.pendingSnackbarMessage == null) it else it.copy(pendingSnackbarMessage = null) }
    }

    override fun onCleared() {
        try {
            timerTickerJob?.cancel()
            timerTickerJob = null
            stopwatchTickerJob?.cancel()
            stopwatchTickerJob = null
            persistenceCoordinator.cancelAll()
        } finally {
            syncCoordinator.cancelAndWipeAll()
            super.onCleared()
        }
    }

    // ---- Helpers ----

    private suspend fun runSafely(errorResId: Int, block: suspend () -> Unit) {
        runCatchingCancellable { block() }.onFailure { postString(errorResId) }
    }

    private fun postString(resId: Int, vararg formatArgs: Any) {
        val message = if (formatArgs.isEmpty()) {
            appContext.getString(resId)
        } else {
            appContext.getString(resId, *formatArgs)
        }
        _uiState.update { it.copy(pendingSnackbarMessage = message) }
    }
}
