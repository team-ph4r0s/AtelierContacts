package team.pharos.suite.installer

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import team.pharos.suite.security.SuiteDownloadClient

enum class InstallResultStatus {
    SUCCESS,
    PENDING_USER_ACTION,
    CANCELLED,
    FAILED,
    FAILED_INCOMPATIBLE,
    FAILED_STORAGE,
    FAILED_INVALID,
    FAILED_CONFLICT,
}

data class InstallResultEvent(
    val sessionId: Int,
    val packageId: String,
    val status: InstallResultStatus,
    val message: String = "",
)

class SuiteInstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_RESULT) return

        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (sessionId < 0) return

        val session = expectedSessions[sessionId] ?: return
        val receivedNonce = intent.getStringExtra(EXTRA_NONCE)
        if (!isValidNonce(session.nonce, receivedNonce)) {
            return
        }

        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            .orEmpty()
            .take(MAX_STATUS_MESSAGE_LENGTH)

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            handlePendingUserAction(context, sessionId, session, intent, statusMessage)
            return
        }

        val removed = expectedSessions.remove(sessionId) ?: return
        val allowedDir = removed.allowedDir ?: File(context.cacheDir, SuiteDownloadClient.DOWNLOAD_SUBDIR)
        deleteApkQuietly(removed.apkFile, allowedDir)
        _results.tryEmit(
            InstallResultEvent(
                sessionId = sessionId,
                packageId = removed.packageId,
                status = mapTerminalStatus(status),
                message = statusMessage,
            )
        )
    }

    private fun handlePendingUserAction(
        context: Context,
        sessionId: Int,
        session: ExpectedSession,
        intent: Intent,
        statusMessage: String,
    ) {
        val confirmIntent = extractConfirmIntent(intent)
        val allowedDir = session.allowedDir ?: File(context.cacheDir, SuiteDownloadClient.DOWNLOAD_SUBDIR)
        val verifiedComponent = if (confirmIntent != null) {
            resolveSafeConfirmComponent(confirmIntent, context)
        } else {
            null
        }
        if (confirmIntent == null || verifiedComponent == null) {
            if (expectedSessions.remove(sessionId, session)) {
                deleteApkQuietly(session.apkFile, allowedDir)
                _results.tryEmit(
                    InstallResultEvent(
                        sessionId = sessionId,
                        packageId = session.packageId,
                        status = InstallResultStatus.FAILED,
                        message = "Blocked unsafe install confirmation intent",
                    )
                )
            }
            return
        }

        val launched = try {
            val sanitizedIntent = Intent(confirmIntent).apply {
                component = verifiedComponent
                `package` = verifiedComponent.packageName
                selector = null
                clipData = null
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(sanitizedIntent)
            true
        } catch (_: Exception) {
            false
        }

        if (launched) {
            _results.tryEmit(
                InstallResultEvent(
                    sessionId = sessionId,
                    packageId = session.packageId,
                    status = InstallResultStatus.PENDING_USER_ACTION,
                    message = statusMessage,
                )
            )
        } else if (expectedSessions.remove(sessionId, session)) {
            deleteApkQuietly(session.apkFile, allowedDir)
            _results.tryEmit(
                InstallResultEvent(
                    sessionId = sessionId,
                    packageId = session.packageId,
                    status = InstallResultStatus.FAILED,
                    message = "Unable to open system install confirmation",
                )
            )
        }
    }

    private fun extractConfirmIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
        }
    }

    private fun mapTerminalStatus(status: Int): InstallResultStatus = when (status) {
        PackageInstaller.STATUS_SUCCESS -> InstallResultStatus.SUCCESS
        PackageInstaller.STATUS_FAILURE_ABORTED -> InstallResultStatus.CANCELLED
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallResultStatus.FAILED_INCOMPATIBLE
        PackageInstaller.STATUS_FAILURE_STORAGE -> InstallResultStatus.FAILED_STORAGE
        PackageInstaller.STATUS_FAILURE_INVALID -> InstallResultStatus.FAILED_INVALID
        PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallResultStatus.FAILED_CONFLICT
        else -> InstallResultStatus.FAILED
    }

    data class ExpectedSession(
        val packageId: String,
        val nonce: String,
        val apkFile: File?,
        val allowedDir: File? = null,
    )

    companion object {
        const val ACTION_INSTALL_RESULT = "team.pharos.suite.action.INSTALL_RESULT"
        const val EXTRA_NONCE = "team.pharos.suite.extra.INSTALL_NONCE"

        private const val MAX_STATUS_MESSAGE_LENGTH = 240
        private val NONCE_128_HEX_REGEX = Regex("^[0-9a-f]{32}$")
        private val ALLOWED_INSTALLER_ACTIONS: Set<String> = setOf(
            "android.content.pm.action.CONFIRM_INSTALL",
            "android.content.pm.action.CONFIRM_PERMISSIONS",
        )
        private val ALLOWED_CONFIRM_SCHEMES: Set<String> = setOf("package", "session")
        private const val URI_GRANT_FLAGS_MASK: Int =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        private val TRUSTED_INSTALLER_PACKAGES: Set<String> = setOf(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
        )

        private val expectedSessions = ConcurrentHashMap<Int, ExpectedSession>()
        private val _results = MutableSharedFlow<InstallResultEvent>(extraBufferCapacity = 16)
        val results: SharedFlow<InstallResultEvent> = _results.asSharedFlow()

        fun registerSession(
            sessionId: Int,
            packageId: String,
            nonce: String,
            apkFile: File,
            allowedDir: File? = null,
        ) {
            require(NONCE_128_HEX_REGEX.matches(nonce)) {
                "Install nonce must be 128-bit lowercase hex"
            }
            expectedSessions[sessionId] = ExpectedSession(
                packageId = packageId,
                nonce = nonce,
                apkFile = apkFile,
                allowedDir = allowedDir,
            )
        }

        fun unregisterAndCleanup(sessionId: Int) {
            val removed = expectedSessions.remove(sessionId) ?: return
            deleteApkQuietly(removed.apkFile, removed.allowedDir)
        }

        fun isValidNonce(expectedNonce: String?, actualNonce: String?): Boolean {
            if (expectedNonce.isNullOrEmpty() || actualNonce.isNullOrEmpty()) return false
            if (!NONCE_128_HEX_REGEX.matches(expectedNonce) || !NONCE_128_HEX_REGEX.matches(actualNonce)) {
                return false
            }
            val expectedBytes = expectedNonce.toByteArray(Charsets.UTF_8)
            val actualBytes = actualNonce.toByteArray(Charsets.UTF_8)
            return MessageDigest.isEqual(expectedBytes, actualBytes)
        }

        internal fun evaluateConfirmIntentPolicy(
            action: String?,
            dataScheme: String?,
            componentPackage: String?,
            hasSelector: Boolean,
            hasClipData: Boolean,
            flags: Int,
            requireTrustedPackageWithoutContext: Boolean = true,
        ): Boolean {
            if (action !in ALLOWED_INSTALLER_ACTIONS) return false
            if (hasSelector || hasClipData) return false
            if ((flags and URI_GRANT_FLAGS_MASK) != 0) return false
            if (dataScheme != null && dataScheme.lowercase(Locale.ROOT) !in ALLOWED_CONFIRM_SCHEMES) {
                return false
            }
            if (requireTrustedPackageWithoutContext && componentPackage != null &&
                componentPackage !in TRUSTED_INSTALLER_PACKAGES
            ) {
                return false
            }
            return true
        }

        internal fun isSafeConfirmIntent(confirmIntent: Intent?, context: Context? = null): Boolean {
            if (confirmIntent == null) return false
            if (context != null) {
                return resolveSafeConfirmComponent(confirmIntent, context) != null
            }
            val explicitComponent = confirmIntent.component
            return evaluateConfirmIntentPolicy(
                action = confirmIntent.action,
                dataScheme = confirmIntent.data?.scheme,
                componentPackage = explicitComponent?.packageName,
                hasSelector = confirmIntent.selector != null,
                hasClipData = confirmIntent.clipData != null,
                flags = confirmIntent.flags,
                requireTrustedPackageWithoutContext = true,
            )
        }

        private fun resolveSafeConfirmComponent(confirmIntent: Intent, context: Context): ComponentName? {
            val explicitComponent = confirmIntent.component
            val policyOk = evaluateConfirmIntentPolicy(
                action = confirmIntent.action,
                dataScheme = confirmIntent.data?.scheme,
                componentPackage = explicitComponent?.packageName,
                hasSelector = confirmIntent.selector != null,
                hasClipData = confirmIntent.clipData != null,
                flags = confirmIntent.flags,
                requireTrustedPackageWithoutContext = false,
            )
            if (!policyOk) return null
            if (explicitComponent != null && explicitComponent.packageName == context.packageName) {
                return null
            }
            val resolved = try {
                context.packageManager.resolveActivity(
                    confirmIntent,
                    PackageManager.MATCH_SYSTEM_ONLY,
                )
            } catch (_: Exception) {
                return null
            } ?: return null
            val activityInfo = resolved.activityInfo ?: return null
            val appInfo = activityInfo.applicationInfo ?: return null
            if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0) return null
            if (activityInfo.packageName == context.packageName) return null
            if (activityInfo.packageName.isNullOrBlank() || activityInfo.name.isNullOrBlank()) return null
            if (explicitComponent != null && explicitComponent.packageName != activityInfo.packageName) {
                return null
            }
            return ComponentName(activityInfo.packageName, activityInfo.name)
        }

        internal fun isFileContainedInDir(allowedDir: File, targetFile: File): Boolean {
            return try {
                if (Files.isSymbolicLink(targetFile.toPath())) return false
                val canonicalDir = allowedDir.canonicalFile
                val canonicalTarget = targetFile.canonicalFile
                val dirPrefix = canonicalDir.path.let {
                    if (it.endsWith(File.separator)) it else it + File.separator
                }
                canonicalTarget.path.startsWith(dirPrefix)
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }

        private fun deleteApkQuietly(apkFile: File?, allowedDir: File?) {
            if (apkFile == null) return
            if (allowedDir != null && !isFileContainedInDir(allowedDir, apkFile)) return
            try {
                if (!Files.isSymbolicLink(apkFile.toPath()) && apkFile.exists()) {
                    apkFile.delete()
                }
            } catch (_: SecurityException) {
                // Ignore cleanup failure for non-accessible temp file.
            }
        }
    }
}
