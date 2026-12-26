package team.pharos.dialer.recording

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.File

enum class ShizukuBridgeStatus {
    NOT_INSTALLED,
    INSTALLED_BRIDGE_NOT_BUNDLED
}

enum class RootCaptureStatus {
    CAPTURE_PERMISSION_GRANTED,
    ROOT_BINARY_NO_PERMISSION,
    UNAVAILABLE
}

data class TierCapabilities(
    val tier1NativeAvailable: Boolean,
    val tier2ShizukuInstalled: Boolean,
    val tier2ShizukuPermissionGranted: Boolean,
    val tier3CaptureAudioOutputGranted: Boolean,
    val tier3RootBinaryPresent: Boolean,
    val bestAvailableTier: RecordingTier,
    val detailSummary: String,
    val tier2BridgeBundled: Boolean = false,
    val shizukuStatus: ShizukuBridgeStatus = if (tier2ShizukuInstalled) {
        ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED
    } else {
        ShizukuBridgeStatus.NOT_INSTALLED
    },
    val rootCaptureStatus: RootCaptureStatus = when {
        tier3CaptureAudioOutputGranted -> RootCaptureStatus.CAPTURE_PERMISSION_GRANTED
        tier3RootBinaryPresent -> RootCaptureStatus.ROOT_BINARY_NO_PERMISSION
        else -> RootCaptureStatus.UNAVAILABLE
    }
)

object PrivilegedTierDetector {
    const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
    const val SHIZUKU_BRIDGE_BUNDLED = false
    private const val PERMISSION_CAPTURE_AUDIO_OUTPUT = "android.permission.CAPTURE_AUDIO_OUTPUT"

    private val STANDARD_SU_PATHS = listOf(
        "/system/xbin/su",
        "/system/bin/su",
        "/sbin/su"
    )

    fun detect(context: Context): TierCapabilities {
        val appContext = context.applicationContext
        val tier1Native = hasPermission(appContext, Manifest.permission.RECORD_AUDIO)
        val tier2Installed = isPackageInstalled(appContext, SHIZUKU_PACKAGE_NAME)
        val tier2BridgeBundled = SHIZUKU_BRIDGE_BUNDLED
        // Standard build does not bundle a Shizuku SDK/binder bridge, so permission cannot be requested or granted.
        val tier2PermissionGranted = false
        val tier3CaptureGranted = hasPermission(appContext, PERMISSION_CAPTURE_AUDIO_OUTPUT)
        val tier3RootPresent = hasStandardSuBinary()

        val shizukuStatus = resolveShizukuStatus(
            tier2Installed = tier2Installed,
            tier2BridgeBundled = tier2BridgeBundled
        )
        val rootCaptureStatus = resolveRootCaptureStatus(
            tier3CaptureGranted = tier3CaptureGranted,
            tier3RootPresent = tier3RootPresent
        )

        val bestTier = resolveBestTier(
            tier2BridgeBundled = tier2BridgeBundled,
            tier2ShizukuInstalled = tier2Installed,
            tier2ShizukuPermissionGranted = tier2PermissionGranted,
            tier3CaptureAudioOutputGranted = tier3CaptureGranted
        )

        val summary = buildSummary(
            tier1Native = tier1Native,
            shizukuStatus = shizukuStatus,
            rootCaptureStatus = rootCaptureStatus
        )

        return TierCapabilities(
            tier1NativeAvailable = tier1Native,
            tier2ShizukuInstalled = tier2Installed,
            tier2ShizukuPermissionGranted = tier2PermissionGranted,
            tier3CaptureAudioOutputGranted = tier3CaptureGranted,
            tier3RootBinaryPresent = tier3RootPresent,
            bestAvailableTier = bestTier,
            detailSummary = summary,
            tier2BridgeBundled = tier2BridgeBundled,
            shizukuStatus = shizukuStatus,
            rootCaptureStatus = rootCaptureStatus
        )
    }

    fun recommendedAudioSource(tier: RecordingTier): Int = when (tier) {
        RecordingTier.TIER_3_ROOT_VOICE_CALL -> MediaRecorder.AudioSource.VOICE_CALL
        RecordingTier.TIER_2_SHIZUKU,
        RecordingTier.TIER_1_NATIVE -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
    }

    internal fun resolveEffectiveTier(
        preferred: RecordingTier,
        capabilities: TierCapabilities
    ): RecordingTier = when (preferred) {
        RecordingTier.TIER_3_ROOT_VOICE_CALL -> {
            if (capabilities.tier3CaptureAudioOutputGranted) {
                RecordingTier.TIER_3_ROOT_VOICE_CALL
            } else {
                capabilities.bestAvailableTier
            }
        }
        RecordingTier.TIER_2_SHIZUKU -> {
            if (capabilities.tier2BridgeBundled &&
                capabilities.tier2ShizukuInstalled &&
                capabilities.tier2ShizukuPermissionGranted
            ) {
                RecordingTier.TIER_2_SHIZUKU
            } else {
                capabilities.bestAvailableTier
            }
        }
        RecordingTier.TIER_1_NATIVE -> RecordingTier.TIER_1_NATIVE
    }

    internal fun resolveShizukuStatus(
        tier2Installed: Boolean,
        tier2BridgeBundled: Boolean = SHIZUKU_BRIDGE_BUNDLED
    ): ShizukuBridgeStatus = when {
        !tier2Installed -> ShizukuBridgeStatus.NOT_INSTALLED
        !tier2BridgeBundled -> ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED
        else -> ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED
    }

    internal fun resolveRootCaptureStatus(
        tier3CaptureGranted: Boolean,
        tier3RootPresent: Boolean
    ): RootCaptureStatus = when {
        tier3CaptureGranted -> RootCaptureStatus.CAPTURE_PERMISSION_GRANTED
        tier3RootPresent -> RootCaptureStatus.ROOT_BINARY_NO_PERMISSION
        else -> RootCaptureStatus.UNAVAILABLE
    }

    private fun resolveBestTier(
        tier2BridgeBundled: Boolean,
        tier2ShizukuInstalled: Boolean,
        tier2ShizukuPermissionGranted: Boolean,
        tier3CaptureAudioOutputGranted: Boolean
    ): RecordingTier = when {
        tier3CaptureAudioOutputGranted -> RecordingTier.TIER_3_ROOT_VOICE_CALL
        tier2BridgeBundled && tier2ShizukuInstalled && tier2ShizukuPermissionGranted ->
            RecordingTier.TIER_2_SHIZUKU
        else -> RecordingTier.TIER_1_NATIVE
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        runCatching {
            ContextCompat.checkSelfPermission(context, permission) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    private fun isPackageInstalled(context: Context, packageName: String): Boolean =
        runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)

    private fun hasStandardSuBinary(): Boolean =
        STANDARD_SU_PATHS.any { path ->
            runCatching {
                val candidate = File(path)
                candidate.exists() && candidate.isFile
            }.getOrDefault(false)
        }

    private fun buildSummary(
        tier1Native: Boolean,
        shizukuStatus: ShizukuBridgeStatus,
        rootCaptureStatus: RootCaptureStatus
    ): String {
        val parts = ArrayList<String>(3)
        parts.add(
            if (tier1Native) "Tier 1 (native mic): ready"
            else "Tier 1 (native mic): microphone permission required"
        )
        parts.add(
            when (shizukuStatus) {
                ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED ->
                    "Tier 2 (Shizuku): installed (optional helper); bridge not bundled in standard build"
                ShizukuBridgeStatus.NOT_INSTALLED ->
                    "Tier 2 (Shizuku): not installed (optional helper; bridge not bundled in standard build)"
            }
        )
        parts.add(
            when (rootCaptureStatus) {
                RootCaptureStatus.CAPTURE_PERMISSION_GRANTED ->
                    "Tier 3 (VOICE_CALL): CAPTURE_AUDIO_OUTPUT granted"
                RootCaptureStatus.ROOT_BINARY_NO_PERMISSION ->
                    "Tier 3 (VOICE_CALL): su binary detected, CAPTURE_AUDIO_OUTPUT not granted"
                RootCaptureStatus.UNAVAILABLE ->
                    "Tier 3 (VOICE_CALL): unavailable"
            }
        )
        return parts.joinToString("; ")
    }
}
