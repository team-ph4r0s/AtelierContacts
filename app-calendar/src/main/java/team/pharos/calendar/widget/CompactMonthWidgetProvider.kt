package team.pharos.calendar.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.widget.RemoteViews
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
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
import team.pharos.common.runCatchingCancellable

internal const val COMPACT_MONTH_GRID_CELLS: Int = 42

internal fun computeCompactMonthGridStart(month: YearMonth): LocalDate {
    val firstDay = month.atDay(1)
    val mondayOffset = (firstDay.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
    return firstDay.minusDays(mondayOffset.toLong())
}

internal fun buildCompactMonthGridDates(month: YearMonth): List<LocalDate> {
    val start = computeCompactMonthGridStart(month)
    return List(COMPACT_MONTH_GRID_CELLS) { index -> start.plusDays(index.toLong()) }
}

internal fun extractCompactMonthEventDates(
    occurrences: List<ExpandedOccurrence>
): Set<LocalDate> = occurrences
    .asSequence()
    .filter { occ -> !(occ.event.isTask && occ.event.isCompleted) }
    .map { it.displayDate }
    .toSet()

internal fun formatCompactMonthWidgetTitle(
    month: YearMonth,
    locale: Locale = Locale.getDefault()
): String {
    val raw = month
        .format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
        .replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
        }
    return sanitizeCalendarWidgetLabel(raw, CALENDAR_WIDGET_MAX_LABEL_LENGTH)
}

class CompactMonthWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent?) {
        super.onReceive(context, intent)
        if (CalendarWidgetUpdater.isWidgetRefreshAction(intent?.action)) {
            val appContext = context.applicationContext ?: context
            val appWidgetManager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull()
                ?: return
            val ids = runCatching {
                appWidgetManager.getAppWidgetIds(
                    ComponentName(appContext, CompactMonthWidgetProvider::class.java)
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
                    val currentMonth = YearMonth.from(today)
                    val gridDates = buildCompactMonthGridDates(currentMonth)
                    val gridStart = gridDates.first()
                    val gridEnd = gridDates.last()
                    val eventDates = runCatchingCancellable {
                        loadEventDates(appContext, gridStart, gridEnd, zone)
                    }.getOrDefault(emptySet())

                    for (appWidgetId in widgetIdsCopy) {
                        runCatchingCancellable {
                            updateWidget(
                                context = appContext,
                                appWidgetManager = appWidgetManager,
                                appWidgetId = appWidgetId,
                                today = today,
                                gridDates = gridDates,
                                eventDates = eventDates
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
        private const val REQUEST_CODE_OPEN = 50
        private const val DOT_RELATIVE_SIZE = 0.72f
        private const val EVENT_DOT = "\u2022"

        private const val COLOR_TEAL = 0xFF0F766E.toInt()
        private const val COLOR_WHITE = 0xFFFFFFFF.toInt()
        private const val COLOR_INK_PRIMARY = 0xFF14201F.toInt()
        private const val COLOR_INK_OUT_OF_MONTH = 0xFF9AA8A6.toInt()
        private const val COLOR_DOT_OUT_OF_MONTH = 0xFF76ABA6.toInt()

        private val widgetDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-cal-month-widget").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        private val widgetScope = CoroutineScope(SupervisorJob() + widgetDispatcher)

        private val DOW_HEADER_IDS = intArrayOf(
            R.id.widget_month_dow_0,
            R.id.widget_month_dow_1,
            R.id.widget_month_dow_2,
            R.id.widget_month_dow_3,
            R.id.widget_month_dow_4,
            R.id.widget_month_dow_5,
            R.id.widget_month_dow_6
        )

        private val DOW_HEADER_STRING_IDS = intArrayOf(
            R.string.widget_month_dow_mon,
            R.string.widget_month_dow_tue,
            R.string.widget_month_dow_wed,
            R.string.widget_month_dow_thu,
            R.string.widget_month_dow_fri,
            R.string.widget_month_dow_sat,
            R.string.widget_month_dow_sun
        )

        private val CELL_IDS = intArrayOf(
            R.id.widget_month_cell_0, R.id.widget_month_cell_1, R.id.widget_month_cell_2,
            R.id.widget_month_cell_3, R.id.widget_month_cell_4, R.id.widget_month_cell_5,
            R.id.widget_month_cell_6,
            R.id.widget_month_cell_7, R.id.widget_month_cell_8, R.id.widget_month_cell_9,
            R.id.widget_month_cell_10, R.id.widget_month_cell_11, R.id.widget_month_cell_12,
            R.id.widget_month_cell_13,
            R.id.widget_month_cell_14, R.id.widget_month_cell_15, R.id.widget_month_cell_16,
            R.id.widget_month_cell_17, R.id.widget_month_cell_18, R.id.widget_month_cell_19,
            R.id.widget_month_cell_20,
            R.id.widget_month_cell_21, R.id.widget_month_cell_22, R.id.widget_month_cell_23,
            R.id.widget_month_cell_24, R.id.widget_month_cell_25, R.id.widget_month_cell_26,
            R.id.widget_month_cell_27,
            R.id.widget_month_cell_28, R.id.widget_month_cell_29, R.id.widget_month_cell_30,
            R.id.widget_month_cell_31, R.id.widget_month_cell_32, R.id.widget_month_cell_33,
            R.id.widget_month_cell_34,
            R.id.widget_month_cell_35, R.id.widget_month_cell_36, R.id.widget_month_cell_37,
            R.id.widget_month_cell_38, R.id.widget_month_cell_39, R.id.widget_month_cell_40,
            R.id.widget_month_cell_41
        )

        private suspend fun loadEventDates(
            context: Context,
            gridStart: LocalDate,
            gridEnd: LocalDate,
            zone: ZoneId
        ): Set<LocalDate> {
            val rangeStartMillis = gridStart.atStartOfDay(zone).toInstant().toEpochMilli()
            val rangeEndMillis = gridEnd.plusDays(1L).atStartOfDay(zone).toInstant().toEpochMilli()

            val events = try {
                CalendarWidgetUpdater.loadVisibleEventsInWindow(
                    context = context,
                    rangeStartMillis = rangeStartMillis,
                    rangeEndMillis = rangeEndMillis
                )
            } catch (_: SecurityException) {
                return emptySet()
            }

            if (events.isEmpty()) return emptySet()

            val expanded = expandAll(
                events = events,
                windowStartDate = gridStart,
                windowEndDate = gridEnd,
                displayZone = zone
            )
            return extractCompactMonthEventDates(expanded)
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            today: LocalDate,
            gridDates: List<LocalDate>,
            eventDates: Set<LocalDate>
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_calendar_month)
            val locale = Locale.getDefault()
            val currentMonth = YearMonth.from(today)

            views.setTextViewText(
                R.id.widget_month_title,
                formatCompactMonthWidgetTitle(currentMonth, locale)
            )
            for (i in DOW_HEADER_IDS.indices) {
                views.setTextViewText(DOW_HEADER_IDS[i], context.getString(DOW_HEADER_STRING_IDS[i]))
            }

            val launchIntent = createLaunchIntent(
                context = context,
                requestCode = calendarWidgetRequestCode(appWidgetId, REQUEST_CODE_OPEN),
                dateEpochDay = today.toEpochDay()
            )
            views.setOnClickPendingIntent(android.R.id.background, launchIntent)
            views.setOnClickPendingIntent(R.id.widget_month_header, launchIntent)
            views.setOnClickPendingIntent(R.id.widget_month_today_chip, launchIntent)

            for (index in CELL_IDS.indices) {
                val cellId = CELL_IDS[index]
                val cellDate = gridDates[index]
                val isToday = cellDate == today
                val isInMonth = YearMonth.from(cellDate) == currentMonth
                val hasEvent = cellDate in eventDates

                val bgColor = if (isToday) COLOR_TEAL else Color.TRANSPARENT
                val dayColor = when {
                    isToday -> COLOR_WHITE
                    isInMonth -> COLOR_INK_PRIMARY
                    else -> COLOR_INK_OUT_OF_MONTH
                }
                val dotColor = when {
                    isToday -> COLOR_WHITE
                    isInMonth -> COLOR_TEAL
                    else -> COLOR_DOT_OUT_OF_MONTH
                }

                views.setInt(cellId, "setBackgroundColor", bgColor)
                views.setTextViewText(
                    cellId,
                    buildDayCellText(
                        dayOfMonth = cellDate.dayOfMonth,
                        hasEvent = hasEvent,
                        isToday = isToday,
                        dayColor = dayColor,
                        dotColor = dotColor
                    )
                )
            }

            runCatching { appWidgetManager.updateAppWidget(appWidgetId, views) }
        }

        private fun buildDayCellText(
            dayOfMonth: Int,
            hasEvent: Boolean,
            isToday: Boolean,
            dayColor: Int,
            dotColor: Int
        ): CharSequence {
            val dayStr = dayOfMonth.toString()
            val marker = if (hasEvent) EVENT_DOT else " "
            val fullText = "$dayStr\n$marker"
            val spannable = SpannableString(fullText)
            val markerStart = dayStr.length + 1

            spannable.setSpan(
                ForegroundColorSpan(dayColor),
                0,
                dayStr.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (isToday) {
                spannable.setSpan(
                    StyleSpan(Typeface.BOLD),
                    0,
                    dayStr.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            spannable.setSpan(
                RelativeSizeSpan(DOT_RELATIVE_SIZE),
                markerStart,
                fullText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            if (hasEvent) {
                spannable.setSpan(
                    ForegroundColorSpan(dotColor),
                    markerStart,
                    fullText.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            return spannable
        }

        private fun createLaunchIntent(
            context: Context,
            requestCode: Int,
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
                putExtra(AgendaWidgetProvider.EXTRA_DATE_EPOCH_DAY, dateEpochDay)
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
