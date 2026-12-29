package team.pharos.design.tokens

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val DEFAULT_ANIMATOR_DURATION_SCALE = 1f

/**
 * Shared 120Hz motion timing, easing, spring tokens, and reduced-motion helpers
 * for Pharos transitions.
 */
object PharosMotion {
    const val TAB_FADE_IN_MS = 140
    const val TAB_FADE_OUT_MS = 90
    const val OVERLAY_ENTER_MS = 200
    const val OVERLAY_EXIT_MS = 150
    const val PILL_SPRING_DAMPING = 0.78f
    const val PILL_SPRING_STIFFNESS = 520f
    const val PRESS_SCALE_TARGET = 0.985f
    const val TAB_SLIDE_DIVISOR = 48

    val standardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val exitEasing: Easing = FastOutLinearInEasing

    val pillSpring: SpringSpec<Float> = spring(
        dampingRatio = PILL_SPRING_DAMPING,
        stiffness = PILL_SPRING_STIFFNESS
    )

    val pillDpSpring: SpringSpec<Dp> = spring(
        dampingRatio = PILL_SPRING_DAMPING,
        stiffness = PILL_SPRING_STIFFNESS,
        visibilityThreshold = 0.1.dp
    )

    val contentSpring: SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    val instantFloatSpec: FiniteAnimationSpec<Float> = snap()
    val instantDpSpec: FiniteAnimationSpec<Dp> = snap()
    val instantColorSpec: FiniteAnimationSpec<Color> = snap()

    /**
     * Pure-JVM check for whether the Android animator duration scale indicates reduced motion.
     * Values at or below `0f` disable animations; `NaN` or positive scales keep motion active.
     */
    fun shouldReduceMotion(animatorDurationScale: Float): Boolean =
        !animatorDurationScale.isNaN() && animatorDurationScale <= 0f

    /**
     * Resolves an animation duration in milliseconds, collapsing to `0` under reduced motion.
     */
    fun effectiveDurationMs(durationMs: Int, reducedMotion: Boolean): Int =
        if (reducedMotion) 0 else durationMs.coerceAtLeast(0)

    /**
     * Returns [instantFloatSpec] when [reducedMotion] is enabled, avoiding per-call allocations.
     */
    fun floatSpec(
        spec: FiniteAnimationSpec<Float>,
        reducedMotion: Boolean
    ): FiniteAnimationSpec<Float> = if (reducedMotion) instantFloatSpec else spec

    /**
     * Returns [instantDpSpec] when [reducedMotion] is enabled, avoiding per-call allocations.
     */
    fun dpSpec(
        spec: FiniteAnimationSpec<Dp>,
        reducedMotion: Boolean
    ): FiniteAnimationSpec<Dp> = if (reducedMotion) instantDpSpec else spec

    /**
     * Returns [instantColorSpec] when [reducedMotion] is enabled, avoiding per-call allocations.
     */
    fun colorSpec(
        spec: FiniteAnimationSpec<Color>,
        reducedMotion: Boolean
    ): FiniteAnimationSpec<Color> = if (reducedMotion) instantColorSpec else spec

    /**
     * Returns an instant `snap()` spec when [reducedMotion] is enabled, or [spec] otherwise.
     */
    fun <T> animationSpec(
        spec: FiniteAnimationSpec<T>,
        reducedMotion: Boolean
    ): FiniteAnimationSpec<T> = if (reducedMotion) snap() else spec

    fun tabEnterTransition(reducedMotion: Boolean): EnterTransition =
        if (reducedMotion) EnterTransition.None else TabEnterTransition

    fun tabExitTransition(reducedMotion: Boolean): ExitTransition =
        if (reducedMotion) ExitTransition.None else TabExitTransition

    fun tabContentTransform(reducedMotion: Boolean): ContentTransform =
        if (reducedMotion) ReducedTabContentTransform else StandardTabContentTransform
}

/**
 * Pure-JVM predicate indicating whether motion should be reduced for the given
 * `Settings.Global.ANIMATOR_DURATION_SCALE` value.
 */
fun shouldReduceMotion(animatorDurationScale: Float): Boolean =
    PharosMotion.shouldReduceMotion(animatorDurationScale)

/**
 * Reads `Settings.Global.ANIMATOR_DURATION_SCALE` from [context] and returns `true`
 * when system animations are disabled (reduced motion).
 */
fun isReducedMotionEnabled(context: Context): Boolean {
    val scale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            DEFAULT_ANIMATOR_DURATION_SCALE
        )
    }.getOrDefault(DEFAULT_ANIMATOR_DURATION_SCALE)
    return shouldReduceMotion(scale)
}

/**
 * Observes `Settings.Global.ANIMATOR_DURATION_SCALE` once per container without per-frame work.
 */
@Composable
fun rememberReducedMotionEnabled(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    var reducedMotion by remember(context) {
        mutableStateOf(isReducedMotionEnabled(context))
    }

    DisposableEffect(context) {
        val resolver = context.contentResolver
        val uri = runCatching {
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        }.getOrNull()
        val observer = if (uri != null) {
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    reducedMotion = isReducedMotionEnabled(context)
                }
            }
        } else {
            null
        }

        if (uri != null && observer != null) {
            runCatching {
                resolver.registerContentObserver(uri, false, observer)
            }
        }

        onDispose {
            if (observer != null) {
                runCatching {
                    resolver.unregisterContentObserver(observer)
                }
            }
        }
    }

    return reducedMotion
}

private val TabEnterTransition: EnterTransition =
    fadeIn(
        animationSpec = tween(
            durationMillis = PharosMotion.TAB_FADE_IN_MS,
            easing = PharosMotion.standardEasing
        )
    ) + slideInVertically(
        animationSpec = tween(
            durationMillis = PharosMotion.TAB_FADE_IN_MS,
            easing = PharosMotion.standardEasing
        )
    ) { fullHeight ->
        fullHeight / PharosMotion.TAB_SLIDE_DIVISOR
    }

private val TabExitTransition: ExitTransition =
    fadeOut(
        animationSpec = tween(
            durationMillis = PharosMotion.TAB_FADE_OUT_MS,
            easing = PharosMotion.exitEasing
        )
    )

private val TabSizeTransform: SizeTransform = SizeTransform(clip = false)

private val StandardTabContentTransform: ContentTransform = ContentTransform(
    targetContentEnter = TabEnterTransition,
    initialContentExit = TabExitTransition,
    sizeTransform = TabSizeTransform
)

private val ReducedTabContentTransform: ContentTransform = ContentTransform(
    targetContentEnter = EnterTransition.None,
    initialContentExit = ExitTransition.None,
    sizeTransform = TabSizeTransform
)

private fun tabKey(tab: Any): Any = (tab as? Enum<*>)?.name ?: tab

/**
 * Animated tab container that runs a GPU-composited fade and subtle vertical slide while
 * preserving per-tab saveable state (such as `LazyListState` scroll positions).
 * Collapses to an instant transition when system reduced motion is enabled.
 */
@Composable
fun <T : Any> PharosTabContainer(
    selectedTab: T,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val stateHolder = rememberSaveableStateHolder()
    val reducedMotion = rememberReducedMotionEnabled()
    AnimatedContent(
        targetState = selectedTab,
        modifier = modifier,
        transitionSpec = {
            PharosMotion.tabContentTransform(reducedMotion)
        },
        contentKey = { it },
        label = "PharosTabContainer"
    ) { tab ->
        stateHolder.SaveableStateProvider(key = tabKey(tab)) {
            content(tab)
        }
    }
}
