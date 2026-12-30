package team.pharos.suite.security

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256
import team.pharos.suite.catalog.SuiteAppEntry

enum class VerificationFailureReason {
    MISSING_FILE,
    HASH_MISMATCH,
    INVALID_ARCHIVE,
    PACKAGE_MISMATCH,
    SIGNATURE_MISMATCH,
    MULTI_SIGNER_REJECTED,
    DOWNGRADE_REJECTED,
    OFFLINE_HAS_INTERNET,
}

sealed interface VerificationResult {
    data class Valid(
        val versionName: String,
        val versionCode: Long,
        val certSha256Hex: String,
        val edition: AppEdition,
    ) : VerificationResult

    data class Invalid(
        val reason: VerificationFailureReason,
        val detail: String = "",
    ) : VerificationResult
}

object ApkIntegrityVerifier {
    const val INTERNET_PERMISSION = "android.permission.INTERNET"
    const val ACCESS_NETWORK_STATE_PERMISSION = "android.permission.ACCESS_NETWORK_STATE"
    private const val HASH_BUFFER_BYTES = 32 * 1024

    fun validateArchivePolicy(
        expectedPackageId: String,
        actualPackageId: String?,
        expectedEdition: AppEdition,
        requestedPermissions: Array<String>?,
        archiveVersionCode: Long,
        installedVersionCode: Long,
        isEditionSwitch: Boolean,
        signerDigestsSha256: List<ByteArray>,
        pinnedCertHex: String = OFFICIAL_CERT_SHA256,
    ): VerificationFailureReason? {
        if (actualPackageId != expectedPackageId) {
            return VerificationFailureReason.PACKAGE_MISMATCH
        }

        if (signerDigestsSha256.isEmpty()) {
            return VerificationFailureReason.SIGNATURE_MISMATCH
        }
        if (signerDigestsSha256.size > 1) {
            return VerificationFailureReason.MULTI_SIGNER_REJECTED
        }

        val pinnedBytes = Sha256SumsParser.decodeSha256Hex(pinnedCertHex)
            ?: return VerificationFailureReason.SIGNATURE_MISMATCH
        val signerBytes = signerDigestsSha256[0]
        if (signerBytes.size != pinnedBytes.size || !MessageDigest.isEqual(pinnedBytes, signerBytes)) {
            return VerificationFailureReason.SIGNATURE_MISMATCH
        }

        if (installedVersionCode < 0L) {
            return VerificationFailureReason.DOWNGRADE_REJECTED
        }
        if (archiveVersionCode <= 0L) {
            return if (installedVersionCode > 0L) {
                VerificationFailureReason.DOWNGRADE_REJECTED
            } else {
                VerificationFailureReason.INVALID_ARCHIVE
            }
        }
        if (installedVersionCode > 0L) {
            val isDowngrade = archiveVersionCode < installedVersionCode
            val isSameVersionWithoutSwitch = archiveVersionCode == installedVersionCode && !isEditionSwitch
            if (isDowngrade || isSameVersionWithoutSwitch) {
                return VerificationFailureReason.DOWNGRADE_REJECTED
            }
        }

        if (expectedEdition == AppEdition.OFFLINE &&
            requestedPermissions.orEmpty().any {
                it == INTERNET_PERMISSION || it == ACCESS_NETWORK_STATE_PERMISSION
            }
        ) {
            return VerificationFailureReason.OFFLINE_HAS_INTERNET
        }

        return null
    }

    fun verifyApk(
        context: Context,
        apkFile: File,
        expectedSha256Hex: String,
        entry: SuiteAppEntry,
        expectedEdition: AppEdition,
        installedVersionCode: Long,
        isEditionSwitch: Boolean = false,
    ): VerificationResult {
        val canonicalFile = try {
            apkFile.canonicalFile
        } catch (_: IOException) {
            return VerificationResult.Invalid(
                VerificationFailureReason.MISSING_FILE,
                "APK path cannot be resolved",
            )
        }

        if (!canonicalFile.exists() || !canonicalFile.isFile || !canonicalFile.canRead()) {
            return VerificationResult.Invalid(
                VerificationFailureReason.MISSING_FILE,
                "APK file is missing or unreadable",
            )
        }

        val actualDigest = try {
            computeFileSha256(canonicalFile)
        } catch (e: IOException) {
            return VerificationResult.Invalid(
                VerificationFailureReason.MISSING_FILE,
                e.javaClass.simpleName,
            )
        }

        if (!Sha256SumsParser.matchesConstantTime(expectedSha256Hex, actualDigest)) {
            return VerificationResult.Invalid(
                VerificationFailureReason.HASH_MISMATCH,
                "APK SHA-256 does not match signed release checksum",
            )
        }

        val packageInfo = try {
            readArchivePackageInfo(context.packageManager, canonicalFile.absolutePath)
        } catch (_: Exception) {
            return VerificationResult.Invalid(
                VerificationFailureReason.INVALID_ARCHIVE,
                "Failed to parse APK archive",
            )
        } ?: return VerificationResult.Invalid(
            VerificationFailureReason.INVALID_ARCHIVE,
            "APK archive metadata is missing",
        )

        if (packageInfo.applicationInfo == null) {
            return VerificationResult.Invalid(
                VerificationFailureReason.INVALID_ARCHIVE,
                "APK archive has no application metadata",
            )
        }

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }

        val signerDigests = extractSignerDigestsSha256(packageInfo)
        val failure = validateArchivePolicy(
            expectedPackageId = entry.packageId,
            actualPackageId = packageInfo.packageName,
            expectedEdition = expectedEdition,
            requestedPermissions = packageInfo.requestedPermissions,
            archiveVersionCode = archiveVersionCode,
            installedVersionCode = installedVersionCode,
            isEditionSwitch = isEditionSwitch,
            signerDigestsSha256 = signerDigests,
            pinnedCertHex = entry.pinnedCertSha256,
        )
        if (failure != null) {
            return VerificationResult.Invalid(failure, "Policy check failed: ${failure.name}")
        }

        return VerificationResult.Valid(
            versionName = packageInfo.versionName.orEmpty(),
            versionCode = archiveVersionCode,
            certSha256Hex = Sha256SumsParser.encodeHexLower(signerDigests[0]),
            edition = expectedEdition,
        )
    }

    private fun computeFileSha256(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(HASH_BUFFER_BYTES)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest()
    }

    private fun readArchivePackageInfo(packageManager: PackageManager, archivePath: String): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flags = PackageManager.PackageInfoFlags.of(
                (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS).toLong()
            )
            packageManager.getPackageArchiveInfo(archivePath, flags)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            packageManager.getPackageArchiveInfo(
                archivePath,
                PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS,
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageArchiveInfo(
                archivePath,
                PackageManager.GET_SIGNATURES or PackageManager.GET_PERMISSIONS,
            )
        }
    }

    private fun extractSignerDigestsSha256(packageInfo: PackageInfo): List<ByteArray> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo ?: return emptyList()
            signingInfo.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures
        } ?: return emptyList()

        if (signatures.isEmpty()) return emptyList()
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        }
    }
}
