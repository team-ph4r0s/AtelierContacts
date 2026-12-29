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
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.data.CalendarRepository
import team.pharos.common.runCatchingCancellable

internal const val CALENDAR_WIDGET_MAX_LABEL_LENGTH: Int = 80
internal const val CALENDAR_WIDGET_MAX_META_LENGTH: Int = 64
internal const val CALENDAR_WIDGET_REQUEST_CODE_STRIDE: Int = 100
internal const val CALENDAR_WIDGET_COLOR_DEFAULT_TEAL: Int = 0xFF0F766E.toInt()
internal const val CALENDAR_WIDGET_COLOR_BAR_MUTED: Int = 0xFF9FB0AE.toInt()
internal const val CALENDAR_WIDGET_MIN_EPOCH_DAY: Long = -25_567L // 1900-01-01
internal const val CALENDAR_WIDGET_MAX_EPOCH_DAY: Long = 47_846L // 2100-12-31

private const val CALENDAR_WIDGET_OPEN_DATE_URI_BASE: String = "pharos://calendar/date"
private const val CALENDAR_WIDGET_ID_MASK: Int = 0x00FFFFFF
private const val CALENDAR_WIDGET_ALPHA_MASK: Int = 0xFF000000.toInt()
private const val CALENDAR_WIDGET_ELLIPSIS: String = "\u2026"
private const val CALENDAR_WIDGET_MIDNIGHT_SAFETY_OFFSET_MILLIS: Long = 5_000L

internal fun buildCalendarWidgetOpenDateUri(dateEpochDay: Long?): String? {
    if (dateEpochDay == null) return CALENDAR_WIDGET_OPEN_DATE_URI_BASE
    if (dateEpochDay !in CALENDAR_WIDGET_MIN_EPOCH_DAY..CALENDAR_WIDGET_MAX_EPOCH_DAY) {
        return null
    }
    return "$CALENDAR_WIDGET_OPEN_DATE_URI_BASE?day=$dateEpochDay"
}

internal fun calendarWidgetRequestCode(appWidgetId: Int, slot: Int): Int {
    val safeWidgetId = appWidgetId and CALENDAR_WIDGET_ID_MASK
    val safeSlot = slot.coerceIn(0, CALENDAR_WIDGET_REQUEST_CODE_STRIDE - 1)
    return safeWidgetId * CALENDAR_WIDGET_REQUEST_CODE_STRIDE + safeSlot
}

internal fun sanitizeCalendarWidgetLabel(
    raw: String,
    maxLength: Int = CALENDAR_WIDGET_MAX_LABEL_LENGTH
): String {
    if (raw.isEmpty() || maxLength <= 0) return ""
    val scanLimit = maxLength + 1
    val out = StringBuilder(minOf(raw.length, scanLimit))
    var lastWasSpace = false
    var overflowed = false
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        when {
            Character.isHighSurrogate(ch) -> {
                if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                    if (out.length + 2 > scanLimit) {
                        overflowed = true
                        break
                    }
                    out.append(ch)
                    out.append(raw[i + 1])
                    lastWasSpace = false
                    i += 2
                } else {
                    i += 1
                }
            }

            Character.isLowSurrogate(ch) -> {
                i += 1
            }

            isUnsafeCalendarWidgetControlOrBidi(ch) -> {
                i += 1
            }

            ch == '\r' || ch == '\n' || ch == '\t' || ch == '\u00A0' || ch.isWhitespace() -> {
                if (out.isNotEmpty() && !lastWasSpace) {
                    if (out.length >= scanLimit) {
                        overflowed = true
                        break
                    }
                    out.append(' ')
                    lastWasSpace = true
                }
                i += 1
            }

            ch < ' ' || ch == '\u007F' -> {
                i += 1
            }

            else -> {
                if (out.length >= scanLimit) {
                    overflowed = true
                    break
                }
                out.append(ch)
                lastWasSpace = false
                i += 1
            }
        }
    }

    val trimmed = out.toString().trim()
    if (!overflowed && trimmed.length <= maxLength) {
        return trimmed
    }
    if (maxLength == 1) return CALENDAR_WIDGET_ELLIPSIS
    val cut = safeCalendarWidgetSurrogateCut(trimmed, maxLength - CALENDAR_WIDGET_ELLIPSIS.length)
    val prefix = trimmed.substring(0, cut).trimEnd()
    return prefix + CALENDAR_WIDGET_ELLIPSIS
}

internal fun defaultWidgetPrivateEventLabel(locale: Locale = Locale.getDefault()): String =
    if (locale.language == "ru") "Личное событие" else "Private event"

internal fun formatCalendarWidgetTitle(
    rawTitle: String,
    isPrivate: Boolean,
    privateLabel: String,
    untitledLabel: String,
    maxLength: Int = CALENDAR_WIDGET_MAX_LABEL_LENGTH
): String {
    val fallback = sanitizeCalendarWidgetLabel(untitledLabel, maxLength)
    if (isPrivate) {
        return sanitizeCalendarWidgetLabel(privateLabel, maxLength).ifEmpty { fallback }
    }
    return sanitizeCalendarWidgetLabel(rawTitle, maxLength).ifEmpty { fallback }
}

internal fun formatCalendarWidgetEventTitle(
    event: CalendarEvent,
    privateLabel: String,
    untitledLabel: String,
    maxLength: Int = CALENDAR_WIDGET_MAX_LABEL_LENGTH
): String = formatCalendarWidgetTitle(
    rawTitle = event.title,
    isPrivate = event.isPrivate,
    privateLabel = privateLabel,
    untitledLabel = untitledLabel,
    maxLength = maxLength
)

internal fun normalizeCalendarWidgetOpaqueColor(colorArgb: Int): Int {
    if (colorArgb == 0) return CALENDAR_WIDGET_COLOR_DEFAULT_TEAL
    return colorArgb or CALENDAR_WIDGET_ALPHA_MASK
}

internal fun resolveCalendarWidgetBarColor(
    colorArgb: Int,
    isCompleted: Boolean,
    isPrivate: Boolean
): Int = when {
    isCompleted || isPrivate -> CALENDAR_WIDGET_COLOR_BAR_MUTED
    else -> normalizeCalendarWidgetOpaqueColor(colorArgb)
}

internal fun computeNextMidnightRefreshMillis(
    today: LocalDate,
    zone: ZoneId
): Long = today
    .plusDays(1L)
    .atStartOfDay(zone)
    .toInstant()
    .toEpochMilli() + CALENDAR_WIDGET_MIDNIGHT_SAFETY_OFFSET_MILLIS

internal fun filterCalendarWidgetEventsInWindow(
    events: List<CalendarEvent>,
    visibleCalendarIds: Set<String>,
    rangeStartMillis: Long,
    rangeEndMillis: Long
): List<CalendarEvent> {
    if (visibleCalendarIds.isEmpty() || rangeEndMillis < rangeStartMillis) return emptyList()
    return events
        .asSequence()
        .filter { it.calendarId in visibleCalendarIds }
        .filter { event ->
            !event.rrule.isNullOrBlank() ||
                event.rdates.isNotEmpty() ||
                (event.startEpochMillis <= rangeEndMillis && event.endEpochMillis >= rangeStartMillis)
        }
        .toList()
}

internal fun hasReadCalendarPermission(context: Context): Boolean =
    runCatching {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

internal fun hasReadContactsPermission(context: Context): Boolean =
    runCatching {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

private fun isUnsafeCalendarWidgetControlOrBidi(ch: Char): Boolean =
    ch == '\u061C' ||
        ch in '\u200B'..'\u200F' ||
        ch in '\u2028'..'\u202E' ||
        ch in '\u2066'..'\u2069' ||
        ch == '\uFEFF' ||
        ch in '\u0080'..'\u009F'

private fun safeCalendarWidgetSurrogateCut(text: String, proposedEnd: Int): Int {
    val clamped = proposedEnd.coerceIn(0, text.length)
    if (clamped in 1 until text.length &&
        Character.isHighSurrogate(text[clamped - 1]) &&
        Character.isLowSurrogate(text[clamped])
    ) {
        return clamped - 1
    }
    return clamped
}

object CalendarWidgetUpdater {
    const val ACTION_MIDNIGHT_REFRESH = "team.pharos.calendar.action.MIDNIGHT_WIDGET_REFRESH"

    private const val RC_MIDNIGHT_AGENDA = 41_001
    private const val RC_MIDNIGHT_MONTH = 41_002

    fun refreshAll(context: Context) {
        val appContext = context.applicationContext ?: context
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
            ?: return
        sendUpdateBroadcast(appContext, appWidgetManager, AgendaWidgetProvider::class.java)
        sendUpdateBroadcast(appContext, appWidgetManager, CompactMonthWidgetProvider::class.java)
        scheduleMidnightRefresh(appContext)
    }

    fun scheduleMidnightRefresh(context: Context) {
        val appContext = context.applicationContext ?: context
        val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
            ?: return
        val agendaIds = runCatching {
            appWidgetManager.getAppWidgetIds(
                ComponentName(appContext, AgendaWidgetProvider::class.java)
            )
        }.getOrDefault(IntArray(0))
        val monthIds = runCatching {
            appWidgetManager.getAppWidgetIds(
                ComponentName(appContext, CompactMonthWidgetProvider::class.java)
            )
        }.getOrDefault(IntArray(0))

        val zone = ZoneId.systemDefault()
        val nextMidnightMillis = computeNextMidnightRefreshMillis(
            today = LocalDate.now(zone),
            zone = zone
        )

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
        if (rangeEndMillis < rangeStartMillis) return emptyList()
        val appContext = context.applicationContext ?: context
        val hasReadCalendar = hasReadCalendarPermission(appContext)
        val hasReadContacts = hasReadContactsPermission(appContext)

        val repository = runCatchingCancellable { CalendarRepository(appContext) }.getOrNull()
            ?: return emptyList()
        val calendars = try {
            repository.loadCalendars()
        } catch (_: SecurityException) {
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        val visibleCalendarIds = calendars
            .filter { it.isVisible }
            .mapTo(HashSet()) { it.id }
        if (visibleCalendarIds.isEmpty()) return emptyList()

        val allEvents = try {
            repository.loadAllEvents(
                includeSystem = hasReadCalendar,
                includeBirthdays = hasReadContacts
            )
        } catch (_: SecurityException) {
            if (hasReadCalendar || hasReadContacts) {
                runCatchingCancellable {
                    repository.loadAllEvents(
                        includeSystem = false,
                        includeBirthdays = false
                    )
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }

        return filterCalendarWidgetEventsInWindow(
            events = allEvents,
            visibleCalendarIds = visibleCalendarIds,
            rangeStartMillis = rangeStartMillis,
            rangeEndMillis = rangeEndMillis
        )
    }

    private fun updateProviderMidnightAlarm(
        context: Context,
        providerClass: Class<out AppWidgetProvider>,
        requestCode: Int,
        hasActiveWidgets: Boolean,
        triggerAtMillis: Long
    ) {
        val alarmManager = runCatching {
            context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        }.getOrNull() ?: return
        val intent = Intent(context, providerClass).apply {
            action = ACTION_MIDNIGHT_REFRESH
            `package` = context.packageName
        }
        if (!hasActiveWidgets) {
            try {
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
            } catch (_: SecurityException) {
                // Ignore if alarm cancellation is restricted by platform policy.
            } catch (_: RuntimeException) {
                // Ignore transient IPC failure during widget cleanup.
            }
            return
        }
        val pendingIntent = runCatching {
            PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }.getOrNull() ?: return
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC,
                triggerAtMillis,
                pendingIntent
            )
        } catch (_: SecurityException) {
            // Avoid crashing if platform alarm scheduling is restricted.
        } catch (_: RuntimeException) {
            // Avoid crashing on transient AlarmManager IPC errors.
        }
    }

    private fun sendUpdateBroadcast(
        context: Context,
        appWidgetManager: AppWidgetManager,
        providerClass: Class<out AppWidgetProvider>
    ) {
        try {
            val targetComponent = ComponentName(context, providerClass)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(targetComponent)
            if (appWidgetIds.isEmpty()) return

            val updateIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                component = targetComponent
                `package` = context.packageName
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, appWidgetIds)
            }
            context.sendBroadcast(updateIntent)
        } catch (_: SecurityException) {
            // Ignore if broadcast delivery is restricted by platform policy.
        } catch (_: RuntimeException) {
            // Ignore transient AppWidgetManager IPC failures.
        }
    }
}
