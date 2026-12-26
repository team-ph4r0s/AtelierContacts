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
import androidx.core.app.NotificationManagerCompat
import java.time.ZoneId
import java.util.Locale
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
private const val RC_SNOOZE_OFFSET = 2
private const val RC_TIMER_ALERT_OFFSET = 100

private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MILLIS_PER_MINUTE = 60_000L
private const val MAX_LABEL_LENGTH = 120

private const val CHALLENGE_NONE = "NONE"
private const val CHALLENGE_MATH = "MATH"
private const val CHALLENGE_SHAKE = "SHAKE"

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
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val isRu = Locale.getDefault().language == "ru"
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
        manager.createNotificationChannel(channel)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun canScheduleExact(context: Context): Boolean = canScheduleExactAlarms(context)

    fun scheduleAlarm(context: Context, alarm: AlarmItem): Long? {
        val appContext = context.applicationContext
        if (!alarm.isEnabled || alarm.id <= 0L) {
            if (alarm.id > 0L) {
                cancelAlarm(appContext, alarm.id)
            }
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

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return null
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            alarmId = alarm.id,
            label = alarm.label,
            snoozeMinutes = alarm.snoozeMinutes,
            vibrate = alarm.vibrate,
            gradualVolume = alarm.gradualVolumeSeconds > 0,
            challengeType = challengeTypeFor(alarm.dismissMode),
            ringtoneUri = null,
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
        if (alarmId <= 0L) return null
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return null
        val boundedMinutes = snoozeMinutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
        val triggerAtMillis = System.currentTimeMillis() + boundedMinutes * MILLIS_PER_MINUTE
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            alarmId = alarmId,
            label = label,
            snoozeMinutes = boundedMinutes,
            vibrate = vibrate,
            gradualVolume = gradualVolume,
            challengeType = challengeType,
            ringtoneUri = ringtoneUri,
            isSnooze = true,
            requestCodeSalt = RC_SNOOZE_OFFSET
        )
        val showIntent = buildShowAlarmPendingIntent(appContext, alarmId, label)
        return scheduleAlarmClockOrFallback(
            appContext = appContext,
            alarmManager = alarmManager,
            triggerAtMillis = triggerAtMillis,
            showIntent = showIntent,
            operation = pendingIntent
        )
    }

    fun cancelAlarm(context: Context, alarmId: Long) {
        if (alarmId <= 0L) return
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        cancelAlarmPendingIntent(appContext, alarmManager, alarmId, RC_ALARM_OFFSET)
        cancelAlarmPendingIntent(appContext, alarmManager, alarmId, RC_SNOOZE_OFFSET)
        NotificationManagerCompat.from(appContext).cancel(notificationIdFor(alarmId))
    }

    fun scheduleTimerAlert(
        context: Context,
        timerId: Long,
        label: String,
        triggerAtMillis: Long,
        vibrate: Boolean = true
    ): Long? {
        if (timerId <= 0L) return null
        val appContext = context.applicationContext
        if (triggerAtMillis <= 0L) {
            cancelTimerAlert(appContext, timerId)
            return null
        }

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return null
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

        val scheduledAt = triggerAtMillis.coerceAtLeast(System.currentTimeMillis())
        if (canScheduleExactAlarms(appContext)) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    scheduledAt,
                    pendingIntent
                )
                return scheduledAt
            } catch (_: SecurityException) {
                // Fall back to inexact alarm if exact alarm permission is revoked.
            }
        }

        return try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                scheduledAt,
                pendingIntent
            )
            scheduledAt
        } catch (_: SecurityException) {
            null
        }
    }

    fun cancelTimerAlert(context: Context, timerId: Long) {
        if (timerId <= 0L) return
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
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
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        NotificationManagerCompat.from(appContext).cancel(timerNotificationIdFor(timerId))
    }

    suspend fun rescheduleAllEnabled(context: Context) {
        val appContext = context.applicationContext
        val dao = PharosClockDatabase.getInstance(appContext).clockDao()
        val alarms = dao.getAlarms()
        for (entity in alarms) {
            val item = entity.toDomain()
            if (item.isEnabled) {
                scheduleAlarm(appContext, item)
            } else {
                cancelAlarm(appContext, item.id)
            }
        }
    }

    internal fun challengeTypeFor(mode: DismissMode): String = when (mode) {
        DismissMode.NONE -> CHALLENGE_NONE
        DismissMode.MATH_EASY,
        DismissMode.MATH_MEDIUM,
        DismissMode.MATH_HARD -> CHALLENGE_MATH
        DismissMode.SHAKE -> CHALLENGE_SHAKE
    }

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
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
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
}
