package team.pharos.clock.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import java.time.ZoneId
import java.util.Locale
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.data.PharosClockDatabase
import team.pharos.clock.data.toDomain

private const val NOTIFICATION_ID_BASE = 30_000
private const val NOTIFICATION_ID_MODULO = 100_000L
private const val RC_ALARM_OFFSET = 0

object AlarmScheduler {
    const val CHANNEL_ID = "pharos_alarms"
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_ALARM_LABEL = "alarm_label"
    const val ACTION_ALARM_TRIGGER = "team.pharos.clock.action.ALARM_TRIGGER"

    fun ensureNotificationChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val isRu = Locale.getDefault().language == "ru"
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
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canScheduleExact(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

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
        val pendingIntent = buildAlarmPendingIntent(appContext, alarm)

        if (canScheduleExact(appContext)) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                return triggerAtMillis
            } catch (_: SecurityException) {
                // Fall back to inexact alarm if exact alarm permission is revoked.
            }
        }

        return try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
            triggerAtMillis
        } catch (_: SecurityException) {
            null
        }
    }

    fun cancelAlarm(context: Context, alarmId: Long) {
        if (alarmId <= 0L) return
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_TRIGGER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCodeFor(alarmId, RC_ALARM_OFFSET),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        NotificationManagerCompat.from(appContext).cancel(notificationIdFor(alarmId))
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

    private fun buildAlarmPendingIntent(context: Context, alarm: AlarmItem): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_TRIGGER
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_ALARM_LABEL, alarm.label)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(alarm.id, RC_ALARM_OFFSET),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    internal fun notificationIdFor(alarmId: Long): Int {
        val folded = (alarmId and Long.MAX_VALUE) % NOTIFICATION_ID_MODULO
        return NOTIFICATION_ID_BASE + folded.toInt()
    }

    internal fun requestCodeFor(alarmId: Long, salt: Int = 0): Int {
        val hash = (alarmId xor (alarmId ushr 32)).toInt()
        return hash * 31 + salt
    }
}
