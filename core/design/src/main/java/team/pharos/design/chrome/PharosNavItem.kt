package team.pharos.design.chrome

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Hairline divider thickness used across Pharos navigation chrome.
 */
internal val PharosHairlineThickness: Dp = 0.5.dp

/**
 * Screen width threshold (dp) where navigation switches from bottom bar to side rail.
 */
internal const val PharosExpandedWidthBreakpointDp: Int = 600

/**
 * Navigation destination descriptor shared by [PharosBottomBar], [PharosNavRail], and [PharosScaffold].
 */
@Immutable
data class PharosNavItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
    val badgeCount: Int = 0
)
