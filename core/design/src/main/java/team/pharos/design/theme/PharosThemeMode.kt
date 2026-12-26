package team.pharos.design.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

enum class PharosThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED
}

class PharosDesignPreferences(context: Context) {

    private val prefs: SharedPreferences = (context.applicationContext ?: context)
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var themeMode: PharosThemeMode
        get() {
            val stored = prefs.getString(KEY_THEME_MODE, PharosThemeMode.SYSTEM.name)
            return PharosThemeMode.entries.firstOrNull { it.name == stored } ?: PharosThemeMode.SYSTEM
        }
        set(value) {
            prefs.edit { putString(KEY_THEME_MODE, value.name) }
        }

    var dynamicColor: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        set(value) {
            prefs.edit { putBoolean(KEY_DYNAMIC_COLOR, value) }
        }

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)
        set(value) {
            prefs.edit { putBoolean(KEY_HAPTICS_ENABLED, value) }
        }

    var screenProtectionEnabled: Boolean
        get() = prefs.getBoolean(KEY_SCREEN_PROTECTION_ENABLED, true)
        set(value) {
            prefs.edit { putBoolean(KEY_SCREEN_PROTECTION_ENABLED, value) }
        }

    var supportBannerDismissedForever: Boolean
        get() = prefs.getBoolean(KEY_SUPPORT_BANNER_DISMISSED_FOREVER, false)
        set(value) {
            prefs.edit { putBoolean(KEY_SUPPORT_BANNER_DISMISSED_FOREVER, value) }
        }

    var lastSupportPromptEpochMillis: Long
        get() = prefs.getLong(KEY_LAST_SUPPORT_PROMPT_EPOCH_MILLIS, 0L)
        set(value) {
            prefs.edit { putLong(KEY_LAST_SUPPORT_PROMPT_EPOCH_MILLIS, value) }
        }

    var firstLaunchEpochMillis: Long
        get() = prefs.getLong(KEY_FIRST_LAUNCH_EPOCH_MILLIS, 0L)
        set(value) {
            prefs.edit { putLong(KEY_FIRST_LAUNCH_EPOCH_MILLIS, value) }
        }

    var launchCount: Int
        get() = prefs.getInt(KEY_LAUNCH_COUNT, 0)
        set(value) {
            prefs.edit { putInt(KEY_LAUNCH_COUNT, value) }
        }

    fun recordLaunch(nowMillis: Long = System.currentTimeMillis()) {
        val currentFirst = firstLaunchEpochMillis
        val nextCount = launchCount + 1
        prefs.edit {
            if (currentFirst <= 0L) {
                putLong(KEY_FIRST_LAUNCH_EPOCH_MILLIS, nowMillis)
            }
            putInt(KEY_LAUNCH_COUNT, nextCount)
        }
    }

    fun shouldShowSupportBanner(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val recordedFirstLaunch = firstLaunchEpochMillis
        if (recordedFirstLaunch <= 0L) {
            firstLaunchEpochMillis = nowMillis
            return false
        }
        return shouldShowSupportBannerFor(
            launchCount = launchCount,
            firstLaunchEpochMillis = recordedFirstLaunch,
            lastPromptEpochMillis = lastSupportPromptEpochMillis,
            dismissedForever = supportBannerDismissedForever,
            nowMillis = nowMillis
        )
    }

    companion object {
        const val PREFS_NAME = "pharos_design_prefs"
        const val SUPPORT_BANNER_MIN_LAUNCHES = 5
        const val SUPPORT_BANNER_INTERVAL_MILLIS = 30L * 86_400_000L

        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_SCREEN_PROTECTION_ENABLED = "screen_protection_enabled"
        private const val KEY_SUPPORT_BANNER_DISMISSED_FOREVER = "support_banner_dismissed_forever"
        private const val KEY_LAST_SUPPORT_PROMPT_EPOCH_MILLIS = "last_support_prompt_epoch_millis"
        private const val KEY_FIRST_LAUNCH_EPOCH_MILLIS = "first_launch_epoch_millis"
        private const val KEY_LAUNCH_COUNT = "launch_count"
    }
}

internal fun shouldShowSupportBannerFor(
    launchCount: Int,
    firstLaunchEpochMillis: Long,
    lastPromptEpochMillis: Long,
    dismissedForever: Boolean,
    nowMillis: Long,
    minLaunches: Int = PharosDesignPreferences.SUPPORT_BANNER_MIN_LAUNCHES,
    minIntervalMillis: Long = PharosDesignPreferences.SUPPORT_BANNER_INTERVAL_MILLIS
): Boolean {
    if (dismissedForever) return false
    if (launchCount < minLaunches) return false
    if (firstLaunchEpochMillis <= 0L) return false
    val referenceMillis = maxOf(firstLaunchEpochMillis, lastPromptEpochMillis)
    return (nowMillis - referenceMillis) >= minIntervalMillis
}
