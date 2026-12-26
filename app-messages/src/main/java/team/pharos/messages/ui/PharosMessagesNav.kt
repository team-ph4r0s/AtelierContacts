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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosSpacing
import team.pharos.interop.PharosDeepLink
import team.pharos.messages.BuildConfig
import team.pharos.messages.R

private const val FLAVOR_OFFLINE = "offline"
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

private fun navLocalized(ru: String, en: String): String =
    if (Locale.getDefault().language.equals("ru", ignoreCase = true)) ru else en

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
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    var activeTab by rememberSaveable { mutableStateOf(MessagesTab.CONVERSATIONS) }
    var showNewMessage by rememberSaveable { mutableStateOf(false) }
    var newMessageInitialPhone by rememberSaveable { mutableStateOf("") }
    var newMessageInitialBody by rememberSaveable { mutableStateOf("") }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var pendingBackup by remember { mutableStateOf<PendingBackupRequest?>(null) }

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

    LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        when (link) {
            is PharosDeepLink.OpenSmsThread -> {
                showHelpGuide = false
                showAboutSheet = false
                activeTab = MessagesTab.CONVERSATIONS
                val target = link.phoneOrThreadId?.trim()
                if (!target.isNullOrEmpty()) {
                    val matchedThread = findMatchingThread(latestThreads, target)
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
                showHelpGuide = false
                showAboutSheet = false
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
        navLocalized(ru = "Офлайн", en = "Offline")
    } else {
        navLocalized(ru = "Стандарт", en = "Standard")
    }
    val conversationsLabel = navLocalized(ru = "Чаты", en = "Conversations")
    val blockedLabel = navLocalized(ru = "Спам", en = "Blocked")
    val settingsLabel = navLocalized(ru = "Настройки", en = "Settings")
    val otpCopiedMessage = navLocalized(ru = "Код скопирован", en = "Code copied")
    val copiedMessage = navLocalized(ru = "Скопировано", en = "Copied")
    val linkCopiedMessage = navLocalized(ru = "Ссылка скопирована", en = "Link copied")
    val roleUnavailableMessage = navLocalized(
        ru = "Не удалось открыть выбор SMS-приложения",
        en = "Unable to open default SMS app prompt"
    )

    val onRequestPermissions: () -> Unit = {
        runCatching {
            permissionsLauncher.launch(runtimePermissionsToRequest())
        }.onFailure {
            showSnackbar(
                navLocalized(
                    ru = "Не удалось запросить разрешения",
                    en = "Unable to request permissions"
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
                label = navLocalized(ru = "Код подтверждения", en = "Verification code"),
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
                icon = Icons.Rounded.Block,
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
        val activeId = uiState.activeThreadId
        val activeAddress = uiState.activeThreadAddress
        uiState.threads.firstOrNull { thread ->
            (activeId != null && thread.threadId == activeId) ||
                (activeAddress.isNotBlank() && thread.address.equals(activeAddress, ignoreCase = true))
        }
    }

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
        when {
            showHelpGuide -> {
                BackHandler { showHelpGuide = false }
                Box(modifier = Modifier.fillMaxSize()) {
                    MessagesHelpPlaceholderScreen(
                        onBack = { showHelpGuide = false }
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                }
            }

            hasActiveThread -> {
                BackHandler { viewModel.closeActiveThread() }
                Box(modifier = Modifier.fillMaxSize()) {
                    ConversationDetailScreen(
                        uiState = uiState,
                        onBack = viewModel::closeActiveThread,
                        onComposerChange = viewModel::updateComposerText,
                        onSend = viewModel::sendActiveMessage,
                        onRetryMessage = viewModel::retryMessage,
                        onSelectSim = viewModel::selectSim,
                        onTogglePin = {
                            if (uiState.activeThreadAddress.isNotBlank()) {
                                viewModel.setThreadPinned(
                                    address = uiState.activeThreadAddress,
                                    pinned = !(activeThreadSummary?.isPinned ?: false)
                                )
                            }
                        },
                        onToggleMute = {
                            if (uiState.activeThreadAddress.isNotBlank()) {
                                viewModel.setThreadMuted(
                                    address = uiState.activeThreadAddress,
                                    muted = !(activeThreadSummary?.isMuted ?: false)
                                )
                            }
                        },
                        onToggleArchive = {
                            if (uiState.activeThreadAddress.isNotBlank()) {
                                viewModel.setThreadArchived(
                                    address = uiState.activeThreadAddress,
                                    archived = !(activeThreadSummary?.isArchived ?: false)
                                )
                            }
                        },
                        onBlockSender = {
                            if (uiState.activeThreadAddress.isNotBlank()) {
                                viewModel.blockSender(
                                    address = uiState.activeThreadAddress,
                                    label = uiState.activeThreadDisplayName.orEmpty()
                                )
                            }
                        },
                        onDeleteThread = {
                            uiState.activeThreadId?.let(viewModel::deleteThread)
                        },
                        onCopyOtp = onCopyOtp
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                }
            }

            showNewMessage -> {
                BackHandler {
                    showNewMessage = false
                    newMessageInitialPhone = ""
                    newMessageInitialBody = ""
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    NewMessageScreen(
                        uiState = uiState,
                        initialPhone = newMessageInitialPhone,
                        initialBody = newMessageInitialBody,
                        onBack = {
                            showNewMessage = false
                            newMessageInitialPhone = ""
                            newMessageInitialBody = ""
                        },
                        onQueryContacts = viewModel::loadContactSuggestions,
                        onSaveDraft = viewModel::saveDraft,
                        onLoadDraft = viewModel::loadDraft,
                        onSelectSim = viewModel::selectSim,
                        onSend = { address, body ->
                            viewModel.sendNewMessage(
                                recipient = address,
                                body = body,
                                onSuccess = { threadId, cleanAddress ->
                                    showNewMessage = false
                                    newMessageInitialPhone = ""
                                    newMessageInitialBody = ""
                                    if (threadId != null) {
                                        viewModel.openThread(
                                            threadId = threadId,
                                            address = cleanAddress
                                        )
                                    }
                                }
                            )
                        }
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                }
            }

            else -> {
                val topBarTitle = when (activeTab) {
                    MessagesTab.CONVERSATIONS -> conversationsLabel
                    MessagesTab.BLOCKED -> blockedLabel
                    MessagesTab.SETTINGS -> settingsLabel
                }

                PharosScaffold(
                    topBar = {
                        if (activeTab == MessagesTab.SETTINGS) {
                            PharosTopBar(
                                title = topBarTitle,
                                showBottomHairline = true
                            )
                        }
                    },
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (activeTab) {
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
                                    }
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
                                MessagesSettingsPlaceholderContent(
                                    editionLabel = editionLabel,
                                    isDefaultSmsApp = uiState.isDefaultSmsApp,
                                    hasAllCorePermissions = uiState.hasReadSmsPermission &&
                                        uiState.hasSendSmsPermission,
                                    flagSecureEnabled = uiState.flagSecureEnabled,
                                    quarantinedCount = uiState.quarantinedMessages.size,
                                    themeMode = themeMode,
                                    onThemeModeChange = onThemeModeChange,
                                    dynamicColor = dynamicColor,
                                    onDynamicColorChange = onDynamicColorChange,
                                    hapticsEnabled = hapticsEnabled,
                                    onHapticsEnabledChange = onHapticsEnabledChange,
                                    onRequestDefaultSms = onRequestDefaultSms,
                                    onRequestPermissions = onRequestPermissions,
                                    onFlagSecureChange = { enabled ->
                                        haptics.tick()
                                        viewModel.setFlagSecureEnabled(enabled)
                                    },
                                    onOpenBlocked = {
                                        haptics.tick()
                                        activeTab = MessagesTab.BLOCKED
                                    },
                                    onExportBackup = {
                                        haptics.tick()
                                        exportBackupLauncher.launch(DEFAULT_BACKUP_FILENAME)
                                    },
                                    onImportBackup = {
                                        haptics.tick()
                                        importBackupLauncher.launch(OPEN_BACKUP_MIME_TYPES)
                                    },
                                    onOpenHelpGuide = {
                                        haptics.tick()
                                        showHelpGuide = true
                                    },
                                    onOpenSupport = {
                                        openLinkWithFallback(SupportLinks.DONATION_URL)
                                    },
                                    onOpenAbout = {
                                        haptics.tick()
                                        showAboutSheet = true
                                    }
                                )
                            }
                        }
                    }
                }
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
    }
}

private fun findMatchingThread(
    threads: List<team.pharos.messages.core.SmsThreadSummary>,
    target: String
): team.pharos.messages.core.SmsThreadSummary? {
    val targetThreadId = target.toLongOrNull()
    if (targetThreadId != null) {
        threads.firstOrNull { it.threadId == targetThreadId }?.let { return it }
    }
    val normalizedTarget = PhoneNormalizer.canonicalComparisonKey(target)
    return threads.firstOrNull { thread ->
        thread.address.equals(target, ignoreCase = true) ||
            (normalizedTarget != null &&
                PhoneNormalizer.canonicalComparisonKey(thread.address) == normalizedTarget)
    }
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
private fun MessagesSettingsPlaceholderContent(
    editionLabel: String,
    isDefaultSmsApp: Boolean,
    hasAllCorePermissions: Boolean,
    flagSecureEnabled: Boolean,
    quarantinedCount: Int,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onRequestDefaultSms: () -> Unit,
    onRequestPermissions: () -> Unit,
    onFlagSecureChange: (Boolean) -> Unit,
    onOpenBlocked: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onOpenHelpGuide: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenAbout: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = PharosSpacing.screenHorizontal,
            vertical = PharosSpacing.md
        ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        item {
            PharosGroupedSection(
                title = navLocalized(ru = "Роль и разрешения", en = "Role and permissions")
            ) {
                PharosListRow(
                    title = navLocalized(ru = "SMS-приложение по умолчанию", en = "Default SMS app"),
                    subtitle = if (isDefaultSmsApp) {
                        navLocalized(ru = "Pharos Messages назначен основным", en = "Pharos Messages is active")
                    } else {
                        navLocalized(ru = "Нажмите, чтобы назначить основным", en = "Tap to set as default")
                    },
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Sms,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = if (isDefaultSmsApp) null else onRequestDefaultSms
                )
                if (!hasAllCorePermissions) {
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    PharosListRow(
                        title = navLocalized(ru = "Разрешения SMS и контактов", en = "SMS and contacts permissions"),
                        subtitle = navLocalized(
                            ru = "Необходимы для чтения и отправки сообщений",
                            en = "Required to read and send messages"
                        ),
                        onClick = onRequestPermissions
                    )
                }
            }
        }

        item {
            PharosGroupedSection(
                title = navLocalized(ru = "Приватность и фильтрация", en = "Privacy and filtering")
            ) {
                PharosListRow(
                    title = navLocalized(ru = "Защита экрана (FLAG_SECURE)", en = "Screen privacy (FLAG_SECURE)"),
                    subtitle = navLocalized(
                        ru = "Запрещает снимки экрана и превью в меню задач",
                        en = "Blocks screenshots and recents previews"
                    ),
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailing = {
                        Switch(
                            checked = flagSecureEnabled,
                            onCheckedChange = onFlagSecureChange
                        )
                    },
                    onClick = { onFlagSecureChange(!flagSecureEnabled) }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "Заблокированные и спам", en = "Blocked and spam"),
                    subtitle = navLocalized(
                        ru = "Правила фильтрации и карантин",
                        en = "Filter rules and quarantine"
                    ),
                    meta = if (quarantinedCount > 0) quarantinedCount.toString() else null,
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = onOpenBlocked
                )
            }
        }

        item {
            PharosGroupedSection(
                title = navLocalized(ru = "Оформление", en = "Appearance")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = navLocalized(ru = "Тема", en = "Theme"),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        PharosThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = {
                                    Text(
                                        text = when (mode) {
                                            PharosThemeMode.SYSTEM -> navLocalized("Авто", "System")
                                            PharosThemeMode.LIGHT -> navLocalized("Светлая", "Light")
                                            PharosThemeMode.DARK -> navLocalized("Тёмная", "Dark")
                                            PharosThemeMode.AMOLED -> "AMOLED"
                                        },
                                        maxLines = 1
                                    )
                                }
                            )
                        }
                    }
                }
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "Динамические цвета", en = "Dynamic color"),
                    subtitle = navLocalized(
                        ru = "Использовать палитру обоев системы",
                        en = "Use system wallpaper palette"
                    ),
                    trailing = {
                        Switch(
                            checked = dynamicColor,
                            onCheckedChange = onDynamicColorChange
                        )
                    },
                    onClick = { onDynamicColorChange(!dynamicColor) }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "Тактильный отклик", en = "Haptics"),
                    subtitle = navLocalized(
                        ru = "Короткая вибрация при действиях",
                        en = "Subtle vibration feedback on actions"
                    ),
                    trailing = {
                        Switch(
                            checked = hapticsEnabled,
                            onCheckedChange = onHapticsEnabledChange
                        )
                    },
                    onClick = { onHapticsEnabledChange(!hapticsEnabled) }
                )
            }
        }

        item {
            PharosGroupedSection(
                title = navLocalized(ru = "Резервная копия", en = "Encrypted backup")
            ) {
                PharosListRow(
                    title = navLocalized(ru = "Экспорт резервной копии (.phvault)", en = "Export backup (.phvault)"),
                    subtitle = navLocalized(
                        ru = "Сохранить сообщения и правила с шифрованием",
                        en = "Save encrypted messages and filter rules"
                    ),
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Backup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = onExportBackup
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "Импорт резервной копии (.phvault)", en = "Import backup (.phvault)"),
                    subtitle = navLocalized(
                        ru = "Восстановить из зашифрованного файла",
                        en = "Restore from an encrypted archive"
                    ),
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Restore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = onImportBackup
                )
            }
        }

        item {
            PharosGroupedSection(
                title = navLocalized(ru = "Справка и о приложении", en = "Help and about")
            ) {
                PharosListRow(
                    title = navLocalized(ru = "Руководство", en = "Help guide"),
                    leading = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = onOpenHelpGuide
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "Поддержать разработку", en = "Support development"),
                    subtitle = SupportLinks.DONATION_URL,
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = onOpenSupport
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "О Pharos Messages", en = "About Pharos Messages"),
                    meta = "${BuildConfig.VERSION_NAME} · $editionLabel",
                    leading = {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = onOpenAbout
                )
            }
        }
    }
}

@Composable
private fun MessagesHelpPlaceholderScreen(
    onBack: () -> Unit
) {
    PharosScaffold(
        topBar = {
            PharosTopBar(
                title = navLocalized(ru = "Справка", en = "Help"),
                onBack = onBack,
                showBottomHairline = true
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            PharosGroupedSection(
                title = navLocalized(ru = "Основные возможности", en = "Key features")
            ) {
                PharosListRow(
                    title = navLocalized(ru = "Одноразовые коды", en = "One-time codes"),
                    subtitle = navLocalized(
                        ru = "Коды подтверждения автоматически выделяются для быстрого копирования.",
                        en = "Verification codes are extracted for quick one-tap copying."
                    ),
                    singleLineTitle = false
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "Локальная фильтрация спама", en = "Local spam filtering"),
                    subtitle = navLocalized(
                        ru = "Правила по точному номеру, префиксу и ключевым словам работают на устройстве.",
                        en = "Exact sender, prefix, and keyword rules run entirely on device."
                    ),
                    singleLineTitle = false
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = navLocalized(ru = "Шифрованные копии .phvault", en = "Encrypted .phvault backups"),
                    subtitle = navLocalized(
                        ru = "Экспортируйте и восстанавливайте историю сообщений и правила с вашим паролем.",
                        en = "Export and restore message history and rules protected by your passphrase."
                    ),
                    singleLineTitle = false
                )
            }
        }
    }
}

@Composable
private fun BackupPassphraseDialog(
    mode: BackupPassphraseMode,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var revealPassphrase by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val isExport = mode == BackupPassphraseMode.EXPORT
    val title = if (isExport) {
        navLocalized(ru = "Экспорт резервной копии", en = "Export encrypted backup")
    } else {
        navLocalized(ru = "Импорт резервной копии", en = "Import encrypted backup")
    }
    val confirmLabel = if (isExport) {
        navLocalized(ru = "Экспортировать", en = "Export")
    } else {
        navLocalized(ru = "Импортировать", en = "Import")
    }

    val clearAndDismiss: () -> Unit = {
        passphrase = ""
        confirmPassphrase = ""
        validationError = null
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = clearAndDismiss,
        title = { Text(text = title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = if (isExport) {
                        navLocalized(
                            ru = "Задайте пароль для шифрования файла .phvault.",
                            en = "Choose a passphrase to encrypt the .phvault archive."
                        )
                    } else {
                        navLocalized(
                            ru = "Введите пароль для расшифровки файла .phvault.",
                            en = "Enter the passphrase to decrypt the .phvault archive."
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
                    label = { Text(navLocalized(ru = "Пароль", en = "Passphrase")) },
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
                                    en = if (revealPassphrase) "Hide passphrase" else "Show passphrase"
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
                        label = { Text(navLocalized(ru = "Подтвердите пароль", en = "Confirm passphrase")) },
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
                Spacer(modifier = Modifier.height(0.dp))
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
                                en = "Passphrase cannot be empty"
                            )
                        }
                        isExport && trimmed != confirmPassphrase -> {
                            validationError = navLocalized(
                                ru = "Пароли не совпадают",
                                en = "Passphrases do not match"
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
                Text(text = confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = clearAndDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = navLocalized(ru = "Отмена", en = "Cancel"))
            }
        }
    )
}
