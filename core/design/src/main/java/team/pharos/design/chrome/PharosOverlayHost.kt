package team.pharos.design.chrome

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import team.pharos.design.tokens.PharosMotion

private const val SLIDE_OFFSET_DIVISOR = 16
private const val ENTER_Z_INDEX = 1f

/**
 * GPU-composited overlay visibility container with a subtle horizontal slide and fade.
 *
 * Enters with [PharosMotion.OVERLAY_ENTER_MS] and [PharosMotion.standardEasing], and exits
 * with [PharosMotion.OVERLAY_EXIT_MS] and [PharosMotion.exitEasing].
 */
@Composable
fun PharosOverlayHost(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.graphicsLayer { },
        enter = overlayEnterTransition(),
        exit = overlayExitTransition(),
        label = "PharosOverlayHost"
    ) {
        content()
    }
}

/**
 * GPU-composited state-driven overlay container for sheets, detail views, and editors.
 *
 * Keeps the exiting non-null item composed and rendered at full bounds during the exit
 * transition so dismissing an overlay never flashes a blank frame. Supply [contentKey]
 * when in-place updates to the same entity should recompose without replaying the transition.
 */
@Composable
fun <T : Any> PharosStateOverlayHost(
    targetState: T?,
    modifier: Modifier = Modifier,
    contentKey: (T?) -> Any? = { it },
    content: @Composable (T) -> Unit
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier.graphicsLayer { },
        transitionSpec = {
            when {
                initialState == null && targetState != null -> ContentTransform(
                    targetContentEnter = overlayEnterTransition(),
                    initialContentExit = ExitTransition.None,
                    targetContentZIndex = ENTER_Z_INDEX,
                    sizeTransform = null
                )
                initialState != null && targetState == null -> ContentTransform(
                    targetContentEnter = EnterTransition.None,
                    initialContentExit = overlayExitTransition(),
                    sizeTransform = null
                )
                initialState != null && targetState != null -> ContentTransform(
                    targetContentEnter = overlayEnterTransition(),
                    initialContentExit = overlayExitTransition(),
                    targetContentZIndex = ENTER_Z_INDEX,
                    sizeTransform = null
                )
                else -> ContentTransform(
                    targetContentEnter = EnterTransition.None,
                    initialContentExit = ExitTransition.None,
                    sizeTransform = null
                )
            }
        },
        contentKey = contentKey,
        label = "PharosStateOverlayHost"
    ) { state ->
        if (state != null) {
            content(state)
        }
    }
}

private fun overlayEnterTransition(): EnterTransition =
    slideInHorizontally(
        animationSpec = tween(
            durationMillis = PharosMotion.OVERLAY_ENTER_MS,
            easing = PharosMotion.standardEasing
        ),
        initialOffsetX = { fullWidth -> fullWidth / SLIDE_OFFSET_DIVISOR }
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = PharosMotion.OVERLAY_ENTER_MS,
            easing = PharosMotion.standardEasing
        )
    )

private fun overlayExitTransition(): ExitTransition =
    slideOutHorizontally(
        animationSpec = tween(
            durationMillis = PharosMotion.OVERLAY_EXIT_MS,
            easing = PharosMotion.exitEasing
        ),
        targetOffsetX = { fullWidth -> fullWidth / SLIDE_OFFSET_DIVISOR }
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = PharosMotion.OVERLAY_EXIT_MS,
            easing = PharosMotion.exitEasing
        )
    )
