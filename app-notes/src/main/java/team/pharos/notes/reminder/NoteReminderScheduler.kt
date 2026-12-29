package team.pharos.notes.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.common.runCatchingCancellable
import team.pharos.notes.data.NotesRepository

enum class NoteReminderPreset {
    IN_1_HOUR,
    THIS_EVENING_19,
    TOMORROW_MORNING_9,
}

object NoteReminderScheduler {
    const val CHANNEL_ID: String = "pharos_notes_reminders"

    const val ACTION_SHOW_REMINDER: String = "team.pharos.notes.action.SHOW_REMINDER"
    const val ACTION_SNOOZE_15M: String = "team.pharos.notes.action.SNOOZE_15M"
    const val ACTION_DISMISS: String = "team.pharos.notes.action.DISMISS"

    const val EXTRA_NOTE_ID: String = "extra_note_id"
    const val EXTRA_NOTE_TITLE: String = "extra_note_title"
    const val EXTRA_IS_LOCKED: String = "extra_is_locked"

    const val SNOOZE_15M_MILLIS: Long = 15L * 60_000L

    private const val ONE_HOUR_MILLIS: Long = 60L * 60_000L
    private const val EVENING_HOUR: Int = 19
    private const val MORNING_HOUR: Int = 9
    private const val ANDROID_S_API_LEVEL: Int = 31

    private const val NOTIFICATION_ID_BASE: Int = 30_000
    private const val NOTIFICATION_ID_MODULO: Long = 100_000L

    internal const val MAX_NOTIFICATION_TITLE_LENGTH: Int = 160
    internal const val RC_ALARM_OFFSET: Int = 0
    internal const val RC_OPEN_OFFSET: Int = 1
    internal const val RC_SNOOZE_15M_OFFSET: Int = 2
    internal const val RC_DISMISS_OFFSET: Int = 3

    internal fun computeSnoozeTriggerMillis(
        nowMillis: Long,
        snoozeMillis: Long = SNOOZE_15M_MILLIS,
    ): Long {
        val safeSnooze = if (snoozeMillis > 0L) snoozeMillis else SNOOZE_15M_MILLIS
        return if (nowMillis > Long.MAX_VALUE - safeSnooze) {
            Long.MAX_VALUE
        } else {
            nowMillis + safeSnooze
        }
    }

    internal fun resolveNotificationTitle(
        rawTitle: String,
        isLocked: Boolean,
        isRussian: Boolean,
    ): String {
        if (isLocked) {
            return if (isRussian) {
                "Напоминание о защищённой заметке"
            } else {
                "Reminder for locked note"
            }
        }
        val cleaned = rawTitle
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
            .take(MAX_NOTIFICATION_TITLE_LENGTH)
            .trimEnd()
        if (cleaned.isEmpty()) {
            return if (isRussian) "Напоминание о заметке" else "Note reminder"
        }
        return cleaned
    }

    internal fun shouldScheduleExact(
        sdkInt: Int,
        canScheduleExactAlarms: Boolean,
    ): Boolean = if (sdkInt < ANDROID_S_API_LEVEL) {
        true
    } else {
        canScheduleExactAlarms
    }

    internal fun computePresetTriggerMillis(
        preset: NoteReminderPreset,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        return when (preset) {
            NoteReminderPreset.IN_1_HOUR -> {
                if (nowMillis > Long.MAX_VALUE - ONE_HOUR_MILLIS) {
                    Long.MAX_VALUE
                } else {
                    nowMillis + ONE_HOUR_MILLIS
                }
            }
            NoteReminderPreset.THIS_EVENING_19 -> {
                val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
                val todayEvening = nowZoned.toLocalDate()
                    .atTime(EVENING_HOUR, 0)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
                if (todayEvening > nowMillis) {
                    todayEvening
                } else {
                    nowZoned.toLocalDate()
                        .plusDays(1L)
                        .atTime(EVENING_HOUR, 0)
                        .atZone(zoneId)
                        .toInstant()
                        .toEpochMilli()
                }
            }
            NoteReminderPreset.TOMORROW_MORNING_9 -> {
                val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
                nowZoned.toLocalDate()
                    .plusDays(1L)
                    .atTime(MORNING_HOUR, 0)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
            }
        }
    }

    internal fun buildNoteOpenUri(noteId: Long): String =
        "pharos://notes/open?id=$noteId"

    internal fun notificationIdFor(noteId: Long): Int {
        val folded = (noteId and Long.MAX_VALUE) % NOTIFICATION_ID_MODULO
        return NOTIFICATION_ID_BASE + folded.toInt()
    }

    internal fun requestCodeFor(noteId: Long, salt: Int): Int {
        val hash = (noteId xor (noteId ushr 32)).toInt()
        return hash * 31 + salt
    }

    fun ensureNotificationChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val isRu = Locale.getDefault().language == "ru"
        val channel = NotificationChannel(
            CHANNEL_ID,
            if (isRu) "Напоминания о заметках" else "Note reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = if (isRu) {
                "Запланированные напоминания для заметок"
            } else {
                "Scheduled reminders for notes"
            }
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun scheduleReminder(
        context: Context,
        noteId: Long,
        title: String,
        triggerAtMillis: Long,
        isLocked: Boolean,
    ): Boolean {
        if (noteId <= 0L) return false
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        if (triggerAtMillis <= now) {
            cancelAlarmOnly(appContext, noteId)
            return false
        }
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false

        val safeExtraTitle = if (isLocked) "" else title.take(MAX_NOTIFICATION_TITLE_LENGTH)
        val alarmIntent = Intent(appContext, NoteReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
            putExtra(EXTRA_NOTE_ID, noteId)
            putExtra(EXTRA_NOTE_TITLE, safeExtraTitle)
            putExtra(EXTRA_IS_LOCKED, isLocked)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCodeFor(noteId, RC_ALARM_OFFSET),
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val canScheduleExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        if (shouldScheduleExact(Build.VERSION.SDK_INT, canScheduleExact)) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
                return true
            } catch (_: SecurityException) {
                // Fall back to inexact alarm if exact alarm access is revoked.
            }
        }
        return try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancelReminder(context: Context, noteId: Long) {
        if (noteId <= 0L) return
        val appContext = context.applicationContext
        cancelAlarmOnly(appContext, noteId)
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(notificationIdFor(noteId))
        }
    }

    suspend fun rescheduleAllFutureReminders(context: Context) {
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val now = System.currentTimeMillis()
            val repository = NotesRepository(appContext)
            val notes = runCatchingCancellable {
                repository.getNotesWithFutureReminders(now)
            }.getOrDefault(emptyList())
            for (note in notes) {
                if (note.isTrashed) continue
                val triggerAtMillis = note.reminderAtMillis ?: continue
                if (triggerAtMillis <= now) continue
                scheduleReminder(
                    context = appContext,
                    noteId = note.id,
                    title = note.title,
                    triggerAtMillis = triggerAtMillis,
                    isLocked = note.isLocked || note.hasEncryptedPayload,
                )
            }
        }
    }

    private fun cancelAlarmOnly(appContext: Context, noteId: Long) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val intent = Intent(appContext, NoteReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCodeFor(noteId, RC_ALARM_OFFSET),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pendingIntent != null) {
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }
}
