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
import org.json.JSONArray
import org.json.JSONObject
import team.pharos.calendar.MainActivity
import team.pharos.calendar.core.expandEvent
import team.pharos.calendar.data.CalendarEventEntity
import team.pharos.calendar.data.PharosCalendarDatabase
import team.pharos.calendar.data.toCalendarEvent
import team.pharos.calendar.widget.CalendarWidgetUpdater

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
private const val RC_SNOOZE_ALARM_OFFSET = 5

private const val SNOOZE_PREFS_NAME = "pharos_calendar_reminders_prefs"
private const val KEY_PERSISTED_SNOOZES = "persisted_snoozes"
private const val MAX_PERSISTED_SNOOZES = 100
private const val MAX_SNOOZE_TEXT_LENGTH = 512

private const val RECURRING_PRIMARY_LOOKAHEAD_DAYS = 400L
private const val RECURRING_FALLBACK_LOOKAHEAD_DAYS = 1500L

private val TIME_FORMAT_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal data class PersistedSnooze(
    val eventId: Long,
    val title: String,
    val location: String,
    val startEpochMillis: Long,
    val triggerAtMillis: Long,
    val isPrivate: Boolean
)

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
    const val EXTRA_IS_SNOOZE = "extra_is_snooze"
    const val EXTRA_IS_PRIVATE = "extra_is_private"

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val snoozeLock = Any()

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
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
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
        scheduleReminderWithPrivacy(
            context = context,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis,
            reminderMinutes = reminderMinutes,
            isPrivate = true
        )
    }

    internal fun scheduleReminderWithPrivacy(
        context: Context,
        eventId: Long,
        title: String,
        location: String,
        startEpochMillis: Long,
        reminderMinutes: Int,
        isPrivate: Boolean
    ) {
        if (eventId <= 0L || reminderMinutes < 0) return
        val triggerAtMillis = startEpochMillis - reminderMinutes * MILLIS_PER_MINUTE
        if (triggerAtMillis <= System.currentTimeMillis()) {
            cancelAlarmByOffset(context.applicationContext, eventId, RC_ALARM_OFFSET)
            return
        }
        val appContext = context.applicationContext
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis,
            requestCodeOffset = RC_ALARM_OFFSET,
            isSnooze = false,
            isPrivate = isPrivate
        )
        scheduleAlarm(appContext, triggerAtMillis, pendingIntent)
    }

    fun cancelReminder(context: Context, eventId: Long) {
        if (eventId <= 0L) return
        val appContext = context.applicationContext
        cancelAlarmByOffset(appContext, eventId, RC_ALARM_OFFSET)
        cancelAlarmByOffset(appContext, eventId, RC_SNOOZE_ALARM_OFFSET)
        removePersistedSnooze(appContext, eventId)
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
            triggerAtMillis = triggerAtMillis,
            isPrivate = true
        )
    }

    internal fun scheduleSnoozeInternal(
        context: Context,
        eventId: Long,
        title: String,
        location: String,
        startEpochMillis: Long,
        triggerAtMillis: Long,
        isPrivate: Boolean = true
    ) {
        val now = System.currentTimeMillis()
        if (eventId <= 0L || triggerAtMillis <= now) return
        val appContext = context.applicationContext
        val boundedTitle = title.take(MAX_SNOOZE_TEXT_LENGTH)
        val boundedLocation = location.take(MAX_SNOOZE_TEXT_LENGTH)
        persistSnooze(
            context = appContext,
            entry = PersistedSnooze(
                eventId = eventId,
                title = boundedTitle,
                location = boundedLocation,
                startEpochMillis = startEpochMillis,
                triggerAtMillis = triggerAtMillis,
                isPrivate = isPrivate
            ),
            nowMillis = now
        )
        val pendingIntent = buildAlarmPendingIntent(
            context = appContext,
            eventId = eventId,
            title = boundedTitle,
            location = boundedLocation,
            startEpochMillis = startEpochMillis,
            requestCodeOffset = RC_SNOOZE_ALARM_OFFSET,
            isSnooze = true,
            isPrivate = isPrivate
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
        val privateByCalendarId = dao.getCalendars().associate { it.id to it.isPrivate }
        val events = dao.getEventsWithReminders()
        for (entity in events) {
            val isPrivate = privateByCalendarId[entity.calendarId] ?: true
            scheduleEventReminderNow(appContext, entity, isPrivate, now)
        }
        reschedulePersistedSnoozesNow(appContext, now)
    }

    internal suspend fun rescheduleNextRecurringOccurrence(
        context: Context,
        eventId: Long,
        firedStartEpochMillis: Long?
    ) {
        if (eventId <= 0L) return
        val appContext = context.applicationContext
        val dao = PharosCalendarDatabase.getInstance(appContext).calendarDao()
        val entity = dao.getEventById(eventId) ?: return
        val reminderMinutes = entity.reminderMinutes ?: return
        if (entity.isCompleted || !isRecurringEntity(entity)) return

        val isPrivate = dao.getCalendarById(entity.calendarId)?.isPrivate ?: true
        val now = System.currentTimeMillis()
        val nextStartMillis = findNextOccurrenceStartMillis(
            entity = entity,
            reminderMinutes = reminderMinutes,
            nowMillis = now,
            afterStartEpochMillis = firedStartEpochMillis
        )
        if (nextStartMillis == null) {
            cancelAlarmByOffset(appContext, entity.id, RC_ALARM_OFFSET)
            return
        }

        scheduleReminderWithPrivacy(
            context = appContext,
            eventId = entity.id,
            title = entity.title,
            location = entity.location,
            startEpochMillis = nextStartMillis,
            reminderMinutes = reminderMinutes,
            isPrivate = isPrivate
        )
    }

    internal fun shouldUseRecurringReschedule(rrule: String?, rdates: String): Boolean =
        !rrule.isNullOrBlank() || rdates.isNotBlank()

    internal fun removePersistedSnooze(context: Context, eventId: Long) {
        if (eventId <= 0L) return
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        synchronized(snoozeLock) {
            val current = readPersistedSnoozesLocked(appContext, now)
            val filtered = current.filter { it.eventId != eventId }
            if (filtered.size != current.size) {
                writePersistedSnoozesLocked(appContext, filtered)
            }
        }
    }

    private fun scheduleEventReminderNow(
        appContext: Context,
        entity: CalendarEventEntity,
        isPrivate: Boolean,
        nowMillis: Long
    ) {
        val reminderMinutes = entity.reminderMinutes ?: return
        if (entity.isCompleted || reminderMinutes < 0) return

        val targetStartMillis = if (isRecurringEntity(entity)) {
            findNextOccurrenceStartMillis(
                entity = entity,
                reminderMinutes = reminderMinutes,
                nowMillis = nowMillis,
                afterStartEpochMillis = null
            )
        } else {
            val trigger = entity.startEpochMillis - reminderMinutes * MILLIS_PER_MINUTE
            if (trigger > nowMillis) entity.startEpochMillis else null
        } ?: return

        scheduleReminderWithPrivacy(
            context = appContext,
            eventId = entity.id,
            title = entity.title,
            location = entity.location,
            startEpochMillis = targetStartMillis,
            reminderMinutes = reminderMinutes,
            isPrivate = isPrivate
        )
    }

    private fun findNextOccurrenceStartMillis(
        entity: CalendarEventEntity,
        reminderMinutes: Int,
        nowMillis: Long,
        afterStartEpochMillis: Long?
    ): Long? {
        val zone = resolveZoneOrSystem(entity.timeZoneId)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val afterDate = afterStartEpochMillis
            ?.takeIf { it > 0L }
            ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val baseEndDate = if (afterDate != null && afterDate.isAfter(today)) afterDate else today
        val reminderOffsetMillis = reminderMinutes * MILLIS_PER_MINUTE
        val calendarEvent = entity.toCalendarEvent()

        val primaryStart = today.minusDays(1L)
        val primaryEnd = baseEndDate.plusDays(RECURRING_PRIMARY_LOOKAHEAD_DAYS)
        val primaryMatch = earliestUpcomingStart(
            occurrences = expandEvent(calendarEvent, primaryStart, primaryEnd, zone).map { it.startEpochMillis },
            reminderOffsetMillis = reminderOffsetMillis,
            nowMillis = nowMillis,
            afterStartEpochMillis = afterStartEpochMillis
        )
        if (primaryMatch != null) return primaryMatch

        val fallbackStart = primaryEnd.plusDays(1L)
        val fallbackEnd = fallbackStart.plusDays(RECURRING_FALLBACK_LOOKAHEAD_DAYS)
        return earliestUpcomingStart(
            occurrences = expandEvent(calendarEvent, fallbackStart, fallbackEnd, zone).map { it.startEpochMillis },
            reminderOffsetMillis = reminderOffsetMillis,
            nowMillis = nowMillis,
            afterStartEpochMillis = afterStartEpochMillis
        )
    }

    private fun earliestUpcomingStart(
        occurrences: List<Long>,
        reminderOffsetMillis: Long,
        nowMillis: Long,
        afterStartEpochMillis: Long?
    ): Long? {
        val minExclusiveStart = afterStartEpochMillis?.takeIf { it > 0L }
        return occurrences
            .asSequence()
            .filter { startMillis ->
                val triggerMillis = startMillis - reminderOffsetMillis
                triggerMillis > nowMillis && (minExclusiveStart == null || startMillis > minExclusiveStart)
            }
            .minOrNull()
    }

    private fun isRecurringEntity(entity: CalendarEventEntity): Boolean =
        !entity.rrule.isNullOrBlank() || entity.rdates.isNotBlank()

    private fun resolveZoneOrSystem(rawZoneId: String): ZoneId {
        val trimmed = rawZoneId.trim()
        if (trimmed.isEmpty()) return ZoneId.systemDefault()
        return runCatching { ZoneId.of(trimmed) }.getOrDefault(ZoneId.systemDefault())
    }

    private fun reschedulePersistedSnoozesNow(appContext: Context, nowMillis: Long) {
        val activeSnoozes = synchronized(snoozeLock) {
            val loaded = readPersistedSnoozesLocked(appContext, nowMillis)
            writePersistedSnoozesLocked(appContext, loaded)
            loaded
        }
        for (entry in activeSnoozes) {
            if (entry.triggerAtMillis <= nowMillis) continue
            val pendingIntent = buildAlarmPendingIntent(
                context = appContext,
                eventId = entry.eventId,
                title = entry.title,
                location = entry.location,
                startEpochMillis = entry.startEpochMillis,
                requestCodeOffset = RC_SNOOZE_ALARM_OFFSET,
                isSnooze = true,
                isPrivate = entry.isPrivate
            )
            scheduleAlarm(appContext, entry.triggerAtMillis, pendingIntent)
        }
    }

    private fun persistSnooze(context: Context, entry: PersistedSnooze, nowMillis: Long) {
        synchronized(snoozeLock) {
            val merged = readPersistedSnoozesLocked(context, nowMillis)
                .filter { it.eventId != entry.eventId }
                .plus(entry)
                .sortedBy { it.triggerAtMillis }
                .let { list ->
                    if (list.size > MAX_PERSISTED_SNOOZES) {
                        list.takeLast(MAX_PERSISTED_SNOOZES)
                    } else {
                        list
                    }
                }
            writePersistedSnoozesLocked(context, merged)
        }
    }

    private fun readPersistedSnoozesLocked(context: Context, nowMillis: Long): List<PersistedSnooze> {
        val prefs = context.getSharedPreferences(SNOOZE_PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PERSISTED_SNOOZES, null)?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val result = ArrayList<PersistedSnooze>(array.length().coerceAtMost(MAX_PERSISTED_SNOOZES))
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val eventId = obj.optLong("eventId", -1L)
                val triggerAtMillis = obj.optLong("triggerAtMillis", -1L)
                if (eventId <= 0L || triggerAtMillis <= nowMillis) continue
                result += PersistedSnooze(
                    eventId = eventId,
                    title = obj.optString("title", "").take(MAX_SNOOZE_TEXT_LENGTH),
                    location = obj.optString("location", "").take(MAX_SNOOZE_TEXT_LENGTH),
                    startEpochMillis = obj.optLong("startEpochMillis", triggerAtMillis),
                    triggerAtMillis = triggerAtMillis,
                    isPrivate = obj.optBoolean("isPrivate", true)
                )
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun writePersistedSnoozesLocked(context: Context, entries: List<PersistedSnooze>) {
        val prefs = context.getSharedPreferences(SNOOZE_PREFS_NAME, Context.MODE_PRIVATE)
        if (entries.isEmpty()) {
            prefs.edit().remove(KEY_PERSISTED_SNOOZES).commit()
            return
        }
        val array = JSONArray()
        for (entry in entries.take(MAX_PERSISTED_SNOOZES)) {
            val obj = JSONObject()
                .put("eventId", entry.eventId)
                .put("title", entry.title.take(MAX_SNOOZE_TEXT_LENGTH))
                .put("location", entry.location.take(MAX_SNOOZE_TEXT_LENGTH))
                .put("startEpochMillis", entry.startEpochMillis)
                .put("triggerAtMillis", entry.triggerAtMillis)
                .put("isPrivate", entry.isPrivate)
            array.put(obj)
        }
        prefs.edit().putString(KEY_PERSISTED_SNOOZES, array.toString()).commit()
    }

    private fun cancelAlarmByOffset(appContext: Context, eventId: Long, offset: Int) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val intent = Intent(appContext, CalendarReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            requestCodeFor(eventId, offset),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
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
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        } catch (_: SecurityException) {
            // Avoid crashing if platform alarm scheduling is restricted.
        }
    }

    private fun buildAlarmPendingIntent(
        context: Context,
        eventId: Long,
        title: String,
        location: String,
        startEpochMillis: Long,
        requestCodeOffset: Int,
        isSnooze: Boolean,
        isPrivate: Boolean
    ): PendingIntent {
        val intent = Intent(context, CalendarReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
            putExtra(EXTRA_EVENT_ID, eventId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_LOCATION, location)
            putExtra(EXTRA_START_MILLIS, startEpochMillis)
            putExtra(EXTRA_IS_SNOOZE, isSnooze)
            putExtra(EXTRA_IS_PRIVATE, isPrivate)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(eventId, requestCodeOffset),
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
        val isSnooze = intent.getBooleanExtra(CalendarReminderScheduler.EXTRA_IS_SNOOZE, false)
        val isPrivate = intent.getBooleanExtra(CalendarReminderScheduler.EXTRA_IS_PRIVATE, true)
        val notificationId = CalendarReminderScheduler.notificationIdFor(eventId)
        val notifier = NotificationManagerCompat.from(context)

        when (action) {
            CalendarReminderScheduler.ACTION_SHOW_REMINDER -> {
                val appContext = context.applicationContext
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        var effectiveTitle = title
                        var effectiveLocation = location
                        var effectiveStart = startEpochMillis
                        var effectivePrivate = isPrivate
                        var shouldDisplay = true
                        try {
                            val dao = PharosCalendarDatabase.getInstance(appContext).calendarDao()
                            val entity = dao.getEventById(eventId)
                            if (entity == null || entity.isCompleted) {
                                shouldDisplay = false
                            } else {
                                effectiveTitle = entity.title
                                effectiveLocation = entity.location
                                effectiveStart = if (isSnooze) startEpochMillis else entity.startEpochMillis
                                effectivePrivate = dao.getCalendarById(entity.calendarId)?.isPrivate ?: isPrivate
                            }
                        } catch (_: Exception) {
                            // Fall back to alarm intent extras on transient DB failure.
                        }
                        if (isSnooze) {
                            CalendarReminderScheduler.removePersistedSnooze(appContext, eventId)
                        }
                        if (shouldDisplay) {
                            showReminderNotification(
                                context = appContext,
                                eventId = eventId,
                                rawTitle = effectiveTitle,
                                location = effectiveLocation,
                                startEpochMillis = effectiveStart,
                                isPrivate = effectivePrivate
                            )
                        }
                        CalendarReminderScheduler.rescheduleNextRecurringOccurrence(
                            context = appContext,
                            eventId = eventId,
                            firedStartEpochMillis = if (isSnooze) null else effectiveStart
                        )
                    } finally {
                        pendingResult?.finish()
                    }
                }
            }
            CalendarReminderScheduler.ACTION_SNOOZE_15M -> {
                notifier.cancel(notificationId)
                CalendarReminderScheduler.scheduleSnoozeInternal(
                    context = context,
                    eventId = eventId,
                    title = title,
                    location = location,
                    startEpochMillis = startEpochMillis,
                    triggerAtMillis = System.currentTimeMillis() + SNOOZE_15M_MILLIS,
                    isPrivate = isPrivate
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
                    triggerAtMillis = System.currentTimeMillis() + SNOOZE_1H_MILLIS,
                    isPrivate = isPrivate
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
                    triggerAtMillis = tomorrowMorningMillis,
                    isPrivate = isPrivate
                )
            }
            CalendarReminderScheduler.ACTION_DISMISS -> {
                notifier.cancel(notificationId)
                CalendarReminderScheduler.removePersistedSnooze(context, eventId)
            }
        }
    }

    private fun showReminderNotification(
        context: Context,
        eventId: Long,
        rawTitle: String,
        location: String,
        startEpochMillis: Long,
        isPrivate: Boolean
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
            isPrivate = isPrivate,
            offset = RC_SNOOZE_15M_OFFSET
        )
        val snooze1hIntent = buildActionIntent(
            context = context,
            action = CalendarReminderScheduler.ACTION_SNOOZE_1H,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis,
            isPrivate = isPrivate,
            offset = RC_SNOOZE_1H_OFFSET
        )
        val dismissIntent = buildActionIntent(
            context = context,
            action = CalendarReminderScheduler.ACTION_DISMISS,
            eventId = eventId,
            title = title,
            location = location,
            startEpochMillis = startEpochMillis,
            isPrivate = isPrivate,
            offset = RC_DISMISS_OFFSET
        )

        val publicNotification = NotificationCompat.Builder(context, CalendarReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(if (isRu) "Напоминание календаря" else "Calendar reminder")
            .setContentText(
                if (isRu) "У вас запланировано событие" else "You have an upcoming event"
            )
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notification = NotificationCompat.Builder(context, CalendarReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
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
        isPrivate: Boolean,
        offset: Int
    ): PendingIntent {
        val intent = Intent(context, CalendarReminderReceiver::class.java).apply {
            this.action = action
            putExtra(CalendarReminderScheduler.EXTRA_EVENT_ID, eventId)
            putExtra(CalendarReminderScheduler.EXTRA_TITLE, title)
            putExtra(CalendarReminderScheduler.EXTRA_LOCATION, location)
            putExtra(CalendarReminderScheduler.EXTRA_START_MILLIS, startEpochMillis)
            putExtra(CalendarReminderScheduler.EXTRA_IS_PRIVATE, isPrivate)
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
        val isExactAlarmPermissionChange =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        val isRescheduleAction = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_TIME_CHANGED ||
            isExactAlarmPermissionChange
        val isDateChanged = action == Intent.ACTION_DATE_CHANGED

        if (!isRescheduleAction && !isDateChanged) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (isRescheduleAction) {
                    CalendarReminderScheduler.rescheduleAllUpcomingNow(appContext)
                }
                runCatching { CalendarWidgetUpdater.refreshAll(appContext) }
                runCatching { CalendarWidgetUpdater.scheduleMidnightRefresh(appContext) }
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
