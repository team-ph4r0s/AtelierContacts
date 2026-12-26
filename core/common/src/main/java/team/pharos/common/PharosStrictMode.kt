package team.pharos.common

import android.os.StrictMode

/**
 * Installs log-only [StrictMode] policies in debug builds to surface main-thread I/O,
 * leaked SQLite objects or closables, Activity leaks, and unsafe `file://` URI exposures
 * without crashing (`penaltyLog()` only, never `penaltyDeath()`).
 */
object PharosStrictMode {

    fun shouldEnable(isDebug: Boolean): Boolean = isDebug

    fun installIfDebug(isDebug: Boolean) {
        if (!shouldEnable(isDebug)) return
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectAll()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedSqlLiteObjects()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .detectFileUriExposure()
                .penaltyLog()
                .build()
        )
    }
}
