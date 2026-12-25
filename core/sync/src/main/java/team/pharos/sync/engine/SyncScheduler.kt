package team.pharos.sync.engine

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Strictly opt-in WorkManager wrapper for encrypted background synchronization.
 *
 * Nothing in `:core:sync` schedules work automatically on app launch; host apps must
 * explicitly invoke [schedulePeriodicSync] or [enqueueOneShotSync] after user opt-in.
 */
object SyncScheduler {
    const val MIN_INTERVAL_MINUTES: Long = 15L
    const val KEY_APP_ID: String = "pharos_sync_app_id"

    private const val WORK_NAME_PREFIX = "pharos_sync_"
    private const val ONE_SHOT_SUFFIX = "_oneshot"
    private val APP_ID_PATTERN = Regex("^[A-Za-z0-9._-]+$")

    internal fun requireValidAppId(appId: String): String {
        require(appId.isNotBlank() && APP_ID_PATTERN.matches(appId) && !appId.contains("..")) {
            "Invalid sync appId"
        }
        return appId
    }

    fun periodicWorkName(appId: String): String =
        "$WORK_NAME_PREFIX${requireValidAppId(appId)}"

    fun oneShotWorkName(appId: String): String =
        "${periodicWorkName(appId)}$ONE_SHOT_SUFFIX"

    /**
     * Schedules (or updates) periodic background sync for [appId].
     * Intervals shorter than [MIN_INTERVAL_MINUTES] are clamped to satisfy WorkManager rules.
     */
    fun schedulePeriodicSync(
        context: Context,
        appId: String,
        intervalMinutes: Int,
        wifiOnly: Boolean = true,
        chargingOnly: Boolean = false
    ) {
        val validAppId = requireValidAppId(appId)
        val workName = periodicWorkName(validAppId)
        val safeIntervalMinutes = intervalMinutes.toLong().coerceAtLeast(MIN_INTERVAL_MINUTES)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(chargingOnly)
            .build()

        val request = PeriodicWorkRequestBuilder<PharosSyncWorker>(
            safeIntervalMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setInputData(workDataOf(KEY_APP_ID to validAppId))
            .addTag(workName)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(workName, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /**
     * Enqueues a single opt-in sync attempt for [appId].
     */
    fun enqueueOneShotSync(
        context: Context,
        appId: String,
        wifiOnly: Boolean = false
    ) {
        val validAppId = requireValidAppId(appId)
        val periodicTag = periodicWorkName(validAppId)
        val uniqueName = oneShotWorkName(validAppId)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<PharosSyncWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(KEY_APP_ID to validAppId))
            .addTag(periodicTag)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request)
    }

    /**
     * Cancels both periodic and queued one-shot sync work for [appId].
     */
    fun cancelSync(context: Context, appId: String) {
        val validAppId = requireValidAppId(appId)
        val workManager = WorkManager.getInstance(context.applicationContext)
        workManager.cancelUniqueWork(periodicWorkName(validAppId))
        workManager.cancelUniqueWork(oneShotWorkName(validAppId))
    }
}
