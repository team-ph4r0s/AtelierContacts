package team.pharos.calendar.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.calendar.MainActivity
import team.pharos.calendar.R
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.expandAll
import team.pharos.calendar.data.parseLocalEventId

class AgendaWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent?) {
        super.onReceive(context, intent)
        if (CalendarWidgetUpdater.isWidgetRefreshAction(intent?.action)) {
            val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val ids = appWidgetManager.getAppWidgetIds(
                ComponentName(context, AgendaWidgetProvider::class.java)
            )
            if (ids.isNotEmpty()) {
                onUpdate(context, appWidgetManager, ids)
            } else {
                CalendarWidgetUpdater.scheduleMidnightRefresh(context)
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        CalendarWidgetUpdater.scheduleMidnightRefresh(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        CalendarWidgetUpdater.scheduleMidnightRefresh(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        CalendarWidgetUpdater.scheduleMidnightRefresh(appContext)
        val widgetIdsCopy = appWidgetIds.copyOf()
        val pendingResult = goAsync()

        widgetScope.launch {
            try {
                val upcoming = runCatching { loadUpcomingOccurrences(appContext) }
                    .getOrDefault(emptyList())
                for (appWidgetId in widgetIdsCopy) {
                    updateWidget(appContext, appWidgetManager, appWidgetId, upcoming)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        const val EXTRA_EVENT_ID = "team.pharos.calendar.EXTRA_EVENT_ID"
        const val EXTRA_DATE_EPOCH_DAY = "team.pharos.calendar.EXTRA_DATE_EPOCH_DAY"

        private const val MAX_ROWS = 5
        private const val LOOKAHEAD_DAYS = 30L
        private const val REQUEST_CODE_STRIDE = 100
        private const val REQUEST_CODE_HEADER = 0
        private const val REQUEST_CODE_ROW_BASE = 10

        private const val COLOR_INK_PRIMARY = 0xFF14201F.toInt()
        private const val COLOR_INK_SECONDARY = 0xFF4A5C5A.toInt()
        private const val COLOR_INK_MUTED = 0xFF8B9B99.toInt()
        private const val COLOR_BAR_MUTED = 0xFF9FB0AE.toInt()
        private const val ALPHA_OPAQUE_MASK = 0xFF000000.toInt()

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        private suspend fun loadUpcomingOccurrences(context: Context): List<ExpandedOccurrence> {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val windowEnd = today.plusDays(LOOKAHEAD_DAYS)
            val rangeStartMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val rangeEndMillis = windowEnd.plusDays(1L).atStartOfDay(zone).toInstant().toEpochMilli()
            val nowMillis = System.currentTimeMillis()

            val events = CalendarWidgetUpdater.loadVisibleEventsInWindow(
                context = context,
                rangeStartMillis = rangeStartMillis,
                rangeEndMillis = rangeEndMillis
            )

            if (events.isEmpty()) return emptyList()

            return expandAll(
                events = events,
                windowStartDate = today,
                windowEndDate = windowEnd,
                displayZone = zone
            )
                .filter { occ ->
                    occ.isAllDay || occ.displayDate.isAfter(today) || occ.endEpochMillis >= nowMillis
                }
                .take(MAX_ROWS)
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            occurrences: List<ExpandedOccurrence>
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_calendar_agenda)
            val locale = Locale.getDefault()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val is24Hour = DateFormat.is24HourFormat(context)
            val baseRequestCode = appWidgetId * REQUEST_CODE_STRIDE

            val headerIntent = createLaunchIntent(
                context = context,
                requestCode = baseRequestCode + REQUEST_CODE_HEADER,
                eventId = null,
                dateEpochDay = today.toEpochDay()
            )
            views.setTextViewText(R.id.widget_agenda_date, formatHeaderDate(today, locale))
            views.setOnClickPendingIntent(android.R.id.background, headerIntent)
            views.setOnClickPendingIntent(R.id.widget_agenda_header, headerIntent)

            if (occurrences.isEmpty()) {
                views.setViewVisibility(R.id.widget_agenda_count, View.GONE)
                views.setViewVisibility(R.id.widget_agenda_empty, View.VISIBLE)
                views.setOnClickPendingIntent(R.id.widget_agenda_empty, headerIntent)
                for (rowId in ROW_CONTAINER_IDS) {
                    views.setViewVisibility(rowId, View.GONE)
                }
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            views.setViewVisibility(R.id.widget_agenda_empty, View.GONE)
            views.setTextViewText(R.id.widget_agenda_count, occurrences.size.toString())
            views.setViewVisibility(R.id.widget_agenda_count, View.VISIBLE)

            val untitledLabel = context.getString(R.string.agenda_event_untitled)
            val timeFormatter = createTimeFormatter(is24Hour, locale)
            val dateFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", locale)

            for (index in ROW_CONTAINER_IDS.indices) {
                val occ = occurrences.getOrNull(index)
                if (occ == null) {
                    views.setViewVisibility(ROW_CONTAINER_IDS[index], View.GONE)
                    continue
                }

                val isCompleted = occ.event.isCompleted
                val cleanTitle = sanitizeSingleLine(occ.event.title).ifEmpty { untitledLabel }
                val titleText: CharSequence = if (isCompleted) {
                    SpannableString(cleanTitle).apply {
                        setSpan(
                            StrikethroughSpan(),
                            0,
                            length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                } else {
                    cleanTitle
                }

                val barColor = if (isCompleted) {
                    COLOR_BAR_MUTED
                } else {
                    normalizeOpaqueColor(occ.event.colorArgb)
                }
                val titleColor = if (isCompleted) COLOR_INK_MUTED else COLOR_INK_PRIMARY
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
                    requestCode = baseRequestCode + REQUEST_CODE_ROW_BASE + index,
                    eventId = parseLocalEventId(occ.event.id),
                    dateEpochDay = occ.displayDate.toEpochDay()
                )
                views.setOnClickPendingIntent(ROW_CONTAINER_IDS[index], rowIntent)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun formatHeaderDate(date: LocalDate, locale: Locale): String {
            val pattern = if (locale.language == "ru") "EEEE, d MMMM" else "EEEE, MMM d"
            val raw = date.format(DateTimeFormatter.ofPattern(pattern, locale))
            return raw.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
            }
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
            return "$dayLabel · $timeLabel"
        }

        private fun createTimeFormatter(is24Hour: Boolean, locale: Locale): DateTimeFormatter {
            val pattern = if (is24Hour) "HH:mm" else "h:mm a"
            return DateTimeFormatter.ofPattern(pattern, locale)
        }

        private fun normalizeOpaqueColor(colorArgb: Int): Int {
            val opaque = colorArgb or ALPHA_OPAQUE_MASK
            return if (opaque == Color.TRANSPARENT) 0xFF0F766E.toInt() else opaque
        }

        private fun createLaunchIntent(
            context: Context,
            requestCode: Int,
            eventId: Long?,
            dateEpochDay: Long
        ): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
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

        private fun sanitizeSingleLine(raw: String): String {
            return buildString(raw.length) {
                for (ch in raw) {
                    if (ch < ' ' || ch == '\u007F') append(' ') else append(ch)
                }
            }.trim()
        }
    }
}
