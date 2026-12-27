package team.pharos.suite.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.sync.update.UpdateFailureReason

private val AppIconSize = 48.dp
private val AppIconCornerRadius = 12.dp
private val AppAccentBarWidth = 3.dp
private val AppAccentBarHeight = 44.dp
private val AppAccentBarShape = RoundedCornerShape(2.dp)
private val BannerAccentBarWidth = 3.dp
private val HairlineThickness = 0.5.dp
private val RefreshSpinnerSize = 18.dp
private val RefreshSpinnerStroke = 2.dp
private val NoticeIconSize = 20.dp
private val ProgressHeight = 4.dp
private val ActionButtonMinHeight = 38.dp
private val ActionButtonContentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
private val CatalogBottomPadding = 104.dp
private const val TABULAR_NUMBERS = "tnum"
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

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
    val filteredApps = remember(uiState.apps, uiState.catalogFilter) {
        when (uiState.catalogFilter) {
            CatalogFilter.ALL -> uiState.apps
            CatalogFilter.INSTALLED -> uiState.apps.filter { it.installed.isInstalled }
            CatalogFilter.UPDATES -> uiState.apps.filter { it.hasUpdate }
        }
    }
    val hubState = uiState.hubState
    val showSelfUpdateBanner = hubState != null && (hubState.hasUpdate || hubState.installStage.isActive())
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
            contentPadding = PaddingValues(bottom = CatalogBottomPadding)
        ) {
            item(key = "catalog_summary") {
                CatalogSummaryLine(
                    installedCount = uiState.installedCount,
                    totalCount = uiState.apps.size,
                    updateCount = uiState.updateCount,
                    releaseCheckIssue = releaseCheckIssue,
                    isRu = isRu,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            bottom = PharosSpacing.sm
                        )
                )
            }

            if (showSelfUpdateBanner && hubState != null) {
                item(key = "hub_self_update") {
                    SelfUpdateBanner(
                        hubState = hubState,
                        isRu = isRu,
                        onBannerClick = { onAppClick(hubState.entry.id) },
                        onUpdateClick = { onPrimaryAction(hubState) },
                        onCancelClick = { onCancelInstall(hubState.entry.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PharosSpacing.screenHorizontal,
                                end = PharosSpacing.screenHorizontal,
                                bottom = PharosSpacing.sm
                            )
                    )
                }
            }

            item(key = "offline_update_notice") {
                OfflineUpdateNoticeStrip(
                    onClick = onOpenHelp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            bottom = PharosSpacing.sm
                        )
                )
            }

            item(key = "catalog_filters") {
                CatalogFilterRow(
                    selectedFilter = uiState.catalogFilter,
                    updateCount = uiState.updateCount,
                    onFilterChange = onFilterChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            bottom = PharosSpacing.xs
                        )
                )
            }

            if (filteredApps.isEmpty()) {
                item(key = "catalog_empty") {
                    CatalogFilteredEmptyState(
                        filter = uiState.catalogFilter,
                        releaseCheckIssue = releaseCheckIssue,
                        isRu = isRu,
                        onShowAll = { onFilterChange(CatalogFilter.ALL) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = PharosSpacing.md)
                    )
                }
            } else {
                itemsIndexed(
                    items = filteredApps,
                    key = { _, item -> item.entry.id }
                ) { index, item ->
                    CatalogAppRow(
                        item = item,
                        isRu = isRu,
                        onRowClick = { onAppClick(item.entry.id) },
                        onPrimaryAction = { onPrimaryAction(item) },
                        onCancelInstall = { onCancelInstall(item.entry.id) }
                    )
                    if (index < filteredApps.lastIndex) {
                        HorizontalDivider(
                            thickness = HairlineThickness,
                            color = PharosTheme.colors.hairline,
                            modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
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
    releaseCheckIssue: UpdateFailureReason?,
    isRu: Boolean,
    modifier: Modifier = Modifier
) {
    val summary = remember(installedCount, totalCount, updateCount, releaseCheckIssue, isRu) {
        buildCatalogSummaryText(
            installedCount = installedCount,
            totalCount = totalCount,
            updateCount = updateCount,
            releaseCheckIssue = releaseCheckIssue,
            isRu = isRu
        )
    }
    Text(
        text = summary,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontFeatureSettings = TABULAR_NUMBERS
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun SelfUpdateBanner(
    hubState: SuiteAppItemState,
    isRu: Boolean,
    onBannerClick: () -> Unit,
    onUpdateClick: () -> Unit,
    onCancelClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val version = hubState.latestRelease?.versionName.orEmpty()
    val title = when {
        version.isNotBlank() && isRu -> "Обновить Pharos Suite до v$version"
        version.isNotBlank() -> "Update Pharos Suite to v$version"
        else -> stringResource(R.string.suite_updates_self_title)
    }
    val body = if (version.isNotBlank()) {
        stringResource(R.string.suite_updates_self_body, version)
    } else {
        stringResource(R.string.suite_app_suite_summary)
    }
    val isActive = hubState.installStage.isActive()
    val errorStage = (hubState.installStage as? InstallStage.Error)
        ?.takeIf { it.messageKey != InstallErrorKind.CANCELLED }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .clickable(role = Role.Button, onClick = onBannerClick),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(HairlineThickness, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(BannerAccentBarWidth)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(NoticeIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.sm))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFeatureSettings = TABULAR_NUMBERS
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (errorStage != null) {
                            Text(
                                text = stringResource(installErrorTitleRes(errorStage.messageKey)),
                                style = MaterialTheme.typography.bodySmall,
                                color = PharosTheme.colors.danger,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!isActive) {
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        Button(
                            onClick = onUpdateClick,
                            shape = RoundedCornerShape(PharosCornerRadius.chip),
                            contentPadding = ActionButtonContentPadding,
                            modifier = Modifier.defaultMinSize(minHeight = ActionButtonMinHeight)
                        ) {
                            Text(
                                text = stringResource(R.string.suite_action_update),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                if (isActive) {
                    InlineInstallProgress(
                        stage = hubState.installStage,
                        onCancel = onCancelClick,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineUpdateNoticeStrip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(NoticeIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.suite_offline_callout_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.suite_offline_callout_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                    maxLines = if (isLargeFontScale) 8 else 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(NoticeIconSize)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogFilterRow(
    selectedFilter: CatalogFilter,
    updateCount: Int,
    onFilterChange: (CatalogFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    val allLabel = stringResource(R.string.suite_catalog_filter_all)
    val installedLabel = stringResource(R.string.suite_catalog_filter_installed)
    val updatesBaseLabel = stringResource(R.string.suite_catalog_filter_updates)
    val updatesLabel = if (updateCount > 0) {
        "$updatesBaseLabel ($updateCount)"
    } else {
        updatesBaseLabel
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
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
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(PharosCornerRadius.chip),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFeatureSettings = TABULAR_NUMBERS
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    )
}

@Composable
private fun CatalogFilteredEmptyState(
    filter: CatalogFilter,
    releaseCheckIssue: UpdateFailureReason?,
    isRu: Boolean,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (filter == CatalogFilter.UPDATES) {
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

@Composable
private fun CatalogAppRow(
    item: SuiteAppItemState,
    isRu: Boolean,
    onRowClick: () -> Unit,
    onPrimaryAction: () -> Unit,
    onCancelInstall: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val appAccent = remember(item.entry.accentHex) { Color(item.entry.accentHex) }
    val summary = if (isRu) item.entry.summaryRu else item.entry.summaryEn
    val isInstalling = item.installStage.isActive()
    val hasWarningSignature = item.installed.isInstalled && !item.installed.isOfficialSignature
    val statusText = remember(item, isRu) {
        buildAppStatusText(item = item, isRu = isRu)
    }
    val statusColor = when {
        hasWarningSignature -> PharosTheme.colors.warning
        item.hasUpdate -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val errorStage = item.installStage as? InstallStage.Error
    val visibleError = errorStage?.takeIf { it.messageKey != InstallErrorKind.CANCELLED }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onRowClick)
            .padding(
                horizontal = PharosSpacing.screenHorizontal,
                vertical = PharosSpacing.md
            ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .width(AppAccentBarWidth)
                    .height(AppAccentBarHeight)
                    .clip(AppAccentBarShape)
                    .background(appAccent)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Image(
                painter = painterResource(item.entry.iconResId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(AppIconSize)
                    .clip(RoundedCornerShape(AppIconCornerRadius))
                    .border(
                        width = HairlineThickness,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(AppIconCornerRadius)
                    )
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = item.entry.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (isLargeFontScale) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLargeFontScale) 4 else 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.entry.isOfflineOnly) {
                    Text(
                        text = stringResource(R.string.suite_detail_offline_only_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.accentInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = TABULAR_NUMBERS,
                        fontWeight = if (item.hasUpdate || hasWarningSignature) {
                            FontWeight.Medium
                        } else {
                            FontWeight.Normal
                        }
                    ),
                    color = statusColor,
                    maxLines = if (isLargeFontScale) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp)
                )
                if (visibleError != null) {
                    Text(
                        text = stringResource(installErrorTitleRes(visibleError.messageKey)),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!isInstalling && !isLargeFontScale) {
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                CatalogActionButton(
                    item = item,
                    onClick = onPrimaryAction,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
        }

        if (isInstalling) {
            InlineInstallProgress(
                stage = item.installStage,
                onCancel = onCancelInstall,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = AppAccentBarWidth + PharosSpacing.xs)
            )
        } else if (isLargeFontScale) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = AppAccentBarWidth + PharosSpacing.xs),
                horizontalArrangement = Arrangement.End
            ) {
                CatalogActionButton(
                    item = item,
                    onClick = onPrimaryAction
                )
            }
        }
    }
}

@Composable
private fun CatalogActionButton(
    item: SuiteAppItemState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(PharosCornerRadius.chip)
    val buttonModifier = modifier.defaultMinSize(minHeight = ActionButtonMinHeight)

    when {
        item.hasUpdate -> Button(
            onClick = onClick,
            shape = shape,
            contentPadding = ActionButtonContentPadding,
            modifier = buttonModifier
        ) {
            Text(
                text = stringResource(R.string.suite_action_update),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false
            )
        }
        !item.installed.isInstalled -> FilledTonalButton(
            onClick = onClick,
            shape = shape,
            contentPadding = ActionButtonContentPadding,
            modifier = buttonModifier
        ) {
            Text(
                text = stringResource(R.string.suite_action_install),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false
            )
        }
        else -> OutlinedButton(
            onClick = onClick,
            shape = shape,
            border = BorderStroke(1.dp, PharosTheme.colors.hairline),
            contentPadding = ActionButtonContentPadding,
            modifier = buttonModifier
        ) {
            Text(
                text = stringResource(R.string.suite_action_open),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun InlineInstallProgress(
    stage: InstallStage,
    onCancel: () -> Unit,
    contentColor: Color,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    modifier: Modifier = Modifier
) {
    val stageLabel = installStageLabel(stage)
    val progressFraction = when (stage) {
        is InstallStage.Downloading -> if (stage.totalBytes > 0L) {
            (stage.bytesRead.toFloat() / stage.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        else -> null
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = stageLabel,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = TABULAR_NUMBERS
                ),
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (progressFraction != null) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ProgressHeight)
                        .clip(RoundedCornerShape(PharosCornerRadius.pill)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = trackColor,
                    strokeCap = StrokeCap.Round
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ProgressHeight)
                        .clip(RoundedCornerShape(PharosCornerRadius.pill)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = trackColor,
                    strokeCap = StrokeCap.Round
                )
            }
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
        IconButton(
            onClick = onCancel,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.suite_action_cancel),
                tint = contentColor
            )
        }
    }
}

@Composable
private fun installStageLabel(stage: InstallStage): String = when (stage) {
    is InstallStage.Downloading -> if (stage.totalBytes > 0L) {
        val percent = ((stage.bytesRead * 100L) / stage.totalBytes).toInt().coerceIn(0, 100)
        stringResource(R.string.suite_stage_downloading_percent, percent)
    } else {
        stringResource(R.string.suite_stage_downloading)
    }
    InstallStage.VerifyingSha256 -> stringResource(R.string.suite_stage_verifying_sha256)
    InstallStage.VerifyingSignature -> stringResource(R.string.suite_stage_verifying_signature)
    InstallStage.Installing -> stringResource(R.string.suite_stage_installing)
    InstallStage.Installed -> stringResource(R.string.suite_stage_installed)
    InstallStage.Idle -> stringResource(R.string.suite_stage_idle)
    is InstallStage.Error -> stringResource(installErrorTitleRes(stage.messageKey))
}

private fun installErrorTitleRes(kind: InstallErrorKind): Int = when (kind) {
    InstallErrorKind.PERMISSION_REQUIRED -> R.string.suite_error_permission_title
    InstallErrorKind.MISSING_ASSET -> R.string.suite_error_manifest_title
    InstallErrorKind.MISSING_CHECKSUMS -> R.string.suite_error_manifest_title
    InstallErrorKind.HASH_MISMATCH -> R.string.suite_error_sha256_title
    InstallErrorKind.SIGNATURE_MISMATCH -> R.string.suite_error_signature_title
    InstallErrorKind.DOWNGRADE_REJECTED -> R.string.suite_error_package_mismatch_title
    InstallErrorKind.OFFLINE_HAS_INTERNET -> R.string.suite_error_package_mismatch_title
    InstallErrorKind.NETWORK_ERROR -> R.string.suite_error_network_title
    InstallErrorKind.BLOCKED_URL -> R.string.suite_error_host_blocked_title
    InstallErrorKind.INSTALL_FAILED -> R.string.suite_error_unknown
    InstallErrorKind.CANCELLED -> R.string.suite_stage_cancelled
}

private fun InstallStage.isActive(): Boolean = when (this) {
    is InstallStage.Downloading,
    InstallStage.VerifyingSha256,
    InstallStage.VerifyingSignature,
    InstallStage.Installing -> true
    InstallStage.Idle,
    InstallStage.Installed,
    is InstallStage.Error -> false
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

private fun buildCatalogSummaryText(
    installedCount: Int,
    totalCount: Int,
    updateCount: Int,
    releaseCheckIssue: UpdateFailureReason?,
    isRu: Boolean
): String {
    val installedPart = if (isRu) {
        "Установлено $installedCount из $totalCount"
    } else {
        "Installed $installedCount of $totalCount"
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
        updateCount > 0 && isRu -> "$updateCount ${russianUpdateNoun(updateCount)}"
        updateCount > 0 -> "$updateCount ${if (updateCount == 1) "update" else "updates"}"
        isRu -> "актуально"
        else -> "up to date"
    }
    return "$installedPart · $statusPart"
}

private fun russianUpdateNoun(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "обновлений"
        mod10 == 1 -> "обновление"
        mod10 in 2..4 -> "обновления"
        else -> "обновлений"
    }
}

private fun buildAppStatusText(
    item: SuiteAppItemState,
    isRu: Boolean
): String {
    if (!item.installed.isInstalled) {
        val latest = item.latestRelease?.versionName?.takeIf { it.isNotBlank() }
        val base = if (isRu) "Не установлено" else "Not installed"
        return if (latest != null) "$base · v$latest" else base
    }

    val currentVersion = item.installed.versionName?.takeIf { it.isNotBlank() }
    val editionLabel = when (item.installed.detectedEdition) {
        AppEdition.OFFLINE -> "Offline"
        AppEdition.STANDARD -> "Standard"
        null -> null
    }

    if (!item.installed.isOfficialSignature) {
        val warningLabel = if (isRu) "Неофициальная подпись" else "Unofficial signature"
        return buildStatusParts(warningLabel, currentVersion?.let { "v$it" }, editionLabel)
    }

    if (item.hasUpdate) {
        val targetVersion = item.latestRelease?.versionName?.takeIf { it.isNotBlank() }
        if (targetVersion != null) {
            return if (isRu) "Обновление до v$targetVersion" else "Update to v$targetVersion"
        }
        return if (isRu) "Доступно обновление" else "Update available"
    }

    val installedLabel = if (isRu) "Установлено" else "Installed"
    return buildStatusParts(installedLabel, currentVersion?.let { "v$it" }, editionLabel)
}

private fun buildStatusParts(vararg parts: String?): String =
    parts.filterNotNull().filter { it.isNotBlank() }.joinToString(separator = " · ")
