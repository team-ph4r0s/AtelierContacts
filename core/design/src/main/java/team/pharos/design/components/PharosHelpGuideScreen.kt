package team.pharos.design.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.tokens.PharosSpacing

private val GuideListSpacing = Arrangement.spacedBy(PharosSpacing.md)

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
    val configLocale = if (configuration.locales.isEmpty) null else configuration.locales[0]
    val locale = resolveGuideLocale(
        configurationLocale = configLocale,
        defaultLocale = Locale.getDefault()
    )
    val labels = defaultGuideLabels(locale)
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var selectedSectionId by rememberSaveable { mutableStateOf(sections.firstOrNull()?.id) }
    val expandedState = remember(sections) {
        mutableStateMapOf<String, Boolean>().apply {
            putAll(buildInitialGuideExpandedState(sections))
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
    val onQueryChange: (String) -> Unit = remember {
        { nextQuery -> query = nextQuery }
    }
    val onClearSearch: () -> Unit = remember {
        { query = "" }
    }

    val showJumpChips = shouldShowGuideJumpChips(sections, isSearching)
    val onSelectJumpChip: (Int, PharosGuideSection) -> Unit = remember(
        showJumpChips,
        expandedState,
        coroutineScope,
        listState
    ) {
        { index, section ->
            selectedSectionId = section.id
            expandedState[section.id] = true
            val targetIndex = guideSectionLazyItemIndex(
                sectionIndex = index,
                showJumpChips = showJumpChips
            )
            coroutineScope.launch {
                listState.animateScrollToItem(targetIndex)
            }
        }
    }
    val onToggleSection: (PharosGuideSection) -> Unit = remember(isSearching, expandedState) {
        { section ->
            if (!isSearching) {
                val next = nextGuideSectionExpanded(
                    currentExpanded = expandedState[section.id],
                    initiallyExpanded = section.initiallyExpanded
                )
                expandedState[section.id] = next
                if (next) selectedSectionId = section.id
            }
        }
    }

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
        val bottomInsetPadding = remember(bottomInset) { PaddingValues(bottom = bottomInset) }
        val startPadding = innerPadding.calculateStartPadding(layoutDirection)
        val endPadding = innerPadding.calculateEndPadding(layoutDirection)
        val topPadding = innerPadding.calculateTopPadding()
        val contentPadding = remember(startPadding, endPadding, topPadding) {
            PaddingValues(
                start = startPadding + PharosSpacing.md,
                end = endPadding + PharosSpacing.md,
                top = topPadding + PharosSpacing.sm,
                bottom = PharosSpacing.xl
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottomInsetPadding)
                .consumeWindowInsets(bottomInsetPadding)
                .imePadding(),
            contentPadding = contentPadding,
            verticalArrangement = GuideListSpacing
        ) {
            item(
                key = "guide_search",
                contentType = PharosGuideContentTypes.SEARCH
            ) {
                PharosGuideSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    placeholder = searchPlaceholder ?: labels.searchPlaceholder,
                    clearContentDescription = labels.clearSearch,
                    onClear = onClearSearch
                )
            }

            if (showJumpChips) {
                item(
                    key = "guide_jump_chips",
                    contentType = PharosGuideContentTypes.JUMP_CHIPS
                ) {
                    PharosGuideJumpChipsRow(
                        sections = sections,
                        selectedSectionId = selectedSectionId,
                        onSelectSection = onSelectJumpChip
                    )
                }
            }

            if (filteredSections.isEmpty()) {
                item(
                    key = "guide_empty",
                    contentType = PharosGuideContentTypes.EMPTY
                ) {
                    PharosEmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = emptyTitle ?: labels.emptyTitle,
                        description = emptyDescription ?: labels.emptyDescription,
                        actionLabel = if (isSearching) labels.clearSearch else null,
                        onAction = if (isSearching) onClearSearch else null
                    )
                }
            } else {
                items(
                    items = filteredSections,
                    key = { section -> "section_${section.id}" },
                    contentType = { PharosGuideContentTypes.SECTION }
                ) { section ->
                    val isExpanded = resolveGuideSectionExpanded(
                        section = section,
                        isSearching = isSearching,
                        expandedState = expandedState
                    )
                    PharosGuideSectionCard(
                        section = section,
                        expanded = isExpanded,
                        collapsible = !isSearching,
                        labels = labels,
                        onToggle = onToggleSection,
                        onCopyCode = resolvedCopy
                    )
                }
            }
        }
    }
}

private fun copyGuideCodeToClipboard(context: Context, label: String, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, code))
}
