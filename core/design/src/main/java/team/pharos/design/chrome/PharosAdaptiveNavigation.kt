package team.pharos.design.chrome

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosMotion
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.rememberReducedMotionEnabled

private val BottomBarItemMinHeight = 64.dp
private const val NAV_RAIL_WIDTH_DP = 80f
private const val NAV_RAIL_LARGE_FONT_WIDTH_DP = 96f
private val NavRailItemMinWidth = 64.dp
private val NavRailItemMinHeight = 56.dp
private const val INDICATOR_WIDTH_STANDARD_DP = 56f
private const val INDICATOR_WIDTH_COMPACT_DP = 52f
private val IndicatorHeight = 32.dp
private val NavIconSize = 22.dp
private val BadgeMinSize = 18.dp
private val BadgeHorizontalPadding = 4.dp
private val BadgeOffsetX = 11.dp
private val BadgeOffsetY = (-3).dp
private val NavBarOuterHorizontalPadding = 2.dp
private val NavDestinationHorizontalPadding = 1.dp
private val NavDestinationTopPadding = 6.dp
private const val COMPACT_TAB_THRESHOLD = 5
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val STANDARD_LABEL_FONT_SP = 11f
private const val STANDARD_LABEL_LINE_HEIGHT_SP = 13f
private const val STANDARD_LABEL_LETTER_SPACING_SP = -0.2f
private const val FIVE_TAB_LABEL_FONT_SP = 10.5f
private const val FIVE_TAB_LABEL_LINE_HEIGHT_SP = 12.5f
private const val FIVE_TAB_LARGE_LABEL_FONT_SP = 10f
private const val FIVE_TAB_LARGE_LABEL_LINE_HEIGHT_SP = 12f
private const val FIVE_TAB_LARGE_LABEL_LETTER_SPACING_SP = -0.25f
private const val NAV_LABEL_MAX_LINES = 2
private const val PILL_MIN_SCALE_X = 0.55f
private const val ICON_DEFAULT_SCALE = 1.0f
private const val ICON_SELECTED_SCALE = 1.06f
private const val BADGE_OVERFLOW_THRESHOLD = 99
private const val TABULAR_NUMBERS = "tnum"

private val DestinationClipShape = RoundedCornerShape(PharosCornerRadius.control)
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val NavSpringSpec = PharosMotion.pillSpring
private val NavTintTweenSpec = tween<Color>(
    durationMillis = PharosMotion.TAB_FADE_IN_MS,
    easing = PharosMotion.standardEasing
)

/**
 * Pure-JVM layout specification for adaptive navigation labels and indicator pill sizing.
 */
@Immutable
data class PharosNavLabelSpec(
    val fontSizeSp: Float,
    val lineHeightSp: Float,
    val letterSpacingSp: Float,
    val maxLines: Int,
    val indicatorWidthDp: Float
)

/**
 * Computes navigation label typography and pill width for the active destination count and
 * font scale so 5-tab bars stay legible without clipping or overlap at `fontScale >= 1.3f`.
 */
fun resolvePharosNavLabelSpec(
    itemCount: Int,
    fontScale: Float
): PharosNavLabelSpec {
    val isFiveOrMoreTabs = itemCount >= COMPACT_TAB_THRESHOLD
    val isLargeFont = !fontScale.isNaN() && fontScale >= LARGE_FONT_SCALE_THRESHOLD
    return when {
        isFiveOrMoreTabs && isLargeFont -> PharosNavLabelSpec(
            fontSizeSp = FIVE_TAB_LARGE_LABEL_FONT_SP,
            lineHeightSp = FIVE_TAB_LARGE_LABEL_LINE_HEIGHT_SP,
            letterSpacingSp = FIVE_TAB_LARGE_LABEL_LETTER_SPACING_SP,
            maxLines = NAV_LABEL_MAX_LINES,
            indicatorWidthDp = INDICATOR_WIDTH_COMPACT_DP
        )
        isFiveOrMoreTabs -> PharosNavLabelSpec(
            fontSizeSp = FIVE_TAB_LABEL_FONT_SP,
            lineHeightSp = FIVE_TAB_LABEL_LINE_HEIGHT_SP,
            letterSpacingSp = STANDARD_LABEL_LETTER_SPACING_SP,
            maxLines = NAV_LABEL_MAX_LINES,
            indicatorWidthDp = INDICATOR_WIDTH_COMPACT_DP
        )
        else -> PharosNavLabelSpec(
            fontSizeSp = STANDARD_LABEL_FONT_SP,
            lineHeightSp = STANDARD_LABEL_LINE_HEIGHT_SP,
            letterSpacingSp = STANDARD_LABEL_LETTER_SPACING_SP,
            maxLines = NAV_LABEL_MAX_LINES,
            indicatorWidthDp = INDICATOR_WIDTH_STANDARD_DP
        )
    }
}

/**
 * Computes the navigation rail width in dp, expanding gracefully at large font scales.
 */
fun resolvePharosNavRailWidthDp(fontScale: Float): Float =
    if (!fontScale.isNaN() && fontScale >= LARGE_FONT_SCALE_THRESHOLD) {
        NAV_RAIL_LARGE_FONT_WIDTH_DP
    } else {
        NAV_RAIL_WIDTH_DP
    }

/**
 * Formats a destination badge count for display, returning `null` when non-positive and
 * capping counts above 99 at `"99+"`.
 */
fun formatPharosNavBadgeCount(count: Int): String? = when {
    count <= 0 -> null
    count > BADGE_OVERFLOW_THRESHOLD -> "99+"
    else -> count.toString()
}

/**
 * Compact bottom navigation bar with a top 0.5dp hairline divider, GPU-composited pill
 * selection indicator, wrapping sentence-case labels, and optional numeric badges.
 */
@Composable
fun PharosBottomBar(
    items: List<PharosNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val fontScale = LocalDensity.current.fontScale
    val labelSpec = remember(items.size, fontScale) {
        resolvePharosNavLabelSpec(itemCount = items.size, fontScale = fontScale)
    }
    val reducedMotion = rememberReducedMotionEnabled()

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
                verticalAlignment = Alignment.Top
            ) {
                items.forEach { item ->
                    key(item.id) {
                        val selected = item.id == selectedId
                        val itemClick = remember(onSelect, item.id) { { onSelect(item.id) } }
                        PharosNavDestination(
                            item = item,
                            selected = selected,
                            labelSpec = labelSpec,
                            reducedMotion = reducedMotion,
                            onClick = itemClick,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = BottomBarItemMinHeight)
                        )
                    }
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

    val fontScale = LocalDensity.current.fontScale
    val labelSpec = remember(items.size, fontScale) {
        resolvePharosNavLabelSpec(itemCount = items.size, fontScale = fontScale)
    }
    val railWidth = remember(fontScale) { resolvePharosNavRailWidthDp(fontScale).dp }
    val reducedMotion = rememberReducedMotionEnabled()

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
                    .width(railWidth)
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
                    key(item.id) {
                        val selected = item.id == selectedId
                        val itemClick = remember(onSelect, item.id) { { onSelect(item.id) } }
                        PharosNavDestination(
                            item = item,
                            selected = selected,
                            labelSpec = labelSpec,
                            reducedMotion = reducedMotion,
                            onClick = itemClick,
                            modifier = Modifier
                                .widthIn(min = NavRailItemMinWidth)
                                .heightIn(min = NavRailItemMinHeight)
                        )
                    }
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
    labelSpec: PharosNavLabelSpec,
    reducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val floatSpec = PharosMotion.floatSpec(NavSpringSpec, reducedMotion)
    val colorSpec = PharosMotion.colorSpec(NavTintTweenSpec, reducedMotion)
    val pillProgress = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = floatSpec,
        label = "navPillProgress"
    )
    val iconScale = animateFloatAsState(
        targetValue = if (selected && !reducedMotion) ICON_SELECTED_SCALE else ICON_DEFAULT_SCALE,
        animationSpec = floatSpec,
        label = "navIconScale"
    )
    val contentColorState = animateColorAsState(
        targetValue = if (selected) {
            PharosTheme.colors.accentInk
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = colorSpec,
        label = "navContentColor"
    )

    val navLabelStyle = MaterialTheme.typography.labelMedium
    val resolvedLabelStyle = remember(navLabelStyle, selected, labelSpec) {
        navLabelStyle.copy(
            fontSize = labelSpec.fontSizeSp.sp,
            lineHeight = labelSpec.lineHeightSp.sp,
            letterSpacing = labelSpec.letterSpacingSp.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
    val labelColorProducer = remember(contentColorState) {
        ColorProducer { contentColorState.value }
    }
    val badgeLabel = remember(item.badgeCount) { formatPharosNavBadgeCount(item.badgeCount) }

    Column(
        modifier = modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .clip(DestinationClipShape)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab
            )
            .padding(
                top = NavDestinationTopPadding,
                bottom = PharosSpacing.xxs,
                start = NavDestinationHorizontalPadding,
                end = NavDestinationHorizontalPadding
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        Box(
            modifier = Modifier
                .width(labelSpec.indicatorWidthDp.dp)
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
                    .clip(PillShape)
                    .background(PharosTheme.colors.accentSoft)
            )
            PharosNavIcon(
                imageVector = if (selected) item.selectedIcon else item.icon,
                tintState = contentColorState,
                iconScaleState = iconScale,
                modifier = Modifier.size(NavIconSize)
            )
            if (badgeLabel != null) {
                PharosNavBadge(
                    label = badgeLabel,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(x = BadgeOffsetX, y = BadgeOffsetY)
                )
            }
        }
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        BasicText(
            text = item.label,
            style = resolvedLabelStyle,
            maxLines = labelSpec.maxLines,
            softWrap = true,
            overflow = TextOverflow.Ellipsis,
            color = labelColorProducer
        )
    }
}

@Composable
private fun PharosNavIcon(
    imageVector: ImageVector,
    tintState: State<Color>,
    iconScaleState: State<Float>,
    modifier: Modifier = Modifier
) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = tintState.value,
        modifier = modifier.graphicsLayer {
            val scale = iconScaleState.value
            scaleX = scale
            scaleY = scale
        }
    )
}

@Composable
private fun PharosNavBadge(
    label: String,
    modifier: Modifier = Modifier
) {
    val labelSmall = MaterialTheme.typography.labelSmall
    val badgeTextStyle = remember(labelSmall) {
        labelSmall.copy(
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = TABULAR_NUMBERS
        )
    }
    Box(
        modifier = modifier
            .heightIn(min = BadgeMinSize)
            .widthIn(min = BadgeMinSize)
            .clip(PillShape)
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = BadgeHorizontalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = badgeTextStyle,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
