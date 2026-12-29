package team.pharos.clock.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.sync.SyncProviderType
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val PHAROS_CLOCK_REPO_NAME = "PharosClock"

internal fun resolveClockDeepLinkTarget(rawTab: String): Pair<PharosClockTab, ClockSubTab?>? =
    when (rawTab.trim().lowercase(Locale.ROOT)) {
        "alarms", "alarm", "clock" -> PharosClockTab.CLOCK to ClockSubTab.ALARMS
        "world", "worldclock", "world_clock", "world-clock" -> PharosClockTab.CLOCK to ClockSubTab.WORLD
        "timers", "timer" -> PharosClockTab.TIMERS to null
        "stopwatch" -> PharosClockTab.STOPWATCH to null
        "settings" -> PharosClockTab.SETTINGS to null
        else -> null
    }

internal fun cloudSignInUnavailableMessage(
    isOfflineFlavor: Boolean,
    locale: Locale = Locale.getDefault()
): String = if (isOfflineFlavor) {
    clockNavLocalized(
        "Облачная синхронизация отключена в офлайн-версии. Выберите локальную папку или сохраните резервную копию .phvault.",
        "Cloud sync is turned off in the Offline edition. Choose a local folder or save a .phvault backup.",
        locale
    )
} else {
    clockNavLocalized(
        "Вход в этот облачный сервис пока недоступен. Выберите локальную папку или сохраните резервную копию .phvault.",
        "Sign-in for this cloud service is not available yet. Choose a local folder or save a .phvault backup.",
        locale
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
private val LEGACY_JARGON_TERM_REGEX = Regex("""\b(SAF|OAuth|E2EE|PBKDF2|AES-256-GCM|WebDAV)\b""", RegexOption.IGNORE_CASE)

internal fun humanizeClockMessage(
    raw: String,
    isOfflineFlavor: Boolean,
    locale: Locale = Locale.getDefault()
): String {
    if (raw.contains("в этой сборке", ignoreCase = true) ||
        raw.contains("in this build", ignoreCase = true) ||
        raw.contains("WebDAV transport is not configured", ignoreCase = true)
    ) {
        return cloudSignInUnavailableMessage(isOfflineFlavor, locale)
    }
    LEGACY_VAULT_SAVED_RU.matchEntire(raw)?.let { return "Зашифрованная копия сохранена (записей: ${it.groupValues[1]})" }
    LEGACY_VAULT_SAVED_EN.matchEntire(raw)?.let { return "Encrypted backup saved (${it.groupValues[1]} entries)" }
    LEGACY_VAULT_RESTORED_RU.matchEntire(raw)?.let { return "Восстановлено записей: ${it.groupValues[1]}" }
    LEGACY_VAULT_RESTORED_EN.matchEntire(raw)?.let { return "Restored ${it.groupValues[1]} entries" }
    LEGACY_SYNC_CONFLICTS_RU.matchEntire(raw)?.let {
        return "Синхронизация завершена (записей: ${it.groupValues[1]}, конфликтов: ${it.groupValues[2]})"
    }
    LEGACY_SYNC_CONFLICTS_EN.matchEntire(raw)?.let {
        return "Sync completed (${it.groupValues[1]} entries, ${it.groupValues[2]} conflicts)"
    }
    LEGACY_SYNC_OK_RU.matchEntire(raw)?.let { return "Синхронизация завершена (записей: ${it.groupValues[1]})" }
    LEGACY_SYNC_OK_EN.matchEntire(raw)?.let { return "Sync completed (${it.groupValues[1]} entries)" }
    return raw
        .replace("снимков синхронизации", "копий синхронизации", ignoreCase = true)
        .replace("снимка синхронизации", "копии синхронизации", ignoreCase = true)
        .replace("снимок синхронизации", "копию синхронизации", ignoreCase = true)
        .replace("снимок", "копия", ignoreCase = true)
        .replace("sync snapshot", "sync copy", ignoreCase = true)
        .replace("synced snapshots", "sync copies", ignoreCase = true)
        .replace(LEGACY_JARGON_TERM_REGEX) { match ->
            when (match.value.uppercase(Locale.ROOT)) {
                "SAF" -> clockNavLocalized("локальная папка", "local folder", locale)
                "OAUTH" -> clockNavLocalized("вход в облако", "cloud sign-in", locale)
                "WEBDAV" -> clockNavLocalized("сервер синхронизации", "sync server", locale)
                "E2EE", "AES-256-GCM" -> clockNavLocalized("шифрование", "encryption", locale)
                "PBKDF2" -> clockNavLocalized("пароль", "passphrase", locale)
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
    val legacyEvent = remember(pendingDeepLink) { pendingDeepLink?.let { DeepLinkEvent.next(it) } }
    PharosClockAppImpl(
        viewModel, themeMode, onThemeModeChange, dynamicColor, onDynamicColorChange,
        hapticsEnabled, onHapticsEnabledChange, haptics, legacyEvent,
        { onDeepLinkConsumed() }, screenProtectionEnabled, onScreenProtectionChange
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
        viewModel, themeMode, onThemeModeChange, dynamicColor, onDynamicColorChange,
        hapticsEnabled, onHapticsEnabledChange, haptics, deepLinkEvent,
        onDeepLinkConsumed, screenProtectionEnabled, onScreenProtectionChange
    )
}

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
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == CLOCK_FLAVOR_OFFLINE

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_CLOCK_REPO_NAME,
            currentVersion = BuildConfig.VERSION_NAME,
            isOfflineEdition = isOfflineFlavor,
            auditLogger = PersistentNetworkAudit.getOrCreate(appContext)
        )
    }
    var updateIntervalDays by remember(updatePreferences) { mutableIntStateOf(updatePreferences.getIntervalDays()) }
    var updateLastCheckedMillis by remember(updatePreferences) { mutableLongStateOf(updatePreferences.getLastCheckEpochMs()) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingUpdateRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }

    var hasNotificationPermission by remember(context) { mutableStateOf(hasClockNotificationPermission(context)) }
    var canScheduleExactAlarms by remember(context) { mutableStateOf(hasClockExactAlarmPermission(context)) }
    var didRequestNotificationPermission by rememberSaveable { mutableStateOf(false) }
    var notificationPromptSettled by rememberSaveable {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hasClockNotificationPermission(context))
    }
    var dismissedNoticeName by rememberSaveable { mutableStateOf<String?>(null) }

    var showWorldClockPicker by rememberSaveable { mutableStateOf(false) }
    var pendingNewAlarm by remember { mutableStateOf<AlarmItem?>(null) }
    var showVaultBackupDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var lastHandledDeepLinkId by rememberSaveable { mutableLongStateOf(-1L) }

    var pendingVaultUri by remember { mutableStateOf<Uri?>(null) }
    var passphraseDialogMode by remember { mutableStateOf<ClockPassphraseDialogMode?>(null) }
    var syncAfterPassphrase by remember { mutableStateOf(false) }
    var syncPassphrase by remember { mutableStateOf<CharArray?>(null) }
    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)

    DisposableEffect(Unit) {
        onDispose { syncPassphrase?.fill('\u0000'); syncPassphrase = null }
    }

    val clearAllOverlays: () -> Unit = {
        showAuditLog = false; showCloudSync = false; showHelpGuide = false; showAboutSheet = false
        showVaultBackupDialog = false; showWorldClockPicker = false; pendingNewAlarm = null
        pendingUpdateRelease = null; pendingVaultUri = null; passphraseDialogMode = null; syncAfterPassphrase = false
    }
    val runSafSyncWithPassphrase: (CharArray) -> Unit = { source ->
        val syncCopy = source.copyOf()
        try { viewModel.syncNowWithSaf(syncCopy) } finally { syncCopy.fill('\u0000') }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || hasClockNotificationPermission(context)
        notificationPromptSettled = true
    }

    LaunchedEffect(Unit) {
        if (!didRequestNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = hasClockNotificationPermission(context)
            hasNotificationPermission = granted
            if (!granted) {
                didRequestNotificationPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                notificationPromptSettled = true
            }
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val notifGranted = hasClockNotificationPermission(context)
                val exactGranted = hasClockExactAlarmPermission(context)
                hasNotificationPermission = notifGranted
                canScheduleExactAlarms = exactGranted
                if (notifGranted && dismissedNoticeName == ClockPermissionNotice.NOTIFICATIONS_DISABLED.name) {
                    dismissedNoticeName = null
                }
                if (exactGranted && dismissedNoticeName == ClockPermissionNotice.EXACT_ALARMS_DISABLED.name) {
                    dismissedNoticeName = null
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) { pendingVaultUri = uri; passphraseDialogMode = ClockPassphraseDialogMode.EXPORT_VAULT } }
    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) { pendingVaultUri = uri; passphraseDialogMode = ClockPassphraseDialogMode.IMPORT_VAULT } }
    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.saveSafFolder(uri) }

    LaunchedEffect(uiState.pendingSnackbarMessage, locale) {
        val rawMessage = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(humanizeClockMessage(rawMessage, isOfflineFlavor, locale))
        viewModel.clearSnackbar()
    }

    LaunchedEffect(deepLinkEvent?.id) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        if (event.id == lastHandledDeepLinkId) {
            latestOnDeepLinkConsumed(event.id)
            return@LaunchedEffect
        }
        lastHandledDeepLinkId = event.id
        val link = event.link
        if (link is PharosDeepLink.OpenClockTab) {
            resolveClockDeepLinkTarget(link.tab)?.let { (targetTab, targetSubTab) ->
                viewModel.selectTab(targetTab)
                targetSubTab?.let(viewModel::selectClockSubTab)
                clearAllOverlays()
            }
        }
        latestOnDeepLinkConsumed(event.id)
    }

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard)
    val linkCopiedMessage = stringResource(R.string.clock_snackbar_link_copied)
    val copiedMessage = stringResource(R.string.clock_snackbar_copied)
    val exactAlarmUnavailableMessage = stringResource(R.string.clock_exact_alarm_settings_unavailable)
    val notificationUnavailableMessage = clockNavLocalized(
        "Не удалось открыть настройки уведомлений",
        "Could not open notification settings",
        locale
    )
    val updateInvalidUrlMessage = clockNavLocalized("Недопустимая ссылка на релиз", "Invalid release link", locale)

    val showNotice: (String) -> Unit = { message -> scope.launch { snackbarHostState.showSnackbar(message) } }
    val openLinkWithFallback: (String) -> Unit = { url -> if (!openExternalUrl(context, url)) showNotice(linkCopiedMessage) }

    val handleUpdateOutcome: (UpdateCheckOutcome, Boolean) -> Unit = { outcome, force ->
        updateLastCheckedMillis = updatePreferences.getLastCheckEpochMs()
        val resolved = resolveClockUpdateOutcome(outcome, force, updatePreferences.getDismissedTag(), locale)
        resolved.statusMessage?.let { updateStatusMessage = it }
        resolved.releaseToPrompt?.let { pendingUpdateRelease = it }
        resolved.noticeMessage?.let(showNotice)
    }
    val latestHandleUpdateOutcome by rememberUpdatedState(handleUpdateOutcome)

    LaunchedEffect(Unit) {
        if (!isOfflineFlavor) {
            isCheckingUpdate = true
            try {
                val outcome = withContext(Dispatchers.IO) { updateChecker.checkIfScheduled(updatePreferences) }
                latestHandleUpdateOutcome(outcome, false)
            } finally {
                isCheckingUpdate = false
            }
        }
    }

    val navItems = rememberClockNavItems()
    val hasOverlayScreen = showAuditLog || showCloudSync || showHelpGuide
    val activeFabAction = resolveClockFabAction(
        activeTab = uiState.activeTab,
        clockSubTab = uiState.clockSubTab,
        hasAlarms = uiState.alarms.isNotEmpty(),
        hasWorldClocks = uiState.worldClocks.isNotEmpty(),
        hasActiveOverlay = hasOverlayScreen
    )
    val dismissedNotice = dismissedNoticeName?.let { name -> ClockPermissionNotice.entries.firstOrNull { it.name == name } }
    val permissionNotice = resolveClockPermissionNotice(
        activeTab = uiState.activeTab,
        clockSubTab = uiState.clockSubTab,
        hasNotificationPermission = hasNotificationPermission,
        canScheduleExactAlarms = canScheduleExactAlarms,
        notificationPromptSettled = notificationPromptSettled,
        dismissedNotice = dismissedNotice
    )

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
    val onAllowPermissionNotice: () -> Unit = {
        haptics.tick()
        when (permissionNotice) {
            ClockPermissionNotice.NOTIFICATIONS_DISABLED ->
                openClockNotificationSettings(context, notificationUnavailableMessage, showNotice)
            ClockPermissionNotice.EXACT_ALARMS_DISABLED ->
                openClockExactAlarmSettings(context, exactAlarmUnavailableMessage, showNotice)
            ClockPermissionNotice.NONE -> Unit
        }
    }
    val renderPermissionBanner: @Composable (Modifier) -> Unit = { bannerModifier ->
        if (permissionNotice != ClockPermissionNotice.NONE) {
            ClockPermissionNoticeBanner(
                notice = permissionNotice,
                locale = locale,
                onAllowClick = onAllowPermissionNotice,
                onDismissClick = { haptics.tick(); dismissedNoticeName = permissionNotice.name },
                modifier = bannerModifier
            )
        }
    }

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
        Box(modifier = Modifier.fillMaxSize()) {
            PharosScaffold(
                topBar = { ClockTopBar(activeTab = uiState.activeTab, clockSubTab = uiState.clockSubTab) },
                floatingActionButton = {
                    ClockFloatingActionButton(
                        action = activeFabAction,
                        onAddAlarm = { haptics.tick(); openNewAlarmEditor() },
                        onAddWorldCity = { haptics.tick(); showWorldClockPicker = true }
                    )
                },
                snackbarHost = { if (!hasOverlayScreen) SnackbarHost(hostState = snackbarHostState) },
                navItems = navItems,
                selectedNavId = uiState.activeTab.name,
                onNavSelect = { id ->
                    val target = PharosClockTab.entries.firstOrNull { it.name == id } ?: return@PharosScaffold
                    if (target != uiState.activeTab) { haptics.tick(); viewModel.selectTab(target) }
                }
            ) { innerPadding ->
                PharosTabContainer(
                    selectedTab = uiState.activeTab,
                    modifier = Modifier.fillMaxSize().padding(innerPadding)
                ) { tab ->
                    when (tab) {
                        PharosClockTab.CLOCK -> Column(modifier = Modifier.fillMaxSize()) {
                            ClockSubTabSwitcher(
                                selected = uiState.clockSubTab,
                                onSelect = { next ->
                                    if (next != uiState.clockSubTab) { haptics.tick(); viewModel.selectClockSubTab(next) }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs)
                            )
                            renderPermissionBanner(
                                Modifier.padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs)
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                when (uiState.clockSubTab) {
                                    ClockSubTab.ALARMS -> AlarmsScreen(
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
                                    ClockSubTab.WORLD -> WorldClockScreen(
                                        worldClocks = uiState.worldClocks,
                                        onAddCity = viewModel::addWorldClock,
                                        onRemoveCity = viewModel::removeWorldClock,
                                        showPicker = showWorldClockPicker,
                                        onOpenPicker = { haptics.tick(); showWorldClockPicker = true },
                                        onDismissPicker = { showWorldClockPicker = false }
                                    )
                                }
                            }
                        }

                        PharosClockTab.TIMERS -> Column(modifier = Modifier.fillMaxSize()) {
                            renderPermissionBanner(
                                Modifier.padding(
                                    start = PharosSpacing.screenHorizontal,
                                    end = PharosSpacing.screenHorizontal,
                                    top = PharosSpacing.sm,
                                    bottom = PharosSpacing.xs
                                )
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                TimersTabContent(
                                    presets = uiState.timerPresets,
                                    activeTimers = uiState.activeTimers,
                                    timerRemainingMillisFlow = viewModel.activeTimerRemainingMillis,
                                    onStartTimer = { label, seconds -> haptics.tick(); viewModel.startTimer(label, seconds) },
                                    onTogglePause = { id -> haptics.tick(); viewModel.togglePauseTimer(id) },
                                    onAddOneMinute = { id -> haptics.tick(); viewModel.addOneMinute(id) },
                                    onResetTimer = { id -> haptics.tick(); viewModel.resetTimer(id) },
                                    onRemoveTimer = { id -> haptics.warning(); viewModel.removeTimer(id) },
                                    onSavePreset = { label, seconds -> haptics.confirm(); viewModel.addTimerPreset(label, seconds) },
                                    onDeletePreset = { id -> haptics.warning(); viewModel.deleteTimerPreset(id) }
                                )
                            }
                        }

                        PharosClockTab.STOPWATCH -> StopwatchTabContent(
                            fallbackElapsedMillis = uiState.stopwatchElapsedMillis,
                            stopwatchTickFlow = viewModel.stopwatchTickMillis,
                            isRunning = uiState.stopwatchRunning,
                            laps = uiState.stopwatchLaps,
                            onToggleStartPause = { haptics.tick(); viewModel.toggleStopwatch() },
                            onReset = { haptics.tick(); viewModel.resetStopwatch() },
                            onLap = { haptics.tick(); viewModel.recordLap() },
                            onCopiedMessage = viewModel::postInfoMessage
                        )

                        PharosClockTab.SETTINGS -> ClockSettingsScreen(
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
                            onOpenVaultBackup = { showVaultBackupDialog = true },
                            onOpenCloudSync = {
                                viewModel.refreshSyncState(passphraseConfigured = syncPassphrase?.isNotEmpty() == true)
                                showCloudSync = true
                            },
                            onOpenAuditLog = { showAuditLog = true },
                            onOpenDonation = { openLinkWithFallback(SupportLinks.DONATION_URL) },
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
                                    updateStatusMessage = clockUpdateOfflineMessage(locale)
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
                            onOpenReleasesPage = { openLinkWithFallback(CLOCK_RELEASES_URL) }
                        )
                    }
                }
            }

            ClockFullscreenOverlays(
                showHelpGuide = showHelpGuide,
                showCloudSync = showCloudSync,
                showAuditLog = showAuditLog,
                syncSetupState = syncSetupState,
                auditEntries = auditEntries,
                isOfflineFlavor = isOfflineFlavor,
                locale = locale,
                haptics = haptics,
                snackbarHostState = snackbarHostState,
                viewModel = viewModel,
                onDismissHelpGuide = { showHelpGuide = false },
                onDismissCloudSync = { showCloudSync = false },
                onDismissAuditLog = { showAuditLog = false },
                onPickSafFolder = { safFolderLauncher.launch(null) },
                onDisconnectSync = {
                    syncPassphrase?.fill('\u0000')
                    syncPassphrase = null
                    viewModel.disconnectSync()
                },
                onSyncNow = {
                    if (syncSetupState.activeProvider != SyncProviderType.PROTON_DRIVE_BRIDGE) {
                        safFolderLauncher.launch(null)
                    } else {
                        val currentPass = syncPassphrase
                        if (currentPass == null || currentPass.isEmpty()) {
                            syncAfterPassphrase = true
                            passphraseDialogMode = ClockPassphraseDialogMode.SYNC
                        } else {
                            runSafSyncWithPassphrase(currentPass)
                        }
                    }
                },
                onSetupPassphrase = { syncAfterPassphrase = false; passphraseDialogMode = ClockPassphraseDialogMode.SYNC },
                onOpenConflicts = { viewModel.refreshSyncState(passphraseConfigured = syncPassphrase?.isNotEmpty() == true) },
                onOpenAuditLog = { showAuditLog = true },
                onShowNotice = showNotice
            )
        }

        if (showVaultBackupDialog) {
            ClockVaultBackupActionDialog(
                onExport = { haptics.tick(); showVaultBackupDialog = false; exportVaultLauncher.launch(CLOCK_DEFAULT_VAULT_FILENAME) },
                onImport = { haptics.tick(); showVaultBackupDialog = false; importVaultLauncher.launch(CLOCK_VAULT_IMPORT_MIME_TYPES) },
                onDismiss = { showVaultBackupDialog = false }
            )
        }

        val activePassphraseMode = passphraseDialogMode
        if (activePassphraseMode != null) {
            ClockVaultPassphraseDialog(
                mode = activePassphraseMode,
                locale = locale,
                onDismiss = { passphraseDialogMode = null; pendingVaultUri = null; syncAfterPassphrase = false },
                onConfirm = { chars ->
                    val targetUri = pendingVaultUri
                    val shouldSyncNow = syncAfterPassphrase
                    passphraseDialogMode = null; pendingVaultUri = null; syncAfterPassphrase = false
                    try {
                        when (activePassphraseMode) {
                            ClockPassphraseDialogMode.EXPORT_VAULT -> targetUri?.let { viewModel.exportVaultToUri(it, chars) }
                            ClockPassphraseDialogMode.IMPORT_VAULT -> targetUri?.let { viewModel.importVaultFromUri(it, chars) }
                            ClockPassphraseDialogMode.SYNC -> {
                                syncPassphrase?.fill('\u0000')
                                syncPassphrase = chars.copyOf()
                                viewModel.refreshSyncState(passphraseConfigured = true)
                                val activePass = syncPassphrase
                                if (shouldSyncNow && activePass != null && activePass.isNotEmpty()) {
                                    runSafSyncWithPassphrase(activePass)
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
            ClockAboutSupportSheet(
                appName = appName,
                editionLabel = editionLabel,
                copiedMessage = copiedMessage,
                onOpenUrl = openLinkWithFallback,
                onShowNotice = showNotice,
                onDismiss = { showAboutSheet = false }
            )
        }

        val activeUpdateRelease = pendingUpdateRelease
        if (activeUpdateRelease != null) {
            ClockUpdateDialog(
                release = activeUpdateRelease,
                invalidUrlMessage = updateInvalidUrlMessage,
                onOpenRelease = { safeUrl -> pendingUpdateRelease = null; openLinkWithFallback(safeUrl) },
                onInvalidUrl = { msg -> pendingUpdateRelease = null; showNotice(msg) },
                onSkipVersion = { tag -> updatePreferences.setDismissedTag(tag); pendingUpdateRelease = null },
                onDismiss = { pendingUpdateRelease = null }
            )
        }
    }
}

/** Narrow leaf scope collecting [timerRemainingMillisFlow] so 100ms ticks only recompose Timers. */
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
        if (remainingById.isEmpty()) activeTimers else activeTimers.map { timer ->
            val live = remainingById[timer.id]
            if (live != null && live != timer.remainingMillis) timer.copy(remainingMillis = live) else timer
        }
    }
    TimersScreen(
        presets, liveTimers, onStartTimer, onTogglePause,
        onAddOneMinute, onResetTimer, onRemoveTimer, onSavePreset, onDeletePreset
    )
}

/** Narrow leaf scope collecting [stopwatchTickFlow] so 30ms ticks only recompose Stopwatch. */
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
    StopwatchScreen(effectiveElapsed, isRunning, laps, onToggleStartPause, onReset, onLap, onCopiedMessage)
}
