package team.pharos.suite.ui

import android.os.SystemClock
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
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
import team.pharos.sync.update.UpdateCheckInterval
import team.pharos.sync.update.UpdateFailureReason

internal const val UPDATES_ACTION_DEBOUNCE_MS = 600L
internal const val UPDATES_LARGE_FONT_SCALE_THRESHOLD = 1.3f

private const val STATUS_PLATE_ALPHA = 0.12f
private const val SELECTED_CHIP_BORDER_ALPHA = 0.28f
private const val CT_SUMMARY = "updates_summary"
private const val CT_SCHEDULE = "updates_schedule"
private const val CT_PENDING = "updates_pending_section"
private const val CT_UP_TO_DATE = "updates_up_to_date_section"
private const val CT_EMPTY = "updates_empty_state"
private const val CT_FILTERS = "updates_changelog_filters"
private const val CT_CHANGELOG = "updates_changelog_row"
private const val CT_FOOTER = "updates_footer_note"
private const val CT_CHIP = "updates_filter_chip"

private val HairlineWidth = 0.5.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val SurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val ScreenListPadding = PaddingValues(top = PharosSpacing.sm, bottom = PharosSpacing.xxl)
private val ChipRowPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal)
private val CompactButtonPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
private val TextActionPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs)
private val SummaryArrangement = Arrangement.spacedBy(PharosSpacing.sm)
private val TightArrangement = Arrangement.spacedBy(2.dp)
private val PendingMetaArrangement = Arrangement.spacedBy(3.dp)
private val ListSpacing = Arrangement.spacedBy(PharosSpacing.md)
private val ActionSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val FlowRowSpacing = Arrangement.spacedBy(4.dp)
private val LiveRegionPoliteModifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
private val ChevronSpec = tween<Float>(durationMillis = 160, easing = PharosMotion.standardEasing)
private val SectionEnter = expandVertically(tween(180, easing = PharosMotion.standardEasing)) +
    fadeIn(tween(180, easing = PharosMotion.standardEasing))
private val SectionExit = shrinkVertically(tween(140, easing = PharosMotion.exitEasing)) +
    fadeOut(tween(140, easing = PharosMotion.exitEasing))

internal val UPDATES_SCHEDULE_OPTIONS: List<UpdateCheckInterval> = listOf(
    UpdateCheckInterval.EVERY_7_DAYS,
    UpdateCheckInterval.EVERY_14_DAYS,
    UpdateCheckInterval.EVERY_21_DAYS,
    UpdateCheckInterval.EVERY_30_DAYS,
    UpdateCheckInterval.DISABLED
)

internal enum class UpdatesSummaryStatusKind {
    REFRESHING, UPDATES_AVAILABLE, RATE_LIMITED, NETWORK_ERROR, FEED_ERROR, NO_APPS_INSTALLED, UP_TO_DATE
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
    val configuration = LocalConfiguration.current
    val systemLocale = configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    val activeLocale = remember(isRu, systemLocale) { resolveUpdatesFormattingLocale(isRu, systemLocale) }
    val debounceSlots = remember { longArrayOf(-1L, -1L) }

    fun runDebounced(slot: Int, action: () -> Unit) {
        val nowMs = SystemClock.elapsedRealtime()
        if (updatesShouldRunDebouncedAction(nowMs, debounceSlots[slot])) {
            debounceSlots[slot] = nowMs
            action()
        }
    }

    val pendingUpdates = remember(uiState.apps, uiState.hubState) { collectPendingUpdateItems(uiState) }
    val upToDateItems = remember(uiState.apps, uiState.hubState) { collectUpToDateInstalledItems(uiState) }
    val changelogEntries = remember(uiState.apps, uiState.hubState, uiState.selectedChangelogAppId) {
        aggregateChangelogEntries(uiState)
    }
    val releaseIssue = remember(uiState.apps, uiState.hubState, uiState.updateCount) {
        if (uiState.updateCount > 0) null else resolveUpdatesReleaseIssue(uiState)
    }

    var upToDateExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedChangelogKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedChangelogEntry = remember(selectedChangelogKey, changelogEntries) {
        selectedChangelogKey?.let { key -> changelogEntries.firstOrNull { it.key == key } }
    }
    val screenPad = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
    val onCheckDebounced = { if (!uiState.isRefreshing) runDebounced(0) { haptics.confirm(); onCheckUpdates() } }
    val onAppDebounced: (String) -> Unit = { appId -> runDebounced(1) { haptics.tick(); onAppClick(appId) } }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PharosTopBar(
            title = stringResource(R.string.suite_updates_title),
            showBottomHairline = true,
            actions = {
                IconButton(
                    onClick = { if (!uiState.isRefreshing) runDebounced(0) { haptics.tick(); onCheckUpdates() } },
                    enabled = !uiState.isRefreshing,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    if (uiState.isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.suite_action_check_updates), tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        )

        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = ScreenListPadding, verticalArrangement = ListSpacing) {
            item(key = "summary_actions", contentType = CT_SUMMARY) {
                UpdatesSummaryCard(
                    uiState = uiState,
                    releaseIssue = releaseIssue,
                    isRu = isRu,
                    activeLocale = activeLocale,
                    onCheckUpdates = onCheckDebounced,
                    onUpdateAll = { if (!uiState.isQueueRunning && uiState.updateCount > 0) runDebounced(0) { haptics.confirm(); onUpdateAll() } },
                    modifier = screenPad
                )
            }
            item(key = "schedule_row", contentType = CT_SCHEDULE) {
                UpdateScheduleSection(uiState.updateInterval, isRu) { interval -> runDebounced(1) { haptics.tick(); onIntervalChange(interval) } }
            }
            if (pendingUpdates.isNotEmpty()) {
                item(key = "pending_updates", contentType = CT_PENDING) {
                    PendingUpdatesSection(pendingUpdates, isRu, onAppDebounced, screenPad)
                }
            }
            if (upToDateItems.isNotEmpty()) {
                item(key = "up_to_date_section", contentType = CT_UP_TO_DATE) {
                    UpToDateAppsSection(
                        items = upToDateItems,
                        isRu = isRu,
                        expanded = upToDateExpanded,
                        onToggleExpanded = { haptics.tick(); upToDateExpanded = !upToDateExpanded },
                        onAppClick = onAppDebounced,
                        modifier = screenPad
                    )
                }
            } else if (pendingUpdates.isEmpty() && !uiState.isRefreshing && releaseIssue == null) {
                item(key = "empty_installed_state", contentType = CT_EMPTY) {
                    UpdatesInfoCard(
                        text = if (isRu) {
                            "Установленные приложения Pharos появятся здесь вместе со статусом версий и обновлениями."
                        } else {
                            "Installed Pharos apps will appear here with version status and verified updates."
                        },
                        modifier = screenPad
                    )
                }
            }
            item(key = "changelog_header_and_filters", contentType = CT_FILTERS) {
                ChangelogHeaderAndFilters(uiState.selectedChangelogAppId, isRu) { appId -> runDebounced(1) { haptics.tick(); onSelectChangelogApp(appId) } }
            }
            if (changelogEntries.isEmpty()) {
                item(key = "changelog_empty", contentType = CT_EMPTY) {
                    UpdatesInfoCard(text = emptyChangelogText(releaseIssue, isRu), modifier = screenPad)
                }
            } else {
                itemsIndexed(items = changelogEntries, key = { _, e -> e.key }, contentType = { _, _ -> CT_CHANGELOG }) { index, entry ->
                    ChangelogReleaseRowItem(
                        entry = entry,
                        isRu = isRu,
                        activeLocale = activeLocale,
                        isFirst = index == 0,
                        isLast = index == changelogEntries.lastIndex,
                        onClick = { runDebounced(1) { haptics.tick(); selectedChangelogKey = entry.key } },
                        modifier = screenPad
                    )
                }
            }
            item(key = "offline_update_note", contentType = CT_FOOTER) {
                OfflineUpdateNote(modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal + PharosSpacing.xxs))
            }
        }
    }

    if (selectedChangelogEntry != null) {
        ChangelogViewerSheet(
            entry = selectedChangelogEntry,
            isRu = isRu,
            activeLocale = activeLocale,
            onDismiss = { selectedChangelogKey = null },
            onOpenGitHub = { safeUrl ->
                val validated = validateChangelogGitHubUrl(safeUrl) ?: return@ChangelogViewerSheet
                runDebounced(1) { haptics.tick(); onOpenGitHub(validated) }
            }
        )
    }
}

@Composable
private fun emptyChangelogText(releaseIssue: UpdateFailureReason?, isRu: Boolean): String = when (releaseIssue) {
    UpdateFailureReason.NETWORK_ERROR -> if (isRu) {
        "История версий станет доступна после подключения к сети и проверки обновлений."
    } else {
        "Release history will appear after connecting to the network and checking for updates."
    }
    UpdateFailureReason.RATE_LIMITED -> if (isRu) {
        "Список релизов временно недоступен из-за лимита GitHub. Повторите проверку позже."
    } else {
        "Release history is temporarily unavailable due to GitHub rate limits. Try again later."
    }
    else -> stringResource(R.string.suite_updates_no_changelog)
}

@Composable
private fun UpdatesSummaryCard(
    uiState: SuiteUiState,
    releaseIssue: UpdateFailureReason?,
    isRu: Boolean,
    activeLocale: Locale,
    onCheckUpdates: () -> Unit,
    onUpdateAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val isLargeFont = LocalDensity.current.fontScale >= UPDATES_LARGE_FONT_SCALE_THRESHOLD
    val statusKind = remember(uiState.isRefreshing, uiState.updateCount, uiState.installedCount, uiState.hubState, releaseIssue) {
        resolveUpdatesSummaryKind(uiState, releaseIssue)
    }
    val border = remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(HairlineWidth, colors.hairline) else null
    }
    val statusText = when (statusKind) {
        UpdatesSummaryStatusKind.REFRESHING -> if (isRu) "Проверка обновлений" else "Checking for updates"
        UpdatesSummaryStatusKind.UPDATES_AVAILABLE -> pluralStringResource(R.plurals.suite_updates_available, uiState.updateCount, uiState.updateCount)
        UpdatesSummaryStatusKind.RATE_LIMITED -> if (isRu) "Лимит запросов GitHub. Повторите позже" else "GitHub rate limit reached. Try again later"
        UpdatesSummaryStatusKind.NETWORK_ERROR -> if (isRu) "Нет связи с GitHub" else "Can't reach GitHub"
        UpdatesSummaryStatusKind.FEED_ERROR -> stringResource(R.string.suite_catalog_load_error_title)
        UpdatesSummaryStatusKind.NO_APPS_INSTALLED -> stringResource(R.string.suite_catalog_summary_none_installed)
        UpdatesSummaryStatusKind.UP_TO_DATE -> stringResource(R.string.suite_updates_empty_title)
    }
    val detailText = when (statusKind) {
        UpdatesSummaryStatusKind.UPDATES_AVAILABLE -> if (uiState.hubState?.hasUpdate == true) stringResource(R.string.suite_updates_self_title) else null
        UpdatesSummaryStatusKind.NETWORK_ERROR -> if (isRu) "Проверьте подключение к сети и попробуйте снова." else "Check your network connection and try again."
        UpdatesSummaryStatusKind.FEED_ERROR -> stringResource(R.string.suite_catalog_load_error_body)
        UpdatesSummaryStatusKind.UP_TO_DATE -> stringResource(R.string.suite_updates_empty_body)
        else -> null
    }
    val (statusIcon, statusPlateColor, statusIconTint) = when (statusKind) {
        UpdatesSummaryStatusKind.REFRESHING -> Triple(Icons.Rounded.Refresh, colors.accentSoft, colors.accentInk)
        UpdatesSummaryStatusKind.UPDATES_AVAILABLE -> Triple(Icons.Rounded.SystemUpdateAlt, colors.accentSoft, colors.accentInk)
        UpdatesSummaryStatusKind.RATE_LIMITED -> Triple(Icons.Rounded.Schedule, colors.warning.copy(alpha = STATUS_PLATE_ALPHA), colors.warning)
        UpdatesSummaryStatusKind.NETWORK_ERROR -> Triple(Icons.Rounded.CloudOff, colors.warning.copy(alpha = STATUS_PLATE_ALPHA), colors.warning)
        UpdatesSummaryStatusKind.FEED_ERROR -> Triple(Icons.Rounded.ErrorOutline, colors.warning.copy(alpha = STATUS_PLATE_ALPHA), colors.warning)
        UpdatesSummaryStatusKind.NO_APPS_INSTALLED -> Triple(Icons.Rounded.Apps, colors.accentSoft, colors.accentInk)
        UpdatesSummaryStatusKind.UP_TO_DATE -> Triple(Icons.Rounded.CheckCircleOutline, colors.success.copy(alpha = STATUS_PLATE_ALPHA), colors.success)
    }
    val formattedTime = remember(uiState.lastCheckEpochMs, activeLocale) { formatUpdatesLastCheckedTimestamp(uiState.lastCheckEpochMs, activeLocale) }
    val lastCheckedText = if (formattedTime == null) stringResource(R.string.suite_catalog_last_checked_never) else stringResource(R.string.suite_catalog_last_checked_at, formattedTime)
    val hasUpdates = uiState.updateCount > 0
    val checkLabel = when {
        uiState.isRefreshing && isRu -> "Проверка обновлений"
        uiState.isRefreshing -> "Checking for updates"
        isRu -> "Проверить все обновления"
        else -> "Check all updates"
    }
    val updateAllLabel = if (isRu) "Обновить всё" else stringResource(R.string.suite_action_update_all)

    Surface(modifier = modifier.fillMaxWidth(), shape = SurfaceShape, color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp, shadowElevation = 0.dp, border = border) {
        Column(modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md), verticalArrangement = SummaryArrangement) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = SummaryArrangement) {
                Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(statusPlateColor), contentAlignment = Alignment.Center) {
                    if (uiState.isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = statusIconTint)
                    } else {
                        Icon(statusIcon, contentDescription = null, tint = statusIconTint, modifier = Modifier.size(20.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = TightArrangement) {
                    Text(statusText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (detailText != null) {
                        Text(detailText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Text(lastCheckedText, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (uiState.isQueueRunning && uiState.updateQueueTotal > 0) {
                HorizontalDivider(thickness = HairlineWidth, color = colors.hairline)
                UpdateQueueProgressStrip(uiState.updateQueueCompleted, uiState.updateQueueTotal, isRu)
            }
            UpdatesSummaryActions(hasUpdates, uiState.isRefreshing, hasUpdates && !uiState.isQueueRunning, isLargeFont, checkLabel, updateAllLabel, onCheckUpdates, onUpdateAll)
        }
    }
}

@Composable
private fun UpdatesSummaryActions(
    hasUpdates: Boolean, isRefreshing: Boolean, canUpdateAll: Boolean, isLargeFont: Boolean,
    checkLabel: String, updateAllLabel: String, onCheckUpdates: () -> Unit, onUpdateAll: () -> Unit
) {
    when {
        !hasUpdates -> UpdatesActionButton(checkLabel, !isRefreshing, primary = true, onCheckUpdates, Modifier.fillMaxWidth())
        isLargeFont -> Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = ActionSpacing) {
            UpdatesActionButton(updateAllLabel, canUpdateAll, primary = true, onUpdateAll, Modifier.fillMaxWidth())
            UpdatesActionButton(checkLabel, !isRefreshing, primary = false, onCheckUpdates, Modifier.fillMaxWidth())
        }
        else -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = ActionSpacing) {
            UpdatesActionButton(checkLabel, !isRefreshing, primary = false, onCheckUpdates, Modifier.weight(1f))
            UpdatesActionButton(updateAllLabel, canUpdateAll, primary = true, onUpdateAll, Modifier.weight(1f))
        }
    }
}

@Composable
private fun UpdatesActionButton(label: String, enabled: Boolean, primary: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val buttonModifier = modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    if (primary) {
        Button(onClick = onClick, enabled = enabled, shape = ControlShape, contentPadding = CompactButtonPadding, modifier = buttonModifier) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, shape = ControlShape, contentPadding = CompactButtonPadding, modifier = buttonModifier) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun UpdateQueueProgressStrip(completed: Int, total: Int, isRu: Boolean) {
    val safeTotal = total.coerceAtLeast(1)
    val currentStep = (completed + 1).coerceAtMost(safeTotal)
    val progress = (completed.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    val label = if (isRu) "Обновление $currentStep из $safeTotal" else "Updating $currentStep of $safeTotal"
    val baseBody = PharosTextStyles.tabularNumberBody
    val labelStyle = remember(baseBody) { baseBody.copy(fontWeight = FontWeight.Medium) }

    Column(modifier = Modifier.fillMaxWidth().then(LiveRegionPoliteModifier), verticalArrangement = ActionSpacing) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = labelStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text("$completed/$safeTotal", style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        LinearProgressIndicator(
            progress = { progress },
            color = MaterialTheme.colorScheme.primary,
            trackColor = PharosTheme.colors.surfaceSubtle,
            strokeCap = StrokeCap.Round,
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
        )
    }
}

@Composable
private fun UpdateScheduleSection(selectedInterval: UpdateCheckInterval, isRu: Boolean, onIntervalChange: (UpdateCheckInterval) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        PharosSectionHeader(title = if (isRu) "Расписание проверок" else stringResource(R.string.suite_settings_update_interval))
        LazyRow(contentPadding = ChipRowPadding, horizontalArrangement = ActionSpacing) {
            items(items = UPDATES_SCHEDULE_OPTIONS, key = { it.name }, contentType = { CT_CHIP }) { interval ->
                UpdatesFilterChip(
                    label = formatUpdatesIntervalLabel(interval, isRu),
                    selected = interval == selectedInterval,
                    onClick = { if (interval != selectedInterval) onIntervalChange(interval) }
                )
            }
        }
    }
}

@Composable
private fun ChangelogHeaderAndFilters(selectedAppId: String?, isRu: Boolean, onSelectApp: (String?) -> Unit) {
    val allLabel = stringResource(R.string.suite_catalog_filter_all)
    Column(modifier = Modifier.fillMaxWidth()) {
        PharosSectionHeader(title = if (isRu) "История версий" else "Release history")
        LazyRow(contentPadding = ChipRowPadding, horizontalArrangement = ActionSpacing) {
            item(key = "filter_all", contentType = CT_CHIP) {
                UpdatesFilterChip(label = allLabel, selected = selectedAppId == null, onClick = { if (selectedAppId != null) onSelectApp(null) })
            }
            items(items = SuiteCatalog.ALL_WITH_HUB, key = { it.id }, contentType = { CT_CHIP }) { entry ->
                UpdatesFilterChip(
                    label = formatUpdatesShortFilterLabel(entry),
                    selected = selectedAppId == entry.id,
                    onClick = { if (selectedAppId != entry.id) onSelectApp(entry.id) }
                )
            }
        }
    }
}

@Composable
private fun UpdatesFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = PharosTheme.colors
    val selectedBorder = remember(colors.accentInk) { colors.accentInk.copy(alpha = SELECTED_CHIP_BORDER_ALPHA) }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        shape = ChipShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surface, labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = colors.accentSoft, selectedLabelColor = colors.accentInk
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = colors.hairline,
            selectedBorderColor = selectedBorder, borderWidth = HairlineWidth, selectedBorderWidth = HairlineWidth
        ),
        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    )
}

@Composable
private fun PendingUpdatesSection(items: List<SuiteAppItemState>, isRu: Boolean, onAppClick: (String) -> Unit, modifier: Modifier = Modifier) {
    PharosGroupedSection(title = stringResource(R.string.suite_updates_available_section), modifier = modifier) {
        items.forEachIndexed { index, item ->
            PendingUpdateRow(item = item, isRu = isRu, onClick = { onAppClick(item.entry.id) })
            if (index < items.lastIndex) PharosInsetDivider(startIndent = 68.dp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingUpdateRow(item: SuiteAppItemState, isRu: Boolean, onClick: () -> Unit) {
    val isLargeFont = LocalDensity.current.fontScale >= UPDATES_LARGE_FONT_SCALE_THRESHOLD
    val versionTransition = remember(item.installed.versionName, item.latestRelease?.versionName) {
        formatUpdatesVersionTransition(item.installed.versionName, item.latestRelease?.versionName)
    }
    val edition = remember(item.entry, item.installed.detectedEdition, item.selectedEdition) {
        item.entry.normalizeEdition(item.installed.detectedEdition ?: item.selectedEdition)
    }
    val activeStageLabel = formatUpdatesActiveStage(item.installStage, isRu)
    val baseBodyLarge = MaterialTheme.typography.bodyLarge
    val rowTitleStyle = remember(baseBodyLarge) { baseBodyLarge.copy(fontWeight = FontWeight.Medium) }
    val updateLabel = stringResource(R.string.suite_action_update)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = ActionSpacing
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SuiteUpdatesAppIcon(entry = item.entry, size = 40.dp, cornerRadius = 10.dp)
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(modifier = Modifier.weight(1f), verticalArrangement = PendingMetaArrangement) {
                Text(item.entry.displayName, style = rowTitleStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = ActionSpacing, verticalArrangement = FlowRowSpacing) {
                    if (versionTransition.isNotEmpty()) ChangelogVersionBadge(versionTransition, emphasized = true)
                    UpdatesEditionBadge(formatUpdatesEditionLabel(edition, isRu), edition == AppEdition.OFFLINE)
                }
                if (!activeStageLabel.isNullOrBlank()) {
                    Text(activeStageLabel, style = PharosTextStyles.tabularNumberCaption, color = PharosTheme.colors.accentInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!isLargeFont) {
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                TextButton(
                    onClick = onClick,
                    contentPadding = TextActionPadding,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(updateLabel, style = MaterialTheme.typography.labelLarge, color = PharosTheme.colors.accentInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (isLargeFont) {
            UpdatesActionButton(updateLabel, enabled = true, primary = false, onClick = onClick, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun UpToDateAppsSection(
    items: List<SuiteAppItemState>,
    isRu: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onAppClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val chevronRotation by animateFloatAsState(if (expanded) 180f else 0f, ChevronSpec, label = "up_to_date_chevron")
    val stateLabel = when {
        expanded && isRu -> "Развёрнуто"
        !expanded && isRu -> "Свёрнуто"
        expanded -> "Expanded"
        else -> "Collapsed"
    }
    val upToDateFallback = stringResource(R.string.suite_status_up_to_date)

    PharosGroupedSection(modifier = modifier) {
        PharosListRow(
            title = stringResource(R.string.suite_updates_up_to_date_section),
            subtitle = pluralStringResource(R.plurals.suite_apps_count, items.size, items.size),
            subtitleMaxLines = 6,
            leading = { Icon(Icons.Rounded.CheckCircleOutline, contentDescription = null, tint = PharosTheme.colors.success, modifier = Modifier.size(20.dp)) },
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = chevronRotation }
                )
            },
            onClick = onToggleExpanded,
            modifier = Modifier.semantics { stateDescription = stateLabel }
        )

        AnimatedVisibility(visible = expanded, enter = SectionEnter, exit = SectionExit) {
            Column(modifier = Modifier.fillMaxWidth()) {
                items.forEach { item ->
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    val edition = item.entry.normalizeEdition(item.installed.detectedEdition ?: item.selectedEdition)
                    val versionText = formatChangelogVersionTag(item.installed.versionName.orEmpty())
                    val editionText = formatUpdatesEditionLabel(edition, isRu)
                    val subtitle = remember(versionText, editionText) {
                        listOf(versionText, editionText).filter { it.isNotEmpty() }.joinToString(" · ")
                    }
                    PharosListRow(
                        title = item.entry.displayName,
                        subtitle = subtitle.ifEmpty { upToDateFallback },
                        subtitleMaxLines = 6,
                        leading = { SuiteUpdatesAppIcon(item.entry, size = 34.dp, cornerRadius = 8.dp) },
                        trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) },
                        onClick = { onAppClick(item.entry.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdatesInfoCard(text: String, modifier: Modifier = Modifier) {
    val colors = PharosTheme.colors
    val border = remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(HairlineWidth, colors.hairline) else null
    }
    Surface(modifier = modifier.fillMaxWidth(), shape = SurfaceShape, color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp, shadowElevation = 0.dp, border = border) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(PharosSpacing.md))
    }
}

@Composable
private fun OfflineUpdateNote(modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = ActionSpacing) {
        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Text(stringResource(R.string.suite_detail_edition_offline_update_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun updatesIsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun resolveUpdatesFormattingLocale(isRu: Boolean, systemLocale: Locale = Locale.getDefault()): Locale = when {
    isRu && updatesIsRussianLocale(systemLocale) -> systemLocale
    isRu -> Locale.forLanguageTag("ru-RU")
    !updatesIsRussianLocale(systemLocale) -> systemLocale
    else -> Locale.US
}

internal fun updatesShouldRunDebouncedAction(nowElapsedMs: Long, lastHandledElapsedMs: Long, cooldownMs: Long = UPDATES_ACTION_DEBOUNCE_MS): Boolean =
    lastHandledElapsedMs < 0L || nowElapsedMs < lastHandledElapsedMs || (nowElapsedMs - lastHandledElapsedMs) >= cooldownMs.coerceAtLeast(0L)

internal fun collectPendingUpdateItems(uiState: SuiteUiState): List<SuiteAppItemState> = buildList {
    uiState.hubState?.takeIf { it.hasUpdate }?.let(::add)
    addAll(uiState.apps.filter { it.hasUpdate })
}

internal fun collectUpToDateInstalledItems(uiState: SuiteUiState): List<SuiteAppItemState> = buildList {
    uiState.hubState?.takeIf { it.installed.isInstalled && !it.hasUpdate }?.let(::add)
    addAll(uiState.apps.filter { it.installed.isInstalled && !it.hasUpdate })
}

internal fun resolveUpdatesReleaseIssue(uiState: SuiteUiState): UpdateFailureReason? {
    val allItems = buildList {
        uiState.hubState?.let(::add)
        addAll(uiState.apps)
    }
    if (allItems.isEmpty() || allItems.any { it.latestRelease != null }) return null
    val errors = allItems.mapNotNull { it.releaseError }
    if (errors.isEmpty()) return null
    return when {
        errors.all { it == UpdateFailureReason.RATE_LIMITED } -> UpdateFailureReason.RATE_LIMITED
        errors.all { it == UpdateFailureReason.NETWORK_ERROR || it == UpdateFailureReason.RATE_LIMITED } -> UpdateFailureReason.NETWORK_ERROR
        errors.any { it == UpdateFailureReason.INVALID_RESPONSE || it == UpdateFailureReason.BLOCKED_URL } -> UpdateFailureReason.INVALID_RESPONSE
        else -> null
    }
}

internal fun resolveUpdatesSummaryKind(uiState: SuiteUiState, releaseIssue: UpdateFailureReason?): UpdatesSummaryStatusKind = when {
    uiState.isRefreshing -> UpdatesSummaryStatusKind.REFRESHING
    uiState.updateCount > 0 -> UpdatesSummaryStatusKind.UPDATES_AVAILABLE
    releaseIssue == UpdateFailureReason.RATE_LIMITED -> UpdatesSummaryStatusKind.RATE_LIMITED
    releaseIssue == UpdateFailureReason.NETWORK_ERROR -> UpdatesSummaryStatusKind.NETWORK_ERROR
    releaseIssue != null -> UpdatesSummaryStatusKind.FEED_ERROR
    uiState.installedCount == 0 && uiState.hubState?.installed?.isInstalled != true -> UpdatesSummaryStatusKind.NO_APPS_INSTALLED
    else -> UpdatesSummaryStatusKind.UP_TO_DATE
}

internal fun formatUpdatesIntervalLabel(interval: UpdateCheckInterval, isRu: Boolean): String = when (interval) {
    UpdateCheckInterval.EVERY_7_DAYS -> if (isRu) "7 дней" else "7 days"
    UpdateCheckInterval.EVERY_14_DAYS -> if (isRu) "14 дней" else "14 days"
    UpdateCheckInterval.EVERY_21_DAYS -> if (isRu) "21 день" else "21 days"
    UpdateCheckInterval.EVERY_30_DAYS -> if (isRu) "30 дней" else "30 days"
    UpdateCheckInterval.DISABLED -> if (isRu) "Вручную" else "Manual"
}

internal fun formatUpdatesActiveStage(stage: InstallStage, isRu: Boolean): String? = when (stage) {
    is InstallStage.Downloading -> {
        val pct = if (stage.totalBytes > 0L) ((stage.bytesRead * 100L) / stage.totalBytes).toInt().coerceIn(0, 100) else null
        when {
            pct != null && isRu -> "Загрузка: $pct%"
            pct != null -> "Downloading: $pct%"
            isRu -> "Загрузка"
            else -> "Downloading"
        }
    }
    InstallStage.VerifyingSha256 -> if (isRu) "Проверка целостности файла" else "Verifying file integrity"
    InstallStage.VerifyingSignature -> if (isRu) "Проверка подписи" else "Verifying signature"
    InstallStage.Installing -> if (isRu) "Установка" else "Installing"
    InstallStage.Installed -> if (isRu) "Установлено" else "Installed"
    InstallStage.Idle, is InstallStage.Error -> null
}

internal fun formatUpdatesVersionTransition(currentVersion: String?, targetVersion: String?): String {
    val current = formatChangelogVersionTag(currentVersion.orEmpty())
    val target = formatChangelogVersionTag(targetVersion.orEmpty())
    return when {
        current.isNotEmpty() && target.isNotEmpty() -> "$current → $target"
        current.isNotEmpty() -> current
        target.isNotEmpty() -> target
        else -> ""
    }
}

internal fun formatUpdatesEditionLabel(edition: AppEdition, isRu: Boolean): String = when (edition) {
    AppEdition.OFFLINE -> if (isRu) "Офлайн" else "Offline"
    AppEdition.STANDARD -> if (isRu) "Стандарт" else "Standard"
}

internal fun formatUpdatesLastCheckedTimestamp(
    epochMs: Long,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault()
): String? {
    if (epochMs <= 0L) return null
    return runCatching {
        val zoned = Instant.ofEpochMilli(epochMs).atZone(zoneId)
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(zoned)
    }.getOrNull()
}

internal fun formatUpdatesShortFilterLabel(entry: SuiteAppEntry): String =
    if (entry.id == SuiteCatalog.HUB.id) "Suite" else entry.shortName.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
    }
