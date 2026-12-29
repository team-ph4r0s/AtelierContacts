package team.pharos.suite.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import team.pharos.suite.R

/**
 * Privacy-preserving update notification helper for Pharos Suite.
 *
 * Notifications contain only the count of available updates without app usage
 * details, identifiers, or external URLs.
 */
object SuiteNotificationHelper {

    const val CHANNEL_ID = "pharos_suite_updates"
    const val NOTIFICATION_ID_UPDATES = 2100

    private const val CHANNEL_NAME = "Pharos Updates"
    private const val CHANNEL_DESCRIPTION = "Alerts when verified updates are available for Pharos apps"
    private const val MAIN_ACTIVITY_CLASS = "team.pharos.suite.MainActivity"

    fun ensureChannel(context: Context) {
        val appContext = context.applicationContext ?: context
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = CHANNEL_DESCRIPTION
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostNotifications(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")
    fun showUpdatesAvailable(context: Context, updateCount: Int): Boolean {
        if (updateCount <= 0) return false
        val appContext = context.applicationContext ?: context
        if (!canPostNotifications(appContext)) return false

        ensureChannel(appContext)

        val contentIntent = createOpenSuitePendingIntent(appContext)
        val title = if (updateCount == 1) {
            "1 Pharos update available"
        } else {
            "$updateCount Pharos updates available"
        }
        val text = "Open Pharos Suite to review and verify downloads."

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent)
            .build()

        return try {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID_UPDATES, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancelUpdatesNotification(context: Context) {
        val appContext = context.applicationContext ?: context
        NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID_UPDATES)
    }

    private fun createOpenSuitePendingIntent(context: Context): PendingIntent {
        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            ?: Intent().apply {
                setClassName(context.packageName, MAIN_ACTIVITY_CLASS)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }

        return PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_UPDATES,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
