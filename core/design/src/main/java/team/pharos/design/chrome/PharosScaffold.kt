package team.pharos.design.chrome

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/**
 * Adaptive edge-to-edge scaffold that switches automatically between [PharosBottomBar]
 * on compact widths (`< 600dp`) and [PharosNavRail] on expanded widths (`>= 600dp`),
 * consuming scaffold and rail window insets to prevent double padding.
 */
@Composable
fun PharosScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    navItems: List<PharosNavItem> = emptyList(),
    selectedNavId: String? = null,
    onNavSelect: ((String) -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    content: @Composable (PaddingValues) -> Unit
) {
    val density = LocalDensity.current
    val containerWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val useNavRail = containerWidthDp >= PharosExpandedWidthBreakpointDp.dp
    val hasAdaptiveNav = navItems.isNotEmpty() && selectedNavId != null && onNavSelect != null

    if (useNavRail && hasAdaptiveNav) {
        val startInsets = WindowInsets.systemBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Start)

        Row(modifier = modifier.fillMaxSize()) {
            PharosNavRail(
                items = navItems,
                selectedId = selectedNavId,
                onSelect = onNavSelect
            )
            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .consumeWindowInsets(startInsets),
                topBar = topBar,
                bottomBar = bottomBar,
                floatingActionButton = floatingActionButton,
                snackbarHost = snackbarHost,
                containerColor = containerColor,
                contentColor = contentColor,
                contentWindowInsets = ScaffoldDefaults.contentWindowInsets.only(
                    WindowInsetsSides.Vertical + WindowInsetsSides.End
                )
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .consumeWindowInsets(innerPadding)
                ) {
                    content(innerPadding)
                }
            }
        }
    } else {
        val effectiveBottomBar: @Composable () -> Unit = if (hasAdaptiveNav) {
            {
                PharosBottomBar(
                    items = navItems,
                    selectedId = selectedNavId,
                    onSelect = onNavSelect
                )
            }
        } else {
            bottomBar
        }

        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = topBar,
            bottomBar = effectiveBottomBar,
            floatingActionButton = floatingActionButton,
            snackbarHost = snackbarHost,
            containerColor = containerColor,
            contentColor = contentColor,
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
            ) {
                content(innerPadding)
            }
        }
    }
}
