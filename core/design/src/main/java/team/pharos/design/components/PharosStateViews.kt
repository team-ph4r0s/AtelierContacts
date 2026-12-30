package team.pharos.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val StateIconPlateSize = 56.dp
private val StateIconSize = 26.dp
private val StateVerticalPadding = 40.dp
private val StateActionShape = RoundedCornerShape(PharosCornerRadius.control)
private val SkeletonBarShape = RoundedCornerShape(6.dp)
private val SkeletonTextSpacing = Arrangement.spacedBy(8.dp)
private val SkeletonPulseSpec = infiniteRepeatable<Float>(
    animation = tween(durationMillis = 1200, easing = LinearEasing),
    repeatMode = RepeatMode.Reverse
)
private const val ERROR_ICON_CONTAINER_ALPHA = 0.12f

@Composable
fun PharosEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    StateLayout(
        icon = icon,
        iconContainerColor = PharosTheme.colors.surfaceSubtle,
        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
        title = title,
        description = description,
        primaryLabel = actionLabel,
        onPrimary = onAction,
        secondaryLabel = null,
        onSecondary = null,
        modifier = modifier
    )
}

@Composable
fun PharosErrorState(
    title: String,
    description: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    StateLayout(
        icon = Icons.Rounded.ErrorOutline,
        iconContainerColor = PharosTheme.colors.danger.copy(alpha = ERROR_ICON_CONTAINER_ALPHA),
        iconTint = PharosTheme.colors.danger,
        title = title,
        description = description,
        primaryLabel = retryLabel,
        onPrimary = onRetry,
        secondaryLabel = null,
        onSecondary = null,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
fun PharosPermissionState(
    icon: ImageVector,
    title: String,
    description: String,
    grantLabel: String,
    onGrant: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null
) {
    StateLayout(
        icon = icon,
        iconContainerColor = PharosTheme.colors.accentSoft,
        iconTint = PharosTheme.colors.accentInk,
        title = title,
        description = description,
        primaryLabel = grantLabel,
        onPrimary = onGrant,
        secondaryLabel = secondaryLabel,
        onSecondary = onSecondary,
        modifier = modifier
    )
}

@Composable
fun PharosLoadingListSkeleton(
    modifier: Modifier = Modifier,
    rowCount: Int = 6
) {
    val safeCount = rowCount.coerceAtLeast(0)
    if (safeCount == 0) return

    val transition = rememberInfiniteTransition(label = "pharos_loading_pulse")
    val pulseAlpha = transition.animateFloat(
        initialValue = 0.58f,
        targetValue = 0.96f,
        animationSpec = SkeletonPulseSpec,
        label = "pharos_loading_alpha"
    )
    val barColor = PharosTheme.colors.surfaceSubtle

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = pulseAlpha.value }
    ) {
        repeat(safeCount) { index ->
            val titleWidthFraction = when (index % 3) {
                0 -> 0.52f
                1 -> 0.64f
                else -> 0.44f
            }
            val subtitleWidthFraction = when (index % 2) {
                0 -> 0.36f
                else -> 0.48f
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .padding(horizontal = PharosSpacing.md, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(barColor)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = SkeletonTextSpacing
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(titleWidthFraction)
                            .height(14.dp)
                            .clip(SkeletonBarShape)
                            .background(barColor)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(subtitleWidthFraction)
                            .height(11.dp)
                            .clip(SkeletonBarShape)
                            .background(barColor)
                    )
                }
            }
            if (index < safeCount - 1) {
                PharosInsetDivider()
            }
        }
    }
}

@Composable
private fun StateLayout(
    icon: ImageVector,
    iconContainerColor: Color,
    iconTint: Color,
    title: String,
    description: String,
    primaryLabel: String?,
    onPrimary: (() -> Unit)?,
    secondaryLabel: String?,
    onSecondary: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xxl, vertical = StateVerticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(StateIconPlateSize)
                .clip(CircleShape)
                .background(iconContainerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(StateIconSize)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (!primaryLabel.isNullOrBlank() && onPrimary != null) {
            Spacer(modifier = Modifier.height(22.dp))
            Button(
                onClick = onPrimary,
                shape = StateActionShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        if (!secondaryLabel.isNullOrBlank() && onSecondary != null) {
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                onClick = onSecondary,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
