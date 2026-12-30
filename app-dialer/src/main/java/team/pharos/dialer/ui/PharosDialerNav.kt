package team.pharos.dialer.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.dialer.BuildConfig
import team.pharos.dialer.R
import team.pharos.dialer.data.CallLogFilter
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.data.DialerSyncController
import team.pharos.dialer.data.PharosDialerDatabase
import team.pharos.dialer.data.RecordingRuleEntity
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.telecom.DefaultDialerHelper
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosInteropRouter
import team.pharos.sync.SyncProviderType
import team.pharos.sync.ui.ConflictResolverSheet
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.ui.WebDavDialog
import team.pharos.sync.ui.WebDavTestState
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val PERMISSION_PREFS_NAME = "pharos_dialer_permissions"
private const val KEY_RUNTIME_PERMISSIONS_REQUESTED = "runtime_permissions_requested"
private const val RECORDING_RULE_ACTION_ALLOW = "ALLOW"
private const val RECORDING_RULE_ACTION_DENY = "DENY"
private const val MAX_RECORDING_RULE_LABEL_LENGTH = 80
private const val PHAROS_DIALER_REPO_NAME = "PharosDialer"
private const val PHAROS_DIALER_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosDialer/releases"
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosDialer/"
private val SetDefaultChipMaxWidth = 216.dp

internal fun isRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun resolvePrimaryDialerTitle(isRussian: Boolean): String =
    if (isRussian) "Телефон" else "Phone"

internal fun resolveDefaultDialerPillLabel(isRussian: Boolean): String =
    if (isRussian) "Сделать основным" else "Set as default"

internal fun shouldShowDefaultDialerPill(
    isDefaultDialer: Boolean,
    selectedTab: PharosDialerTab = PharosDialerTab.KEYPAD
): Boolean = !isDefaultDialer && selectedTab == PharosDialerTab.KEYPAD

private fun navLocalized(ru: String, en: String): String =
    if (isRussianLocale()) ru else en

private val DIALER_RUNTIME_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.READ_CALL_LOG,
    Manifest.permission.CALL_PHONE,
    Manifest.permission.READ_PHONE_STATE
)

private enum class DialerOverlay {
    HELP_GUIDE,
    BLOCKLIST,
    DIAGNOSTIC,
    RECORDING_RULES,
    CLOUD_SYNC,
    AUDIT_LOG
}

private fun tabFromId(id: String): PharosDialerTab =
    PharosDialerTab.entries.firstOrNull { it.name == id } ?: PharosDialerTab.KEYPAD

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosDialerApp(
    viewModel: DialerViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
    deepLinkEvent: DeepLinkEvent<PharosDeepLink>? = null,
    onDeepLinkConsumed: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val isOfflineFlavor = BuildConfig.FLAVOR == "offline"
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val blocklistRules by viewModel.blocklistRules.collectAsStateWithLifecycle()
    val blockHiddenNumbers by viewModel.blockHiddenNumbers.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val dialerDao = remember(appContext) {
        PharosDialerDatabase.getInstance(appContext).dialerDao()
    }
    val recordingRules by remember(dialerDao) {
        dialerDao.observeRecordingRules()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val recordingConfig by viewModel.recordingConfig.collectAsStateWithLifecycle()
    val latestRecordingConfig by rememberUpdatedState(recordingConfig)
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val showSupportBanner by viewModel.showSupportBanner.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        val primaryLocale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0] ?: Locale.getDefault()
        }
        isRussianLocale(primaryLocale)
    }

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_DIALER_REPO_NAME,
            currentVersion = BuildConfig.VERSION_NAME,
            isOfflineEdition = isOfflineFlavor,
            auditLogger = team.pharos.sync.network.PersistentNetworkAudit.getOrCreate(appContext)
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

    var showSpeedDialSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showBlocklist by rememberSaveable { mutableStateOf(false) }
    var showRecordingRules by rememberSaveable { mutableStateOf(false) }
    var showDiagnostic by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showConflictsSheet by remember { mutableStateOf(false) }
    var showWebDavDialog by remember { mutableStateOf(false) }
    var webDavTestState by remember { mutableStateOf<WebDavTestState>(WebDavTestState.Idle) }
    var showPassphraseDialog by remember { mutableStateOf(false) }
    var syncAfterPassphrase by remember { mutableStateOf(false) }
    var syncPassphrase by remember { mutableStateOf<CharArray?>(null) }
    var activePlayerRecordingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var recordingsFilterPhone by rememberSaveable { mutableStateOf<String?>(null) }
    var dismissedStateFilterPhone by rememberSaveable { mutableStateOf<String?>(null) }
    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)

    val clearAllOverlays = {
        showSpeedDialSheet = false
        showAboutSheet = false
        showBlocklist = false
        showRecordingRules = false
        showDiagnostic = false
        showCloudSync = false
        showAuditLog = false
        showHelpGuide = false
        showConflictsSheet = false
        showWebDavDialog = false
        webDavTestState = WebDavTestState.Idle
        showPassphraseDialog = false
        syncAfterPassphrase = false
        pendingUpdateRelease = null
        activePlayerRecordingId = null
    }

    val stateFilterPhone = uiState.recordingsFilterPhone?.trim()?.takeIf { it.isNotEmpty() }
    val effectiveRecordingsFilterPhone = remember(
        recordingsFilterPhone,
        stateFilterPhone,
        dismissedStateFilterPhone
    ) {
        recordingsFilterPhone?.trim()?.takeIf { it.isNotEmpty() }
            ?: stateFilterPhone?.takeIf { it != dismissedStateFilterPhone }
    }

    val filteredRecordings by produceState(
        initialValue = emptyList<CallRecordingEntity>(),
        key1 = recordings,
        key2 = effectiveRecordingsFilterPhone
    ) {
        val target = effectiveRecordingsFilterPhone.orEmpty()
        value = if (target.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                filterRecordingsByPhone(recordings, target)
            }
        }
    }
    val visibleRecordings = if (effectiveRecordingsFilterPhone.isNullOrEmpty()) {
        recordings
    } else {
        filteredRecordings
    }

    DisposableEffect(Unit) {
        onDispose {
            syncPassphrase?.fill('\u0000')
            syncPassphrase = null
        }
    }

    val activePlayerRecording = remember(activePlayerRecordingId, recordings) {
        val targetId = activePlayerRecordingId ?: return@remember null
        recordings.firstOrNull { it.id == targetId }
    }

    LaunchedEffect(activePlayerRecordingId, recordings) {
        val targetId = activePlayerRecordingId
        if (targetId != null && recordings.none { it.id == targetId }) {
            activePlayerRecordingId = null
        }
    }

    var safFolderLaunchInFlight by remember { mutableStateOf(false) }
    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        safFolderLaunchInFlight = false
        if (uri != null) {
            viewModel.saveSafFolder(uri)
        }
    }
    val launchSafFolderPicker = remember(safFolderLauncher) {
        {
            if (!safFolderLaunchInFlight) {
                safFolderLaunchInFlight = true
                runCatching { safFolderLauncher.launch(null) }
                    .onFailure { safFolderLaunchInFlight = false }
            }
        }
    }

    var exportBlocklistLaunchInFlight by remember { mutableStateOf(false) }
    val exportBlocklistLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        exportBlocklistLaunchInFlight = false
        if (uri != null) {
            viewModel.exportBlocklistToUri(uri)
        }
    }
    val launchExportBlocklist = remember(exportBlocklistLauncher) {
        {
            if (!exportBlocklistLaunchInFlight) {
                exportBlocklistLaunchInFlight = true
                runCatching { exportBlocklistLauncher.launch("pharos-blocklist.json") }
                    .onFailure { exportBlocklistLaunchInFlight = false }
            }
        }
    }

    var importBlocklistLaunchInFlight by remember { mutableStateOf(false) }
    val importBlocklistLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        importBlocklistLaunchInFlight = false
        if (uri != null) {
            viewModel.importBlocklistFromUri(uri)
        }
    }
    val launchImportBlocklist = remember(importBlocklistLauncher) {
        {
            if (!importBlocklistLaunchInFlight) {
                importBlocklistLaunchInFlight = true
                runCatching {
                    importBlocklistLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }.onFailure { importBlocklistLaunchInFlight = false }
            }
        }
    }

    val permissionPrefs = remember(context) {
        (context.applicationContext ?: context)
            .getSharedPreferences(PERMISSION_PREFS_NAME, Context.MODE_PRIVATE)
    }

    val refreshPermissions = remember(context, viewModel) {
        {
            viewModel.updatePermissions(
                hasContacts = context.hasPermission(Manifest.permission.READ_CONTACTS),
                hasCallLog = context.hasPermission(Manifest.permission.READ_CALL_LOG)
            )
        }
    }

    var permissionLaunchInFlight by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        permissionLaunchInFlight = false
        permissionPrefs.edit { putBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, true) }
        refreshPermissions()
        viewModel.ensureObserversRegistered()
    }

    var defaultDialerLaunchInFlight by remember { mutableStateOf(false) }
    val defaultDialerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        defaultDialerLaunchInFlight = false
        refreshPermissions()
        viewModel.ensureObserversRegistered()
        viewModel.refreshAll()
    }

    val requestDefaultDialer = remember(context, defaultDialerLauncher) {
        {
            if (!defaultDialerLaunchInFlight) {
                val intent = DefaultDialerHelper.createDefaultDialerIntent(context)
                if (intent != null) {
                    defaultDialerLaunchInFlight = true
                    runCatching { defaultDialerLauncher.launch(intent) }
                        .onFailure { defaultDialerLaunchInFlight = false }
                }
            }
        }
    }

    val requestRuntimePermissions = remember(permissionPrefs, permissionLauncher) {
        {
            if (!permissionLaunchInFlight) {
                permissionLaunchInFlight = true
                permissionPrefs.edit { putBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, true) }
                runCatching { permissionLauncher.launch(DIALER_RUNTIME_PERMISSIONS) }
                    .onFailure { permissionLaunchInFlight = false }
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshPermissions()
        viewModel.ensureObserversRegistered()
        val alreadyRequested = permissionPrefs.getBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, false)
        val hasMissingPermission = DIALER_RUNTIME_PERMISSIONS.any { !context.hasPermission(it) }
        if (!alreadyRequested && hasMissingPermission && !permissionLaunchInFlight) {
            permissionLaunchInFlight = true
            permissionPrefs.edit { putBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, true) }
            runCatching { permissionLauncher.launch(DIALER_RUNTIME_PERMISSIONS) }
                .onFailure { permissionLaunchInFlight = false }
        }
    }

    val showNotice: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
    val missingContactsMsg = stringResource(R.string.interop_app_missing_contacts)
    val missingCalendarMsg = stringResource(R.string.interop_app_missing_calendar)
    val updateUpToDateMsg = navLocalized(
        "Установлена актуальная версия",
        "You're up to date"
    )
    val updateOfflineDisabledMsg = navLocalized(
        "Проверка обновлений отключена в офлайн-версии",
        "Update checks are disabled in the offline edition"
    )
    val updateCheckFailedMsg = navLocalized(
        "Не удалось проверить обновления. Попробуйте позже.",
        "Could not check for updates. Please try again later."
    )
    val updateSkippedMsg = navLocalized(
        "Проверка обновлений пропущена по расписанию",
        "Update check skipped by schedule"
    )
    val updateInvalidUrlMsg = navLocalized(
        "Недопустимая ссылка на релиз",
        "Invalid release link"
    )
    val handleUpdateOutcome: (UpdateCheckOutcome, Boolean) -> Unit = { outcome, force ->
        updateLastCheckedMillis = updatePreferences.getLastCheckEpochMs()
        when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                val release = outcome.release
                val versionLabel = release.versionName.ifBlank { release.tagName }
                updateStatusMessage = navLocalized(
                    "Доступно обновление: $versionLabel",
                    "Update available: $versionLabel"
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

    DisposableEffect(lifecycleOwner, viewModel, refreshPermissions) {
        var wasPaused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> wasPaused = true
                Lifecycle.Event.ON_RESUME -> {
                    refreshPermissions()
                    viewModel.ensureObserversRegistered()
                    if (wasPaused) {
                        wasPaused = false
                        viewModel.refreshAll()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(deepLinkEvent?.id) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        clearAllOverlays()
        when (val link = event.link) {
            is PharosDeepLink.DialNumber -> {
                recordingsFilterPhone = null
                dismissedStateFilterPhone = null
                viewModel.clearRecordingsFilterPhone()
                val number = link.phone.trim().takeIf { it.isNotEmpty() }
                if (number != null) {
                    viewModel.setDialInput(number)
                }
                viewModel.selectTab(PharosDialerTab.KEYPAD)
            }

            is PharosDeepLink.OpenRecordings -> {
                recordingsFilterPhone = link.filterPhone?.trim()?.takeIf { it.isNotEmpty() }
                dismissedStateFilterPhone = null
                viewModel.selectTab(PharosDialerTab.RECORDINGS)
            }

            else -> Unit
        }
        latestOnDeepLinkConsumed(event.id)
    }

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    val tabKeypadLabel = stringResource(R.string.tab_keypad)
    val tabRecentsLabel = stringResource(R.string.tab_recents)
    val tabRecordingsLabel = stringResource(R.string.tab_recordings)
    val tabSettingsLabel = stringResource(R.string.tab_settings)
    val navItems = remember(
        tabKeypadLabel,
        tabRecentsLabel,
        tabRecordingsLabel,
        tabSettingsLabel,
        uiState.missedCount,
        uiState.recordingsCount
    ) {
        listOf(
            PharosNavItem(
                id = PharosDialerTab.KEYPAD.name,
                label = tabKeypadLabel,
                icon = Icons.Rounded.Dialpad
            ),
            PharosNavItem(
                id = PharosDialerTab.RECENTS.name,
                label = tabRecentsLabel,
                icon = Icons.Rounded.History,
                badgeCount = uiState.missedCount
            ),
            PharosNavItem(
                id = PharosDialerTab.RECORDINGS.name,
                label = tabRecordingsLabel,
                icon = Icons.Rounded.Mic,
                badgeCount = uiState.recordingsCount
            ),
            PharosNavItem(
                id = PharosDialerTab.SETTINGS.name,
                label = tabSettingsLabel,
                icon = Icons.Rounded.Settings
            )
        )
    }

    val editionLabel = stringResource(
        if (BuildConfig.FLAVOR == "offline") R.string.edition_offline else R.string.edition_standard
    )
    val linkCopiedMessage = if (isRu) "Ссылка скопирована" else "Link copied"
    val copiedMessage = if (isRu) "Скопировано" else "Copied"

    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) {
            scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
        }
    }

    val copyTextWithFeedback: (String, String) -> Unit = { label, text ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
    }

    val topOverlay = when {
        showAuditLog -> DialerOverlay.AUDIT_LOG
        showCloudSync -> DialerOverlay.CLOUD_SYNC
        showRecordingRules -> DialerOverlay.RECORDING_RULES
        showDiagnostic -> DialerOverlay.DIAGNOSTIC
        showBlocklist -> DialerOverlay.BLOCKLIST
        showHelpGuide -> DialerOverlay.HELP_GUIDE
        else -> null
    }
    val hasOverlay = topOverlay != null

    Box(modifier = Modifier.fillMaxSize()) {
        PharosScaffold(
            topBar = {
                DialerTopBar(
                    activeTab = uiState.activeTab,
                    isDefaultDialer = uiState.isDefaultDialer,
                    isRu = isRu,
                    onSetDefaultDialer = {
                        haptics.tick()
                        requestDefaultDialer()
                    }
                )
            },
            snackbarHost = {
                if (!hasOverlay) {
                    SnackbarHost(hostState = snackbarHostState)
                }
            },
            navItems = navItems,
            selectedNavId = uiState.activeTab.name,
            onNavSelect = { nextId ->
                val nextTab = tabFromId(nextId)
                if (nextTab != uiState.activeTab) {
                    haptics.tick()
                    if (hasOverlay) {
                        clearAllOverlays()
                    }
                    if (uiState.activeTab == PharosDialerTab.RECORDINGS) {
                        recordingsFilterPhone = null
                        dismissedStateFilterPhone = null
                        viewModel.clearRecordingsFilterPhone()
                    }
                    viewModel.selectTab(nextTab)
                    if (nextTab == PharosDialerTab.RECENTS && hasUnreadMissedOrRejected(uiState)) {
                        viewModel.markMissedRead()
                    }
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
                    PharosDialerTab.KEYPAD -> {
                        KeypadScreen(
                            uiState = uiState,
                            onAppendDigit = { digit ->
                                haptics.dialKey()
                                viewModel.appendDigit(digit)
                            },
                            onBackspace = {
                                haptics.tick()
                                viewModel.backspaceDigit()
                            },
                            onClearInput = {
                                haptics.tick()
                                viewModel.clearDialInput()
                            },
                            onLongPressSpeedDial = { slot ->
                                haptics.confirm()
                                viewModel.triggerSpeedDial(slot)
                            },
                            onCallClick = { number ->
                                haptics.confirm()
                                viewModel.placeCall(number)
                            },
                            onSelectSimIndex = { index ->
                                haptics.tick()
                                viewModel.selectSimIndex(index)
                            },
                            onSmsClick = { number -> openSms(context, number) },
                            onAddContactClick = { number -> openAddContact(context, number) },
                            onOpenSpeedDial = {
                                haptics.tick()
                                showSpeedDialSheet = true
                            }
                        )
                    }

                    PharosDialerTab.RECENTS -> {
                        RecentsScreen(
                            uiState = uiState,
                            onSelectFilter = { filter ->
                                haptics.tick()
                                viewModel.selectCallLogFilter(filter)
                                if (filter == CallLogFilter.MISSED && hasUnreadMissedOrRejected(uiState)) {
                                    viewModel.markMissedRead()
                                }
                            },
                            onQueryChange = viewModel::onCallLogQueryChange,
                            onCallClick = { number, simOverride ->
                                haptics.confirm()
                                viewModel.placeCall(number, simOverride)
                            },
                            onSmsClick = { number -> openSms(context, number) },
                            onAddContactClick = { number -> openAddContact(context, number) },
                            onBlockNumberClick = { number, label ->
                                haptics.warning()
                                viewModel.blockNumber(number, label)
                            },
                            onDeleteGroup = { entryIds ->
                                haptics.warning()
                                viewModel.deleteCallLogGroup(entryIds)
                            },
                            onRequestPermissions = requestRuntimePermissions,
                            onOpenRecording = { recordingId ->
                                haptics.tick()
                                if (recordings.any { it.id == recordingId }) {
                                    activePlayerRecordingId = recordingId
                                } else {
                                    viewModel.selectTab(PharosDialerTab.RECORDINGS)
                                }
                            },
                            recordings = recordings,
                            onMarkMissedRead = viewModel::markMissedRead,
                            onCreateNoteClick = { title, body, number ->
                                haptics.tick()
                                val opened = PharosInteropRouter.createNote(
                                    context,
                                    title = title,
                                    body = body,
                                    tags = "call",
                                    label = "Call note",
                                    contactRef = number.takeIf { it.isNotBlank() }
                                )
                                if (!opened) {
                                    showNotice(
                                        navLocalized(
                                            "Установите Pharos Notes, чтобы создавать заметки о звонках",
                                            "Install Pharos Notes to create call notes"
                                        )
                                    )
                                }
                            },
                            onOpenContact = { phone, name ->
                                haptics.tick()
                                if (!PharosInteropRouter.openOrCreateContact(
                                        context,
                                        phone = phone,
                                        name = name
                                    )
                                ) {
                                    showNotice(missingContactsMsg)
                                }
                            },
                            onCreateCalendarEvent = { title ->
                                haptics.tick()
                                if (!PharosInteropRouter.createCalendarEvent(
                                        context,
                                        title = title,
                                        epochDay = LocalDate.now().toEpochDay()
                                    )
                                ) {
                                    showNotice(missingCalendarMsg)
                                }
                            }
                        )
                    }

                    PharosDialerTab.RECORDINGS -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            val activePhoneFilter = effectiveRecordingsFilterPhone
                            if (activePhoneFilter != null) {
                                ActivePhoneFilterBanner(
                                    phone = activePhoneFilter,
                                    isRu = isRu,
                                    onClear = {
                                        haptics.tick()
                                        recordingsFilterPhone = null
                                        dismissedStateFilterPhone = stateFilterPhone
                                        viewModel.clearRecordingsFilterPhone()
                                    }
                                )
                            }
                            RecordingsScreen(
                                recordings = visibleRecordings,
                                onOpenRecording = { recording ->
                                    haptics.tick()
                                    activePlayerRecordingId = recording.id
                                },
                                onToggleStar = { recording ->
                                    viewModel.toggleRecordingStar(recording)
                                },
                                onDeleteRecording = { recording ->
                                    if (activePlayerRecordingId == recording.id) {
                                        activePlayerRecordingId = null
                                    }
                                    viewModel.deleteRecording(recording)
                                },
                                onOpenDiagnostic = {
                                    haptics.tick()
                                    showDiagnostic = true
                                },
                                onOpenContact = { phone, name ->
                                    haptics.tick()
                                    if (!PharosInteropRouter.openOrCreateContact(
                                            context,
                                            phone = phone,
                                            name = name
                                        )
                                    ) {
                                        showNotice(missingContactsMsg)
                                    }
                                },
                                onCreateCalendarEvent = { title ->
                                    haptics.tick()
                                    if (!PharosInteropRouter.createCalendarEvent(
                                            context,
                                            title = title,
                                            epochDay = LocalDate.now().toEpochDay()
                                        )
                                    ) {
                                        showNotice(missingCalendarMsg)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    PharosDialerTab.SETTINGS -> {
                        DialerSettingsScreen(
                            editionLabel = editionLabel,
                            versionName = BuildConfig.VERSION_NAME,
                            isDefaultDialer = uiState.isDefaultDialer,
                            simAccounts = uiState.simAccounts,
                            selectedSimIndex = uiState.selectedSimIndex,
                            onSelectSimIndex = viewModel::selectSimIndex,
                            recordingConfig = recordingConfig,
                            recordingRulesCount = recordingRules.size,
                            blocklistCount = blocklistRules.size,
                            speedDialCount = uiState.speedDials.size,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            dynamicColor = dynamicColor,
                            onDynamicColorChange = onDynamicColorChange,
                            hapticsEnabled = hapticsEnabled,
                            onHapticsEnabledChange = onHapticsEnabledChange,
                            screenProtectionEnabled = screenProtectionEnabled,
                            onScreenProtectionChange = onScreenProtectionChange,
                            onRequestDefaultDialer = requestDefaultDialer,
                            onOpenDiagnostic = { showDiagnostic = true },
                            onOpenRecordingRules = { showRecordingRules = true },
                            onOpenBlocklist = { showBlocklist = true },
                            onOpenSpeedDial = { showSpeedDialSheet = true },
                            onOpenCloudSync = {
                                viewModel.refreshSyncSetupState()
                                showCloudSync = true
                            },
                            onOpenAuditLog = { showAuditLog = true },
                            onOpenHelpGuide = { showHelpGuide = true },
                            isOfflineEdition = isOfflineFlavor,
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
                                openLinkWithFallback(PHAROS_DIALER_RELEASES_URL)
                            },
                            onOpenSupportUrl = { openLinkWithFallback(SupportLinks.DONATION_URL) },
                            onOpenAbout = { showAboutSheet = true },
                            showSupportBanner = showSupportBanner,
                            onSupportBannerLater = viewModel::onSupportBannerLater,
                            onSupportBannerDismissForever = viewModel::onSupportBannerDismissForever
                        )
                    }
                }
            }
        }

        PharosOverlayHost(
            visible = showHelpGuide,
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler(enabled = topOverlay == DialerOverlay.HELP_GUIDE) {
                showHelpGuide = false
            }
            DialerHelpGuideScreen(
                onBack = { showHelpGuide = false }
            )
        }

        PharosOverlayHost(
            visible = showBlocklist,
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler(enabled = topOverlay == DialerOverlay.BLOCKLIST) {
                showBlocklist = false
            }
            BlocklistScreen(
                rules = blocklistRules,
                blockHiddenNumbers = blockHiddenNumbers,
                onBack = { showBlocklist = false },
                onToggleBlockHidden = { enabled ->
                    viewModel.setBlockHiddenNumbers(enabled)
                },
                onAddRule = { pattern, matchType, label, isAllowlist ->
                    viewModel.addBlocklistRule(pattern, matchType, label, isAllowlist)
                },
                onDeleteRule = { id ->
                    viewModel.deleteBlocklistRule(id)
                },
                onExportRules = {
                    launchExportBlocklist()
                },
                onImportRules = {
                    launchImportBlocklist()
                }
            )
        }

        PharosOverlayHost(
            visible = showDiagnostic,
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler(enabled = topOverlay == DialerOverlay.DIAGNOSTIC) {
                showDiagnostic = false
            }
            RecordingDiagnosticScreen(
                config = recordingConfig,
                onUpdateConfig = viewModel::updateRecordingConfig,
                onBack = { showDiagnostic = false }
            )
        }

        PharosOverlayHost(
            visible = showRecordingRules,
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler(enabled = topOverlay == DialerOverlay.RECORDING_RULES) {
                showRecordingRules = false
            }
            RecordingRulesScreen(
                mode = recordingConfig.autoRecordMode,
                rules = recordingRules,
                onModeChange = { nextMode ->
                    viewModel.updateRecordingConfig(
                        latestRecordingConfig.copy(autoRecordMode = nextMode)
                    )
                },
                onAddRule = { phoneNumber, label ->
                    val trimmedNumber = phoneNumber.trim()
                    if (trimmedNumber.isNotEmpty()) {
                        val action = if (recordingConfig.autoRecordMode == AutoRecordMode.EXCEPT_DENYLIST) {
                            RECORDING_RULE_ACTION_DENY
                        } else {
                            RECORDING_RULE_ACTION_ALLOW
                        }
                        val normalizedNumber = PhoneNormalizer.normalize(trimmedNumber) ?: trimmedNumber
                        val cleanLabel = label?.trim().orEmpty().take(MAX_RECORDING_RULE_LABEL_LENGTH)
                        scope.launch(Dispatchers.IO) {
                            val existing = dialerDao.getAllRecordingRules().firstOrNull { rule ->
                                rule.action.equals(action, ignoreCase = true) &&
                                    (PhoneNormalizer.normalize(rule.targetNumber) ?: rule.targetNumber) == normalizedNumber
                            }
                            if (existing == null) {
                                dialerDao.upsertRecordingRule(
                                    RecordingRuleEntity(
                                        targetNumber = normalizedNumber,
                                        action = action,
                                        label = cleanLabel
                                    )
                                )
                            } else if (existing.label != cleanLabel) {
                                dialerDao.upsertRecordingRule(existing.copy(label = cleanLabel))
                            }
                        }
                    }
                },
                onDeleteRule = { ruleId ->
                    if (ruleId > 0L) {
                        scope.launch(Dispatchers.IO) {
                            dialerDao.deleteRecordingRule(ruleId)
                        }
                    }
                },
                onBack = { showRecordingRules = false },
                legalConsentAcknowledged = recordingConfig.legalConsentAcknowledged,
                onAcknowledgeLegalConsent = {
                    viewModel.updateRecordingConfig(
                        latestRecordingConfig.copy(legalConsentAcknowledged = true)
                    )
                },
                onAcknowledgeAndChangeMode = { nextMode ->
                    viewModel.updateRecordingConfig(
                        latestRecordingConfig.copy(
                            legalConsentAcknowledged = true,
                            autoRecordMode = nextMode
                        )
                    )
                }
            )
        }

        PharosOverlayHost(
            visible = showCloudSync,
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler(enabled = topOverlay == DialerOverlay.CLOUD_SYNC) {
                showCloudSync = false
            }
            SyncSetupScreen(
                state = syncSetupState,
                onBack = { showCloudSync = false },
                onConnectGoogleDrive = {
                    haptics.tick()
                    viewModel.showOAuthNotConfiguredMessage()
                },
                onConnectYandexDisk = {
                    haptics.tick()
                    viewModel.showOAuthNotConfiguredMessage()
                },
                onOpenWebDavSetup = {
                    haptics.tick()
                    if (viewModel.syncController.isOfflineFlavor) {
                        viewModel.showOAuthNotConfiguredMessage()
                    } else {
                        webDavTestState = WebDavTestState.Idle
                        showWebDavDialog = true
                    }
                },
                onPickSafFolder = {
                    haptics.tick()
                    launchSafFolderPicker()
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
                        launchSafFolderPicker()
                    } else {
                        val currentPassphrase = syncPassphrase
                        if (currentPassphrase == null || currentPassphrase.isEmpty()) {
                            syncAfterPassphrase = true
                            showPassphraseDialog = true
                        } else {
                            viewModel.syncNowWithSaf(currentPassphrase.copyOf())
                        }
                    }
                },
                onSetupPassphrase = {
                    haptics.tick()
                    syncAfterPassphrase = false
                    showPassphraseDialog = true
                },
                onToggleWifiOnly = viewModel::toggleWifiOnly,
                onToggleChargingOnly = viewModel::toggleChargingOnly,
                onOpenConflicts = {
                    haptics.tick()
                    showConflictsSheet = true
                },
                onOpenAuditLog = {
                    haptics.tick()
                    showAuditLog = true
                }
            )
        }

        PharosOverlayHost(
            visible = showAuditLog,
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler(enabled = topOverlay == DialerOverlay.AUDIT_LOG) {
                showAuditLog = false
            }
            NetworkAuditLogScreen(
                entries = auditEntries,
                onBack = { showAuditLog = false },
                onClearLog = { viewModel.clearAuditLog() }
            )
        }

        if (hasOverlay) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }
    }

    if (activePlayerRecording != null) {
        ModalBottomSheet(
            onDismissRequest = { activePlayerRecordingId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            RecordingPlayerSheetContent(
                recording = activePlayerRecording,
                onSaveNote = { recordingId, note ->
                    viewModel.saveRecordingNote(recordingId, note)
                },
                onToggleStar = { recording ->
                    viewModel.toggleRecordingStar(recording)
                },
                onDelete = { recording ->
                    activePlayerRecordingId = null
                    viewModel.deleteRecording(recording)
                },
                onDismiss = { activePlayerRecordingId = null },
                onOpenContact = {
                    haptics.tick()
                    val opened = PharosInteropRouter.openOrCreateContact(
                        context,
                        phone = activePlayerRecording.phoneNumber,
                        name = activePlayerRecording.contactName.trim().takeIf { it.isNotEmpty() }
                    )
                    if (!opened) {
                        showNotice(missingContactsMsg)
                    }
                },
                onCreateCalendarEvent = {
                    haptics.tick()
                    val recTitle = activePlayerRecording.contactName.trim()
                        .ifEmpty { activePlayerRecording.phoneNumber.trim() }
                        .ifEmpty { navLocalized("Звонок", "Call") }
                    val eventTitle = navLocalized("Перезвонить: $recTitle", "Follow up: $recTitle")
                    val opened = PharosInteropRouter.createCalendarEvent(
                        context,
                        title = eventTitle,
                        epochDay = LocalDate.now().toEpochDay()
                    )
                    if (!opened) {
                        showNotice(missingCalendarMsg)
                    }
                }
            )
        }
    }

    if (showConflictsSheet) {
        ConflictResolverSheet(
            conflicts = emptyList(),
            onResolve = { _, _, _ -> showConflictsSheet = false },
            onDismiss = { showConflictsSheet = false }
        )
    }

    if (showWebDavDialog) {
        val unavailableMessage = if (isRu) {
            "Подключение WebDAV пока недоступно. Используйте локальную копию или синхронизацию через папку."
        } else {
            "WebDAV connection is not available yet. Use a local backup or folder sync instead."
        }
        WebDavDialog(
            testState = webDavTestState,
            onDismiss = {
                showWebDavDialog = false
                webDavTestState = WebDavTestState.Idle
            },
            onTestConnection = { _ ->
                webDavTestState = WebDavTestState.Error(unavailableMessage)
            },
            onSave = { _ ->
                webDavTestState = WebDavTestState.Error(unavailableMessage)
            }
        )
    }

    if (showPassphraseDialog) {
        SyncPassphraseDialog(
            isRu = isRu,
            onDismiss = {
                showPassphraseDialog = false
                syncAfterPassphrase = false
            },
            onConfirm = { chars ->
                val shouldSyncNow = syncAfterPassphrase
                syncAfterPassphrase = false
                showPassphraseDialog = false
                syncPassphrase?.fill('\u0000')
                syncPassphrase = chars.copyOf()
                viewModel.setSessionPassphraseConfigured(true)
                if (shouldSyncNow) {
                    viewModel.syncNowWithSaf(chars)
                } else {
                    chars.fill('\u0000')
                }
            }
        )
    }

    if (showSpeedDialSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSpeedDialSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SpeedDialSheetContent(
                speedDials = uiState.speedDials,
                contacts = uiState.contacts,
                onSaveSlot = { slot, phoneNumber, displayName ->
                    haptics.confirm()
                    viewModel.saveSpeedDial(slot, phoneNumber, displayName)
                },
                onClearSlot = { slot ->
                    haptics.tick()
                    viewModel.clearSpeedDial(slot)
                },
                onCallSlot = { phoneNumber ->
                    haptics.confirm()
                    showSpeedDialSheet = false
                    viewModel.placeCall(phoneNumber)
                },
                onDismiss = { showSpeedDialSheet = false }
            )
        }
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            PharosAboutSupportContent(
                appName = stringResource(R.string.app_name),
                versionName = BuildConfig.VERSION_NAME,
                editionLabel = editionLabel,
                onOpenUrl = openLinkWithFallback,
                onCopyText = copyTextWithFeedback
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

@Composable
private fun DialerTopBar(
    activeTab: PharosDialerTab,
    isDefaultDialer: Boolean,
    isRu: Boolean,
    onSetDefaultDialer: () -> Unit
) {
    val title = when (activeTab) {
        PharosDialerTab.KEYPAD -> resolvePrimaryDialerTitle(isRussian = isRu)
        PharosDialerTab.RECENTS -> stringResource(R.string.tab_recents)
        PharosDialerTab.RECORDINGS -> stringResource(R.string.tab_recordings)
        PharosDialerTab.SETTINGS -> stringResource(R.string.tab_settings)
    }
    val showDefaultPill = shouldShowDefaultDialerPill(
        isDefaultDialer = isDefaultDialer,
        selectedTab = activeTab
    )

    PharosTopBar(
        title = title,
        actions = {
            if (showDefaultPill) {
                SetDefaultDialerChip(
                    label = resolveDefaultDialerPillLabel(isRussian = isRu),
                    onClick = onSetDefaultDialer
                )
            }
        }
    )
}

@Composable
private fun SetDefaultDialerChip(
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .padding(end = PharosSpacing.xs)
            .widthIn(min = PharosSpacing.minTouchTarget)
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.widthIn(max = SetDefaultChipMaxWidth),
            shape = RoundedCornerShape(PharosCornerRadius.pill),
            color = PharosTheme.colors.accentSoft,
            contentColor = PharosTheme.colors.accentInk,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = PharosTheme.colors.accentInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun SyncPassphraseDialog(
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val minLength = DialerSyncController.MIN_PASSPHRASE_LENGTH
    val isValid = passphrase.length >= minLength

    val title = if (isRu) "Парольная фраза" else "Sync passphrase"
    val body = if (isRu) {
        "Хранится только в памяти для шифрования резервной копии (минимум $minLength символов)."
    } else {
        "Kept in memory only to encrypt your sync snapshot (at least $minLength characters)."
    }
    val label = if (isRu) "Парольная фраза" else "Passphrase"
    val showCd = if (isRu) "Показать пароль" else "Show passphrase"
    val hideCd = if (isRu) "Скрыть пароль" else "Hide passphrase"
    val confirmLabel = if (isRu) "Продолжить" else "Continue"

    DisposableEffect(Unit) {
        onDispose {
            passphrase = ""
        }
    }

    AlertDialog(
        onDismissRequest = {
            passphrase = ""
            onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(label) },
                    singleLine = true,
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
                                contentDescription = if (visible) hideCd else showCd,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    val chars = passphrase.toCharArray()
                    passphrase = ""
                    onConfirm(chars)
                }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphrase = ""
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

fun openSms(context: Context, number: String): Boolean {
    val sanitized = sanitizeActionNumber(number) ?: return false
    return PharosInteropRouter.openSmsThread(context, sanitized)
}

fun openAddContact(context: Context, number: String): Boolean {
    val sanitized = sanitizeActionNumber(number) ?: return false
    val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
        type = ContactsContract.RawContacts.CONTENT_TYPE
        putExtra(ContactsContract.Intents.Insert.PHONE, sanitized)
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

private fun sanitizeActionNumber(rawNumber: String): String? {
    val cleaned = buildString(rawNumber.length) {
        for (ch in rawNumber) {
            if (ch >= ' ' && ch != '\u007F') append(ch)
        }
    }.trim()
    return cleaned.takeIf { it.isNotEmpty() }
}

@Composable
private fun ActivePhoneFilterBanner(
    phone: String,
    isRu: Boolean,
    onClear: () -> Unit
) {
    val formatted = remember(phone) { PhoneNormalizer.format(phone).ifBlank { phone } }
    val label = if (isRu) "Фильтр: $formatted" else "Filtered: $formatted"
    val clearCd = if (isRu) "Сбросить фильтр" else "Clear filter"

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = PharosSpacing.xs
            ),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = PharosTheme.colors.accentSoft,
        contentColor = PharosTheme.colors.accentInk,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.sm, end = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = PharosTheme.colors.accentInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = clearCd,
                    tint = PharosTheme.colors.accentInk
                )
            }
        }
    }
}

private fun filterRecordingsByPhone(
    recordings: List<CallRecordingEntity>,
    rawFilterPhone: String
): List<CallRecordingEntity> {
    val trimmed = rawFilterPhone.trim()
    if (trimmed.isEmpty()) return recordings
    val targetCanonical = PhoneNormalizer.canonicalComparisonKey(trimmed)
    val targetDigits = PhoneNormalizer.searchableDigits(trimmed)
    val lowerTarget = trimmed.lowercase(Locale.getDefault())
    return recordings.filter { recording ->
        val recPhone = recording.phoneNumber
        if (targetCanonical != null &&
            PhoneNormalizer.canonicalComparisonKey(recPhone) == targetCanonical
        ) {
            return@filter true
        }
        if (targetDigits.isNotEmpty() &&
            PhoneNormalizer.searchableDigits(recPhone).contains(targetDigits)
        ) {
            return@filter true
        }
        recPhone.lowercase(Locale.getDefault()).contains(lowerTarget)
    }
}

private fun hasUnreadMissedOrRejected(state: DialerUiState): Boolean =
    state.missedCount > 0 || state.unreadRejectedCount > 0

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

private fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
