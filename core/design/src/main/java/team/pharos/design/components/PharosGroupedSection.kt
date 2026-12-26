package team.pharos.design.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val GroupedSectionBorderWidth = 0.5.dp
private val GroupedSectionShape = RoundedCornerShape(PharosCornerRadius.surface)

@Composable
fun PharosGroupedSection(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = PharosTheme.colors
    val isDark = colors.isDark
    val hairline = colors.hairline
    val border = remember(isDark, hairline) {
        if (!isDark) {
            BorderStroke(GroupedSectionBorderWidth, hairline)
        } else {
            null
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            PharosSectionHeader(title = title)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = GroupedSectionShape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = border
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }

        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                    start = PharosSpacing.md,
                    end = PharosSpacing.md,
                    top = PharosSpacing.xs
                )
            )
        }
    }
}
