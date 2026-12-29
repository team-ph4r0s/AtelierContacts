package team.pharos.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val CardBorderWidth = 0.5.dp
private val CalloutStripWidth = 3.dp
private val ActionIconSize = 18.dp
private val ChevronIconSize = 22.dp
private const val EXPAND_ANIMATION_MS = 200
private const val COPIED_FEEDBACK_DURATION_MS = 1800L
private const val CALLOUT_INFO_CONTAINER_ALPHA = 0.08f
private const val CALLOUT_CAUTION_CONTAINER_ALPHA = 0.10f

private val JumpChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val SectionCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ControlCardShape = RoundedCornerShape(PharosCornerRadius.control)

private val JumpChipSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val SectionHeaderSpacing = Arrangement.spacedBy(PharosSpacing.sm)
private val CompactVerticalSpacing = Arrangement.spacedBy(2.dp)
private val ItemBlockSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val ActionRowSpacing = Arrangement.spacedBy(PharosSpacing.xxs)
private val TableBlockSpacing = Arrangement.spacedBy(PharosSpacing.xxs)

private val MinTouchTargetModifier = Modifier.defaultMinSize(
    minWidth = PharosSpacing.minTouchTarget,
    minHeight = PharosSpacing.minTouchTarget
)

private val ChevronRotationSpec = tween<Float>(durationMillis = EXPAND_ANIMATION_MS)
private val SectionExpandEnter =
    expandVertically(animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS)) +
        fadeIn(animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS))
private val SectionCollapseExit =
    shrinkVertically(animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS)) +
        fadeOut(animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS))

@Composable
internal fun PharosGuideSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    clearContentDescription: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    PharosSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = placeholder,
        onClear = onClear,
        clearContentDescription = clearContentDescription,
        modifier = modifier
    )
}

@Composable
internal fun PharosGuideJumpChipsRow(
    sections: List<PharosGuideSection>,
    selectedSectionId: String?,
    onSelectSection: (Int, PharosGuideSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = PharosTheme.colors
    val isLargeFontScale = LocalDensity.current.fontScale >= GUIDE_LARGE_FONT_SCALE
    val chipLabelMaxLines = if (isLargeFontScale) 3 else 2
    val labelStyle = MaterialTheme.typography.labelLarge
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = extendedColors.accentSoft,
        selectedLabelColor = extendedColors.accentInk
    )
    val selectedBorder = FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = true,
        borderColor = extendedColors.hairline,
        selectedBorderColor = Color.Transparent
    )
    val unselectedBorder = FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = false,
        borderColor = extendedColors.hairline,
        selectedBorderColor = Color.Transparent
    )

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = JumpChipSpacing
    ) {
        itemsIndexed(
            items = sections,
            key = { _, section -> "chip_${section.id}" },
            contentType = { _, _ -> PharosGuideContentTypes.JUMP_CHIP }
        ) { index, section ->
            val isSelected = selectedSectionId == section.id
            val handleClick = remember(index, section, onSelectSection) {
                { onSelectSection(index, section) }
            }
            FilterChip(
                selected = isSelected,
                onClick = handleClick,
                label = {
                    Text(
                        text = section.title,
                        style = labelStyle,
                        maxLines = chipLabelMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = PharosSpacing.xxs)
                    )
                },
                shape = JumpChipShape,
                colors = chipColors,
                border = if (isSelected) selectedBorder else unselectedBorder,
                modifier = MinTouchTargetModifier
            )
        }
    }
}

@Composable
internal fun PharosGuideSectionCard(
    section: PharosGuideSection,
    expanded: Boolean,
    collapsible: Boolean,
    labels: PharosGuideLabels,
    onToggle: (PharosGuideSection) -> Unit,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = PharosTheme.colors
    val isDark = extendedColors.isDark
    val hairline = extendedColors.hairline
    val border = remember(isDark, hairline) {
        if (!isDark) {
            BorderStroke(CardBorderWidth, hairline)
        } else {
            null
        }
    }
    val titleBaseStyle = MaterialTheme.typography.titleMedium
    val titleStyle = remember(titleBaseStyle) {
        titleBaseStyle.copy(fontWeight = FontWeight.SemiBold)
    }
    val sectionStateLabel = if (expanded) labels.expanded else labels.collapsed
    val toggleActionLabel = if (expanded) labels.collapseAction else labels.expandAction
    val handleToggle = remember(section, onToggle) {
        { onToggle(section) }
    }
    val headerModifier = if (collapsible) {
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(
                onClickLabel = toggleActionLabel,
                role = Role.Button,
                onClick = handleToggle
            )
            .semantics {
                heading()
                stateDescription = sectionStateLabel
            }
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
    } else {
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .semantics(mergeDescendants = true) {
                heading()
            }
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SectionCardShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = headerModifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = SectionHeaderSpacing
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = CompactVerticalSpacing
                ) {
                    Text(
                        text = section.title,
                        style = titleStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!section.summary.isNullOrBlank()) {
                        Text(
                            text = section.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (collapsible) {
                    val chevronRotationState = animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = ChevronRotationSpec,
                        label = "guideSectionChevron"
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(ChevronIconSize)
                            .graphicsLayer { rotationZ = chevronRotationState.value }
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = SectionExpandEnter,
                exit = SectionCollapseExit
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    section.items.forEachIndexed { index, item ->
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                        PharosGuideItemBlock(
                            item = item,
                            labels = labels,
                            onCopyCode = onCopyCode
                        )
                        if (index == section.items.lastIndex) {
                            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PharosGuideItemBlock(
    item: PharosGuideItem,
    labels: PharosGuideLabels,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val itemTitleBaseStyle = MaterialTheme.typography.titleSmall
    val itemTitleStyle = remember(itemTitleBaseStyle) {
        itemTitleBaseStyle.copy(fontWeight = FontWeight.SemiBold)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = ItemBlockSpacing
    ) {
        Text(
            text = item.title,
            style = itemTitleStyle,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = item.body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        item.codeExamples.forEach { example ->
            PharosGuideCodeCard(
                example = example,
                labels = labels,
                onCopyCode = onCopyCode
            )
        }

        if (item.table != null) {
            PharosGuideComparisonTable(table = item.table)
        }

        if (item.callout != null) {
            PharosGuideCalloutCard(callout = item.callout)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PharosGuideCodeCard(
    example: PharosGuideCodeExample,
    labels: PharosGuideLabels,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var copied by remember(example.code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_DURATION_MS)
            copied = false
        }
    }

    val hairline = PharosTheme.colors.hairline
    val border = remember(hairline) { BorderStroke(CardBorderWidth, hairline) }
    val handleCopy = remember(example.code, onCopyCode) {
        {
            onCopyCode(example.code)
            copied = true
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xxs),
        shape = ControlCardShape,
        color = PharosTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!example.label.isNullOrBlank()) {
                Text(
                    text = example.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        start = PharosSpacing.sm,
                        end = PharosSpacing.sm,
                        top = PharosSpacing.xs
                    )
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm)
            ) {
                Text(
                    text = example.code,
                    style = PharosTextStyles.monoCode,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (!example.caption.isNullOrBlank()) {
                Text(
                    text = example.caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        start = PharosSpacing.sm,
                        end = PharosSpacing.sm,
                        bottom = PharosSpacing.xxs
                    )
                )
            }

            HorizontalDivider(
                thickness = CardBorderWidth,
                color = hairline
            )

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.xxs),
                horizontalArrangement = ActionRowSpacing,
                verticalArrangement = Arrangement.Center
            ) {
                TextButton(
                    onClick = handleCopy,
                    modifier = MinTouchTargetModifier
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (copied) labels.copied else labels.copy,
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (example.onInsert != null) {
                    TextButton(
                        onClick = example.onInsert,
                        modifier = MinTouchTargetModifier
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(ActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = example.insertLabel ?: labels.insert,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PharosGuideComparisonTable(
    table: PharosGuideTable,
    modifier: Modifier = Modifier
) {
    if (table.headers.isEmpty() && table.rows.isEmpty()) return

    val columnCount = remember(table) { computeGuideTableColumnCount(table) }
    if (columnCount == 0) return

    val rawFontScale = LocalDensity.current.fontScale
    val columnWidth = computeGuideTableColumnWidthDp(rawFontScale).dp
    val hairline = PharosTheme.colors.hairline
    val border = remember(hairline) { BorderStroke(CardBorderWidth, hairline) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xxs),
        verticalArrangement = TableBlockSpacing
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ControlCardShape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = border
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val fitToViewport = shouldFitGuideTableToViewport(
                    columnCount = columnCount,
                    availableWidthDp = maxWidth.value,
                    fontScale = rawFontScale
                )

                if (fitToViewport) {
                    PharosGuideTableContent(
                        table = table,
                        columnCount = columnCount,
                        fixedColumnWidth = null,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        PharosGuideTableContent(
                            table = table,
                            columnCount = columnCount,
                            fixedColumnWidth = columnWidth,
                            modifier = Modifier.width(columnWidth * columnCount)
                        )
                    }
                }
            }
        }

        if (!table.caption.isNullOrBlank()) {
            Text(
                text = table.caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PharosSpacing.xxs)
            )
        }
    }
}

@Composable
private fun PharosGuideTableContent(
    table: PharosGuideTable,
    columnCount: Int,
    fixedColumnWidth: Dp?,
    modifier: Modifier = Modifier
) {
    val extendedColors = PharosTheme.colors
    val headerBaseStyle = MaterialTheme.typography.labelLarge
    val headerStyle = remember(headerBaseStyle) {
        headerBaseStyle.copy(fontWeight = FontWeight.SemiBold)
    }

    Column(modifier = modifier) {
        if (table.headers.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(extendedColors.surfaceSubtle)
            ) {
                for (column in 0 until columnCount) {
                    val cellModifier = if (fixedColumnWidth != null) {
                        Modifier.width(fixedColumnWidth)
                    } else {
                        Modifier.weight(1f)
                    }
                    Text(
                        text = table.headers.getOrNull(column).orEmpty(),
                        style = headerStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = cellModifier.padding(
                            horizontal = PharosSpacing.sm,
                            vertical = PharosSpacing.xs
                        )
                    )
                }
            }
            HorizontalDivider(
                thickness = CardBorderWidth,
                color = extendedColors.hairline
            )
        }

        table.rows.forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                for (column in 0 until columnCount) {
                    val cellModifier = if (fixedColumnWidth != null) {
                        Modifier.width(fixedColumnWidth)
                    } else {
                        Modifier.weight(1f)
                    }
                    Text(
                        text = row.getOrNull(column).orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = cellModifier.padding(
                            horizontal = PharosSpacing.sm,
                            vertical = PharosSpacing.xs
                        )
                    )
                }
            }
            if (rowIndex < table.rows.lastIndex) {
                HorizontalDivider(
                    thickness = CardBorderWidth,
                    color = extendedColors.hairline
                )
            }
        }
    }
}

@Composable
internal fun PharosGuideCalloutCard(
    callout: PharosGuideCallout,
    modifier: Modifier = Modifier
) {
    val extendedColors = PharosTheme.colors
    val stripColor = when (callout.tone) {
        PharosCalloutTone.NEUTRAL -> MaterialTheme.colorScheme.outline
        PharosCalloutTone.INFO -> MaterialTheme.colorScheme.primary
        PharosCalloutTone.CAUTION -> extendedColors.warning
    }
    val containerColor = when (callout.tone) {
        PharosCalloutTone.NEUTRAL -> extendedColors.surfaceSubtle
        PharosCalloutTone.INFO -> MaterialTheme.colorScheme.primary.copy(alpha = CALLOUT_INFO_CONTAINER_ALPHA)
        PharosCalloutTone.CAUTION -> extendedColors.warning.copy(alpha = CALLOUT_CAUTION_CONTAINER_ALPHA)
    }
    val titleBaseStyle = MaterialTheme.typography.labelLarge
    val titleStyle = remember(titleBaseStyle) {
        titleBaseStyle.copy(fontWeight = FontWeight.SemiBold)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xxs)
            .clip(ControlCardShape)
            .background(containerColor)
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(CalloutStripWidth)
                .fillMaxHeight()
                .background(stripColor)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalArrangement = CompactVerticalSpacing
        ) {
            if (!callout.title.isNullOrBlank()) {
                Text(
                    text = callout.title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = callout.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
