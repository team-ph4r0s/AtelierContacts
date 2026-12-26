package team.pharos.design.chrome

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val BottomBarItemMinHeight = 64.dp
private val NavRailWidth = 80.dp
private val NavRailItemMinWidth = 64.dp
private val NavRailItemMinHeight = 56.dp
private val IndicatorWidth = 56.dp
private val IndicatorHeight = 32.dp
private val NavIconSize = 22.dp
private val BadgeMinSize = 16.dp
private val BadgeHorizontalPadding = 4.dp
private val BadgeOffsetX = 11.dp
private val BadgeOffsetY = (-3).dp
private val NavBarOuterHorizontalPadding = 2.dp
private val NavDestinationHorizontalPadding = 1.dp
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val NAV_ANIMATION_DURATION_MS = 140
private const val NAV_SPRING_DAMPING = 0.78f
private const val NAV_SPRING_STIFFNESS = 520f
private const val PILL_MIN_SCALE_X = 0.55f
private const val ICON_DEFAULT_SCALE = 1.0f
private const val ICON_SELECTED_SCALE = 1.06f
private const val BADGE_OVERFLOW_THRESHOLD = 99
private const val TABULAR_NUMBERS = "tnum"

private val NavSpringSpec = spring<Float>(
    dampingRatio = NAV_SPRING_DAMPING,
    stiffness = NAV_SPRING_STIFFNESS
)
private val NavTintTweenSpec = tween<Color>(durationMillis = NAV_ANIMATION_DURATION_MS)

/**
 * Compact bottom navigation bar with a top 0.5dp hairline divider, pill selection indicator,
 * single-line sentence-case labels, and optional numeric badges for dynamic counts.
 */
@Composable
fun PharosBottomBar(
    items: List<PharosNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = PharosHairlineThickness,
                color = PharosTheme.colors.hairline
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = NavBarOuterHorizontalPadding, vertical = PharosSpacing.xxs)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEach { item ->
                    val selected = item.id == selectedId
                    PharosNavDestination(
                        item = item,
                        selected = selected,
                        onClick = { onSelect(item.id) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = BottomBarItemMinHeight)
                    )
                }
            }
        }
    }
}

/**
 * Vertical navigation rail for tablets and landscape viewports (`screenWidthDp >= 600`)
 * with a trailing 0.5dp vertical hairline divider.
 */
@Composable
fun PharosNavRail(
    items: List<PharosNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    Surface(
        modifier = modifier.fillMaxHeight(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(modifier = Modifier.fillMaxHeight()) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .windowInsetsPadding(
                        WindowInsets.systemBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Start)
                    )
                    .width(NavRailWidth)
                    .windowInsetsPadding(
                        WindowInsets.systemBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Vertical)
                    )
                    .selectableGroup()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = PharosSpacing.sm, horizontal = NavBarOuterHorizontalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                items.forEach { item ->
                    val selected = item.id == selectedId
                    PharosNavDestination(
                        item = item,
                        selected = selected,
                        onClick = { onSelect(item.id) },
                        modifier = Modifier
                            .widthIn(min = NavRailItemMinWidth)
                            .heightIn(min = NavRailItemMinHeight)
                    )
                }
            }
            VerticalDivider(
                thickness = PharosHairlineThickness,
                color = PharosTheme.colors.hairline
            )
        }
    }
}

@Composable
private fun PharosNavDestination(
    item: PharosNavItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillProgress = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = NavSpringSpec,
        label = "navPillProgress"
    )
    val iconScale = animateFloatAsState(
        targetValue = if (selected) ICON_SELECTED_SCALE else ICON_DEFAULT_SCALE,
        animationSpec = NavSpringSpec,
        label = "navIconScale"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            PharosTheme.colors.accentInk
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = NavTintTweenSpec,
        label = "navContentColor"
    )

    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val navLabelStyle = MaterialTheme.typography.labelMedium
    val compactNavLabelStyle = remember(navLabelStyle) {
        navLabelStyle.copy(
            fontSize = 11.sp,
            lineHeight = 13.sp,
            letterSpacing = (-0.2).sp
        )
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab
            )
            .padding(vertical = PharosSpacing.xxs, horizontal = NavDestinationHorizontalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .width(IndicatorWidth)
                .height(IndicatorHeight),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val progress = pillProgress.value
                        scaleX = (PILL_MIN_SCALE_X + (1f - PILL_MIN_SCALE_X) * progress)
                            .coerceAtLeast(0f)
                        alpha = progress.coerceIn(0f, 1f)
                    }
                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                    .background(PharosTheme.colors.accentSoft)
            )
            Icon(
                imageVector = if (selected) item.selectedIcon else item.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier
                    .size(NavIconSize)
                    .graphicsLayer {
                        val scale = iconScale.value
                        scaleX = scale
                        scaleY = scale
                    }
            )
            if (item.badgeCount > 0) {
                PharosNavBadge(
                    count = item.badgeCount,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(x = BadgeOffsetX, y = BadgeOffsetY)
                )
            }
        }
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        Text(
            text = item.label,
            style = compactNavLabelStyle,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            textAlign = TextAlign.Center,
            maxLines = if (isLargeFontScale) 2 else 1,
            softWrap = isLargeFontScale,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PharosNavBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    val label = if (count > BADGE_OVERFLOW_THRESHOLD) "99+" else count.toString()
    Box(
        modifier = modifier
            .heightIn(min = BadgeMinSize)
            .widthIn(min = BadgeMinSize)
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = BadgeHorizontalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = TABULAR_NUMBERS
            ),
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
