package team.pharos.design.haptics

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

private const val TICK_DURATION_MS = 10L
private const val TICK_AMPLITUDE = 70
private const val CONFIRM_DURATION_MS = 16L
private const val CONFIRM_AMPLITUDE = 150
private const val DIAL_KEY_DURATION_MS = 12L
private const val DIAL_KEY_AMPLITUDE = 110
private const val DRAG_DETENT_DURATION_MS = 8L
private const val DRAG_DETENT_AMPLITUDE = 90

private val WARNING_TIMINGS_MS = longArrayOf(0L, 18L, 48L, 28L)
private val WARNING_AMPLITUDES = intArrayOf(0, 140, 0, 180)

/**
 * Tactile feedback controller backed by API 26+ [VibrationEffect] primitives.
 * Uses [VibratorManager] on Android 12+ and gracefully degrades on API 26-30,
 * ignoring missing vibrator hardware or absent `VIBRATE` permission.
 */
class PharosHaptics(
    context: Context,
    private val enabled: Boolean = true
) {
    private val vibrator: Vibrator? = runCatching {
        resolveVibrator(context.applicationContext ?: context)
    }.getOrNull()

    /** Subtle tick for selection changes, toggles, and segmented controls. */
    fun tick() {
        performEffect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            } else {
                VibrationEffect.createOneShot(TICK_DURATION_MS, TICK_AMPLITUDE)
            }
        }
    }

    /** Crisp confirmation pulse for committed actions and saved states. */
    fun confirm() {
        performEffect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            } else {
                VibrationEffect.createOneShot(CONFIRM_DURATION_MS, CONFIRM_AMPLITUDE)
            }
        }
    }

    /** Distinct double pulse for caution states, validation errors, or destructive confirmations. */
    fun warning() {
        performEffect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            } else {
                VibrationEffect.createWaveform(WARNING_TIMINGS_MS, WARNING_AMPLITUDES, -1)
            }
        }
    }

    /** Short, consistent detent tuned for keypad and dialer taps. */
    fun dialKey() {
        performEffect {
            VibrationEffect.createOneShot(DIAL_KEY_DURATION_MS, DIAL_KEY_AMPLITUDE)
        }
    }

    /** Light notch feedback for drag thresholds, alphabet scrubbers, and sliders. */
    fun dragDetent() {
        performEffect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            } else {
                VibrationEffect.createOneShot(DRAG_DETENT_DURATION_MS, DRAG_DETENT_AMPLITUDE)
            }
        }
    }

    // Apps declare VIBRATE; SecurityException is guarded by runCatching below.
    @SuppressLint("MissingPermission")
    private inline fun performEffect(effectProvider: () -> VibrationEffect) {
        if (!enabled) return
        val target = vibrator ?: return
        runCatching {
            if (target.hasVibrator()) {
                target.vibrate(effectProvider())
            }
        }
    }
}

private fun resolveVibrator(context: Context): Vibrator? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
}

/**
 * Composition local providing a theme-scoped [PharosHaptics] instance.
 * When non-null, bare [rememberPharosHaptics] calls reuse this instance.
 */
val LocalPharosHaptics = staticCompositionLocalOf<PharosHaptics?> { null }

/**
 * Returns the current [LocalPharosHaptics] instance when [enabled] is null and one is provided,
 * or remembers a [PharosHaptics] instance bound to the application context.
 */
@Composable
fun rememberPharosHaptics(enabled: Boolean? = null): PharosHaptics {
    val provided = LocalPharosHaptics.current
    if (enabled == null && provided != null) {
        return provided
    }
    val effectiveEnabled = enabled ?: true
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    return remember(appContext, effectiveEnabled) {
        PharosHaptics(context = appContext, enabled = effectiveEnabled)
    }
}
