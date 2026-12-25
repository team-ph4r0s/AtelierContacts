package team.pharos.dialer.recording

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.File

data class TierCapabilities(
    val tier1NativeAvailable: Boolean,
    val tier2ShizukuInstalled: Boolean,
    val tier2ShizukuPermissionGranted: Boolean,
    val tier3CaptureAudioOutputGranted: Boolean,
    val tier3RootBinaryPresent: Boolean,
    val bestAvailableTier: RecordingTier,
    val detailSummary: String
)

object PrivilegedTierDetector {
    const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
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
        // Honest status reporting without bundling a third-party Shizuku SDK dependency.
        val tier2PermissionGranted = false
        val tier3CaptureGranted = hasPermission(appContext, PERMISSION_CAPTURE_AUDIO_OUTPUT)
        val tier3RootPresent = hasStandardSuBinary()

        val bestTier = resolveBestTier(
            tier2ShizukuInstalled = tier2Installed,
            tier2ShizukuPermissionGranted = tier2PermissionGranted,
            tier3CaptureAudioOutputGranted = tier3CaptureGranted
        )

        val summary = buildSummary(
            tier1Native = tier1Native,
            tier2Installed = tier2Installed,
            tier2PermissionGranted = tier2PermissionGranted,
            tier3CaptureGranted = tier3CaptureGranted,
            tier3RootPresent = tier3RootPresent
        )

        return TierCapabilities(
            tier1NativeAvailable = tier1Native,
            tier2ShizukuInstalled = tier2Installed,
            tier2ShizukuPermissionGranted = tier2PermissionGranted,
            tier3CaptureAudioOutputGranted = tier3CaptureGranted,
            tier3RootBinaryPresent = tier3RootPresent,
            bestAvailableTier = bestTier,
            detailSummary = summary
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
            if (capabilities.tier2ShizukuInstalled && capabilities.tier2ShizukuPermissionGranted) {
                RecordingTier.TIER_2_SHIZUKU
            } else {
                capabilities.bestAvailableTier
            }
        }
        RecordingTier.TIER_1_NATIVE -> RecordingTier.TIER_1_NATIVE
    }

    private fun resolveBestTier(
        tier2ShizukuInstalled: Boolean,
        tier2ShizukuPermissionGranted: Boolean,
        tier3CaptureAudioOutputGranted: Boolean
    ): RecordingTier = when {
        tier3CaptureAudioOutputGranted -> RecordingTier.TIER_3_ROOT_VOICE_CALL
        tier2ShizukuInstalled && tier2ShizukuPermissionGranted -> RecordingTier.TIER_2_SHIZUKU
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
        tier2Installed: Boolean,
        tier2PermissionGranted: Boolean,
        tier3CaptureGranted: Boolean,
        tier3RootPresent: Boolean
    ): String {
        val parts = ArrayList<String>(3)
        parts.add(
            if (tier1Native) "Tier 1 (native mic): ready"
            else "Tier 1 (native mic): microphone permission required"
        )
        parts.add(
            when {
                tier2Installed && tier2PermissionGranted -> "Tier 2 (Shizuku): authorized"
                tier2Installed -> "Tier 2 (Shizuku): installed, bridge authorization unavailable"
                else -> "Tier 2 (Shizuku): not installed"
            }
        )
        parts.add(
            when {
                tier3CaptureGranted -> "Tier 3 (VOICE_CALL): CAPTURE_AUDIO_OUTPUT granted"
                tier3RootPresent -> "Tier 3 (VOICE_CALL): su binary detected, privilege not granted"
                else -> "Tier 3 (VOICE_CALL): unavailable"
            }
        )
        return parts.joinToString("; ")
    }
}
