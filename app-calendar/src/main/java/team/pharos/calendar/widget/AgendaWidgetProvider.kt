package team.pharos.calendar.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import team.pharos.calendar.MainActivity
import team.pharos.calendar.R
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.expandAll
import team.pharos.calendar.data.parseLocalEventId
import team.pharos.common.runCatchingCancellable

internal const val AGENDA_WIDGET_MAX_ROWS: Int = 5

internal fun filterUpcomingAgendaOccurrences(
    occurrences: List<ExpandedOccurrence>,
    today: LocalDate,
    nowMillis: Long,
    maxRows: Int = AGENDA_WIDGET_MAX_ROWS
): List<ExpandedOccurrence> {
    if (maxRows <= 0 || occurrences.isEmpty()) return emptyList()
    return occurrences
        .asSequence()
        .filter { occ ->
            occ.isAllDay || occ.displayDate.isAfter(today) || occ.endEpochMillis >= nowMillis
        }
        .take(maxRows)
        .toList()
}

internal fun formatAgendaWidgetHeaderDate(
    date: LocalDate,
    locale: Locale = Locale.getDefault()
): String {
    val pattern = if (locale.language == "ru") "EEEE, d MMMM" else "EEEE, MMM d"
    val raw = date.format(DateTimeFormatter.ofPattern(pattern, locale))
    val titled = raw.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }
    return sanitizeCalendarWidgetLabel(titled, CALENDAR_WIDGET_MAX_LABEL_LENGTH)
}

class AgendaWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent?) {
        super.onReceive(context, intent)
        if (CalendarWidgetUpdater.isWidgetRefreshAction(intent?.action)) {
            val appContext = context.applicationContext ?: context
            val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
                ?: return
            val ids = runCatching {
                appWidgetManager.getAppWidgetIds(
                    ComponentName(appContext, AgendaWidgetProvider::class.java)
                )
            }.getOrNull() ?: return
            if (ids.isNotEmpty()) {
                onUpdate(appContext, appWidgetManager, ids)
            } else {
                runCatching { CalendarWidgetUpdater.scheduleMidnightRefresh(appContext) }
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        runCatching { CalendarWidgetUpdater.scheduleMidnightRefresh(context.applicationContext ?: context) }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        runCatching { CalendarWidgetUpdater.scheduleMidnightRefresh(context.applicationContext ?: context) }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext ?: context
        val widgetIdsCopy = appWidgetIds.copyOf()
        val pendingResult = runCatching { goAsync() }.getOrNull()

        try {
            widgetScope.launch {
                try {
                    runCatchingCancellable { CalendarWidgetUpdater.scheduleMidnightRefresh(appContext) }
                    val zone = ZoneId.systemDefault()
                    val today = LocalDate.now(zone)
                    val upcoming = runCatchingCancellable {
                        loadUpcomingOccurrences(appContext, today, zone)
                    }.getOrDefault(emptyList())
                    for (appWidgetId in widgetIdsCopy) {
                        runCatchingCancellable {
                            updateWidget(
                                context = appContext,
                                appWidgetManager = appWidgetManager,
                                appWidgetId = appWidgetId,
                                today = today,
                                zone = zone,
                                occurrences = upcoming
                            )
                        }
                    }
                } finally {
                    runCatching { pendingResult?.finish() }
                }
            }
        } catch (_: Throwable) {
            runCatching { pendingResult?.finish() }
        }
    }

    companion object {
        const val EXTRA_EVENT_ID = "team.pharos.calendar.EXTRA_EVENT_ID"
        const val EXTRA_DATE_EPOCH_DAY = "team.pharos.calendar.EXTRA_DATE_EPOCH_DAY"

        private const val LOOKAHEAD_DAYS = 30L
        private const val REQUEST_CODE_HEADER = 0
        private const val REQUEST_CODE_ROW_BASE = 10

        private const val COLOR_INK_PRIMARY = 0xFF14201F.toInt()
        private const val COLOR_INK_SECONDARY = 0xFF4A5C5A.toInt()
        private const val COLOR_INK_MUTED = 0xFF8B9B99.toInt()

        private val widgetDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-cal-agenda-widget").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        private val widgetScope = CoroutineScope(SupervisorJob() + widgetDispatcher)

        private val ROW_CONTAINER_IDS = intArrayOf(
            R.id.row_1,
            R.id.row_2,
            R.id.row_3,
            R.id.row_4,
            R.id.row_5
        )
        private val ROW_BAR_IDS = intArrayOf(
            R.id.widget_agenda_bar_1,
            R.id.widget_agenda_bar_2,
            R.id.widget_agenda_bar_3,
            R.id.widget_agenda_bar_4,
            R.id.widget_agenda_bar_5
        )
        private val ROW_TITLE_IDS = intArrayOf(
            R.id.widget_agenda_title_1,
            R.id.widget_agenda_title_2,
            R.id.widget_agenda_title_3,
            R.id.widget_agenda_title_4,
            R.id.widget_agenda_title_5
        )
        private val ROW_META_IDS = intArrayOf(
            R.id.widget_agenda_meta_1,
            R.id.widget_agenda_meta_2,
            R.id.widget_agenda_meta_3,
            R.id.widget_agenda_meta_4,
            R.id.widget_agenda_meta_5
        )

        private suspend fun loadUpcomingOccurrences(
            context: Context,
            today: LocalDate,
            zone: ZoneId
        ): List<ExpandedOccurrence> {
            val windowEnd = today.plusDays(LOOKAHEAD_DAYS)
            val rangeStartMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val rangeEndMillis = windowEnd.plusDays(1L).atStartOfDay(zone).toInstant().toEpochMilli()
            val nowMillis = System.currentTimeMillis()

            val events = try {
                CalendarWidgetUpdater.loadVisibleEventsInWindow(
                    context = context,
                    rangeStartMillis = rangeStartMillis,
                    rangeEndMillis = rangeEndMillis
                )
            } catch (_: SecurityException) {
                return emptyList()
            }

            if (events.isEmpty()) return emptyList()

            val expanded = expandAll(
                events = events,
                windowStartDate = today,
                windowEndDate = windowEnd,
                displayZone = zone
            )
            return filterUpcomingAgendaOccurrences(
                occurrences = expanded,
                today = today,
                nowMillis = nowMillis,
                maxRows = AGENDA_WIDGET_MAX_ROWS
            )
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            today: LocalDate,
            zone: ZoneId,
            occurrences: List<ExpandedOccurrence>
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_calendar_agenda)
            val locale = Locale.getDefault()
            val is24Hour = DateFormat.is24HourFormat(context)
            val visibleOccurrences = occurrences.take(AGENDA_WIDGET_MAX_ROWS)

            val headerIntent = createLaunchIntent(
                context = context,
                requestCode = calendarWidgetRequestCode(appWidgetId, REQUEST_CODE_HEADER),
                eventId = null,
                dateEpochDay = today.toEpochDay()
            )
            views.setTextViewText(R.id.widget_agenda_date, formatAgendaWidgetHeaderDate(today, locale))
            views.setOnClickPendingIntent(android.R.id.background, headerIntent)
            views.setOnClickPendingIntent(R.id.widget_agenda_header, headerIntent)

            if (visibleOccurrences.isEmpty()) {
                views.setViewVisibility(R.id.widget_agenda_count, View.GONE)
                views.setTextViewText(
                    R.id.widget_agenda_empty,
                    sanitizeCalendarWidgetLabel(
                        context.getString(R.string.agenda_empty_title),
                        CALENDAR_WIDGET_MAX_LABEL_LENGTH
                    )
                )
                views.setViewVisibility(R.id.widget_agenda_empty, View.VISIBLE)
                views.setOnClickPendingIntent(R.id.widget_agenda_empty, headerIntent)
                for (rowId in ROW_CONTAINER_IDS) {
                    views.setViewVisibility(rowId, View.GONE)
                }
                runCatching { appWidgetManager.updateAppWidget(appWidgetId, views) }
                return
            }

            views.setViewVisibility(R.id.widget_agenda_empty, View.GONE)
            views.setTextViewText(R.id.widget_agenda_count, visibleOccurrences.size.toString())
            views.setViewVisibility(R.id.widget_agenda_count, View.VISIBLE)

            val untitledLabel = context.getString(R.string.agenda_event_untitled)
            val privateLabel = defaultWidgetPrivateEventLabel(locale)
            val timeFormatter = createTimeFormatter(is24Hour, locale)
            val dateFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", locale)

            for (index in ROW_CONTAINER_IDS.indices) {
                val occ = visibleOccurrences.getOrNull(index)
                if (occ == null) {
                    views.setViewVisibility(ROW_CONTAINER_IDS[index], View.GONE)
                    continue
                }

                val isCompleted = occ.event.isCompleted
                val isPrivate = occ.event.isPrivate
                val displayTitle = formatCalendarWidgetEventTitle(
                    event = occ.event,
                    privateLabel = privateLabel,
                    untitledLabel = untitledLabel,
                    maxLength = CALENDAR_WIDGET_MAX_LABEL_LENGTH
                )
                val titleText: CharSequence = if (isCompleted) {
                    SpannableString(displayTitle).apply {
                        setSpan(
                            StrikethroughSpan(),
                            0,
                            length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                } else {
                    displayTitle
                }

                val barColor = resolveCalendarWidgetBarColor(
                    colorArgb = occ.event.colorArgb,
                    isCompleted = isCompleted,
                    isPrivate = isPrivate
                )
                val titleColor = when {
                    isCompleted -> COLOR_INK_MUTED
                    isPrivate -> COLOR_INK_SECONDARY
                    else -> COLOR_INK_PRIMARY
                }
                val metaColor = if (isCompleted) COLOR_INK_MUTED else COLOR_INK_SECONDARY

                val metaText = formatOccurrenceMeta(
                    context = context,
                    occ = occ,
                    today = today,
                    zone = zone,
                    locale = locale,
                    timeFormatter = timeFormatter,
                    dateFormatter = dateFormatter
                )

                views.setInt(ROW_BAR_IDS[index], "setBackgroundColor", barColor)
                views.setTextViewText(ROW_TITLE_IDS[index], titleText)
                views.setTextColor(ROW_TITLE_IDS[index], titleColor)
                views.setTextViewText(ROW_META_IDS[index], metaText)
                views.setTextColor(ROW_META_IDS[index], metaColor)
                views.setViewVisibility(ROW_CONTAINER_IDS[index], View.VISIBLE)

                val rowIntent = createLaunchIntent(
                    context = context,
                    requestCode = calendarWidgetRequestCode(appWidgetId, REQUEST_CODE_ROW_BASE + index),
                    eventId = if (isPrivate) null else parseLocalEventId(occ.event.id),
                    dateEpochDay = occ.displayDate.toEpochDay()
                )
                views.setOnClickPendingIntent(ROW_CONTAINER_IDS[index], rowIntent)
            }

            runCatching { appWidgetManager.updateAppWidget(appWidgetId, views) }
        }

        private fun formatOccurrenceMeta(
            context: Context,
            occ: ExpandedOccurrence,
            today: LocalDate,
            zone: ZoneId,
            locale: Locale,
            timeFormatter: DateTimeFormatter,
            dateFormatter: DateTimeFormatter
        ): String {
            val dayLabel = when (occ.displayDate) {
                today -> context.getString(R.string.agenda_today)
                today.plusDays(1L) -> context.getString(R.string.agenda_tomorrow)
                else -> occ.displayDate.format(dateFormatter).replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
                }
            }
            val timeLabel = if (occ.isAllDay || occ.isContinuation) {
                context.getString(R.string.agenda_all_day)
            } else {
                Instant.ofEpochMilli(occ.startEpochMillis)
                    .atZone(zone)
                    .toLocalTime()
                    .format(timeFormatter)
            }
            return sanitizeCalendarWidgetLabel(
                raw = "$dayLabel \u00B7 $timeLabel",
                maxLength = CALENDAR_WIDGET_MAX_META_LENGTH
            )
        }

        private fun createTimeFormatter(is24Hour: Boolean, locale: Locale): DateTimeFormatter {
            val pattern = if (is24Hour) "HH:mm" else "h:mm a"
            return DateTimeFormatter.ofPattern(pattern, locale)
        }

        private fun createLaunchIntent(
            context: Context,
            requestCode: Int,
            eventId: Long?,
            dateEpochDay: Long
        ): PendingIntent {
            val openUri = buildCalendarWidgetOpenDateUri(dateEpochDay)
            val intent = if (openUri != null) {
                Intent(Intent.ACTION_VIEW, Uri.parse(openUri), context, MainActivity::class.java)
            } else {
                Intent(context, MainActivity::class.java)
            }.apply {
                `package` = context.packageName
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_DATE_EPOCH_DAY, dateEpochDay)
                if (eventId != null && eventId > 0L) {
                    putExtra(EXTRA_EVENT_ID, eventId)
                }
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
