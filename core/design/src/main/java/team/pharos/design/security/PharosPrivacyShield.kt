package team.pharos.design.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import java.util.WeakHashMap

/**
 * Reference counter tracking independent boolean window flag holders per key.
 * [acquire] returns `true` only on the 0 -> 1 transition; [release] returns `true`
 * only on the 1 -> 0 transition and clamps at 0 on excess releases.
 */
class WindowFlagRefCounter<T>(
    private val counts: MutableMap<T, Int> = HashMap()
) {
    fun acquire(key: T): Boolean {
        val current = counts[key] ?: 0
        counts[key] = current + 1
        return current == 0
    }

    fun release(key: T): Boolean {
        val current = counts[key] ?: return false
        return if (current <= 1) {
            counts.remove(key)
            true
        } else {
            counts[key] = current - 1
            false
        }
    }

    fun count(key: T): Int = counts[key] ?: 0
}

/**
 * Coordinates [WindowManager.LayoutParams.FLAG_SECURE] across nested composables
 * sharing the same [Window] using a [WeakHashMap]-backed reference counter.
 */
object PharosPrivacyShieldController {
    private val lock = Any()
    private val refCounter = WindowFlagRefCounter<Window>(WeakHashMap())
    private val preExistingSecure = WeakHashMap<Window, Boolean>()

    fun acquire(window: Window) {
        synchronized(lock) {
            if (refCounter.acquire(window)) {
                val alreadySecure =
                    ((window.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) != 0
                preExistingSecure[window] = alreadySecure
                if (!alreadySecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
    }

    fun release(window: Window) {
        synchronized(lock) {
            if (refCounter.release(window)) {
                val wasExternallySecure = preExistingSecure.remove(window) == true
                if (!wasExternallySecure) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }
    }
}

/**
 * Holds [WindowManager.LayoutParams.FLAG_SECURE] on the enclosing dialog or activity [Window]
 * while composed and [enabled] is `true`, preventing screenshots and recents thumbnails.
 */
@Composable
fun PharosPrivacyShield(enabled: Boolean = true) {
    if (!enabled) return
    val view = LocalView.current
    if (view.isInEditMode) return

    DisposableEffect(view) {
        val window = generateSequence(view.parent) { it.parent }
            .firstNotNullOfOrNull { it as? DialogWindowProvider }
            ?.window
            ?: findActivityWindow(view.context)
        if (window != null) {
            PharosPrivacyShieldController.acquire(window)
        }
        onDispose {
            if (window != null) {
                PharosPrivacyShieldController.release(window)
            }
        }
    }
}

private tailrec fun findActivityWindow(context: Context): Window? = when (context) {
    is Activity -> context.window
    is ContextWrapper -> findActivityWindow(context.baseContext)
    else -> null
}
