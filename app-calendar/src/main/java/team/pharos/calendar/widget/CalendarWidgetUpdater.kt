package team.pharos.calendar.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent

object CalendarWidgetUpdater {
    fun refreshAll(context: Context) {
        val appContext = context.applicationContext
        val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return
        sendUpdateBroadcast(appContext, appWidgetManager, AgendaWidgetProvider::class.java)
        sendUpdateBroadcast(appContext, appWidgetManager, CompactMonthWidgetProvider::class.java)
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
