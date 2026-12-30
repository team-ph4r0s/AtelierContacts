package team.pharos.clock.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AvTimer
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.net.URI
import java.util.Locale
import team.pharos.clock.BuildConfig
import team.pharos.clock.R
import team.pharos.clock.alarm.AlarmScheduler
import team.pharos.clock.sync.ClockSyncController
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.ui.SyncSetupUiState
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.UpdateCheckOutcome

internal const val CLOCK_DEFAULT_VAULT_FILENAME = "pharos-clock.phvault"
internal const val CLOCK_FLAVOR_OFFLINE = "offline"
internal const val CLOCK_RELEASES_URL = "https://github.com/team-ph4r0s/PharosClock/releases"
internal val CLOCK_VAULT_IMPORT_MIME_TYPES = arrayOf("application/octet-stream", "*/*")

private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosClock/"
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val DialogChevronSize = 20.dp
private val BannerIconSize = 20.dp
private val BannerBorderWidth = 0.5.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp

internal enum class ClockPassphraseDialogMode { EXPORT_VAULT, IMPORT_VAULT, SYNC }
internal enum class ClockTabLabelKey { ALARMS, WORLD, TIMERS, STOPWATCH, SETTINGS }
internal enum class ClockTabIconKey { ALARM, TIMER, STOPWATCH, SETTINGS }
internal enum class ClockFabAction { ADD_ALARM, ADD_WORLD_CITY }
internal enum class ClockPermissionNotice { NONE, NOTIFICATIONS_DISABLED, EXACT_ALARMS_DISABLED }

@Immutable
internal data class ClockBottomTabSpec(val tab: PharosClockTab, val labelKey: ClockTabLabelKey, val iconKey: ClockTabIconKey)

@Immutable
internal data class ClockUpdateOutcomeUi(
    val statusMessage: String? = null,
    val noticeMessage: String? = null,
    val releaseToPrompt: GitHubReleaseInfo? = null
)

internal fun clockBottomTabSpecs(): List<ClockBottomTabSpec> = listOf(
    ClockBottomTabSpec(PharosClockTab.CLOCK, ClockTabLabelKey.ALARMS, ClockTabIconKey.ALARM),
    ClockBottomTabSpec(PharosClockTab.TIMERS, ClockTabLabelKey.TIMERS, ClockTabIconKey.TIMER),
    ClockBottomTabSpec(PharosClockTab.STOPWATCH, ClockTabLabelKey.STOPWATCH, ClockTabIconKey.STOPWATCH),
    ClockBottomTabSpec(PharosClockTab.SETTINGS, ClockTabLabelKey.SETTINGS, ClockTabIconKey.SETTINGS)
)

internal fun resolveClockTopBarLabelKey(activeTab: PharosClockTab, clockSubTab: ClockSubTab): ClockTabLabelKey =
    when (activeTab) {
        PharosClockTab.CLOCK -> if (clockSubTab == ClockSubTab.ALARMS) ClockTabLabelKey.ALARMS else ClockTabLabelKey.WORLD
        PharosClockTab.TIMERS -> ClockTabLabelKey.TIMERS
        PharosClockTab.STOPWATCH -> ClockTabLabelKey.STOPWATCH
        PharosClockTab.SETTINGS -> ClockTabLabelKey.SETTINGS
    }

internal fun isClockEmptyStateCtaVisible(
    activeTab: PharosClockTab,
    clockSubTab: ClockSubTab,
    hasAlarms: Boolean,
    hasWorldClocks: Boolean
): Boolean = activeTab == PharosClockTab.CLOCK &&
    if (clockSubTab == ClockSubTab.ALARMS) !hasAlarms else !hasWorldClocks

internal fun resolveClockFabAction(
    activeTab: PharosClockTab,
    clockSubTab: ClockSubTab,
    hasAlarms: Boolean,
    hasWorldClocks: Boolean,
    hasActiveOverlay: Boolean = false
): ClockFabAction? {
    if (hasActiveOverlay || activeTab != PharosClockTab.CLOCK) return null
    if (isClockEmptyStateCtaVisible(activeTab, clockSubTab, hasAlarms, hasWorldClocks)) return null
    return if (clockSubTab == ClockSubTab.ALARMS) ClockFabAction.ADD_ALARM else ClockFabAction.ADD_WORLD_CITY
}

internal fun shouldShowClockFab(
    activeTab: PharosClockTab,
    clockSubTab: ClockSubTab,
    hasAlarms: Boolean,
    hasWorldClocks: Boolean,
    hasActiveOverlay: Boolean = false
): Boolean = resolveClockFabAction(activeTab, clockSubTab, hasAlarms, hasWorldClocks, hasActiveOverlay) != null

internal fun resolveClockPermissionNotice(
    activeTab: PharosClockTab,
    clockSubTab: ClockSubTab,
    hasNotificationPermission: Boolean,
    canScheduleExactAlarms: Boolean,
    notificationPromptSettled: Boolean = true,
    dismissedNotice: ClockPermissionNotice? = null
): ClockPermissionNotice {
    val isAlertTab = (activeTab == PharosClockTab.CLOCK && clockSubTab == ClockSubTab.ALARMS) ||
        activeTab == PharosClockTab.TIMERS
    if (!isAlertTab) return ClockPermissionNotice.NONE
    val candidate = when {
        !hasNotificationPermission && notificationPromptSettled -> ClockPermissionNotice.NOTIFICATIONS_DISABLED
        activeTab == PharosClockTab.TIMERS && !canScheduleExactAlarms -> ClockPermissionNotice.EXACT_ALARMS_DISABLED
        else -> ClockPermissionNotice.NONE
    }
    return if (candidate == dismissedNotice) ClockPermissionNotice.NONE else candidate
}

internal fun clockNavLocalized(ru: String, en: String, locale: Locale = Locale.getDefault()): String =
    if (locale.language.equals("ru", ignoreCase = true)) ru else en

internal fun clockUpdateOfflineMessage(locale: Locale = Locale.getDefault()): String = clockNavLocalized(
    "Проверка обновлений отключена в офлайн-версии",
    "Update checks are disabled in the offline edition",
    locale
)

internal fun resolveClockUpdateOutcome(
    outcome: UpdateCheckOutcome,
    force: Boolean,
    dismissedTag: String?,
    locale: Locale = Locale.getDefault()
): ClockUpdateOutcomeUi = when (outcome) {
    is UpdateCheckOutcome.UpdateAvailable -> {
        val ver = outcome.release.versionName.ifBlank { outcome.release.tagName }
        ClockUpdateOutcomeUi(
            statusMessage = clockNavLocalized("Доступно обновление: $ver", "Update available: $ver", locale),
            releaseToPrompt = if (force || outcome.release.tagName != dismissedTag) outcome.release else null
        )
    }
    is UpdateCheckOutcome.UpToDate -> clockNavLocalized("Установлена актуальная версия", "You're up to date", locale).let {
        ClockUpdateOutcomeUi(statusMessage = it, noticeMessage = if (force) it else null)
    }
    is UpdateCheckOutcome.SkippedInterval -> ClockUpdateOutcomeUi(
        statusMessage = if (force) clockNavLocalized("Проверка обновлений пропущена по расписанию", "Update check skipped by schedule", locale) else null
    )
    is UpdateCheckOutcome.DisabledInOfflineEdition -> ClockUpdateOutcomeUi(statusMessage = clockUpdateOfflineMessage(locale))
    is UpdateCheckOutcome.Failure -> (if (force) clockNavLocalized(
        "Не удалось проверить обновления. Попробуйте позже.",
        "Could not check for updates. Please try again later.",
        locale
    ) else null).let { ClockUpdateOutcomeUi(statusMessage = it, noticeMessage = it) }
}

internal fun validateClockGitHubReleaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val path = uri.path ?: return null
    val encodedPath = uri.rawPath?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "https" || host != ALLOWED_RELEASE_HOST) return null
    if (uri.userInfo != null || uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) return null
    if (uri.port != -1 && uri.port != 443) return null
    if (!path.startsWith(ALLOWED_RELEASE_PATH_PREFIX, ignoreCase = true)) return null
    if (encodedPath.contains("..") || encodedPath.contains("%2e") ||
        encodedPath.contains("%2f") || encodedPath.contains("%5c")
    ) return null
    return trimmed
}

internal fun hasClockNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

internal fun hasClockExactAlarmPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        runCatching { AlarmScheduler.canScheduleExactAlarms(context) }.getOrDefault(false)

private fun tryStartActivity(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent); true
} catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

internal fun openClockNotificationSettings(context: Context, unavailableMessage: String, onShowMessage: (String) -> Unit) {
    val notifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    if (tryStartActivity(context, notifIntent)) return
    val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    if (!tryStartActivity(context, detailsIntent)) onShowMessage(unavailableMessage)
}

internal fun openClockExactAlarmSettings(context: Context, unavailableMessage: String, onShowMessage: (String) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))
    if (!tryStartActivity(context, intent)) onShowMessage(unavailableMessage)
}

@Composable
internal fun clockTabLabel(key: ClockTabLabelKey): String = when (key) {
    ClockTabLabelKey.ALARMS -> stringResource(R.string.clock_subtab_alarms)
    ClockTabLabelKey.WORLD -> stringResource(R.string.clock_subtab_world)
    ClockTabLabelKey.TIMERS -> stringResource(R.string.clock_tab_timers)
    ClockTabLabelKey.STOPWATCH -> stringResource(R.string.clock_tab_stopwatch)
    ClockTabLabelKey.SETTINGS -> stringResource(R.string.clock_tab_settings)
}

internal fun clockTabIcon(key: ClockTabIconKey): ImageVector = when (key) {
    ClockTabIconKey.ALARM -> Icons.Rounded.Alarm
    ClockTabIconKey.TIMER -> Icons.Rounded.Timer
    ClockTabIconKey.STOPWATCH -> Icons.Rounded.AvTimer
    ClockTabIconKey.SETTINGS -> Icons.Rounded.Settings
}

@Composable
internal fun rememberClockNavItems(): List<PharosNavItem> {
    val alarmsLabel = clockTabLabel(ClockTabLabelKey.ALARMS)
    val timersLabel = clockTabLabel(ClockTabLabelKey.TIMERS)
    val stopwatchLabel = clockTabLabel(ClockTabLabelKey.STOPWATCH)
    val settingsLabel = clockTabLabel(ClockTabLabelKey.SETTINGS)
    return remember(alarmsLabel, timersLabel, stopwatchLabel, settingsLabel) {
        val labels = mapOf(
            ClockTabLabelKey.ALARMS to alarmsLabel,
            ClockTabLabelKey.TIMERS to timersLabel,
            ClockTabLabelKey.STOPWATCH to stopwatchLabel,
            ClockTabLabelKey.SETTINGS to settingsLabel
        )
        clockBottomTabSpecs().map { spec ->
            PharosNavItem(spec.tab.name, labels.getValue(spec.labelKey), clockTabIcon(spec.iconKey))
        }
    }
}

@Composable
internal fun ClockTopBar(activeTab: PharosClockTab, clockSubTab: ClockSubTab, modifier: Modifier = Modifier) {
    PharosTopBar(
        title = clockTabLabel(resolveClockTopBarLabelKey(activeTab, clockSubTab)),
        showBottomHairline = activeTab != PharosClockTab.CLOCK,
        modifier = modifier
    )
}

@Composable
internal fun ClockFloatingActionButton(action: ClockFabAction?, onAddAlarm: () -> Unit, onAddWorldCity: () -> Unit) {
    if (action == null) return
    val isAlarm = action == ClockFabAction.ADD_ALARM
    FloatingActionButton(
        onClick = { if (isAlarm) onAddAlarm() else onAddWorldCity() },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = stringResource(if (isAlarm) R.string.clock_alarms_add_action else R.string.clock_world_add_action)
        )
    }
}

@Composable
internal fun ClockSubTabSwitcher(
    selected: ClockSubTab,
    onSelect: (ClockSubTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val alarmsLabel = stringResource(R.string.clock_subtab_alarms)
    val worldLabel = stringResource(R.string.clock_subtab_world)
    val options = remember(alarmsLabel, worldLabel) {
        listOf(ClockSubTab.ALARMS to alarmsLabel, ClockSubTab.WORLD to worldLabel)
    }
    Row(
        modifier = modifier
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(SegmentedTrackPadding),
        horizontalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
    ) {
        options.forEach { (tab, label) ->
            val isSelected = tab == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(tab) })
                    .padding(horizontal = PharosSpacing.sm, vertical = SegmentedItemVerticalPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun ClockPermissionNoticeBanner(
    notice: ClockPermissionNotice,
    locale: Locale,
    onAllowClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (notice == ClockPermissionNotice.NONE) return
    val isDark = PharosTheme.colors.isDark
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val isNotif = notice == ClockPermissionNotice.NOTIFICATIONS_DISABLED
    val title = if (isNotif) clockNavLocalized("Уведомления отключены", "Notifications turned off", locale)
    else stringResource(R.string.clock_exact_alarm_banner_title)
    val body = if (isNotif) clockNavLocalized(
        "Разрешите уведомления, чтобы сигналы будильников и таймеров отображались вовремя.",
        "Allow notifications so alarm and timer alerts appear reliably.",
        locale
    ) else stringResource(R.string.clock_exact_alarm_banner_body)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = PharosTheme.colors.warning.copy(alpha = if (isDark) 0.16f else 0.10f),
        border = BorderStroke(BannerBorderWidth, PharosTheme.colors.warning.copy(alpha = 0.45f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Icon(
                    imageVector = if (isNotif) Icons.Rounded.NotificationsPaused else Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = PharosTheme.colors.warning,
                    modifier = Modifier.size(BannerIconSize)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismissClick, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.clock_action_close), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = if (isLargeFontScale) Alignment.Center else Alignment.CenterEnd
            ) {
                FilledTonalButton(
                    onClick = onAllowClick,
                    modifier = (if (isLargeFontScale) Modifier.fillMaxWidth() else Modifier)
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(stringResource(R.string.clock_exact_alarm_banner_action), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.ClockFullscreenOverlays(
    showHelpGuide: Boolean,
    showCloudSync: Boolean,
    showAuditLog: Boolean,
    syncSetupState: SyncSetupUiState,
    auditEntries: List<NetworkAuditEntry>,
    isOfflineFlavor: Boolean,
    locale: Locale,
    haptics: PharosHaptics,
    snackbarHostState: SnackbarHostState,
    viewModel: ClockViewModel,
    onDismissHelpGuide: () -> Unit,
    onDismissCloudSync: () -> Unit,
    onDismissAuditLog: () -> Unit,
    onPickSafFolder: () -> Unit,
    onDisconnectSync: () -> Unit,
    onSyncNow: () -> Unit,
    onSetupPassphrase: () -> Unit,
    onOpenConflicts: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onShowNotice: (String) -> Unit
) {
    val onCloudUnavailable: () -> Unit = {
        haptics.tick()
        onShowNotice(cloudSignInUnavailableMessage(isOfflineFlavor, locale))
    }
    PharosOverlayHost(visible = showHelpGuide) {
        BackHandler(enabled = showHelpGuide) { onDismissHelpGuide() }
        ClockHelpGuideScreen(onBack = onDismissHelpGuide)
    }
    PharosOverlayHost(visible = showCloudSync) {
        BackHandler(enabled = showCloudSync && !showAuditLog) { onDismissCloudSync() }
        SyncSetupScreen(
            state = syncSetupState,
            onBack = onDismissCloudSync,
            onConnectGoogleDrive = onCloudUnavailable,
            onConnectYandexDisk = onCloudUnavailable,
            onOpenWebDavSetup = onCloudUnavailable,
            onPickSafFolder = { haptics.tick(); onPickSafFolder() },
            onDisconnect = { haptics.warning(); onDisconnectSync() },
            onSyncNow = { haptics.tick(); onSyncNow() },
            onSetupPassphrase = { haptics.tick(); onSetupPassphrase() },
            onToggleWifiOnly = viewModel::toggleWifiOnly,
            onToggleChargingOnly = viewModel::toggleChargingOnly,
            onOpenConflicts = { haptics.tick(); onOpenConflicts() },
            onOpenAuditLog = { haptics.tick(); onOpenAuditLog() }
        )
    }
    PharosOverlayHost(visible = showAuditLog) {
        BackHandler(enabled = showAuditLog) { onDismissAuditLog() }
        NetworkAuditLogScreen(entries = auditEntries, onBack = onDismissAuditLog, onClearLog = viewModel::clearAuditLog)
    }
    if (showAuditLog || showCloudSync || showHelpGuide) {
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClockAboutSupportSheet(
    appName: String,
    editionLabel: String,
    copiedMessage: String,
    onOpenUrl: (String) -> Unit,
    onShowNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        PharosAboutSupportContent(
            appName = appName,
            versionName = BuildConfig.VERSION_NAME,
            editionLabel = editionLabel,
            onOpenUrl = onOpenUrl,
            onCopyText = { label, text ->
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                    ?.setPrimaryClip(ClipData.newPlainText(label, text))
                onShowNotice(copiedMessage)
            }
        )
    }
}

@Composable
internal fun ClockUpdateDialog(
    release: GitHubReleaseInfo,
    invalidUrlMessage: String,
    onOpenRelease: (String) -> Unit,
    onInvalidUrl: (String) -> Unit,
    onSkipVersion: (String) -> Unit,
    onDismiss: () -> Unit
) = PharosUpdateChangelogDialog(
    currentVersion = BuildConfig.VERSION_NAME,
    releaseTitle = release.title.ifBlank { release.tagName },
    releaseVersion = release.versionName.ifBlank { release.tagName },
    publishedAt = release.publishedAtIso,
    changelogText = release.sanitizedChangelog,
    onOpenRelease = {
        val safeUrl = validateClockGitHubReleaseUrl(release.htmlUrl)
        if (safeUrl == null) onInvalidUrl(invalidUrlMessage) else onOpenRelease(safeUrl)
    },
    onSkipVersion = { onSkipVersion(release.tagName) },
    onDismiss = onDismiss
)

@Composable
internal fun ClockVaultBackupActionDialog(onExport: () -> Unit, onImport: () -> Unit, onDismiss: () -> Unit) {
    val chevron: @Composable () -> Unit = {
        Icon(
            Icons.AutoMirrored.Rounded.NavigateNext,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(DialogChevronSize)
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                stringResource(R.string.clock_vault_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                Text(
                    stringResource(R.string.clock_vault_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PharosGroupedSection {
                    PharosListRow(
                        title = stringResource(R.string.clock_vault_action_export),
                        subtitle = stringResource(R.string.clock_vault_action_export_desc),
                        subtitleMaxLines = 4,
                        trailing = chevron,
                        onClick = onExport
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    PharosListRow(
                        title = stringResource(R.string.clock_vault_action_import),
                        subtitle = stringResource(R.string.clock_vault_action_import_desc),
                        subtitleMaxLines = 4,
                        trailing = chevron,
                        onClick = onImport
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                Text(stringResource(R.string.clock_action_close), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

@Composable
internal fun ClockVaultPassphraseDialog(
    mode: ClockPassphraseDialogMode,
    locale: Locale,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val minLength = ClockSyncController.MIN_PASSPHRASE_LENGTH
    var passphrase by remember(mode) { mutableStateOf("") }
    var confirmPassphrase by remember(mode) { mutableStateOf("") }
    var visible by remember(mode) { mutableStateOf(false) }

    DisposableEffect(mode) { onDispose { passphrase = ""; confirmPassphrase = "" } }

    val requiresConfirm = mode == ClockPassphraseDialogMode.EXPORT_VAULT
    val isTooShort = mode != ClockPassphraseDialogMode.IMPORT_VAULT &&
        passphrase.isNotEmpty() && passphrase.length < minLength
    val isMismatch = requiresConfirm && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val isValid = when (mode) {
        ClockPassphraseDialogMode.EXPORT_VAULT -> passphrase.length >= minLength && passphrase == confirmPassphrase
        ClockPassphraseDialogMode.IMPORT_VAULT -> passphrase.isNotEmpty()
        ClockPassphraseDialogMode.SYNC -> passphrase.length >= minLength
    }
    val (titleRes, confirmRes) = when (mode) {
        ClockPassphraseDialogMode.EXPORT_VAULT -> R.string.clock_passphrase_export_title to R.string.clock_passphrase_export_confirm
        ClockPassphraseDialogMode.IMPORT_VAULT -> R.string.clock_passphrase_import_title to R.string.clock_passphrase_import_confirm
        ClockPassphraseDialogMode.SYNC -> R.string.clock_passphrase_sync_title to R.string.clock_passphrase_continue
    }
    val bodyText = when (mode) {
        ClockPassphraseDialogMode.EXPORT_VAULT -> pluralStringResource(R.plurals.clock_passphrase_export_body, minLength, minLength)
        ClockPassphraseDialogMode.IMPORT_VAULT -> stringResource(R.string.clock_passphrase_import_body)
        ClockPassphraseDialogMode.SYNC -> clockNavLocalized(
            "Хранится только в памяти для шифрования резервной копии синхронизации (минимум $minLength символов).",
            "Kept in memory only to encrypt your sync copy (at least $minLength characters).",
            locale
        )
    }
    val clearAndDismiss: () -> Unit = { passphrase = ""; confirmPassphrase = ""; onDismiss() }

    AlertDialog(
        onDismissRequest = clearAndDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                PharosPrivacyShield(enabled = true)
                Text(bodyText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ClockPassphraseField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = stringResource(R.string.clock_passphrase_label),
                    isError = isTooShort,
                    errorText = if (isTooShort) pluralStringResource(R.plurals.clock_passphrase_min_length, minLength, minLength) else null,
                    visible = visible,
                    onToggleVisibility = { visible = !visible }
                )
                if (requiresConfirm) {
                    ClockPassphraseField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = stringResource(R.string.clock_passphrase_confirm_label),
                        isError = isMismatch,
                        errorText = if (isMismatch) stringResource(R.string.clock_passphrase_mismatch) else null,
                        visible = visible
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    val chars = passphrase.toCharArray()
                    passphrase = ""; confirmPassphrase = ""
                    try { onConfirm(chars) } finally { chars.fill('\u0000') }
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) { Text(stringResource(confirmRes), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        },
        dismissButton = {
            TextButton(onClick = clearAndDismiss, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                Text(stringResource(R.string.clock_action_cancel), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    )
}

@Composable
private fun ClockPassphraseField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isError: Boolean,
    errorText: String?,
    visible: Boolean,
    onToggleVisibility: (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        supportingText = if (errorText != null) { { Text(errorText) } } else null,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = if (onToggleVisibility != null) {
            {
                IconButton(onClick = onToggleVisibility, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = stringResource(
                            if (visible) R.string.clock_passphrase_hide_cd else R.string.clock_passphrase_show_cd
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else null,
        shape = RoundedCornerShape(PharosCornerRadius.control),
        modifier = Modifier.fillMaxWidth()
    )
}
