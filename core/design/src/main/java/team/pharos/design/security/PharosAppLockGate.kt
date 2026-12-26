package team.pharos.design.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import team.pharos.design.R
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val LockIconPlateSize = 64.dp
private val LockIconSize = 28.dp
private val UnlockProgressSize = 18.dp
private val UnlockProgressStroke = 2.dp
private val UnlockButtonMinWidth = 200.dp
private val UnlockButtonMaxWidth = 320.dp
private val UnlockButtonShape = RoundedCornerShape(PharosCornerRadius.control)

/**
 * Localized copy for [PharosAppLockGate].
 */
@Immutable
data class PharosAppLockStrings(
    val title: String,
    val subtitle: String,
    val unlockAction: String
) {
    companion object {
        @Composable
        fun defaults(): PharosAppLockStrings = PharosAppLockStrings(
            title = stringResource(R.string.pharos_lock_title),
            subtitle = stringResource(R.string.pharos_lock_subtitle),
            unlockAction = stringResource(R.string.pharos_lock_unlock_action)
        )
    }
}

/**
 * Fail-closed lock screen gate. While [locked] is `true`, [content] is NOT composed
 * and an opaque lock surface is displayed instead, optionally guarded by [PharosPrivacyShield].
 */
@Composable
fun PharosAppLockGate(
    locked: Boolean,
    appName: String,
    onUnlockClick: () -> Unit,
    modifier: Modifier = Modifier,
    strings: PharosAppLockStrings = PharosAppLockStrings.defaults(),
    errorMessage: String? = null,
    isUnlocking: Boolean = false,
    protectRecentsWhenLocked: Boolean = true,
    content: @Composable () -> Unit
) {
    if (locked) {
        PharosPrivacyShield(enabled = protectRecentsWhenLocked)
        PharosAppLockScreen(
            appName = appName,
            strings = strings,
            errorMessage = errorMessage,
            isUnlocking = isUnlocking,
            onUnlockClick = onUnlockClick,
            modifier = modifier
        )
    } else {
        content()
    }
}

@Composable
private fun PharosAppLockScreen(
    appName: String,
    strings: PharosAppLockStrings,
    errorMessage: String?,
    isUnlocking: Boolean,
    onUnlockClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.xl, vertical = PharosSpacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.size(LockIconPlateSize),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(LockIconSize)
                    )
                }
            }

            if (appName.isNotBlank()) {
                Spacer(modifier = Modifier.height(PharosSpacing.md))
                Text(
                    text = appName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            Text(
                text = strings.title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )

            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            Text(
                text = strings.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(PharosSpacing.md))
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PharosTheme.colors.danger,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xl))
            Button(
                onClick = onUnlockClick,
                enabled = !isUnlocking,
                shape = UnlockButtonShape,
                modifier = Modifier
                    .widthIn(min = UnlockButtonMinWidth, max = UnlockButtonMaxWidth)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                if (isUnlocking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(UnlockProgressSize),
                        strokeWidth = UnlockProgressStroke,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                }
                Text(
                    text = strings.unlockAction,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
