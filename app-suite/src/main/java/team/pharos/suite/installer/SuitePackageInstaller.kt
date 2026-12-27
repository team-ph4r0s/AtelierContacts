package team.pharos.suite.installer

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import team.pharos.suite.security.Sha256SumsParser

object SuitePackageInstaller {
    private const val STREAM_BUFFER_BYTES = 32 * 1024
    private const val NONCE_BYTES = 16
    private const val BASE_APK_NAME = "base.apk"

    private val PACKAGE_ID_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    private val secureRandom = SecureRandom()

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildInstallPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )
    }

    fun installVerifiedApk(
        context: Context,
        apkFile: File,
        expectedPackageId: String,
        expectedSha256Hex: String? = null,
    ): Int {
        require(PACKAGE_ID_REGEX.matches(expectedPackageId)) {
            "Invalid package identifier"
        }
        val canonicalFile = apkFile.canonicalFile
        require(canonicalFile.exists() && canonicalFile.isFile && canonicalFile.canRead()) {
            "Verified APK file is missing or unreadable"
        }

        val apkSize = canonicalFile.length()
        require(apkSize > 0L) {
            "Verified APK file is empty"
        }

        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(expectedPackageId)
            setSize(apkSize)
        }

        val sessionId = packageInstaller.createSession(params)
        var session: PackageInstaller.Session? = null
        var registered = false

        try {
            session = packageInstaller.openSession(sessionId)
            streamApkIntoSession(session, canonicalFile, apkSize, expectedSha256Hex)

            val nonce = generateNonce()
            SuiteInstallResultReceiver.registerSession(
                sessionId = sessionId,
                packageId = expectedPackageId,
                nonce = nonce,
                apkFile = canonicalFile,
            )
            registered = true

            val resultIntent = Intent(SuiteInstallResultReceiver.ACTION_INSTALL_RESULT).apply {
                component = ComponentName(context, SuiteInstallResultReceiver::class.java)
                `package` = context.packageName
                putExtra(SuiteInstallResultReceiver.EXTRA_NONCE, nonce)
            }

            val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            val pendingIntent = PendingIntent.getBroadcast(
                context,
                sessionId,
                resultIntent,
                pendingIntentFlags,
            )

            session.commit(pendingIntent.intentSender)
            return sessionId
        } catch (e: Exception) {
            if (registered) {
                SuiteInstallResultReceiver.unregisterAndCleanup(sessionId)
            }
            try {
                packageInstaller.abandonSession(sessionId)
            } catch (_: Exception) {
                // Best-effort session cleanup.
            }
            throw e
        } finally {
            try {
                session?.close()
            } catch (_: Exception) {
                // Best-effort stream cleanup.
            }
        }
    }

    private fun streamApkIntoSession(
        session: PackageInstaller.Session,
        apkFile: File,
        apkSize: Long,
        expectedSha256Hex: String?,
    ) {
        session.openWrite(BASE_APK_NAME, 0L, apkSize).use { out ->
            FileInputStream(apkFile).use { input ->
                streamWithDigestCheck(
                    input = input,
                    output = out,
                    expectedSha256Hex = expectedSha256Hex,
                )
            }
            session.fsync(out)
        }
    }

    internal fun streamWithDigestCheck(
        input: InputStream,
        output: OutputStream,
        expectedSha256Hex: String?,
    ): Long {
        val digest = if (expectedSha256Hex != null) MessageDigest.getInstance("SHA-256") else null
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var totalBytes = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest?.update(buffer, 0, read)
            output.write(buffer, 0, read)
            totalBytes += read
        }
        if (digest != null && expectedSha256Hex != null) {
            val actualDigest = digest.digest()
            if (!Sha256SumsParser.matchesConstantTime(expectedSha256Hex, actualDigest)) {
                throw SecurityException("APK SHA-256 changed before install commit")
            }
        }
        return totalBytes
    }

    private fun generateNonce(): String {
        val bytes = ByteArray(NONCE_BYTES)
        secureRandom.nextBytes(bytes)
        return Sha256SumsParser.encodeHexLower(bytes)
    }
}
