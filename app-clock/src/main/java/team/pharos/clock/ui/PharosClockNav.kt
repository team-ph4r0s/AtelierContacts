package team.pharos.clock.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AvTimer
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.clock.BuildConfig
import team.pharos.clock.R
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.StopwatchLap
import team.pharos.clock.core.TimerPreset
import team.pharos.clock.sync.ClockSyncController
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.sync.SyncProviderType
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val DEFAULT_VAULT_FILENAME = "pharos-clock.phvault"
private const val FLAVOR_OFFLINE = "offline"
private const val PHAROS_CLOCK_REPO_NAME = "PharosClock"
private const val PHAROS_CLOCK_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosClock/releases"
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosClock/"
private val VAULT_IMPORT_MIME_TYPES = arrayOf("application/octet-stream", "*/*")
private val DialogChevronSize = 20.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedMinHeight = 40.dp
private val SegmentedItemVerticalPadding = 6.dp

private enum class PassphraseDialogMode {
    EXPORT_VAULT,
    IMPORT_VAULT,
    SYNC
}

private fun navLocalized(ru: String, en: String): String =
    if (Locale.getDefault().language == "ru") ru else en

private fun cloudSignInUnavailableMessage(isOfflineFlavor: Boolean): String = if (isOfflineFlavor) {
    navLocalized(
        ru = "Облачная синхронизация отключена в офлайн-версии. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Cloud sync is turned off in the Offline edition. Choose a local folder or save a .phvault backup."
    )
} else {
    navLocalized(
        ru = "Вход в этот облачный сервис пока недоступен. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Sign-in for this cloud service is not available yet. Choose a local folder or save a .phvault backup."
    )
}

private val LEGACY_VAULT_SAVED_RU = Regex("""Резервная копия сохранена \(объектов: (\d+)\)""")
private val LEGACY_VAULT_SAVED_EN = Regex("""(?:Encrypted backup|Backup) (?:saved|exported) \((\d+) items\)""")
private val LEGACY_VAULT_RESTORED_RU = Regex("""Восстановлено объектов: (\d+)""")
private val LEGACY_VAULT_RESTORED_EN = Regex("""(?:Backup restored|Restored) \(?(\d+) items\)?""")
private val LEGACY_SYNC_CONFLICTS_RU = Regex("""Синхронизация завершена \(объектов: (\d+), конфликтов: (\d+)\)""")
private val LEGACY_SYNC_CONFLICTS_EN = Regex("""Sync completed \((\d+) items, (\d+) conflicts\)""")
private val LEGACY_SYNC_OK_RU = Regex("""Синхронизация завершена \(объектов: (\d+)\)""")
private val LEGACY_SYNC_OK_EN = Regex("""Sync completed \((\d+) items\)""")
private val LEGACY_JARGON_TERM_REGEX = Regex(
    """\b(SAF|OAuth|E2EE|PBKDF2|AES-256-GCM|WebDAV)\b""",
    RegexOption.IGNORE_CASE
)

private fun humanizeClockMessage(raw: String, isOfflineFlavor: Boolean): String {
    if (raw.contains("в этой сборке", ignoreCase = true) ||
        raw.contains("in this build", ignoreCase = true) ||
        raw.contains("WebDAV transport is not configured", ignoreCase = true)
    ) {
        return cloudSignInUnavailableMessage(isOfflineFlavor)
    }
    LEGACY_VAULT_SAVED_RU.matchEntire(raw)?.let { m ->
        return "Зашифрованная копия сохранена (записей: ${m.groupValues[1]})"
    }
    LEGACY_VAULT_SAVED_EN.matchEntire(raw)?.let { m ->
        return "Encrypted backup saved (${m.groupValues[1]} entries)"
    }
    LEGACY_VAULT_RESTORED_RU.matchEntire(raw)?.let { m ->
        return "Восстановлено записей: ${m.groupValues[1]}"
    }
    LEGACY_VAULT_RESTORED_EN.matchEntire(raw)?.let { m ->
        return "Restored ${m.groupValues[1]} entries"
    }
    LEGACY_SYNC_CONFLICTS_RU.matchEntire(raw)?.let { m ->
        return "Синхронизация завершена (записей: ${m.groupValues[1]}, конфликтов: ${m.groupValues[2]})"
    }
    LEGACY_SYNC_CONFLICTS_EN.matchEntire(raw)?.let { m ->
        return "Sync completed (${m.groupValues[1]} entries, ${m.groupValues[2]} conflicts)"
    }
    LEGACY_SYNC_OK_RU.matchEntire(raw)?.let { m ->
        return "Синхронизация завершена (записей: ${m.groupValues[1]})"
    }
    LEGACY_SYNC_OK_EN.matchEntire(raw)?.let { m ->
        return "Sync completed (${m.groupValues[1]} entries)"
    }
    return raw
        .replace("снимков синхронизации", "копий синхронизации", ignoreCase = true)
        .replace("снимка синхронизации", "копии синхронизации", ignoreCase = true)
        .replace("снимок синхронизации", "копию синхронизации", ignoreCase = true)
        .replace("снимок", "копия", ignoreCase = true)
        .replace("sync snapshot", "sync copy", ignoreCase = true)
        .replace("synced snapshots", "sync copies", ignoreCase = true)
        .replace(LEGACY_JARGON_TERM_REGEX) { match ->
            when (match.value.uppercase(Locale.ROOT)) {
                "SAF" -> navLocalized("локальная папка", "local folder")
                "OAUTH" -> navLocalized("вход в облако", "cloud sign-in")
                "WEBDAV" -> navLocalized("сервер синхронизации", "sync server")
                "E2EE", "AES-256-GCM" -> navLocalized("шифрование", "encryption")
                "PBKDF2" -> navLocalized("пароль", "passphrase")
                else -> match.value
            }
        }
}

@Composable
fun PharosClockApp(
    viewModel: ClockViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    pendingDeepLink: PharosDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {}
) {
    val legacyEvent = remember(pendingDeepLink) {
        pendingDeepLink?.let { DeepLinkEvent.next(it) }
    }
    PharosClockAppImpl(
        viewModel = viewModel,
        themeMode = themeMode,
        onThemeModeChange = onThemeModeChange,
        dynamicColor = dynamicColor,
        onDynamicColorChange = onDynamicColorChange,
        hapticsEnabled = hapticsEnabled,
        onHapticsEnabledChange = onHapticsEnabledChange,
        haptics = haptics,
        deepLinkEvent = legacyEvent,
        onDeepLinkConsumed = { onDeepLinkConsumed() },
        screenProtectionEnabled = screenProtectionEnabled,
        onScreenProtectionChange = onScreenProtectionChange
    )
}

@Composable
fun PharosClockApp(
    viewModel: ClockViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    deepLinkEvent: DeepLinkEvent<PharosDeepLink>?,
    onDeepLinkConsumed: (Long) -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {}
) {
    PharosClockAppImpl(
        viewModel = viewModel,
        themeMode = themeMode,
        onThemeModeChange = onThemeModeChange,
        dynamicColor = dynamicColor,
        onDynamicColorChange = onDynamicColorChange,
        hapticsEnabled = hapticsEnabled,
        onHapticsEnabledChange = onHapticsEnabledChange,
        haptics = haptics,
        deepLinkEvent = deepLinkEvent,
        onDeepLinkConsumed = onDeepLinkConsumed,
        screenProtectionEnabled = screenProtectionEnabled,
        onScreenProtectionChange = onScreenProtectionChange
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PharosClockAppImpl(
    viewModel: ClockViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    deepLinkEvent: DeepLinkEvent<PharosDeepLink>? = null,
    onDeepLinkConsumed: (Long) -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_CLOCK_REPO_NAME,
            currentVersion = BuildConfig.VERSION_NAME,
            isOfflineEdition = isOfflineFlavor,
            auditLogger = PersistentNetworkAudit.getOrCreate(appContext)
        )
    }
    var updateIntervalDays by remember(updatePreferences) {
        mutableIntStateOf(updatePreferences.getIntervalDays())
    }
    var updateLastCheckedMillis by remember(updatePreferences) {
        mutableLongStateOf(updatePreferences.getLastCheckEpochMs())
    }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingUpdateRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }

    var didRequestNotificationPermission by rememberSaveable { mutableStateOf(false) }
    var showWorldClockPicker by rememberSaveable { mutableStateOf(false) }
    var pendingNewAlarm by remember { mutableStateOf<AlarmItem?>(null) }

    var showVaultBackupDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var lastHandledDeepLinkId by rememberSaveable { mutableStateOf(-1L) }

    var pendingVaultUri by remember { mutableStateOf<Uri?>(null) }
    var passphraseDialogMode by remember { mutableStateOf<PassphraseDialogMode?>(null) }
    var syncAfterPassphrase by remember { mutableStateOf(false) }
    var syncPassphrase by remember { mutableStateOf<CharArray?>(null) }

    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)

    DisposableEffect(Unit) {
        onDispose {
            syncPassphrase?.fill('\u0000')
            syncPassphrase = null
        }
    }

    val clearAllOverlays: () -> Unit = {
        showAuditLog = false
        showCloudSync = false
        showHelpGuide = false
        showAboutSheet = false
        showVaultBackupDialog = false
        showWorldClockPicker = false
        pendingNewAlarm = null
        pendingUpdateRelease = null
        pendingVaultUri = null
        passphraseDialogMode = null
        syncAfterPassphrase = false
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Permission result handled gracefully by Android notification settings. */ }

    LaunchedEffect(Unit) {
        if (!didRequestNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                didRequestNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            pendingVaultUri = uri
            passphraseDialogMode = PassphraseDialogMode.EXPORT_VAULT
        }
    }

    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingVaultUri = uri
            passphraseDialogMode = PassphraseDialogMode.IMPORT_VAULT
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.saveSafFolder(uri)
        }
    }

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val rawMessage = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(humanizeClockMessage(rawMessage, isOfflineFlavor))
        viewModel.clearSnackbar()
    }

    LaunchedEffect(deepLinkEvent?.id) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        if (event.id == lastHandledDeepLinkId) return@LaunchedEffect
        lastHandledDeepLinkId = event.id
        val link = event.link
        if (link is PharosDeepLink.OpenClockTab) {
            val handled = when (link.tab.trim().lowercase(Locale.ROOT)) {
                "alarms", "alarm", "clock" -> {
                    viewModel.selectTab(PharosClockTab.CLOCK)
                    viewModel.selectClockSubTab(ClockSubTab.ALARMS)
                    true
                }
                "world", "worldclock", "world_clock", "world-clock" -> {
                    viewModel.selectTab(PharosClockTab.CLOCK)
                    viewModel.selectClockSubTab(ClockSubTab.WORLD)
                    true
                }
                "timers", "timer" -> {
                    viewModel.selectTab(PharosClockTab.TIMERS)
                    true
                }
                "stopwatch" -> {
                    viewModel.selectTab(PharosClockTab.STOPWATCH)
                    true
                }
                "settings" -> {
                    viewModel.selectTab(PharosClockTab.SETTINGS)
                    true
                }
                else -> false
            }
            if (handled) {
                clearAllOverlays()
            }
        }
        latestOnDeepLinkConsumed(event.id)
    }

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )
    val linkCopiedMessage = stringResource(R.string.clock_snackbar_link_copied)
    val copiedMessage = stringResource(R.string.clock_snackbar_copied)

    val showNotice: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) {
            showNotice(linkCopiedMessage)
        }
    }

    val updateUpToDateMsg = navLocalized(
        ru = "Установлена актуальная версия",
        en = "You're up to date"
    )
    val updateOfflineDisabledMsg = navLocalized(
        ru = "Проверка обновлений отключена в офлайн-версии",
        en = "Update checks are disabled in the offline edition"
    )
    val updateCheckFailedMsg = navLocalized(
        ru = "Не удалось проверить обновления. Попробуйте позже.",
        en = "Could not check for updates. Please try again later."
    )
    val updateSkippedMsg = navLocalized(
        ru = "Проверка обновлений пропущена по расписанию",
        en = "Update check skipped by schedule"
    )
    val updateInvalidUrlMsg = navLocalized(
        ru = "Недопустимая ссылка на релиз",
        en = "Invalid release link"
    )
    val handleUpdateOutcome: (UpdateCheckOutcome, Boolean) -> Unit = { outcome, force ->
        updateLastCheckedMillis = updatePreferences.getLastCheckEpochMs()
        when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                val release = outcome.release
                val versionLabel = release.versionName.ifBlank { release.tagName }
                updateStatusMessage = navLocalized(
                    ru = "Доступно обновление: $versionLabel",
                    en = "Update available: $versionLabel"
                )
                val isDismissed = release.tagName == updatePreferences.getDismissedTag()
                if (force || !isDismissed) {
                    pendingUpdateRelease = release
                }
            }

            is UpdateCheckOutcome.UpToDate -> {
                updateStatusMessage = updateUpToDateMsg
                if (force) {
                    showNotice(updateUpToDateMsg)
                }
            }

            is UpdateCheckOutcome.SkippedInterval -> {
                if (force) {
                    updateStatusMessage = updateSkippedMsg
                }
            }

            is UpdateCheckOutcome.DisabledInOfflineEdition -> {
                updateStatusMessage = updateOfflineDisabledMsg
            }

            is UpdateCheckOutcome.Failure -> {
                if (force) {
                    updateStatusMessage = updateCheckFailedMsg
                    showNotice(updateCheckFailedMsg)
                }
            }
        }
    }
    val latestHandleUpdateOutcome by rememberUpdatedState(handleUpdateOutcome)

    LaunchedEffect(Unit) {
        if (!isOfflineFlavor) {
            isCheckingUpdate = true
            try {
                val outcome = withContext(Dispatchers.IO) {
                    updateChecker.checkIfScheduled(updatePreferences)
                }
                latestHandleUpdateOutcome(outcome, false)
            } finally {
                isCheckingUpdate = false
            }
        }
    }

    val clockLabel = stringResource(R.string.clock_tab_clock)
    val timersLabel = stringResource(R.string.clock_tab_timers)
    val stopwatchLabel = stringResource(R.string.clock_tab_stopwatch)
    val settingsLabel = stringResource(R.string.clock_tab_settings)

    val navItems = remember(clockLabel, timersLabel, stopwatchLabel, settingsLabel) {
        listOf(
            PharosNavItem(
                id = PharosClockTab.CLOCK.name,
                label = clockLabel,
                icon = Icons.Rounded.Alarm
            ),
            PharosNavItem(
                id = PharosClockTab.TIMERS.name,
                label = timersLabel,
                icon = Icons.Rounded.Timer
            ),
            PharosNavItem(
                id = PharosClockTab.STOPWATCH.name,
                label = stopwatchLabel,
                icon = Icons.Rounded.AvTimer
            ),
            PharosNavItem(
                id = PharosClockTab.SETTINGS.name,
                label = settingsLabel,
                icon = Icons.Rounded.Settings
            )
        )
    }

    val topBarTitle = when (uiState.activeTab) {
        PharosClockTab.CLOCK -> clockLabel
        PharosClockTab.TIMERS -> timersLabel
        PharosClockTab.STOPWATCH -> stopwatchLabel
        PharosClockTab.SETTINGS -> settingsLabel
    }

    val openNewAlarmEditor: () -> Unit = {
        val defaultTime = LocalTime.now().plusHours(1)
        pendingNewAlarm = AlarmItem(
            uid = UUID.randomUUID().toString(),
            hour = defaultTime.hour,
            minute = 0,
            snoozeMinutes = uiState.defaultSnoozeMinutes,
            gradualVolumeSeconds = uiState.defaultGradualVolumeSeconds
        )
    }

    val hasOverlayScreen = showAuditLog || showCloudSync || showHelpGuide

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
        Box(modifier = Modifier.fillMaxSize()) {
            PharosScaffold(
                topBar = {
                    PharosTopBar(
                        title = topBarTitle,
                        showBottomHairline = uiState.activeTab != PharosClockTab.CLOCK
                    )
                },
                floatingActionButton = {
                    if (uiState.activeTab == PharosClockTab.CLOCK) {
                        val isAlarms = uiState.clockSubTab == ClockSubTab.ALARMS
                        FloatingActionButton(
                            onClick = {
                                haptics.tick()
                                if (isAlarms) {
                                    openNewAlarmEditor()
                                } else {
                                    showWorldClockPicker = true
                                }
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(
                                    if (isAlarms) {
                                        R.string.clock_alarms_add_action
                                    } else {
                                        R.string.clock_world_add_action
                                    }
                                )
                            )
                        }
                    }
                },
                snackbarHost = {
                    if (!hasOverlayScreen) {
                        SnackbarHost(hostState = snackbarHostState)
                    }
                },
                navItems = navItems,
                selectedNavId = uiState.activeTab.name,
                onNavSelect = { id ->
                    val target = PharosClockTab.entries.firstOrNull { it.name == id }
                        ?: return@PharosScaffold
                    if (target != uiState.activeTab) {
                        haptics.tick()
                        viewModel.selectTab(target)
                    }
                }
            ) { innerPadding ->
                PharosTabContainer(
                    selectedTab = uiState.activeTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { tab ->
                    when (tab) {
                        PharosClockTab.CLOCK -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                ClockSubTabSwitcher(
                                    selected = uiState.clockSubTab,
                                    onSelect = { next ->
                                        if (next != uiState.clockSubTab) {
                                            haptics.tick()
                                            viewModel.selectClockSubTab(next)
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = PharosSpacing.screenHorizontal,
                                            vertical = PharosSpacing.xs
                                        )
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                ) {
                                    when (uiState.clockSubTab) {
                                        ClockSubTab.ALARMS -> {
                                            AlarmsScreen(
                                                alarms = uiState.alarms,
                                                defaultSnoozeMinutes = uiState.defaultSnoozeMinutes,
                                                defaultGradualVolumeSeconds = uiState.defaultGradualVolumeSeconds,
                                                onToggleAlarm = viewModel::toggleAlarm,
                                                onSaveAlarm = viewModel::saveAlarm,
                                                onDeleteAlarm = viewModel::deleteAlarm,
                                                onSkipNextAlarm = viewModel::skipNextAlarm,
                                                onClearSkipNext = viewModel::clearSkipNext,
                                                onCreateAlarmClick = openNewAlarmEditor,
                                                externalEditorAlarm = pendingNewAlarm,
                                                onDismissExternalEditor = { pendingNewAlarm = null },
                                                onShowMessage = showNotice
                                            )
                                        }

                                        ClockSubTab.WORLD -> {
                                            WorldClockScreen(
                                                worldClocks = uiState.worldClocks,
                                                onAddCity = viewModel::addWorldClock,
                                                onRemoveCity = viewModel::removeWorldClock,
                                                showPicker = showWorldClockPicker,
                                                onOpenPicker = {
                                                    haptics.tick()
                                                    showWorldClockPicker = true
                                                },
                                                onDismissPicker = { showWorldClockPicker = false }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PharosClockTab.TIMERS -> {
                            TimersTabContent(
                                presets = uiState.timerPresets,
                                activeTimers = uiState.activeTimers,
                                timerRemainingMillisFlow = viewModel.activeTimerRemainingMillis,
                                onStartTimer = { label, seconds ->
                                    haptics.tick()
                                    viewModel.startTimer(label, seconds)
                                },
                                onTogglePause = { id ->
                                    haptics.tick()
                                    viewModel.togglePauseTimer(id)
                                },
                                onAddOneMinute = { id ->
                                    haptics.tick()
                                    viewModel.addOneMinute(id)
                                },
                                onResetTimer = { id ->
                                    haptics.tick()
                                    viewModel.resetTimer(id)
                                },
                                onRemoveTimer = { id ->
                                    haptics.warning()
                                    viewModel.removeTimer(id)
                                },
                                onSavePreset = { label, seconds ->
                                    haptics.confirm()
                                    viewModel.addTimerPreset(label, seconds)
                                },
                                onDeletePreset = { id ->
                                    haptics.warning()
                                    viewModel.deleteTimerPreset(id)
                                }
                            )
                        }

                        PharosClockTab.STOPWATCH -> {
                            StopwatchTabContent(
                                fallbackElapsedMillis = uiState.stopwatchElapsedMillis,
                                stopwatchTickFlow = viewModel.stopwatchTickMillis,
                                isRunning = uiState.stopwatchRunning,
                                laps = uiState.stopwatchLaps,
                                onToggleStartPause = {
                                    haptics.tick()
                                    viewModel.toggleStopwatch()
                                },
                                onReset = {
                                    haptics.tick()
                                    viewModel.resetStopwatch()
                                },
                                onLap = {
                                    haptics.tick()
                                    viewModel.recordLap()
                                },
                                onCopiedMessage = viewModel::postInfoMessage
                            )
                        }

                        PharosClockTab.SETTINGS -> {
                            ClockSettingsScreen(
                                editionLabel = editionLabel,
                                versionName = BuildConfig.VERSION_NAME,
                                isOfflineFlavor = isOfflineFlavor,
                                alarmsCount = uiState.alarms.size,
                                defaultSnoozeMinutes = uiState.defaultSnoozeMinutes,
                                onDefaultSnoozeChange = viewModel::setDefaultSnoozeMinutes,
                                defaultGradualVolumeSeconds = uiState.defaultGradualVolumeSeconds,
                                onDefaultGradualVolumeChange = viewModel::setDefaultGradualVolumeSeconds,
                                themeMode = themeMode,
                                onThemeModeChange = onThemeModeChange,
                                dynamicColor = dynamicColor,
                                onDynamicColorChange = onDynamicColorChange,
                                hapticsEnabled = hapticsEnabled,
                                onHapticsEnabledChange = onHapticsEnabledChange,
                                screenProtectionEnabled = screenProtectionEnabled,
                                onScreenProtectionChange = onScreenProtectionChange,
                                onOpenVaultBackup = {
                                    showVaultBackupDialog = true
                                },
                                onOpenCloudSync = {
                                    viewModel.refreshSyncState(
                                        passphraseConfigured = syncPassphrase?.isNotEmpty() == true
                                    )
                                    showCloudSync = true
                                },
                                onOpenAuditLog = {
                                    showAuditLog = true
                                },
                                onOpenDonation = {
                                    openLinkWithFallback(SupportLinks.DONATION_URL)
                                },
                                onOpenAbout = { showAboutSheet = true },
                                onOpenHelpGuide = { showHelpGuide = true },
                                updateIntervalDays = updateIntervalDays,
                                updateLastCheckedMillis = updateLastCheckedMillis,
                                isCheckingUpdate = isCheckingUpdate,
                                updateStatusMessage = updateStatusMessage,
                                onUpdateIntervalChange = { days ->
                                    updatePreferences.setIntervalDays(days)
                                    updateIntervalDays = updatePreferences.getIntervalDays()
                                },
                                onCheckUpdateNow = {
                                    if (isOfflineFlavor) {
                                        updateStatusMessage = updateOfflineDisabledMsg
                                    } else if (!isCheckingUpdate) {
                                        scope.launch {
                                            isCheckingUpdate = true
                                            try {
                                                val outcome = withContext(Dispatchers.IO) {
                                                    val result = updateChecker.checkForUpdate()
                                                    if (result !is UpdateCheckOutcome.DisabledInOfflineEdition) {
                                                        updatePreferences.setLastCheckEpochMs(System.currentTimeMillis())
                                                    }
                                                    result
                                                }
                                                latestHandleUpdateOutcome(outcome, true)
                                            } finally {
                                                isCheckingUpdate = false
                                            }
                                        }
                                    }
                                },
                                onOpenReleasesPage = {
                                    openLinkWithFallback(PHAROS_CLOCK_RELEASES_URL)
                                }
                            )
                        }
                    }
                }
            }

            PharosOverlayHost(visible = showHelpGuide) {
                BackHandler(enabled = showHelpGuide) { showHelpGuide = false }
                ClockHelpGuideScreen(
                    onBack = { showHelpGuide = false }
                )
            }

            PharosOverlayHost(visible = showCloudSync) {
                BackHandler(enabled = showCloudSync && !showAuditLog) { showCloudSync = false }
                SyncSetupScreen(
                    state = syncSetupState,
                    onBack = { showCloudSync = false },
                    onConnectGoogleDrive = {
                        haptics.tick()
                        showNotice(cloudSignInUnavailableMessage(isOfflineFlavor))
                    },
                    onConnectYandexDisk = {
                        haptics.tick()
                        showNotice(cloudSignInUnavailableMessage(isOfflineFlavor))
                    },
                    onOpenWebDavSetup = {
                        haptics.tick()
                        showNotice(cloudSignInUnavailableMessage(isOfflineFlavor))
                    },
                    onPickSafFolder = {
                        haptics.tick()
                        safFolderLauncher.launch(null)
                    },
                    onDisconnect = {
                        haptics.warning()
                        syncPassphrase?.fill('\u0000')
                        syncPassphrase = null
                        viewModel.disconnectSync()
                    },
                    onSyncNow = {
                        haptics.tick()
                        if (syncSetupState.activeProvider != SyncProviderType.PROTON_DRIVE_BRIDGE) {
                            safFolderLauncher.launch(null)
                        } else {
                            val currentPassphrase = syncPassphrase
                            if (currentPassphrase == null || currentPassphrase.isEmpty()) {
                                syncAfterPassphrase = true
                                passphraseDialogMode = PassphraseDialogMode.SYNC
                            } else {
                                val syncCopy = currentPassphrase.copyOf()
                                try {
                                    viewModel.syncNowWithSaf(syncCopy)
                                } finally {
                                    syncCopy.fill('\u0000')
                                }
                            }
                        }
                    },
                    onSetupPassphrase = {
                        haptics.tick()
                        syncAfterPassphrase = false
                        passphraseDialogMode = PassphraseDialogMode.SYNC
                    },
                    onToggleWifiOnly = viewModel::toggleWifiOnly,
                    onToggleChargingOnly = viewModel::toggleChargingOnly,
                    onOpenConflicts = {
                        haptics.tick()
                        viewModel.refreshSyncState(
                            passphraseConfigured = syncPassphrase?.isNotEmpty() == true
                        )
                    },
                    onOpenAuditLog = {
                        haptics.tick()
                        showAuditLog = true
                    }
                )
            }

            PharosOverlayHost(visible = showAuditLog) {
                BackHandler(enabled = showAuditLog) { showAuditLog = false }
                NetworkAuditLogScreen(
                    entries = auditEntries,
                    onBack = { showAuditLog = false },
                    onClearLog = viewModel::clearAuditLog
                )
            }

            if (hasOverlayScreen) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                )
            }
        }

        if (showVaultBackupDialog) {
            VaultBackupActionDialog(
                onExport = {
                    haptics.tick()
                    showVaultBackupDialog = false
                    exportVaultLauncher.launch(DEFAULT_VAULT_FILENAME)
                },
                onImport = {
                    haptics.tick()
                    showVaultBackupDialog = false
                    importVaultLauncher.launch(VAULT_IMPORT_MIME_TYPES)
                },
                onDismiss = { showVaultBackupDialog = false }
            )
        }

        val activePassphraseMode = passphraseDialogMode
        if (activePassphraseMode != null) {
            VaultPassphraseDialog(
                mode = activePassphraseMode,
                onDismiss = {
                    passphraseDialogMode = null
                    pendingVaultUri = null
                    syncAfterPassphrase = false
                },
                onConfirm = { chars ->
                    val targetUri = pendingVaultUri
                    val shouldSyncNow = syncAfterPassphrase
                    passphraseDialogMode = null
                    pendingVaultUri = null
                    syncAfterPassphrase = false
                    try {
                        when (activePassphraseMode) {
                            PassphraseDialogMode.EXPORT_VAULT -> {
                                if (targetUri != null) {
                                    viewModel.exportVaultToUri(targetUri, chars)
                                }
                            }
                            PassphraseDialogMode.IMPORT_VAULT -> {
                                if (targetUri != null) {
                                    viewModel.importVaultFromUri(targetUri, chars)
                                }
                            }
                            PassphraseDialogMode.SYNC -> {
                                syncPassphrase?.fill('\u0000')
                                syncPassphrase = chars.copyOf()
                                viewModel.refreshSyncState(passphraseConfigured = true)
                                if (shouldSyncNow) {
                                    val activePass = syncPassphrase
                                    if (activePass != null && activePass.isNotEmpty()) {
                                        val syncCopy = activePass.copyOf()
                                        try {
                                            viewModel.syncNowWithSaf(syncCopy)
                                        } finally {
                                            syncCopy.fill('\u0000')
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        chars.fill('\u0000')
                    }
                }
            )
        }

        if (showAboutSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAboutSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                PharosAboutSupportContent(
                    appName = appName,
                    versionName = BuildConfig.VERSION_NAME,
                    editionLabel = editionLabel,
                    onOpenUrl = openLinkWithFallback,
                    onCopyText = { label, text ->
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                        showNotice(copiedMessage)
                    }
                )
            }
        }

        val activeUpdateRelease = pendingUpdateRelease
        if (activeUpdateRelease != null) {
            PharosUpdateChangelogDialog(
                currentVersion = BuildConfig.VERSION_NAME,
                releaseTitle = activeUpdateRelease.title.ifBlank { activeUpdateRelease.tagName },
                releaseVersion = activeUpdateRelease.versionName.ifBlank { activeUpdateRelease.tagName },
                publishedAt = activeUpdateRelease.publishedAtIso,
                changelogText = activeUpdateRelease.sanitizedChangelog,
                onOpenRelease = {
                    val safeUrl = validateGitHubReleaseUrl(activeUpdateRelease.htmlUrl)
                    pendingUpdateRelease = null
                    if (safeUrl == null) {
                        showNotice(updateInvalidUrlMsg)
                    } else {
                        openLinkWithFallback(safeUrl)
                    }
                },
                onSkipVersion = {
                    updatePreferences.setDismissedTag(activeUpdateRelease.tagName)
                    pendingUpdateRelease = null
                },
                onDismiss = {
                    pendingUpdateRelease = null
                }
            )
        }
    }
}

/**
 * Narrow leaf scope collecting [timerRemainingMillisFlow] so 100ms timer ticks only
 * recompose the Timers tab and never the scaffold, navigation bar, or sibling tabs.
 */
@Composable
private fun TimersTabContent(
    presets: List<TimerPreset>,
    activeTimers: List<ActiveTimer>,
    timerRemainingMillisFlow: StateFlow<Map<Long, Long>>,
    onStartTimer: (label: String, durationSeconds: Long) -> Unit,
    onTogglePause: (Long) -> Unit,
    onAddOneMinute: (Long) -> Unit,
    onResetTimer: (Long) -> Unit,
    onRemoveTimer: (Long) -> Unit,
    onSavePreset: (label: String, durationSeconds: Long) -> Unit,
    onDeletePreset: (Long) -> Unit
) {
    val remainingById by timerRemainingMillisFlow.collectAsStateWithLifecycle()
    val liveTimers = remember(activeTimers, remainingById) {
        if (remainingById.isEmpty()) {
            activeTimers
        } else {
            activeTimers.map { timer ->
                val liveRemaining = remainingById[timer.id]
                if (liveRemaining != null && liveRemaining != timer.remainingMillis) {
                    timer.copy(remainingMillis = liveRemaining)
                } else {
                    timer
                }
            }
        }
    }
    TimersScreen(
        presets = presets,
        activeTimers = liveTimers,
        onStartTimer = onStartTimer,
        onTogglePause = onTogglePause,
        onAddOneMinute = onAddOneMinute,
        onResetTimer = onResetTimer,
        onRemoveTimer = onRemoveTimer,
        onSavePreset = onSavePreset,
        onDeletePreset = onDeletePreset
    )
}

/**
 * Narrow leaf scope collecting [stopwatchTickFlow] so 30ms stopwatch ticks only
 * recompose the Stopwatch tab and never the scaffold, navigation bar, or sibling tabs.
 */
@Composable
private fun StopwatchTabContent(
    fallbackElapsedMillis: Long,
    stopwatchTickFlow: StateFlow<Long>,
    isRunning: Boolean,
    laps: List<StopwatchLap>,
    onToggleStartPause: () -> Unit,
    onReset: () -> Unit,
    onLap: () -> Unit,
    onCopiedMessage: (String) -> Unit
) {
    val elapsedMillis by stopwatchTickFlow.collectAsStateWithLifecycle()
    val effectiveElapsed = if (isRunning || elapsedMillis > 0L) elapsedMillis else fallbackElapsedMillis
    StopwatchScreen(
        elapsedMillis = effectiveElapsed,
        isRunning = isRunning,
        laps = laps,
        onToggleStartPause = onToggleStartPause,
        onReset = onReset,
        onLap = onLap,
        onCopiedMessage = onCopiedMessage
    )
}

private fun validateGitHubReleaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val uri = Uri.parse(trimmed)
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val path = uri.path ?: return null
    val encodedPath = uri.encodedPath?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "https") return null
    if (host != ALLOWED_RELEASE_HOST) return null
    if (uri.userInfo != null) return null
    if (uri.port != -1 && uri.port != 443) return null
    if (!path.startsWith(ALLOWED_RELEASE_PATH_PREFIX, ignoreCase = true)) return null
    if (encodedPath.contains("..") ||
        encodedPath.contains("%2e") ||
        encodedPath.contains("%2f") ||
        encodedPath.contains("%5c")
    ) {
        return null
    }
    return trimmed
}

@Composable
private fun ClockSubTabSwitcher(
    selected: ClockSubTab,
    onSelect: (ClockSubTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val alarmsLabel = stringResource(R.string.clock_subtab_alarms)
    val worldLabel = stringResource(R.string.clock_subtab_world)
    val options = remember(alarmsLabel, worldLabel) {
        listOf(
            ClockSubTab.ALARMS to alarmsLabel,
            ClockSubTab.WORLD to worldLabel
        )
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
                    .heightIn(min = SegmentedMinHeight)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(
                        if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(tab) }
                    )
                    .padding(
                        horizontal = PharosSpacing.sm,
                        vertical = SegmentedItemVerticalPadding
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun VaultBackupActionDialog(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.clock_vault_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
                Text(
                    text = stringResource(R.string.clock_vault_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PharosGroupedSection {
                    PharosListRow(
                        title = stringResource(R.string.clock_vault_action_export),
                        subtitle = stringResource(R.string.clock_vault_action_export_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize)
                            )
                        },
                        onClick = onExport
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    PharosListRow(
                        title = stringResource(R.string.clock_vault_action_import),
                        subtitle = stringResource(R.string.clock_vault_action_import_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize)
                            )
                        },
                        onClick = onImport
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.clock_action_close))
            }
        }
    )
}

@Composable
private fun VaultPassphraseDialog(
    mode: PassphraseDialogMode,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val minLength = ClockSyncController.MIN_PASSPHRASE_LENGTH
    var passphrase by remember(mode) { mutableStateOf("") }
    var confirmPassphrase by remember(mode) { mutableStateOf("") }
    var visible by remember(mode) { mutableStateOf(false) }

    DisposableEffect(mode) {
        onDispose {
            passphrase = ""
            confirmPassphrase = ""
        }
    }

    val requiresConfirm = mode == PassphraseDialogMode.EXPORT_VAULT
    val requiresMinLength = mode != PassphraseDialogMode.IMPORT_VAULT
    val isTooShort = requiresMinLength && passphrase.isNotEmpty() && passphrase.length < minLength
    val isMismatch = requiresConfirm && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val isValid = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> passphrase.length >= minLength && passphrase == confirmPassphrase
        PassphraseDialogMode.IMPORT_VAULT -> passphrase.isNotEmpty()
        PassphraseDialogMode.SYNC -> passphrase.length >= minLength
    }

    val titleRes = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> R.string.clock_passphrase_export_title
        PassphraseDialogMode.IMPORT_VAULT -> R.string.clock_passphrase_import_title
        PassphraseDialogMode.SYNC -> R.string.clock_passphrase_sync_title
    }
    val bodyText = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> stringResource(R.string.clock_passphrase_export_body, minLength)
        PassphraseDialogMode.IMPORT_VAULT -> stringResource(R.string.clock_passphrase_import_body)
        PassphraseDialogMode.SYNC -> navLocalized(
            ru = "Хранится только в памяти для шифрования резервной копии синхронизации (минимум $minLength символов).",
            en = "Kept in memory only to encrypt your sync copy (at least $minLength characters)."
        )
    }
    val confirmRes = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> R.string.clock_passphrase_export_confirm
        PassphraseDialogMode.IMPORT_VAULT -> R.string.clock_passphrase_import_confirm
        PassphraseDialogMode.SYNC -> R.string.clock_passphrase_continue
    }

    val clearAndDismiss: () -> Unit = {
        passphrase = ""
        confirmPassphrase = ""
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = clearAndDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.clock_passphrase_label)) },
                    singleLine = true,
                    isError = isTooShort,
                    supportingText = if (isTooShort) {
                        { Text(stringResource(R.string.clock_passphrase_min_length, minLength)) }
                    } else {
                        null
                    },
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { visible = !visible },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (visible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = stringResource(
                                    if (visible) {
                                        R.string.clock_passphrase_hide_cd
                                    } else {
                                        R.string.clock_passphrase_show_cd
                                    }
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth()
                )
                if (requiresConfirm) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = { Text(stringResource(R.string.clock_passphrase_confirm_label)) },
                        singleLine = true,
                        isError = isMismatch,
                        supportingText = if (isMismatch) {
                            { Text(stringResource(R.string.clock_passphrase_mismatch)) }
                        } else {
                            null
                        },
                        visualTransformation = if (visible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    val chars = passphrase.toCharArray()
                    passphrase = ""
                    confirmPassphrase = ""
                    try {
                        onConfirm(chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                }
            ) {
                Text(stringResource(confirmRes))
            }
        },
        dismissButton = {
            TextButton(onClick = clearAndDismiss) {
                Text(stringResource(R.string.clock_action_cancel))
            }
        }
    )
}
