package team.pharos.sync.engine

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import team.pharos.sync.model.SyncResult
import java.util.concurrent.ConcurrentHashMap

/**
 * Host-supplied callback invoked by [PharosSyncWorker] when opt-in background sync fires.
 */
fun interface SyncWorkerDelegate {
    suspend fun runSync(appId: String): SyncResult
}

/**
 * Thread-safe registry mapping app IDs to their configured [SyncWorkerDelegate].
 *
 * When no delegate is registered for an app (or after [unregister]), [PharosSyncWorker]
 * completes immediately with zero network traffic.
 */
object SyncWorkerRegistry {
    private val delegates = ConcurrentHashMap<String, SyncWorkerDelegate>()

    fun register(appId: String, delegate: SyncWorkerDelegate) {
        delegates[SyncScheduler.requireValidAppId(appId)] = delegate
    }

    fun unregister(appId: String) {
        delegates.remove(SyncScheduler.requireValidAppId(appId))
    }

    fun get(appId: String): SyncWorkerDelegate? = delegates[appId]

    fun clear() {
        delegates.clear()
    }
}

/**
 * Opt-in WorkManager worker that delegates encrypted sync execution to the registered
 * [SyncWorkerDelegate] for the requested `appId`.
 *
 * Returns [Result.success] with zero network activity when sync is unconfigured or skipped.
 * Never attaches plaintext or error details to WorkManager output data.
 */
class PharosSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val appId = inputData.getString(SyncScheduler.KEY_APP_ID)
        if (appId.isNullOrBlank()) {
            return Result.success()
        }
        val delegate = SyncWorkerRegistry.get(appId) ?: return Result.success()

        return try {
            when (val result = delegate.runSync(appId)) {
                is SyncResult.Success,
                is SyncResult.Skipped -> Result.success()
                is SyncResult.Failure -> {
                    if (result.requiresReauth || !result.retryable || runAttemptCount >= MAX_RETRY_ATTEMPTS) {
                        Result.failure()
                    } else {
                        Result.retry()
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (runAttemptCount >= MAX_RETRY_ATTEMPTS) Result.failure() else Result.retry()
        }
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 3
    }
}
