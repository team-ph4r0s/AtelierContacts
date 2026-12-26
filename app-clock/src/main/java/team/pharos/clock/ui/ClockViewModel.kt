package team.pharos.clock.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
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
import team.pharos.clock.data.PharosClockDatabase
import team.pharos.clock.data.TimerPresetEntity
import team.pharos.clock.data.WorldClockEntity
import team.pharos.clock.data.toDomain
import team.pharos.clock.data.toEntity
import team.pharos.clock.sync.ClockSyncController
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
private const val TIMER_TICK_INTERVAL_MS = 100L
private const val STOPWATCH_TICK_INTERVAL_MS = 30L
private const val AUDIT_FLOW_STOP_TIMEOUT_MS = 5_000L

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

    private val nextTimerId = AtomicLong(1L)
    private var timerTickerJob: Job? = null
    private var stopwatchTickerJob: Job? = null
    private var stopwatchBaseElapsedMillis: Long = 0L
    private var stopwatchAccumulatedMillis: Long = 0L

    init {
        observeAlarms()
        observeWorldClocks()
        observeTimerPresets()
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
            runSafely(R.string.clock_msg_alarm_save_failed) {
                val now = System.currentTimeMillis()
                val normalized = alarm.copy(
                    uid = alarm.uid.ifBlank { UUID.randomUUID().toString() },
                    hour = alarm.hour.coerceIn(0, 23),
                    minute = alarm.minute.coerceIn(0, 59),
                    label = alarm.label.trim(),
                    snoozeMinutes = alarm.snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES),
                    gradualVolumeSeconds = alarm.gradualVolumeSeconds.coerceIn(
                        MIN_GRADUAL_VOLUME_SECONDS,
                        MAX_GRADUAL_VOLUME_SECONDS
                    ),
                    updatedAtMillis = now
                )
                val savedId = dao.upsertAlarm(normalized.toEntity())
                val persisted = normalized.copy(id = if (normalized.id > 0L) normalized.id else savedId)
                if (persisted.isEnabled) {
                    AlarmScheduler.scheduleAlarm(appContext, persisted)
                } else {
                    AlarmScheduler.cancelAlarm(appContext, persisted.id)
                }
                postString(R.string.clock_msg_alarm_saved)
            }
        }
    }

    fun deleteAlarm(alarmId: Long) {
        if (alarmId <= 0L) return
        viewModelScope.launch {
            runSafely(R.string.clock_msg_alarm_delete_failed) {
                AlarmScheduler.cancelAlarm(appContext, alarmId)
                dao.deleteAlarmById(alarmId)
                postString(R.string.clock_msg_alarm_deleted)
            }
        }
    }

    fun toggleAlarm(alarm: AlarmItem, enabled: Boolean) {
        viewModelScope.launch {
            runSafely(R.string.clock_msg_alarm_save_failed) {
                val updated = alarm.copy(
                    isEnabled = enabled,
                    skipNextTriggerEpochMillis = if (enabled) alarm.skipNextTriggerEpochMillis else null,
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

    fun skipNextAlarm(alarm: AlarmItem) {
        if (!alarm.isEnabled) return
        val nextTrigger = computeNextTriggerMillis(
            alarm = alarm.copy(skipNextTriggerEpochMillis = null),
            nowEpochMillis = System.currentTimeMillis(),
            zone = ZoneId.systemDefault()
        ) ?: return
        viewModelScope.launch {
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

    fun clearSkipNext(alarm: AlarmItem) {
        if (alarm.skipNextTriggerEpochMillis == null) return
        viewModelScope.launch {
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

    // ---- World Clock CRUD ----

    fun addWorldClock(zoneId: String, nameEn: String, nameRu: String) {
        val cleanZone = zoneId.trim()
        if (cleanZone.isEmpty()) return
        val existing = _uiState.value.worldClocks
        if (existing.any { it.zoneId == cleanZone }) {
            postString(R.string.clock_msg_world_city_exists)
            return
        }
        viewModelScope.launch {
            runSafely(R.string.clock_msg_world_city_add_failed) {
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

    fun removeWorldClock(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch {
            runSafely(R.string.clock_msg_world_city_remove_failed) {
                dao.deleteWorldClockById(id)
                postString(R.string.clock_msg_world_city_removed)
            }
        }
    }

    // ---- Multi-Timer Engine (monotonic SystemClock.elapsedRealtime) ----

    fun startTimer(label: String, durationSeconds: Long) {
        val clampedSeconds = durationSeconds.coerceAtLeast(1L)
        val totalMillis = clampedSeconds * 1_000L
        val nowElapsed = SystemClock.elapsedRealtime()
        val id = nextTimerId.getAndIncrement()
        val newTimer = ActiveTimer(
            id = id,
            label = label.trim(),
            totalMillis = totalMillis,
            remainingMillis = totalMillis,
            isRunning = true,
            endElapsedRealtimeMillis = nowElapsed + totalMillis
        )
        _uiState.update { state ->
            state.copy(activeTimers = listOf(newTimer) + state.activeTimers)
        }
        ensureTimerTicker()
    }

    fun togglePauseTimer(id: Long) {
        val nowElapsed = SystemClock.elapsedRealtime()
        _uiState.update { state ->
            val updated = state.activeTimers.map { timer ->
                if (timer.id != id) {
                    timer
                } else if (timer.isRunning) {
                    val remaining = (timer.endElapsedRealtimeMillis - nowElapsed).coerceAtLeast(0L)
                    timer.copy(
                        isRunning = false,
                        remainingMillis = remaining,
                        endElapsedRealtimeMillis = 0L
                    )
                } else {
                    val resumeMillis = if (timer.remainingMillis > 0L) {
                        timer.remainingMillis
                    } else {
                        timer.totalMillis
                    }
                    timer.copy(
                        isRunning = true,
                        remainingMillis = resumeMillis,
                        endElapsedRealtimeMillis = nowElapsed + resumeMillis
                    )
                }
            }
            state.copy(activeTimers = updated)
        }
        ensureTimerTicker()
    }

    fun addOneMinute(id: Long) {
        val nowElapsed = SystemClock.elapsedRealtime()
        _uiState.update { state ->
            val updated = state.activeTimers.map { timer ->
                if (timer.id != id) {
                    timer
                } else if (timer.isRunning) {
                    val currentRemaining = (timer.endElapsedRealtimeMillis - nowElapsed).coerceAtLeast(0L)
                    val nextRemaining = currentRemaining + ONE_MINUTE_MILLIS
                    timer.copy(
                        totalMillis = maxOf(timer.totalMillis, nextRemaining),
                        remainingMillis = nextRemaining,
                        endElapsedRealtimeMillis = nowElapsed + nextRemaining
                    )
                } else {
                    val nextRemaining = timer.remainingMillis + ONE_MINUTE_MILLIS
                    timer.copy(
                        totalMillis = maxOf(timer.totalMillis, nextRemaining),
                        remainingMillis = nextRemaining
                    )
                }
            }
            state.copy(activeTimers = updated)
        }
    }

    fun resetTimer(id: Long) {
        _uiState.update { state ->
            val updated = state.activeTimers.map { timer ->
                if (timer.id != id) {
                    timer
                } else {
                    timer.copy(
                        remainingMillis = timer.totalMillis,
                        isRunning = false,
                        endElapsedRealtimeMillis = 0L
                    )
                }
            }
            state.copy(activeTimers = updated)
        }
        stopTimerTickerIfIdle()
    }

    fun removeTimer(id: Long) {
        _uiState.update { state ->
            state.copy(activeTimers = state.activeTimers.filterNot { it.id == id })
        }
        stopTimerTickerIfIdle()
    }

    fun addTimerPreset(label: String, durationSeconds: Long) {
        val clampedSeconds = durationSeconds.coerceAtLeast(1L)
        viewModelScope.launch {
            runSafely(R.string.clock_msg_timer_preset_save_failed) {
                dao.upsertTimerPreset(
                    TimerPresetEntity(
                        label = label.trim(),
                        durationSeconds = clampedSeconds
                    )
                )
                postString(R.string.clock_msg_timer_preset_saved)
            }
        }
    }

    fun deleteTimerPreset(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch {
            runSafely(R.string.clock_msg_timer_preset_delete_failed) {
                dao.deleteTimerPresetById(id)
                postString(R.string.clock_msg_timer_preset_deleted)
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
                var finishedLabel: String? = null
                var anyStillRunning = false
                _uiState.update { state ->
                    val nextTimers = state.activeTimers.map { timer ->
                        if (!timer.isRunning) {
                            timer
                        } else {
                            val remaining = (timer.endElapsedRealtimeMillis - nowElapsed).coerceAtLeast(0L)
                            if (remaining == 0L) {
                                if (finishedLabel == null) {
                                    finishedLabel = timer.label.ifBlank {
                                        appContext.getString(R.string.clock_msg_timer_default_label)
                                    }
                                }
                                timer.copy(
                                    remainingMillis = 0L,
                                    isRunning = false,
                                    endElapsedRealtimeMillis = 0L
                                )
                            } else {
                                anyStillRunning = true
                                timer.copy(remainingMillis = remaining)
                            }
                        }
                    }
                    val nextMessage = finishedLabel?.let { label ->
                        appContext.getString(R.string.clock_msg_timer_finished, label)
                    } ?: state.pendingSnackbarMessage
                    state.copy(
                        activeTimers = nextTimers,
                        pendingSnackbarMessage = nextMessage
                    )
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
        val current = _uiState.value
        val nowElapsed = SystemClock.elapsedRealtime()
        if (current.stopwatchRunning) {
            val elapsed = stopwatchAccumulatedMillis + (nowElapsed - stopwatchBaseElapsedMillis).coerceAtLeast(0L)
            stopwatchAccumulatedMillis = elapsed
            stopwatchTickerJob?.cancel()
            stopwatchTickerJob = null
            _uiState.update { state ->
                state.copy(
                    stopwatchElapsedMillis = elapsed,
                    stopwatchRunning = false
                )
            }
        } else {
            stopwatchBaseElapsedMillis = nowElapsed
            _uiState.update { state -> state.copy(stopwatchRunning = true) }
            startStopwatchTicker()
        }
    }

    fun resetStopwatch() {
        stopwatchTickerJob?.cancel()
        stopwatchTickerJob = null
        stopwatchBaseElapsedMillis = 0L
        stopwatchAccumulatedMillis = 0L
        _uiState.update { state ->
            state.copy(
                stopwatchElapsedMillis = 0L,
                stopwatchRunning = false,
                stopwatchLaps = emptyList()
            )
        }
    }

    /** Records a lap, storing newest laps first with sequential 1-based [StopwatchLap.number]. */
    fun recordLap() {
        val current = _uiState.value
        val totalMillis = if (current.stopwatchRunning) {
            val nowElapsed = SystemClock.elapsedRealtime()
            stopwatchAccumulatedMillis + (nowElapsed - stopwatchBaseElapsedMillis).coerceAtLeast(0L)
        } else {
            current.stopwatchElapsedMillis
        }
        if (totalMillis <= 0L) return
        val previousTotal = current.stopwatchLaps.firstOrNull()?.totalMillis ?: 0L
        val lapMillis = (totalMillis - previousTotal).coerceAtLeast(0L)
        val nextNumber = current.stopwatchLaps.size + 1
        val lap = StopwatchLap(
            number = nextNumber,
            lapMillis = lapMillis,
            totalMillis = totalMillis
        )
        _uiState.update { state ->
            state.copy(
                stopwatchElapsedMillis = totalMillis,
                stopwatchLaps = listOf(lap) + state.stopwatchLaps
            )
        }
    }

    private fun startStopwatchTicker() {
        stopwatchTickerJob?.cancel()
        stopwatchTickerJob = viewModelScope.launch {
            while (isActive) {
                delay(STOPWATCH_TICK_INTERVAL_MS)
                val nowElapsed = SystemClock.elapsedRealtime()
                val elapsed = stopwatchAccumulatedMillis + (nowElapsed - stopwatchBaseElapsedMillis).coerceAtLeast(0L)
                _uiState.update { state ->
                    if (!state.stopwatchRunning) state else state.copy(stopwatchElapsedMillis = elapsed)
                }
            }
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
        viewModelScope.launch {
            try {
                val result = syncController.exportToSaf(uri, passphraseCopy)
                result.onSuccess { count ->
                    postString(R.string.clock_msg_vault_exported, count)
                }.onFailure {
                    postString(R.string.clock_msg_vault_export_failed)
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
            postString(R.string.clock_msg_passphrase_required)
            return
        }
        viewModelScope.launch {
            try {
                val result = syncController.importFromSaf(uri, passphraseCopy)
                result.onSuccess { count ->
                    runCatching { AlarmScheduler.rescheduleAllEnabled(appContext) }
                    postString(R.string.clock_msg_vault_imported, count)
                }.onFailure { error ->
                    if (error is DecryptionAuthException) {
                        postString(R.string.clock_msg_vault_wrong_passphrase)
                    } else {
                        postString(R.string.clock_msg_vault_import_failed)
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
        postString(R.string.clock_msg_sync_folder_selected)
    }

    fun disconnectSync() {
        syncController.saveSafFolderUri(null)
        syncController.saveProvider(null)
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
        viewModelScope.launch {
            try {
                refreshSyncState(passphraseConfigured = true, isBusy = true)
                val (result, itemCount) = syncController.syncWithSafBridge(passphraseCopy)
                when (result) {
                    is SyncResult.Success -> {
                        runCatching { AlarmScheduler.rescheduleAllEnabled(appContext) }
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        postString(R.string.clock_msg_sync_completed, itemCount)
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
            runSafely(R.string.clock_msg_audit_clear_failed) {
                syncController.clearAuditLog()
                postString(R.string.clock_msg_audit_cleared)
            }
        }
    }

    fun showOAuthNotConfiguredMessage() {
        if (syncController.isOfflineFlavor()) {
            postString(R.string.clock_msg_oauth_offline_disabled)
        } else {
            postString(R.string.clock_msg_oauth_not_configured)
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

    // ---- Helpers ----

    private suspend fun runSafely(errorResId: Int, block: suspend () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            postString(errorResId)
        }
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
