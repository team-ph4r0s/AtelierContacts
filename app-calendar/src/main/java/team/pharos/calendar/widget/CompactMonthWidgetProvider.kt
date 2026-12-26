package team.pharos.calendar.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.calendar.MainActivity
import team.pharos.calendar.R
import team.pharos.calendar.core.expandAll

class CompactMonthWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent?) {
        super.onReceive(context, intent)
        if (CalendarWidgetUpdater.isWidgetRefreshAction(intent?.action)) {
            val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
            val ids = appWidgetManager.getAppWidgetIds(
                ComponentName(context, CompactMonthWidgetProvider::class.java)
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
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                val gridStart = computeGridStart(YearMonth.from(today))
                val gridEnd = gridStart.plusDays((CELL_IDS.size - 1).toLong())
                val eventDates = runCatching {
                    loadEventDates(appContext, gridStart, gridEnd, zone)
                }.getOrDefault(emptySet())

                for (appWidgetId in widgetIdsCopy) {
                    updateWidget(
                        context = appContext,
                        appWidgetManager = appWidgetManager,
                        appWidgetId = appWidgetId,
                        today = today,
                        gridStart = gridStart,
                        eventDates = eventDates
                    )
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        private const val REQUEST_CODE_STRIDE = 100
        private const val REQUEST_CODE_OPEN = 0
        private const val DOT_RELATIVE_SIZE = 0.72f
        private const val EVENT_DOT = "•"

        private const val COLOR_TEAL = 0xFF0F766E.toInt()
        private const val COLOR_WHITE = 0xFFFFFFFF.toInt()
        private const val COLOR_INK_PRIMARY = 0xFF14201F.toInt()
        private const val COLOR_INK_OUT_OF_MONTH = 0xFF9AA8A6.toInt()
        private const val COLOR_DOT_OUT_OF_MONTH = 0xFF76ABA6.toInt()

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        private fun computeGridStart(month: YearMonth): LocalDate {
            val firstDay = month.atDay(1)
            val mondayOffset = (firstDay.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
            return firstDay.minusDays(mondayOffset.toLong())
        }

        private suspend fun loadEventDates(
            context: Context,
            gridStart: LocalDate,
            gridEnd: LocalDate,
            zone: ZoneId
        ): Set<LocalDate> {
            val rangeStartMillis = gridStart.atStartOfDay(zone).toInstant().toEpochMilli()
            val rangeEndMillis = gridEnd.plusDays(1L).atStartOfDay(zone).toInstant().toEpochMilli()

            val events = CalendarWidgetUpdater.loadVisibleEventsInWindow(
                context = context,
                rangeStartMillis = rangeStartMillis,
                rangeEndMillis = rangeEndMillis
            )

            if (events.isEmpty()) return emptySet()

            return expandAll(
                events = events,
                windowStartDate = gridStart,
                windowEndDate = gridEnd,
                displayZone = zone
            )
                .asSequence()
                .filter { occ -> !(occ.event.isTask && occ.event.isCompleted) }
                .map { it.displayDate }
                .toSet()
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            today: LocalDate,
            gridStart: LocalDate,
            eventDates: Set<LocalDate>
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_calendar_month)
            val locale = Locale.getDefault()
            val currentMonth = YearMonth.from(today)

            val monthTitle = currentMonth
                .format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
                .replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
                }
            views.setTextViewText(R.id.widget_month_title, monthTitle)

            val launchIntent = createLaunchIntent(
                context = context,
                requestCode = appWidgetId * REQUEST_CODE_STRIDE + REQUEST_CODE_OPEN,
                dateEpochDay = today.toEpochDay()
            )
            views.setOnClickPendingIntent(android.R.id.background, launchIntent)
            views.setOnClickPendingIntent(R.id.widget_month_header, launchIntent)
            views.setOnClickPendingIntent(R.id.widget_month_today_chip, launchIntent)

            for (index in CELL_IDS.indices) {
                val cellId = CELL_IDS[index]
                val cellDate = gridStart.plusDays(index.toLong())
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

            appWidgetManager.updateAppWidget(appWidgetId, views)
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
            val intent = Intent(context, MainActivity::class.java).apply {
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
