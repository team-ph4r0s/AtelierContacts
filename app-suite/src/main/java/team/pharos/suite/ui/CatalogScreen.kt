package team.pharos.suite.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.suite.R
import team.pharos.sync.update.UpdateFailureReason

private val HairlineThickness = 0.5.dp
private val RefreshSpinnerSize = 18.dp
private val RefreshSpinnerStroke = 2.dp
private val NoticeIconSize = 20.dp
private val CatalogContentPadding = PaddingValues(bottom = 104.dp)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val FilterChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val SpacingXs = Arrangement.spacedBy(PharosSpacing.xs)
private val SpacingXxs = Arrangement.spacedBy(PharosSpacing.xxs)
private val SpacingTwoDp = Arrangement.spacedBy(2.dp)
private val CatalogSectionModifier = Modifier
    .fillMaxWidth()
    .padding(
        start = PharosSpacing.screenHorizontal,
        end = PharosSpacing.screenHorizontal,
        bottom = PharosSpacing.sm
    )
private val CatalogFilterModifier = Modifier
    .fillMaxWidth()
    .padding(
        start = PharosSpacing.screenHorizontal,
        end = PharosSpacing.screenHorizontal,
        bottom = PharosSpacing.xs
    )
private val CatalogDividerModifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)

private enum class CatalogListItemType {
    SUMMARY,
    SEARCH,
    SELF_UPDATE,
    VERIFICATION_NOTICE,
    FILTERS,
    EMPTY,
    APP_ROW
}

@Composable
fun CatalogScreen(
    uiState: SuiteUiState,
    isRu: Boolean,
    onRefresh: () -> Unit,
    onFilterChange: (CatalogFilter) -> Unit,
    onAppClick: (String) -> Unit,
    onPrimaryAction: (SuiteAppItemState) -> Unit,
    onCancelInstall: (String) -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val filteredApps = remember(uiState.apps, uiState.catalogFilter, searchQuery, locale) {
        filterCatalogApps(
            apps = uiState.apps,
            filter = uiState.catalogFilter,
            query = searchQuery,
            locale = locale
        )
    }
    val selfUpdateHubState = uiState.hubState?.takeIf { it.hasUpdate || it.installStage.isActive() }
    val releaseCheckIssue = remember(uiState.apps, uiState.hubState) {
        resolveReleaseCheckIssue(uiState)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosTopBar(
            title = stringResource(R.string.app_name),
            actions = {
                IconButton(
                    onClick = onRefresh,
                    enabled = !uiState.isRefreshing,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    if (uiState.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(RefreshSpinnerSize),
                            strokeWidth = RefreshSpinnerStroke,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.suite_action_check_updates),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                IconButton(
                    onClick = onOpenHelp,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = stringResource(R.string.suite_tab_help),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            showBottomHairline = false
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = CatalogContentPadding
        ) {
            item(key = "catalog_summary", contentType = CatalogListItemType.SUMMARY) {
                CatalogSummaryLine(
                    installedCount = uiState.installedCount,
                    totalCount = uiState.apps.size,
                    updateCount = uiState.updateCount,
                    isQueueRunning = uiState.isQueueRunning,
                    updateQueueCompleted = uiState.updateQueueCompleted,
                    updateQueueTotal = uiState.updateQueueTotal,
                    releaseCheckIssue = releaseCheckIssue,
                    isRu = isRu,
                    locale = locale,
                    modifier = CatalogSectionModifier
                )
            }

            item(key = "catalog_search", contentType = CatalogListItemType.SEARCH) {
                PharosSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = if (isRu) "Поиск приложений" else "Search apps",
                    clearContentDescription = stringResource(R.string.suite_action_clear),
                    modifier = CatalogSectionModifier
                )
            }

            if (selfUpdateHubState != null) {
                item(key = "hub_self_update", contentType = CatalogListItemType.SELF_UPDATE) {
                    val onBannerClickStable = remember(selfUpdateHubState.entry.id, onAppClick) {
                        { onAppClick(selfUpdateHubState.entry.id) }
                    }
                    val onUpdateClickStable = remember(selfUpdateHubState, onPrimaryAction) {
                        { onPrimaryAction(selfUpdateHubState) }
                    }
                    val onCancelClickStable = remember(selfUpdateHubState.entry.id, onCancelInstall) {
                        { onCancelInstall(selfUpdateHubState.entry.id) }
                    }
                    SelfUpdateBanner(
                        hubState = selfUpdateHubState,
                        isRu = isRu,
                        onBannerClick = onBannerClickStable,
                        onUpdateClick = onUpdateClickStable,
                        onCancelClick = onCancelClickStable,
                        modifier = CatalogSectionModifier
                    )
                }
            }

            item(key = "offline_update_notice", contentType = CatalogListItemType.VERIFICATION_NOTICE) {
                OfflineVerificationStrip(
                    isRu = isRu,
                    onClick = onOpenHelp,
                    modifier = CatalogSectionModifier
                )
            }

            item(key = "catalog_filters", contentType = CatalogListItemType.FILTERS) {
                CatalogFilterRow(
                    selectedFilter = uiState.catalogFilter,
                    updateCount = uiState.updateCount,
                    locale = locale,
                    onFilterChange = onFilterChange,
                    modifier = CatalogFilterModifier
                )
            }

            if (filteredApps.isEmpty()) {
                item(key = "catalog_empty", contentType = CatalogListItemType.EMPTY) {
                    CatalogFilteredEmptyState(
                        filter = uiState.catalogFilter,
                        hasSearchQuery = searchQuery.isNotBlank(),
                        releaseCheckIssue = releaseCheckIssue,
                        isRu = isRu,
                        onClearSearch = { searchQuery = "" },
                        onShowAll = {
                            searchQuery = ""
                            onFilterChange(CatalogFilter.ALL)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = PharosSpacing.md)
                    )
                }
            } else {
                itemsIndexed(
                    items = filteredApps,
                    key = { _, item -> item.entry.id },
                    contentType = { _, _ -> CatalogListItemType.APP_ROW }
                ) { index, item ->
                    val onRowClickStable = remember(item.entry.id, onAppClick) {
                        { onAppClick(item.entry.id) }
                    }
                    val onPrimaryActionStable = remember(item, onPrimaryAction) {
                        { onPrimaryAction(item) }
                    }
                    val onCancelStable = remember(item.entry.id, onCancelInstall) {
                        { onCancelInstall(item.entry.id) }
                    }
                    CatalogAppRow(
                        item = item,
                        isRu = isRu,
                        onRowClick = onRowClickStable,
                        onPrimaryAction = onPrimaryActionStable,
                        onCancelInstall = onCancelStable
                    )
                    if (index < filteredApps.lastIndex) {
                        HorizontalDivider(
                            thickness = HairlineThickness,
                            color = PharosTheme.colors.hairline,
                            modifier = CatalogDividerModifier
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogSummaryLine(
    installedCount: Int,
    totalCount: Int,
    updateCount: Int,
    isQueueRunning: Boolean,
    updateQueueCompleted: Int,
    updateQueueTotal: Int,
    releaseCheckIssue: UpdateFailureReason?,
    isRu: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val summary = remember(
        installedCount,
        totalCount,
        updateCount,
        isQueueRunning,
        updateQueueCompleted,
        updateQueueTotal,
        releaseCheckIssue,
        isRu,
        locale
    ) {
        val base = buildCatalogSummaryText(
            installedCount = installedCount,
            totalCount = totalCount,
            updateCount = updateCount,
            releaseCheckIssue = releaseCheckIssue,
            isRu = isRu,
            locale = locale
        )
        if (isQueueRunning && updateQueueTotal > 0) {
            val queuePart = buildUpdateQueueSummaryText(
                completed = updateQueueCompleted,
                total = updateQueueTotal,
                isRu = isRu,
                locale = locale
            )
            "$base · $queuePart"
        } else {
            base
        }
    }
    val baseBodyMedium = MaterialTheme.typography.bodyMedium
    val summaryStyle = remember(baseBodyMedium) {
        baseBodyMedium.copy(fontFeatureSettings = CATALOG_TABULAR_NUMBERS)
    }

    Text(
        text = summary,
        style = summaryStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun OfflineVerificationStrip(
    isRu: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= CATALOG_LARGE_FONT_SCALE_THRESHOLD
    val noticeBody = remember(isRu) { buildOfflineVerificationNoticeText(isRu) }
    val hairlineColor = PharosTheme.colors.hairline
    val stripBorder = remember(hairlineColor) { BorderStroke(HairlineThickness, hairlineColor) }

    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clip(ControlShape)
            .clickable(role = Role.Button, onClick = onClick),
        shape = ControlShape,
        color = PharosTheme.colors.surfaceSubtle,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = stripBorder,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(NoticeIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = SpacingTwoDp
            ) {
                Text(
                    text = stringResource(R.string.suite_offline_callout_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = noticeBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLargeFontScale) 4 else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(NoticeIconSize)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogFilterRow(
    selectedFilter: CatalogFilter,
    updateCount: Int,
    locale: Locale,
    onFilterChange: (CatalogFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val allLabel = stringResource(R.string.suite_catalog_filter_all)
    val installedLabel = stringResource(R.string.suite_catalog_filter_installed)
    val updatesBaseLabel = stringResource(R.string.suite_catalog_filter_updates)
    val updatesLabel = remember(updatesBaseLabel, updateCount, locale) {
        formatFilterUpdatesLabel(
            baseLabel = updatesBaseLabel,
            updateCount = updateCount,
            locale = locale
        )
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = SpacingXs,
        verticalArrangement = SpacingXxs
    ) {
        CatalogFilterChip(
            label = allLabel,
            selected = selectedFilter == CatalogFilter.ALL,
            onClick = { onFilterChange(CatalogFilter.ALL) }
        )
        CatalogFilterChip(
            label = installedLabel,
            selected = selectedFilter == CatalogFilter.INSTALLED,
            onClick = { onFilterChange(CatalogFilter.INSTALLED) }
        )
        CatalogFilterChip(
            label = updatesLabel,
            selected = selectedFilter == CatalogFilter.UPDATES,
            onClick = { onFilterChange(CatalogFilter.UPDATES) }
        )
    }
}

@Composable
private fun CatalogFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val baseLabelLarge = MaterialTheme.typography.labelLarge
    val chipTextStyle = remember(baseLabelLarge) {
        baseLabelLarge.copy(fontFeatureSettings = CATALOG_TABULAR_NUMBERS)
    }

    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = FilterChipShape,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        label = {
            Text(
                text = label,
                style = chipTextStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    )
}

@Composable
private fun CatalogFilteredEmptyState(
    filter: CatalogFilter,
    hasSearchQuery: Boolean,
    releaseCheckIssue: UpdateFailureReason?,
    isRu: Boolean,
    onClearSearch: () -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (hasSearchQuery) {
        PharosEmptyState(
            icon = Icons.Rounded.FilterListOff,
            title = if (isRu) "Ничего не найдено" else "No matching apps",
            description = if (isRu) {
                "Попробуйте другой запрос или сбросьте поиск, чтобы увидеть весь каталог."
            } else {
                "Try another search term or clear search to view the full catalog."
            },
            actionLabel = stringResource(R.string.suite_action_clear),
            onAction = onClearSearch,
            modifier = modifier
        )
    } else if (filter == CatalogFilter.UPDATES) {
        when (releaseCheckIssue) {
            UpdateFailureReason.NETWORK_ERROR -> PharosEmptyState(
                icon = Icons.Rounded.CloudOff,
                title = if (isRu) "Нет связи с GitHub" else "Can't reach GitHub",
                description = if (isRu) {
                    "Не удалось связаться с GitHub. Проверьте подключение к сети и попробуйте снова."
                } else {
                    "Couldn't reach GitHub. Check your network connection and try again."
                },
                modifier = modifier
            )
            UpdateFailureReason.RATE_LIMITED -> PharosEmptyState(
                icon = Icons.Rounded.Schedule,
                title = if (isRu) "Лимит запросов GitHub" else "GitHub rate limit reached",
                description = if (isRu) {
                    "Лимит запросов GitHub. Повторите позже."
                } else {
                    "GitHub rate limit reached. Try again later."
                },
                modifier = modifier
            )
            else -> PharosEmptyState(
                icon = Icons.Rounded.CheckCircleOutline,
                title = stringResource(R.string.suite_updates_empty_title),
                description = stringResource(R.string.suite_updates_empty_body),
                modifier = modifier
            )
        }
    } else {
        PharosEmptyState(
            icon = Icons.Rounded.FilterListOff,
            title = stringResource(R.string.suite_catalog_empty_filter_title),
            description = stringResource(R.string.suite_catalog_empty_filter_body),
            actionLabel = stringResource(R.string.suite_action_show_all),
            onAction = onShowAll,
            modifier = modifier
        )
    }
}

internal fun resolveReleaseCheckIssue(uiState: SuiteUiState): UpdateFailureReason? {
    val allItems = buildList {
        uiState.hubState?.let(::add)
        addAll(uiState.apps)
    }
    if (allItems.isEmpty() || allItems.any { it.latestRelease != null }) return null
    val errors = allItems.mapNotNull { it.releaseError }
    if (errors.isEmpty()) return null
    return when {
        errors.all { it == UpdateFailureReason.RATE_LIMITED } -> UpdateFailureReason.RATE_LIMITED
        errors.all {
            it == UpdateFailureReason.NETWORK_ERROR || it == UpdateFailureReason.RATE_LIMITED
        } -> UpdateFailureReason.NETWORK_ERROR
        else -> null
    }
}

internal fun filterCatalogApps(
    apps: List<SuiteAppItemState>,
    filter: CatalogFilter,
    query: String,
    locale: Locale = Locale.getDefault()
): List<SuiteAppItemState> {
    val byFilter = when (filter) {
        CatalogFilter.ALL -> apps
        CatalogFilter.INSTALLED -> apps.filter { it.installed.isInstalled }
        CatalogFilter.UPDATES -> apps.filter { it.hasUpdate }
    }
    val needle = query.trim().lowercase(locale)
    if (needle.isEmpty()) return byFilter
    return byFilter.filter { item ->
        val entry = item.entry
        entry.displayName.lowercase(locale).contains(needle) ||
            entry.shortName.lowercase(locale).contains(needle) ||
            entry.id.lowercase(locale).contains(needle) ||
            entry.summaryEn.lowercase(locale).contains(needle) ||
            entry.summaryRu.lowercase(locale).contains(needle) ||
            entry.highlightsEn.any { it.lowercase(locale).contains(needle) } ||
            entry.highlightsRu.any { it.lowercase(locale).contains(needle) }
    }
}

internal fun buildOfflineVerificationNoticeText(isRu: Boolean): String = if (isRu) {
    "Pharos Suite проверяет целостность и подпись файла перед передачей обновления Android."
} else {
    "Pharos Suite verifies file integrity and signature before Android installs an update."
}

internal fun formatFilterUpdatesLabel(
    baseLabel: String,
    updateCount: Int,
    locale: Locale = Locale.getDefault()
): String = if (updateCount > 0) {
    String.format(locale, "%s (%d)", baseLabel, updateCount)
} else {
    baseLabel
}

internal fun buildUpdateQueueSummaryText(
    completed: Int,
    total: Int,
    isRu: Boolean,
    locale: Locale = Locale.getDefault()
): String {
    val safeCompleted = completed.coerceIn(0, total.coerceAtLeast(0))
    val safeTotal = total.coerceAtLeast(0)
    return if (isRu) {
        String.format(locale, "Обновление: %d из %d", safeCompleted, safeTotal)
    } else {
        String.format(locale, "Updating: %d of %d", safeCompleted, safeTotal)
    }
}

internal fun buildCatalogSummaryText(
    installedCount: Int,
    totalCount: Int,
    updateCount: Int,
    releaseCheckIssue: UpdateFailureReason?,
    isRu: Boolean,
    locale: Locale = Locale.getDefault()
): String {
    val installedPart = if (isRu) {
        String.format(locale, "Установлено %d из %d", installedCount, totalCount)
    } else {
        String.format(locale, "Installed %d of %d", installedCount, totalCount)
    }
    if (updateCount == 0 && releaseCheckIssue != null) {
        val issuePart = when (releaseCheckIssue) {
            UpdateFailureReason.RATE_LIMITED -> if (isRu) {
                "Лимит запросов GitHub. Повторите позже."
            } else {
                "GitHub rate limit. Try again later."
            }
            else -> if (isRu) "Нет связи с GitHub" else "Can't reach GitHub"
        }
        return "$installedPart · $issuePart"
    }
    if (installedCount == 0 && updateCount == 0) {
        return installedPart
    }
    val statusPart = when {
        updateCount > 0 && isRu -> String.format(locale, "%d %s", updateCount, russianUpdateNoun(updateCount))
        updateCount > 0 -> String.format(
            locale,
            "%d %s",
            updateCount,
            if (updateCount == 1) "update" else "updates"
        )
        isRu -> "актуально"
        else -> "up to date"
    }
    return "$installedPart · $statusPart"
}

internal fun russianUpdateNoun(count: Int): String {
    val mod100 = kotlin.math.abs(count) % 100
    val mod10 = kotlin.math.abs(count) % 10
    return when {
        mod100 in 11..14 -> "обновлений"
        mod10 == 1 -> "обновление"
        mod10 in 2..4 -> "обновления"
        else -> "обновлений"
    }
}
