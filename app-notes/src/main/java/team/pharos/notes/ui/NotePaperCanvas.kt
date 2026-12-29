package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.notes.core.NoteBadgeCatalog
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NotePaperStyle

private const val COMPACT_PREVIEW_THRESHOLD_DP = 96f
private const val COMPACT_PREVIEW_SPACING_SCALE = 0.48f
private const val MIN_PATTERN_STEP_PX = 6f
private const val MAX_PATTERN_LINES = 600
private const val MAX_DOT_DRAWS = 6000
private const val SLATE_COLUMN_STRIDE = 4

private val BadgeChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val BadgeChipHairlineWidth = 0.5.dp
private val BadgeChipMinHeight = 28.dp
private val BadgeChipIconSize = 14.dp
private val BadgeChipHorizontalPadding = 8.dp
private val BadgeChipVerticalPadding = 4.dp
private val BadgeChipContentSpacing = 5.dp

/**
 * Pure-JVM color and geometry parameters for rendering a [NotePaperStyle] surface.
 */
internal data class PaperStylePalette(
    val backgroundArgb: Int,
    val lineArgb: Int,
    val spacingDp: Float,
    val lineWidthDp: Float,
    val isDark: Boolean,
)

/**
 * Resolves a [NoteFontStyle] preset to its Compose [FontFamily].
 *
 * [NoteFontStyle.ROUNDED] maps to [FontFamily.SansSerif] because Android does not guarantee
 * a universal rounded system font across OEMs without bundled font files; styled surfaces
 * can pair it with softer weight and letter spacing where appropriate.
 */
fun NoteFontStyle.toFontFamily(): FontFamily = when (this) {
    NoteFontStyle.DEFAULT -> FontFamily.SansSerif
    NoteFontStyle.SERIF -> FontFamily.Serif
    NoteFontStyle.MONO -> FontFamily.Monospace
    NoteFontStyle.ROUNDED -> FontFamily.SansSerif
}

/**
 * Maps a [NoteBadgeCatalog] key to a non-deprecated Material Rounded vector icon.
 * Returns `null` for blank or unrecognized keys.
 */
fun noteBadgeIconForKey(key: String): ImageVector? = when (NoteBadgeCatalog.normalizeKey(key)) {
    NoteBadgeCatalog.KEY_BOOKMARK -> Icons.Rounded.Bookmark
    NoteBadgeCatalog.KEY_STAR -> Icons.Rounded.Star
    NoteBadgeCatalog.KEY_BOLT -> Icons.Rounded.Bolt
    NoteBadgeCatalog.KEY_LIGHTBULB -> Icons.Rounded.Lightbulb
    NoteBadgeCatalog.KEY_WORK -> Icons.Rounded.Work
    NoteBadgeCatalog.KEY_HOME -> Icons.Rounded.Home
    NoteBadgeCatalog.KEY_SCHOOL -> Icons.Rounded.School
    NoteBadgeCatalog.KEY_FAVORITE -> Icons.Rounded.Favorite
    NoteBadgeCatalog.KEY_SHOPPING -> Icons.Rounded.ShoppingBag
    NoteBadgeCatalog.KEY_FLIGHT -> Icons.Rounded.Flight
    NoteBadgeCatalog.KEY_FITNESS -> Icons.Rounded.FitnessCenter
    NoteBadgeCatalog.KEY_MUSIC -> Icons.Rounded.MusicNote
    else -> null
}

/**
 * Resolves light or dark [PaperStylePalette] tokens tuned for Pharos editorial surfaces.
 */
internal fun resolvePaperStylePalette(
    style: NotePaperStyle,
    isDark: Boolean,
): PaperStylePalette = when (style) {
    NotePaperStyle.PLAIN -> if (isDark) {
        PaperStylePalette(backgroundArgb = 0x000D1117, lineArgb = 0x00000000, spacingDp = 0f, lineWidthDp = 0f, isDark = true)
    } else {
        PaperStylePalette(backgroundArgb = 0x00F7F8FA, lineArgb = 0x00000000, spacingDp = 0f, lineWidthDp = 0f, isDark = false)
    }

    NotePaperStyle.LINED -> if (isDark) {
        PaperStylePalette(backgroundArgb = 0x2E161B22, lineArgb = 0x2B98A6B6, spacingDp = 28f, lineWidthDp = 0.75f, isDark = true)
    } else {
        PaperStylePalette(backgroundArgb = 0x38FFFFFF, lineArgb = 0x2664748B, spacingDp = 28f, lineWidthDp = 0.75f, isDark = false)
    }

    NotePaperStyle.GRID -> if (isDark) {
        PaperStylePalette(backgroundArgb = 0x2E161B22, lineArgb = 0x2498A6B6, spacingDp = 22f, lineWidthDp = 0.65f, isDark = true)
    } else {
        PaperStylePalette(backgroundArgb = 0x38FFFFFF, lineArgb = 0x2264748B, spacingDp = 22f, lineWidthDp = 0.65f, isDark = false)
    }

    NotePaperStyle.DOTS -> if (isDark) {
        PaperStylePalette(backgroundArgb = 0x2E161B22, lineArgb = 0x3A98A6B6, spacingDp = 20f, lineWidthDp = 1.25f, isDark = true)
    } else {
        PaperStylePalette(backgroundArgb = 0x38FFFFFF, lineArgb = 0x3864748B, spacingDp = 20f, lineWidthDp = 1.25f, isDark = false)
    }

    NotePaperStyle.WARM_PAPER -> if (isDark) {
        PaperStylePalette(backgroundArgb = 0xE01C1814.toInt(), lineArgb = 0x1ACAB79C, spacingDp = 8f, lineWidthDp = 0.5f, isDark = true)
    } else {
        PaperStylePalette(backgroundArgb = 0xE0F6EFE2.toInt(), lineArgb = 0x188A7356, spacingDp = 8f, lineWidthDp = 0.5f, isDark = false)
    }

    NotePaperStyle.SLATE_PAPER -> if (isDark) {
        PaperStylePalette(backgroundArgb = 0xE0111924.toInt(), lineArgb = 0x1D7C93B0, spacingDp = 12f, lineWidthDp = 0.5f, isDark = true)
    } else {
        PaperStylePalette(backgroundArgb = 0xE0E8EEF5.toInt(), lineArgb = 0x1A475569, spacingDp = 12f, lineWidthDp = 0.5f, isDark = false)
    }
}

/**
 * Draws a subtle editorial paper texture behind [content] using pure Compose [Canvas] primitives.
 * Allocates zero bitmaps and zero per-frame objects during draw passes.
 */
@Composable
fun NotePaperBackground(
    paperStyle: NotePaperStyle,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = remember(paperStyle, isDark) {
        resolvePaperStylePalette(style = paperStyle, isDark = isDark)
    }
    val hasBackgroundFill = (palette.backgroundArgb ushr 24) != 0
    val hasPatternLines = (palette.lineArgb ushr 24) != 0 &&
        palette.spacingDp > 0f &&
        palette.lineWidthDp > 0f
    val backgroundColor = remember(palette.backgroundArgb) { Color(palette.backgroundArgb) }
    val lineColor = remember(palette.lineArgb) { Color(palette.lineArgb) }

    Box(modifier = modifier) {
        if (hasBackgroundFill || hasPatternLines) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawPaperTexture(
                    paperStyle = paperStyle,
                    palette = palette,
                    hasBackgroundFill = hasBackgroundFill,
                    hasPatternLines = hasPatternLines,
                    backgroundColor = backgroundColor,
                    lineColor = lineColor,
                )
            }
        }
        content()
    }
}

private fun DrawScope.drawPaperTexture(
    paperStyle: NotePaperStyle,
    palette: PaperStylePalette,
    hasBackgroundFill: Boolean,
    hasPatternLines: Boolean,
    backgroundColor: Color,
    lineColor: Color,
) {
    val width = size.width
    val height = size.height
    if (width <= 0f || height <= 0f) return

    if (hasBackgroundFill) {
        drawRect(color = backgroundColor)
    }
    if (!hasPatternLines) return

    val compactThresholdPx = COMPACT_PREVIEW_THRESHOLD_DP.dp.toPx()
    val scaleFactor = if (size.minDimension < compactThresholdPx) {
        COMPACT_PREVIEW_SPACING_SCALE
    } else {
        1f
    }
    val stepPx = (palette.spacingDp.dp.toPx() * scaleFactor).coerceAtLeast(MIN_PATTERN_STEP_PX)
    val strokePx = palette.lineWidthDp.dp.toPx().coerceAtLeast(1f)

    when (paperStyle) {
        NotePaperStyle.PLAIN -> Unit
        NotePaperStyle.LINED, NotePaperStyle.WARM_PAPER -> {
            drawHorizontalLines(width, height, stepPx, strokePx, lineColor)
        }
        NotePaperStyle.GRID -> {
            drawHorizontalLines(width, height, stepPx, strokePx, lineColor)
            drawVerticalLines(width, height, stepPx, strokePx, lineColor)
        }
        NotePaperStyle.DOTS -> {
            val dotRadiusPx = (palette.lineWidthDp.dp.toPx() * if (scaleFactor < 1f) 0.85f else 1f)
                .coerceAtLeast(1f)
            drawDotMatrix(width, height, stepPx, dotRadiusPx, lineColor)
        }
        NotePaperStyle.SLATE_PAPER -> {
            drawHorizontalLines(width, height, stepPx, strokePx, lineColor)
            drawVerticalLines(
                width = width,
                height = height,
                stepPx = stepPx * SLATE_COLUMN_STRIDE,
                strokePx = strokePx,
                lineColor = lineColor,
            )
        }
    }
}

private fun DrawScope.drawHorizontalLines(
    width: Float,
    height: Float,
    stepPx: Float,
    strokePx: Float,
    lineColor: Color,
) {
    var y = stepPx
    var count = 0
    while (y < height && count < MAX_PATTERN_LINES) {
        drawLine(
            color = lineColor,
            start = Offset(0f, y),
            end = Offset(width, y),
            strokeWidth = strokePx,
        )
        y += stepPx
        count++
    }
}

private fun DrawScope.drawVerticalLines(
    width: Float,
    height: Float,
    stepPx: Float,
    strokePx: Float,
    lineColor: Color,
) {
    var x = stepPx
    var count = 0
    while (x < width && count < MAX_PATTERN_LINES) {
        drawLine(
            color = lineColor,
            start = Offset(x, 0f),
            end = Offset(x, height),
            strokeWidth = strokePx,
        )
        x += stepPx
        count++
    }
}

private fun DrawScope.drawDotMatrix(
    width: Float,
    height: Float,
    stepPx: Float,
    dotRadiusPx: Float,
    dotColor: Color,
) {
    val startOffset = stepPx * 0.5f
    var drawn = 0
    var y = startOffset
    while (y < height && drawn < MAX_DOT_DRAWS) {
        var x = startOffset
        while (x < width && drawn < MAX_DOT_DRAWS) {
            drawCircle(
                color = dotColor,
                radius = dotRadiusPx,
                center = Offset(x, y),
            )
            x += stepPx
            drawn++
        }
        y += stepPx
    }
}

/**
 * Compact subtle vector badge chip for a curated [NoteBadgeCatalog] key.
 * Renders nothing when [badgeKey] is blank or unknown.
 */
@Composable
fun NoteBadgeChip(
    badgeKey: String,
    isRussian: Boolean,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val normalizedKey = remember(badgeKey) { NoteBadgeCatalog.normalizeKey(badgeKey) }
    val icon = remember(normalizedKey) { noteBadgeIconForKey(normalizedKey) } ?: return
    val label = remember(normalizedKey, isRussian) {
        NoteBadgeCatalog.labelFor(normalizedKey, isRussian)
    }

    val chipModifier = if (!showLabel && label.isNotEmpty()) {
        modifier.semantics { contentDescription = label }
    } else {
        modifier
    }

    Surface(
        modifier = chipModifier,
        shape = BadgeChipShape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(BadgeChipHairlineWidth, PharosTheme.colors.hairline),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = BadgeChipMinHeight)
                .padding(
                    horizontal = BadgeChipHorizontalPadding,
                    vertical = BadgeChipVerticalPadding,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BadgeChipContentSpacing),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(BadgeChipIconSize),
            )
            if (showLabel && label.isNotEmpty()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
