package team.pharos.suite.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import team.pharos.suite.catalog.AppEdition
import team.pharos.sync.update.UpdateCheckInterval
import team.pharos.sync.update.UpdatePreferences

/**
 * Private preferences store for Pharos Suite defaults, per-app edition overrides,
 * notification preferences, and scheduled update check intervals.
 */
class SuitePreferences(context: Context) {

    private val appContext: Context = context.applicationContext ?: context
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val updatePreferences: UpdatePreferences = UpdatePreferences(appContext)

    var defaultEdition: AppEdition
        get() = parseEdition(prefs.getString(KEY_DEFAULT_EDITION, null)) ?: AppEdition.OFFLINE
        set(value) {
            prefs.edit { putString(KEY_DEFAULT_EDITION, value.name) }
        }

    var updateInterval: UpdateCheckInterval
        get() = updatePreferences.getInterval()
        set(value) {
            updatePreferences.setInterval(value)
        }

    var lastCheckEpochMs: Long
        get() = updatePreferences.getLastCheckEpochMs()
        set(value) {
            updatePreferences.setLastCheckEpochMs(value)
        }

    var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
        set(value) {
            prefs.edit { putBoolean(KEY_NOTIFICATIONS_ENABLED, value) }
        }

    fun getPreferredEditionOverride(appId: String): AppEdition? {
        val key = overrideKeyFor(appId) ?: return null
        return parseEdition(prefs.getString(key, null))
    }

    fun setPreferredEditionOverride(appId: String, edition: AppEdition?) {
        val key = overrideKeyFor(appId) ?: return
        prefs.edit {
            if (edition == null) {
                remove(key)
            } else {
                putString(key, edition.name)
            }
        }
    }

    fun shouldRunScheduledCheck(nowMs: Long = System.currentTimeMillis()): Boolean {
        return updatePreferences.shouldRunScheduledCheck(nowMs)
    }

    private fun overrideKeyFor(appId: String): String? {
        val trimmed = appId.trim()
        if (trimmed.isEmpty() || !SAFE_APP_ID_REGEX.matches(trimmed)) {
            return null
        }
        return "$KEY_EDITION_OVERRIDE_PREFIX$trimmed"
    }

    private fun parseEdition(raw: String?): AppEdition? {
        if (raw.isNullOrBlank()) return null
        return AppEdition.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
    }

    companion object {
        const val PREFS_NAME = "pharos_suite_prefs"
        const val KEY_DEFAULT_EDITION = "default_edition"
        const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_EDITION_OVERRIDE_PREFIX = "edition_override_"
        private val SAFE_APP_ID_REGEX = Regex("^[A-Za-z0-9._-]+$")
    }
}
