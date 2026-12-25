package team.pharos.design.tokens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Named corner radius tokens aligned with Pharos surface hierarchy.
 */
object PharosCornerRadius {
    val chip: Dp = 10.dp
    val control: Dp = 14.dp
    val surface: Dp = 18.dp
    val sheet: Dp = 24.dp
    val pill: Dp = 100.dp
}

/**
 * Material 3 shape scale for Pharos components.
 */
val PharosShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(PharosCornerRadius.chip),
    medium = RoundedCornerShape(PharosCornerRadius.control),
    large = RoundedCornerShape(PharosCornerRadius.surface),
    extraLarge = RoundedCornerShape(PharosCornerRadius.sheet)
)
