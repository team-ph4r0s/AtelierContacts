package team.pharos.suite.installer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Dynamic receiver listening for install, replace, and removal broadcasts
 * strictly scoped to `team.pharos.*` packages.
 */
class PackageChangeReceiver(
    private val onPharosPackageChanged: (packageName: String) -> Unit
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        if (action == Intent.ACTION_PACKAGE_REMOVED &&
            intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
        ) {
            return
        }

        val packageName = intent.data?.schemeSpecificPart?.trim().orEmpty()
        if (!packageName.startsWith(PHAROS_PACKAGE_PREFIX)) return

        onPharosPackageChanged(packageName)
    }

    fun register(context: Context) {
        val appContext = context.applicationContext ?: context
        val filter = createIntentFilter()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.registerReceiver(
                appContext,
                this,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(this, filter)
        }
    }

    fun unregister(context: Context) {
        val appContext = context.applicationContext ?: context
        try {
            appContext.unregisterReceiver(this)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered or never registered.
        }
    }

    companion object {
        const val PHAROS_PACKAGE_PREFIX = "team.pharos."

        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_REPLACED
        )

        fun createIntentFilter(): IntentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
    }
}
