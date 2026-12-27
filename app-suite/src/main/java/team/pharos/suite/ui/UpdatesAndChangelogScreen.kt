package team.pharos.suite.ui

import android.graphics.drawable.Drawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosMotion
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.SuiteAppEntry
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.SemVerComparator
import team.pharos.sync.update.UpdateCheckInterval
import team.pharos.sync.update.UpdateFailureReason

private const val BYTES_PER_MIB = 1024.0 * 1024.0
private const val STATUS_PLATE_ALPHA = 0.12f
private const val CHANGELOG_EXPAND_DURATION_MS = 180
private const val CHANGELOG_COLLAPSE_DURATION_MS = 140
private const val CHEVRON_ROTATION_DURATION_MS = 160
private const val GITHUB_RELEASE_PREFIX = "https://github.com/"
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val HairlineBorderWidth = 0.5.dp
private val RefreshSpinnerSize = 20.dp
private val RefreshSpinnerStroke = 2.dp
private val StatusIconPlateSize = 36.dp
private val StatusIconSize = 20.dp
private val PendingIconSize = 40.dp
private val PendingIconCorner = 10.dp
private val ReleaseIconSize = 32.dp
private val ReleaseIconCorner = 8.dp
private val PendingDividerIndent = 68.dp
private val QueueBarHeight = 4.dp
private val ChangelogBodyMaxWidth = 620.dp
private val SmallIconSize = 16.dp
private val ChevronIconSize = 20.dp
private val BadgeCorner = 6.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val SurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val BadgeShape = RoundedCornerShape(BadgeCorner)

private val ScheduleOptions: List<UpdateCheckInterval> = listOf(
    UpdateCheckInterval.EVERY_7_DAYS,
    UpdateCheckInterval.EVERY_14_DAYS,
    UpdateCheckInterval.EVERY_21_DAYS,
    UpdateCheckInterval.EVERY_30_DAYS,
    UpdateCheckInterval.DISABLED
)

private val IsoDateParsers: List<String> = listOf(
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd"
)

private data class ChangelogEntry(
    val key: String,
    val app: SuiteAppEntry,
    val release: GitHubReleaseInfo
)

private sealed interface ChangelogBlock {
    data class Heading(val text: String, val level: Int) : ChangelogBlock
    data class Bullet(val marker: String, val text: String) : ChangelogBlock
    data class Paragraph(val text: String) : ChangelogBlock
}

@Composable
fun UpdatesAndChangelogScreen(
    uiState: SuiteUiState,
    isRu: Boolean,
    onCheckUpdates: () -> Unit,
    onUpdateAll: () -> Unit,
    onAppClick: (String) -> Unit,
    onSelectChangelogApp: (String?) -> Unit,
    onIntervalChange: (UpdateCheckInterval) -> Unit,
    onOpenGitHub: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val pendingUpdates = remember(uiState.apps, uiState.hubState) {
        buildList {
            uiState.hubState?.takeIf { it.hasUpdate }?.let(::add)
            addAll(uiState.apps.filter { it.hasUpdate })
        }
    }

    val changelogEntries = remember(
        uiState.apps,
        uiState.hubState,
        uiState.selectedChangelogAppId
    ) {
        aggregateReleases(uiState)
    }

    var expandedOverrides by remember(uiState.selectedChangelogAppId) {
        mutableStateOf<Map<String, Boolean>>(emptyMap())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosTopBar(
            title = stringResource(R.string.suite_updates_title),
            showBottomHairline = true,
            actions = {
                IconButton(
                    onClick = {
                        if (!uiState.isRefreshing) {
                            haptics.tick()
                            onCheckUpdates()
                        }
                    },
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
                            contentDescription = if (isRu) "Проверить сейчас" else "Check now",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = PharosSpacing.sm,
                bottom = PharosSpacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            item(key = "summary_actions") {
                UpdatesSummaryBlock(
                    uiState = uiState,
                    isRu = isRu,
                    onCheckUpdates = {
                        haptics.confirm()
                        onCheckUpdates()
                    },
                    onUpdateAll = {
                        haptics.confirm()
                        onUpdateAll()
                    },
                    modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                )
            }

            item(key = "schedule_row") {
                UpdateScheduleSection(
                    selectedInterval = uiState.updateInterval,
                    isRu = isRu,
                    onIntervalChange = { interval ->
                        haptics.tick()
                        onIntervalChange(interval)
                    }
                )
            }

            if (pendingUpdates.isNotEmpty()) {
                item(key = "pending_updates") {
                    PendingUpdatesSection(
                        items = pendingUpdates,
                        isRu = isRu,
                        onAppClick = { appId ->
                            haptics.tick()
                            onAppClick(appId)
                        },
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }
            }

            item(key = "changelog_header_and_filters") {
                ChangelogHeaderAndFilters(
                    selectedAppId = uiState.selectedChangelogAppId,
                    isRu = isRu,
                    onSelectApp = { appId ->
                        haptics.tick()
                        onSelectChangelogApp(appId)
                    }
                )
            }

            if (changelogEntries.isEmpty()) {
                item(key = "changelog_empty") {
                    EmptyChangelogBlock(
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }
            } else {
                item(key = "changelog_list") {
                    ChangelogGroupedList(
                        entries = changelogEntries,
                        isRu = isRu,
                        expandedOverrides = expandedOverrides,
                        onToggleEntry = { key, currentlyExpanded ->
                            haptics.tick()
                            expandedOverrides = expandedOverrides + (key to !currentlyExpanded)
                        },
                        onOpenGitHub = { url ->
                            if (url.startsWith(GITHUB_RELEASE_PREFIX)) {
                                haptics.tick()
                                onOpenGitHub(url)
                            }
                        },
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }
            }

            item(key = "offline_update_note") {
                OfflineUpdateNote(
                    modifier = Modifier.padding(
                        horizontal = PharosSpacing.screenHorizontal + PharosSpacing.xxs
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdatesSummaryBlock(
    uiState: SuiteUiState,
    isRu: Boolean,
    onCheckUpdates: () -> Unit,
    onUpdateAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val hasUpdates = uiState.updateCount > 0
    val releaseCheckIssue = remember(uiState.apps, uiState.hubState, hasUpdates) {
        if (hasUpdates) null else resolveReleaseCheckIssue(uiState)
    }
    val border = remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(HairlineBorderWidth, colors.hairline) else null
    }

    val statusText = when {
        hasUpdates -> pluralStringResource(
            R.plurals.suite_updates_available,
            uiState.updateCount,
            uiState.updateCount
        )
        releaseCheckIssue == UpdateFailureReason.RATE_LIMITED -> if (isRu) {
            "Лимит запросов GitHub. Повторите позже."
        } else {
            "GitHub rate limit reached. Try again later."
        }
        releaseCheckIssue == UpdateFailureReason.NETWORK_ERROR -> if (isRu) {
            "Нет связи с GitHub"
        } else {
            "Can't reach GitHub"
        }
        isRu -> "Все установленные приложения актуальны"
        else -> stringResource(R.string.suite_catalog_summary_up_to_date)
    }

    val issueDetailText = when {
        hasUpdates -> null
        releaseCheckIssue == UpdateFailureReason.NETWORK_ERROR -> if (isRu) {
            "Не удалось связаться с GitHub. Проверьте подключение к сети и попробуйте снова."
        } else {
            "Couldn't reach GitHub. Check your network connection and try again."
        }
        else -> null
    }

    val statusIcon = when {
        hasUpdates -> Icons.Rounded.SystemUpdateAlt
        releaseCheckIssue == UpdateFailureReason.NETWORK_ERROR -> Icons.Rounded.CloudOff
        releaseCheckIssue == UpdateFailureReason.RATE_LIMITED -> Icons.Rounded.Schedule
        else -> Icons.Rounded.CheckCircleOutline
    }
    val statusPlateColor = when {
        hasUpdates -> colors.accentSoft
        releaseCheckIssue != null -> colors.warning.copy(alpha = STATUS_PLATE_ALPHA)
        else -> colors.success.copy(alpha = STATUS_PLATE_ALPHA)
    }
    val statusIconTint = when {
        hasUpdates -> colors.accentInk
        releaseCheckIssue != null -> colors.warning
        else -> colors.success
    }

    val lastCheckedText = formatLastChecked(uiState.lastCheckEpochMs, isRu)
    val canUpdateAll = hasUpdates && !uiState.isQueueRunning
    val checkLabel = if (isRu) "Проверить сейчас" else "Check now"
    val updateAllLabel = if (isRu) "Обновить всё" else stringResource(R.string.suite_action_update_all)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SurfaceShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Box(
                    modifier = Modifier
                        .size(StatusIconPlateSize)
                        .clip(CircleShape)
                        .background(statusPlateColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = statusIconTint,
                        modifier = Modifier.size(StatusIconSize)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (issueDetailText != null) {
                        Text(
                            text = issueDetailText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = lastCheckedText,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (uiState.isQueueRunning && uiState.updateQueueTotal > 0) {
                HorizontalDivider(
                    thickness = HairlineBorderWidth,
                    color = colors.hairline
                )
                UpdateQueueProgressStrip(
                    completed = uiState.updateQueueCompleted,
                    total = uiState.updateQueueTotal,
                    isRu = isRu
                )
            }

            if (isLargeFont) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = !uiState.isRefreshing,
                        shape = ControlShape,
                        modifier = Modifier
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            .fillMaxWidth()
                    ) {
                        Text(
                            text = checkLabel,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onUpdateAll,
                        enabled = canUpdateAll,
                        shape = ControlShape,
                        modifier = Modifier
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            .fillMaxWidth()
                    ) {
                        Text(
                            text = updateAllLabel,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = !uiState.isRefreshing,
                        shape = ControlShape,
                        contentPadding = PaddingValues(
                            horizontal = PharosSpacing.sm,
                            vertical = PharosSpacing.xs
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = checkLabel,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onUpdateAll,
                        enabled = canUpdateAll,
                        shape = ControlShape,
                        contentPadding = PaddingValues(
                            horizontal = PharosSpacing.sm,
                            vertical = PharosSpacing.xs
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = updateAllLabel,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateQueueProgressStrip(
    completed: Int,
    total: Int,
    isRu: Boolean
) {
    val safeTotal = total.coerceAtLeast(1)
    val currentStep = (completed + 1).coerceAtMost(safeTotal)
    val progress = (completed.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    val label = if (isRu) {
        "Обновление $currentStep из $safeTotal…"
    } else {
        "Updating $currentStep of $safeTotal…"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = "$completed/$safeTotal",
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            color = MaterialTheme.colorScheme.primary,
            trackColor = PharosTheme.colors.surfaceSubtle,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(QueueBarHeight)
                .clip(CircleShape)
        )
    }
}

@Composable
private fun UpdateScheduleSection(
    selectedInterval: UpdateCheckInterval,
    isRu: Boolean,
    onIntervalChange: (UpdateCheckInterval) -> Unit
) {
    val colors = PharosTheme.colors

    Column(modifier = Modifier.fillMaxWidth()) {
        PharosSectionHeader(
            title = if (isRu) "Расписание проверок" else stringResource(R.string.suite_settings_update_interval)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            items(items = ScheduleOptions, key = { it.name }) { interval ->
                val isSelected = interval == selectedInterval
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        if (!isSelected) onIntervalChange(interval)
                    },
                    label = {
                        Text(
                            text = intervalChipLabel(interval, isRu),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    shape = ChipShape,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = colors.accentSoft,
                        selectedLabelColor = colors.accentInk
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = colors.hairline,
                        selectedBorderColor = colors.accentInk.copy(alpha = 0.28f),
                        borderWidth = HairlineBorderWidth,
                        selectedBorderWidth = HairlineBorderWidth
                    )
                )
            }
        }
    }
}

@Composable
private fun PendingUpdatesSection(
    items: List<SuiteAppItemState>,
    isRu: Boolean,
    onAppClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    PharosGroupedSection(
        title = stringResource(R.string.suite_updates_available_section),
        modifier = modifier
    ) {
        items.forEachIndexed { index, item ->
            PendingUpdateRow(
                item = item,
                isRu = isRu,
                onClick = { onAppClick(item.entry.id) }
            )
            if (index < items.lastIndex) {
                PharosInsetDivider(startIndent = PendingDividerIndent)
            }
        }
    }
}

@Composable
private fun PendingUpdateRow(
    item: SuiteAppItemState,
    isRu: Boolean,
    onClick: () -> Unit
) {
    val currentVersion = item.installed.versionName.orEmpty().trim()
    val targetVersion = item.latestRelease?.versionName.orEmpty().trim()
    val versionTransition = buildString {
        if (currentVersion.isNotEmpty()) {
            append(formatVersionTag(currentVersion))
        }
        if (currentVersion.isNotEmpty() && targetVersion.isNotEmpty()) {
            append(" → ")
        }
        if (targetVersion.isNotEmpty()) {
            append(formatVersionTag(targetVersion))
        }
    }

    val detectedEdition = item.installed.detectedEdition ?: item.selectedEdition
    val editionLabel = if (detectedEdition == AppEdition.OFFLINE) "Offline" else "Standard"
    val activeStageLabel = formatActiveStage(item.installStage, isRu)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SuiteAppIcon(
            entry = item.entry,
            size = PendingIconSize,
            cornerRadius = PendingIconCorner
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = item.entry.displayName,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                if (versionTransition.isNotEmpty()) {
                    Text(
                        text = versionTransition,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                EditionBadge(
                    label = editionLabel,
                    isOffline = detectedEdition == AppEdition.OFFLINE
                )
            }
            if (!activeStageLabel.isNullOrBlank()) {
                Text(
                    text = activeStageLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xs))

        TextButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs),
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.suite_action_update),
                style = MaterialTheme.typography.labelLarge,
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EditionBadge(
    label: String,
    isOffline: Boolean
) {
    val colors = PharosTheme.colors
    val containerColor = if (isOffline) colors.accentSoft else colors.surfaceSubtle
    val contentColor = if (isOffline) colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = Modifier
            .clip(BadgeShape)
            .background(containerColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ChangelogHeaderAndFilters(
    selectedAppId: String?,
    isRu: Boolean,
    onSelectApp: (String?) -> Unit
) {
    val colors = PharosTheme.colors
    val allLabel = stringResource(R.string.suite_catalog_filter_all)

    Column(modifier = Modifier.fillMaxWidth()) {
        PharosSectionHeader(
            title = if (isRu) "История версий" else "Release history"
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            item(key = "filter_all") {
                val isSelected = selectedAppId == null
                FilterChip(
                    selected = isSelected,
                    onClick = { if (!isSelected) onSelectApp(null) },
                    label = {
                        Text(
                            text = allLabel,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    shape = ChipShape,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = colors.accentSoft,
                        selectedLabelColor = colors.accentInk
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = colors.hairline,
                        selectedBorderColor = colors.accentInk.copy(alpha = 0.28f),
                        borderWidth = HairlineBorderWidth,
                        selectedBorderWidth = HairlineBorderWidth
                    )
                )
            }

            items(items = SuiteCatalog.ALL_WITH_HUB, key = { it.id }) { entry ->
                val isSelected = selectedAppId == entry.id
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        if (!isSelected) onSelectApp(entry.id)
                    },
                    label = {
                        Text(
                            text = shortFilterLabel(entry),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    shape = ChipShape,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = colors.accentSoft,
                        selectedLabelColor = colors.accentInk
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = colors.hairline,
                        selectedBorderColor = colors.accentInk.copy(alpha = 0.28f),
                        borderWidth = HairlineBorderWidth,
                        selectedBorderWidth = HairlineBorderWidth
                    )
                )
            }
        }
    }
}

@Composable
private fun EmptyChangelogBlock(modifier: Modifier = Modifier) {
    val colors = PharosTheme.colors
    val border = remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(HairlineBorderWidth, colors.hairline) else null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = SurfaceShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Text(
            text = stringResource(R.string.suite_updates_no_changelog),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(PharosSpacing.md)
        )
    }
}

@Composable
private fun ChangelogGroupedList(
    entries: List<ChangelogEntry>,
    isRu: Boolean,
    expandedOverrides: Map<String, Boolean>,
    onToggleEntry: (String, Boolean) -> Unit,
    onOpenGitHub: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    PharosGroupedSection(modifier = modifier) {
        entries.forEachIndexed { index, entry ->
            val isExpanded = expandedOverrides[entry.key] ?: (index == 0)
            ChangelogReleaseRow(
                item = entry,
                isRu = isRu,
                expanded = isExpanded,
                onToggle = { onToggleEntry(entry.key, isExpanded) },
                onOpenGitHub = { onOpenGitHub(entry.release.htmlUrl) }
            )
            if (index < entries.lastIndex) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
            }
        }
    }
}

@Composable
private fun ChangelogReleaseRow(
    item: ChangelogEntry,
    isRu: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenGitHub: () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(
            durationMillis = CHEVRON_ROTATION_DURATION_MS,
            easing = PharosMotion.standardEasing
        ),
        label = "changelog_chevron_rotation"
    )
    val stateLabel = when {
        expanded && isRu -> "Развёрнуто"
        !expanded && isRu -> "Свёрнуто"
        expanded -> "Expanded"
        else -> "Collapsed"
    }
    val formattedDate = remember(item.release.publishedAtIso, isRu) {
        formatPublishedDate(item.release.publishedAtIso, isRu)
    }
    val sizesSummary = remember(item.app, item.release.assets, isRu) {
        formatApkSizesSummary(item.app, item.release, isRu)
    }
    val changelogBlocks = remember(item.release.sanitizedChangelog) {
        parseChangelogBlocks(item.release.sanitizedChangelog)
    }
    val tagDisplay = formatVersionTag(item.release.tagName)
    val canOpenGitHub = item.release.htmlUrl.startsWith(GITHUB_RELEASE_PREFIX)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = stateLabel }
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SuiteAppIcon(
                entry = item.app,
                size = ReleaseIconSize,
                cornerRadius = ReleaseIconCorner
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "${item.app.displayName} · $tagDisplay",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (formattedDate.isNotEmpty()) {
                    Text(
                        text = formattedDate,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(PharosSpacing.xs))

            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(ChevronIconSize)
                    .graphicsLayer { rotationZ = chevronRotation }
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = tween(
                    durationMillis = CHANGELOG_EXPAND_DURATION_MS,
                    easing = PharosMotion.standardEasing
                )
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = CHANGELOG_EXPAND_DURATION_MS,
                    easing = PharosMotion.standardEasing
                )
            ),
            exit = shrinkVertically(
                animationSpec = tween(
                    durationMillis = CHANGELOG_COLLAPSE_DURATION_MS,
                    easing = PharosMotion.exitEasing
                )
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = CHANGELOG_COLLAPSE_DURATION_MS,
                    easing = PharosMotion.exitEasing
                )
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = PharosSpacing.md,
                        end = PharosSpacing.md,
                        bottom = PharosSpacing.md
                    )
                    .widthIn(max = ChangelogBodyMaxWidth),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                if (sizesSummary.isNotEmpty()) {
                    Text(
                        text = sizesSummary,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (changelogBlocks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.suite_detail_no_release_notes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    ChangelogMarkdownBody(blocks = changelogBlocks)
                }

                if (canOpenGitHub) {
                    TextButton(
                        onClick = onOpenGitHub,
                        contentPadding = PaddingValues(
                            horizontal = PharosSpacing.xs,
                            vertical = PharosSpacing.xxs
                        ),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = if (isRu) "Открыть на GitHub" else "Open on GitHub",
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(SmallIconSize)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangelogMarkdownBody(blocks: List<ChangelogBlock>) {
    val inlineCodeBackground = PharosTheme.colors.surfaceSubtle
    val primaryTextColor = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is ChangelogBlock.Heading -> {
                    val style = if (block.level <= 2) {
                        MaterialTheme.typography.titleSmall
                    } else {
                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = remember(block.text, inlineCodeBackground) {
                            formatInlineMarkdown(block.text, inlineCodeBackground)
                        },
                        style = style,
                        color = primaryTextColor,
                        modifier = Modifier.padding(top = if (index > 0) PharosSpacing.xxs else 0.dp)
                    )
                }
                is ChangelogBlock.Bullet -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = block.marker,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = PharosSpacing.xs)
                        )
                        Text(
                            text = remember(block.text, inlineCodeBackground) {
                                formatInlineMarkdown(block.text, inlineCodeBackground)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = primaryTextColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is ChangelogBlock.Paragraph -> {
                    Text(
                        text = remember(block.text, inlineCodeBackground) {
                            formatInlineMarkdown(block.text, inlineCodeBackground)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = primaryTextColor
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineUpdateNote(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = Icons.Rounded.VerifiedUser,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(SmallIconSize)
        )
        Text(
            text = stringResource(R.string.suite_detail_edition_offline_update_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SuiteAppIcon(
    entry: SuiteAppEntry,
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(cornerRadius)
    if (entry.id == SuiteCatalog.HUB.id) {
        val context = LocalContext.current
        val sizePx = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
        val bitmap: ImageBitmap? = remember(entry.iconResId, sizePx) {
            runCatching {
                val drawable: Drawable = ContextCompat.getDrawable(context, entry.iconResId)
                    ?: return@runCatching null
                drawable.toBitmap(width = sizePx, height = sizePx).asImageBitmap()
            }.getOrNull()
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .border(
                        width = HairlineBorderWidth,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = shape
                    )
            )
        } else {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .border(
                        width = HairlineBorderWidth,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = shape
                    )
                    .background(Color(entry.accentHex)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.56f)
                )
            }
        }
    } else {
        Image(
            painter = painterResource(id = entry.iconResId),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(shape)
                .border(
                    width = HairlineBorderWidth,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = shape
                )
        )
    }
}

private fun aggregateReleases(uiState: SuiteUiState): List<ChangelogEntry> {
    val itemStates = buildList {
        uiState.hubState?.let(::add)
        addAll(uiState.apps)
    }
    val filterId = uiState.selectedChangelogAppId
    val entries = ArrayList<ChangelogEntry>()

    for (item in itemStates) {
        if (filterId != null && item.entry.id != filterId) continue
        val releases = if (item.recentReleases.isNotEmpty()) {
            item.recentReleases
        } else {
            listOfNotNull(item.latestRelease)
        }
        val seenTags = HashSet<String>()
        for (release in releases) {
            if (!seenTags.add(release.tagName)) continue
            entries.add(
                ChangelogEntry(
                    key = "${item.entry.id}:${release.tagName}",
                    app = item.entry,
                    release = release
                )
            )
        }
    }

    return entries.sortedWith { left, right ->
        val dateCompare = right.release.publishedAtIso.compareTo(left.release.publishedAtIso)
        if (dateCompare != 0) {
            dateCompare
        } else {
            val leftVer = SemVerComparator.parseSemVer(left.release.versionName)
            val rightVer = SemVerComparator.parseSemVer(right.release.versionName)
            val verCompare = when {
                leftVer != null && rightVer != null -> rightVer.compareTo(leftVer)
                else -> right.release.tagName.compareTo(left.release.tagName)
            }
            if (verCompare != 0) verCompare else left.app.displayName.compareTo(right.app.displayName)
        }
    }
}

private fun parseChangelogBlocks(raw: String): List<ChangelogBlock> {
    if (raw.isBlank()) return emptyList()
    val blocks = ArrayList<ChangelogBlock>()
    val paragraphBuffer = StringBuilder()

    fun flushParagraph() {
        val text = paragraphBuffer.toString().trim()
        if (text.isNotEmpty()) {
            blocks.add(ChangelogBlock.Paragraph(text))
        }
        paragraphBuffer.clear()
    }

    for (rawLine in raw.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) {
            flushParagraph()
            continue
        }

        val headingHashes = line.takeWhile { it == '#' }.length
        if (headingHashes in 1..6 && line.length > headingHashes && line[headingHashes] == ' ') {
            flushParagraph()
            val headingText = line.substring(headingHashes + 1).trim()
            if (headingText.isNotEmpty()) {
                blocks.add(ChangelogBlock.Heading(headingText, headingHashes))
            }
            continue
        }

        if ((line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")) && line.length > 2) {
            flushParagraph()
            val bulletText = line.substring(2).trim()
            if (bulletText.isNotEmpty()) {
                blocks.add(ChangelogBlock.Bullet("•", bulletText))
            }
            continue
        }

        val orderedMatch = parseOrderedListPrefix(line)
        if (orderedMatch != null) {
            flushParagraph()
            blocks.add(ChangelogBlock.Bullet(orderedMatch.first, orderedMatch.second))
            continue
        }

        if (paragraphBuffer.isNotEmpty()) {
            paragraphBuffer.append(' ')
        }
        paragraphBuffer.append(line)
    }

    flushParagraph()
    return blocks
}

private fun parseOrderedListPrefix(line: String): Pair<String, String>? {
    val digitCount = line.takeWhile { it in '0'..'9' }.length
    if (digitCount == 0 || digitCount > 3) return null
    if (line.length <= digitCount + 2) return null
    if (line[digitCount] != '.' || line[digitCount + 1] != ' ') return null
    val content = line.substring(digitCount + 2).trim()
    if (content.isEmpty()) return null
    return "${line.substring(0, digitCount)}." to content
}

private fun formatInlineMarkdown(
    input: String,
    codeBackground: Color
): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < input.length) {
        if (input[index] == '*' && index + 1 < input.length && input[index + 1] == '*') {
            val closeIndex = input.indexOf("**", startIndex = index + 2)
            if (closeIndex > index + 2) {
                val content = input.substring(index + 2, closeIndex)
                val start = length
                append(content)
                addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
                index = closeIndex + 2
                continue
            }
        }
        if (input[index] == '`') {
            val closeIndex = input.indexOf('`', startIndex = index + 1)
            if (closeIndex > index + 1) {
                val content = input.substring(index + 1, closeIndex)
                val start = length
                append(content)
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground
                    ),
                    start,
                    length
                )
                index = closeIndex + 1
                continue
            }
        }
        append(input[index])
        index++
    }
}

private fun formatApkSizesSummary(
    entry: SuiteAppEntry,
    release: GitHubReleaseInfo,
    isRu: Boolean
): String {
    val parts = ArrayList<String>(2)
    if (entry.supportsOfflineEdition) {
        val offlineFile = entry.apkFileName(AppEdition.OFFLINE)
        val offlineAsset = release.assets.firstOrNull { it.name.equals(offlineFile, ignoreCase = true) }
        if (offlineAsset != null && offlineAsset.sizeBytes > 0L) {
            parts.add("Offline: ${formatMegabytes(offlineAsset.sizeBytes, isRu)}")
        }
    }
    val standardFile = entry.apkFileName(AppEdition.STANDARD)
    val standardAsset = release.assets.firstOrNull { it.name.equals(standardFile, ignoreCase = true) }
    if (standardAsset != null && standardAsset.sizeBytes > 0L) {
        parts.add("Standard: ${formatMegabytes(standardAsset.sizeBytes, isRu)}")
    }
    return parts.joinToString(" · ")
}

private fun formatMegabytes(bytes: Long, isRu: Boolean): String {
    val locale = if (isRu) Locale.forLanguageTag("ru-RU") else Locale.US
    val unit = if (isRu) "МБ" else "MB"
    val mb = bytes / BYTES_PER_MIB
    return String.format(locale, "%.1f %s", mb, unit)
}

private fun formatVersionTag(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("v") || trimmed.startsWith("V")) trimmed else "v$trimmed"
}

private fun shortFilterLabel(entry: SuiteAppEntry): String {
    if (entry.id == SuiteCatalog.HUB.id) return "Suite"
    return entry.shortName.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
    }
}

private fun intervalChipLabel(interval: UpdateCheckInterval, isRu: Boolean): String = when (interval) {
    UpdateCheckInterval.EVERY_7_DAYS -> if (isRu) "7 дней" else "7 days"
    UpdateCheckInterval.EVERY_14_DAYS -> if (isRu) "14 дней" else "14 days"
    UpdateCheckInterval.EVERY_21_DAYS -> if (isRu) "21 день" else "21 days"
    UpdateCheckInterval.EVERY_30_DAYS -> if (isRu) "30 дней" else "30 days"
    UpdateCheckInterval.DISABLED -> if (isRu) "Вручную" else "Manual"
}

@Composable
private fun formatLastChecked(epochMs: Long, isRu: Boolean): String {
    val locale = if (isRu) Locale.forLanguageTag("ru-RU") else Locale.US
    val formatted = remember(epochMs, locale) {
        if (epochMs <= 0L) {
            null
        } else {
            runCatching {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
                    .format(Date(epochMs))
            }.getOrNull()
        }
    }
    return if (formatted == null) {
        stringResource(R.string.suite_catalog_last_checked_never)
    } else {
        stringResource(R.string.suite_catalog_last_checked_at, formatted)
    }
}

private fun formatPublishedDate(publishedAtIso: String, isRu: Boolean): String {
    val trimmed = publishedAtIso.trim()
    if (trimmed.isEmpty()) return ""
    val locale = if (isRu) Locale.forLanguageTag("ru-RU") else Locale.US

    for (pattern in IsoDateParsers) {
        val parsed = runCatching {
            val parser = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            parser.parse(trimmed)
        }.getOrNull()
        if (parsed != null) {
            return runCatching {
                DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(parsed)
            }.getOrDefault(trimmed.substringBefore('T'))
        }
    }
    return trimmed.substringBefore('T')
}

private fun formatActiveStage(stage: InstallStage, isRu: Boolean): String? = when (stage) {
    is InstallStage.Downloading -> {
        val percent = if (stage.totalBytes > 0L) {
            ((stage.bytesRead * 100L) / stage.totalBytes).toInt().coerceIn(0, 100)
        } else {
            null
        }
        when {
            percent != null && isRu -> "Загрузка: $percent%"
            percent != null -> "Downloading: $percent%"
            isRu -> "Загрузка…"
            else -> "Downloading…"
        }
    }
    InstallStage.VerifyingSha256 -> if (isRu) "Проверка SHA-256…" else "Verifying SHA-256…"
    InstallStage.VerifyingSignature -> if (isRu) "Проверка подписи…" else "Verifying signature…"
    InstallStage.Installing -> if (isRu) "Установка…" else "Installing…"
    InstallStage.Installed -> if (isRu) "Установлено" else "Installed"
    InstallStage.Idle,
    is InstallStage.Error -> null
}
