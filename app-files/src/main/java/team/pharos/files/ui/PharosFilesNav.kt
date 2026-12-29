package team.pharos.files.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.BuildConfig
import team.pharos.files.R
import team.pharos.crypto.BiometricAvailability
import team.pharos.crypto.BiometricVaultHelper
import team.pharos.crypto.VaultNodeEntry
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.FileEntry
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.core.StorageRoot
import team.pharos.files.data.DeviceStorageVolumeProvider
import team.pharos.files.remote.RemoteFilesBridgeFactory
import team.pharos.files.vault.RegisteredVaultInfo
import team.pharos.interop.ArcaOpenResult
import team.pharos.interop.ArcaSafeOpener
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.MAX_URI_LENGTH
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser
import team.pharos.interop.PharosInteropRouter
import team.pharos.interop.PharosSuiteApps
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val FLAVOR_OFFLINE = "offline"
private const val PHAROS_FILES_REPO_NAME = "PharosFiles"
private const val PHAROS_FILES_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosFiles/releases"
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosFiles/"
private const val REMOTE_NAV_ID = "REMOTE"
private const val DEFAULT_MIME_TYPE = "*/*"
private const val MIME_VCARD = "text/x-vcard"
private const val MIME_CALENDAR = "text/calendar"
private const val NOTE_TAG_FILES = "files"
private const val NOTE_EXCERPT_MAX_CHARS = 256
private const val NOTE_TITLE_MAX_CHARS = 64
private val IMPORT_MIME_TYPES = arrayOf(DEFAULT_MIME_TYPE)
private val SearchIconPlateSize = 40.dp
private val SearchEntryIconSize = 20.dp
private val SearchShareIconSize = 18.dp
private val BrowseTopBarMinHeight = 64.dp
private val BrowseTopBarHairlineWidth = 0.5.dp
private const val BROWSE_LARGE_FONT_SCALE = 1.3f
private const val ARCA_ICON_PLATE_ALPHA = 0.12f
private const val VAULT_AUTO_LOCK_POLL_INTERVAL_MS = 15_000L

private data class ArcaBlockDialogState(
    val fileName: String,
    val isUntrusted: Boolean
)

private fun navLocalized(ru: String, en: String): String =
    if (Locale.getDefault().language == "ru") ru else en

@Composable
fun PharosFilesApp(
    viewModel: FilesViewModel,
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
    PharosFilesAppImpl(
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
fun PharosFilesApp(
    viewModel: FilesViewModel,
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
    PharosFilesAppImpl(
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
private fun PharosFilesAppImpl(
    viewModel: FilesViewModel,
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
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingVaultArcaEvent by viewModel.pendingVaultArcaEvent.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == FLAVOR_OFFLINE
    val remoteBridge = remember { RemoteFilesBridgeFactory.create() }
    var biometricAvailable by remember(appContext) {
        mutableStateOf(
            BiometricVaultHelper.checkAvailability(appContext) == BiometricAvailability.AVAILABLE
        )
    }
    var pendingPasswordUnlockVaultId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingVaultExportEntry by remember { mutableStateOf<VaultNodeEntry?>(null) }
    val activeBiometricSignal = remember { arrayOfNulls<CancellationSignal>(1) }

    DisposableEffect(Unit) {
        onDispose {
            activeBiometricSignal[0]?.cancel()
            activeBiometricSignal[0] = null
        }
    }

    LaunchedEffect(uiState.unlockedVaultIds) {
        if (uiState.unlockedVaultIds.isEmpty()) return@LaunchedEffect
        while (true) {
            delay(VAULT_AUTO_LOCK_POLL_INTERVAL_MS)
            viewModel.sweepExpiredVaultSessions()
        }
    }

    LaunchedEffect(uiState.activeVaultId, uiState.unlockedVaultIds) {
        val activeId = uiState.activeVaultId
        if (activeId == null || activeId !in uiState.unlockedVaultIds) {
            pendingVaultExportEntry = null
        }
    }

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_FILES_REPO_NAME,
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

    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var isRemoteTabSelected by rememberSaveable { mutableStateOf(false) }
    var showRecentsAtRoot by rememberSaveable { mutableStateOf(true) }
    var uploadToRemoteFile by remember { mutableStateOf<File?>(null) }
    var arcaBlockDialog by remember { mutableStateOf<ArcaBlockDialogState?>(null) }
    var lastHandledDeepLinkId by rememberSaveable { mutableStateOf(-1L) }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)
    val remoteTabActive = remoteBridge.isSupported && isRemoteTabSelected

    val closeDrawer: () -> Unit = {
        viewModel.setDrawerOpen(false)
        scope.launch { drawerState.close() }
    }
    val openDrawer: () -> Unit = {
        haptics.tick()
        viewModel.setDrawerOpen(true)
    }

    LaunchedEffect(uiState.isDrawerOpen) {
        if (uiState.isDrawerOpen && drawerState.isClosed) {
            drawerState.open()
        } else if (!uiState.isDrawerOpen && drawerState.isOpen) {
            drawerState.close()
        }
    }

    LaunchedEffect(drawerState.currentValue) {
        val isOpen = drawerState.currentValue == DrawerValue.Open
        if (uiState.isDrawerOpen != isOpen) {
            viewModel.setDrawerOpen(isOpen)
        }
    }

    val clearAllOverlays: () -> Unit = {
        showAuditLog = false
        showHelpGuide = false
        showAboutSheet = false
        uploadToRemoteFile = null
        arcaBlockDialog = null
        pendingUpdateRelease = null
        viewModel.dismissQuickPreview()
        viewModel.dismissVaultTextPreview()
        viewModel.setDrawerOpen(false)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshArcaStatus()
        viewModel.refreshStorageAccess()
        biometricAvailable =
            BiometricVaultHelper.checkAvailability(appContext) == BiometricAvailability.AVAILABLE
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importUriToCurrentDir(uri)
        }
    }

    val importVaultFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importUrisIntoActiveVault(uris)
        }
    }

    val exportVaultFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(DEFAULT_MIME_TYPE)
    ) { uri ->
        val target = pendingVaultExportEntry
        pendingVaultExportEntry = null
        if (uri != null && target != null) {
            viewModel.exportVaultFileDecrypted(target, uri)
        }
    }

    val addSafFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.addSafTree(uri)
        }
    }

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    LaunchedEffect(deepLinkEvent?.id, uiState.workspaceRootPath) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        if (event.id == lastHandledDeepLinkId) return@LaunchedEffect
        val link = event.link
        if (link is PharosDeepLink.OpenFilesPath) {
            val rootPath = uiState.workspaceRootPath
            if (rootPath.isBlank()) return@LaunchedEffect
            lastHandledDeepLinkId = event.id
            clearAllOverlays()
            isRemoteTabSelected = false
            showRecentsAtRoot = false
            viewModel.setShowTrashView(false)
            viewModel.setActiveTab(PharosFilesTab.BROWSE)
            val relative = link.relativePath?.trim()?.trimEnd('/')
            when {
                relative.isNullOrEmpty() -> viewModel.navigateTo(rootPath)
                isSafeDeepLinkRelativePath(relative) -> {
                    // Pure string join; FilesViewModel.navigateTo enforces canonical containment on Dispatchers.IO.
                    viewModel.navigateTo(File(rootPath, relative).path)
                }
            }
            latestOnDeepLinkConsumed(event.id)
        } else {
            lastHandledDeepLinkId = event.id
            latestOnDeepLinkConsumed(event.id)
        }
    }

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )
    val browseLabel = stringResource(R.string.files_nav_browse)
    val searchLabel = stringResource(R.string.files_nav_search)
    val vaultLabel = stringResource(R.string.files_nav_vault)
    val remoteLabel = stringResource(R.string.files_nav_network)
    val settingsLabel = stringResource(R.string.files_nav_settings)
    val allFilesAccessFailedMsg = stringResource(R.string.files_all_access_open_settings_failed)
    val downloadsAllAccessHint = stringResource(R.string.files_downloads_all_access_hint)
    val downloadsAllAccessAction = stringResource(R.string.files_downloads_all_access_action)
    val shareChooserTitle = stringResource(R.string.files_share_chooser_title)
    val shareFailedMessage = stringResource(R.string.files_share_failed)
    val copiedMessage = stringResource(R.string.files_snackbar_copied)
    val linkCopiedMessage = stringResource(R.string.files_snackbar_link_copied)
    val notesUnavailableMsg = stringResource(
        R.string.files_interop_app_unavailable,
        PharosSuiteApps.NOTES.displayName
    )
    val contactsUnavailableMsg = stringResource(
        R.string.files_interop_app_unavailable,
        PharosSuiteApps.CONTACTS.displayName
    )
    val calendarUnavailableMsg = stringResource(
        R.string.files_interop_app_unavailable,
        PharosSuiteApps.CALENDAR.displayName
    )
    val noteReadFailedMsg = stringResource(R.string.files_interop_note_read_failed)
    val arcaOpenFailedMsg = stringResource(R.string.files_arca_open_failed)
    val arcaInvalidUriMsg = stringResource(R.string.files_arca_invalid_uri)
    val arcaInstallOpenFailedMsg = stringResource(R.string.files_arca_install_open_failed)
    val biometricUsePasswordLabel = stringResource(R.string.files_dirvault_biometric_use_password)
    val biometricSubtitleLabel = stringResource(R.string.files_dirvault_unlock_biometric_subtitle)
    val biometricUnavailableMsg = stringResource(R.string.files_dirvault_biometric_unavailable_desc)
    val biometricFallbackMsg = navLocalized(
        ru = "Отпечаток недоступен — введите пароль сейфа",
        en = "Fingerprint unavailable — enter vault password"
    )

    val showInfoMessage: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    LaunchedEffect(pendingVaultArcaEvent?.id) {
        val event = pendingVaultArcaEvent ?: return@LaunchedEffect
        viewModel.clearPendingVaultArcaEvent(event.id)
        when (event) {
            is VaultArcaHandoffEvent.Blocked -> {
                viewModel.refreshArcaStatus()
                arcaBlockDialog = ArcaBlockDialogState(
                    fileName = event.fileName,
                    isUntrusted = event.isUntrusted
                )
            }

            is VaultArcaHandoffEvent.Ready -> {
                when (
                    ArcaSafeOpener.openInArca(
                        context = context,
                        contentUri = event.contentUri,
                        mimeType = event.mimeType,
                        displayName = event.displayName
                    )
                ) {
                    ArcaOpenResult.Opened -> Unit
                    ArcaOpenResult.ArcaNotInstalled -> {
                        viewModel.sweepVaultHandoffCache()
                        viewModel.refreshArcaStatus()
                        arcaBlockDialog = ArcaBlockDialogState(
                            fileName = event.displayName,
                            isUntrusted = false
                        )
                    }
                    ArcaOpenResult.ArcaSignatureUntrusted -> {
                        viewModel.sweepVaultHandoffCache()
                        viewModel.refreshArcaStatus()
                        arcaBlockDialog = ArcaBlockDialogState(
                            fileName = event.displayName,
                            isUntrusted = true
                        )
                    }
                    ArcaOpenResult.InvalidUri -> {
                        viewModel.sweepVaultHandoffCache()
                        showInfoMessage(arcaInvalidUriMsg)
                    }
                    ArcaOpenResult.LaunchFailed -> {
                        viewModel.sweepVaultHandoffCache()
                        showInfoMessage(arcaOpenFailedMsg)
                    }
                }
            }
        }
    }

    val launchBiometricUnlock: (RegisteredVaultInfo) -> Unit = { vault ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || activity == null || !biometricAvailable) {
            pendingPasswordUnlockVaultId = vault.vaultId
        } else {
            scope.launch {
                val cipher = viewModel.prepareBiometricUnlockCipher(vault.vaultId)
                if (cipher == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    showInfoMessage(biometricFallbackMsg)
                    pendingPasswordUnlockVaultId = vault.vaultId
                    return@launch
                }
                activeBiometricSignal[0]?.cancel()
                val title = context.getString(R.string.files_dirvault_unlock_biometric_title, vault.displayName)
                activeBiometricSignal[0] = BiometricVaultHelper.authenticateWithCryptoObject(
                    activity = activity,
                    cryptoObject = BiometricPrompt.CryptoObject(cipher),
                    title = title,
                    subtitle = biometricSubtitleLabel,
                    negativeButtonText = biometricUsePasswordLabel,
                    onSuccess = { resultCrypto ->
                        activeBiometricSignal[0] = null
                        val authCipher = resultCrypto?.cipher ?: cipher
                        viewModel.unlockDirectoryVaultWithBiometric(vault.vaultId, authCipher) { ok ->
                            if (!ok) {
                                pendingPasswordUnlockVaultId = vault.vaultId
                            }
                        }
                    },
                    onError = { errMsg ->
                        activeBiometricSignal[0] = null
                        showInfoMessage(errMsg)
                        pendingPasswordUnlockVaultId = vault.vaultId
                    },
                    onCancel = {
                        activeBiometricSignal[0] = null
                        pendingPasswordUnlockVaultId = vault.vaultId
                    }
                )
            }
        }
    }

    val handleVaultSettingsUpdate: (String, Boolean?, Int?, Boolean?) -> Unit =
        { vaultId, expose, autoLock, bioEnabled ->
            if (expose != null || autoLock != null || bioEnabled == false) {
                viewModel.updateVaultSettings(
                    vaultId = vaultId,
                    exposeInDocumentsProvider = expose,
                    autoLockMinutes = autoLock,
                    biometricEnabled = if (bioEnabled == false) false else null
                )
            }
            if (bioEnabled == true) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || activity == null || !biometricAvailable) {
                    showInfoMessage(biometricUnavailableMsg)
                } else {
                    scope.launch {
                        val wrapCipher = viewModel.prepareBiometricEnrollmentCipher(vaultId)
                        if (wrapCipher == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                            showInfoMessage(biometricUnavailableMsg)
                            return@launch
                        }
                        val vaultName = uiState.registeredVaults
                            .firstOrNull { it.vaultId == vaultId }
                            ?.displayName
                            ?: vaultLabel
                        activeBiometricSignal[0]?.cancel()
                        activeBiometricSignal[0] = BiometricVaultHelper.authenticateWithCryptoObject(
                            activity = activity,
                            cryptoObject = BiometricPrompt.CryptoObject(wrapCipher),
                            title = context.getString(R.string.files_dirvault_unlock_biometric_title, vaultName),
                            subtitle = biometricSubtitleLabel,
                            negativeButtonText = context.getString(R.string.files_vault_cancel),
                            onSuccess = { resultCrypto ->
                                activeBiometricSignal[0] = null
                                val authCipher = resultCrypto?.cipher ?: wrapCipher
                                viewModel.completeBiometricEnrollment(vaultId, authCipher)
                            },
                            onError = { errMsg ->
                                activeBiometricSignal[0] = null
                                showInfoMessage(errMsg)
                            },
                            onCancel = {
                                activeBiometricSignal[0] = null
                            }
                        )
                    }
                }
            }
        }
    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) {
            showInfoMessage(linkCopiedMessage)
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
                    showInfoMessage(updateUpToDateMsg)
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
                    showInfoMessage(updateCheckFailedMsg)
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

    val navItems = remember(
        browseLabel,
        searchLabel,
        vaultLabel,
        remoteLabel,
        settingsLabel,
        remoteBridge.isSupported
    ) {
        buildList {
            add(
                PharosNavItem(
                    id = PharosFilesTab.BROWSE.name,
                    label = browseLabel,
                    icon = Icons.Rounded.Folder
                )
            )
            add(
                PharosNavItem(
                    id = PharosFilesTab.SEARCH.name,
                    label = searchLabel,
                    icon = Icons.Rounded.Search
                )
            )
            add(
                PharosNavItem(
                    id = PharosFilesTab.VAULT.name,
                    label = vaultLabel,
                    icon = Icons.Rounded.Lock
                )
            )
            if (remoteBridge.isSupported) {
                add(
                    PharosNavItem(
                        id = REMOTE_NAV_ID,
                        label = remoteLabel,
                        icon = Icons.Rounded.Cloud
                    )
                )
            }
            add(
                PharosNavItem(
                    id = PharosFilesTab.SETTINGS.name,
                    label = settingsLabel,
                    icon = Icons.Rounded.Settings
                )
            )
        }
    }

    val activeStorageRoot = remember(
        uiState.storageRoots,
        uiState.activeRootId,
        uiState.currentDirectoryPath
    ) {
        resolveCurrentStorageRoot(
            storageRoots = uiState.storageRoots,
            activeRootId = uiState.activeRootId,
            currentDirectoryPath = uiState.currentDirectoryPath
        )
    }
    val activeRootPath = activeStorageRoot?.rootPath?.takeIf { it.isNotBlank() }
        ?: uiState.workspaceRootPath
    val isAtActiveRoot = remember(activeRootPath, uiState.currentDirectoryPath) {
        isPathAtRoot(activeRootPath, uiState.currentDirectoryPath)
    }
    val isShowingRecentsHub = !remoteTabActive &&
        uiState.activeTab == PharosFilesTab.BROWSE &&
        !uiState.showTrashView &&
        isAtActiveRoot &&
        showRecentsAtRoot

    val topBarTitle = when {
        remoteTabActive -> remoteLabel
        uiState.activeTab == PharosFilesTab.BROWSE -> browseLabel
        uiState.activeTab == PharosFilesTab.SEARCH -> searchLabel
        uiState.activeTab == PharosFilesTab.VAULT -> vaultLabel
        else -> settingsLabel
    }

    val onRequestAllFilesAccess: () -> Unit = {
        haptics.tick()
        if (!launchAllFilesAccess(context)) {
            showInfoMessage(allFilesAccessFailedMsg)
        }
    }

    val showDownloadsAccessSnackbar: () -> Unit = {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = downloadsAllAccessHint,
                actionLabel = downloadsAllAccessAction,
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                onRequestAllFilesAccess()
            }
        }
    }

    val onShareEntry: (FileEntry) -> Unit = { entry ->
        scope.launch {
            shareFileEntry(
                context = context,
                viewModel = viewModel,
                entry = entry,
                chooserTitle = shareChooserTitle,
                failedMessage = shareFailedMessage,
                onError = showInfoMessage
            )
        }
    }

    val onShareEntries: (List<FileEntry>) -> Unit = { entries ->
        scope.launch {
            shareFileEntries(
                context = context,
                viewModel = viewModel,
                entries = entries,
                chooserTitle = shareChooserTitle,
                failedMessage = shareFailedMessage,
                onError = showInfoMessage
            )
        }
    }

    val onOpenSafFolder: (SafRootBookmark) -> Unit = { bookmark ->
        openSafFolder(
            context = context,
            bookmark = bookmark,
            fallbackMessage = context.getString(R.string.files_saf_open_unavailable, bookmark.displayName),
            onFallback = showInfoMessage
        )
    }

    val onOpenDonation: () -> Unit = {
        openLinkWithFallback(SupportLinks.DONATION_URL)
    }

    val onInstallArca: () -> Unit = {
        if (!ArcaSafeOpener.openInstallArcaInSuite(context)) {
            showInfoMessage(arcaInstallOpenFailedMsg)
        }
    }

    val onOpenInArca: (FileEntry) -> Unit = { entry ->
        if (!entry.isDirectory) {
            scope.launch {
                val shareUri = viewModel.getShareableUri(entry) ?: return@launch
                when (
                    ArcaSafeOpener.openInArca(
                        context = context,
                        contentUri = shareUri,
                        mimeType = entry.mimeType,
                        displayName = entry.name
                    )
                ) {
                    ArcaOpenResult.Opened -> Unit
                    ArcaOpenResult.ArcaNotInstalled -> {
                        viewModel.refreshArcaStatus()
                        arcaBlockDialog = ArcaBlockDialogState(
                            fileName = entry.name,
                            isUntrusted = false
                        )
                    }
                    ArcaOpenResult.ArcaSignatureUntrusted -> {
                        viewModel.refreshArcaStatus()
                        arcaBlockDialog = ArcaBlockDialogState(
                            fileName = entry.name,
                            isUntrusted = true
                        )
                    }
                    ArcaOpenResult.InvalidUri -> showInfoMessage(arcaInvalidUriMsg)
                    ArcaOpenResult.LaunchFailed -> showInfoMessage(arcaOpenFailedMsg)
                }
            }
        }
    }

    val onUploadToRemote: ((FileEntry) -> Unit)? = if (remoteBridge.isSupported) {
        { entry ->
            if (!entry.isDirectory) {
                haptics.tick()
                uploadToRemoteFile = File(entry.path)
            }
        }
    } else {
        null
    }

    val onOpenInPharosApp: (FileEntry) -> Unit = { entry ->
        if (!entry.isDirectory) {
            when (entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "md", "txt" -> {
                    scope.launch {
                        val excerptResult = viewModel.readTextExcerpt(entry, NOTE_EXCERPT_MAX_CHARS)
                        val excerpt = excerptResult.getOrElse {
                            showInfoMessage(noteReadFailedMsg)
                            return@launch
                        }
                        val baseTitle = entry.name.substringBeforeLast('.').ifBlank { entry.name }
                        val safeTitle = truncateSurrogateSafe(
                            sanitizeSingleLineParam(baseTitle),
                            NOTE_TITLE_MAX_CHARS
                        ).ifBlank { entry.name.take(NOTE_TITLE_MAX_CHARS) }
                        val fittedBody = fitNoteBodyForUri(
                            title = safeTitle,
                            rawBody = excerpt,
                            tags = NOTE_TAG_FILES
                        )
                        val opened = PharosInteropRouter.createNote(
                            context = context,
                            title = safeTitle,
                            body = fittedBody,
                            tags = NOTE_TAG_FILES
                        )
                        if (!opened) {
                            showInfoMessage(notesUnavailableMsg)
                        }
                    }
                }

                "vcf" -> {
                    scope.launch {
                        openTypedFileInPharosApp(
                            context = context,
                            viewModel = viewModel,
                            entry = entry,
                            mimeType = MIME_VCARD,
                            targetPackageId = PharosSuiteApps.CONTACTS.packageId,
                            fallbackLink = PharosDeepLink.OpenContact(),
                            unavailableMessage = contactsUnavailableMsg,
                            onShowMessage = showInfoMessage
                        )
                    }
                }

                "ics" -> {
                    scope.launch {
                        openTypedFileInPharosApp(
                            context = context,
                            viewModel = viewModel,
                            entry = entry,
                            mimeType = MIME_CALENDAR,
                            targetPackageId = PharosSuiteApps.CALENDAR.packageId,
                            fallbackLink = PharosDeepLink.OpenCalendarDate(),
                            unavailableMessage = calendarUnavailableMsg,
                            onShowMessage = showInfoMessage
                        )
                    }
                }
            }
        }
    }

    val hasOverlayScreen = showAuditLog || showHelpGuide
    val selectedContainerTab = if (remoteTabActive) REMOTE_NAV_ID else uiState.activeTab.name

    BackHandler(
        enabled = !hasOverlayScreen &&
            !drawerState.isOpen &&
            !remoteTabActive &&
            uiState.activeTab == PharosFilesTab.BROWSE &&
            (uiState.showTrashView || uiState.selectedPaths.isNotEmpty() || !isAtActiveRoot)
    ) {
        when {
            uiState.showTrashView -> viewModel.setShowTrashView(false)
            uiState.selectedPaths.isNotEmpty() -> viewModel.clearSelection()
            else -> viewModel.navigateUp()
        }
    }

    BackHandler(
        enabled = !hasOverlayScreen &&
            !drawerState.isOpen &&
            !remoteTabActive &&
            uiState.activeTab == PharosFilesTab.VAULT &&
            uiState.activeVaultId != null
    ) {
        viewModel.navigateVaultUp()
    }

    BackHandler(enabled = !hasOverlayScreen && drawerState.isOpen) {
        closeDrawer()
    }

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
        Box(modifier = Modifier.fillMaxSize()) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = drawerState.isOpen || (
                    !hasOverlayScreen &&
                        !remoteTabActive &&
                        ((uiState.activeTab == PharosFilesTab.BROWSE && uiState.selectedPaths.isEmpty()) ||
                            (uiState.activeTab == PharosFilesTab.VAULT && uiState.activeVaultId == null))
                    ),
                drawerContent = {
                    FilesStorageDrawerContent(
                        storageRoots = uiState.storageRoots,
                        activeRootId = uiState.activeRootId,
                        storageAccessStatus = uiState.storageAccessStatus,
                        safRoots = uiState.safRoots,
                        onSelectRoot = { root ->
                            isRemoteTabSelected = false
                            showRecentsAtRoot = false
                            viewModel.selectStorageRoot(root)
                            scope.launch { drawerState.close() }
                        },
                        onOpenRecents = {
                            isRemoteTabSelected = false
                            showRecentsAtRoot = true
                            viewModel.setShowTrashView(false)
                            viewModel.setActiveTab(PharosFilesTab.BROWSE)
                            if (!isAtActiveRoot && activeRootPath.isNotBlank()) {
                                viewModel.navigateTo(activeRootPath)
                            }
                            viewModel.refreshRecentFiles()
                            closeDrawer()
                        },
                        onOpenTrash = {
                            isRemoteTabSelected = false
                            viewModel.setShowTrashView(true)
                            scope.launch { drawerState.close() }
                        },
                        onOpenVault = {
                            isRemoteTabSelected = false
                            viewModel.setShowTrashView(false)
                            viewModel.closeActiveVault()
                            viewModel.setActiveTab(PharosFilesTab.VAULT)
                            scope.launch { drawerState.close() }
                        },
                        onOpenNetwork = {
                            if (remoteBridge.isSupported) {
                                isRemoteTabSelected = true
                                viewModel.setShowTrashView(false)
                            }
                            closeDrawer()
                        },
                        onOpenSafRoot = { bookmark ->
                            closeDrawer()
                            onOpenSafFolder(bookmark)
                        },
                        onAddSafFolder = {
                            closeDrawer()
                            addSafFolderLauncher.launch(null)
                        },
                        onRequestAllFilesAccess = {
                            closeDrawer()
                            onRequestAllFilesAccess()
                        },
                        registeredVaults = uiState.registeredVaults,
                        unlockedVaultIds = uiState.unlockedVaultIds,
                        activeVaultId = uiState.activeVaultId,
                        onSelectRegisteredVault = { vault ->
                            isRemoteTabSelected = false
                            viewModel.setShowTrashView(false)
                            viewModel.setActiveTab(PharosFilesTab.VAULT)
                            scope.launch { drawerState.close() }
                            if (vault.vaultId in uiState.unlockedVaultIds) {
                                viewModel.openUnlockedVault(vault.vaultId)
                            } else if (vault.biometricEnabled && biometricAvailable) {
                                launchBiometricUnlock(vault)
                            } else {
                                pendingPasswordUnlockVaultId = vault.vaultId
                            }
                        },
                        isRecentsSelected = isShowingRecentsHub,
                        isTrashSelected = !remoteTabActive &&
                            uiState.activeTab == PharosFilesTab.BROWSE &&
                            uiState.showTrashView,
                        isVaultSelected = !remoteTabActive && uiState.activeTab == PharosFilesTab.VAULT,
                        isNetworkSelected = remoteTabActive,
                        isNetworkSupported = remoteBridge.isSupported,
                        onCloseDrawer = closeDrawer
                    )
                }
            ) {
                PharosScaffold(
                    topBar = {
                        val isBrowseTab = !remoteTabActive && uiState.activeTab == PharosFilesTab.BROWSE
                        val isVaultTab = !remoteTabActive && uiState.activeTab == PharosFilesTab.VAULT
                        val isLiveVaultOpen = isVaultTab && uiState.activeVaultId != null
                        val isTrashOpen = isBrowseTab && uiState.showTrashView
                        when {
                            isLiveVaultOpen || isTrashOpen -> Unit
                            isBrowseTab || isVaultTab -> {
                                FilesBrowseTopBar(
                                    title = topBarTitle,
                                    showBottomHairline = isVaultTab,
                                    onOpenDrawer = openDrawer
                                )
                            }
                            else -> {
                                PharosTopBar(
                                    title = topBarTitle,
                                    showBottomHairline = true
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
                    selectedNavId = selectedContainerTab,
                    onNavSelect = { id ->
                        if (id == REMOTE_NAV_ID && remoteBridge.isSupported) {
                            if (!isRemoteTabSelected) {
                                haptics.tick()
                                isRemoteTabSelected = true
                                viewModel.setShowTrashView(false)
                            }
                            return@PharosScaffold
                        }
                        val target = PharosFilesTab.entries.firstOrNull { it.name == id }
                            ?: return@PharosScaffold
                        if (isRemoteTabSelected || target != uiState.activeTab) {
                            haptics.tick()
                            isRemoteTabSelected = false
                            viewModel.setActiveTab(target)
                        } else if (target == PharosFilesTab.BROWSE && uiState.showTrashView) {
                            haptics.tick()
                            viewModel.setShowTrashView(false)
                        }
                    }
                ) { innerPadding ->
                    PharosTabContainer(
                        selectedTab = selectedContainerTab,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) { tabId ->
                        when (tabId) {
                            REMOTE_NAV_ID -> {
                                if (remoteBridge.isSupported) {
                                    remoteBridge.RemoteTabContent(
                                        onStatusMessage = showInfoMessage,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }

                            PharosFilesTab.BROWSE.name -> {
                                FilesBrowserScreen(
                                    uiState = uiState,
                                    onSwitchTab = { index ->
                                        showRecentsAtRoot = false
                                        viewModel.switchTab(index)
                                    },
                                    onAddTab = {
                                        showRecentsAtRoot = false
                                        viewModel.openTab()
                                    },
                                    onCloseTab = viewModel::closeTab,
                                    onNavigateTo = { path ->
                                        showRecentsAtRoot = false
                                        viewModel.navigateTo(path)
                                    },
                                    onNavigateUp = { viewModel.navigateUp() },
                                    onRefresh = viewModel::refreshCurrent,
                                    onToggleGridView = { viewModel.setUseGridView(!uiState.useGridView) },
                                    onSortChange = viewModel::setSort,
                                    onToggleSelection = viewModel::toggleSelection,
                                    onClearSelection = viewModel::clearSelection,
                                    onCreateFolder = viewModel::createFolder,
                                    onRenameEntry = viewModel::renameEntry,
                                    onDeleteEntries = { entries ->
                                        if (entries.size == 1) {
                                            viewModel.deleteEntry(entries.first())
                                        } else if (entries.isNotEmpty()) {
                                            viewModel.deleteSelected()
                                        }
                                    },
                                    onShareEntry = onShareEntry,
                                    onImportFile = { importFileLauncher.launch(IMPORT_MIME_TYPES) },
                                    onCreateArchive = viewModel::createArchiveFromPaths,
                                    onExtractArchive = viewModel::extractArchive,
                                    onComputeChecksums = viewModel::computeFileChecksums,
                                    onShowMessage = showInfoMessage,
                                    onUploadToRemote = onUploadToRemote,
                                    onOpenInPharosApp = onOpenInPharosApp,
                                    onOpenInArca = onOpenInArca,
                                    onToggleShowHidden = { viewModel.setShowHiddenFiles(!uiState.showHiddenFiles) },
                                    onCopyEntries = viewModel::copyEntries,
                                    onMoveEntries = viewModel::moveEntries,
                                    showRecentsAtRoot = showRecentsAtRoot,
                                    onShowRecentsChange = { showRecents ->
                                        showRecentsAtRoot = showRecents
                                        if (showRecents) {
                                            viewModel.refreshRecentFiles()
                                        }
                                    },
                                    onRequestAllFilesAccess = onRequestAllFilesAccess,
                                    onDismissAllFilesOnboarding = viewModel::dismissAllFilesOnboarding,
                                    onSelectStorageRoot = { root ->
                                        isRemoteTabSelected = false
                                        showRecentsAtRoot = false
                                        viewModel.selectStorageRoot(root)
                                    },
                                    onSelectRecentFilter = viewModel::setRecentFilter,
                                    onOpenCategory = { filter ->
                                        isRemoteTabSelected = false
                                        viewModel.openCategoryDirectory(filter)
                                    },
                                    onOpenDownloads = {
                                        isRemoteTabSelected = false
                                        if (!viewModel.openDownloadsDirectory()) {
                                            showDownloadsAccessSnackbar()
                                        }
                                    },
                                    onOpenTrash = {
                                        isRemoteTabSelected = false
                                        viewModel.setShowTrashView(true)
                                    },
                                    onCloseTrash = {
                                        viewModel.setShowTrashView(false)
                                    },
                                    onOpenVault = {
                                        isRemoteTabSelected = false
                                        viewModel.setShowTrashView(false)
                                        viewModel.setActiveTab(PharosFilesTab.VAULT)
                                    },
                                    onOpenNetwork = {
                                        if (remoteBridge.isSupported) {
                                            isRemoteTabSelected = true
                                            viewModel.setShowTrashView(false)
                                        }
                                    },
                                    showNetworkCategory = remoteBridge.isSupported,
                                    onOpenDrawer = openDrawer,
                                    onCancelTransfer = viewModel::cancelTransferTask,
                                    onDismissTransfer = viewModel::dismissTransferTask,
                                    onRestoreTrash = viewModel::restoreFromTrash,
                                    onDeleteTrashPermanently = viewModel::deleteFromTrashPermanently,
                                    onEmptyTrash = viewModel::emptyTrash,
                                    onMoveToTrash = viewModel::moveSelectedToTrash,
                                    onOpenQuickPreview = viewModel::openQuickPreview,
                                    onDismissQuickPreview = viewModel::dismissQuickPreview,
                                    onShareEntries = onShareEntries
                                )
                            }

                            PharosFilesTab.SEARCH.name -> {
                                FilesSearchTabContent(
                                    query = uiState.searchQuery,
                                    results = uiState.searchResults,
                                    storageRoots = uiState.storageRoots,
                                    workspaceRootPath = uiState.workspaceRootPath,
                                    onQueryChange = viewModel::onSearchQueryChange,
                                    onOpenFolder = { folderPath ->
                                        haptics.tick()
                                        showRecentsAtRoot = false
                                        viewModel.setShowTrashView(false)
                                        viewModel.navigateTo(folderPath)
                                        viewModel.setActiveTab(PharosFilesTab.BROWSE)
                                    },
                                    onOpenFileParent = { entry ->
                                        haptics.tick()
                                        showRecentsAtRoot = false
                                        viewModel.setShowTrashView(false)
                                        val targetDir = containedParentPath(
                                            entryPath = entry.path,
                                            storageRoots = uiState.storageRoots,
                                            workspaceRootPath = uiState.workspaceRootPath
                                        )
                                        viewModel.navigateTo(targetDir)
                                        viewModel.setActiveTab(PharosFilesTab.BROWSE)
                                    },
                                    onShareFile = { entry ->
                                        haptics.tick()
                                        onShareEntry(entry)
                                    }
                                )
                            }

                            PharosFilesTab.VAULT.name -> {
                                VaultArchivesScreen(
                                    vaultFiles = uiState.vaultFiles,
                                    workspaceFiles = uiState.currentEntries,
                                    onCreateVault = { paths, archiveName, passphrase, cipherSuite ->
                                        viewModel.createArchiveFromPaths(
                                            paths = paths,
                                            archiveName = archiveName,
                                            format = ArchiveFormat.PHVAULT,
                                            passphrase = passphrase,
                                            cipherSuite = cipherSuite
                                        )
                                    },
                                    onInspectVault = { entry, passphrase ->
                                        viewModel.listArchiveEntries(entry, passphrase)
                                    },
                                    onExtractVault = { entry, passphrase ->
                                        viewModel.extractArchive(entry, passphrase)
                                    },
                                    onShareVault = onShareEntry,
                                    onDeleteVault = viewModel::deleteEntry,
                                    registeredVaults = uiState.registeredVaults,
                                    unlockedVaultIds = uiState.unlockedVaultIds,
                                    activeVaultId = uiState.activeVaultId,
                                    activeVaultBreadcrumbs = uiState.activeVaultBreadcrumbs,
                                    activeVaultEntries = uiState.activeVaultEntries,
                                    isBusy = uiState.isBusy,
                                    biometricAvailable = biometricAvailable,
                                    requestedPasswordUnlockVaultId = pendingPasswordUnlockVaultId,
                                    onConsumePasswordUnlockRequest = { pendingPasswordUnlockVaultId = null },
                                    onCreateDirectoryVault = { displayName, passphrase, cipherSuite ->
                                        viewModel.createDirectoryVault(displayName, passphrase, cipherSuite)
                                    },
                                    onUnlockDirectoryVault = { vaultId, passphrase, onResult ->
                                        viewModel.unlockDirectoryVault(vaultId, passphrase, onResult)
                                    },
                                    onUnlockDirectoryVaultWithBiometric = launchBiometricUnlock,
                                    onOpenUnlockedVault = viewModel::openUnlockedVault,
                                    onLockDirectoryVault = viewModel::lockDirectoryVault,
                                    onLockAllVaults = viewModel::lockAllVaults,
                                    onUnregisterVault = viewModel::unregisterVault,
                                    onNavigateVaultBack = { viewModel.navigateVaultUp() },
                                    onNavigateVaultBreadcrumb = viewModel::navigateVaultBreadcrumb,
                                    onOpenVaultFolder = { folder ->
                                        folder.childDirId?.let { childId ->
                                            viewModel.openVaultFolder(childId, folder.name)
                                        }
                                    },
                                    onOpenVaultFile = viewModel::openVaultFile,
                                    onOpenVaultFileInArca = viewModel::openVaultFileInArca,
                                    onCreateVaultSubfolder = viewModel::createVaultSubfolder,
                                    onImportFilesToActiveVault = {
                                        importVaultFilesLauncher.launch(IMPORT_MIME_TYPES)
                                    },
                                    onRenameVaultNode = viewModel::renameVaultNode,
                                    onDeleteVaultNode = viewModel::deleteVaultNode,
                                    onExportVaultFileDecrypted = { entry ->
                                        pendingVaultExportEntry = entry
                                        exportVaultFileLauncher.launch(entry.name)
                                    },
                                    onUpdateVaultSettings = handleVaultSettingsUpdate,
                                    onChangeVaultPassword = viewModel::changeVaultPassword,
                                    onMigrateLegacyPhvault = { entry, passphrase, targetName, cipherSuite, onResult ->
                                        viewModel.migrateLegacyPhvaultToVault(
                                            legacyEntry = entry,
                                            legacyPassphrase = passphrase,
                                            targetVaultName = targetName,
                                            cipherSuite = cipherSuite,
                                            onResult = onResult
                                        )
                                    },
                                    onInspectVaultMetadata = { entry, passphrase ->
                                        viewModel.inspectVaultArchive(entry, passphrase)
                                    },
                                    onShowMessage = showInfoMessage
                                )
                            }

                            else -> {
                                FilesSettingsScreen(
                                    editionLabel = editionLabel,
                                    versionName = BuildConfig.VERSION_NAME,
                                    showHiddenFiles = uiState.showHiddenFiles,
                                    onShowHiddenFilesChange = viewModel::setShowHiddenFiles,
                                    useGridView = uiState.useGridView,
                                    onUseGridViewChange = viewModel::setUseGridView,
                                    safRootsCount = uiState.safRoots.size,
                                    themeMode = themeMode,
                                    onThemeModeChange = onThemeModeChange,
                                    dynamicColor = dynamicColor,
                                    onDynamicColorChange = onDynamicColorChange,
                                    hapticsEnabled = hapticsEnabled,
                                    onHapticsEnabledChange = onHapticsEnabledChange,
                                    onAddSafFolder = {
                                        addSafFolderLauncher.launch(null)
                                    },
                                    onOpenAuditLog = {
                                        showAuditLog = true
                                    },
                                    onOpenDonation = onOpenDonation,
                                    onOpenAbout = { showAboutSheet = true },
                                    isOfflineFlavor = isOfflineFlavor,
                                    onOpenHelpGuide = { showHelpGuide = true },
                                    onOpenVaultTab = {
                                        isRemoteTabSelected = false
                                        viewModel.setActiveTab(PharosFilesTab.VAULT)
                                    },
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
                                        openLinkWithFallback(PHAROS_FILES_RELEASES_URL)
                                    },
                                    screenProtectionEnabled = screenProtectionEnabled,
                                    onScreenProtectionChange = onScreenProtectionChange,
                                    openFilesOnlyInArca = uiState.openFilesOnlyInArca,
                                    onOpenFilesOnlyInArcaChange = viewModel::setOpenFilesOnlyInArca,
                                    arcaStatus = uiState.arcaStatus,
                                    onInstallArca = onInstallArca,
                                    storageAccessStatus = uiState.storageAccessStatus,
                                    onRequestAllFilesAccess = onRequestAllFilesAccess
                                )
                            }
                        }
                    }
                }
            }

            PharosOverlayHost(visible = showHelpGuide) {
                BackHandler(enabled = showHelpGuide && !showAuditLog) { showHelpGuide = false }
                FilesHelpGuideScreen(
                    onBack = { showHelpGuide = false }
                )
            }

            PharosOverlayHost(visible = showAuditLog) {
                BackHandler(enabled = showAuditLog) { showAuditLog = false }
                NetworkAuditLogScreen(
                    entries = uiState.auditEntries,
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

        val activeUploadFile = uploadToRemoteFile
        if (remoteBridge.isSupported && activeUploadFile != null) {
            remoteBridge.UploadToRemoteSheet(
                localFile = activeUploadFile,
                onDismiss = { uploadToRemoteFile = null },
                onStatusMessage = showInfoMessage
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
                        showInfoMessage(copiedMessage)
                    }
                )
            }
        }

        val activeArcaDialog = arcaBlockDialog
        if (activeArcaDialog != null) {
            ArcaRequiredDialog(
                fileName = activeArcaDialog.fileName,
                isUntrustedSignature = activeArcaDialog.isUntrusted,
                onInstallArca = {
                    arcaBlockDialog = null
                    onInstallArca()
                },
                onOpenSettings = {
                    arcaBlockDialog = null
                    isRemoteTabSelected = false
                    viewModel.setActiveTab(PharosFilesTab.SETTINGS)
                },
                onDismiss = {
                    arcaBlockDialog = null
                }
            )
        }

        val activeVaultPreview = uiState.vaultPreviewText
        val isActiveVaultUnlocked = uiState.activeVaultId != null &&
            uiState.activeVaultId in uiState.unlockedVaultIds
        if (activeVaultPreview != null && isActiveVaultUnlocked) {
            VaultTextPreviewDialog(
                title = activeVaultPreview.first,
                content = activeVaultPreview.second,
                onDismiss = viewModel::dismissVaultTextPreview
            )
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
                        showInfoMessage(updateInvalidUrlMsg)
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

@Composable
private fun FilesBrowseTopBar(
    title: String,
    showBottomHairline: Boolean,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= BROWSE_LARGE_FONT_SCALE
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .windowInsetsPadding(
                    WindowInsets.systemBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Horizontal)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = BrowseTopBarMinHeight)
                    .padding(start = PharosSpacing.xxs, end = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = stringResource(R.string.files_drawer_open_cd),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (isLargeFontScale) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(
                            start = PharosSpacing.xxs,
                            end = PharosSpacing.xs,
                            top = PharosSpacing.xs,
                            bottom = PharosSpacing.xs
                        )
                )
            }
            if (showBottomHairline) {
                HorizontalDivider(
                    thickness = BrowseTopBarHairlineWidth,
                    color = PharosTheme.colors.hairline
                )
            }
        }
    }
}

@Composable
private fun ArcaRequiredDialog(
    fileName: String,
    isUntrustedSignature: Boolean,
    onInstallArca: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val iconColor = if (isUntrustedSignature) {
        PharosTheme.colors.danger
    } else {
        PharosTheme.colors.accentInk
    }
    val iconBgColor = iconColor.copy(alpha = ARCA_ICON_PLATE_ALPHA)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(iconBgColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isUntrustedSignature) {
                        Icons.Rounded.WarningAmber
                    } else {
                        Icons.Rounded.Shield
                    },
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        title = {
            Text(
                text = stringResource(
                    if (isUntrustedSignature) {
                        R.string.files_arca_dialog_untrusted_title
                    } else {
                        R.string.files_arca_dialog_missing_title
                    }
                ),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = stringResource(
                        if (isUntrustedSignature) {
                            R.string.files_arca_dialog_untrusted_body
                        } else {
                            R.string.files_arca_dialog_missing_body
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = PharosTheme.colors.surfaceSubtle,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.files_arca_dialog_file_label, fileName),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(
                            horizontal = PharosSpacing.sm,
                            vertical = PharosSpacing.xs
                        )
                    )
                }

                Button(
                    onClick = onInstallArca,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(SearchShareIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(
                            if (isUntrustedSignature) {
                                R.string.files_arca_dialog_reinstall_cta
                            } else {
                                R.string.files_arca_dialog_install_cta
                            }
                        ),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = stringResource(R.string.files_arca_dialog_settings_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_arca_dialog_open_settings),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_arca_dialog_dismiss),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun VaultTextPreviewDialog(
    title: String,
    content: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.files_dirvault_preview_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Surface(
                shape = RoundedCornerShape(PharosCornerRadius.control),
                color = PharosTheme.colors.surfaceSubtle,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                SelectionContainer {
                    Text(
                        text = content,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(PharosSpacing.sm)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_vault_close),
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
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

@Composable
private fun FilesSearchTabContent(
    query: String,
    results: List<FileEntry>,
    storageRoots: List<StorageRoot>,
    workspaceRootPath: String,
    onQueryChange: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenFileParent: (FileEntry) -> Unit,
    onShareFile: (FileEntry) -> Unit
) {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val folderLabel = stringResource(R.string.files_search_folder_label)
    val rootLabel = stringResource(R.string.files_breadcrumb_root)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosSearchBar(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.files_search_placeholder),
            clearContentDescription = stringResource(R.string.files_search_clear_cd),
            onClear = { onQueryChange("") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = PharosSpacing.screenHorizontal,
                    vertical = PharosSpacing.sm
                )
        )

        when {
            query.isBlank() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    PharosEmptyState(
                        icon = Icons.Rounded.Search,
                        title = stringResource(R.string.files_search_idle_title),
                        description = stringResource(R.string.files_search_idle_desc)
                    )
                }
            }

            results.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    PharosEmptyState(
                        icon = Icons.Rounded.Search,
                        title = stringResource(R.string.files_search_empty_title),
                        description = stringResource(R.string.files_search_empty_desc, query.trim())
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = PharosSpacing.xxl)
                ) {
                    item(key = "search_count", contentType = "search_count") {
                        Box(
                            modifier = Modifier.padding(vertical = PharosSpacing.xs)
                        ) {
                            PharosSectionHeader(
                                title = stringResource(R.string.files_search_results_count, results.size)
                            )
                        }
                    }

                    items(
                        items = results,
                        key = { it.path },
                        contentType = { if (it.isDirectory) "search_dir_row" else "search_file_row" }
                    ) { entry ->
                        val parentLabel = remember(entry.path, storageRoots, workspaceRootPath, rootLabel) {
                            formatRelativeParentLabel(entry.path, storageRoots, workspaceRootPath, rootLabel)
                        }
                        val meta = if (entry.isDirectory) {
                            "$folderLabel · $parentLabel"
                        } else {
                            val sizeLabel = SafFileHelper.formatFileSize(entry.sizeBytes, locale)
                            "$sizeLabel · $parentLabel"
                        }
                        SearchResultRow(
                            entry = entry,
                            meta = meta,
                            onClick = {
                                if (entry.isDirectory) {
                                    onOpenFolder(entry.path)
                                } else {
                                    onOpenFileParent(entry)
                                }
                            },
                            onShare = if (entry.isDirectory) null else { { onShareFile(entry) } }
                        )
                        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    entry: FileEntry,
    meta: String,
    onClick: () -> Unit,
    onShare: (() -> Unit)?
) {
    val iconPlateColor = if (entry.isDirectory) {
        PharosTheme.colors.accentSoft
    } else {
        PharosTheme.colors.surfaceSubtle
    }
    val iconTint = if (entry.isDirectory) {
        PharosTheme.colors.accentInk
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.xs,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(SearchIconPlateSize)
                .clip(RoundedCornerShape(PharosCornerRadius.control))
                .background(iconPlateColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (entry.isDirectory) {
                    Icons.Rounded.Folder
                } else {
                    Icons.AutoMirrored.Rounded.InsertDriveFile
                },
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(SearchEntryIconSize)
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = meta,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (onShare != null) {
            IconButton(
                onClick = onShare,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = stringResource(R.string.files_action_share),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(SearchShareIconSize)
                )
            }
        }
    }
}

private suspend fun shareFileEntry(
    context: Context,
    viewModel: FilesViewModel,
    entry: FileEntry,
    chooserTitle: String,
    failedMessage: String,
    onError: (String) -> Unit
) {
    if (entry.isDirectory) return
    val shareUri = viewModel.getShareableUri(entry) ?: return
    val mimeType = entry.mimeType.ifBlank { DEFAULT_MIME_TYPE }
    val launched = runCatching {
        val rawClip = ClipData.newRawUri(entry.name, shareUri)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, shareUri)
            clipData = rawClip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooserIntent = Intent.createChooser(sendIntent, chooserTitle).apply {
            clipData = rawClip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooserIntent)
    }.isSuccess
    if (!launched) {
        onError(failedMessage)
    }
}

private suspend fun shareFileEntries(
    context: Context,
    viewModel: FilesViewModel,
    entries: List<FileEntry>,
    chooserTitle: String,
    failedMessage: String,
    onError: (String) -> Unit
) {
    val files = entries.filter { !it.isDirectory }
    if (files.isEmpty()) return
    if (files.size == 1) {
        shareFileEntry(
            context = context,
            viewModel = viewModel,
            entry = files.first(),
            chooserTitle = chooserTitle,
            failedMessage = failedMessage,
            onError = onError
        )
        return
    }
    val uris = ArrayList<Uri>(files.size)
    for (entry in files) {
        val uri = viewModel.getShareableUri(entry) ?: continue
        uris.add(uri)
    }
    if (uris.isEmpty()) return
    val launched = runCatching {
        val clip = ClipData.newRawUri(files.first().name, uris.first()).apply {
            for (index in 1 until uris.size) {
                addItem(ClipData.Item(uris[index]))
            }
        }
        val sendIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = DEFAULT_MIME_TYPE
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooserIntent = Intent.createChooser(sendIntent, chooserTitle).apply {
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooserIntent)
    }.isSuccess
    if (!launched) {
        onError(failedMessage)
    }
}

private suspend fun openTypedFileInPharosApp(
    context: Context,
    viewModel: FilesViewModel,
    entry: FileEntry,
    mimeType: String,
    targetPackageId: String,
    fallbackLink: PharosDeepLink,
    unavailableMessage: String,
    onShowMessage: (String) -> Unit
) {
    val shareUri = viewModel.getShareableUri(entry) ?: return
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(shareUri, mimeType)
        setPackage(targetPackageId)
        clipData = ClipData.newRawUri(entry.name, shareUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val launchedDirect = if (viewIntent.resolveActivity(context.packageManager) != null) {
        try {
            context.startActivity(viewIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    } else {
        false
    }
    if (!launchedDirect) {
        val openedFallback = PharosInteropRouter.open(context, fallbackLink)
        if (!openedFallback) {
            onShowMessage(unavailableMessage)
        }
    }
}

private fun fitNoteBodyForUri(
    title: String,
    rawBody: String,
    tags: String
): String? {
    val cleanBody = sanitizeSingleLineParam(rawBody)
    if (cleanBody.isEmpty()) return null
    if (noteUriFits(title, cleanBody, tags)) return cleanBody
    var low = 0
    var high = cleanBody.length
    var best = ""
    while (low <= high) {
        val mid = (low + high) ushr 1
        val candidate = truncateSurrogateSafe(cleanBody, mid)
        if (noteUriFits(title, candidate.ifEmpty { null }, tags)) {
            best = candidate
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best.takeIf { it.isNotEmpty() }
}

private fun noteUriFits(title: String, body: String?, tags: String): Boolean = try {
    val uri = PharosDeepLinkParser.toUnifiedUri(
        PharosDeepLink.CreateNote(title = title, body = body, tags = tags)
    )
    uri.length <= MAX_URI_LENGTH
} catch (_: IllegalArgumentException) {
    false
}

private fun sanitizeSingleLineParam(raw: String): String = buildString(raw.length) {
    var lastWasSpace = true
    for (ch in raw) {
        val mapped = when {
            ch == '\r' || ch == '\n' || ch == '\t' -> ' '
            ch in '\u0000'..'\u001F' || ch == '\u007F' -> continue
            ch.isWhitespace() -> ' '
            else -> ch
        }
        if (mapped == ' ') {
            if (!lastWasSpace) {
                append(' ')
                lastWasSpace = true
            }
        } else {
            append(mapped)
            lastWasSpace = false
        }
    }
}.trimEnd()

private fun truncateSurrogateSafe(text: String, maxChars: Int): String {
    if (maxChars <= 0 || text.isEmpty()) return ""
    if (text.length <= maxChars) return text.trimEnd()
    val end = if (Character.isHighSurrogate(text[maxChars - 1])) maxChars - 1 else maxChars
    return text.substring(0, end).trimEnd()
}

private fun launchAllFilesAccess(context: Context): Boolean {
    val candidates = listOf(
        { DeviceStorageVolumeProvider.buildAllFilesAccessIntent(context) },
        { DeviceStorageVolumeProvider.buildFallbackAllFilesAccessIntent(context) },
        { DeviceStorageVolumeProvider.buildAppDetailsSettingsIntent(context) }
    )
    for (intentBuilder in candidates) {
        val launched = runCatching {
            val intent = intentBuilder().apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }.isSuccess
        if (launched) return true
    }
    return false
}

private fun findOwningStorageRoot(
    path: String,
    storageRoots: List<StorageRoot>
): StorageRoot? {
    val normalizedDir = normalizeNavPath(path)
    if (normalizedDir.isEmpty()) return null
    return storageRoots
        .asSequence()
        .filter { it.rootPath.isNotBlank() }
        .filter { root ->
            val normalizedRoot = normalizeNavPath(root.rootPath)
            normalizedDir == normalizedRoot || normalizedDir.startsWith("$normalizedRoot/")
        }
        .maxByOrNull { normalizeNavPath(it.rootPath).length }
}

private fun resolveCurrentStorageRoot(
    storageRoots: List<StorageRoot>,
    activeRootId: String,
    currentDirectoryPath: String
): StorageRoot? {
    findOwningStorageRoot(currentDirectoryPath, storageRoots)?.let { return it }
    return storageRoots.firstOrNull { it.id == activeRootId }
        ?: storageRoots.firstOrNull()
}

private fun isPathAtRoot(rootPath: String, currentDirectoryPath: String): Boolean {
    val normalizedCurrent = normalizeNavPath(currentDirectoryPath)
    if (normalizedCurrent.isEmpty()) return true
    val normalizedRoot = normalizeNavPath(rootPath)
    if (normalizedRoot.isNotEmpty() && normalizedCurrent == normalizedRoot) return true
    return normalizedCurrent == "/"
}

private fun normalizeNavPath(raw: String): String =
    raw.trim().replace('\\', '/').trimEnd('/').ifEmpty { if (raw.trim().startsWith('/')) "/" else "" }

private fun openSafFolder(
    context: Context,
    bookmark: SafRootBookmark,
    fallbackMessage: String,
    onFallback: (String) -> Unit
) {
    val launched = runCatching {
        val treeUri = bookmark.uriString.toUri()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(treeUri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }.isSuccess
    if (!launched) {
        onFallback(fallbackMessage)
    }
}

private fun isSafeDeepLinkRelativePath(relativePath: String): Boolean {
    if (relativePath.startsWith('/') || relativePath.startsWith('\\')) return false
    if (relativePath.contains('\\') || relativePath.contains(':')) return false
    if (relativePath.any { it in '\u0000'..'\u001F' || it == '\u007F' }) return false
    return relativePath.split('/').none { it == ".." || it == "." }
}

private fun containedParentPath(
    entryPath: String,
    storageRoots: List<StorageRoot>,
    workspaceRootPath: String
): String {
    val owningRootPath = findOwningStorageRoot(entryPath, storageRoots)
        ?.rootPath
        ?.takeIf { it.isNotBlank() }
        ?: workspaceRootPath
    val root = runCatching { File(owningRootPath).canonicalPath }.getOrDefault(owningRootPath)
    val parent = runCatching { File(entryPath).parentFile?.canonicalPath }.getOrNull() ?: return root
    return if (parent == root || parent.startsWith(root + File.separator)) parent else root
}

private fun formatRelativeParentLabel(
    entryPath: String,
    storageRoots: List<StorageRoot>,
    workspaceRootPath: String,
    fallbackRootLabel: String
): String {
    val owningRoot = findOwningStorageRoot(entryPath, storageRoots)
    val effectiveRootPath = owningRoot?.rootPath?.takeIf { it.isNotBlank() } ?: workspaceRootPath
    val effectiveRootLabel = owningRoot?.label?.takeIf { it.isNotBlank() } ?: fallbackRootLabel
    val root = effectiveRootPath.trimEnd('/', File.separatorChar)
    val parent = File(entryPath).parent?.trimEnd('/', File.separatorChar) ?: return effectiveRootLabel
    return when {
        parent == root -> effectiveRootLabel
        parent.startsWith(root + File.separator) -> "$effectiveRootLabel/${parent.removePrefix(root + File.separator)}"
        else -> effectiveRootLabel
    }
}
