package team.pharos.suite.catalog

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

data class InstalledAppStatus(
    val packageId: String,
    val isInstalled: Boolean,
    val versionName: String?,
    val versionCode: Long,
    val detectedEdition: AppEdition?,
    val isOfficialSignature: Boolean,
    val signerSha256Hex: String?,
)

object InstalledAppInspector {
    const val INTERNET_PERMISSION = "android.permission.INTERNET"

    private const val HEX_DIGITS = "0123456789abcdef"
    private val OFFICIAL_CERT_DIGEST_BYTES: ByteArray = hexToBytes(OFFICIAL_CERT_SHA256)

    fun inspect(context: Context, entry: SuiteAppEntry): InstalledAppStatus {
        val packageInfo = try {
            loadPackageInfo(context.packageManager, entry.packageId)
        } catch (_: PackageManager.NameNotFoundException) {
            return InstalledAppStatus(
                packageId = entry.packageId,
                isInstalled = false,
                versionName = null,
                versionCode = 0L,
                detectedEdition = null,
                isOfficialSignature = false,
                signerSha256Hex = null,
            )
        }

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }

        val singleSignerBytes = extractSingleActiveSignerBytes(packageInfo)
        val digest = singleSignerBytes?.let(::sha256Bytes)
        val signerHex = digest?.let(::toLowerHex)
        val isOfficial = digest != null && isPinnedCertDigest(digest, entry.pinnedCertSha256)
        val detectedEdition = detectEditionFromPermissions(
            requestedPermissions = packageInfo.requestedPermissions,
            supportsOfflineEdition = entry.supportsOfflineEdition,
            supportsStandardEdition = entry.supportsStandardEdition,
        )

        return InstalledAppStatus(
            packageId = entry.packageId,
            isInstalled = true,
            versionName = packageInfo.versionName,
            versionCode = versionCode,
            detectedEdition = detectedEdition,
            isOfficialSignature = isOfficial,
            signerSha256Hex = signerHex,
        )
    }

    fun inspectAll(
        context: Context,
        entries: List<SuiteAppEntry> = SuiteCatalog.ALL_WITH_HUB,
    ): Map<String, InstalledAppStatus> =
        entries.associate { entry -> entry.id to inspect(context, entry) }

    fun launchApp(context: Context, packageId: String): Boolean {
        val intent = try {
            context.packageManager.getLaunchIntentForPackage(packageId)
        } catch (_: SecurityException) {
            return false
        } ?: return false

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun isOfficialCertDigest(sha256Bytes: ByteArray): Boolean =
        MessageDigest.isEqual(sha256Bytes, OFFICIAL_CERT_DIGEST_BYTES)

    fun isPinnedCertDigest(sha256Bytes: ByteArray, pinnedCertSha256Hex: String): Boolean {
        if (pinnedCertSha256Hex.length != OFFICIAL_CERT_SHA256.length) return false
        val expectedBytes = try {
            hexToBytes(pinnedCertSha256Hex)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return MessageDigest.isEqual(sha256Bytes, expectedBytes)
    }

    fun detectEditionFromPermissions(
        requestedPermissions: Array<String>?,
        supportsOfflineEdition: Boolean,
        supportsStandardEdition: Boolean = true,
    ): AppEdition {
        if (supportsOfflineEdition && !supportsStandardEdition) {
            return AppEdition.OFFLINE
        }
        if (!supportsOfflineEdition) {
            return AppEdition.STANDARD
        }
        return if (requestedPermissions.orEmpty().contains(INTERNET_PERMISSION)) {
            AppEdition.STANDARD
        } else {
            AppEdition.OFFLINE
        }
    }

    fun sha256Hex(bytes: ByteArray): String = toLowerHex(sha256Bytes(bytes))

    private fun loadPackageInfo(packageManager: PackageManager, packageId: String): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNATURES
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageId, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageId, flags)
        }
    }

    private fun extractSingleActiveSignerBytes(packageInfo: PackageInfo): ByteArray? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo ?: return null
            if (signingInfo.hasMultipleSigners()) {
                return null
            }
            val signers = signingInfo.apkContentsSigners ?: return null
            if (signers.size != 1) null else signers[0].toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val signatures = packageInfo.signatures ?: return null
            if (signatures.size != 1) null else signatures[0].toByteArray()
        }
    }

    private fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun toLowerHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_DIGITS[value ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(chars)
    }

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Hex string must have even length" }
        return ByteArray(hex.length / 2) { index ->
            val high = Character.digit(hex[index * 2], 16)
            val low = Character.digit(hex[index * 2 + 1], 16)
            require(high >= 0 && low >= 0) { "Invalid hex character in digest" }
            ((high shl 4) or low).toByte()
        }
    }
}
