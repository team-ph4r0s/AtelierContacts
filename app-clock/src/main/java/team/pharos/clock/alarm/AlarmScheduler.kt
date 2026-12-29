package team.pharos.clock.alarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import team.pharos.clock.MainActivity
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.data.PharosClockDatabase
import team.pharos.clock.data.toDomain

private const val ALARM_NOTIFICATION_ID_BASE = 30_000
private const val TIMER_NOTIFICATION_ID_BASE = 200_000
private const val NOTIFICATION_ID_MODULO = 100_000L

private const val RC_ALARM_OFFSET = 0
private const val RC_SHOW_ALARM_OFFSET = 1
internal const val RC_SNOOZE_OFFSET = 2
private const val RC_TIMER_ALERT_OFFSET = 100

private const val SNOOZE_PREFS_NAME = "pharos_clock_snoozes"
private const val KEY_ACTIVE_SNOOZES = "active_snoozes"
private const val SNOOZE_JSON_ALARM_ID = "alarmId"
private const val SNOOZE_JSON_TRIGGER_AT = "triggerAtMillis"
private const val SNOOZE_JSON_LABEL = "label"
private const val SNOOZE_JSON_MINUTES = "snoozeMinutes"
private const val SNOOZE_JSON_VIBRATE = "vibrate"
private const val SNOOZE_JSON_GRADUAL = "gradualVolume"
private const val SNOOZE_JSON_CHALLENGE = "challengeType"
private const val SNOOZE_JSON_RINGTONE = "ringtoneUri"
private const val MAX_PERSISTED_SNOOZES = 64

private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MILLIS_PER_MINUTE = 60_000L
private const val MAX_LABEL_LENGTH = 120
private const val MAX_RINGTONE_URI_LENGTH = 512

private const val CHALLENGE_NONE = "NONE"

data class RescheduleSummary(
    val scheduledCount: Int,
    val cancelledCount: Int,
    val skippedInvalidCount: Int,
    val failedCount: Int
)

internal data class AlarmReschedulePlan(
    val toSchedule: List<Pair<AlarmItem, Long>>,
    val toCancelIds: List<Long>,
    val skippedInvalidCount: Int
)

object AlarmScheduler {
    const val CHANNEL_ID = "pharos_alarms"
    const val TIMER_CHANNEL_ID = "pharos_timers"

    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_ALARM_LABEL = "alarm_label"
    const val EXTRA_IS_SNOOZE = "is_snooze"
    const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
    const val EXTRA_VIBRATE = "vibrate"
    const val EXTRA_GRADUAL_VOLUME = "gradual_volume"
    const val EXTRA_CHALLENGE_TYPE = "challenge_type"
    const val EXTRA_RINGTONE_URI = "ringtone_uri"

    const val EXTRA_TIMER_ID = "timer_id"
    const val EXTRA_TIMER_LABEL = "timer_label"
    const val EXTRA_TIMER_VIBRATE = "timer_vibrate"

    const val ACTION_ALARM_TRIGGER = "team.pharos.clock.action.ALARM_TRIGGER"
    const val ACTION_TIMER_ALERT = "team.pharos.clock.action.TIMER_ALERT"

    fun ensureNotificationChannel(context: Context) {
        val appContext = resolveAppContext(context)
        val manager = runCatching {
            appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        }.getOrNull() ?: return
        val isRu = Locale.getDefault().language.equals("ru", ignoreCase = true)
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channel = NotificationChannel(
            CHANNEL_ID,
            if (isRu) "Будильники" else "Alarms",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = if (isRu) {
                "Уведомления сработавших будильников"
            } else {
                "Alerts for ringing alarms"
            }
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(alarmSound, audioAttributes)
            enableVibration(true)
            setBypassDnd(true)
        }
        runCatching { manager.createNotificationChannel(channel) }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val appContext = resolveAppContext(context)
        val alarmManager = runCatching {
            appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        }.getOrNull() ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun canScheduleExact(context: Context): Boolean = canScheduleExactAlarms(context)

    fun scheduleAlarm(context: Context, alarm: AlarmItem): Long? {
        val appContext = resolveAppContext(context)
        if (!isValidScheduleId(alarm.id)) return null
        if (!alarm.isEnabled) {
            cancelAlarm(appContext, alarm.id)
            return null
        }

        val triggerAtMillis = computeNextTriggerMillis(
            alarm = alarm,
            nowEpochMillis = System.currentTimeMillis(),
            zone = ZoneId.systemDefault()
        )
        if (triggerAtMillis == null) {
            cancelAlarm(appContext, alarm.id)
            return null
        }

        val alarmManager = alarmManagerOrNull(appContext) ?: return null
        return scheduleAlarmAtTrigger(appContext, alarmManager, alarm, triggerAtMillis)
    }

    fun scheduleSnooze(
        context: Context,
        alarmId: Long,
        label: String,
        snoozeMinutes: Int,
        vibrate: Boolean = true,
        gradualVolume: Boolean = false,
        challengeType: String = CHALLENGE_NONE,
        ringtoneUri: String? = null
    ): Long? {
        if (!isValidScheduleId(alarmId)) return null
        val appContext = resolveAppContext(context)
        val alarmManager = alarmManagerOrNull(appContext) ?: return null
        val boundedMinutes = snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
        val triggerAtMillis = System.currentTimeMillis() + boundedMinutes * MILLIS_PER_MINUTE
        val safeRingtone = sanitizeRingtoneUri(ringtoneUri)
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            alarmId = alarmId,
            label = label,
            snoozeMinutes = boundedMinutes,
            vibrate = vibrate,
            gradualVolume = gradualVolume,
            challengeType = challengeType,
            ringtoneUri = safeRingtone,
            isSnooze = true,
            requestCodeSalt = RC_SNOOZE_OFFSET
        )
        val showIntent = buildShowAlarmPendingIntent(appContext, alarmId, label)
        val scheduled = scheduleAlarmClockOrFallback(
            appContext = appContext,
            alarmManager = alarmManager,
            triggerAtMillis = triggerAtMillis,
            showIntent = showIntent,
            operation = pendingIntent
        )
        if (scheduled != null) {
            persistSnooze(
                appContext,
                PersistedSnooze(
                    alarmId = alarmId,
                    triggerAtMillis = scheduled,
                    label = sanitizeLabel(label),
                    snoozeMinutes = boundedMinutes,
                    vibrate = vibrate,
                    gradualVolume = gradualVolume,
                    challengeType = challengeType,
                    ringtoneUri = safeRingtone
                )
            )
        }
        return scheduled
    }

    fun cancelAlarm(context: Context, alarmId: Long) {
        if (!isValidScheduleId(alarmId)) return
        val appContext = resolveAppContext(context)
        val alarmManager = alarmManagerOrNull(appContext)
        cancelAlarmPendingIntent(appContext, alarmManager, alarmId, RC_ALARM_OFFSET)
        cancelAlarmPendingIntent(appContext, alarmManager, alarmId, RC_SNOOZE_OFFSET)
        cancelShowAlarmPendingIntent(appContext, alarmId)
        clearPersistedSnooze(appContext, alarmId)
        runCatching { NotificationManagerCompat.from(appContext).cancel(notificationIdFor(alarmId)) }
    }

    fun scheduleTimerAlert(
        context: Context,
        timerId: Long,
        label: String,
        triggerAtMillis: Long,
        vibrate: Boolean = true
    ): Long? {
        if (!isValidScheduleId(timerId)) return null
        val appContext = resolveAppContext(context)
        if (triggerAtMillis <= 0L) {
            cancelTimerAlert(appContext, timerId)
            return null
        }
        val remainingMillis = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val triggerAtElapsed = safeAddElapsedMillis(SystemClock.elapsedRealtime(), remainingMillis)
        return scheduleTimerAlertAtElapsed(
            context = appContext,
            timerId = timerId,
            label = label,
            triggerAtElapsedMillis = triggerAtElapsed,
            vibrate = vibrate
        )
    }

    fun scheduleTimerAlertAtElapsed(
        context: Context,
        timerId: Long,
        label: String,
        triggerAtElapsedMillis: Long,
        vibrate: Boolean = true
    ): Long? {
        if (!isValidScheduleId(timerId)) return null
        val appContext = resolveAppContext(context)
        if (triggerAtElapsedMillis <= 0L) {
            cancelTimerAlert(appContext, timerId)
            return null
        }

        val alarmManager = alarmManagerOrNull(appContext) ?: return null
        val safeLabel = sanitizeLabel(label)
        val intent = Intent(appContext, TimerAlertReceiver::class.java).apply {
            action = ACTION_TIMER_ALERT
            putExtra(EXTRA_TIMER_ID, timerId)
            putExtra(EXTRA_TIMER_LABEL, safeLabel)
            putExtra(EXTRA_TIMER_VIBRATE, vibrate)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            timerRequestCodeFor(timerId, RC_TIMER_ALERT_OFFSET),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val scheduledAt = triggerAtElapsedMillis.coerceAtLeast(SystemClock.elapsedRealtime())
        if (canScheduleExactAlarms(appContext)) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    scheduledAt,
                    pendingIntent
                )
                return scheduledAt
            } catch (_: SecurityException) {
                // Fall back to inexact alarm if exact alarm permission is revoked.
            } catch (_: IllegalStateException) {
                // Fall back if AlarmManager rejects exact scheduling due to quota or state.
            }
        }

        return try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                scheduledAt,
                pendingIntent
            )
            scheduledAt
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    fun cancelTimerAlert(context: Context, timerId: Long) {
        if (!isValidScheduleId(timerId)) return
        val appContext = resolveAppContext(context)
        val alarmManager = alarmManagerOrNull(appContext)
        val intent = Intent(appContext, TimerAlertReceiver::class.java).apply {
            action = ACTION_TIMER_ALERT
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            timerRequestCodeFor(timerId, RC_TIMER_ALERT_OFFSET),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            runCatching { alarmManager?.cancel(pendingIntent) }
            runCatching { pendingIntent.cancel() }
        }
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(timerNotificationIdFor(timerId))
        }
    }

    suspend fun rescheduleAllEnabled(context: Context) {
        rescheduleForTimeOrBootChange(context)
    }

    suspend fun rescheduleForTimeOrBootChange(
        context: Context,
        zone: ZoneId = ZoneId.systemDefault(),
        nowEpochMillis: Long = System.currentTimeMillis()
    ): RescheduleSummary {
        val appContext = resolveAppContext(context)
        val dao = PharosClockDatabase.getInstance(appContext).clockDao()
        val entities = dao.getAlarms()
        val items = ArrayList<AlarmItem>(entities.size)
        var failedCount = 0
        for (entity in entities) {
            try {
                items.add(entity.toDomain())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failedCount++
            }
        }

        val plan = planEnabledAlarmReschedule(items, nowEpochMillis, zone)
        var cancelledCount = 0
        for (cancelId in plan.toCancelIds) {
            try {
                cancelAlarm(appContext, cancelId)
                cancelledCount++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failedCount++
            }
        }

        val alarmManager = alarmManagerOrNull(appContext)
        val enabledIds = HashSet<Long>(plan.toSchedule.size)
        var scheduledCount = 0
        for ((item, triggerAtMillis) in plan.toSchedule) {
            enabledIds.add(item.id)
            if (alarmManager == null) {
                failedCount++
                continue
            }
            try {
                val scheduled = scheduleAlarmAtTrigger(appContext, alarmManager, item, triggerAtMillis)
                if (scheduled != null) {
                    scheduledCount++
                } else {
                    failedCount++
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failedCount++
            }
        }

        runCatching { reschedulePersistedSnoozes(appContext, enabledIds, nowEpochMillis) }
        return RescheduleSummary(
            scheduledCount = scheduledCount,
            cancelledCount = cancelledCount,
            skippedInvalidCount = plan.skippedInvalidCount,
            failedCount = failedCount
        )
    }

    suspend fun rescheduleAllActiveTimers(context: Context) {
        val appContext = resolveAppContext(context)
        val dao = PharosClockDatabase.getInstance(appContext).clockDao()
        val nowEpoch = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        for (entity in dao.getActiveTimers()) {
            val timerId = entity.timerId.toLongOrNull() ?: continue
            if (!isValidScheduleId(timerId)) continue
            try {
                if (entity.isRunning && entity.targetEndEpochMillis > 0L) {
                    val remainingMillis = (entity.targetEndEpochMillis - nowEpoch).coerceAtLeast(0L)
                    scheduleTimerAlertAtElapsed(
                        context = appContext,
                        timerId = timerId,
                        label = entity.label,
                        triggerAtElapsedMillis = safeAddElapsedMillis(nowElapsed, remainingMillis)
                    )
                } else {
                    cancelTimerAlert(appContext, timerId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep rescheduling remaining active timers even if one entry fails.
            }
        }
    }

    internal fun planEnabledAlarmReschedule(
        alarms: List<AlarmItem>,
        nowEpochMillis: Long,
        zone: ZoneId
    ): AlarmReschedulePlan {
        val toSchedule = mutableListOf<Pair<AlarmItem, Long>>()
        val toCancelIds = mutableListOf<Long>()
        var skippedInvalid = 0
        for (alarm in alarms) {
            if (!isValidScheduleId(alarm.id)) {
                skippedInvalid++
                continue
            }
            if (!alarm.isEnabled) {
                toCancelIds.add(alarm.id)
                continue
            }
            val triggerAt = computeNextTriggerMillis(alarm, nowEpochMillis, zone)
            if (triggerAt != null) {
                toSchedule.add(alarm to triggerAt)
            } else {
                toCancelIds.add(alarm.id)
            }
        }
        return AlarmReschedulePlan(
            toSchedule = toSchedule,
            toCancelIds = toCancelIds,
            skippedInvalidCount = skippedInvalid
        )
    }

    internal fun clearPersistedSnooze(context: Context, alarmId: Long) {
        if (!isValidScheduleId(alarmId)) return
        val appContext = resolveAppContext(context)
        runCatching {
            val prefs = appContext.getSharedPreferences(SNOOZE_PREFS_NAME, Context.MODE_PRIVATE)
            val remaining = readPersistedSnoozes(prefs).filterNot { it.alarmId == alarmId }
            writePersistedSnoozes(prefs, remaining)
        }
    }

    private fun scheduleAlarmAtTrigger(
        appContext: Context,
        alarmManager: AlarmManager,
        alarm: AlarmItem,
        triggerAtMillis: Long
    ): Long? {
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            alarmId = alarm.id,
            label = alarm.label,
            snoozeMinutes = alarm.snoozeMinutes,
            vibrate = alarm.vibrate,
            gradualVolume = alarm.gradualVolumeSeconds > 0,
            challengeType = challengeTypeFor(alarm.dismissMode),
            ringtoneUri = sanitizeRingtoneUri(alarm.ringtoneUri),
            isSnooze = false,
            requestCodeSalt = RC_ALARM_OFFSET
        )
        val showIntent = buildShowAlarmPendingIntent(appContext, alarm.id, alarm.label)
        return scheduleAlarmClockOrFallback(
            appContext = appContext,
            alarmManager = alarmManager,
            triggerAtMillis = triggerAtMillis,
            showIntent = showIntent,
            operation = pendingIntent
        )
    }

    private fun reschedulePersistedSnoozes(
        appContext: Context,
        enabledAlarmIds: Set<Long>,
        nowEpochMillis: Long
    ) {
        val prefs = appContext.getSharedPreferences(SNOOZE_PREFS_NAME, Context.MODE_PRIVATE)
        val alarmManager = alarmManagerOrNull(appContext) ?: return
        val valid = mutableListOf<PersistedSnooze>()
        for (snooze in readPersistedSnoozes(prefs)) {
            if (!isValidScheduleId(snooze.alarmId) ||
                snooze.alarmId !in enabledAlarmIds ||
                snooze.triggerAtMillis <= nowEpochMillis
            ) {
                continue
            }
            val pendingIntent = buildAlarmPendingIntent(
                context = appContext,
                alarmId = snooze.alarmId,
                label = snooze.label,
                snoozeMinutes = snooze.snoozeMinutes,
                vibrate = snooze.vibrate,
                gradualVolume = snooze.gradualVolume,
                challengeType = snooze.challengeType,
                ringtoneUri = snooze.ringtoneUri,
                isSnooze = true,
                requestCodeSalt = RC_SNOOZE_OFFSET
            )
            val showIntent = buildShowAlarmPendingIntent(appContext, snooze.alarmId, snooze.label)
            val scheduled = scheduleAlarmClockOrFallback(
                appContext = appContext,
                alarmManager = alarmManager,
                triggerAtMillis = snooze.triggerAtMillis,
                showIntent = showIntent,
                operation = pendingIntent
            )
            if (scheduled != null) {
                valid.add(snooze.copy(triggerAtMillis = scheduled))
            }
        }
        writePersistedSnoozes(prefs, valid)
    }

    private fun persistSnooze(appContext: Context, entry: PersistedSnooze) {
        runCatching {
            val prefs = appContext.getSharedPreferences(SNOOZE_PREFS_NAME, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val updated = (readPersistedSnoozes(prefs)
                .filter { it.alarmId != entry.alarmId && it.triggerAtMillis > now } + entry)
                .takeLast(MAX_PERSISTED_SNOOZES)
            writePersistedSnoozes(prefs, updated)
        }
    }

    private fun readPersistedSnoozes(prefs: android.content.SharedPreferences): List<PersistedSnooze> {
        val raw = prefs.getString(KEY_ACTIVE_SNOOZES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val alarmId = obj.optLong(SNOOZE_JSON_ALARM_ID, -1L)
                    val triggerAt = obj.optLong(SNOOZE_JSON_TRIGGER_AT, -1L)
                    if (!isValidScheduleId(alarmId) || triggerAt <= 0L) continue
                    val ringtone = sanitizeRingtoneUri(obj.optString(SNOOZE_JSON_RINGTONE, ""))
                    add(
                        PersistedSnooze(
                            alarmId = alarmId,
                            triggerAtMillis = triggerAt,
                            label = sanitizeLabel(obj.optString(SNOOZE_JSON_LABEL, "")),
                            snoozeMinutes = obj.optInt(SNOOZE_JSON_MINUTES, 10)
                                .coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES),
                            vibrate = obj.optBoolean(SNOOZE_JSON_VIBRATE, true),
                            gradualVolume = obj.optBoolean(SNOOZE_JSON_GRADUAL, false),
                            challengeType = obj.optString(SNOOZE_JSON_CHALLENGE, CHALLENGE_NONE)
                                .ifBlank { CHALLENGE_NONE },
                            ringtoneUri = ringtone
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writePersistedSnoozes(
        prefs: android.content.SharedPreferences,
        entries: List<PersistedSnooze>
    ) {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
                .put(SNOOZE_JSON_ALARM_ID, entry.alarmId)
                .put(SNOOZE_JSON_TRIGGER_AT, entry.triggerAtMillis)
                .put(SNOOZE_JSON_LABEL, entry.label)
                .put(SNOOZE_JSON_MINUTES, entry.snoozeMinutes)
                .put(SNOOZE_JSON_VIBRATE, entry.vibrate)
                .put(SNOOZE_JSON_GRADUAL, entry.gradualVolume)
                .put(SNOOZE_JSON_CHALLENGE, entry.challengeType)
            if (!entry.ringtoneUri.isNullOrBlank()) {
                obj.put(SNOOZE_JSON_RINGTONE, entry.ringtoneUri)
            }
            array.put(obj)
        }
        prefs.edit { putString(KEY_ACTIVE_SNOOZES, array.toString()) }
    }

    internal fun isValidScheduleId(id: Long): Boolean = id > 0L

    internal fun sanitizeRingtoneUri(raw: String?): String? {
        val trimmed = raw?.trim()?.take(MAX_RINGTONE_URI_LENGTH) ?: return null
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() }) return null
        return trimmed
    }

    internal fun safeAddElapsedMillis(nowElapsedMillis: Long, remainingMillis: Long): Long {
        val safeBase = nowElapsedMillis.coerceAtLeast(0L)
        val safeDelta = remainingMillis.coerceAtLeast(0L)
        return if (Long.MAX_VALUE - safeBase < safeDelta) Long.MAX_VALUE else safeBase + safeDelta
    }

    internal fun challengeTypeFor(mode: DismissMode): String = mode.name

    internal fun snoozeRequestCodeFor(alarmId: Long): Int =
        requestCodeFor(alarmId, RC_SNOOZE_OFFSET)

    internal fun notificationIdFor(alarmId: Long): Int {
        val folded = (alarmId and Long.MAX_VALUE) % NOTIFICATION_ID_MODULO
        return ALARM_NOTIFICATION_ID_BASE + folded.toInt()
    }

    internal fun timerNotificationIdFor(timerId: Long): Int {
        val folded = (timerId and Long.MAX_VALUE) % NOTIFICATION_ID_MODULO
        return TIMER_NOTIFICATION_ID_BASE + folded.toInt()
    }

    internal fun requestCodeFor(alarmId: Long, salt: Int = 0): Int {
        val hash = (alarmId xor (alarmId ushr 32)).toInt()
        return hash * 31 + salt
    }

    internal fun timerRequestCodeFor(timerId: Long, salt: Int = RC_TIMER_ALERT_OFFSET): Int {
        val hash = (timerId xor (timerId ushr 32)).toInt()
        return hash * 31 + salt
    }

    internal fun sanitizeLabel(raw: String?): String =
        raw?.trim().orEmpty().take(MAX_LABEL_LENGTH)

    private fun resolveAppContext(context: Context): Context =
        context.applicationContext ?: context

    private fun alarmManagerOrNull(appContext: Context): AlarmManager? =
        runCatching { appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager }.getOrNull()

    private fun scheduleAlarmClockOrFallback(
        appContext: Context,
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        showIntent: PendingIntent,
        operation: PendingIntent
    ): Long? {
        if (canScheduleExactAlarms(appContext)) {
            try {
                val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent)
                alarmManager.setAlarmClock(alarmClockInfo, operation)
                return triggerAtMillis
            } catch (_: SecurityException) {
                // Fall back to inexact alarm if exact alarm permission is revoked.
            } catch (_: IllegalStateException) {
                // Fall back if AlarmManager rejects exact scheduling due to quota or state.
            }
        }

        return try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                operation
            )
            triggerAtMillis
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    private fun cancelAlarmPendingIntent(
        appContext: Context,
        alarmManager: AlarmManager?,
        alarmId: Long,
        requestCodeSalt: Int
    ) {
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_TRIGGER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCodeFor(alarmId, requestCodeSalt),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            runCatching { alarmManager?.cancel(pendingIntent) }
            runCatching { pendingIntent.cancel() }
        }
    }

    private fun cancelShowAlarmPendingIntent(appContext: Context, alarmId: Long) {
        val intent = Intent(appContext, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            requestCodeFor(alarmId, RC_SHOW_ALARM_OFFSET),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            runCatching { pendingIntent.cancel() }
        }
    }

    private fun buildAlarmPendingIntent(
        context: Context,
        alarmId: Long,
        label: String,
        snoozeMinutes: Int,
        vibrate: Boolean,
        gradualVolume: Boolean,
        challengeType: String,
        ringtoneUri: String?,
        isSnooze: Boolean,
        requestCodeSalt: Int
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_TRIGGER
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_ALARM_LABEL, sanitizeLabel(label))
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES))
            putExtra(EXTRA_VIBRATE, vibrate)
            putExtra(EXTRA_GRADUAL_VOLUME, gradualVolume)
            putExtra(EXTRA_CHALLENGE_TYPE, challengeType)
            putExtra(EXTRA_IS_SNOOZE, isSnooze)
            if (!ringtoneUri.isNullOrBlank()) {
                putExtra(EXTRA_RINGTONE_URI, ringtoneUri)
            }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(alarmId, requestCodeSalt),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildShowAlarmPendingIntent(
        context: Context,
        alarmId: Long,
        label: String
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_ALARM_LABEL, sanitizeLabel(label))
        }
        return PendingIntent.getActivity(
            context,
            requestCodeFor(alarmId, RC_SHOW_ALARM_OFFSET),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private data class PersistedSnooze(
        val alarmId: Long,
        val triggerAtMillis: Long,
        val label: String,
        val snoozeMinutes: Int,
        val vibrate: Boolean,
        val gradualVolume: Boolean,
        val challengeType: String,
        val ringtoneUri: String?
    )
}
