package team.pharos.design.tokens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared 120Hz motion timing, easing, and spring tokens for Pharos transitions.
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

private fun tabKey(tab: Any): Any = (tab as? Enum<*>)?.name ?: tab

/**
 * Animated tab container that runs a GPU-composited fade and subtle vertical slide while
 * preserving per-tab saveable state (such as `LazyListState` scroll positions).
 */
@Composable
fun <T : Any> PharosTabContainer(
    selectedTab: T,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val stateHolder = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = selectedTab,
        modifier = modifier,
        transitionSpec = {
            TabEnterTransition togetherWith TabExitTransition using TabSizeTransform
        },
        contentKey = { it },
        label = "PharosTabContainer"
    ) { tab ->
        stateHolder.SaveableStateProvider(key = tabKey(tab)) {
            content(tab)
        }
    }
}
