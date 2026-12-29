package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.core.NoteBadgeCatalog
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NotePaperStyle

private val StyleSheetHairlineWidth = 0.5.dp
private val SelectedBorderWidth = 1.5.dp
private val SwatchRingBorderWidth = 2.dp
private val DefaultSwatchBorderWidth = 1.5.dp
private val SwatchRingSize = 40.dp
private val SwatchFillSize = 32.dp
private val SwatchCheckIconSize = 16.dp
private val PaperPreviewHeight = 54.dp
private val PaperTileMinHeight = 88.dp
private val PaperCheckBadgeSize = 18.dp
private val PaperCheckIconSize = 12.dp
private val FontTileMinHeight = 68.dp
private val BadgeTileMinHeight = 58.dp
private val BadgeClearMinWidth = 84.dp
private val BadgeIconSize = 20.dp
private val BadgeClearIconSize = 16.dp
private val StyleTileShape = RoundedCornerShape(PharosCornerRadius.control)
private val StyleChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val StylePreviewInnerShape = RoundedCornerShape(PharosCornerRadius.chip)

private const val PAPER_GRID_COLUMNS = 3
private const val FONT_GRID_COLUMNS = 2
private const val BADGE_GRID_COLUMNS = 3
private const val LIGHT_SWATCH_LUMINANCE_THRESHOLD = 0.52f
private val DarkSwatchCheckInk = Color(0xFF0F1419)

private const val TINT_AMBER_ARGB = 0xFF9C580C.toInt()
private const val TINT_COBALT_ARGB = 0xFF1D5BD6.toInt()
private const val TINT_EMERALD_ARGB = 0xFF0B7550.toInt()
private const val TINT_TEAL_ARGB = 0xFF0B7A8C.toInt()
private const val TINT_PLUM_ARGB = 0xFF6B3FA0.toInt()
private const val TINT_SLATE_ARGB = 0xFF475569.toInt()

private data class SelectableTileStyle(
    val containerColor: Color,
    val border: BorderStroke,
    val primaryInk: Color,
    val secondaryInk: Color,
)

@Composable
private fun selectableTileStyle(
    selected: Boolean,
    unselectedContainer: Color = PharosTheme.colors.surfaceSubtle,
    selectedContainer: Color = PharosTheme.colors.accentSoft,
): SelectableTileStyle = SelectableTileStyle(
    containerColor = if (selected) selectedContainer else unselectedContainer,
    border = BorderStroke(
        width = if (selected) SelectedBorderWidth else StyleSheetHairlineWidth,
        color = if (selected) MaterialTheme.colorScheme.primary else PharosTheme.colors.hairline,
    ),
    primaryInk = if (selected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurface,
    secondaryInk = if (selected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * Material 3 bottom sheet content for configuring a note's visual appearance:
 * tint color, paper texture, font preset, and curated Material vector badge.
 */
@Composable
fun NoteStyleSheetContent(
    selectedColorArgb: Int,
    colorPalette: List<Int>,
    selectedPaperStyle: NotePaperStyle,
    selectedFontStyle: NoteFontStyle,
    selectedBadgeKey: String,
    isRussian: Boolean,
    onColorSelected: (Int) -> Unit,
    onPaperStyleSelected: (NotePaperStyle) -> Unit,
    onFontStyleSelected: (NoteFontStyle) -> Unit,
    onBadgeSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberPharosHaptics()
    val isDark = PharosTheme.colors.isDark
    val resolvedPalette = remember(colorPalette) {
        colorPalette.distinct().ifEmpty { listOf(0) }
    }
    val normalizedSelectedBadge = remember(selectedBadgeKey) {
        NoteBadgeCatalog.normalizeKey(selectedBadgeKey)
    }
    val baseBackground = MaterialTheme.colorScheme.background
    val previewBaseSurface = remember(baseBackground, selectedColorArgb, isDark) {
        if (selectedColorArgb == 0) {
            baseBackground
        } else {
            val alpha = if (isDark) NOTE_TINT_DARK_ALPHA else NOTE_TINT_LIGHT_ALPHA
            Color(selectedColorArgb).copy(alpha = alpha).compositeOver(baseBackground)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        StyleSheetHeader(isRussian = isRussian, onDismiss = onDismiss)
        HorizontalDivider(
            thickness = StyleSheetHairlineWidth,
            color = PharosTheme.colors.hairline,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg),
        ) {
            ColorSwatchSection(
                colorPalette = resolvedPalette,
                selectedColorArgb = selectedColorArgb,
                isRussian = isRussian,
                onSelect = { argb ->
                    haptics.tick()
                    onColorSelected(argb)
                },
            )

            PaperStyleSection(
                selectedPaperStyle = selectedPaperStyle,
                previewBaseSurface = previewBaseSurface,
                isDark = isDark,
                isRussian = isRussian,
                onSelect = { style ->
                    haptics.tick()
                    onPaperStyleSelected(style)
                },
            )

            FontStyleSection(
                selectedFontStyle = selectedFontStyle,
                isRussian = isRussian,
                onSelect = { style ->
                    haptics.tick()
                    onFontStyleSelected(style)
                },
            )

            BadgeSection(
                selectedBadgeKey = normalizedSelectedBadge,
                isRussian = isRussian,
                onSelect = { badgeKey ->
                    haptics.tick()
                    onBadgeSelected(badgeKey)
                },
            )
        }
    }
}

@Composable
private fun StyleSheetHeader(
    isRussian: Boolean,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = PharosSpacing.xxs,
                bottom = PharosSpacing.xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isRussian) "Оформление" else "Appearance",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = if (isRussian) "Закрыть" else "Close",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun ColorSwatchSection(
    colorPalette: List<Int>,
    selectedColorArgb: Int,
    isRussian: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        SectionHeading(text = if (isRussian) "Цвет заметки" else "Note color")
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            colorPalette.forEachIndexed { index, argb ->
                key(argb) {
                    ColorSwatchItem(
                        colorArgb = argb,
                        selected = argb == selectedColorArgb,
                        contentDesc = colorSwatchDescription(argb, index, isRussian),
                        onClick = { onSelect(argb) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchItem(
    colorArgb: Int,
    selected: Boolean,
    contentDesc: String,
    onClick: () -> Unit,
) {
    val ringColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val isDefault = colorArgb == 0
    val swatchColor = if (isDefault) MaterialTheme.colorScheme.surface else Color(colorArgb)
    val checkTint = if (isDefault) {
        MaterialTheme.colorScheme.primary
    } else if (isLightColor(swatchColor)) {
        DarkSwatchCheckInk
    } else {
        Color.White
    }

    Box(
        modifier = Modifier
            .size(PharosSpacing.minTouchTarget)
            .clip(CircleShape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(SwatchRingSize)
                .border(SwatchRingBorderWidth, ringColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val fillModifier = if (isDefault) {
                Modifier
                    .size(SwatchFillSize)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                        width = DefaultSwatchBorderWidth,
                        color = MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    )
            } else {
                Modifier
                    .size(SwatchFillSize)
                    .clip(CircleShape)
                    .background(swatchColor)
            }
            Box(
                modifier = fillModifier,
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = checkTint,
                        modifier = Modifier.size(SwatchCheckIconSize),
                    )
                }
            }
        }
    }
}

@Composable
private fun PaperStyleSection(
    selectedPaperStyle: NotePaperStyle,
    previewBaseSurface: Color,
    isDark: Boolean,
    isRussian: Boolean,
    onSelect: (NotePaperStyle) -> Unit,
) {
    val rows = remember { NotePaperStyle.entries.chunked(PAPER_GRID_COLUMNS) }

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        SectionHeading(text = if (isRussian) "Бумага" else "Paper")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                ) {
                    rowItems.forEach { style ->
                        key(style.name) {
                            PaperStylePreviewTile(
                                style = style,
                                selected = style == selectedPaperStyle,
                                previewBaseSurface = previewBaseSurface,
                                isDark = isDark,
                                label = paperStyleLabel(style, isRussian),
                                onClick = { onSelect(style) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    repeat(PAPER_GRID_COLUMNS - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PaperStylePreviewTile(
    style: NotePaperStyle,
    selected: Boolean,
    previewBaseSurface: Color,
    isDark: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tileStyle = selectableTileStyle(
        selected = selected,
        selectedContainer = PharosTheme.colors.accentSoft.copy(alpha = 0.45f),
    )

    Surface(
        modifier = modifier,
        shape = StyleTileShape,
        color = tileStyle.containerColor,
        border = tileStyle.border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PaperTileMinHeight)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PaperPreviewHeight)
                    .clip(StylePreviewInnerShape)
                    .background(previewBaseSurface)
                    .border(StyleSheetHairlineWidth, PharosTheme.colors.hairline, StylePreviewInnerShape),
            ) {
                NotePaperBackground(
                    paperStyle = style,
                    isDark = isDark,
                    modifier = Modifier.fillMaxWidth().height(PaperPreviewHeight),
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(PaperCheckBadgeSize)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(PaperCheckIconSize),
                            )
                        }
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tileStyle.primaryInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun FontStyleSection(
    selectedFontStyle: NoteFontStyle,
    isRussian: Boolean,
    onSelect: (NoteFontStyle) -> Unit,
) {
    val rows = remember { NoteFontStyle.entries.chunked(FONT_GRID_COLUMNS) }

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        SectionHeading(text = if (isRussian) "Шрифт" else "Font")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                ) {
                    rowItems.forEach { style ->
                        key(style.name) {
                            FontPresetTile(
                                style = style,
                                selected = style == selectedFontStyle,
                                isRussian = isRussian,
                                onClick = { onSelect(style) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    repeat(FONT_GRID_COLUMNS - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun FontPresetTile(
    style: NoteFontStyle,
    selected: Boolean,
    isRussian: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = fontStyleLabel(style, isRussian)
    val sampleGlyphs = if (isRussian) "Аа" else "Aa"
    val tileStyle = selectableTileStyle(selected = selected)

    Surface(
        modifier = modifier,
        shape = StyleTileShape,
        color = tileStyle.containerColor,
        border = tileStyle.border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = FontTileMinHeight)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        ) {
            Text(
                text = sampleGlyphs,
                fontFamily = style.toFontFamily(),
                fontSize = 22.sp,
                lineHeight = 26.sp,
                fontWeight = if (style == NoteFontStyle.ROUNDED) FontWeight.Medium else FontWeight.SemiBold,
                letterSpacing = if (style == NoteFontStyle.ROUNDED) 0.5.sp else 0.sp,
                color = tileStyle.primaryInk,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clearAndSetSemantics {},
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = tileStyle.secondaryInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BadgeSection(
    selectedBadgeKey: String,
    isRussian: Boolean,
    onSelect: (String) -> Unit,
) {
    val badgeRows = remember { NoteBadgeCatalog.keys.chunked(BADGE_GRID_COLUMNS) }
    val noneSelected = selectedBadgeKey.isEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            SectionHeading(
                text = if (isRussian) "Значок" else "Badge",
                modifier = Modifier.weight(1f),
            )
            BadgeClearButton(
                selected = noneSelected,
                isRussian = isRussian,
                onClick = { onSelect("") },
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            badgeRows.forEach { rowKeys ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                ) {
                    rowKeys.forEach { badgeKey ->
                        key(badgeKey) {
                            val icon = noteBadgeIconForKey(badgeKey)
                            if (icon != null) {
                                BadgeOptionTile(
                                    icon = icon,
                                    label = NoteBadgeCatalog.labelFor(badgeKey, isRussian),
                                    selected = badgeKey == selectedBadgeKey,
                                    onClick = { onSelect(badgeKey) },
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    repeat(BADGE_GRID_COLUMNS - rowKeys.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeClearButton(
    selected: Boolean,
    isRussian: Boolean,
    onClick: () -> Unit,
) {
    val label = if (isRussian) "Нет" else "None"
    val contentDesc = if (isRussian) "Без значка" else "No badge"
    val tileStyle = selectableTileStyle(selected = selected, unselectedContainer = Color.Transparent)

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = BadgeClearMinWidth, minHeight = PharosSpacing.minTouchTarget)
            .clip(StyleChipShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = StyleChipShape,
            color = tileStyle.containerColor,
            border = tileStyle.border,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Block,
                    contentDescription = null,
                    tint = tileStyle.secondaryInk,
                    modifier = Modifier.size(BadgeClearIconSize),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = tileStyle.secondaryInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
private fun BadgeOptionTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tileStyle = selectableTileStyle(selected = selected)

    Surface(
        modifier = modifier,
        shape = StyleTileShape,
        color = tileStyle.containerColor,
        border = tileStyle.border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = BadgeTileMinHeight)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tileStyle.secondaryInk,
                modifier = Modifier.size(BadgeIconSize),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tileStyle.secondaryInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun isLightColor(color: Color): Boolean {
    val luminance = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
    return luminance > LIGHT_SWATCH_LUMINANCE_THRESHOLD
}

private fun colorSwatchDescription(colorArgb: Int, index: Int, isRussian: Boolean): String = when (colorArgb) {
    0 -> if (isRussian) "Без цвета" else "Default"
    TINT_AMBER_ARGB -> if (isRussian) "Янтарный" else "Amber"
    TINT_COBALT_ARGB -> if (isRussian) "Кобальтовый" else "Cobalt"
    TINT_EMERALD_ARGB -> if (isRussian) "Изумрудный" else "Emerald"
    TINT_TEAL_ARGB -> if (isRussian) "Бирюзовый" else "Teal"
    TINT_PLUM_ARGB -> if (isRussian) "Сливовый" else "Plum"
    TINT_SLATE_ARGB -> if (isRussian) "Графитовый" else "Slate"
    else -> if (isRussian) "Оттенок ${index + 1}" else "Color ${index + 1}"
}

private fun paperStyleLabel(style: NotePaperStyle, isRussian: Boolean): String = when (style) {
    NotePaperStyle.PLAIN -> if (isRussian) "Чистая" else "Plain"
    NotePaperStyle.LINED -> if (isRussian) "Линейка" else "Lined"
    NotePaperStyle.GRID -> if (isRussian) "Клетка" else "Grid"
    NotePaperStyle.DOTS -> if (isRussian) "Точки" else "Dots"
    NotePaperStyle.WARM_PAPER -> if (isRussian) "Тёплая" else "Warm"
    NotePaperStyle.SLATE_PAPER -> if (isRussian) "Сланцевая" else "Slate"
}

private fun fontStyleLabel(style: NoteFontStyle, isRussian: Boolean): String = when (style) {
    NoteFontStyle.DEFAULT -> if (isRussian) "Обычный" else "Default"
    NoteFontStyle.SERIF -> if (isRussian) "С засечками" else "Serif"
    NoteFontStyle.MONO -> if (isRussian) "Моноширинный" else "Monospace"
    NoteFontStyle.ROUNDED -> if (isRussian) "Мягкий" else "Rounded"
}
