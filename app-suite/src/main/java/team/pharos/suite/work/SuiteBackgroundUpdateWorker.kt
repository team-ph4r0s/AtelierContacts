package team.pharos.suite.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import team.pharos.suite.catalog.InstalledAppInspector
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.suite.data.SuitePreferences
import team.pharos.suite.data.SuiteUpdateRepository
import team.pharos.sync.update.SemVerComparator
import team.pharos.sync.update.UpdateCheckInterval
import team.pharos.sync.update.UpdateFailureReason
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker that checks public Pharos GitHub releases only
 * when the user-configured interval has elapsed.
 */
class SuiteBackgroundUpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = SuitePreferences(applicationContext)
        if (prefs.updateInterval == UpdateCheckInterval.DISABLED) {
            return Result.success()
        }
        val nowMs = System.currentTimeMillis()
        if (!prefs.shouldRunScheduledCheck(nowMs)) {
            return Result.success()
        }

        val repository = SuiteUpdateRepository(applicationContext)
        val snapshots = repository.refreshAll()

        val anySuccess = snapshots.values.any { snapshot ->
            snapshot.error == null || snapshot.error == UpdateFailureReason.NO_RELEASE
        }
        val allTransientFailure = snapshots.isNotEmpty() && snapshots.values.all { snapshot ->
            snapshot.error == UpdateFailureReason.NETWORK_ERROR
        }

        if (allTransientFailure && !anySuccess) {
            return Result.retry()
        }

        prefs.lastCheckEpochMs = nowMs

        val installedMap = InstalledAppInspector.inspectAll(applicationContext, SuiteCatalog.ALL_WITH_HUB)
        var updateCount = 0
        for (entry in SuiteCatalog.ALL_WITH_HUB) {
            val installed = installedMap[entry.id] ?: continue
            val currentVersion = installed.versionName
            if (!installed.isInstalled || currentVersion.isNullOrBlank()) continue
            val latestVersion = snapshots[entry.repoName]?.latestRelease?.versionName ?: continue
            if (SemVerComparator.isNewerVersion(latestVersion, currentVersion)) {
                updateCount++
            }
        }

        if (updateCount > 0 && prefs.notificationsEnabled) {
            SuiteNotificationHelper.showUpdatesAvailable(applicationContext, updateCount)
        } else if (updateCount == 0) {
            SuiteNotificationHelper.cancelUpdatesNotification(applicationContext)
        }

        return Result.success()
    }

    companion object {
        const val WORK_NAME = "pharos_suite_update_check"

        fun schedule(context: Context, interval: UpdateCheckInterval) {
            val workManager = WorkManager.getInstance(context.applicationContext ?: context)
            if (interval == UpdateCheckInterval.DISABLED || interval.days <= 0) {
                workManager.cancelUniqueWork(WORK_NAME)
                return
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<SuiteBackgroundUpdateWorker>(
                interval.days.toLong(),
                TimeUnit.DAYS
            )
                .setConstraints(constraints)
                .addTag(WORK_NAME)
                .build()

            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext ?: context)
                .cancelUniqueWork(WORK_NAME)
        }
    }
}
