package team.pharos.sync.update

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

private const val MILLIS_PER_DAY = 86_400_000L

/**
 * Pure schedule check determining whether an automatic release check is due.
 *
 * Returns `false` when [intervalDays] is zero or negative, or if the device
 * clock moved backward relative to [lastCheckEpochMs]. Returns `true` when no
 * prior check has been recorded (`lastCheckEpochMs <= 0L`) or when at least
 * `intervalDays` full days have elapsed.
 */
fun shouldRunScheduledCheck(
    intervalDays: Int,
    lastCheckEpochMs: Long,
    nowEpochMs: Long
): Boolean {
    if (intervalDays <= 0) return false
    if (lastCheckEpochMs <= 0L) return true
    if (nowEpochMs < lastCheckEpochMs) return false
    val maxSafeDays = Long.MAX_VALUE / MILLIS_PER_DAY
    if (intervalDays.toLong() > maxSafeDays) return false
    val requiredElapsedMs = intervalDays.toLong() * MILLIS_PER_DAY
    return (nowEpochMs - lastCheckEpochMs) >= requiredElapsedMs
}

/**
 * Private preferences store for GitHub release update check scheduling and
 * dismissed release tags.
 */
class UpdatePreferences(context: Context) {

    private val prefs: SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getIntervalDays(): Int = prefs.getInt(KEY_INTERVAL_DAYS, DEFAULT_INTERVAL_DAYS)

    fun getInterval(): UpdateCheckInterval = UpdateCheckInterval.fromDays(getIntervalDays())

    fun setInterval(interval: UpdateCheckInterval) {
        prefs.edit { putInt(KEY_INTERVAL_DAYS, interval.days) }
    }

    fun setIntervalDays(days: Int) {
        setInterval(UpdateCheckInterval.fromDays(days))
    }

    fun getLastCheckEpochMs(): Long = prefs.getLong(KEY_LAST_CHECK_EPOCH_MS, 0L)

    fun setLastCheckEpochMs(epochMs: Long) {
        prefs.edit { putLong(KEY_LAST_CHECK_EPOCH_MS, epochMs.coerceAtLeast(0L)) }
    }

    fun getDismissedTag(): String = prefs.getString(KEY_DISMISSED_TAG, "").orEmpty()

    fun setDismissedTag(tag: String) {
        prefs.edit { putString(KEY_DISMISSED_TAG, tag.trim()) }
    }

    fun clearDismissedTag() {
        prefs.edit { putString(KEY_DISMISSED_TAG, "") }
    }

    fun shouldRunScheduledCheck(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        return team.pharos.sync.update.shouldRunScheduledCheck(
            intervalDays = getInterval().days,
            lastCheckEpochMs = getLastCheckEpochMs(),
            nowEpochMs = nowEpochMs
        )
    }

    companion object {
        const val PREFS_NAME = "pharos_update_prefs"
        const val KEY_INTERVAL_DAYS = "interval_days"
        const val KEY_LAST_CHECK_EPOCH_MS = "last_check_epoch_ms"
        const val KEY_DISMISSED_TAG = "dismissed_tag"
        const val DEFAULT_INTERVAL_DAYS = 7
    }
}
