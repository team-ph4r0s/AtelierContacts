package team.pharos.design.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 4dp-based spacing and layout rhythm tokens for Pharos screens and components.
 */
object PharosSpacing {
    val xxs: Dp = 4.dp
    val xs: Dp = 8.dp
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 20.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp

    /** Default horizontal margin applied to top-level screen content. */
    val screenHorizontal: Dp = 16.dp

    /** Minimum accessible interactive touch target dimension. */
    val minTouchTarget: Dp = 48.dp

    /** Start inset aligning list dividers with text content past a leading avatar or icon. */
    val listInsetStart: Dp = 72.dp

    /** Minimum row height for standard single- and two-line list items. */
    val listRowMinHeight: Dp = 56.dp
}
