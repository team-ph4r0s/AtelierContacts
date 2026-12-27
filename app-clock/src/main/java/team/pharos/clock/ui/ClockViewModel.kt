package team.pharos.clock.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.ZoneId
import java.util.Locale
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
import team.pharos.clock.core.StopwatchLap
import team.pharos.clock.core.TimerPreset
import team.pharos.clock.core.WorldClockCity
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.data.ActiveTimerEntity
import team.pharos.clock.data.PharosClockDatabase
import team.pharos.clock.data.StopwatchStateEntity
import team.pharos.clock.data.TimerPresetEntity
import team.pharos.clock.data.WorldClockEntity
import team.pharos.clock.data.toDomain
import team.pharos.clock.data.toEntity
import team.pharos.clock.sync.ClockSyncController
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

private const val PREFS_NAME = "pharos_clock_prefs"
private const val KEY_DEFAULT_SNOOZE_MINUTES = "pref_default_snooze_minutes"
private const val KEY_DEFAULT_GRADUAL_VOLUME_SECONDS = "pref_default_gradual_volume_seconds"

private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MIN_GRADUAL_VOLUME_SECONDS = 0
private const val MAX_GRADUAL_VOLUME_SECONDS = 120
private const val ONE_MINUTE_MILLIS = 60_000L
private const val MAX_TIMER_DURATION_SECONDS = 365L * 24L * 3_600L
private const val MAX_TIMER_DURATION_MILLIS = MAX_TIMER_DURATION_SECONDS * 1_000L
private const val MAX_STOPWATCH_MILLIS = ((99L * 60L + 59L) * 60L + 59L) * 1_000L + 990L
private const val MAX_STOPWATCH_LAPS = 500
private const val MAX_LAPS_JSON_LENGTH = 64_000
private const val TIMER_TICK_INTERVAL_MS = 100L
private const val STOPWATCH_TICK_INTERVAL_MS = 40L
private const val STOPWATCH_CENTISECOND_MS = 10L
private const val AUDIT_FLOW_STOP_TIMEOUT_MS = 5_000L
private const val TIMER_PRESET_UID_PREFIX = "tp-"
private const val TIMER_PRESET_UID_SUFFIX = "@pharos.local"

private const val MAX_USER_MESSAGE_LENGTH = 240
private val LAP_JSON_ENTRY_REGEX = Regex(
    """\{\s*"n"\s*:\s*(\d+)\s*,\s*"l"\s*:\s*(\d+)\s*,\s*"t"\s*:\s*(\d+)\s*\}"""
)
private val TECHNICAL_JARGON_REGEX = Regex(
    """(объектов:|снимок|в этой сборке|in this build|/data/|/storage/|content://|\b(OAuth|SAF|E2EE|HLC|PBKDF2|PHAR02|PHCLK\d*|PHRK01|ATEL01|AES|GCM|SHA-256|KDF|UTF-8|WebDAV|SQLite|Exception|Throwable|IOException|IllegalArgument|SecurityException)\b)""",
    RegexOption.IGNORE_CASE
)

class ClockViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dao = PharosClockDatabase.getInstance(appContext).clockDao()
    val syncController = ClockSyncController(appContext)

    private val _uiState = MutableStateFlow(
        ClockUiState(
            defaultSnoozeMinutes = loadDefaultSnoozeMinutes(),
            defaultGradualVolumeSeconds = loadDefaultGradualVolumeSeconds()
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
            started = SharingStarted.WhileSubscribed(AUDIT_FLOW_STOP_TIMEOUT_MS),
            initialValue = emptyList()
        )

    private val alarmSaveGuard = IdempotentActionGuard()
    private val alarmDeleteGuard = KeyedActionGuard<Long>()
    private val alarmToggleGuard = KeyedActionGuard<Long>()
    private val alarmSkipGuard = KeyedActionGuard<Long>()
    private val worldClockAddGuard = IdempotentActionGuard()
    private val worldClockRemoveGuard = KeyedActionGuard<Long>()
    private val timerStartGuard = IdempotentActionGuard()
    private val timerActionGuard = KeyedActionGuard<Long>()
    private val timerPresetSaveGuard = IdempotentActionGuard()
    private val timerPresetDeleteGuard = KeyedActionGuard<Long>()
    private val transferGuard = IdempotentActionGuard()
    private val auditClearGuard = IdempotentActionGuard()

    private val nextTimerId = AtomicLong(1L)
    private var timerTickerJob: Job? = null
    private var stopwatchTickerJob: Job? = null
    private var stopwatchBaseElapsedMillis: Long = 0L
    private var stopwatchBaseEpochMillis: Long = 0L
    private var stopwatchAccumulatedMillis: Long = 0L
    @Volatile
    private var stopwatchUserMutated: Boolean = false

    init {
        observeAlarms()
        observeWorldClocks()
        observeTimerPresets()
        restoreActiveTimers()
        restoreStopwatchState()
        refreshSyncState()
    }

    fun selectTab(tab: PharosClockTab) {
        _uiState.update { current ->
            if (current.activeTab == tab) current else current.copy(activeTab = tab)
        }
    }

    fun selectClockSubTab(subTab: ClockSubTab) {
        _uiState.update { current ->
            if (current.clockSubTab == subTab) current else current.copy(clockSubTab = subTab)
        }
    }

    // ---- Alarms CRUD ----

    fun saveAlarm(alarm: AlarmItem) {
        viewModelScope.launch {
            alarmSaveGuard.runOrSkip {
                runSafely(R.string.clock_msg_alarm_save_failed) {
                    val now = System.currentTimeMillis()
                    val existing = when {
                        alarm.id > 0L -> dao.getAlarmById(alarm.id)
                        alarm.uid.isNotBlank() -> dao.getAlarmByUid(alarm.uid.trim())
                        else -> null
                    }
                    val resolvedId = existing?.id ?: alarm.id.coerceAtLeast(0L)
                    val resolvedUid = existing?.uid?.takeIf { it.isNotBlank() }
                        ?: alarm.uid.trim().ifBlank { UUID.randomUUID().toString() }
                    val resolvedEnabled = existing?.isEnabled ?: alarm.isEnabled
                    val normalized = alarm.copy(
                        id = resolvedId,
                        uid = resolvedUid,
                        hour = alarm.hour.coerceIn(0, 23),
                        minute = alarm.minute.coerceIn(0, 59),
                        label = alarm.label.trim(),
                        isEnabled = resolvedEnabled,
                        snoozeMinutes = alarm.snoozeMinutes.coerceIn(
                            MIN_SNOOZE_MINUTES,
                            MAX_SNOOZE_MINUTES
                        ),
                        gradualVolumeSeconds = alarm.gradualVolumeSeconds.coerceIn(
                            MIN_GRADUAL_VOLUME_SECONDS,
                            MAX_GRADUAL_VOLUME_SECONDS
                        ),
                        skipNextTriggerEpochMillis = if (resolvedEnabled) {
                            alarm.skipNextTriggerEpochMillis
                        } else {
                            null
                        },
                        updatedAtMillis = now
                    )
                    val savedId = dao.upsertAlarm(normalized.toEntity())
                    val persisted = normalized.copy(
                        id = if (normalized.id > 0L) normalized.id else savedId
                    )
                    if (persisted.isEnabled) {
                        AlarmScheduler.scheduleAlarm(appContext, persisted)
                    } else {
                        AlarmScheduler.cancelAlarm(appContext, persisted.id)
                    }
                    postString(R.string.clock_msg_alarm_saved)
                }
            }
        }
    }

    fun deleteAlarm(alarmId: Long) {
        if (alarmId <= 0L) return
        viewModelScope.launch {
            alarmDeleteGuard.runOrSkip(alarmId) {
                runSafely(R.string.clock_msg_alarm_delete_failed) {
                    AlarmScheduler.cancelAlarm(appContext, alarmId)
                    dao.deleteAlarmById(alarmId)
                    postString(R.string.clock_msg_alarm_deleted)
                }
            }
        }
    }

    fun toggleAlarm(alarm: AlarmItem, enabled: Boolean) {
        val guardKey = if (alarm.id > 0L) alarm.id else alarm.uid.hashCode().toLong()
        viewModelScope.launch {
            alarmToggleGuard.runOrSkip(guardKey) {
                runSafely(R.string.clock_msg_alarm_save_failed) {
                    val updated = alarm.copy(
                        isEnabled = enabled,
                        skipNextTriggerEpochMillis = if (enabled) {
                            alarm.skipNextTriggerEpochMillis
                        } else {
                            null
                        },
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    dao.upsertAlarm(updated.toEntity())
                    if (enabled) {
                        AlarmScheduler.scheduleAlarm(appContext, updated)
                    } else {
                        AlarmScheduler.cancelAlarm(appContext, updated.id)
                    }
                }
            }
        }
    }

    fun skipNextAlarm(alarm: AlarmItem) {
        if (!alarm.isEnabled) return
        val nextTrigger = computeNextTriggerMillis(
            alarm = alarm.copy(skipNextTriggerEpochMillis = null),
            nowEpochMillis = System.currentTimeMillis(),
            zone = ZoneId.systemDefault()
        ) ?: return
        val guardKey = if (alarm.id > 0L) alarm.id else alarm.uid.hashCode().toLong()
        viewModelScope.launch {
            alarmSkipGuard.runOrSkip(guardKey) {
                runSafely(R.string.clock_msg_alarm_save_failed) {
                    val updated = alarm.copy(
                        skipNextTriggerEpochMillis = nextTrigger,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    dao.upsertAlarm(updated.toEntity())
                    AlarmScheduler.scheduleAlarm(appContext, updated)
                    postString(R.string.clock_msg_alarm_skipped_next)
                }
            }
        }
    }

    fun clearSkipNext(alarm: AlarmItem) {
        if (alarm.skipNextTriggerEpochMillis == null) return
        val guardKey = if (alarm.id > 0L) alarm.id else alarm.uid.hashCode().toLong()
        viewModelScope.launch {
            alarmSkipGuard.runOrSkip(guardKey) {
                runSafely(R.string.clock_msg_alarm_save_failed) {
                    val updated = alarm.copy(
                        skipNextTriggerEpochMillis = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    dao.upsertAlarm(updated.toEntity())
                    if (updated.isEnabled) {
                        AlarmScheduler.scheduleAlarm(appContext, updated)
                    }
                    postString(R.string.clock_msg_alarm_skip_cleared)
                }
            }
        }
    }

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
                    dao.upsertWorldClock(
                        WorldClockEntity(
                            zoneId = cleanZone,
                            displayNameEn = nameEn.trim().ifEmpty { cleanZone },
                            displayNameRu = nameRu.trim().ifEmpty { nameEn.trim().ifEmpty { cleanZone } },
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
            val clampedSeconds = durationSeconds.coerceIn(1L, MAX_TIMER_DURATION_SECONDS)
            val totalMillis = clampedSeconds * 1_000L
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            val id = nextTimerId.getAndIncrement()
            val newTimer = ActiveTimer(
                id = id,
                label = label.trim(),
                totalMillis = totalMillis,
                remainingMillis = totalMillis,
                isRunning = true,
                endElapsedRealtimeMillis = nowElapsed + totalMillis
            )
            _activeTimerRemainingMillis.update { current -> current + (id to totalMillis) }
            _uiState.update { state ->
                state.copy(activeTimers = listOf(newTimer) + state.activeTimers)
            }
            AlarmScheduler.scheduleTimerAlertAtElapsed(
                context = appContext,
                timerId = id,
                label = newTimer.label,
                triggerAtElapsedMillis = newTimer.endElapsedRealtimeMillis
            )
            persistTimerSnapshot(id, nowElapsed, nowEpoch)
            ensureTimerTicker()
        }
    }

    fun togglePauseTimer(id: Long) {
        timerActionGuard.runOrSkip(id) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            var updatedTimer: ActiveTimer? = null
            _uiState.update { state ->
                val updated = state.activeTimers.map { timer ->
                    if (timer.id != id) {
                        timer
                    } else if (timer.isRunning) {
                        val remaining = (timer.endElapsedRealtimeMillis - nowElapsed)
                            .coerceIn(0L, MAX_TIMER_DURATION_MILLIS)
                        timer.copy(
                            isRunning = false,
                            remainingMillis = remaining,
                            endElapsedRealtimeMillis = 0L
                        ).also { updatedTimer = it }
                    } else {
                        val resumeMillis = (if (timer.remainingMillis > 0L) {
                            timer.remainingMillis
                        } else {
                            timer.totalMillis
                        }).coerceIn(1L, MAX_TIMER_DURATION_MILLIS)
                        timer.copy(
                            isRunning = true,
                            remainingMillis = resumeMillis,
                            endElapsedRealtimeMillis = nowElapsed + resumeMillis
                        ).also { updatedTimer = it }
                    }
                }
                state.copy(activeTimers = updated)
            }
            val target = updatedTimer
            if (target != null) {
                _activeTimerRemainingMillis.update { current ->
                    current + (target.id to target.remainingMillis)
                }
                if (target.isRunning) {
                    AlarmScheduler.scheduleTimerAlertAtElapsed(
                        context = appContext,
                        timerId = target.id,
                        label = target.label,
                        triggerAtElapsedMillis = target.endElapsedRealtimeMillis
                    )
                } else {
                    AlarmScheduler.cancelTimerAlert(appContext, target.id)
                }
                persistTimerSnapshot(target.id, nowElapsed, nowEpoch)
            }
            ensureTimerTicker()
            stopTimerTickerIfIdle()
        }
    }

    fun addOneMinute(id: Long) {
        timerActionGuard.runOrSkip(id) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            var updatedTimer: ActiveTimer? = null
            _uiState.update { state ->
                val updated = state.activeTimers.map { timer ->
                    if (timer.id != id) {
                        timer
                    } else if (timer.isRunning) {
                        val currentRemaining = (timer.endElapsedRealtimeMillis - nowElapsed).coerceAtLeast(0L)
                        val nextRemaining = (currentRemaining + ONE_MINUTE_MILLIS)
                            .coerceAtMost(MAX_TIMER_DURATION_MILLIS)
                        timer.copy(
                            totalMillis = maxOf(timer.totalMillis, nextRemaining),
                            remainingMillis = nextRemaining,
                            endElapsedRealtimeMillis = nowElapsed + nextRemaining
                        ).also { updatedTimer = it }
                    } else {
                        val nextRemaining = (timer.remainingMillis + ONE_MINUTE_MILLIS)
                            .coerceAtMost(MAX_TIMER_DURATION_MILLIS)
                        timer.copy(
                            totalMillis = maxOf(timer.totalMillis, nextRemaining),
                            remainingMillis = nextRemaining
                        ).also { updatedTimer = it }
                    }
                }
                state.copy(activeTimers = updated)
            }
            val target = updatedTimer
            if (target != null) {
                _activeTimerRemainingMillis.update { current ->
                    current + (target.id to target.remainingMillis)
                }
                if (target.isRunning) {
                    AlarmScheduler.scheduleTimerAlertAtElapsed(
                        context = appContext,
                        timerId = target.id,
                        label = target.label,
                        triggerAtElapsedMillis = target.endElapsedRealtimeMillis
                    )
                }
                persistTimerSnapshot(target.id, nowElapsed, nowEpoch)
            }
        }
    }

    fun resetTimer(id: Long) {
        timerActionGuard.runOrSkip(id) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            var resetTotalMillis: Long? = null
            _uiState.update { state ->
                val updated = state.activeTimers.map { timer ->
                    if (timer.id != id) {
                        timer
                    } else {
                        resetTotalMillis = timer.totalMillis
                        timer.copy(
                            remainingMillis = timer.totalMillis,
                            isRunning = false,
                            endElapsedRealtimeMillis = 0L
                        )
                    }
                }
                state.copy(activeTimers = updated)
            }
            AlarmScheduler.cancelTimerAlert(appContext, id)
            resetTotalMillis?.let { total ->
                _activeTimerRemainingMillis.update { current -> current + (id to total) }
                persistTimerSnapshot(id, nowElapsed, nowEpoch)
            }
            stopTimerTickerIfIdle()
        }
    }

    fun removeTimer(id: Long) {
        timerActionGuard.runOrSkip(id) {
            _activeTimerRemainingMillis.update { current -> current - id }
            _uiState.update { state ->
                state.copy(activeTimers = state.activeTimers.filterNot { it.id == id })
            }
            AlarmScheduler.cancelTimerAlert(appContext, id)
            viewModelScope.launch {
                runCatchingCancellable {
                    dao.deleteActiveTimerById(id.toString())
                }
            }
            stopTimerTickerIfIdle()
        }
    }

    fun addTimerPreset(label: String, durationSeconds: Long) {
        val clampedSeconds = durationSeconds.coerceIn(1L, MAX_TIMER_DURATION_SECONDS)
        viewModelScope.launch {
            timerPresetSaveGuard.runOrSkip {
                runSafely(R.string.clock_msg_timer_preset_save_failed) {
                    dao.upsertTimerPreset(
                        TimerPresetEntity(
                            label = label.trim(),
                            durationSeconds = clampedSeconds,
                            uid = generateTimerPresetUid()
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

    private fun ensureTimerTicker() {
        if (timerTickerJob?.isActive == true) return
        if (_uiState.value.activeTimers.none { it.isRunning }) return
        timerTickerJob = viewModelScope.launch {
            while (isActive) {
                delay(TIMER_TICK_INTERVAL_MS)
                val nowElapsed = SystemClock.elapsedRealtime()
                val nowEpoch = System.currentTimeMillis()
                val timersSnapshot = _uiState.value.activeTimers
                val nextRemaining = LinkedHashMap<Long, Long>(timersSnapshot.size)
                var finishedLabel: String? = null
                var anyStillRunning = false
                val finishedIds = mutableListOf<Long>()
                for (timer in timersSnapshot) {
                    if (!timer.isRunning) {
                        nextRemaining[timer.id] = timer.remainingMillis
                    } else {
                        val remaining = (timer.endElapsedRealtimeMillis - nowElapsed).coerceAtLeast(0L)
                        nextRemaining[timer.id] = remaining
                        if (remaining == 0L) {
                            finishedIds.add(timer.id)
                            if (finishedLabel == null) {
                                finishedLabel = timer.label.ifBlank {
                                    appContext.getString(R.string.clock_msg_timer_default_label)
                                }
                            }
                        } else {
                            anyStillRunning = true
                        }
                    }
                }
                _activeTimerRemainingMillis.value = nextRemaining
                if (finishedIds.isNotEmpty()) {
                    val finishedIdSet = finishedIds.toHashSet()
                    val actuallyFinished = mutableListOf<Long>()
                    _uiState.update { state ->
                        val nextTimers = state.activeTimers.map { timer ->
                            if (timer.id in finishedIdSet &&
                                timer.isRunning &&
                                (timer.endElapsedRealtimeMillis - nowElapsed) <= 0L
                            ) {
                                actuallyFinished.add(timer.id)
                                timer.copy(
                                    remainingMillis = 0L,
                                    isRunning = false,
                                    endElapsedRealtimeMillis = 0L
                                )
                            } else {
                                timer
                            }
                        }
                        if (actuallyFinished.isEmpty()) {
                            state
                        } else {
                            val nextMessage = finishedLabel?.let { label ->
                                appContext.getString(R.string.clock_msg_timer_finished, label)
                            } ?: state.pendingSnackbarMessage
                            state.copy(
                                activeTimers = nextTimers,
                                pendingSnackbarMessage = nextMessage
                            )
                        }
                    }
                    for (finishedId in actuallyFinished) {
                        AlarmScheduler.cancelTimerAlert(appContext, finishedId)
                        persistTimerSnapshot(finishedId, nowElapsed, nowEpoch)
                    }
                }
                if (!anyStillRunning) break
            }
            timerTickerJob = null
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
        stopwatchUserMutated = true
        val current = _uiState.value
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowEpoch = System.currentTimeMillis()
        if (current.stopwatchRunning) {
            val elapsed = computeStopwatchElapsedMillis(nowElapsed)
            stopwatchAccumulatedMillis = elapsed
            stopwatchBaseElapsedMillis = 0L
            stopwatchBaseEpochMillis = 0L
            stopwatchTickerJob?.cancel()
            stopwatchTickerJob = null
            _stopwatchTickMillis.value = elapsed
            _uiState.update { state ->
                state.copy(
                    stopwatchElapsedMillis = elapsed,
                    stopwatchRunning = false
                )
            }
            persistStopwatchSnapshot(nowEpoch)
        } else if (stopwatchAccumulatedMillis >= MAX_STOPWATCH_MILLIS) {
            _stopwatchTickMillis.value = MAX_STOPWATCH_MILLIS
            _uiState.update { state ->
                state.copy(
                    stopwatchElapsedMillis = MAX_STOPWATCH_MILLIS,
                    stopwatchRunning = false
                )
            }
            persistStopwatchSnapshot(nowEpoch)
        } else {
            stopwatchBaseElapsedMillis = nowElapsed
            stopwatchBaseEpochMillis = nowEpoch
            _stopwatchTickMillis.value = stopwatchAccumulatedMillis.coerceIn(0L, MAX_STOPWATCH_MILLIS)
            _uiState.update { state -> state.copy(stopwatchRunning = true) }
            persistStopwatchSnapshot(nowEpoch)
            startStopwatchTicker()
        }
    }

    fun resetStopwatch() {
        stopwatchUserMutated = true
        stopwatchTickerJob?.cancel()
        stopwatchTickerJob = null
        stopwatchBaseElapsedMillis = 0L
        stopwatchBaseEpochMillis = 0L
        stopwatchAccumulatedMillis = 0L
        _stopwatchTickMillis.value = 0L
        _uiState.update { state ->
            state.copy(
                stopwatchElapsedMillis = 0L,
                stopwatchRunning = false,
                stopwatchLaps = emptyList()
            )
        }
        viewModelScope.launch {
            runCatchingCancellable {
                dao.clearStopwatchState()
            }
        }
    }

    /** Records a lap, storing newest laps first with sequential 1-based [StopwatchLap.number]. */
    fun recordLap() {
        val current = _uiState.value
        if (current.stopwatchLaps.size >= MAX_STOPWATCH_LAPS) return
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowEpoch = System.currentTimeMillis()
        val totalMillis = if (current.stopwatchRunning) {
            computeStopwatchElapsedMillis(nowElapsed)
        } else {
            current.stopwatchElapsedMillis.coerceIn(0L, MAX_STOPWATCH_MILLIS)
        }
        if (totalMillis <= 0L) return
        stopwatchUserMutated = true
        val previousTotal = current.stopwatchLaps.firstOrNull()?.totalMillis ?: 0L
        val lapMillis = (totalMillis - previousTotal).coerceAtLeast(0L)
        val nextNumber = current.stopwatchLaps.size + 1
        val lap = StopwatchLap(
            number = nextNumber,
            lapMillis = lapMillis,
            totalMillis = totalMillis
        )
        _stopwatchTickMillis.value = totalMillis
        _uiState.update { state ->
            state.copy(
                stopwatchElapsedMillis = totalMillis,
                stopwatchLaps = listOf(lap) + state.stopwatchLaps
            )
        }
        persistStopwatchSnapshot(nowEpoch)
    }

    private fun startStopwatchTicker() {
        stopwatchTickerJob?.cancel()
        stopwatchTickerJob = viewModelScope.launch {
            while (isActive) {
                delay(STOPWATCH_TICK_INTERVAL_MS)
                if (!_uiState.value.stopwatchRunning) break
                val nowElapsed = SystemClock.elapsedRealtime()
                val elapsed = computeStopwatchElapsedMillis(nowElapsed)
                if (elapsed >= MAX_STOPWATCH_MILLIS) {
                    stopwatchAccumulatedMillis = MAX_STOPWATCH_MILLIS
                    stopwatchBaseElapsedMillis = 0L
                    stopwatchBaseEpochMillis = 0L
                    _stopwatchTickMillis.value = MAX_STOPWATCH_MILLIS
                    _uiState.update { state ->
                        if (!state.stopwatchRunning) {
                            state
                        } else {
                            state.copy(
                                stopwatchElapsedMillis = MAX_STOPWATCH_MILLIS,
                                stopwatchRunning = false
                            )
                        }
                    }
                    persistStopwatchSnapshot(System.currentTimeMillis())
                    break
                }
                val centisecond = elapsed / STOPWATCH_CENTISECOND_MS
                if (centisecond != _stopwatchTickMillis.value / STOPWATCH_CENTISECOND_MS) {
                    _stopwatchTickMillis.value = elapsed
                }
            }
            stopwatchTickerJob = null
        }
    }

    private fun computeStopwatchElapsedMillis(nowElapsed: Long): Long {
        val delta = (nowElapsed - stopwatchBaseElapsedMillis).coerceAtLeast(0L)
        val remainingHeadroom = (MAX_STOPWATCH_MILLIS - stopwatchAccumulatedMillis).coerceAtLeast(0L)
        return if (delta >= remainingHeadroom) {
            MAX_STOPWATCH_MILLIS
        } else {
            stopwatchAccumulatedMillis + delta
        }
    }

    // ---- Preferences ----

    fun setDefaultSnoozeMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
        if (_uiState.value.defaultSnoozeMinutes == clamped) return
        prefs.edit { putInt(KEY_DEFAULT_SNOOZE_MINUTES, clamped) }
        _uiState.update { state -> state.copy(defaultSnoozeMinutes = clamped) }
    }

    fun setDefaultGradualVolumeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(MIN_GRADUAL_VOLUME_SECONDS, MAX_GRADUAL_VOLUME_SECONDS)
        if (_uiState.value.defaultGradualVolumeSeconds == clamped) return
        prefs.edit { putInt(KEY_DEFAULT_GRADUAL_VOLUME_SECONDS, clamped) }
        _uiState.update { state -> state.copy(defaultGradualVolumeSeconds = clamped) }
    }

    private fun loadDefaultSnoozeMinutes(): Int =
        prefs.getInt(KEY_DEFAULT_SNOOZE_MINUTES, ClockUiState.DEFAULT_SNOOZE_MINUTES)
            .coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)

    private fun loadDefaultGradualVolumeSeconds(): Int =
        prefs.getInt(KEY_DEFAULT_GRADUAL_VOLUME_SECONDS, ClockUiState.DEFAULT_GRADUAL_VOLUME_SECONDS)
            .coerceIn(MIN_GRADUAL_VOLUME_SECONDS, MAX_GRADUAL_VOLUME_SECONDS)

    // ---- Vault & Sync ----

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (passphraseCopy.size < ClockSyncController.MIN_PASSPHRASE_LENGTH) {
            passphraseCopy.fill('\u0000')
            postString(
                R.string.clock_msg_passphrase_too_short,
                ClockSyncController.MIN_PASSPHRASE_LENGTH
            )
            return
        }
        val job = viewModelScope.launch {
            try {
                transferGuard.runOrSkip {
                    val outcome = runCatchingCancellable {
                        syncController.exportToSaf(uri, passphraseCopy)
                    }.getOrElse { Result.failure(it) }
                    outcome.onSuccess { count ->
                        postString(R.string.clock_msg_vault_exported, count)
                    }.onFailure {
                        postString(R.string.clock_msg_vault_export_failed)
                    }
                }
            } finally {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (passphraseCopy.isEmpty()) {
            passphraseCopy.fill('\u0000')
            postString(R.string.clock_msg_passphrase_required)
            return
        }
        val job = viewModelScope.launch {
            try {
                transferGuard.runOrSkip {
                    val outcome = runCatchingCancellable {
                        syncController.importFromSaf(uri, passphraseCopy)
                    }.getOrElse { Result.failure(it) }
                    outcome.onSuccess { count ->
                        runCatchingCancellable { AlarmScheduler.rescheduleAllEnabled(appContext) }
                        postString(R.string.clock_msg_vault_imported, count)
                    }.onFailure { error ->
                        if (error is DecryptionAuthException) {
                            postString(R.string.clock_msg_vault_wrong_passphrase)
                        } else {
                            postString(R.string.clock_msg_vault_import_failed)
                        }
                    }
                }
            } finally {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun refreshSyncState(
        passphraseConfigured: Boolean = false,
        isBusy: Boolean = false,
        inlineError: String? = null
    ) {
        viewModelScope.launch {
            runCatchingCancellable {
                syncController.buildSyncSetupUiState(
                    passphraseConfigured = passphraseConfigured,
                    isBusy = isBusy,
                    inlineError = inlineError
                )
            }.onSuccess { state ->
                _syncSetupState.value = state
            }
        }
    }

    fun saveSafFolder(uri: Uri) {
        syncController.saveSafFolderUri(uri)
        refreshSyncState(passphraseConfigured = _syncSetupState.value.passphraseConfigured)
        postString(R.string.clock_msg_sync_folder_selected)
    }

    fun disconnectSync() {
        syncController.saveSafFolderUri(null)
        syncController.saveProvider(null)
        _uiState.update { state ->
            if (state.syncConflicts.isEmpty()) state else state.copy(syncConflicts = emptyList())
        }
        refreshSyncState(passphraseConfigured = false)
        postString(R.string.clock_msg_sync_disconnected)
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
            postString(R.string.clock_msg_passphrase_required)
            return
        }
        val job = viewModelScope.launch {
            try {
                transferGuard.runOrSkip {
                    refreshSyncState(passphraseConfigured = true, isBusy = true)
                    val syncOutcome = runCatchingCancellable {
                        syncController.syncWithSafBridge(passphraseCopy)
                    }
                    syncOutcome.onSuccess { (result, itemCount) ->
                        when (result) {
                            is SyncResult.Success -> {
                                runCatchingCancellable {
                                    AlarmScheduler.rescheduleAllEnabled(appContext)
                                }
                                val conflictCount = result.conflicts.size
                                _uiState.update { state ->
                                    state.copy(syncConflicts = result.conflicts)
                                }
                                refreshSyncState(passphraseConfigured = true, isBusy = false)
                                if (conflictCount > 0) {
                                    postInfoMessage(
                                        localized(
                                            ru = "Синхронизация завершена ($itemCount записей, конфликтов: $conflictCount)",
                                            en = "Sync completed ($itemCount entries, $conflictCount conflicts)"
                                        )
                                    )
                                } else {
                                    postString(R.string.clock_msg_sync_completed, itemCount)
                                }
                            }
                            is SyncResult.Skipped -> {
                                val safeReason = sanitizeUserMessage(
                                    result.reason,
                                    localized(ru = "Синхронизация пропущена", en = "Sync skipped")
                                )
                                refreshSyncState(passphraseConfigured = true, isBusy = false)
                                postInfoMessage(safeReason)
                            }
                            is SyncResult.Failure -> {
                                val safeMessage = sanitizeUserMessage(
                                    result.message,
                                    localized(
                                        ru = "Не удалось завершить синхронизацию. Попробуйте снова.",
                                        en = "Sync didn't finish. Please try again."
                                    )
                                )
                                refreshSyncState(
                                    passphraseConfigured = true,
                                    isBusy = false,
                                    inlineError = safeMessage
                                )
                                postInfoMessage(safeMessage)
                            }
                        }
                    }.onFailure {
                        val fallback = localized(
                            ru = "Не удалось завершить синхронизацию. Попробуйте снова.",
                            en = "Sync didn't finish. Please try again."
                        )
                        refreshSyncState(
                            passphraseConfigured = true,
                            isBusy = false,
                            inlineError = fallback
                        )
                        postInfoMessage(fallback)
                    }
                }
            } finally {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            auditClearGuard.runOrSkip {
                runSafely(R.string.clock_msg_audit_clear_failed) {
                    syncController.clearAuditLog()
                    postString(R.string.clock_msg_audit_cleared)
                }
            }
        }
    }

    fun showOAuthNotConfiguredMessage() {
        if (syncController.isOfflineFlavor()) {
            postString(R.string.clock_msg_oauth_offline_disabled)
        } else {
            postInfoMessage(
                localized(
                    ru = "Облачная синхронизация пока не подключена. Можно использовать локальную папку для резервных копий.",
                    en = "Cloud sync is not connected yet. You can use a local folder for encrypted backups."
                )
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

    override fun onCleared() {
        timerTickerJob?.cancel()
        stopwatchTickerJob?.cancel()
        super.onCleared()
    }

    // ---- Database Observation ----

    private fun observeAlarms() {
        viewModelScope.launch {
            dao.observeAlarms()
                .catch { /* Keep last known alarms if observation fails. */ }
                .collect { entities ->
                    val items = entities.map { it.toDomain() }
                        .sortedWith(compareBy<AlarmItem> { it.hour }.thenBy { it.minute }.thenBy { it.id })
                    _uiState.update { state -> state.copy(alarms = items) }
                }
        }
    }

    private fun observeWorldClocks() {
        viewModelScope.launch {
            dao.observeWorldClocks()
                .catch { /* Keep last known world clocks if observation fails. */ }
                .collect { entities ->
                    val items = entities.map { it.toDomain() }
                        .sortedWith(compareBy<WorldClockCity> { it.sortOrder }.thenBy { it.id })
                    _uiState.update { state -> state.copy(worldClocks = items) }
                }
        }
    }

    private fun observeTimerPresets() {
        viewModelScope.launch {
            dao.observeTimerPresets()
                .catch { /* Keep last known timer presets if observation fails. */ }
                .collect { entities ->
                    val items = entities.map { it.toDomain() }
                        .sortedWith(compareBy<TimerPreset> { it.durationSeconds }.thenBy { it.id })
                    _uiState.update { state -> state.copy(timerPresets = items) }
                }
        }
    }

    // ---- Persistence (Active Timers & Stopwatch) ----

    private fun restoreActiveTimers() {
        viewModelScope.launch {
            val entities = runCatchingCancellable { dao.getActiveTimers() }.getOrNull() ?: return@launch
            if (entities.isEmpty()) return@launch
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            val restored = mutableListOf<ActiveTimer>()
            var maxId = 0L
            for (entity in entities) {
                val parsedId = entity.timerId.toLongOrNull()?.takeIf { it > 0L } ?: continue
                if (parsedId > maxId) maxId = parsedId
                val safeDuration = entity.durationMillis.coerceIn(1L, MAX_TIMER_DURATION_MILLIS)
                val timer = if (entity.isRunning) {
                    val remaining = (entity.targetEndEpochMillis - nowEpoch)
                        .coerceIn(0L, MAX_TIMER_DURATION_MILLIS)
                    if (remaining > 0L) {
                        ActiveTimer(
                            id = parsedId,
                            label = entity.label.trim(),
                            totalMillis = maxOf(safeDuration, remaining),
                            remainingMillis = remaining,
                            isRunning = true,
                            endElapsedRealtimeMillis = nowElapsed + remaining
                        )
                    } else {
                        ActiveTimer(
                            id = parsedId,
                            label = entity.label.trim(),
                            totalMillis = safeDuration,
                            remainingMillis = 0L,
                            isRunning = false,
                            endElapsedRealtimeMillis = 0L
                        )
                    }
                } else {
                    val remaining = entity.remainingMillis.coerceIn(0L, MAX_TIMER_DURATION_MILLIS)
                    ActiveTimer(
                        id = parsedId,
                        label = entity.label.trim(),
                        totalMillis = maxOf(safeDuration, remaining),
                        remainingMillis = remaining,
                        isRunning = false,
                        endElapsedRealtimeMillis = 0L
                    )
                }
                restored.add(timer)
            }
            if (maxId > 0L) {
                nextTimerId.updateAndGet { current -> maxOf(current, maxId + 1L) }
            }
            if (restored.isEmpty()) return@launch
            val mergedToSchedule = mutableListOf<ActiveTimer>()
            val restoredRemaining = mutableMapOf<Long, Long>()
            _uiState.update { state ->
                val existingIds = state.activeTimers.mapTo(HashSet()) { it.id }
                val newOnes = restored.filterNot { it.id in existingIds }
                if (newOnes.isEmpty()) {
                    state
                } else {
                    newOnes.filterTo(mergedToSchedule) { it.isRunning }
                    newOnes.forEach { restoredRemaining[it.id] = it.remainingMillis }
                    state.copy(activeTimers = state.activeTimers + newOnes)
                }
            }
            if (restoredRemaining.isNotEmpty()) {
                _activeTimerRemainingMillis.update { current -> restoredRemaining + current }
            }
            for (timer in mergedToSchedule) {
                AlarmScheduler.scheduleTimerAlertAtElapsed(
                    context = appContext,
                    timerId = timer.id,
                    label = timer.label,
                    triggerAtElapsedMillis = timer.endElapsedRealtimeMillis
                )
            }
            ensureTimerTicker()
        }
    }

    private fun persistTimerSnapshot(timerId: Long, referenceElapsed: Long, referenceEpoch: Long) {
        viewModelScope.launch {
            runCatchingCancellable {
                val current = _uiState.value.activeTimers.firstOrNull { it.id == timerId }
                if (current == null) {
                    dao.deleteActiveTimerById(timerId.toString())
                    return@runCatchingCancellable
                }
                val remaining = if (current.isRunning) {
                    (current.endElapsedRealtimeMillis - referenceElapsed)
                        .coerceIn(0L, MAX_TIMER_DURATION_MILLIS)
                } else {
                    current.remainingMillis.coerceIn(0L, MAX_TIMER_DURATION_MILLIS)
                }
                val targetEndEpoch = if (current.isRunning) referenceEpoch + remaining else 0L
                dao.upsertActiveTimer(
                    ActiveTimerEntity(
                        timerId = current.id.toString(),
                        label = current.label.trim(),
                        durationMillis = current.totalMillis.coerceIn(1L, MAX_TIMER_DURATION_MILLIS),
                        remainingMillis = remaining,
                        targetEndEpochMillis = targetEndEpoch,
                        isRunning = current.isRunning,
                        updatedAtMillis = referenceEpoch
                    )
                )
            }
        }
    }

    private fun restoreStopwatchState() {
        viewModelScope.launch {
            val entity = runCatchingCancellable { dao.getStopwatchState() }.getOrNull() ?: return@launch
            if (stopwatchUserMutated) return@launch
            val laps = decodeStopwatchLapsJson(entity.lapsJson)
            val baseAccumulated = entity.accumulatedMillis.coerceIn(0L, MAX_STOPWATCH_MILLIS)
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            if (entity.isRunning) {
                val runningDelta = when {
                    entity.startedAtElapsedMillis > 0L && nowElapsed >= entity.startedAtElapsedMillis ->
                        (nowElapsed - entity.startedAtElapsedMillis).coerceAtLeast(0L)
                    entity.startedAtEpochMillis > 0L ->
                        (nowEpoch - entity.startedAtEpochMillis).coerceAtLeast(0L)
                    else -> 0L
                }
                val remainingHeadroom = (MAX_STOPWATCH_MILLIS - baseAccumulated).coerceAtLeast(0L)
                val currentElapsed = if (runningDelta >= remainingHeadroom) {
                    MAX_STOPWATCH_MILLIS
                } else {
                    baseAccumulated + runningDelta
                }
                if (stopwatchUserMutated) return@launch
                if (currentElapsed >= MAX_STOPWATCH_MILLIS) {
                    stopwatchAccumulatedMillis = MAX_STOPWATCH_MILLIS
                    stopwatchBaseElapsedMillis = 0L
                    stopwatchBaseEpochMillis = 0L
                    _stopwatchTickMillis.value = MAX_STOPWATCH_MILLIS
                    _uiState.update { state ->
                        state.copy(
                            stopwatchElapsedMillis = MAX_STOPWATCH_MILLIS,
                            stopwatchRunning = false,
                            stopwatchLaps = laps
                        )
                    }
                    persistStopwatchSnapshot(nowEpoch)
                } else {
                    stopwatchAccumulatedMillis = baseAccumulated
                    stopwatchBaseElapsedMillis = nowElapsed - runningDelta
                    stopwatchBaseEpochMillis = nowEpoch - runningDelta
                    _stopwatchTickMillis.value = currentElapsed
                    _uiState.update { state ->
                        state.copy(
                            stopwatchElapsedMillis = currentElapsed,
                            stopwatchRunning = true,
                            stopwatchLaps = laps
                        )
                    }
                    startStopwatchTicker()
                }
            } else {
                if (stopwatchUserMutated) return@launch
                stopwatchAccumulatedMillis = baseAccumulated
                stopwatchBaseElapsedMillis = 0L
                stopwatchBaseEpochMillis = 0L
                _stopwatchTickMillis.value = baseAccumulated
                _uiState.update { state ->
                    state.copy(
                        stopwatchElapsedMillis = baseAccumulated,
                        stopwatchRunning = false,
                        stopwatchLaps = laps
                    )
                }
            }
        }
    }

    private fun persistStopwatchSnapshot(nowEpoch: Long) {
        val state = _uiState.value
        val snapshot = StopwatchStateEntity(
            id = StopwatchStateEntity.SINGLETON_ID,
            isRunning = state.stopwatchRunning,
            accumulatedMillis = stopwatchAccumulatedMillis.coerceIn(0L, MAX_STOPWATCH_MILLIS),
            startedAtElapsedMillis = if (state.stopwatchRunning) stopwatchBaseElapsedMillis else 0L,
            startedAtEpochMillis = if (state.stopwatchRunning) stopwatchBaseEpochMillis else 0L,
            lapsJson = encodeStopwatchLapsJson(state.stopwatchLaps),
            updatedAtMillis = nowEpoch
        )
        viewModelScope.launch {
            runCatchingCancellable {
                dao.upsertStopwatchState(snapshot)
            }
        }
    }

    // ---- Helpers ----

    private suspend fun runSafely(errorResId: Int, block: suspend () -> Unit) {
        runCatchingCancellable { block() }
            .onFailure { postString(errorResId) }
    }

    private fun generateTimerPresetUid(): String =
        "$TIMER_PRESET_UID_PREFIX${UUID.randomUUID()}$TIMER_PRESET_UID_SUFFIX"

    private fun localized(ru: String, en: String): String =
        if (Locale.getDefault().language.equals("ru", ignoreCase = true)) ru else en

    private fun sanitizeUserMessage(raw: String, fallback: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() ||
            trimmed.length > MAX_USER_MESSAGE_LENGTH ||
            trimmed.contains('\n') ||
            trimmed.contains('\r') ||
            TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed)
        ) {
            return fallback
        }
        return trimmed
    }

    private fun encodeStopwatchLapsJson(laps: List<StopwatchLap>): String {
        if (laps.isEmpty()) return "[]"
        val bounded = laps.take(MAX_STOPWATCH_LAPS)
        val builder = StringBuilder(bounded.size * 36 + 2)
        builder.append('[')
        bounded.forEachIndexed { index, lap ->
            if (index > 0) builder.append(',')
            builder.append("{\"n\":")
                .append(lap.number.coerceAtLeast(1))
                .append(",\"l\":")
                .append(lap.lapMillis.coerceIn(0L, MAX_STOPWATCH_MILLIS))
                .append(",\"t\":")
                .append(lap.totalMillis.coerceIn(0L, MAX_STOPWATCH_MILLIS))
                .append('}')
        }
        builder.append(']')
        return builder.toString()
    }

    private fun decodeStopwatchLapsJson(raw: String): List<StopwatchLap> {
        if (raw.isBlank() || raw.length > MAX_LAPS_JSON_LENGTH) return emptyList()
        val result = ArrayList<StopwatchLap>()
        for (match in LAP_JSON_ENTRY_REGEX.findAll(raw)) {
            if (result.size >= MAX_STOPWATCH_LAPS) break
            val number = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: continue
            val lapMillis = match.groupValues[2].toLongOrNull()?.coerceIn(0L, MAX_STOPWATCH_MILLIS) ?: continue
            val totalMillis = match.groupValues[3].toLongOrNull()?.coerceIn(0L, MAX_STOPWATCH_MILLIS) ?: continue
            result.add(StopwatchLap(number = number, lapMillis = lapMillis, totalMillis = totalMillis))
        }
        return result.sortedByDescending { it.number }
    }

    private fun postString(resId: Int, vararg formatArgs: Any) {
        val message = if (formatArgs.isEmpty()) {
            appContext.getString(resId)
        } else {
            appContext.getString(resId, *formatArgs)
        }
        _uiState.update { state -> state.copy(pendingSnackbarMessage = message) }
    }
}
