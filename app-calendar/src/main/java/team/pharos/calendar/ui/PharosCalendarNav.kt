package team.pharos.calendar.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.calendar.BuildConfig
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarSource
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val PHAROS_CALENDAR_REPO_NAME = "PharosCalendar"

@Composable
fun PharosCalendarApp(
    viewModel: CalendarViewModel,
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
    PharosCalendarAppImpl(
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
fun PharosCalendarApp(
    viewModel: CalendarViewModel,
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
    PharosCalendarAppImpl(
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

@Composable
private fun PharosCalendarAppImpl(
    viewModel: CalendarViewModel,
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
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == CALENDAR_FLAVOR_OFFLINE

    val overlays = rememberCalendarNavOverlayController(uiState.selectedDate)

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_CALENDAR_REPO_NAME,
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
    var didRequestPermissions by rememberSaveable { mutableStateOf(false) }
    var lastHandledDeepLinkId by rememberSaveable { mutableLongStateOf(-1L) }

    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)

    DisposableEffect(overlays) {
        onDispose { overlays.wipeSyncPassphrase() }
    }

    LaunchedEffect(uiState.activeTab) {
        overlays.overflowMenuExpanded = false
    }

    val openCloudSyncOverlay: () -> Unit = {
        haptics.tick()
        viewModel.refreshSyncState(passphraseConfigured = overlays.isSyncPassphraseConfigured)
        overlays.showCloudSync = true
    }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.READ_CALENDAR)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.updatePermissions(
            hasCalendar = hasCalendarRuntimePermission(context, Manifest.permission.READ_CALENDAR),
            hasContacts = hasCalendarRuntimePermission(context, Manifest.permission.READ_CONTACTS)
        )
        viewModel.ensureObserversRegistered()
    }
    val importIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importIcsFromUri(uri) }
    val exportIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/calendar")
    ) { uri -> if (uri != null) viewModel.exportIcsToUri(uri) }
    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) overlays.requestVaultPassphrase(uri, CalendarPassphraseDialogMode.EXPORT_VAULT)
    }
    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) overlays.requestVaultPassphrase(uri, CalendarPassphraseDialogMode.IMPORT_VAULT)
    }
    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.saveSafFolder(uri) }

    LaunchedEffect(Unit) {
        val missing = requiredPermissions.filterNot { hasCalendarRuntimePermission(context, it) }
        if (!didRequestPermissions && missing.isNotEmpty()) {
            didRequestPermissions = true
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            viewModel.updatePermissions(
                hasCalendar = hasCalendarRuntimePermission(context, Manifest.permission.READ_CALENDAR),
                hasContacts = hasCalendarRuntimePermission(context, Manifest.permission.READ_CONTACTS)
            )
        }
        viewModel.ensureObserversRegistered()
    }

    DisposableEffect(lifecycleOwner, context, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.updatePermissions(
                    hasCalendar = hasCalendarRuntimePermission(context, Manifest.permission.READ_CALENDAR),
                    hasContacts = hasCalendarRuntimePermission(context, Manifest.permission.READ_CONTACTS)
                )
                viewModel.ensureObserversRegistered()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.pendingSnackbarMessage, locale) {
        val rawMessage = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(humanizeCalendarMessage(rawMessage, isOfflineFlavor, locale))
        viewModel.clearSnackbar()
    }

    LaunchedEffect(deepLinkEvent?.id) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        if (event.id == lastHandledDeepLinkId) {
            latestOnDeepLinkConsumed(event.id)
            return@LaunchedEffect
        }
        lastHandledDeepLinkId = event.id
        when (val link = event.link) {
            is PharosDeepLink.OpenCalendarDate -> {
                overlays.clearAll()
                val epochDay = link.epochDay
                val targetDate = if (epochDay != null) {
                    safeEpochDayToLocalDate(epochDay)
                } else {
                    LocalDate.now()
                }
                if (targetDate != null) {
                    viewModel.selectDate(targetDate)
                    if (uiState.activeTab == PharosCalendarTab.SETTINGS) {
                        viewModel.selectTab(PharosCalendarTab.AGENDA)
                    }
                }
            }

            is PharosDeepLink.CreateCalendarEvent -> {
                overlays.clearAll()
                val epochDay = link.epochDay
                val resolvedDate = if (epochDay != null) {
                    safeEpochDayToLocalDate(epochDay)
                } else {
                    uiState.selectedDate
                }
                if (resolvedDate != null) {
                    if (epochDay != null) viewModel.selectDate(resolvedDate)
                    val prefill = buildDeepLinkPrefillEvent(
                        rawTitle = link.title,
                        resolvedDate = resolvedDate,
                        calendars = uiState.calendars,
                        defaultReminderMinutes = uiState.preferences.defaultReminderMinutes
                    )
                    overlays.openEditor(prefill, resolvedDate, null)
                }
            }

            else -> Unit
        }
        latestOnDeepLinkConsumed(event.id)
    }

    val linkCopiedMessage = stringResource(R.string.snackbar_link_copied)
    val copiedMessage = stringResource(R.string.snackbar_copied)
    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )
    val updateInvalidUrlMsg = calendarNavLocalized("Недопустимая ссылка на релиз", "Invalid release link", locale)

    val showNotice: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) showNotice(linkCopiedMessage)
    }

    val handleUpdateOutcome: (UpdateCheckOutcome, Boolean) -> Unit = { outcome, force ->
        updateLastCheckedMillis = updatePreferences.getLastCheckEpochMs()
        val resolved = resolveCalendarUpdateOutcome(
            outcome = outcome,
            force = force,
            dismissedTag = updatePreferences.getDismissedTag(),
            locale = locale
        )
        resolved.statusMessage?.let { updateStatusMessage = it }
        resolved.releaseToPrompt?.let { overlays.pendingUpdateRelease = it }
        resolved.noticeMessage?.let(showNotice)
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

    val agendaLabel = stringResource(R.string.tab_agenda)
    val monthLabel = stringResource(R.string.tab_month)
    val gridLabel = stringResource(R.string.tab_grid)
    val settingsLabel = stringResource(R.string.tab_settings)

    val navItems = remember(agendaLabel, monthLabel, gridLabel, settingsLabel) {
        listOf(
            PharosNavItem(PharosCalendarTab.AGENDA.name, agendaLabel, Icons.Rounded.ViewAgenda),
            PharosNavItem(PharosCalendarTab.MONTH.name, monthLabel, Icons.Rounded.CalendarMonth),
            PharosNavItem(PharosCalendarTab.GRID.name, gridLabel, Icons.Rounded.ViewWeek),
            PharosNavItem(PharosCalendarTab.SETTINGS.name, settingsLabel, Icons.Rounded.Settings)
        )
    }

    val showScheduleChrome = uiState.activeTab != PharosCalendarTab.SETTINGS
    val overflowActions = remember(uiState.activeTab) {
        calendarTopBarOverflowActions(uiState.activeTab)
    }
    val topBarTitle = when (uiState.activeTab) {
        PharosCalendarTab.AGENDA -> agendaLabel
        PharosCalendarTab.MONTH -> monthLabel
        PharosCalendarTab.GRID -> gridLabel
        PharosCalendarTab.SETTINGS -> settingsLabel
    }

    val today = remember(uiState.occurrencesByDate, uiState.selectedDate) { LocalDate.now() }
    val hasUpcomingEvents = remember(uiState.occurrencesByDate, today) {
        hasUpcomingCalendarEvents(uiState.occurrencesByDate, today)
    }
    val hasSelectedDayEvents = remember(uiState.occurrencesByDate, uiState.selectedDate) {
        uiState.occurrencesByDate[uiState.selectedDate].orEmpty().isNotEmpty()
    }
    val showFab = shouldShowCalendarFab(
        activeTab = uiState.activeTab,
        isLoading = uiState.isLoading,
        isSearching = uiState.searchQuery.isNotBlank(),
        hasUpcomingEvents = hasUpcomingEvents,
        hasSelectedDayEvents = hasSelectedDayEvents,
        hasActiveOverlay = overlays.hasFullscreenOverlay
    )

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
        Box(modifier = Modifier.fillMaxSize()) {
            PharosScaffold(
                topBar = {
                    PharosTopBar(
                        title = topBarTitle,
                        showBottomHairline = uiState.activeTab != PharosCalendarTab.MONTH,
                        actions = {
                            if (showScheduleChrome) {
                                IconButton(
                                    onClick = {
                                        haptics.tick()
                                        viewModel.goToToday()
                                    },
                                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Today,
                                        contentDescription = stringResource(R.string.action_jump_today),
                                        tint = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                CalendarTopBarOverflowMenu(
                                    actions = overflowActions,
                                    expanded = overlays.overflowMenuExpanded,
                                    locale = locale,
                                    onExpandedChange = { next ->
                                        if (next) haptics.tick()
                                        overlays.overflowMenuExpanded = next
                                    },
                                    onActionSelected = { action ->
                                        overlays.overflowMenuExpanded = false
                                        when (action) {
                                            CalendarTopBarOverflowAction.FREE_SLOT_FINDER -> {
                                                haptics.tick()
                                                overlays.showFreeSlotFinderSheet = true
                                            }

                                            CalendarTopBarOverflowAction.YEAR_HEATMAP -> {
                                                haptics.tick()
                                                overlays.showYearHeatmap = true
                                            }

                                            CalendarTopBarOverflowAction.CLOUD_SYNC -> openCloudSyncOverlay()

                                            CalendarTopBarOverflowAction.HELP_GUIDE -> {
                                                haptics.tick()
                                                overlays.showHelpGuide = true
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    )
                },
                floatingActionButton = {
                    if (showFab) {
                        FloatingActionButton(
                            onClick = {
                                haptics.tick()
                                overlays.showQuickEntrySheet = true
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.action_add_event)
                            )
                        }
                    }
                },
                snackbarHost = {
                    if (!overlays.hasOverlayWithSnackbar) {
                        SnackbarHost(hostState = snackbarHostState)
                    }
                },
                navItems = navItems,
                selectedNavId = uiState.activeTab.name,
                onNavSelect = { id ->
                    val target = PharosCalendarTab.entries.firstOrNull { it.name == id }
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
                        PharosCalendarTab.AGENDA -> AgendaScreen(
                            uiState = uiState,
                            onSearchQueryChange = viewModel::onSearchQueryChange,
                            onEventClick = { occurrence -> overlays.selectedOccurrence = occurrence },
                            onToggleTask = viewModel::toggleTaskCompleted,
                            onJumpToToday = viewModel::goToToday,
                            onAddEventForDate = { date ->
                                haptics.tick()
                                overlays.openEditor(null, date, null)
                            }
                        )

                        PharosCalendarTab.MONTH -> MonthViewScreen(
                            uiState = uiState,
                            onSelectDate = viewModel::selectDate,
                            onNavigateMonth = viewModel::navigateMonth,
                            onOpenDatePicker = { overlays.showDatePickerSheet = true },
                            onOpenYearHeatmap = { overlays.showYearHeatmap = true },
                            onEventClick = { occurrence -> overlays.selectedOccurrence = occurrence },
                            onToggleTask = viewModel::toggleTaskCompleted,
                            onAddEventForDate = { date ->
                                haptics.tick()
                                overlays.openEditor(null, date, null)
                            }
                        )

                        PharosCalendarTab.GRID -> TimeGridScreen(
                            uiState = uiState,
                            onSelectDate = viewModel::selectDate,
                            onEventClick = { occurrence -> overlays.selectedOccurrence = occurrence },
                            onCreateEventAt = { date, startMinutes ->
                                haptics.tick()
                                overlays.openEditor(null, date, startMinutes)
                            },
                            onRescheduleEvent = viewModel::rescheduleEvent
                        )

                        PharosCalendarTab.SETTINGS -> CalendarSettingsScreen(
                            editionLabel = editionLabel,
                            versionName = BuildConfig.VERSION_NAME,
                            isOfflineFlavor = isOfflineFlavor,
                            preferences = uiState.preferences,
                            onPreferencesChange = { next ->
                                haptics.tick()
                                viewModel.updatePreferences(next)
                            },
                            calendarsCount = uiState.calendars.size,
                            eventsCount = uiState.allEvents.count { it.source == CalendarSource.LOCAL },
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            dynamicColor = dynamicColor,
                            onDynamicColorChange = onDynamicColorChange,
                            hapticsEnabled = hapticsEnabled,
                            onHapticsEnabledChange = onHapticsEnabledChange,
                            screenProtectionEnabled = screenProtectionEnabled,
                            onScreenProtectionChange = onScreenProtectionChange,
                            onOpenCalendarManager = {
                                haptics.tick()
                                overlays.showCalendarManagerSheet = true
                            },
                            onImportIcs = {
                                haptics.tick()
                                importIcsLauncher.launch(CALENDAR_ICS_IMPORT_MIME_TYPES)
                            },
                            onExportIcs = {
                                haptics.tick()
                                exportIcsLauncher.launch(CALENDAR_DEFAULT_ICS_FILENAME)
                            },
                            onOpenCloudSync = openCloudSyncOverlay,
                            onOpenVaultBackup = {
                                haptics.tick()
                                overlays.showVaultBackupDialog = true
                            },
                            onOpenAuditLog = {
                                haptics.tick()
                                overlays.showAuditLog = true
                            },
                            onOpenDonation = { openLinkWithFallback(SupportLinks.DONATION_URL) },
                            onOpenAbout = { overlays.showAboutSheet = true },
                            onOpenHelpGuide = { overlays.showHelpGuide = true },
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
                                    updateStatusMessage = calendarUpdateOfflineMessage(locale)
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
                            onOpenReleasesPage = { openLinkWithFallback(CALENDAR_RELEASES_URL) },
                            onShowMessage = showNotice
                        )
                    }
                }
            }

            CalendarFullscreenOverlays(
                overlays = overlays,
                uiState = uiState,
                syncSetupState = syncSetupState,
                auditEntries = auditEntries,
                isOfflineFlavor = isOfflineFlavor,
                locale = locale,
                haptics = haptics,
                snackbarHostState = snackbarHostState,
                viewModel = viewModel,
                onPickSafFolder = { safFolderLauncher.launch(null) },
                onShowNotice = showNotice
            )
        }

        CalendarModalOverlays(
            overlays = overlays,
            uiState = uiState,
            appName = appName,
            editionLabel = editionLabel,
            copiedMessage = copiedMessage,
            updateInvalidUrlMsg = updateInvalidUrlMsg,
            locale = locale,
            haptics = haptics,
            viewModel = viewModel,
            onExportVault = { exportVaultLauncher.launch(CALENDAR_DEFAULT_VAULT_FILENAME) },
            onImportVault = { importVaultLauncher.launch(CALENDAR_VAULT_IMPORT_MIME_TYPES) },
            onSkipUpdateRelease = updatePreferences::setDismissedTag,
            onOpenLinkWithFallback = openLinkWithFallback,
            onShowNotice = showNotice
        )
    }
}

@Composable
private fun CalendarTopBarOverflowMenu(
    actions: List<CalendarTopBarOverflowAction>,
    expanded: Boolean,
    locale: Locale,
    onExpandedChange: (Boolean) -> Unit,
    onActionSelected: (CalendarTopBarOverflowAction) -> Unit
) {
    if (actions.isEmpty()) return
    Box {
        IconButton(
            onClick = { onExpandedChange(true) },
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = calendarNavLocalized("Ещё", "More options", locale),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            actions.forEach { action ->
                if (action == CalendarTopBarOverflowAction.CLOUD_SYNC) {
                    HorizontalDivider(color = PharosTheme.colors.hairline)
                }
                val label = when (action) {
                    CalendarTopBarOverflowAction.FREE_SLOT_FINDER ->
                        stringResource(R.string.action_find_free_time)
                    CalendarTopBarOverflowAction.YEAR_HEATMAP ->
                        stringResource(R.string.calendar_month_year_heatmap)
                    CalendarTopBarOverflowAction.CLOUD_SYNC ->
                        calendarNavLocalized("Синхронизация и папка", "Sync & folder", locale)
                    CalendarTopBarOverflowAction.HELP_GUIDE ->
                        calendarNavLocalized("Справка и руководство", "Help & guide", locale)
                }
                val icon = when (action) {
                    CalendarTopBarOverflowAction.FREE_SLOT_FINDER -> Icons.Rounded.Schedule
                    CalendarTopBarOverflowAction.YEAR_HEATMAP -> Icons.Rounded.GridView
                    CalendarTopBarOverflowAction.CLOUD_SYNC -> Icons.Rounded.CloudSync
                    CalendarTopBarOverflowAction.HELP_GUIDE -> Icons.AutoMirrored.Rounded.HelpOutline
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = { onActionSelected(action) },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                )
            }
        }
    }
}
