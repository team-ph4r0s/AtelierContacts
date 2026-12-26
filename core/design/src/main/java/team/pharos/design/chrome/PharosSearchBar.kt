package team.pharos.design.chrome

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val FocusedBorderWidth = 1.dp
private val SearchIconSize = 20.dp
private val ClearIconSize = 18.dp
private const val FOCUS_ANIMATION_DURATION_MS = 160
private val SearchBarShape = RoundedCornerShape(PharosCornerRadius.control)
private val FocusColorAnimationSpec = tween<Color>(durationMillis = FOCUS_ANIMATION_DURATION_MS)
private val ClearButtonEnterTransition = fadeIn(tween(durationMillis = FOCUS_ANIMATION_DURATION_MS))
private val ClearButtonExitTransition = fadeOut(tween(durationMillis = FOCUS_ANIMATION_DURATION_MS))
private val SearchKeyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)

/**
 * Flat rounded search well using `surfaceVariant` with no default border,
 * a subtle primary outline on focus, leading search icon, and a 48dp clear target.
 */
@Composable
fun PharosSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    clearContentDescription: String = "Clear search",
    onSearch: (() -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    var isFocused by remember { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val primaryColor = colorScheme.primary
    val onSurfaceColor = colorScheme.onSurface
    val onSurfaceVariantColor = colorScheme.onSurfaceVariant
    val bodyLarge = MaterialTheme.typography.bodyLarge

    val textStyle = remember(bodyLarge, onSurfaceColor) {
        bodyLarge.copy(color = onSurfaceColor)
    }
    val cursorBrush = remember(primaryColor) {
        SolidColor(primaryColor)
    }
    val keyboardActions = remember(onSearch, focusManager) {
        KeyboardActions(
            onSearch = {
                if (onSearch != null) {
                    onSearch()
                } else {
                    focusManager.clearFocus()
                }
            }
        )
    }
    val handleClear = remember(onClear, onQueryChange) {
        {
            if (onClear != null) {
                onClear()
            } else {
                onQueryChange("")
            }
        }
    }

    val borderColor by animateColorAsState(
        targetValue = if (isFocused) primaryColor else Color.Transparent,
        animationSpec = FocusColorAnimationSpec,
        label = "searchBorderColor"
    )
    val leadingIconTint by animateColorAsState(
        targetValue = if (isFocused) primaryColor else onSurfaceVariantColor,
        animationSpec = FocusColorAnimationSpec,
        label = "searchIconTint"
    )

    val endPadding = if (query.isNotEmpty() || trailingContent != null) 0.dp else PharosSpacing.md

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(SearchBarShape)
            .background(colorScheme.surfaceVariant)
            .border(width = FocusedBorderWidth, color = borderColor, shape = SearchBarShape)
            .padding(start = PharosSpacing.sm, end = endPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = leadingIconTint,
            modifier = Modifier.size(SearchIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))

        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { isFocused = it.isFocused },
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = cursorBrush,
            keyboardOptions = SearchKeyboardOptions,
            keyboardActions = keyboardActions,
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .padding(vertical = PharosSpacing.sm),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = bodyLarge,
                            color = onSurfaceVariantColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )

        AnimatedVisibility(
            visible = query.isNotEmpty(),
            enter = ClearButtonEnterTransition,
            exit = ClearButtonExitTransition
        ) {
            IconButton(
                onClick = handleClear,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = clearContentDescription,
                    tint = onSurfaceVariantColor,
                    modifier = Modifier.size(ClearIconSize)
                )
            }
        }

        if (trailingContent != null) {
            trailingContent()
        }
    }
}
