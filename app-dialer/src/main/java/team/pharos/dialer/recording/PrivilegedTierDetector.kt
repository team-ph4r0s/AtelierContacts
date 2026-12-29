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

internal enum class RecordingTierAvailability {
    READY,
    BRIDGE_NOT_BUNDLED,
    NOT_DETECTED,
    PERMISSION_NEEDED,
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
        val appContext = context.applicationContext ?: context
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
    ): RecordingTier {
        val verifiedFallback = resolveBestTier(
            tier2BridgeBundled = capabilities.tier2BridgeBundled,
            tier2ShizukuInstalled = capabilities.tier2ShizukuInstalled,
            tier2ShizukuPermissionGranted = capabilities.tier2ShizukuPermissionGranted,
            tier3CaptureAudioOutputGranted = capabilities.tier3CaptureAudioOutputGranted
        )
        return when (preferred) {
            RecordingTier.TIER_3_ROOT_VOICE_CALL -> {
                if (capabilities.tier3CaptureAudioOutputGranted) {
                    RecordingTier.TIER_3_ROOT_VOICE_CALL
                } else {
                    verifiedFallback
                }
            }
            RecordingTier.TIER_2_SHIZUKU -> {
                if (capabilities.tier2BridgeBundled &&
                    capabilities.tier2ShizukuInstalled &&
                    capabilities.tier2ShizukuPermissionGranted
                ) {
                    RecordingTier.TIER_2_SHIZUKU
                } else {
                    verifiedFallback
                }
            }
            RecordingTier.TIER_1_NATIVE -> RecordingTier.TIER_1_NATIVE
        }
    }

    internal fun resolveTierAvailability(
        tier: RecordingTier,
        shizukuBridgeBundled: Boolean = SHIZUKU_BRIDGE_BUNDLED,
        hasShizuku: Boolean = false,
        hasRoot: Boolean = false,
        hasMicPermission: Boolean = true,
        shizukuPermissionGranted: Boolean = false,
        captureAudioOutputGranted: Boolean = false
    ): RecordingTierAvailability = when (tier) {
        RecordingTier.TIER_1_NATIVE -> {
            if (hasMicPermission) {
                RecordingTierAvailability.READY
            } else {
                RecordingTierAvailability.PERMISSION_NEEDED
            }
        }
        RecordingTier.TIER_2_SHIZUKU -> when {
            !shizukuBridgeBundled -> RecordingTierAvailability.BRIDGE_NOT_BUNDLED
            !hasShizuku -> RecordingTierAvailability.NOT_DETECTED
            shizukuPermissionGranted -> RecordingTierAvailability.READY
            else -> RecordingTierAvailability.PERMISSION_NEEDED
        }
        RecordingTier.TIER_3_ROOT_VOICE_CALL -> when {
            captureAudioOutputGranted -> RecordingTierAvailability.READY
            hasRoot -> RecordingTierAvailability.PERMISSION_NEEDED
            else -> RecordingTierAvailability.UNAVAILABLE
        }
    }

    internal fun resolveTierAvailability(
        tier: RecordingTier,
        capabilities: TierCapabilities
    ): RecordingTierAvailability = resolveTierAvailability(
        tier = tier,
        shizukuBridgeBundled = capabilities.tier2BridgeBundled,
        hasShizuku = capabilities.tier2ShizukuInstalled,
        hasRoot = capabilities.tier3RootBinaryPresent,
        hasMicPermission = capabilities.tier1NativeAvailable,
        shizukuPermissionGranted = capabilities.tier2ShizukuPermissionGranted,
        captureAudioOutputGranted = capabilities.tier3CaptureAudioOutputGranted
    )

    internal fun describeTierStatusHonest(
        tier: RecordingTier,
        shizukuBridgeBundled: Boolean = SHIZUKU_BRIDGE_BUNDLED,
        hasShizuku: Boolean = false,
        hasRoot: Boolean = false,
        isRu: Boolean = false,
        hasMicPermission: Boolean = true,
        shizukuPermissionGranted: Boolean = false,
        captureAudioOutputGranted: Boolean = false
    ): String {
        val availability = resolveTierAvailability(
            tier = tier,
            shizukuBridgeBundled = shizukuBridgeBundled,
            hasShizuku = hasShizuku,
            hasRoot = hasRoot,
            hasMicPermission = hasMicPermission,
            shizukuPermissionGranted = shizukuPermissionGranted,
            captureAudioOutputGranted = captureAudioOutputGranted
        )
        return when (tier) {
            RecordingTier.TIER_1_NATIVE -> when (availability) {
                RecordingTierAvailability.READY -> if (isRu) {
                    "Стандартная запись через микрофон готова и работает без Root и Shizuku."
                } else {
                    "Standard microphone recording is ready and works without Root or Shizuku."
                }
                else -> if (isRu) {
                    "Для стандартной записи требуется доступ к микрофону; Root и Shizuku не нужны."
                } else {
                    "Microphone permission is needed for standard recording; Root and Shizuku are not required."
                }
            }
            RecordingTier.TIER_2_SHIZUKU -> when (availability) {
                RecordingTierAvailability.BRIDGE_NOT_BUNDLED -> if (hasShizuku) {
                    if (isRu) {
                        "Приложение Shizuku установлено, но подключение Shizuku не встроено в эту сборку. Стандартная запись работает без Root и Shizuku."
                    } else {
                        "Shizuku is installed, but the Shizuku bridge is not bundled in this build. Standard recording works without Root or Shizuku."
                    }
                } else {
                    if (isRu) {
                        "Shizuku не обнаружен; подключение Shizuku не встроено в эту сборку. Стандартная запись работает без Root и Shizuku."
                    } else {
                        "Shizuku is not detected, and the Shizuku bridge is not bundled in this build. Standard recording works without Root or Shizuku."
                    }
                }
                RecordingTierAvailability.NOT_DETECTED -> if (isRu) {
                    "Приложение Shizuku не обнаружено на устройстве. Стандартная запись работает без Root и Shizuku."
                } else {
                    "Shizuku is not detected on this device. Standard recording works without Root or Shizuku."
                }
                RecordingTierAvailability.PERMISSION_NEEDED -> if (isRu) {
                    "Приложение Shizuku обнаружено, но разрешение не выдано или служба не запущена. Стандартная запись работает без Root и Shizuku."
                } else {
                    "Shizuku is detected, but permission is not granted or the service is not running. Standard recording works without Root or Shizuku."
                }
                RecordingTierAvailability.READY -> if (isRu) {
                    "Мост Shizuku готов к работе. Стандартная запись также работает без Root и Shizuku."
                } else {
                    "Shizuku bridge is ready. Standard recording also works without Root or Shizuku."
                }
                RecordingTierAvailability.UNAVAILABLE -> if (isRu) {
                    "Режим Shizuku недоступен на этом устройстве. Стандартная запись работает без Root и Shizuku."
                } else {
                    "Shizuku mode is unavailable on this device. Standard recording works without Root or Shizuku."
                }
            }
            RecordingTier.TIER_3_ROOT_VOICE_CALL -> when (availability) {
                RecordingTierAvailability.READY -> if (isRu) {
                    "Запись линии через Root готова (разрешение на захват выдано). Стандартная запись также работает без Root и Shizuku."
                } else {
                    "Root voice call capture is ready (capture permission granted). Standard recording also works without Root or Shizuku."
                }
                RecordingTierAvailability.PERMISSION_NEEDED -> if (isRu) {
                    "Root обнаружен, но системное разрешение на захват линии не выдано. Стандартная запись работает без Root и Shizuku."
                } else {
                    "Root is detected, but system call-capture permission is not granted. Standard recording works without Root or Shizuku."
                }
                else -> if (isRu) {
                    "Root-доступ не обнаружен на этом устройстве. Стандартная запись работает без Root и Shizuku."
                } else {
                    "Root access is not available on this device. Standard recording works without Root or Shizuku."
                }
            }
        }
    }

    internal fun describeTierStatusHonest(
        tier: RecordingTier,
        capabilities: TierCapabilities,
        isRu: Boolean
    ): String = describeTierStatusHonest(
        tier = tier,
        shizukuBridgeBundled = capabilities.tier2BridgeBundled,
        hasShizuku = capabilities.tier2ShizukuInstalled,
        hasRoot = capabilities.tier3RootBinaryPresent,
        isRu = isRu,
        hasMicPermission = capabilities.tier1NativeAvailable,
        shizukuPermissionGranted = capabilities.tier2ShizukuPermissionGranted,
        captureAudioOutputGranted = capabilities.tier3CaptureAudioOutputGranted
    )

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

    internal fun resolveBestTier(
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
            if (tier1Native) "Tier 1 (standard mic): ready (works without Root or Shizuku)"
            else "Tier 1 (standard mic): microphone permission required (works without Root or Shizuku)"
        )
        parts.add(
            when (shizukuStatus) {
                ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED ->
                    "Tier 2 (Shizuku): installed (optional helper); bridge not bundled in this build"
                ShizukuBridgeStatus.NOT_INSTALLED ->
                    "Tier 2 (Shizuku): not detected (optional helper; bridge not bundled in this build)"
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

internal fun resolveTierAvailability(
    tier: RecordingTier,
    shizukuBridgeBundled: Boolean = PrivilegedTierDetector.SHIZUKU_BRIDGE_BUNDLED,
    hasShizuku: Boolean = false,
    hasRoot: Boolean = false,
    hasMicPermission: Boolean = true,
    shizukuPermissionGranted: Boolean = false,
    captureAudioOutputGranted: Boolean = false
): RecordingTierAvailability = PrivilegedTierDetector.resolveTierAvailability(
    tier = tier,
    shizukuBridgeBundled = shizukuBridgeBundled,
    hasShizuku = hasShizuku,
    hasRoot = hasRoot,
    hasMicPermission = hasMicPermission,
    shizukuPermissionGranted = shizukuPermissionGranted,
    captureAudioOutputGranted = captureAudioOutputGranted
)

internal fun resolveTierAvailability(
    tier: RecordingTier,
    capabilities: TierCapabilities
): RecordingTierAvailability = PrivilegedTierDetector.resolveTierAvailability(
    tier = tier,
    capabilities = capabilities
)

internal fun describeTierStatusHonest(
    tier: RecordingTier,
    shizukuBridgeBundled: Boolean = PrivilegedTierDetector.SHIZUKU_BRIDGE_BUNDLED,
    hasShizuku: Boolean = false,
    hasRoot: Boolean = false,
    isRu: Boolean = false,
    hasMicPermission: Boolean = true,
    shizukuPermissionGranted: Boolean = false,
    captureAudioOutputGranted: Boolean = false
): String = PrivilegedTierDetector.describeTierStatusHonest(
    tier = tier,
    shizukuBridgeBundled = shizukuBridgeBundled,
    hasShizuku = hasShizuku,
    hasRoot = hasRoot,
    isRu = isRu,
    hasMicPermission = hasMicPermission,
    shizukuPermissionGranted = shizukuPermissionGranted,
    captureAudioOutputGranted = captureAudioOutputGranted
)

internal fun describeTierStatusHonest(
    tier: RecordingTier,
    capabilities: TierCapabilities,
    isRu: Boolean
): String = PrivilegedTierDetector.describeTierStatusHonest(
    tier = tier,
    capabilities = capabilities,
    isRu = isRu
)
