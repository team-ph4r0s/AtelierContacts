package team.pharos.design.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing

private val SlotSpacing = 14.dp
private val HairlineThickness = 0.5.dp
private val MetaMaxWidth = 168.dp
private val MetaMinTitleWidth = 120.dp
private val SectionActionMaxWidth = 160.dp
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private val TitleColumnArrangement = Arrangement.spacedBy(2.dp)
private val StackedHeaderArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
private val SectionHeadingModifier = Modifier.semantics { heading() }

@Composable
fun PharosListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    meta: String? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    titleColor: Color = Color.Unspecified,
    singleLineTitle: Boolean = false,
    subtitleMaxLines: Int = 3
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val resolvedTitleColor = if (titleColor != Color.Unspecified) {
        titleColor
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val interactionModifier = if (onClick != null) {
        modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        modifier
    }

    Row(
        modifier = interactionModifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(horizontal = PharosSpacing.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            Box(contentAlignment = Alignment.Center) {
                leading()
            }
            Spacer(modifier = Modifier.width(SlotSpacing))
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = TitleColumnArrangement
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = resolvedTitleColor,
                maxLines = when {
                    !singleLineTitle -> if (isLargeFontScale) 4 else 2
                    isLargeFontScale -> 2
                    else -> 1
                },
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLargeFontScale) maxOf(subtitleMaxLines, 5) else subtitleMaxLines.coerceAtLeast(1),
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!meta.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Text(
                text = meta,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (isLargeFontScale) 2 else 1,
                softWrap = true,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.layout { measurable, constraints ->
                    val maxMetaPx = if (constraints.hasBoundedWidth) {
                        minOf(
                            MetaMaxWidth.roundToPx(),
                            (constraints.maxWidth - MetaMinTitleWidth.roundToPx()).coerceAtLeast(0)
                        ).coerceAtMost(constraints.maxWidth)
                    } else {
                        minOf(MetaMaxWidth.roundToPx(), constraints.maxWidth)
                    }
                    val placeable = measurable.measure(
                        constraints.copy(maxWidth = maxMetaPx.coerceAtLeast(constraints.minWidth))
                    )
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                }
            )
        }

        if (trailing != null) {
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Box(contentAlignment = Alignment.Center) {
                trailing()
            }
        }
    }
}

@Composable
fun PharosInsetDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = PharosSpacing.listInsetStart,
    endIndent: Dp = 0.dp
) {
    HorizontalDivider(
        modifier = modifier.padding(start = startIndent, end = endIndent),
        thickness = HairlineThickness,
        color = PharosTheme.colors.hairline
    )
}

@Composable
fun PharosSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val titleSmall = MaterialTheme.typography.titleSmall
    val headerTextStyle = remember(titleSmall) {
        titleSmall.copy(fontWeight = FontWeight.Medium)
    }

    if (isLargeFontScale && !actionLabel.isNullOrBlank() && onAction != null) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(
                    start = PharosSpacing.md,
                    end = PharosSpacing.xs,
                    top = PharosSpacing.xs,
                    bottom = PharosSpacing.xxs
                ),
            verticalArrangement = StackedHeaderArrangement
        ) {
            Text(
                text = title,
                style = headerTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = PharosSpacing.xs)
                    .then(SectionHeadingModifier)
            )
            TextButton(
                onClick = onAction,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        val hasAction = !actionLabel.isNullOrBlank() && onAction != null
        Row(
            modifier = modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .padding(
                    start = PharosSpacing.md,
                    end = if (hasAction) PharosSpacing.xxs else PharosSpacing.md,
                    top = PharosSpacing.xxs,
                    bottom = PharosSpacing.xxs
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = headerTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (isLargeFontScale) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .then(SectionHeadingModifier)
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = PharosTheme.colors.accentInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = SectionActionMaxWidth)
                    )
                }
            }
        }
    }
}
