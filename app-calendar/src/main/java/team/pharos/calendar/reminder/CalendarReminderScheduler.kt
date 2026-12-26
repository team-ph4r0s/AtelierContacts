package team.pharos.calendar.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.calendar.MainActivity
import team.pharos.calendar.data.PharosCalendarDatabase

private const val MILLIS_PER_MINUTE = 60_000L
private const val SNOOZE_15M_MILLIS = 15L * MILLIS_PER_MINUTE
private const val SNOOZE_1H_MILLIS = 60L * MILLIS_PER_MINUTE
private const val NOTIFICATION_ID_BASE = 20_000
private const val NOTIFICATION_ID_MODULO = 100_000L
private const val TOMORROW_SNOOZE_HOUR = 9

private const val RC_ALARM_OFFSET = 0
private const val RC_CONTENT_OFFSET = 1
private const val RC_SNOOZE_15M_OFFSET = 2
private const val RC_SNOOZE_1H_OFFSET = 3
private const val RC_DISMISS_OFFSET = 4

private val TIME_FORMAT_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

object CalendarReminderScheduler {
    const val CHANNEL_ID = "pharos_calendar_reminders"

    const val ACTION_SHOW_REMINDER = "team.pharos.calendar.action.SHOW_REMINDER"
    const val ACTION_SNOOZE_15M = "team.pharos.calendar.action.SNOOZE_15M"
    const val ACTION_SNOOZE_1H = "team.pharos.calendar.action.SNOOZE_1H"
    const val ACTION_SNOOZE_TOMORROW = "team.pharos.calendar.action.SNOOZE_TOMORROW"
    const val ACTION_DISMISS = "team.pharos.calendar.action.DISMISS"

    const val EXTRA_EVENT_ID = "extra_event_id"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_LOCATION = "extra_location"
    const val EXTRA_START_MILLIS = "extra_start_millis"

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensureNotificationChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val isRu = Locale.getDefault().language == "ru"
        val channel = NotificationChannel(
            CHANNEL_ID,
            if (isRu) "Напоминания календаря" else "Calendar reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = if (isRu) {
                "Уведомления о предстоящих событиях и задачах"
            } else {
                "Alerts for upcoming events and tasks"
            }
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun scheduleReminder(
        context: Context,
        eventId: Long,
        title: String,
        location: String,
        startEpochMillis: Long,
        reminderMinutes: Int
    ) {
        if (eventId <= 0L || reminderMinutes < 0) return
        val triggerAtMillis = startEpochMillis - reminderMinutes * MILLIS_PER_MINUTE
        if (triggerAtMillis <= System.currentTimeMillis()) {
            cancelReminder(context, eventId)
            return
        }
        val appContext = context.applicationContext
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis
        )
        scheduleAlarm(appContext, triggerAtMillis, pendingIntent)
    }

    fun cancelReminder(context: Context, eventId: Long) {
        if (eventId <= 0L) return
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val intent = Intent(appContext, CalendarReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCodeFor(eventId, RC_ALARM_OFFSET),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        NotificationManagerCompat.from(appContext).cancel(notificationIdFor(eventId))
    }

    fun scheduleSnooze(
        context: Context,
        eventId: Long,
        title: String,
        location: String,
        triggerAtMillis: Long
    ) {
        scheduleSnoozeInternal(
            context = context,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = triggerAtMillis,
            triggerAtMillis = triggerAtMillis
        )
    }

    internal fun scheduleSnoozeInternal(
        context: Context,
        eventId: Long,
        title: String,
        location: String,
        startEpochMillis: Long,
        triggerAtMillis: Long
    ) {
        if (eventId <= 0L || triggerAtMillis <= System.currentTimeMillis()) return
        val appContext = context.applicationContext
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis
        )
        scheduleAlarm(appContext, triggerAtMillis, pendingIntent)
    }

    fun rescheduleAllUpcoming(context: Context) {
        val appContext = context.applicationContext
        backgroundScope.launch {
            rescheduleAllUpcomingNow(appContext)
        }
    }

    internal suspend fun rescheduleAllUpcomingNow(context: Context) {
        val appContext = context.applicationContext
        val dao = PharosCalendarDatabase.getInstance(appContext).calendarDao()
        val now = System.currentTimeMillis()
        val events = dao.getEventsWithReminders()
        for (entity in events) {
            val reminderMinutes = entity.reminderMinutes ?: continue
            if (entity.isCompleted) continue
            val trigger = entity.startEpochMillis - reminderMinutes * MILLIS_PER_MINUTE
            if (trigger > now) {
                scheduleReminder(
                    context = appContext,
                    eventId = entity.id,
                    title = entity.title,
                    location = entity.location,
                    startEpochMillis = entity.startEpochMillis,
                    reminderMinutes = reminderMinutes
                )
            }
        }
    }

    private fun scheduleAlarm(
        context: Context,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return
        val canScheduleExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
        if (canScheduleExact) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                return
            } catch (_: SecurityException) {
                // Fall back to inexact alarm if exact alarm access is revoked.
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent
        )
    }

    private fun buildAlarmPendingIntent(
        context: Context,
        eventId: Long,
        title: String,
        location: String,
        startEpochMillis: Long
    ): PendingIntent {
        val intent = Intent(context, CalendarReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
            putExtra(EXTRA_EVENT_ID, eventId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_LOCATION, location)
            putExtra(EXTRA_START_MILLIS, startEpochMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(eventId, RC_ALARM_OFFSET),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    internal fun notificationIdFor(eventId: Long): Int {
        val folded = (eventId and Long.MAX_VALUE) % NOTIFICATION_ID_MODULO
        return NOTIFICATION_ID_BASE + folded.toInt()
    }

    internal fun requestCodeFor(eventId: Long, salt: Int): Int {
        val hash = (eventId xor (eventId ushr 32)).toInt()
        return hash * 31 + salt
    }
}

class CalendarReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val eventId = intent.getLongExtra(CalendarReminderScheduler.EXTRA_EVENT_ID, -1L)
        if (eventId <= 0L) return

        val title = intent.getStringExtra(CalendarReminderScheduler.EXTRA_TITLE).orEmpty()
        val location = intent.getStringExtra(CalendarReminderScheduler.EXTRA_LOCATION).orEmpty()
        val startEpochMillis = intent.getLongExtra(CalendarReminderScheduler.EXTRA_START_MILLIS, 0L)
        val notificationId = CalendarReminderScheduler.notificationIdFor(eventId)
        val notifier = NotificationManagerCompat.from(context)

        when (action) {
            CalendarReminderScheduler.ACTION_SHOW_REMINDER -> {
                showReminderNotification(context, eventId, title, location, startEpochMillis)
            }
            CalendarReminderScheduler.ACTION_SNOOZE_15M -> {
                notifier.cancel(notificationId)
                CalendarReminderScheduler.scheduleSnoozeInternal(
                    context = context,
                    eventId = eventId,
                    title = title,
                    location = location,
                    startEpochMillis = startEpochMillis,
                    triggerAtMillis = System.currentTimeMillis() + SNOOZE_15M_MILLIS
                )
            }
            CalendarReminderScheduler.ACTION_SNOOZE_1H -> {
                notifier.cancel(notificationId)
                CalendarReminderScheduler.scheduleSnoozeInternal(
                    context = context,
                    eventId = eventId,
                    title = title,
                    location = location,
                    startEpochMillis = startEpochMillis,
                    triggerAtMillis = System.currentTimeMillis() + SNOOZE_1H_MILLIS
                )
            }
            CalendarReminderScheduler.ACTION_SNOOZE_TOMORROW -> {
                notifier.cancel(notificationId)
                val tomorrowMorningMillis = LocalDate.now(ZoneId.systemDefault())
                    .plusDays(1L)
                    .atTime(LocalTime.of(TOMORROW_SNOOZE_HOUR, 0))
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                CalendarReminderScheduler.scheduleSnoozeInternal(
                    context = context,
                    eventId = eventId,
                    title = title,
                    location = location,
                    startEpochMillis = startEpochMillis,
                    triggerAtMillis = tomorrowMorningMillis
                )
            }
            CalendarReminderScheduler.ACTION_DISMISS -> {
                notifier.cancel(notificationId)
            }
        }
    }

    private fun showReminderNotification(
        context: Context,
        eventId: Long,
        rawTitle: String,
        location: String,
        startEpochMillis: Long
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        CalendarReminderScheduler.ensureNotificationChannel(context)
        val isRu = Locale.getDefault().language == "ru"
        val title = rawTitle.trim().ifEmpty {
            if (isRu) "Событие" else "Event"
        }
        val contentText = buildContentText(startEpochMillis, location, isRu)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(CalendarReminderScheduler.EXTRA_EVENT_ID, eventId)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            CalendarReminderScheduler.requestCodeFor(eventId, RC_CONTENT_OFFSET),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snooze15Intent = buildActionIntent(
            context = context,
            action = CalendarReminderScheduler.ACTION_SNOOZE_15M,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis,
            offset = RC_SNOOZE_15M_OFFSET
        )
        val snooze1hIntent = buildActionIntent(
            context = context,
            action = CalendarReminderScheduler.ACTION_SNOOZE_1H,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis,
            offset = RC_SNOOZE_1H_OFFSET
        )
        val dismissIntent = buildActionIntent(
            context = context,
            action = CalendarReminderScheduler.ACTION_DISMISS,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis,
            offset = RC_DISMISS_OFFSET
        )

        val notification = NotificationCompat.Builder(context, CalendarReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(contentPendingIntent)
            .addAction(0, if (isRu) "+15 мин" else "+15 min", snooze15Intent)
            .addAction(0, if (isRu) "+1 ч" else "+1 hr", snooze1hIntent)
            .addAction(0, if (isRu) "Скрыть" else "Dismiss", dismissIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                CalendarReminderScheduler.notificationIdFor(eventId),
                notification
            )
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }

    private fun buildContentText(
        startEpochMillis: Long,
        location: String,
        isRu: Boolean
    ): String {
        val parts = mutableListOf<String>()
        if (startEpochMillis > 0L) {
            val formattedTime = Instant.ofEpochMilli(startEpochMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalTime()
                .format(TIME_FORMAT_24H)
            parts += formattedTime
        }
        val trimmedLocation = location.trim()
        if (trimmedLocation.isNotEmpty()) {
            parts += trimmedLocation
        }
        return if (parts.isNotEmpty()) {
            parts.joinToString(" · ")
        } else {
            if (isRu) "Напоминание о событии" else "Event reminder"
        }
    }

    private fun buildActionIntent(
        context: Context,
        action: String,
        eventId: Long,
        title: String,
        location: String,
        startEpochMillis: Long,
        offset: Int
    ): PendingIntent {
        val intent = Intent(context, CalendarReminderReceiver::class.java).apply {
            this.action = action
            putExtra(CalendarReminderScheduler.EXTRA_EVENT_ID, eventId)
            putExtra(CalendarReminderScheduler.EXTRA_TITLE, title)
            putExtra(CalendarReminderScheduler.EXTRA_LOCATION, location)
            putExtra(CalendarReminderScheduler.EXTRA_START_MILLIS, startEpochMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            CalendarReminderScheduler.requestCodeFor(eventId, offset),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

class CalendarBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_TIME_CHANGED
        ) {
            return
        }
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                CalendarReminderScheduler.rescheduleAllUpcomingNow(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
