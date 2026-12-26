package team.pharos.design.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val CardBorderWidth = 0.5.dp
private val CalloutStripWidth = 3.dp
private val ActionIconSize = 18.dp
private val TableBaseColumnWidth = 148.dp
private val TableThreeColumnMinWidth = 280.dp
private const val EXPAND_ANIMATION_MS = 200
private const val COPIED_FEEDBACK_DURATION_MS = 1800L
private const val TABLE_FONT_SCALE_MAX = 1.6f
private const val TABLE_LARGE_FONT_SCALE = 1.3f

enum class PharosCalloutTone {
    NEUTRAL,
    INFO,
    CAUTION
}

@Immutable
data class PharosGuideCallout(
    val body: String,
    val title: String? = null,
    val tone: PharosCalloutTone = PharosCalloutTone.INFO
)

@Immutable
data class PharosGuideTable(
    val headers: List<String>,
    val rows: List<List<String>>,
    val caption: String? = null
)

@Immutable
data class PharosGuideCodeExample(
    val code: String,
    val label: String? = null,
    val caption: String? = null,
    val insertLabel: String? = null,
    val onInsert: (() -> Unit)? = null
)

@Immutable
data class PharosGuideItem(
    val id: String,
    val title: String,
    val body: String,
    val keywords: List<String> = emptyList(),
    val codeExamples: List<PharosGuideCodeExample> = emptyList(),
    val table: PharosGuideTable? = null,
    val callout: PharosGuideCallout? = null
)

@Immutable
data class PharosGuideSection(
    val id: String,
    val title: String,
    val summary: String? = null,
    val items: List<PharosGuideItem>,
    val initiallyExpanded: Boolean = true
)

@Immutable
private data class PharosGuideLabels(
    val back: String,
    val searchPlaceholder: String,
    val clearSearch: String,
    val emptyTitle: String,
    val emptyDescription: String,
    val copy: String,
    val copied: String,
    val insert: String,
    val expanded: String,
    val collapsed: String
)

private fun defaultGuideLabels(locale: Locale): PharosGuideLabels {
    return if (locale.language.equals("ru", ignoreCase = true)) {
        PharosGuideLabels(
            back = "Назад",
            searchPlaceholder = "Поиск по справке",
            clearSearch = "Очистить поиск",
            emptyTitle = "Ничего не найдено",
            emptyDescription = "Попробуйте другой запрос или очистите фильтр поиска.",
            copy = "Копировать",
            copied = "Скопировано",
            insert = "Вставить",
            expanded = "Развёрнуто",
            collapsed = "Свёрнуто"
        )
    } else {
        PharosGuideLabels(
            back = "Back",
            searchPlaceholder = "Search guide",
            clearSearch = "Clear search",
            emptyTitle = "No matches found",
            emptyDescription = "Try a different keyword or clear the search query.",
            copy = "Copy",
            copied = "Copied",
            insert = "Insert",
            expanded = "Expanded",
            collapsed = "Collapsed"
        )
    }
}

/**
 * Case-insensitive substring filter across section titles/summaries, item titles/bodies/keywords,
 * code examples, comparison tables, and callouts.
 */
internal fun filterGuideSections(
    sections: List<PharosGuideSection>,
    query: String
): List<PharosGuideSection> {
    val needle = query.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return sections

    return sections.mapNotNull { section ->
        if (section.title.matchesQuery(needle) || section.summary.matchesQuery(needle)) {
            section
        } else {
            val matchedItems = section.items.filter { item -> item.matchesQuery(needle) }
            if (matchedItems.isEmpty()) {
                null
            } else {
                section.copy(items = matchedItems)
            }
        }
    }
}

private fun PharosGuideItem.matchesQuery(needle: String): Boolean {
    if (title.matchesQuery(needle) || body.matchesQuery(needle)) return true
    if (keywords.any { it.matchesQuery(needle) }) return true
    if (codeExamples.any { example ->
            example.label.matchesQuery(needle) ||
                example.code.matchesQuery(needle) ||
                example.caption.matchesQuery(needle)
        }
    ) {
        return true
    }
    if (table != null && table.matchesQuery(needle)) return true
    if (callout != null && (callout.title.matchesQuery(needle) || callout.body.matchesQuery(needle))) {
        return true
    }
    return false
}

private fun PharosGuideTable.matchesQuery(needle: String): Boolean {
    if (caption.matchesQuery(needle)) return true
    if (headers.any { it.matchesQuery(needle) }) return true
    return rows.any { row -> row.any { cell -> cell.matchesQuery(needle) } }
}

private fun String?.matchesQuery(needle: String): Boolean {
    if (this.isNullOrEmpty()) return false
    return lowercase(Locale.ROOT).contains(needle)
}

@Composable
fun PharosHelpGuideScreen(
    title: String,
    sections: List<PharosGuideSection>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    searchPlaceholder: String? = null,
    emptyTitle: String? = null,
    emptyDescription: String? = null,
    onCopyCode: ((String) -> Unit)? = null
) {
    val configuration = LocalConfiguration.current
    val locale = configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    val labels = remember(locale) { defaultGuideLabels(locale) }
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var selectedSectionId by rememberSaveable { mutableStateOf(sections.firstOrNull()?.id) }
    val expandedState = remember(sections) {
        mutableStateMapOf<String, Boolean>().apply {
            sections.forEach { section ->
                put(section.id, section.initiallyExpanded)
            }
        }
    }

    val isSearching = query.isNotBlank()
    val filteredSections = remember(sections, query) {
        filterGuideSections(sections, query)
    }

    val resolvedCopy: (String) -> Unit = remember(context, onCopyCode, title) {
        { code ->
            if (onCopyCode != null) {
                onCopyCode(code)
            } else {
                copyGuideCodeToClipboard(context, label = title, code = code)
            }
        }
    }

    val showJumpChips = !isSearching && sections.size > 1
    val firstSectionItemIndex = if (showJumpChips) 2 else 1

    PharosScaffold(
        modifier = modifier,
        topBar = {
            PharosTopBar(
                title = title,
                subtitle = subtitle,
                onBack = onBack,
                backContentDescription = labels.back,
                showBottomHairline = true
            )
        }
    ) { innerPadding ->
        val navBarBottom = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()
        val bottomInset = maxOf(innerPadding.calculateBottomPadding(), navBarBottom)
        val bottomInsetPadding = PaddingValues(bottom = bottomInset)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottomInsetPadding)
                .consumeWindowInsets(bottomInsetPadding)
                .imePadding(),
            contentPadding = PaddingValues(
                start = PharosSpacing.md,
                end = PharosSpacing.md,
                top = innerPadding.calculateTopPadding() + PharosSpacing.sm,
                bottom = PharosSpacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            item(key = "guide_search") {
                PharosSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = searchPlaceholder ?: labels.searchPlaceholder,
                    clearContentDescription = labels.clearSearch
                )
            }

            if (showJumpChips) {
                item(key = "guide_jump_chips") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        itemsIndexed(
                            items = sections,
                            key = { _, section -> "chip_${section.id}" }
                        ) { index, section ->
                            val isSelected = selectedSectionId == section.id
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedSectionId = section.id
                                    expandedState[section.id] = true
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(firstSectionItemIndex + index)
                                    }
                                },
                                label = {
                                    Text(
                                        text = section.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                shape = RoundedCornerShape(PharosCornerRadius.chip),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PharosTheme.colors.accentSoft,
                                    selectedLabelColor = PharosTheme.colors.accentInk
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = PharosTheme.colors.hairline,
                                    selectedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            )
                        }
                    }
                }
            }

            if (filteredSections.isEmpty()) {
                item(key = "guide_empty") {
                    PharosEmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = emptyTitle ?: labels.emptyTitle,
                        description = emptyDescription ?: labels.emptyDescription
                    )
                }
            } else {
                items(
                    items = filteredSections,
                    key = { section -> "section_${section.id}" }
                ) { section ->
                    val isExpanded = isSearching || (expandedState[section.id] ?: section.initiallyExpanded)
                    PharosGuideSectionCard(
                        section = section,
                        expanded = isExpanded,
                        labels = labels,
                        onToggle = {
                            if (!isSearching) {
                                val next = !(expandedState[section.id] ?: section.initiallyExpanded)
                                expandedState[section.id] = next
                                if (next) selectedSectionId = section.id
                            }
                        },
                        onCopyCode = resolvedCopy
                    )
                }
            }
        }
    }
}

@Composable
private fun PharosGuideSectionCard(
    section: PharosGuideSection,
    expanded: Boolean,
    labels: PharosGuideLabels,
    onToggle: () -> Unit,
    onCopyCode: (String) -> Unit
) {
    val isDark = PharosTheme.colors.isDark
    val shape = RoundedCornerShape(PharosCornerRadius.surface)
    val border = if (!isDark) {
        BorderStroke(CardBorderWidth, PharosTheme.colors.hairline)
    } else {
        null
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS),
        label = "guideSectionChevron"
    )
    val sectionStateLabel = if (expanded) labels.expanded else labels.collapsed

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .semantics {
                        heading()
                        stateDescription = sectionStateLabel
                    }
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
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

                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(chevronRotation)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(EXPAND_ANIMATION_MS)) + fadeIn(tween(EXPAND_ANIMATION_MS)),
                exit = shrinkVertically(tween(EXPAND_ANIMATION_MS)) + fadeOut(tween(EXPAND_ANIMATION_MS))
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
private fun PharosGuideItemBlock(
    item: PharosGuideItem,
    labels: PharosGuideLabels,
    onCopyCode: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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
                onCopy = { onCopyCode(example.code) }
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
private fun PharosGuideCodeCard(
    example: PharosGuideCodeExample,
    labels: PharosGuideLabels,
    onCopy: () -> Unit
) {
    var copied by remember(example.code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_DURATION_MS)
            copied = false
        }
    }

    val shape = RoundedCornerShape(PharosCornerRadius.control)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xxs),
        shape = shape,
        color = PharosTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(CardBorderWidth, PharosTheme.colors.hairline)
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
                color = PharosTheme.colors.hairline
            )

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                verticalArrangement = Arrangement.Center
            ) {
                TextButton(
                    onClick = {
                        onCopy()
                        copied = true
                    },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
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
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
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
private fun PharosGuideComparisonTable(
    table: PharosGuideTable,
    modifier: Modifier = Modifier
) {
    if (table.headers.isEmpty() && table.rows.isEmpty()) return

    val rawFontScale = LocalDensity.current.fontScale
    val fontScale = rawFontScale.coerceIn(1f, TABLE_FONT_SCALE_MAX)
    val isLargeFontScale = rawFontScale >= TABLE_LARGE_FONT_SCALE
    val columnWidth = TableBaseColumnWidth * fontScale
    val columnCount = maxOf(
        table.headers.size,
        table.rows.maxOfOrNull { it.size } ?: 0
    )
    if (columnCount == 0) return

    val shape = RoundedCornerShape(PharosCornerRadius.control)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xxs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(CardBorderWidth, PharosTheme.colors.hairline)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val fitToViewport = columnCount <= 2 ||
                    (columnCount == 3 && !isLargeFontScale && maxWidth >= TableThreeColumnMinWidth)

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
    Column(modifier = modifier) {
        if (table.headers.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PharosTheme.colors.surfaceSubtle)
            ) {
                for (column in 0 until columnCount) {
                    val cellModifier = if (fixedColumnWidth != null) {
                        Modifier.width(fixedColumnWidth)
                    } else {
                        Modifier.weight(1f)
                    }
                    Text(
                        text = table.headers.getOrNull(column).orEmpty(),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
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
                color = PharosTheme.colors.hairline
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
                    color = PharosTheme.colors.hairline
                )
            }
        }
    }
}

@Composable
private fun PharosGuideCalloutCard(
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
        PharosCalloutTone.INFO -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        PharosCalloutTone.CAUTION -> extendedColors.warning.copy(alpha = 0.10f)
    }
    val shape = RoundedCornerShape(PharosCornerRadius.control)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xxs)
            .clip(shape)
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
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (!callout.title.isNullOrBlank()) {
                Text(
                    text = callout.title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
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

private fun copyGuideCodeToClipboard(context: Context, label: String, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, code))
}
