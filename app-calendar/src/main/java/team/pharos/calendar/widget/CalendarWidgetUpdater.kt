package team.pharos.calendar.widget

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.ZoneId
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.data.CalendarRepository
import team.pharos.common.runCatchingCancellable

object CalendarWidgetUpdater {
    const val ACTION_MIDNIGHT_REFRESH = "team.pharos.calendar.action.MIDNIGHT_WIDGET_REFRESH"

    private const val MIDNIGHT_SAFETY_OFFSET_MILLIS = 5_000L
    private const val RC_MIDNIGHT_AGENDA = 41_001
    private const val RC_MIDNIGHT_MONTH = 41_002

    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return
        sendUpdateBroadcast(appContext, appWidgetManager, AgendaWidgetProvider::class.java)
        sendUpdateBroadcast(appContext, appWidgetManager, CompactMonthWidgetProvider::class.java)
        scheduleMidnightRefresh(appContext)
    }

    fun scheduleMidnightRefresh(context: Context) {
        val appContext = context.applicationContext
        val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return
        val agendaIds = appWidgetManager.getAppWidgetIds(
            ComponentName(appContext, AgendaWidgetProvider::class.java)
        )
        val monthIds = appWidgetManager.getAppWidgetIds(
            ComponentName(appContext, CompactMonthWidgetProvider::class.java)
        )

        val zone = ZoneId.systemDefault()
        val nextMidnightMillis = LocalDate.now(zone)
            .plusDays(1L)
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli() + MIDNIGHT_SAFETY_OFFSET_MILLIS

        updateProviderMidnightAlarm(
            context = appContext,
            providerClass = AgendaWidgetProvider::class.java,
            requestCode = RC_MIDNIGHT_AGENDA,
            hasActiveWidgets = agendaIds.isNotEmpty(),
            triggerAtMillis = nextMidnightMillis
        )
        updateProviderMidnightAlarm(
            context = appContext,
            providerClass = CompactMonthWidgetProvider::class.java,
            requestCode = RC_MIDNIGHT_MONTH,
            hasActiveWidgets = monthIds.isNotEmpty(),
            triggerAtMillis = nextMidnightMillis
        )
    }

    fun isWidgetRefreshAction(action: String?): Boolean = when (action) {
        ACTION_MIDNIGHT_REFRESH,
        Intent.ACTION_DATE_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED,
        Intent.ACTION_TIME_CHANGED -> true
        else -> false
    }

    internal suspend fun loadVisibleEventsInWindow(
        context: Context,
        rangeStartMillis: Long,
        rangeEndMillis: Long
    ): List<CalendarEvent> {
        val hasReadCalendar = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        val hasReadContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        val repository = CalendarRepository(context)
        val calendars = runCatchingCancellable { repository.loadCalendars() }.getOrDefault(emptyList())
        val visibleCalendarIds = calendars
            .filter { it.isVisible }
            .mapTo(HashSet()) { it.id }
        if (visibleCalendarIds.isEmpty()) return emptyList()

        return runCatchingCancellable {
            repository.loadAllEvents(
                includeSystem = hasReadCalendar,
                includeBirthdays = hasReadContacts
            )
        }.getOrDefault(emptyList())
            .asSequence()
            .filter { it.calendarId in visibleCalendarIds }
            .filter { event ->
                !event.rrule.isNullOrBlank() ||
                    event.rdates.isNotEmpty() ||
                    (event.startEpochMillis <= rangeEndMillis && event.endEpochMillis >= rangeStartMillis)
            }
            .toList()
    }

    private fun updateProviderMidnightAlarm(
        context: Context,
        providerClass: Class<out AppWidgetProvider>,
        requestCode: Int,
        hasActiveWidgets: Boolean,
        triggerAtMillis: Long
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, providerClass).apply {
            action = ACTION_MIDNIGHT_REFRESH
            `package` = context.packageName
        }
        if (!hasActiveWidgets) {
            val existing = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (existing != null) {
                alarmManager.cancel(existing)
                existing.cancel()
            }
            return
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC,
                triggerAtMillis,
                pendingIntent
            )
        } catch (_: SecurityException) {
            // Avoid crashing if platform alarm scheduling is restricted.
        }
    }

    private fun sendUpdateBroadcast(
        context: Context,
        appWidgetManager: AppWidgetManager,
        providerClass: Class<out AppWidgetProvider>
    ) {
        val targetComponent = ComponentName(context, providerClass)
        val appWidgetIds = appWidgetManager.getAppWidgetIds(targetComponent)
        if (appWidgetIds.isEmpty()) return

        val updateIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
            component = targetComponent
            `package` = context.packageName
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
        }
        context.sendBroadcast(updateIntent)
    }
}
