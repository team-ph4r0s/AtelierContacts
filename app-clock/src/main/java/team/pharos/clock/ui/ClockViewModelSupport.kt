package team.pharos.clock.ui

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.edit
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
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
import team.pharos.clock.data.ActiveTimerEntity
import team.pharos.clock.data.PharosClockDao
import team.pharos.clock.data.StopwatchStateEntity
import team.pharos.clock.data.toDomain
import team.pharos.clock.sync.ClockSyncController
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.sync.model.SyncResult
import team.pharos.sync.ui.SyncSetupUiState

private const val CLOCK_PREFS_NAME = "pharos_clock_prefs"
private const val KEY_DEFAULT_SNOOZE_MINUTES = "pref_default_snooze_minutes"
private const val KEY_DEFAULT_GRADUAL_VOLUME_SECONDS = "pref_default_gradual_volume_seconds"

internal const val CLOCK_VM_MIN_SNOOZE_MINUTES = 1
internal const val CLOCK_VM_MAX_SNOOZE_MINUTES = 60
internal const val CLOCK_VM_MIN_GRADUAL_VOLUME_SECONDS = 0
internal const val CLOCK_VM_MAX_GRADUAL_VOLUME_SECONDS = 120
internal const val CLOCK_VM_ONE_MINUTE_MILLIS = 60_000L
internal const val CLOCK_VM_MAX_TIMER_DURATION_SECONDS = 365L * 24L * 3_600L
internal const val CLOCK_VM_MAX_TIMER_DURATION_MILLIS = CLOCK_VM_MAX_TIMER_DURATION_SECONDS * 1_000L
internal const val CLOCK_VM_MAX_STOPWATCH_MILLIS = ((99L * 60L + 59L) * 60L + 59L) * 1_000L + 990L
internal const val CLOCK_VM_MAX_STOPWATCH_LAPS = 500
internal const val CLOCK_VM_TIMER_TICK_INTERVAL_MS = 100L
internal const val CLOCK_VM_STOPWATCH_TICK_INTERVAL_MS = 40L
internal const val CLOCK_VM_STOPWATCH_CENTISECOND_MS = 10L
internal const val CLOCK_VM_AUDIT_FLOW_STOP_TIMEOUT_MS = 5_000L

private const val CLOCK_VM_MAX_LAPS_JSON_LENGTH = 64_000
private const val CLOCK_VM_TIMER_PRESET_UID_PREFIX = "tp-"
private const val CLOCK_VM_TIMER_PRESET_UID_SUFFIX = "@pharos.local"
private const val CLOCK_VM_MAX_USER_MESSAGE_LENGTH = 240

private val CLOCK_VM_LAP_JSON_ENTRY_REGEX = Regex(
    """\{\s*"n"\s*:\s*(\d+)\s*,\s*"l"\s*:\s*(\d+)\s*,\s*"t"\s*:\s*(\d+)\s*\}"""
)
private val CLOCK_VM_TECHNICAL_JARGON_REGEX = Regex(
    """(объектов:|снимок|в этой сборке|in this build|/data/|/storage/|content://|\b(OAuth|SAF|E2EE|HLC|PBKDF2|PHAR02|PHCLK\d*|PHRK01|ATEL01|AES|GCM|SHA-256|KDF|UTF-8|WebDAV|SQLite|Exception|Throwable|IOException|IllegalArgument|SecurityException)\b)""",
    RegexOption.IGNORE_CASE
)

internal fun clockVmShouldApplyGeneration(requestGeneration: Long, latestGeneration: Long): Boolean =
    requestGeneration > 0L && requestGeneration == latestGeneration

internal class ClockVmGenerationTracker<K : Any> {
    private val generations = ConcurrentHashMap<K, AtomicLong>()

    fun nextGeneration(key: K): Long =
        generations.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()

    fun isCurrent(key: K, generation: Long): Boolean {
        val current = generations[key]?.get() ?: return false
        return clockVmShouldApplyGeneration(generation, current)
    }

    fun hasGeneration(key: K): Boolean = (generations[key]?.get() ?: 0L) > 0L

    fun clear() = generations.clear()
}

internal fun clockVmAlarmGuardKey(alarm: AlarmItem): Long =
    if (alarm.id > 0L) alarm.id else alarm.uid.hashCode().toLong()

internal fun clockVmClampSnoozeMinutes(minutes: Int): Int =
    minutes.coerceIn(CLOCK_VM_MIN_SNOOZE_MINUTES, CLOCK_VM_MAX_SNOOZE_MINUTES)

internal fun clockVmClampGradualVolumeSeconds(seconds: Int): Int =
    seconds.coerceIn(CLOCK_VM_MIN_GRADUAL_VOLUME_SECONDS, CLOCK_VM_MAX_GRADUAL_VOLUME_SECONDS)

internal fun clockVmClampTimerDurationSeconds(durationSeconds: Long): Long =
    durationSeconds.coerceIn(1L, CLOCK_VM_MAX_TIMER_DURATION_SECONDS)

internal fun clockVmNormalizeAlarmForSave(
    alarm: AlarmItem,
    existing: AlarmItem?,
    nowMillis: Long,
    generatedUid: String = UUID.randomUUID().toString()
): AlarmItem {
    val resolvedEnabled = existing?.isEnabled ?: alarm.isEnabled
    return alarm.copy(
        id = existing?.id ?: alarm.id.coerceAtLeast(0L),
        uid = existing?.uid?.takeIf { it.isNotBlank() } ?: alarm.uid.trim().ifBlank { generatedUid },
        hour = alarm.hour.coerceIn(0, 23),
        minute = alarm.minute.coerceIn(0, 59),
        label = alarm.label.trim(),
        isEnabled = resolvedEnabled,
        snoozeMinutes = clockVmClampSnoozeMinutes(alarm.snoozeMinutes),
        gradualVolumeSeconds = clockVmClampGradualVolumeSeconds(alarm.gradualVolumeSeconds),
        skipNextTriggerEpochMillis = if (resolvedEnabled) alarm.skipNextTriggerEpochMillis else null,
        updatedAtMillis = nowMillis
    )
}

internal fun clockVmGenerateTimerPresetUid(uuid: String = UUID.randomUUID().toString()): String =
    "$CLOCK_VM_TIMER_PRESET_UID_PREFIX$uuid$CLOCK_VM_TIMER_PRESET_UID_SUFFIX"

internal fun clockVmLocalizedText(
    ru: String,
    en: String,
    locale: Locale = Locale.getDefault()
): String = if (locale.language.equals("ru", ignoreCase = true)) ru else en

internal fun clockVmFormatSyncConflictsMessage(
    itemCount: Int,
    conflictCount: Int,
    locale: Locale = Locale.getDefault()
): String = clockVmLocalizedText(
    ru = "Синхронизация завершена (записей: $itemCount, конфликтов: $conflictCount)",
    en = "Sync completed ($itemCount entries, $conflictCount conflicts)",
    locale = locale
)

internal fun clockVmSanitizeUserMessage(raw: String, fallback: String): String {
    val trimmed = raw.trim()
    val rejected = trimmed.isEmpty() ||
        trimmed.length > CLOCK_VM_MAX_USER_MESSAGE_LENGTH ||
        trimmed.contains('\n') ||
        trimmed.contains('\r') ||
        CLOCK_VM_TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed)
    return if (rejected) fallback else trimmed
}

internal fun clockVmWipePassphrase(buffer: CharArray?) {
    buffer?.fill('\u0000')
}

internal data class ClockVmTimerTickEvaluation(
    val remainingById: Map<Long, Long>,
    val finishedIds: Set<Long>,
    val firstFinishedLabel: String?,
    val anyStillRunning: Boolean
)

internal fun clockVmEvaluateTimerTick(
    timers: List<ActiveTimer>,
    nowElapsedMillis: Long
): ClockVmTimerTickEvaluation {
    val nextRemaining = LinkedHashMap<Long, Long>(timers.size)
    val finishedIds = LinkedHashSet<Long>()
    var firstFinishedLabel: String? = null
    var anyStillRunning = false
    for (timer in timers) {
        if (!timer.isRunning) {
            nextRemaining[timer.id] = timer.remainingMillis
        } else {
            val remaining = (timer.endElapsedRealtimeMillis - nowElapsedMillis).coerceAtLeast(0L)
            nextRemaining[timer.id] = remaining
            if (remaining == 0L) {
                finishedIds.add(timer.id)
                if (firstFinishedLabel == null) firstFinishedLabel = timer.label.trim()
            } else {
                anyStillRunning = true
            }
        }
    }
    return ClockVmTimerTickEvaluation(nextRemaining, finishedIds, firstFinishedLabel, anyStillRunning)
}

internal fun clockVmTogglePauseTimerItem(timer: ActiveTimer, nowElapsedMillis: Long): ActiveTimer =
    if (timer.isRunning) {
        val remaining = (timer.endElapsedRealtimeMillis - nowElapsedMillis)
            .coerceIn(0L, CLOCK_VM_MAX_TIMER_DURATION_MILLIS)
        timer.copy(isRunning = false, remainingMillis = remaining, endElapsedRealtimeMillis = 0L)
    } else {
        val base = if (timer.remainingMillis > 0L) timer.remainingMillis else timer.totalMillis
        val resumeMillis = base.coerceIn(1L, CLOCK_VM_MAX_TIMER_DURATION_MILLIS)
        timer.copy(
            isRunning = true,
            remainingMillis = resumeMillis,
            endElapsedRealtimeMillis = nowElapsedMillis + resumeMillis
        )
    }

internal fun clockVmAddOneMinuteTimerItem(timer: ActiveTimer, nowElapsedMillis: Long): ActiveTimer {
    val baseRemaining = if (timer.isRunning) {
        (timer.endElapsedRealtimeMillis - nowElapsedMillis).coerceAtLeast(0L)
    } else {
        timer.remainingMillis
    }
    val nextRemaining = (baseRemaining + CLOCK_VM_ONE_MINUTE_MILLIS)
        .coerceAtMost(CLOCK_VM_MAX_TIMER_DURATION_MILLIS)
    return timer.copy(
        totalMillis = maxOf(timer.totalMillis, nextRemaining),
        remainingMillis = nextRemaining,
        endElapsedRealtimeMillis = if (timer.isRunning) nowElapsedMillis + nextRemaining else 0L
    )
}

internal fun clockVmResetTimerItem(timer: ActiveTimer): ActiveTimer =
    timer.copy(remainingMillis = timer.totalMillis, isRunning = false, endElapsedRealtimeMillis = 0L)

internal fun clockVmRestoreActiveTimerEntity(
    entity: ActiveTimerEntity,
    nowElapsedMillis: Long,
    nowEpochMillis: Long
): ActiveTimer? {
    val parsedId = entity.timerId.toLongOrNull()?.takeIf { it > 0L } ?: return null
    val safeDuration = entity.durationMillis.coerceIn(1L, CLOCK_VM_MAX_TIMER_DURATION_MILLIS)
    val remaining = if (entity.isRunning) {
        (entity.targetEndEpochMillis - nowEpochMillis).coerceIn(0L, CLOCK_VM_MAX_TIMER_DURATION_MILLIS)
    } else {
        entity.remainingMillis.coerceIn(0L, CLOCK_VM_MAX_TIMER_DURATION_MILLIS)
    }
    val stillRunning = entity.isRunning && remaining > 0L
    return ActiveTimer(
        id = parsedId,
        label = entity.label.trim(),
        totalMillis = maxOf(safeDuration, remaining),
        remainingMillis = remaining,
        isRunning = stillRunning,
        endElapsedRealtimeMillis = if (stillRunning) nowElapsedMillis + remaining else 0L
    )
}

internal fun clockVmBuildActiveTimerEntity(
    timer: ActiveTimer,
    referenceElapsedMillis: Long,
    referenceEpochMillis: Long
): ActiveTimerEntity {
    val rawRemaining = if (timer.isRunning) {
        timer.endElapsedRealtimeMillis - referenceElapsedMillis
    } else {
        timer.remainingMillis
    }
    val remaining = rawRemaining.coerceIn(0L, CLOCK_VM_MAX_TIMER_DURATION_MILLIS)
    return ActiveTimerEntity(
        timerId = timer.id.toString(),
        label = timer.label.trim(),
        durationMillis = timer.totalMillis.coerceIn(1L, CLOCK_VM_MAX_TIMER_DURATION_MILLIS),
        remainingMillis = remaining,
        targetEndEpochMillis = if (timer.isRunning) referenceEpochMillis + remaining else 0L,
        isRunning = timer.isRunning,
        updatedAtMillis = referenceEpochMillis
    )
}

internal fun clockVmComputeStopwatchElapsedMillis(
    accumulatedMillis: Long,
    baseElapsedMillis: Long,
    nowElapsedMillis: Long
): Long {
    val safeAccumulated = accumulatedMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS)
    val delta = (nowElapsedMillis - baseElapsedMillis).coerceAtLeast(0L)
    val headroom = (CLOCK_VM_MAX_STOPWATCH_MILLIS - safeAccumulated).coerceAtLeast(0L)
    return if (delta >= headroom) CLOCK_VM_MAX_STOPWATCH_MILLIS else safeAccumulated + delta
}

internal fun clockVmCreateNextStopwatchLap(
    existingLaps: List<StopwatchLap>,
    totalMillis: Long
): StopwatchLap? {
    if (existingLaps.size >= CLOCK_VM_MAX_STOPWATCH_LAPS || totalMillis <= 0L) return null
    val clampedTotal = totalMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS)
    val previousTotal = existingLaps.firstOrNull()?.totalMillis ?: 0L
    return StopwatchLap(
        number = existingLaps.size + 1,
        lapMillis = (clampedTotal - previousTotal).coerceAtLeast(0L),
        totalMillis = clampedTotal
    )
}

internal fun clockVmEncodeStopwatchLapsJson(laps: List<StopwatchLap>): String {
    if (laps.isEmpty()) return "[]"
    val bounded = laps.take(CLOCK_VM_MAX_STOPWATCH_LAPS)
    val builder = StringBuilder(bounded.size * 36 + 2).append('[')
    bounded.forEachIndexed { index, lap ->
        if (index > 0) builder.append(',')
        builder.append("{\"n\":").append(lap.number.coerceAtLeast(1))
            .append(",\"l\":").append(lap.lapMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS))
            .append(",\"t\":").append(lap.totalMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS))
            .append('}')
    }
    return builder.append(']').toString()
}

internal fun clockVmDecodeStopwatchLapsJson(raw: String): List<StopwatchLap> {
    if (raw.isBlank() || raw.length > CLOCK_VM_MAX_LAPS_JSON_LENGTH) return emptyList()
    val result = ArrayList<StopwatchLap>()
    for (match in CLOCK_VM_LAP_JSON_ENTRY_REGEX.findAll(raw)) {
        if (result.size >= CLOCK_VM_MAX_STOPWATCH_LAPS) break
        val number = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: continue
        val lapMs = match.groupValues[2].toLongOrNull()?.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS)
            ?: continue
        val totalMs = match.groupValues[3].toLongOrNull()?.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS)
            ?: continue
        result.add(StopwatchLap(number = number, lapMillis = lapMs, totalMillis = totalMs))
    }
    return result.sortedByDescending { it.number }
}

internal data class ClockVmRestoredStopwatch(
    val accumulatedMillis: Long,
    val baseElapsedMillis: Long,
    val baseEpochMillis: Long,
    val currentElapsedMillis: Long,
    val isRunning: Boolean,
    val laps: List<StopwatchLap>,
    val hitCapWhileRunning: Boolean
)

internal fun clockVmResolveRestoredStopwatch(
    entity: StopwatchStateEntity,
    nowElapsedMillis: Long,
    nowEpochMillis: Long
): ClockVmRestoredStopwatch {
    val laps = clockVmDecodeStopwatchLapsJson(entity.lapsJson)
    val baseAccumulated = entity.accumulatedMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS)
    if (!entity.isRunning) {
        return ClockVmRestoredStopwatch(baseAccumulated, 0L, 0L, baseAccumulated, false, laps, false)
    }
    val runningDelta = when {
        entity.startedAtElapsedMillis > 0L && nowElapsedMillis >= entity.startedAtElapsedMillis ->
            (nowElapsedMillis - entity.startedAtElapsedMillis).coerceAtLeast(0L)
        entity.startedAtEpochMillis > 0L ->
            (nowEpochMillis - entity.startedAtEpochMillis).coerceAtLeast(0L)
        else -> 0L
    }
    val headroom = (CLOCK_VM_MAX_STOPWATCH_MILLIS - baseAccumulated).coerceAtLeast(0L)
    val elapsed = if (runningDelta >= headroom) CLOCK_VM_MAX_STOPWATCH_MILLIS else baseAccumulated + runningDelta
    return if (elapsed >= CLOCK_VM_MAX_STOPWATCH_MILLIS) {
        ClockVmRestoredStopwatch(
            CLOCK_VM_MAX_STOPWATCH_MILLIS, 0L, 0L, CLOCK_VM_MAX_STOPWATCH_MILLIS, false, laps, true
        )
    } else {
        ClockVmRestoredStopwatch(
            baseAccumulated, nowElapsedMillis - runningDelta, nowEpochMillis - runningDelta,
            elapsed, true, laps, false
        )
    }
}

internal class ClockVmPreferencesStore(context: Context) {
    private val prefs = context.getSharedPreferences(CLOCK_PREFS_NAME, Context.MODE_PRIVATE)

    fun loadDefaultSnoozeMinutes(): Int = clockVmClampSnoozeMinutes(
        prefs.getInt(KEY_DEFAULT_SNOOZE_MINUTES, ClockUiState.DEFAULT_SNOOZE_MINUTES)
    )

    fun saveDefaultSnoozeMinutes(minutes: Int) =
        prefs.edit { putInt(KEY_DEFAULT_SNOOZE_MINUTES, clockVmClampSnoozeMinutes(minutes)) }

    fun loadDefaultGradualVolumeSeconds(): Int = clockVmClampGradualVolumeSeconds(
        prefs.getInt(KEY_DEFAULT_GRADUAL_VOLUME_SECONDS, ClockUiState.DEFAULT_GRADUAL_VOLUME_SECONDS)
    )

    fun saveDefaultGradualVolumeSeconds(seconds: Int) =
        prefs.edit { putInt(KEY_DEFAULT_GRADUAL_VOLUME_SECONDS, clockVmClampGradualVolumeSeconds(seconds)) }
}

internal class ClockVmPersistenceCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val dao: PharosClockDao,
    private val uiState: MutableStateFlow<ClockUiState>,
    private val activeTimerRemainingMillis: MutableStateFlow<Map<Long, Long>>,
    private val nextTimerId: AtomicLong,
    private val timerGenerationTracker: ClockVmGenerationTracker<Long>,
    private val stopwatchGeneration: AtomicLong,
    private val onEnsureTimerTicker: () -> Unit,
    private val onApplyRestoredStopwatch: (ClockVmRestoredStopwatch, Long, Long) -> Unit
) {
    private val jobsLock = Any()
    private val trackedJobs = HashSet<Job>()

    fun startObservers() {
        observeTable(dao.observeAlarms()) { entities ->
            val items = entities.map { it.toDomain() }
                .sortedWith(compareBy<AlarmItem> { it.hour }.thenBy { it.minute }.thenBy { it.id })
            uiState.update { it.copy(alarms = items) }
        }
        observeTable(dao.observeWorldClocks()) { entities ->
            val items = entities.map { it.toDomain() }
                .sortedWith(compareBy<WorldClockCity> { it.sortOrder }.thenBy { it.id })
            uiState.update { it.copy(worldClocks = items) }
        }
        observeTable(dao.observeTimerPresets()) { entities ->
            val items = entities.map { it.toDomain() }
                .sortedWith(compareBy<TimerPreset> { it.durationSeconds }.thenBy { it.id })
            uiState.update { it.copy(timerPresets = items) }
        }
    }

    fun restoreActiveTimers() {
        launchTracked {
            val entities = runCatchingCancellable { dao.getActiveTimers() }.getOrNull() ?: return@launchTracked
            if (entities.isEmpty()) return@launchTracked
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowEpoch = System.currentTimeMillis()
            val restored = ArrayList<ActiveTimer>(entities.size)
            var maxId = 0L
            for (entity in entities) {
                val timer = clockVmRestoreActiveTimerEntity(entity, nowElapsed, nowEpoch) ?: continue
                if (timer.id > maxId) maxId = timer.id
                restored.add(timer)
            }
            if (maxId > 0L) nextTimerId.updateAndGet { maxOf(it, maxId + 1L) }
            if (restored.isEmpty()) return@launchTracked
            val mergedToSchedule = mutableListOf<ActiveTimer>()
            val restoredRemaining = mutableMapOf<Long, Long>()
            uiState.update { state ->
                mergedToSchedule.clear()
                restoredRemaining.clear()
                val existingIds = state.activeTimers.mapTo(HashSet()) { it.id }
                val newOnes = restored.filterNot { it.id in existingIds || timerGenerationTracker.hasGeneration(it.id) }
                if (newOnes.isEmpty()) {
                    state
                } else {
                    newOnes.filterTo(mergedToSchedule) { it.isRunning }
                    newOnes.forEach { restoredRemaining[it.id] = it.remainingMillis }
                    state.copy(activeTimers = state.activeTimers + newOnes)
                }
            }
            if (restoredRemaining.isNotEmpty()) {
                activeTimerRemainingMillis.update { current -> restoredRemaining + current }
            }
            for (timer in mergedToSchedule) {
                AlarmScheduler.scheduleTimerAlertAtElapsed(
                    appContext, timer.id, timer.label, timer.endElapsedRealtimeMillis
                )
            }
            onEnsureTimerTicker()
        }
    }

    fun persistTimerSnapshot(
        timer: ActiveTimer, generation: Long, referenceElapsed: Long, referenceEpoch: Long
    ) {
        val entity = clockVmBuildActiveTimerEntity(timer, referenceElapsed, referenceEpoch)
        launchTracked {
            runCatchingCancellable {
                if (timerGenerationTracker.isCurrent(timer.id, generation)) dao.upsertActiveTimer(entity)
            }
        }
    }

    fun deletePersistedTimer(timerId: Long, generation: Long) = launchTracked {
        runCatchingCancellable {
            if (timerGenerationTracker.isCurrent(timerId, generation)) {
                dao.deleteActiveTimerById(timerId.toString())
            }
        }
    }

    fun restoreStopwatchState() {
        val baselineGeneration = stopwatchGeneration.get()
        launchTracked {
            val entity = runCatchingCancellable { dao.getStopwatchState() }.getOrNull() ?: return@launchTracked
            if (stopwatchGeneration.get() != baselineGeneration) return@launchTracked
            val nowEpoch = System.currentTimeMillis()
            val restored = clockVmResolveRestoredStopwatch(entity, SystemClock.elapsedRealtime(), nowEpoch)
            if (stopwatchGeneration.get() != baselineGeneration) return@launchTracked
            onApplyRestoredStopwatch(restored, baselineGeneration, nowEpoch)
        }
    }

    fun persistStopwatchSnapshot(
        isRunning: Boolean, accumulatedMillis: Long, baseElapsedMillis: Long,
        baseEpochMillis: Long, laps: List<StopwatchLap>, nowEpoch: Long, generation: Long
    ) {
        val snapshot = StopwatchStateEntity(
            id = StopwatchStateEntity.SINGLETON_ID,
            isRunning = isRunning,
            accumulatedMillis = accumulatedMillis.coerceIn(0L, CLOCK_VM_MAX_STOPWATCH_MILLIS),
            startedAtElapsedMillis = if (isRunning) baseElapsedMillis else 0L,
            startedAtEpochMillis = if (isRunning) baseEpochMillis else 0L,
            lapsJson = clockVmEncodeStopwatchLapsJson(laps),
            updatedAtMillis = nowEpoch
        )
        launchTracked {
            runCatchingCancellable {
                if (clockVmShouldApplyGeneration(generation, stopwatchGeneration.get())) {
                    dao.upsertStopwatchState(snapshot)
                }
            }
        }
    }

    fun clearPersistedStopwatch(generation: Long) = launchTracked {
        runCatchingCancellable {
            if (clockVmShouldApplyGeneration(generation, stopwatchGeneration.get())) {
                dao.clearStopwatchState()
            }
        }
    }

    fun cancelAll() {
        val snapshot = synchronized(jobsLock) { trackedJobs.toList().also { trackedJobs.clear() } }
        snapshot.forEach { it.cancel() }
    }

    private fun <T> observeTable(flow: Flow<T>, onCollect: (T) -> Unit) {
        launchTracked {
            flow.catch { /* Keep last known items if observation fails. */ }
                .collect { onCollect(it) }
        }
    }

    private fun launchTracked(block: suspend CoroutineScope.() -> Unit) {
        val job = scope.launch(block = block)
        synchronized(jobsLock) { trackedJobs.add(job) }
        job.invokeOnCompletion { synchronized(jobsLock) { trackedJobs.remove(job) } }
    }
}

internal class ClockVmSyncCoordinator(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val syncController: ClockSyncController,
    private val uiState: MutableStateFlow<ClockUiState>,
    private val syncSetupState: MutableStateFlow<SyncSetupUiState>,
    private val onPostString: (Int, Array<out Any>) -> Unit,
    private val onPostInfoMessage: (String) -> Unit
) {
    private val transferGuard = IdempotentActionGuard()
    private val auditClearGuard = IdempotentActionGuard()
    private val syncStateGeneration = AtomicLong(0L)

    private val jobsLock = Any()
    private val activeTransferJobs = HashSet<Job>()
    private var syncStateJob: Job? = null
    private var auditClearJob: Job? = null

    private val bufferLock = Any()
    private val activePassphraseBuffers: MutableSet<CharArray> =
        Collections.newSetFromMap(IdentityHashMap())

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) = launchWithWipedPassphrase(
        passphrase = passphrase,
        minLength = ClockSyncController.MIN_PASSPHRASE_LENGTH,
        onTooShort = {
            postString(R.string.clock_msg_passphrase_too_short, ClockSyncController.MIN_PASSPHRASE_LENGTH)
        }
    ) { safePassphrase ->
        val outcome = runCatchingCancellable { syncController.exportToSaf(uri, safePassphrase) }
            .getOrElse { Result.failure(it) }
        outcome.onSuccess { count -> postString(R.string.clock_msg_vault_exported, count) }
            .onFailure { postString(R.string.clock_msg_vault_export_failed) }
    }

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) = launchWithWipedPassphrase(
        passphrase = passphrase,
        minLength = 1,
        onTooShort = { postString(R.string.clock_msg_passphrase_required) }
    ) { safePassphrase ->
        val outcome = runCatchingCancellable { syncController.importFromSaf(uri, safePassphrase) }
            .getOrElse { Result.failure(it) }
        outcome.onSuccess { count ->
            runCatchingCancellable { AlarmScheduler.rescheduleAllEnabled(appContext) }
            postString(R.string.clock_msg_vault_imported, count)
        }.onFailure { error ->
            postString(
                if (error is DecryptionAuthException) R.string.clock_msg_vault_wrong_passphrase
                else R.string.clock_msg_vault_import_failed
            )
        }
    }

    fun refreshSyncState(
        passphraseConfigured: Boolean = false,
        isBusy: Boolean = false,
        inlineError: String? = null
    ) {
        val generation = syncStateGeneration.incrementAndGet()
        syncStateJob?.cancel()
        syncStateJob = scope.launch {
            runCatchingCancellable {
                syncController.buildSyncSetupUiState(
                    passphraseConfigured = passphraseConfigured,
                    isBusy = isBusy,
                    inlineError = inlineError
                )
            }.onSuccess { state ->
                if (clockVmShouldApplyGeneration(generation, syncStateGeneration.get())) {
                    syncSetupState.value = state
                }
            }
        }
    }

    fun saveSafFolder(uri: Uri) {
        syncController.saveSafFolderUri(uri)
        refreshSyncState(passphraseConfigured = syncSetupState.value.passphraseConfigured)
        postString(R.string.clock_msg_sync_folder_selected)
    }

    fun disconnectSync() {
        syncController.saveSafFolderUri(null)
        syncController.saveProvider(null)
        uiState.update { if (it.syncConflicts.isEmpty()) it else it.copy(syncConflicts = emptyList()) }
        refreshSyncState(passphraseConfigured = false)
        postString(R.string.clock_msg_sync_disconnected)
    }

    fun toggleWifiOnly(enabled: Boolean) {
        syncController.setWifiOnly(enabled)
        refreshSyncState(passphraseConfigured = syncSetupState.value.passphraseConfigured)
    }

    fun toggleChargingOnly(enabled: Boolean) {
        syncController.setChargingOnly(enabled)
        refreshSyncState(passphraseConfigured = syncSetupState.value.passphraseConfigured)
    }

    fun syncNowWithSaf(passphrase: CharArray) = launchWithWipedPassphrase(
        passphrase = passphrase,
        minLength = 1,
        onTooShort = { postString(R.string.clock_msg_passphrase_required) }
    ) { safePassphrase ->
        refreshSyncState(passphraseConfigured = true, isBusy = true)
        runCatchingCancellable { syncController.syncWithSafBridge(safePassphrase) }
            .onSuccess { (result, itemCount) ->
                when (result) {
                    is SyncResult.Success -> {
                        runCatchingCancellable { AlarmScheduler.rescheduleAllEnabled(appContext) }
                        val conflictCount = result.conflicts.size
                        uiState.update { it.copy(syncConflicts = result.conflicts) }
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        if (conflictCount > 0) {
                            onPostInfoMessage(clockVmFormatSyncConflictsMessage(itemCount, conflictCount))
                        } else {
                            postString(R.string.clock_msg_sync_completed, itemCount)
                        }
                    }
                    is SyncResult.Skipped -> {
                        val safeReason = clockVmSanitizeUserMessage(
                            result.reason,
                            clockVmLocalizedText(ru = "Синхронизация пропущена", en = "Sync skipped")
                        )
                        refreshSyncState(passphraseConfigured = true, isBusy = false)
                        onPostInfoMessage(safeReason)
                    }
                    is SyncResult.Failure -> reportSyncFailure(
                        clockVmSanitizeUserMessage(result.message, defaultSyncFailureMessage())
                    )
                }
            }.onFailure { reportSyncFailure(defaultSyncFailureMessage()) }
    }

    fun clearAuditLog() {
        auditClearJob = scope.launch {
            auditClearGuard.runOrSkip {
                runCatchingCancellable {
                    syncController.clearAuditLog()
                    postString(R.string.clock_msg_audit_cleared)
                }.onFailure { postString(R.string.clock_msg_audit_clear_failed) }
            }
        }
    }

    fun showOAuthNotConfiguredMessage() {
        if (syncController.isOfflineFlavor()) {
            postString(R.string.clock_msg_oauth_offline_disabled)
        } else {
            onPostInfoMessage(
                clockVmLocalizedText(
                    ru = "Облачная синхронизация пока не подключена. Можно использовать локальную папку для резервных копий.",
                    en = "Cloud sync is not connected yet. You can use a local folder for encrypted backups."
                )
            )
        }
    }

    fun cancelAndWipeAll() {
        try {
            syncStateJob?.cancel()
            syncStateJob = null
            auditClearJob?.cancel()
            auditClearJob = null
            val jobs = synchronized(jobsLock) { activeTransferJobs.toList().also { activeTransferJobs.clear() } }
            jobs.forEach { it.cancel() }
        } finally {
            wipeAllPassphraseBuffers()
        }
    }

    private fun reportSyncFailure(message: String) {
        refreshSyncState(passphraseConfigured = true, isBusy = false, inlineError = message)
        onPostInfoMessage(message)
    }

    private fun defaultSyncFailureMessage(): String = clockVmLocalizedText(
        ru = "Не удалось завершить синхронизацию. Попробуйте снова.",
        en = "Sync didn't finish. Please try again."
    )

    private fun launchWithWipedPassphrase(
        passphrase: CharArray,
        minLength: Int,
        onTooShort: () -> Unit,
        block: suspend (CharArray) -> Unit
    ) {
        val passphraseCopy = try { passphrase.copyOf() } finally { clockVmWipePassphrase(passphrase) }
        if (passphraseCopy.size < minLength) {
            clockVmWipePassphrase(passphraseCopy)
            onTooShort()
            return
        }
        if (transferGuard.isRunning || !scope.isActive) {
            clockVmWipePassphrase(passphraseCopy)
            return
        }
        synchronized(bufferLock) { activePassphraseBuffers.add(passphraseCopy) }
        val job = try {
            scope.launch {
                try { transferGuard.runOrSkip { block(passphraseCopy) } } finally {
                    wipeAndUnregisterPassphrase(passphraseCopy)
                }
            }
        } catch (error: Throwable) {
            wipeAndUnregisterPassphrase(passphraseCopy)
            throw error
        }
        synchronized(jobsLock) { activeTransferJobs.add(job) }
        job.invokeOnCompletion {
            wipeAndUnregisterPassphrase(passphraseCopy)
            synchronized(jobsLock) { activeTransferJobs.remove(job) }
        }
    }

    private fun wipeAndUnregisterPassphrase(buffer: CharArray) {
        try { clockVmWipePassphrase(buffer) } finally {
            synchronized(bufferLock) { activePassphraseBuffers.remove(buffer) }
        }
    }

    private fun wipeAllPassphraseBuffers() {
        val buffers = synchronized(bufferLock) {
            activePassphraseBuffers.toList().also { activePassphraseBuffers.clear() }
        }
        for (buffer in buffers) clockVmWipePassphrase(buffer)
    }

    private fun postString(resId: Int, vararg formatArgs: Any) = onPostString(resId, formatArgs)
}
