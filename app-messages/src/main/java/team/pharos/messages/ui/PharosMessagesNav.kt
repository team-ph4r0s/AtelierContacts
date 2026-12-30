package team.pharos.messages.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Telephony
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.net.toUri
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SupportLinks
import team.pharos.common.runCatchingCancellable
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosStateOverlayHost
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.interop.PharosDeepLink
import team.pharos.messages.BuildConfig
import team.pharos.messages.R
import team.pharos.messages.core.MmsAttachmentItem
import team.pharos.messages.core.SmsThreadSummary
import team.pharos.messages.data.SmsRepository
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val FLAVOR_OFFLINE = "offline"
private const val PHAROS_MESSAGES_REPO_NAME = "PharosMessages"
private const val PHAROS_MESSAGES_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosMessages/releases"
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosMessages/"
private const val BACKUP_MIME_TYPE = "application/octet-stream"
private const val DEFAULT_BACKUP_FILENAME = "pharos-messages-backup.phvault"
private val OPEN_BACKUP_MIME_TYPES = arrayOf("*/*")

private enum class BackupPassphraseMode {
    EXPORT,
    IMPORT
}

private data class PendingBackupRequest(
    val uri: Uri,
    val mode: BackupPassphraseMode
)

private enum class MessagesOverlay {
    NEW_MESSAGE,
    CONVERSATION_DETAIL,
    HELP_GUIDE,
    AUDIT_LOG
}

private data class ActiveThreadOverlayTarget(
    val key: String,
    val threadId: Long?,
    val address: String,
    val displayName: String?
)

private fun navLocalized(
    ru: String,
    en: String,
    locale: Locale = Locale.getDefault()
): String = if (locale.language.equals("ru", ignoreCase = true)) ru else en

@Composable
private fun rememberNavLocale(): Locale {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
}

private fun runtimePermissionsToRequest(): Array<String> = buildList {
    add(Manifest.permission.READ_SMS)
    add(Manifest.permission.SEND_SMS)
    add(Manifest.permission.RECEIVE_SMS)
    add(Manifest.permission.READ_CONTACTS)
    add(Manifest.permission.READ_PHONE_STATE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
}.toTypedArray()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosMessagesApp(
    viewModel: MessagesViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    pendingDeepLink: PharosDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val locale = rememberNavLocale()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_MESSAGES_REPO_NAME,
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

    var activeTab by rememberSaveable { mutableStateOf(MessagesTab.CONVERSATIONS) }
    var showNewMessage by rememberSaveable { mutableStateOf(false) }
    var newMessageInitialPhone by rememberSaveable { mutableStateOf("") }
    var newMessageInitialBody by rememberSaveable { mutableStateOf("") }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var pendingBackup by remember { mutableStateOf<PendingBackupRequest?>(null) }
    var lastGuestAttachmentItem by remember { mutableStateOf<MmsAttachmentItem?>(null) }

    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)
    val latestThreads by rememberUpdatedState(uiState.threads)

    val showSnackbar: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshEnvironmentAndThreads()
    }

    val defaultSmsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshEnvironmentAndThreads()
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE)
    ) { uri ->
        if (uri != null) {
            pendingBackup = PendingBackupRequest(uri = uri, mode = BackupPassphraseMode.EXPORT)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingBackup = PendingBackupRequest(uri = uri, mode = BackupPassphraseMode.IMPORT)
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshEnvironmentAndThreads()
                viewModel.refreshArcaStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(uiState.noticeMessage) {
        val message = uiState.noticeMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearNotice()
    }

    LaunchedEffect(uiState.errorMessage) {
        val message = uiState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearError()
    }

    LaunchedEffect(pendingDeepLink, uiState.isLoading, uiState.threads) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        when (link) {
            is PharosDeepLink.OpenSmsThread -> {
                if (uiState.isLoading && uiState.threads.isEmpty()) {
                    return@LaunchedEffect
                }
                showAuditLog = false
                showHelpGuide = false
                showAboutSheet = false
                pendingUpdateRelease = null
                activeTab = MessagesTab.CONVERSATIONS
                val target = link.phoneOrThreadId?.trim()
                if (!target.isNullOrEmpty()) {
                    val matchedThread = findMatchingThread(uiState.threads, target)
                    if (matchedThread != null) {
                        showNewMessage = false
                        viewModel.openThread(
                            threadId = matchedThread.threadId,
                            address = matchedThread.address,
                            displayName = matchedThread.displayName
                        )
                    } else {
                        viewModel.closeActiveThread()
                        newMessageInitialPhone = target
                        newMessageInitialBody = ""
                        showNewMessage = true
                    }
                }
            }

            is PharosDeepLink.ComposeSms -> {
                showAuditLog = false
                showHelpGuide = false
                showAboutSheet = false
                pendingUpdateRelease = null
                activeTab = MessagesTab.CONVERSATIONS
                viewModel.closeActiveThread()
                newMessageInitialPhone = link.phone.orEmpty()
                newMessageInitialBody = link.body.orEmpty()
                showNewMessage = true
            }

            else -> Unit
        }
        latestOnDeepLinkConsumed()
    }

    val appName = stringResource(R.string.app_name)
    val editionLabel = if (isOfflineFlavor) {
        navLocalized(ru = "Офлайн", en = "Offline", locale = locale)
    } else {
        navLocalized(ru = "Стандарт", en = "Standard", locale = locale)
    }
    val conversationsLabel = navLocalized(ru = "Чаты", en = "Conversations", locale = locale)
    val blockedLabel = navLocalized(ru = "Спам", en = "Blocked", locale = locale)
    val settingsLabel = navLocalized(ru = "Настройки", en = "Settings", locale = locale)
    val otpCopiedMessage = navLocalized(ru = "Код скопирован", en = "Code copied", locale = locale)
    val copiedMessage = navLocalized(ru = "Скопировано", en = "Copied", locale = locale)
    val linkCopiedMessage = navLocalized(ru = "Ссылка скопирована", en = "Link copied", locale = locale)
    val roleUnavailableMessage = navLocalized(
        ru = "Не удалось открыть выбор SMS-приложения",
        en = "Unable to open default SMS app prompt",
        locale = locale
    )

    val onRequestPermissions: () -> Unit = {
        runCatching {
            permissionsLauncher.launch(runtimePermissionsToRequest())
        }.onFailure {
            showSnackbar(
                navLocalized(
                    ru = "Не удалось запросить разрешения",
                    en = "Unable to request permissions",
                    locale = locale
                )
            )
        }
    }

    val onRequestDefaultSms: () -> Unit = {
        requestDefaultSmsRole(
            context = context,
            launcher = defaultSmsLauncher,
            onUnavailable = { showSnackbar(roleUnavailableMessage) }
        )
    }

    val onCopyOtp: (String) -> Unit = { code ->
        if (code.isNotBlank()) {
            copySensitiveToClipboard(
                context = context,
                label = navLocalized(ru = "Код подтверждения", en = "Verification code", locale = locale),
                text = code
            )
            haptics.tick()
            showSnackbar(otpCopiedMessage)
        }
    }

    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) {
            showSnackbar(linkCopiedMessage)
        }
    }

    val updateUpToDateMsg = navLocalized(
        ru = "Установлена актуальная версия",
        en = "You're up to date",
        locale = locale
    )
    val updateOfflineDisabledMsg = navLocalized(
        ru = "Проверка обновлений отключена в офлайн-версии",
        en = "Update checks are disabled in the offline edition",
        locale = locale
    )
    val updateCheckFailedMsg = navLocalized(
        ru = "Не удалось проверить обновления. Попробуйте позже.",
        en = "Could not check for updates. Please try again later.",
        locale = locale
    )
    val updateSkippedMsg = navLocalized(
        ru = "Проверка обновлений пропущена по расписанию",
        en = "Update check skipped by schedule",
        locale = locale
    )
    val updateInvalidUrlMsg = navLocalized(
        ru = "Недопустимая ссылка на релиз",
        en = "Invalid release link",
        locale = locale
    )
    val handleUpdateOutcome: (UpdateCheckOutcome, Boolean) -> Unit = { outcome, force ->
        updateLastCheckedMillis = updatePreferences.getLastCheckEpochMs()
        when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                val release = outcome.release
                val versionLabel = release.versionName.ifBlank { release.tagName }
                updateStatusMessage = navLocalized(
                    ru = "Доступно обновление: $versionLabel",
                    en = "Update available: $versionLabel",
                    locale = locale
                )
                val isDismissed = release.tagName == updatePreferences.getDismissedTag()
                if (force || !isDismissed) {
                    pendingUpdateRelease = release
                }
            }

            is UpdateCheckOutcome.UpToDate -> {
                updateStatusMessage = updateUpToDateMsg
                if (force) {
                    showSnackbar(updateUpToDateMsg)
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
                    showSnackbar(updateCheckFailedMsg)
                }
            }
        }
    }
    val latestHandleUpdateOutcome by rememberUpdatedState(handleUpdateOutcome)
    val latestUpdateCheckFailedMsg by rememberUpdatedState(updateCheckFailedMsg)

    LaunchedEffect(Unit) {
        if (!isOfflineFlavor) {
            isCheckingUpdate = true
            try {
                val outcome = withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        updateChecker.checkIfScheduled(updatePreferences)
                    }.getOrNull()
                }
                if (outcome != null) {
                    latestHandleUpdateOutcome(outcome, false)
                } else {
                    updateStatusMessage = latestUpdateCheckFailedMsg
                }
            } finally {
                isCheckingUpdate = false
            }
        }
    }

    val navItems = remember(
        conversationsLabel,
        blockedLabel,
        settingsLabel,
        uiState.quarantinedMessages.size
    ) {
        listOf(
            PharosNavItem(
                id = MessagesTab.CONVERSATIONS.name,
                label = conversationsLabel,
                icon = Icons.Rounded.ChatBubbleOutline,
                selectedIcon = Icons.Rounded.ChatBubble
            ),
            PharosNavItem(
                id = MessagesTab.BLOCKED.name,
                label = blockedLabel,
                icon = Icons.Outlined.Shield,
                selectedIcon = Icons.Rounded.Shield,
                badgeCount = uiState.quarantinedMessages.size
            ),
            PharosNavItem(
                id = MessagesTab.SETTINGS.name,
                label = settingsLabel,
                icon = Icons.Rounded.Settings,
                selectedIcon = Icons.Rounded.Settings
            )
        )
    }

    val hasActiveThread = uiState.activeThreadId != null || uiState.activeThreadAddress.isNotBlank()
    val activeThreadSummary = remember(uiState.threads, uiState.activeThreadId, uiState.activeThreadAddress) {
        findMatchingThreadByIdOrAddress(
            threads = uiState.threads,
            threadId = uiState.activeThreadId,
            address = uiState.activeThreadAddress
        )
    }
    val activeThreadTarget = remember(
        hasActiveThread,
        uiState.activeThreadId,
        uiState.activeThreadAddress,
        uiState.activeThreadDisplayName,
        activeThreadSummary
    ) {
        if (!hasActiveThread) {
            null
        } else {
            val address = activeThreadSummary?.address?.takeIf { it.isNotBlank() }
                ?: uiState.activeThreadAddress
            val canonicalKey = canonicalSingleAddressKey(address)
            val key = when {
                canonicalKey.isNotEmpty() -> "addr:$canonicalKey"
                address.isNotBlank() -> "addr:${address.lowercase(Locale.ROOT)}"
                else -> "id:${activeThreadSummary?.threadId ?: uiState.activeThreadId}"
            }
            ActiveThreadOverlayTarget(
                key = key,
                threadId = activeThreadSummary?.threadId ?: uiState.activeThreadId,
                address = address,
                displayName = uiState.activeThreadDisplayName ?: activeThreadSummary?.displayName
            )
        }
    }
    val topOverlay = when {
        showAuditLog -> MessagesOverlay.AUDIT_LOG
        showHelpGuide -> MessagesOverlay.HELP_GUIDE
        hasActiveThread -> MessagesOverlay.CONVERSATION_DETAIL
        showNewMessage -> MessagesOverlay.NEW_MESSAGE
        else -> null
    }
    val hasOverlay = topOverlay != null

    val closeNewMessage: () -> Unit = {
        showNewMessage = false
        newMessageInitialPhone = ""
        newMessageInitialBody = ""
    }

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
        Box(modifier = Modifier.fillMaxSize()) {
            PharosScaffold(
                topBar = {
                    if (activeTab == MessagesTab.SETTINGS) {
                        PharosTopBar(
                            title = settingsLabel,
                            showBottomHairline = true
                        )
                    }
                },
                snackbarHost = {
                    if (!hasOverlay) {
                        SnackbarHost(hostState = snackbarHostState)
                    }
                },
                navItems = navItems,
                selectedNavId = activeTab.name,
                onNavSelect = { id ->
                    val nextTab = MessagesTab.entries.firstOrNull { it.name == id }
                        ?: return@PharosScaffold
                    if (nextTab != activeTab) {
                        haptics.tick()
                        activeTab = nextTab
                    }
                }
            ) { innerPadding ->
                PharosTabContainer(
                    selectedTab = activeTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { tab ->
                    when (tab) {
                        MessagesTab.CONVERSATIONS -> {
                            ConversationsScreen(
                                uiState = uiState,
                                onCategorySelect = viewModel::selectCategory,
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onThreadClick = { thread ->
                                    haptics.tick()
                                    viewModel.openThread(
                                        threadId = thread.threadId,
                                        address = thread.address,
                                        displayName = thread.displayName
                                    )
                                },
                                onThreadLongClick = { thread ->
                                    haptics.tick()
                                    viewModel.toggleThreadSelection(thread.threadId)
                                },
                                onNewMessageClick = {
                                    haptics.tick()
                                    newMessageInitialPhone = ""
                                    newMessageInitialBody = ""
                                    showNewMessage = true
                                },
                                onRequestPermissions = onRequestPermissions,
                                onRequestDefaultSms = onRequestDefaultSms,
                                onToggleSelection = viewModel::toggleThreadSelection,
                                onClearSelection = viewModel::clearSelection,
                                onPinSelected = viewModel::pinSelectedThreads,
                                onArchiveSelected = viewModel::archiveSelectedThreads,
                                onMuteSelected = viewModel::muteSelectedThreads,
                                onMarkSelectedRead = viewModel::markSelectedRead,
                                onDeleteSelected = viewModel::deleteSelectedThreads,
                                onCopyOtp = onCopyOtp,
                                onHelpClick = {
                                    haptics.tick()
                                    showHelpGuide = true
                                },
                                onInstallArca = viewModel::openInstallArcaInSuite,
                                onOpenBlocked = { activeTab = MessagesTab.BLOCKED }
                            )
                        }

                        MessagesTab.BLOCKED -> {
                            BlockedMessagesScreen(
                                uiState = uiState,
                                onSaveRule = { id, uid, pattern, matchType, action, label ->
                                    viewModel.saveSpamRule(
                                        id = id,
                                        uid = uid,
                                        pattern = pattern,
                                        matchType = matchType,
                                        action = action,
                                        label = label
                                    )
                                },
                                onDeleteRule = viewModel::deleteSpamRule,
                                onRestoreQuarantined = viewModel::restoreQuarantinedMessage,
                                onDeleteQuarantined = viewModel::deleteQuarantinedMessage,
                                onClearQuarantined = viewModel::clearQuarantinedMessages,
                                onRequestDefaultSms = onRequestDefaultSms
                            )
                        }

                        MessagesTab.SETTINGS -> {
                            MessagesSettingsScreen(
                                editionLabel = editionLabel,
                                versionName = BuildConfig.VERSION_NAME,
                                isDefaultSmsApp = uiState.isDefaultSmsApp,
                                hasAllCorePermissions = uiState.hasReadSmsPermission &&
                                    uiState.hasSendSmsPermission,
                                flagSecureEnabled = uiState.flagSecureEnabled,
                                quarantinedCount = uiState.quarantinedMessages.size,
                                auditEntriesCount = uiState.auditEntries.size,
                                themeMode = themeMode,
                                onThemeModeChange = onThemeModeChange,
                                dynamicColor = dynamicColor,
                                onDynamicColorChange = onDynamicColorChange,
                                hapticsEnabled = hapticsEnabled,
                                onHapticsEnabledChange = onHapticsEnabledChange,
                                onRequestDefaultSms = onRequestDefaultSms,
                                onRequestPermissions = onRequestPermissions,
                                onFlagSecureChange = viewModel::setFlagSecureEnabled,
                                onOpenBlocked = { activeTab = MessagesTab.BLOCKED },
                                onExportBackup = {
                                    exportBackupLauncher.launch(DEFAULT_BACKUP_FILENAME)
                                },
                                onImportBackup = {
                                    importBackupLauncher.launch(OPEN_BACKUP_MIME_TYPES)
                                },
                                onOpenAuditLog = { showAuditLog = true },
                                onClearAuditLog = viewModel::clearAuditLog,
                                onOpenHelpGuide = { showHelpGuide = true },
                                onOpenSupport = {
                                    openLinkWithFallback(SupportLinks.DONATION_URL)
                                },
                                onOpenAbout = { showAboutSheet = true },
                                isOfflineFlavor = isOfflineFlavor,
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
                                                    runCatchingCancellable {
                                                        val result = updateChecker.checkForUpdate()
                                                        if (result !is UpdateCheckOutcome.DisabledInOfflineEdition) {
                                                            updatePreferences.setLastCheckEpochMs(System.currentTimeMillis())
                                                        }
                                                        result
                                                    }.getOrNull()
                                                }
                                                if (outcome != null) {
                                                    latestHandleUpdateOutcome(outcome, true)
                                                } else {
                                                    updateStatusMessage = updateCheckFailedMsg
                                                    showSnackbar(updateCheckFailedMsg)
                                                }
                                            } finally {
                                                isCheckingUpdate = false
                                            }
                                        }
                                    }
                                },
                                onOpenReleasesPage = {
                                    openLinkWithFallback(PHAROS_MESSAGES_RELEASES_URL)
                                },
                                openAttachmentsOnlyInArca = uiState.openAttachmentsOnlyInArca,
                                arcaStatus = uiState.arcaStatus,
                                onOpenAttachmentsOnlyInArcaChange = viewModel::setOpenAttachmentsOnlyInArca,
                                onInstallArca = viewModel::openInstallArcaInSuite
                            )
                        }
                    }
                }
            }

            PharosOverlayHost(
                visible = showNewMessage,
                modifier = Modifier.fillMaxSize()
            ) {
                BackHandler(enabled = topOverlay == MessagesOverlay.NEW_MESSAGE) {
                    closeNewMessage()
                }
                NewMessageScreen(
                    uiState = uiState,
                    initialPhone = newMessageInitialPhone,
                    initialBody = newMessageInitialBody,
                    onBack = closeNewMessage,
                    onQueryContacts = viewModel::loadContactSuggestions,
                    onSaveDraft = viewModel::saveDraft,
                    onLoadDraft = viewModel::loadDraft,
                    onSelectSim = viewModel::selectSim,
                    onSend = { address, body ->
                        viewModel.sendNewMessage(
                            recipient = address,
                            body = body,
                            onSuccess = { threadId, cleanAddress ->
                                closeNewMessage()
                                val matchedThread = findMatchingThreadByIdOrAddress(
                                    threads = latestThreads,
                                    threadId = threadId,
                                    address = cleanAddress
                                )
                                if (matchedThread != null) {
                                    viewModel.openThread(
                                        threadId = matchedThread.threadId,
                                        address = matchedThread.address,
                                        displayName = matchedThread.displayName
                                    )
                                } else if (threadId != null) {
                                    viewModel.openThread(
                                        threadId = threadId,
                                        address = cleanAddress
                                    )
                                }
                            }
                        )
                    }
                )
            }

            PharosStateOverlayHost(
                targetState = activeThreadTarget,
                modifier = Modifier.fillMaxSize(),
                contentKey = { it?.key }
            ) { target ->
                val detailSnapshot = remember(target.key) { arrayOf(uiState) }
                val isMatchingLiveState =
                    (uiState.activeThreadId != null || uiState.activeThreadAddress.isNotBlank()) &&
                        isSameActiveThreadTarget(
                            target = target,
                            activeThreadId = uiState.activeThreadId,
                            activeThreadAddress = uiState.activeThreadAddress,
                            activeThreadSummary = activeThreadSummary
                        )
                val detailUiState = if (isMatchingLiveState) {
                    detailSnapshot[0] = uiState
                    uiState
                } else {
                    detailSnapshot[0]
                }
                BackHandler(enabled = topOverlay == MessagesOverlay.CONVERSATION_DETAIL) {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    viewModel.closeActiveThread()
                }
                ConversationDetailScreen(
                    uiState = detailUiState,
                    onBack = {
                        if (isMatchingLiveState) {
                            viewModel.closeActiveThread()
                        }
                    },
                    onComposerChange = { text ->
                        if (isMatchingLiveState) {
                            viewModel.updateComposerText(text)
                        }
                    },
                    onSend = {
                        if (isMatchingLiveState) {
                            viewModel.sendActiveMessage()
                        }
                    },
                    onRetryMessage = { message ->
                        if (isMatchingLiveState) {
                            viewModel.retryMessage(message)
                        }
                    },
                    onSelectSim = { subId ->
                        if (isMatchingLiveState) {
                            viewModel.selectSim(subId)
                        }
                    },
                    onTogglePin = {
                        if (isMatchingLiveState && detailUiState.activeThreadAddress.isNotBlank()) {
                            viewModel.setThreadPinned(
                                address = detailUiState.activeThreadAddress,
                                pinned = !(activeThreadSummary?.isPinned ?: false)
                            )
                        }
                    },
                    onToggleMute = {
                        if (isMatchingLiveState && detailUiState.activeThreadAddress.isNotBlank()) {
                            viewModel.setThreadMuted(
                                address = detailUiState.activeThreadAddress,
                                muted = !(activeThreadSummary?.isMuted ?: false)
                            )
                        }
                    },
                    onToggleArchive = {
                        if (isMatchingLiveState && detailUiState.activeThreadAddress.isNotBlank()) {
                            viewModel.setThreadArchived(
                                address = detailUiState.activeThreadAddress,
                                archived = !(activeThreadSummary?.isArchived ?: false)
                            )
                        }
                    },
                    onBlockSender = {
                        if (isMatchingLiveState && detailUiState.activeThreadAddress.isNotBlank()) {
                            viewModel.blockSender(
                                address = detailUiState.activeThreadAddress,
                                label = detailUiState.activeThreadDisplayName.orEmpty()
                            )
                        }
                    },
                    onDeleteThread = {
                        if (isMatchingLiveState) {
                            detailUiState.activeThreadId?.let(viewModel::deleteThread)
                        }
                    },
                    onCopyOtp = onCopyOtp,
                    onShowMessage = showSnackbar,
                    onOpenAttachment = { attachment ->
                        if (isMatchingLiveState) {
                            lastGuestAttachmentItem = attachment
                            viewModel.openMmsAttachment(attachment)
                        }
                    }
                )
            }

            PharosOverlayHost(
                visible = showHelpGuide,
                modifier = Modifier.fillMaxSize()
            ) {
                BackHandler(enabled = topOverlay == MessagesOverlay.HELP_GUIDE) {
                    showHelpGuide = false
                }
                MessagesHelpGuideScreen(
                    onBack = { showHelpGuide = false }
                )
            }

            PharosOverlayHost(
                visible = showAuditLog,
                modifier = Modifier.fillMaxSize()
            ) {
                BackHandler(enabled = topOverlay == MessagesOverlay.AUDIT_LOG) {
                    showAuditLog = false
                }
                NetworkAuditLogScreen(
                    entries = uiState.auditEntries,
                    onBack = { showAuditLog = false },
                    onClearLog = viewModel::clearAuditLog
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

        val activeBackupRequest = pendingBackup
        if (activeBackupRequest != null) {
            BackupPassphraseDialog(
                mode = activeBackupRequest.mode,
                onDismiss = { pendingBackup = null },
                onConfirm = { passphraseChars ->
                    val request = activeBackupRequest
                    pendingBackup = null
                    when (request.mode) {
                        BackupPassphraseMode.EXPORT -> viewModel.exportEncryptedBackup(request.uri, passphraseChars)
                        BackupPassphraseMode.IMPORT -> viewModel.importEncryptedBackup(request.uri, passphraseChars)
                    }
                }
            )
        }

        val activeGuestReport = uiState.guestInspectionReport
        if (activeGuestReport != null) {
            val activeAttachment = lastGuestAttachmentItem
            GuestAttachmentViewerDialog(
                report = activeGuestReport,
                attachment = activeAttachment,
                arcaStatus = uiState.arcaStatus,
                onOpenInArca = activeAttachment?.let { item ->
                    {
                        viewModel.dismissGuestReport()
                        viewModel.openMmsAttachmentInArca(item)
                    }
                },
                onInstallArca = viewModel::openInstallArcaInSuite,
                onDismiss = viewModel::dismissGuestReport,
                onNotify = showSnackbar
            )
        }

        if (uiState.showArcaRequiredSheet) {
            ArcaRequiredDialog(
                untrustedSignature = uiState.arcaUntrustedSignature,
                onInstallArca = viewModel::openInstallArcaInSuite,
                onDismiss = viewModel::dismissArcaRequiredSheet,
                onOpenSettings = {
                    viewModel.dismissArcaRequiredSheet()
                    viewModel.closeActiveThread()
                    showNewMessage = false
                    showHelpGuide = false
                    showAuditLog = false
                    activeTab = MessagesTab.SETTINGS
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
                        showSnackbar(copiedMessage)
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
                        showSnackbar(updateInvalidUrlMsg)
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

private fun validateGitHubReleaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val uri = trimmed.toUri()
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

internal fun findMatchingThread(
    threads: List<SmsThreadSummary>,
    target: String
): SmsThreadSummary? {
    val trimmed = target.trim()
    if (trimmed.isEmpty()) return null
    val targetThreadId = trimmed
        .takeIf { it.all(Char::isDigit) }
        ?.toLongOrNull()
        ?.takeIf { it > 0L }
    return findMatchingThreadByIdOrAddress(
        threads = threads,
        threadId = targetThreadId,
        address = trimmed
    )
}

internal fun findMatchingThreadByIdOrAddress(
    threads: List<SmsThreadSummary>,
    threadId: Long?,
    address: String
): SmsThreadSummary? {
    if (threadId != null && threadId > 0L) {
        threads.firstOrNull { thread ->
            thread.threadId == threadId || threadId in thread.allThreadIds
        }?.let { return it }
    }
    val trimmedAddress = address.trim()
    if (trimmedAddress.isEmpty()) return null
    threads.firstOrNull { thread ->
        thread.address.equals(trimmedAddress, ignoreCase = true)
    }?.let { return it }
    val canonicalTarget = canonicalSingleAddressKey(trimmedAddress)
    if (canonicalTarget.isEmpty()) return null
    return threads.firstOrNull { thread ->
        val canonicalThread = canonicalSingleAddressKey(thread.address)
        canonicalThread.isNotEmpty() && canonicalThread == canonicalTarget
    }
}

private fun canonicalSingleAddressKey(address: String): String {
    val trimmed = address.trim()
    if (trimmed.isEmpty() || trimmed.contains(',') || trimmed.contains(';')) return ""
    return SmsRepository.canonicalAddressKey(trimmed)
}

private fun isSameActiveThreadTarget(
    target: ActiveThreadOverlayTarget,
    activeThreadId: Long?,
    activeThreadAddress: String,
    activeThreadSummary: SmsThreadSummary?
): Boolean {
    if (target.address.isNotBlank() && activeThreadAddress.isNotBlank()) {
        if (activeThreadAddress.equals(target.address, ignoreCase = true)) return true
        val targetKey = canonicalSingleAddressKey(target.address)
        val activeKey = canonicalSingleAddressKey(activeThreadAddress)
        if (targetKey.isNotEmpty() && targetKey == activeKey) return true
    }
    val targetId = target.threadId
    if (targetId != null && targetId > 0L && activeThreadId != null && activeThreadId > 0L) {
        if (activeThreadId == targetId) return true
        if (activeThreadSummary != null &&
            targetId in activeThreadSummary.allThreadIds &&
            activeThreadId in activeThreadSummary.allThreadIds
        ) {
            return true
        }
    }
    return false
}

private fun requestDefaultSmsRole(
    context: Context,
    launcher: ManagedActivityResultLauncher<Intent, ActivityResult>,
    onUnavailable: () -> Unit
) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                if (!roleManager.isRoleHeld(RoleManager.ROLE_SMS)) {
                    launcher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS))
                }
                return
            }
        }
        val legacyIntent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).apply {
            putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        }
        launcher.launch(legacyIntent)
    }.onFailure {
        onUnavailable()
    }
}

private fun copySensitiveToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}

@Composable
private fun BackupPassphraseDialog(
    mode: BackupPassphraseMode,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val locale = rememberNavLocale()
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var revealPassphrase by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val isExport = mode == BackupPassphraseMode.EXPORT
    val title = if (isExport) {
        navLocalized(ru = "Экспорт резервной копии", en = "Export encrypted backup", locale = locale)
    } else {
        navLocalized(ru = "Импорт резервной копии", en = "Import encrypted backup", locale = locale)
    }
    val confirmLabel = if (isExport) {
        navLocalized(ru = "Экспортировать", en = "Export", locale = locale)
    } else {
        navLocalized(ru = "Импортировать", en = "Import", locale = locale)
    }

    val clearAndDismiss: () -> Unit = {
        passphrase = ""
        confirmPassphrase = ""
        validationError = null
        onDismiss()
    }

    DisposableEffect(Unit) {
        onDispose {
            passphrase = ""
            confirmPassphrase = ""
        }
    }

    AlertDialog(
        onDismissRequest = clearAndDismiss,
        title = { Text(text = title) },
        text = {
            PharosPrivacyShield(enabled = true)
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = if (isExport) {
                        navLocalized(
                            ru = "Задайте пароль для шифрования файла .phvault.",
                            en = "Choose a passphrase to encrypt the .phvault archive.",
                            locale = locale
                        )
                    } else {
                        navLocalized(
                            ru = "Введите пароль для расшифровки файла .phvault.",
                            en = "Enter the passphrase to decrypt the .phvault archive.",
                            locale = locale
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        validationError = null
                    },
                    label = { Text(navLocalized(ru = "Пароль", en = "Passphrase", locale = locale)) },
                    singleLine = true,
                    visualTransformation = if (revealPassphrase) {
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
                            onClick = { revealPassphrase = !revealPassphrase },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (revealPassphrase) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = navLocalized(
                                    ru = if (revealPassphrase) "Скрыть пароль" else "Показать пароль",
                                    en = if (revealPassphrase) "Hide passphrase" else "Show passphrase",
                                    locale = locale
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (isExport) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = {
                            confirmPassphrase = it
                            validationError = null
                        },
                        label = {
                            Text(navLocalized(ru = "Подтвердите пароль", en = "Confirm passphrase", locale = locale))
                        },
                        singleLine = true,
                        visualTransformation = if (revealPassphrase) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (validationError != null) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = passphrase
                    when {
                        trimmed.isEmpty() -> {
                            validationError = navLocalized(
                                ru = "Пароль не может быть пустым",
                                en = "Passphrase cannot be empty",
                                locale = locale
                            )
                        }
                        isExport && trimmed != confirmPassphrase -> {
                            validationError = navLocalized(
                                ru = "Пароли не совпадают",
                                en = "Passphrases do not match",
                                locale = locale
                            )
                        }
                        else -> {
                            val chars = trimmed.toCharArray()
                            passphrase = ""
                            confirmPassphrase = ""
                            validationError = null
                            onConfirm(chars)
                        }
                    }
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = confirmLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = clearAndDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = navLocalized(ru = "Отмена", en = "Cancel", locale = locale),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}
