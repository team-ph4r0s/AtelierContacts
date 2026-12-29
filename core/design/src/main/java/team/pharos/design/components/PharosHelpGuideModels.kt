package team.pharos.design.components

import androidx.compose.runtime.Immutable
import java.util.Locale

internal const val GUIDE_LARGE_FONT_SCALE = 1.3f
internal const val GUIDE_TABLE_FONT_SCALE_MAX = 1.6f
internal const val GUIDE_TABLE_BASE_COLUMN_WIDTH_DP = 148f
internal const val GUIDE_TABLE_TWO_COLUMN_LARGE_FONT_MIN_WIDTH_DP = 240f
internal const val GUIDE_TABLE_THREE_COLUMN_MIN_WIDTH_DP = 280f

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
internal data class PharosGuideLabels(
    val back: String,
    val searchPlaceholder: String,
    val clearSearch: String,
    val emptyTitle: String,
    val emptyDescription: String,
    val copy: String,
    val copied: String,
    val insert: String,
    val expanded: String,
    val collapsed: String,
    val expandAction: String,
    val collapseAction: String
)

internal object PharosGuideContentTypes {
    const val SEARCH = "guide_search"
    const val JUMP_CHIPS = "guide_jump_chips"
    const val EMPTY = "guide_empty"
    const val SECTION = "guide_section"
    const val JUMP_CHIP = "guide_jump_chip"
}

private val RussianGuideLabels = PharosGuideLabels(
    back = "Назад",
    searchPlaceholder = "Поиск по справке",
    clearSearch = "Очистить поиск",
    emptyTitle = "Ничего не найдено",
    emptyDescription = "Попробуйте другой запрос или очистите фильтр поиска.",
    copy = "Копировать",
    copied = "Скопировано",
    insert = "Вставить",
    expanded = "Развёрнуто",
    collapsed = "Свёрнуто",
    expandAction = "Развернуть раздел",
    collapseAction = "Свернуть раздел"
)

private val EnglishGuideLabels = PharosGuideLabels(
    back = "Back",
    searchPlaceholder = "Search guide",
    clearSearch = "Clear search",
    emptyTitle = "No matches found",
    emptyDescription = "Try a different keyword or clear the search query.",
    copy = "Copy",
    copied = "Copied",
    insert = "Insert",
    expanded = "Expanded",
    collapsed = "Collapsed",
    expandAction = "Expand section",
    collapseAction = "Collapse section"
)

internal fun isRussianGuideLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun resolveGuideLocale(
    configurationLocale: Locale?,
    defaultLocale: Locale = Locale.getDefault()
): Locale = configurationLocale ?: defaultLocale

internal fun defaultGuideLabels(locale: Locale = Locale.getDefault()): PharosGuideLabels =
    if (isRussianGuideLocale(locale)) RussianGuideLabels else EnglishGuideLabels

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

internal fun buildInitialGuideExpandedState(
    sections: List<PharosGuideSection>
): Map<String, Boolean> = sections.associate { section ->
    section.id to section.initiallyExpanded
}

internal fun resolveGuideSectionExpanded(
    section: PharosGuideSection,
    isSearching: Boolean,
    expandedState: Map<String, Boolean>
): Boolean = isSearching || (expandedState[section.id] ?: section.initiallyExpanded)

internal fun nextGuideSectionExpanded(
    currentExpanded: Boolean?,
    initiallyExpanded: Boolean
): Boolean = !(currentExpanded ?: initiallyExpanded)

internal fun shouldShowGuideJumpChips(
    sections: List<PharosGuideSection>,
    isSearching: Boolean
): Boolean = !isSearching && sections.size > 1

internal fun guideSectionLazyItemIndex(
    sectionIndex: Int,
    showJumpChips: Boolean
): Int {
    val headerItems = if (showJumpChips) 2 else 1
    return headerItems + sectionIndex.coerceAtLeast(0)
}

internal fun computeGuideTableColumnCount(table: PharosGuideTable): Int =
    maxOf(
        table.headers.size,
        table.rows.maxOfOrNull { it.size } ?: 0
    )

internal fun computeGuideTableColumnWidthDp(fontScale: Float): Float {
    val normalizedScale = if (fontScale.isFinite()) {
        fontScale.coerceIn(1f, GUIDE_TABLE_FONT_SCALE_MAX)
    } else {
        1f
    }
    return GUIDE_TABLE_BASE_COLUMN_WIDTH_DP * normalizedScale
}

internal fun shouldFitGuideTableToViewport(
    columnCount: Int,
    availableWidthDp: Float,
    fontScale: Float
): Boolean {
    if (columnCount <= 1) return true
    if (availableWidthDp.isNaN()) return false
    val safeFontScale = if (fontScale.isFinite()) fontScale else 1f
    val isLargeFontScale = safeFontScale >= GUIDE_LARGE_FONT_SCALE
    return when (columnCount) {
        2 -> !isLargeFontScale || availableWidthDp >= GUIDE_TABLE_TWO_COLUMN_LARGE_FONT_MIN_WIDTH_DP
        3 -> !isLargeFontScale && availableWidthDp >= GUIDE_TABLE_THREE_COLUMN_MIN_WIDTH_DP
        else -> false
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
