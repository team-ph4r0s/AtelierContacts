package team.pharos.design.chrome

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.common.R as CommonR
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing

private val TopBarMinHeight = 64.dp
private const val TABULAR_NUMBERS = "tnum"
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

/**
 * Edge-to-edge Material 3 top bar with optional back navigation, live-state subtitle,
 * trailing actions, and optional bottom hairline divider.
 */
@Composable
fun PharosTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    containerColor: Color = MaterialTheme.colorScheme.background,
    backContentDescription: String = stringResource(CommonR.string.action_back),
    showBottomHairline: Boolean = false,
    titleContent: (@Composable () -> Unit)? = null
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .windowInsetsPadding(
                    WindowInsets.systemBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Horizontal)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TopBarMinHeight)
                    .padding(
                        start = if (onBack != null) PharosSpacing.xxs else PharosSpacing.screenHorizontal,
                        end = PharosSpacing.xxs
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = backContentDescription,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (titleContent != null) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(
                                start = if (onBack != null) PharosSpacing.xxs else 0.dp,
                                end = PharosSpacing.xs
                            ),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        titleContent()
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(
                                start = if (onBack != null) PharosSpacing.xxs else 0.dp,
                                end = PharosSpacing.xs,
                                top = PharosSpacing.xs,
                                bottom = PharosSpacing.xs
                            )
                    ) {
                        Text(
                            text = title,
                            style = if (onBack == null) {
                                MaterialTheme.typography.headlineMedium
                            } else {
                                MaterialTheme.typography.titleLarge
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = if (onBack != null || isLargeFontScale) 2 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = TABULAR_NUMBERS
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }

            if (showBottomHairline) {
                HorizontalDivider(
                    thickness = PharosHairlineThickness,
                    color = PharosTheme.colors.hairline
                )
            }
        }
    }
}
