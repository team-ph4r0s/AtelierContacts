package team.pharos.contacts.ui

import android.Manifest
import android.app.Activity
import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.core.app.ActivityCompat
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
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.common.SupportLinks
import team.pharos.common.runCatchingCancellable
import team.pharos.contacts.BuildConfig
import team.pharos.contacts.R
import team.pharos.contacts.core.VCardSerializer
import team.pharos.contacts.data.ContactActionsHelper
import team.pharos.contacts.data.ContactsSyncController
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosStateOverlayHost
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosInteropRouter
import team.pharos.sync.SyncState
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.ui.SyncSetupUiState
import team.pharos.sync.ui.SyncStrings
import team.pharos.sync.ui.WebDavDialog
import team.pharos.sync.ui.WebDavTestState
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val PERMISSION_PREFS_NAME = "pharos_contacts_permissions"
private const val KEY_CONTACTS_PERMISSION_REQUESTED = "contacts_permission_requested"
private const val VAULT_ACTION_EXPORT = "EXPORT"
private const val VAULT_ACTION_IMPORT = "IMPORT"
private const val PHAROS_CONTACTS_REPO_NAME = "PharosContacts"
private const val PHAROS_CONTACTS_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosContacts/releases"
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosContacts/"

private val CONTACTS_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.WRITE_CONTACTS
)

private data class EditorOverlayState(
    val sessionKey: Long,
    val initialContact: ContactRecord?
)

private fun tabFromId(id: String): PharosContactsTab =
    PharosContactsTab.entries.firstOrNull { it.name == id } ?: PharosContactsTab.CONTACTS

private fun navLocalized(ru: String, en: String): String =
    if (Locale.getDefault().language == "ru") ru else en

internal fun isContactsEmptyStateCtaVisible(
    selectedTab: PharosContactsTab,
    permissionStatus: ContactsPermissionStatus,
    totalContactsCount: Int,
    isLoading: Boolean,
    hasError: Boolean = false
): Boolean =
    selectedTab == PharosContactsTab.CONTACTS &&
        permissionStatus == ContactsPermissionStatus.GRANTED &&
        !isLoading &&
        !hasError &&
        totalContactsCount <= 0

internal fun shouldShowContactsFab(
    selectedTab: PharosContactsTab,
    permissionStatus: ContactsPermissionStatus,
    isMultiSelectActive: Boolean,
    totalContactsCount: Int,
    isLoading: Boolean,
    hasError: Boolean = false
): Boolean {
    if (selectedTab != PharosContactsTab.CONTACTS) return false
    if (permissionStatus != ContactsPermissionStatus.GRANTED) return false
    if (isMultiSelectActive) return false
    if (hasError) return false
    val emptyStateCtaVisible = isContactsEmptyStateCtaVisible(
        selectedTab = selectedTab,
        permissionStatus = permissionStatus,
        totalContactsCount = totalContactsCount,
        isLoading = isLoading,
        hasError = hasError
    )
    val loadingEmptyList = isLoading && totalContactsCount <= 0
    return !emptyStateCtaVisible && !loadingEmptyList
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosContactsApp(
    viewModel: ContactsViewModel,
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
    val haptics = rememberPharosHaptics()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val blockedNumbers by viewModel.blockedNumbers.collectAsStateWithLifecycle()
    val duplicateClusters by viewModel.duplicateClusters.collectAsStateWithLifecycle()
    val trashedContacts by viewModel.trashedContacts.collectAsStateWithLifecycle()
    val undoHistory by viewModel.undoHistory.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val backupStatusMessage by viewModel.backupStatusMessage.collectAsStateWithLifecycle()
    val simReadResult by viewModel.simReadResult.collectAsStateWithLifecycle()
    val isSimLoading by viewModel.isSimLoading.collectAsStateWithLifecycle()
    val showSupportBanner by viewModel.showSupportBanner.collectAsStateWithLifecycle()

    val permissionPrefs = remember(appContext) {
        appContext.getSharedPreferences(PERMISSION_PREFS_NAME, Context.MODE_PRIVATE)
    }
    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_CONTACTS_REPO_NAME,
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
    var hasRequestedPermission by rememberSaveable {
        mutableStateOf(permissionPrefs.getBoolean(KEY_CONTACTS_PERMISSION_REQUESTED, false))
    }

    val selectedTab = uiState.activeTab
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var showSimImportSheet by rememberSaveable { mutableStateOf(false) }
    var detailContactId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingOpenContactTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var editingContactId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingContact by remember { mutableStateOf<ContactRecord?>(null) }
    var editorPrefillContact by remember { mutableStateOf<ContactRecord?>(null) }
    var isCreatingContact by rememberSaveable { mutableStateOf(false) }
    var editorSessionKey by rememberSaveable { mutableLongStateOf(0L) }
    var canWriteContacts by remember {
        mutableStateOf(hasWriteContactsPermission(context))
    }
    var showQrContactId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showQrForContact by remember { mutableStateOf<ContactRecord?>(null) }
    var createNoteForContact by remember { mutableStateOf<ContactRecord?>(null) }
    var ringtoneTargetContactId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showDuplicates by rememberSaveable { mutableStateOf(false) }
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var showTransferHub by rememberSaveable { mutableStateOf(false) }
    var showVaultBackup by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showWebDavDialog by rememberSaveable { mutableStateOf(false) }
    var webDavTestState by remember { mutableStateOf<WebDavTestState>(WebDavTestState.Idle) }
    var showSyncPassphraseDialog by rememberSaveable { mutableStateOf(false) }
    var pendingVaultDialogAction by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportSelectedIds by rememberSaveable { mutableStateOf<LongArray?>(null) }
    var pendingExportSelectedUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingVaultExportPassphrase by remember { mutableStateOf<CharArray?>(null) }
    var pendingVaultImportPassphrase by remember { mutableStateOf<CharArray?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pendingVaultExportPassphrase?.fill('\u0000')
            pendingVaultExportPassphrase = null
            pendingVaultImportPassphrase?.fill('\u0000')
            pendingVaultImportPassphrase = null
        }
    }

    val detailContact = remember(detailContactId, uiState.allContacts) {
        detailContactId?.let { targetId ->
            uiState.allContacts.firstOrNull { it.id == targetId }
        }
    }
    val activeEditingContact = remember(editingContact, editingContactId, uiState.allContacts) {
        editingContact
            ?: editingContactId?.let { targetId ->
                uiState.allContacts.firstOrNull { it.id == targetId }
            }
    }
    val isEditorOpen = isCreatingContact || editingContactId != null
    val editorOverlayState = if (isEditorOpen && (isCreatingContact || activeEditingContact != null)) {
        EditorOverlayState(
            sessionKey = editorSessionKey,
            initialContact = if (isCreatingContact) editorPrefillContact else activeEditingContact
        )
    } else {
        null
    }

    val latestHasRequested by rememberUpdatedState(hasRequestedPermission)
    val latestAllContacts by rememberUpdatedState(uiState.allContacts)
    val latestSelectedIds by rememberUpdatedState(uiState.selectedIds)
    val latestCanUndo by rememberUpdatedState(uiState.canUndo)
    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)
    val refreshPermissionStatus = remember(context, viewModel) {
        { requested: Boolean ->
            val status = resolveContactsPermissionStatus(context, requested)
            canWriteContacts = hasWriteContactsPermission(context)
            viewModel.onPermissionStatusChanged(status)
        }
    }

    val showNotice: (String) -> Unit = { message ->
        scope.launch {
            snackbarHostState.showSnackbar(
                message = message,
                actionLabel = null,
                duration = SnackbarDuration.Short
            )
        }
    }

    val openCreateContactEditor: () -> Unit = {
        haptics.tick()
        pendingOpenContactTarget = null
        editorSessionKey += 1L
        editorPrefillContact = null
        editingContactId = null
        editingContact = null
        isCreatingContact = true
    }

    val clearAllOverlays = {
        showDeleteDialog = false
        showAboutSheet = false
        showSimImportSheet = false
        showQrContactId = null
        showQrForContact = null
        createNoteForContact = null
        ringtoneTargetContactId = null
        showDuplicates = false
        showTrash = false
        showTransferHub = false
        showVaultBackup = false
        showCloudSync = false
        showAuditLog = false
        showHelpGuide = false
        showWebDavDialog = false
        webDavTestState = WebDavTestState.Idle
        showSyncPassphraseDialog = false
        pendingVaultDialogAction = null
        pendingExportSelectedIds = null
        pendingExportSelectedUri = null
        pendingVaultExportPassphrase?.fill('\u0000')
        pendingVaultExportPassphrase = null
        pendingVaultImportPassphrase?.fill('\u0000')
        pendingVaultImportPassphrase = null
        pendingUpdateRelease = null
        detailContactId = null
        editingContactId = null
        editingContact = null
        editorPrefillContact = null
        isCreatingContact = false
        viewModel.clearSelection()
    }

    val calendarPermissionDeniedMsg = stringResource(R.string.birthdays_sync_unavailable)
    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.syncBirthdaysToCalendar()
        } else {
            showNotice(calendarPermissionDeniedMsg)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        hasRequestedPermission = true
        permissionPrefs.edit { putBoolean(KEY_CONTACTS_PERMISSION_REQUESTED, true) }
        refreshPermissionStatus(true)
        viewModel.ensureContactsObserverRegistered()
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val targetId = ringtoneTargetContactId
        ringtoneTargetContactId = null
        val target = targetId?.let { id -> latestAllContacts.firstOrNull { it.id == id } }
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            val pickedUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            viewModel.setContactRingtone(target, pickedUri?.toString())
        }
    }

    val exportVCardLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/vcard")
    ) { uri ->
        if (uri != null) {
            viewModel.exportVCardToUri(uri)
        }
    }

    val vCardExportedLabel = stringResource(R.string.vcard_exported)
    val vCardExportFailedMsg = navLocalized(
        "Не удалось экспортировать выбранные контакты",
        "Failed to export selected contacts"
    )
    val noSelectedContactsMsg = navLocalized(
        "Выберите контакты для экспорта",
        "Select contacts to export"
    )
    val vaultPassphraseReenterMsg = navLocalized(
        "Повторите ввод парольной фразы для сохранения или восстановления копии",
        "Re-enter the passphrase to continue with the backup file"
    )

    val exportSelectedVCardLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri ->
        val targetIds = pendingExportSelectedIds?.toSet() ?: latestSelectedIds
        pendingExportSelectedIds = null
        if (uri == null) {
            pendingExportSelectedUri = null
            return@rememberLauncherForActivityResult
        }
        val contactsToExport = latestAllContacts.filter { it.id in targetIds }
        if (contactsToExport.isEmpty()) {
            pendingExportSelectedUri = null
            showNotice(noSelectedContactsMsg)
            return@rememberLauncherForActivityResult
        }
        pendingExportSelectedUri = uri.toString()
        val resolver = context.applicationContext.contentResolver
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        writeVCardSelectionToUri(resolver, uri, contactsToExport)
                    }
                }
            } finally {
                pendingExportSelectedUri = null
            }
            result.onSuccess { count ->
                viewModel.clearSelection()
                showNotice("$vCardExportedLabel ($count)")
            }.onFailure {
                showNotice(vCardExportFailedMsg)
            }
        }
    }

    val importVCardLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importVCardFromUri(uri)
        }
    }

    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val passphrase = pendingVaultExportPassphrase
        pendingVaultExportPassphrase = null
        if (uri != null && passphrase != null) {
            try {
                viewModel.exportVaultToUri(uri, passphrase)
            } finally {
                passphrase.fill('\u0000')
            }
        } else {
            passphrase?.fill('\u0000')
            if (uri != null) {
                showNotice(vaultPassphraseReenterMsg)
            }
        }
    }

    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val passphrase = pendingVaultImportPassphrase
        pendingVaultImportPassphrase = null
        if (uri != null && passphrase != null) {
            try {
                viewModel.importVaultFromUri(uri, passphrase)
            } finally {
                passphrase.fill('\u0000')
            }
        } else {
            passphrase?.fill('\u0000')
            if (uri != null) {
                showNotice(vaultPassphraseReenterMsg)
            }
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.saveSafFolder(uri)
        }
    }

    val requestExportSelectedVcf = {
        val ids = uiState.selectedIds.toLongArray()
        if (ids.isEmpty()) {
            showNotice(noSelectedContactsMsg)
        } else {
            pendingExportSelectedIds = ids
            pendingExportSelectedUri = null
            exportSelectedVCardLauncher.launch("pharos-contacts-selected.vcf")
        }
    }

    BackHandler(enabled = isEditorOpen) {
        editingContactId = null
        editingContact = null
        editorPrefillContact = null
        isCreatingContact = false
    }

    BackHandler(enabled = !isEditorOpen && detailContact != null && showQrContactId == null && showQrForContact == null) {
        detailContactId = null
    }

    BackHandler(enabled = !isEditorOpen && detailContact == null && showAuditLog) {
        showAuditLog = false
    }

    BackHandler(enabled = !isEditorOpen && detailContact == null && !showAuditLog && showCloudSync) {
        showCloudSync = false
    }

    BackHandler(
        enabled = !isEditorOpen && detailContact == null && !showAuditLog && !showCloudSync && showVaultBackup
    ) {
        showVaultBackup = false
    }

    BackHandler(
        enabled = !isEditorOpen && detailContact == null && !showAuditLog && !showCloudSync &&
            !showVaultBackup && showTransferHub
    ) {
        showTransferHub = false
    }

    BackHandler(
        enabled = !isEditorOpen && detailContact == null && !showAuditLog && !showCloudSync &&
            !showVaultBackup && !showTransferHub && showTrash
    ) {
        showTrash = false
    }

    BackHandler(
        enabled = !isEditorOpen && detailContact == null && !showAuditLog && !showCloudSync &&
            !showVaultBackup && !showTransferHub && !showTrash && showDuplicates
    ) {
        showDuplicates = false
    }

    BackHandler(
        enabled = !isEditorOpen && detailContact == null && !showAuditLog && !showCloudSync &&
            !showVaultBackup && !showTransferHub && !showTrash && !showDuplicates && showHelpGuide
    ) {
        showHelpGuide = false
    }

    BackHandler(
        enabled = !isEditorOpen && detailContact == null && !showAuditLog && !showCloudSync &&
            !showVaultBackup && !showTransferHub && !showTrash && !showDuplicates &&
            !showHelpGuide && selectedTab == PharosContactsTab.CONTACTS && uiState.isMultiSelectActive
    ) {
        viewModel.clearSelection()
    }

    val copiedMsg = stringResource(R.string.copied_to_clipboard)
    val calendarNotInstalledMsg = stringResource(R.string.interop_calendar_not_installed)
    val dialerNotInstalledMsg = stringResource(R.string.interop_dialer_not_installed)
    val filesNotInstalledMsg = stringResource(R.string.interop_files_not_installed)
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
        refreshPermissionStatus(latestHasRequested)
        viewModel.ensureContactsObserverRegistered()
    }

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

    LaunchedEffect(deepLinkEvent?.id) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        clearAllOverlays()
        pendingOpenContactTarget = null
        viewModel.selectTab(PharosContactsTab.CONTACTS)
        when (val link = event.link) {
            is PharosDeepLink.CreateContact -> {
                val cleanName = link.name?.trim().orEmpty()
                val cleanPhone = link.phone?.trim()?.takeIf { it.isNotEmpty() }
                val prefill = if (cleanName.isNotEmpty() || cleanPhone != null) {
                    ContactRecord(
                        id = 0L,
                        displayName = cleanName,
                        phones = if (cleanPhone != null) listOf(cleanPhone) else emptyList(),
                        phoneEntries = if (cleanPhone != null) {
                            listOf(
                                PhoneEntry(
                                    number = cleanPhone,
                                    type = ContactFieldType.MOBILE,
                                    isPrimary = true
                                )
                            )
                        } else {
                            emptyList()
                        }
                    )
                } else {
                    null
                }
                editorSessionKey += 1L
                editorPrefillContact = prefill
                editingContactId = null
                editingContact = null
                isCreatingContact = true
            }

            is PharosDeepLink.OpenContact -> {
                val target = link.contactLookupOrId?.trim()?.takeIf { it.isNotEmpty() }
                if (target != null) {
                    val match = findContactByLookupOrId(latestAllContacts, target)
                    if (match != null) {
                        detailContactId = match.id
                    } else {
                        pendingOpenContactTarget = target
                    }
                }
            }

            else -> Unit
        }
        latestOnDeepLinkConsumed(event.id)
    }

    LaunchedEffect(pendingOpenContactTarget, uiState.allContacts, uiState.isLoading, uiState.permissionStatus) {
        val target = pendingOpenContactTarget ?: return@LaunchedEffect
        val match = findContactByLookupOrId(uiState.allContacts, target)
        if (match != null) {
            detailContactId = match.id
            pendingOpenContactTarget = null
        } else if (
            uiState.permissionStatus == ContactsPermissionStatus.GRANTED &&
            !uiState.isLoading &&
            uiState.allContacts.isNotEmpty()
        ) {
            pendingOpenContactTarget = null
        }
    }

    DisposableEffect(lifecycleOwner, viewModel, refreshPermissionStatus) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissionStatus(latestHasRequested)
                viewModel.ensureContactsObserverRegistered()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val undoLabel = stringResource(R.string.action_undo)
    val shortcutRequestedMsg = stringResource(R.string.contact_shortcut_requested)
    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val writePermissionRequiredMsg = stringResource(R.string.permission_denied_retry_desc)

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        val isUndoable = uiState.snackbarIsUndoable && latestCanUndo
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (isUndoable) undoLabel else null,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && isUndoable && latestCanUndo) {
            viewModel.undoLastAction()
        }
        viewModel.clearSnackbar()
    }

    val tabContactsLabel = stringResource(R.string.tab_contacts)
    val tabHygieneLabel = stringResource(R.string.tab_hygiene)
    val tabBirthdaysLabel = stringResource(R.string.tab_birthdays)
    val tabSettingsLabel = stringResource(R.string.tab_settings)
    val hygieneBadgeCount = uiState.hygieneAttentionCount + uiState.duplicateClusterCount
    val birthdayBadgeCount = uiState.birthdayCount
    val navItems = remember(
        tabContactsLabel,
        tabHygieneLabel,
        tabBirthdaysLabel,
        tabSettingsLabel,
        hygieneBadgeCount,
        birthdayBadgeCount
    ) {
        listOf(
            PharosNavItem(
                id = PharosContactsTab.CONTACTS.name,
                label = tabContactsLabel,
                icon = Icons.Rounded.Contacts
            ),
            PharosNavItem(
                id = PharosContactsTab.HYGIENE.name,
                label = tabHygieneLabel,
                icon = Icons.Rounded.CleaningServices,
                badgeCount = hygieneBadgeCount
            ),
            PharosNavItem(
                id = PharosContactsTab.BIRTHDAYS.name,
                label = tabBirthdaysLabel,
                icon = Icons.Rounded.Cake,
                badgeCount = birthdayBadgeCount
            ),
            PharosNavItem(
                id = PharosContactsTab.SETTINGS.name,
                label = tabSettingsLabel,
                icon = Icons.Rounded.Settings
            )
        )
    }

    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )
    val isPermissionGranted = uiState.permissionStatus == ContactsPermissionStatus.GRANTED
    val showContactsSubtitle = isPermissionGranted && !uiState.isLoading
    val showEmptyStateCta = isContactsEmptyStateCtaVisible(
        selectedTab = selectedTab,
        permissionStatus = uiState.permissionStatus,
        totalContactsCount = uiState.allContacts.size,
        isLoading = uiState.isLoading,
        hasError = uiState.errorMessage != null
    )
    val showContactsFab = shouldShowContactsFab(
        selectedTab = selectedTab,
        permissionStatus = uiState.permissionStatus,
        isMultiSelectActive = uiState.isMultiSelectActive,
        totalContactsCount = uiState.allContacts.size,
        isLoading = uiState.isLoading,
        hasError = uiState.errorMessage != null
    )

    val hasOverlayScreen = detailContact != null ||
        isEditorOpen ||
        showDuplicates ||
        showTrash ||
        showTransferHub ||
        showVaultBackup ||
        showCloudSync ||
        showAuditLog ||
        showHelpGuide

    Box(modifier = Modifier.fillMaxSize()) {
        PharosScaffold(
            topBar = {
                PharosContactsTopBar(
                    selectedTab = selectedTab,
                    uiState = uiState,
                    showContactsSubtitle = showContactsSubtitle,
                    showEmptyAddContactAction = showEmptyStateCta,
                    onAddContact = openCreateContactEditor,
                    onClearSelection = { viewModel.clearSelection() },
                    onSelectAll = { viewModel.selectAllVisible() },
                    onFavoriteSelected = {
                        val allFavorite = uiState.allContacts
                            .filter { it.id in uiState.selectedIds }
                            .let { list -> list.isNotEmpty() && list.all { it.favorite } }
                        haptics.confirm()
                        viewModel.setSelectedFavorite(!allFavorite)
                    },
                    onRequestDeleteSelected = { showDeleteDialog = true },
                    onToggleSortByLastName = {
                        haptics.tick()
                        viewModel.toggleSortByLastName()
                    }
                )
            },
            floatingActionButton = {
                if (showContactsFab) {
                    FloatingActionButton(
                        onClick = openCreateContactEditor,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PersonAdd,
                            contentDescription = stringResource(R.string.action_add_contact)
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
            selectedNavId = selectedTab.name,
            onNavSelect = { nextId ->
                val nextTab = tabFromId(nextId)
                if (nextTab != selectedTab) {
                    haptics.tick()
                    pendingOpenContactTarget = null
                    viewModel.selectTab(nextTab)
                }
            }
        ) { innerPadding ->
            PharosTabContainer(
                selectedTab = selectedTab,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) { tab ->
                when (tab) {
                    PharosContactsTab.CONTACTS -> {
                        if (!isPermissionGranted) {
                            ContactsPermissionScreen(
                                status = uiState.permissionStatus,
                                onRequestPermission = { permissionLauncher.launch(CONTACTS_PERMISSIONS) },
                                onOpenAppSettings = { openAppSettings(context) }
                            )
                        } else {
                            ContactsListScreen(
                                uiState = uiState,
                                onSearchQueryChange = viewModel::onSearchQueryChange,
                                onSelectFilter = viewModel::selectFilter,
                                onContactClick = { contact ->
                                    if (uiState.isMultiSelectActive) {
                                        viewModel.toggleSelection(contact.id)
                                    } else {
                                        pendingOpenContactTarget = null
                                        detailContactId = contact.id
                                    }
                                },
                                onToggleSelection = { contactId ->
                                    haptics.confirm()
                                    viewModel.toggleSelection(contactId)
                                },
                                onCallClick = { phone -> ContactActionsHelper.dial(context, phone) },
                                onSmsClick = { phone -> ContactActionsHelper.sendSms(context, phone) },
                                onToggleFavorite = { contact ->
                                    haptics.tick()
                                    viewModel.toggleFavorite(contact)
                                },
                                onRefresh = { viewModel.refreshContacts() },
                                onOpenTransferHub = { showTransferHub = true },
                                onExportSelectedVcf = requestExportSelectedVcf
                            )
                        }
                    }

                    PharosContactsTab.HYGIENE -> {
                        HygieneScreen(
                            contacts = uiState.allContacts,
                            duplicateClusterCount = uiState.duplicateClusterCount,
                            trashCount = trashedContacts.size,
                            undoCount = undoHistory.size,
                            onOpenDuplicates = { showDuplicates = true },
                            onOpenTrash = { showTrash = true },
                            onOpenContact = { contact -> detailContactId = contact.id },
                            onApplyPhoneFormatFixes = viewModel::applyPhoneFormatFixes,
                            onApplyNameSuggestions = viewModel::applyNameSuggestions,
                            onApplySinglePhoneFix = { contact -> viewModel.applyPhoneFormatFixes(listOf(contact)) },
                            onApplySingleNameFix = { contact -> viewModel.applyNameSuggestions(listOf(contact)) }
                        )
                    }

                    PharosContactsTab.BIRTHDAYS -> {
                        BirthdaysScreen(
                            contacts = uiState.allContacts,
                            onContactClick = { contact -> detailContactId = contact.id },
                            onCallClick = { phone -> ContactActionsHelper.dial(context, phone) },
                            onSmsClick = { phone -> ContactActionsHelper.sendSms(context, phone) },
                            onSyncToCalendar = {
                                val hasWriteCalendar = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.WRITE_CALENDAR
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasWriteCalendar) {
                                    viewModel.syncBirthdaysToCalendar()
                                } else {
                                    calendarPermissionLauncher.launch(Manifest.permission.WRITE_CALENDAR)
                                }
                            }
                        )
                    }

                    PharosContactsTab.SETTINGS -> {
                        ContactsSettingsScreen(
                            editionLabel = editionLabel,
                            versionName = BuildConfig.VERSION_NAME,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            dynamicColor = dynamicColor,
                            onDynamicColorChange = onDynamicColorChange,
                            hapticsEnabled = hapticsEnabled,
                            onHapticsEnabledChange = onHapticsEnabledChange,
                            screenProtectionEnabled = screenProtectionEnabled,
                            onScreenProtectionChange = onScreenProtectionChange,
                            sortByLastName = uiState.sortByLastName,
                            onToggleSortByLastName = {
                                haptics.tick()
                                viewModel.toggleSortByLastName()
                            },
                            accounts = uiState.accounts,
                            selectedAccountKey = uiState.selectedAccountKey,
                            onSelectAccountFilter = { accountKey ->
                                if (accountKey == null) {
                                    viewModel.selectFilter(ContactFilter.ALL)
                                } else {
                                    viewModel.selectFilter(ContactFilter.ACCOUNT, accountKey = accountKey)
                                }
                            },
                            onOpenSimImport = {
                                showSimImportSheet = true
                                viewModel.loadSimContacts()
                            },
                            onOpenBackupSync = { showVaultBackup = true },
                            onOpenTransferHub = { showTransferHub = true },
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
                                if (!openExternalUrl(context, PHAROS_CONTACTS_RELEASES_URL)) {
                                    ContactActionsHelper.copyToClipboard(
                                        context,
                                        PHAROS_CONTACTS_RELEASES_URL,
                                        PHAROS_CONTACTS_RELEASES_URL
                                    )
                                    showNotice(copiedMsg)
                                }
                            },
                            onOpenSupportUrl = {
                                if (!openExternalUrl(context, SupportLinks.DONATION_URL)) {
                                    ContactActionsHelper.copyToClipboard(
                                        context,
                                        SupportLinks.DONATION_URL,
                                        SupportLinks.DONATION_URL
                                    )
                                    showNotice(copiedMsg)
                                }
                            },
                            onOpenAbout = { showAboutSheet = true },
                            showSupportBanner = showSupportBanner,
                            onSupportBannerLater = viewModel::onSupportBannerLater,
                            onSupportBannerDismissForever = viewModel::onSupportBannerDismissForever
                        )
                    }
                }
            }
        }

        PharosOverlayHost(visible = showDuplicates) {
            DuplicatesScreen(
                clusters = duplicateClusters,
                onBack = { showDuplicates = false },
                onMergeCluster = viewModel::mergeDuplicateCluster
            )
        }

        PharosOverlayHost(visible = showTrash) {
            TrashAndUndoScreen(
                trashedItems = trashedContacts,
                undoHistory = undoHistory,
                onBack = { showTrash = false },
                onRestoreTrash = viewModel::restoreTrashedContact,
                onPurgeTrashItem = viewModel::purgeTrashItem,
                onEmptyTrash = viewModel::emptyTrash,
                onUndoLatest = viewModel::undoLastAction
            )
        }

        PharosOverlayHost(visible = showTransferHub) {
            val offlineSyncDisabledMsg = navLocalized(
                "Сетевая синхронизация отключена в офлайн-версии. Используйте локальные файлы.",
                "Network sync is disabled in the offline edition. Use local backup files."
            )
            val syncStatusSummary = remember(syncSetupState, isOfflineFlavor) {
                buildSyncStatusSummary(syncSetupState, isOfflineFlavor)
            }
            TransferHubScreen(
                contactCount = uiState.allContacts.size,
                isBusy = isBackupBusy || isSimLoading,
                isOfflineEdition = isOfflineFlavor,
                lastStatusMessage = backupStatusMessage,
                syncStatusSummary = syncStatusSummary,
                onBack = { showTransferHub = false },
                onImportSim = {
                    showSimImportSheet = true
                    viewModel.loadSimContacts()
                },
                onImportVcf = {
                    importVCardLauncher.launch(arrayOf("*/*"))
                },
                onExportVcf = {
                    exportVCardLauncher.launch("pharos-contacts.vcf")
                },
                onExportVault = {
                    pendingVaultDialogAction = VAULT_ACTION_EXPORT
                },
                onRestoreVault = {
                    pendingVaultDialogAction = VAULT_ACTION_IMPORT
                },
                onOpenSyncSetup = {
                    if (isOfflineFlavor) {
                        showNotice(offlineSyncDisabledMsg)
                    } else {
                        viewModel.refreshSyncSetupState()
                        showCloudSync = true
                    }
                },
                onOpenPharosFiles = {
                    if (!PharosInteropRouter.openFilesPath(context)) {
                        showNotice(filesNotInstalledMsg)
                    }
                }
            )
        }

        PharosOverlayHost(visible = showVaultBackup) {
            VaultBackupScreen(
                contactCount = uiState.allContacts.size,
                isOfflineFlavor = isOfflineFlavor,
                isBusy = isBackupBusy,
                statusMessage = backupStatusMessage,
                onBack = { showVaultBackup = false },
                onExportVault = { passphrase ->
                    pendingVaultExportPassphrase?.fill('\u0000')
                    pendingVaultExportPassphrase = passphrase.copyOf()
                    passphrase.fill('\u0000')
                    exportVaultLauncher.launch("pharos-contacts.phvault")
                },
                onImportVault = { passphrase ->
                    pendingVaultImportPassphrase?.fill('\u0000')
                    pendingVaultImportPassphrase = passphrase.copyOf()
                    passphrase.fill('\u0000')
                    importVaultLauncher.launch(arrayOf("*/*"))
                },
                onExportVCard = {
                    exportVCardLauncher.launch("pharos-contacts.vcf")
                },
                onImportVCard = {
                    importVCardLauncher.launch(arrayOf("*/*"))
                },
                onOpenCloudSync = {
                    viewModel.refreshSyncSetupState()
                    showCloudSync = true
                },
                onOpenAuditLog = { showAuditLog = true },
                onOpenPharosFiles = {
                    if (!PharosInteropRouter.openFilesPath(context)) {
                        showNotice(filesNotInstalledMsg)
                    }
                }
            )
        }

        PharosOverlayHost(visible = showCloudSync) {
            SyncSetupScreen(
                state = syncSetupState,
                onBack = { showCloudSync = false },
                onConnectGoogleDrive = {
                    if (!viewModel.syncController.isGoogleDriveOAuthConfigured) {
                        viewModel.showOAuthNotConfiguredMessage()
                    }
                },
                onConnectYandexDisk = {
                    if (!viewModel.syncController.isYandexDiskOAuthConfigured) {
                        viewModel.showOAuthNotConfiguredMessage()
                    }
                },
                onOpenWebDavSetup = {
                    webDavTestState = WebDavTestState.Idle
                    showWebDavDialog = true
                },
                onPickSafFolder = { safFolderLauncher.launch(null) },
                onDisconnect = viewModel::disconnectSync,
                onSyncNow = {
                    if (viewModel.syncController.getSavedSafFolderUri() == null) {
                        safFolderLauncher.launch(null)
                    } else {
                        showSyncPassphraseDialog = true
                    }
                },
                onSetupPassphrase = { showSyncPassphraseDialog = true },
                onToggleWifiOnly = viewModel::toggleWifiOnly,
                onToggleChargingOnly = viewModel::toggleChargingOnly,
                onOpenConflicts = {},
                onOpenAuditLog = { showAuditLog = true }
            )
        }

        PharosOverlayHost(visible = showAuditLog) {
            NetworkAuditLogScreen(
                entries = auditEntries,
                onBack = { showAuditLog = false },
                onClearLog = viewModel::clearAuditLog
            )
        }

        PharosOverlayHost(visible = showHelpGuide) {
            ContactsHelpGuideScreen(
                onBack = { showHelpGuide = false }
            )
        }

        PharosStateOverlayHost(
            targetState = detailContact,
            contentKey = { it?.id }
        ) { activeDetailContact ->
            val isBlocked = remember(activeDetailContact, blockedNumbers) {
                activeDetailContact.effectivePhones().any { entry ->
                    val normalized = PhoneNormalizer.normalize(entry.number) ?: entry.number.trim()
                    normalized.isNotEmpty() && normalized in blockedNumbers
                }
            }
            ContactDetailScreen(
                contact = activeDetailContact,
                isBlocked = isBlocked,
                onBack = { detailContactId = null },
                onEdit = {
                    editorSessionKey += 1L
                    editorPrefillContact = null
                    isCreatingContact = false
                    editingContactId = activeDetailContact.id
                    editingContact = activeDetailContact
                },
                onCall = { phone -> ContactActionsHelper.dial(context, phone) },
                onSms = { phone -> ContactActionsHelper.sendSms(context, phone) },
                onEmail = { email -> ContactActionsHelper.sendEmail(context, email) },
                onOpenMap = { address -> ContactActionsHelper.openMaps(context, address) },
                onOpenWebsite = { url -> ContactActionsHelper.openWebsite(context, url) },
                onCopy = { label, value ->
                    ContactActionsHelper.copyToClipboard(context, label, value)
                    showNotice(copiedMsg)
                },
                onToggleFavorite = { viewModel.toggleFavorite(activeDetailContact) },
                onShowQr = {
                    showQrContactId = activeDetailContact.id
                    showQrForContact = activeDetailContact
                },
                onShareVCard = {
                    val vCardText = runCatching {
                        String(VCardSerializer.serialize(listOf(activeDetailContact)), Charsets.UTF_8)
                    }.getOrNull()
                    if (vCardText != null) {
                        ContactActionsHelper.shareVCard(context, activeDetailContact, vCardText)
                    }
                },
                onShareText = { ContactActionsHelper.shareText(context, activeDetailContact) },
                onPinShortcut = {
                    if (ContactActionsHelper.pinContactShortcut(context, activeDetailContact)) {
                        showNotice(shortcutRequestedMsg)
                    }
                },
                onPickRingtone = {
                    ringtoneTargetContactId = activeDetailContact.id
                    runCatching {
                        ringtoneLauncher.launch(
                            ContactActionsHelper.createRingtonePickerIntent(activeDetailContact.ringtoneUri)
                        )
                    }.onFailure {
                        ringtoneTargetContactId = null
                    }
                },
                onToggleBlock = { viewModel.toggleBlockContact(activeDetailContact) },
                onDeleteToTrash = {
                    viewModel.deleteContactToTrash(activeDetailContact)
                    detailContactId = null
                },
                onCreateNote = {
                    createNoteForContact = activeDetailContact
                },
                onCreateCalendarEvent = {
                    val eventTitle = activeDetailContact.displayName.trim().ifBlank { unnamedLabel }
                    val opened = PharosInteropRouter.createCalendarEvent(
                        context = context,
                        title = eventTitle,
                        epochDay = LocalDate.now().toEpochDay()
                    )
                    if (!opened) {
                        showNotice(calendarNotInstalledMsg)
                    }
                },
                onOpenCallRecordings = { primaryPhone ->
                    val cleanedPhone = primaryPhone.trim()
                    val opened = if (cleanedPhone.isNotEmpty()) {
                        try {
                            PharosInteropRouter.open(
                                context = context,
                                link = PharosDeepLink.OpenRecordings(filterPhone = cleanedPhone)
                            )
                        } catch (_: IllegalArgumentException) {
                            false
                        }
                    } else {
                        false
                    }
                    if (!opened) {
                        showNotice(dialerNotInstalledMsg)
                    }
                }
            )
        }

        PharosStateOverlayHost(
            targetState = editorOverlayState,
            contentKey = { it?.sessionKey }
        ) { editorState ->
            val availableGroups = remember(uiState.groups) {
                uiState.groups.map { it.title.trim() }.filter(String::isNotEmpty).distinct().sorted()
            }
            ContactEditorScreen(
                initialContact = editorState.initialContact,
                sessionKey = editorState.sessionKey,
                availableGroups = availableGroups,
                canWriteContacts = canWriteContacts,
                onRequestWritePermission = {
                    showNotice(writePermissionRequiredMsg)
                    permissionLauncher.launch(arrayOf(Manifest.permission.WRITE_CONTACTS))
                },
                onSave = { contact, photoBytes, removePhoto ->
                    editingContactId = null
                    editingContact = null
                    editorPrefillContact = null
                    isCreatingContact = false
                    if (removePhoto && contact.id > 0L && hasWriteContactsPermission(context)) {
                        val resolver = context.applicationContext.contentResolver
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                deleteContactPhoto(resolver, contact)
                            }
                            viewModel.saveContact(contact, photoBytes)
                        }
                    } else {
                        viewModel.saveContact(contact, photoBytes)
                    }
                },
                onCancel = {
                    editingContactId = null
                    editingContact = null
                    editorPrefillContact = null
                    isCreatingContact = false
                }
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

    if (showDeleteDialog) {
        val selectedCount = uiState.selectedIds.size
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(text = stringResource(R.string.delete_selected_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.delete_selected_count,
                            selectedCount,
                            selectedCount
                        )
                    )
                    Text(
                        text = stringResource(R.string.delete_selected_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        haptics.warning()
                        viewModel.deleteSelectedToTrash()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }

    val activeQrContact = showQrForContact?.let { current ->
        uiState.allContacts.firstOrNull { it.id == current.id } ?: current
    } ?: showQrContactId?.let { targetId ->
        uiState.allContacts.firstOrNull { it.id == targetId }
    }
    if (activeQrContact != null) {
        val qrPayload = remember(activeQrContact) {
            ContactActionsHelper.buildCompactQrVCard(activeQrContact)
        }
        val qrName = activeQrContact.displayName.ifBlank { unnamedLabel }
        ModalBottomSheet(
            onDismissRequest = {
                showQrContactId = null
                showQrForContact = null
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            QrContactSheetContent(
                contactName = qrName,
                vCardPayload = qrPayload,
                onCopyVCard = {
                    ContactActionsHelper.copyToClipboard(context, qrName, qrPayload)
                    showNotice(copiedMsg)
                },
                onShareQrImage = { bitmap ->
                    ContactActionsHelper.shareQrBitmap(context, qrName, bitmap)
                    showQrContactId = null
                    showQrForContact = null
                },
                onDismiss = {
                    showQrContactId = null
                    showQrForContact = null
                }
            )
        }
    }

    val noteContact = createNoteForContact
    if (noteContact != null) {
        val notesNotInstalledMsg = navLocalized(
            "Установите Pharos Notes, чтобы создавать заметки для контактов",
            "Install Pharos Notes to create notes for contacts"
        )
        CreateContactNoteDialog(
            contact = noteContact,
            unnamedLabel = unnamedLabel,
            onDismiss = { createNoteForContact = null },
            onCreate = { title, body, tags, label, contactRef ->
                createNoteForContact = null
                val opened = PharosInteropRouter.createNote(
                    context,
                    title = title,
                    body = body,
                    tags = tags,
                    label = label,
                    contactRef = contactRef
                )
                if (!opened) {
                    showNotice(notesNotInstalledMsg)
                }
            }
        )
    }

    if (showWebDavDialog) {
        val webDavTestStatus = if (isOfflineFlavor) {
            navLocalized(
                "WebDAV отключён в офлайн-версии. Используйте локальные файлы .phvault или .vcf.",
                "WebDAV is disabled in the offline edition. Use local .phvault or .vcf files instead."
            )
        } else {
            navLocalized(
                "Прямая проверка WebDAV пока недоступна. Для синхронизации используйте локальную папку или локальные копии .phvault.",
                "Direct WebDAV connection check is not available yet. Use a local folder or local .phvault backups for now."
            )
        }
        val webDavSaveStatus = if (isOfflineFlavor) {
            webDavTestStatus
        } else {
            navLocalized(
                "Сохранение профиля WebDAV пока недоступно. Для синхронизации используйте локальную папку.",
                "Saving WebDAV profiles is not available yet. Use a local folder for now."
            )
        }
        WebDavDialog(
            testState = webDavTestState,
            onDismiss = {
                showWebDavDialog = false
                webDavTestState = WebDavTestState.Idle
            },
            onTestConnection = { _ ->
                webDavTestState = WebDavTestState.Error(webDavTestStatus)
            },
            onSave = { _ ->
                webDavTestState = WebDavTestState.Error(webDavSaveStatus)
            }
        )
    }

    val vaultAction = pendingVaultDialogAction
    if (vaultAction == VAULT_ACTION_EXPORT || vaultAction == VAULT_ACTION_IMPORT) {
        val isExport = vaultAction == VAULT_ACTION_EXPORT
        TransferVaultPassphraseDialog(
            isExport = isExport,
            onDismiss = { pendingVaultDialogAction = null },
            onConfirm = { passphrase ->
                pendingVaultDialogAction = null
                if (isExport) {
                    pendingVaultExportPassphrase?.fill('\u0000')
                    pendingVaultExportPassphrase = passphrase.copyOf()
                    passphrase.fill('\u0000')
                    exportVaultLauncher.launch("pharos-contacts.phvault")
                } else {
                    pendingVaultImportPassphrase?.fill('\u0000')
                    pendingVaultImportPassphrase = passphrase.copyOf()
                    passphrase.fill('\u0000')
                    importVaultLauncher.launch(arrayOf("*/*"))
                }
            }
        )
    }

    if (showSyncPassphraseDialog) {
        SyncPassphrasePromptDialog(
            onDismiss = { showSyncPassphraseDialog = false },
            onConfirm = { passphrase ->
                showSyncPassphraseDialog = false
                try {
                    viewModel.syncNowWithSaf(passphrase)
                } finally {
                    passphrase.fill('\u0000')
                }
            }
        )
    }

    if (showSimImportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSimImportSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SimImportSheetContent(
                simReadResult = simReadResult,
                isLoading = isSimLoading,
                onImportSelected = { selected ->
                    showSimImportSheet = false
                    viewModel.importSimContacts(selected)
                },
                onRetry = { viewModel.loadSimContacts() },
                onDismiss = { showSimImportSheet = false }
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
                onOpenUrl = { url ->
                    if (!openExternalUrl(context, url)) {
                        ContactActionsHelper.copyToClipboard(context, url, url)
                        showNotice(copiedMsg)
                    }
                },
                onCopyText = { label, text ->
                    ContactActionsHelper.copyToClipboard(context, label, text)
                    showNotice(copiedMsg)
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
                } else if (!openExternalUrl(context, safeUrl)) {
                    ContactActionsHelper.copyToClipboard(context, safeUrl, safeUrl)
                    showNotice(copiedMsg)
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
private fun PharosContactsTopBar(
    selectedTab: PharosContactsTab,
    uiState: ContactsUiState,
    showContactsSubtitle: Boolean,
    showEmptyAddContactAction: Boolean,
    onAddContact: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onFavoriteSelected: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onToggleSortByLastName: () -> Unit
) {
    when {
        selectedTab == PharosContactsTab.CONTACTS && uiState.isMultiSelectActive -> {
            val selectedCount = uiState.selectedIds.size
            PharosTopBar(
                title = pluralStringResource(
                    R.plurals.selected_contacts_count,
                    selectedCount,
                    selectedCount
                ),
                containerColor = PharosTheme.colors.accentSoft,
                showBottomHairline = true,
                actions = {
                    IconButton(onClick = onClearSelection) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                    IconButton(onClick = onSelectAll) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = stringResource(R.string.action_select_all)
                        )
                    }
                    IconButton(onClick = onFavoriteSelected) {
                        Icon(
                            imageVector = Icons.Rounded.StarOutline,
                            contentDescription = stringResource(R.string.action_favorite)
                        )
                    }
                    IconButton(onClick = onRequestDeleteSelected) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = PharosTheme.colors.danger
                        )
                    }
                }
            )
        }

        selectedTab == PharosContactsTab.CONTACTS -> {
            val subtitle = if (showContactsSubtitle) {
                pluralStringResource(
                    R.plurals.contacts_count_subtitle,
                    uiState.visibleCount,
                    uiState.visibleCount
                )
            } else {
                null
            }
            val sortDescriptionRes = if (uiState.sortByLastName) {
                R.string.action_sort_first_name
            } else {
                R.string.action_sort_last_name
            }
            PharosTopBar(
                title = stringResource(R.string.tab_contacts),
                subtitle = subtitle,
                actions = {
                    if (showContactsSubtitle && uiState.allContacts.isNotEmpty()) {
                        IconButton(onClick = onToggleSortByLastName) {
                            Icon(
                                imageVector = Icons.Rounded.SortByAlpha,
                                contentDescription = stringResource(sortDescriptionRes)
                            )
                        }
                    } else if (showEmptyAddContactAction) {
                        IconButton(onClick = onAddContact) {
                            Icon(
                                imageVector = Icons.Rounded.PersonAdd,
                                contentDescription = stringResource(R.string.action_add_contact)
                            )
                        }
                    }
                }
            )
        }

        selectedTab == PharosContactsTab.HYGIENE -> {
            PharosTopBar(title = stringResource(R.string.tab_hygiene))
        }

        selectedTab == PharosContactsTab.BIRTHDAYS -> {
            PharosTopBar(title = stringResource(R.string.tab_birthdays))
        }

        selectedTab == PharosContactsTab.SETTINGS -> {
            PharosTopBar(title = stringResource(R.string.tab_settings))
        }
    }
}

@Composable
private fun SyncPassphrasePromptDialog(
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphraseText by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var showEmptyError by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            passphraseText = ""
        }
    }

    AlertDialog(
        onDismissRequest = {
            passphraseText = ""
            onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = navLocalized("Парольная фраза синхронизации", "Sync passphrase"),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = navLocalized(
                        "Введите парольную фразу для шифрования и расшифровки файла синхронизации в выбранной папке.",
                        "Enter the passphrase used to encrypt and decrypt the sync file in the selected folder."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphraseText,
                    onValueChange = { updated ->
                        passphraseText = updated
                        showEmptyError = false
                    },
                    label = { Text(stringResource(R.string.vault_passphrase_label)) },
                    singleLine = true,
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(
                                    if (visible) R.string.vault_passphrase_hide else R.string.vault_passphrase_show
                                )
                            )
                        }
                    },
                    isError = showEmptyError,
                    supportingText = if (showEmptyError) {
                        { Text(stringResource(R.string.vault_passphrase_error_empty)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (passphraseText.isEmpty()) {
                        showEmptyError = true
                        return@TextButton
                    }
                    val chars = passphraseText.toCharArray()
                    passphraseText = ""
                    try {
                        onConfirm(chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                }
            ) {
                Text(
                    text = navLocalized("Синхронизировать", "Sync"),
                    color = PharosTheme.colors.accentInk
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphraseText = ""
                    onDismiss()
                }
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun TransferVaultPassphraseDialog(
    isExport: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphraseText by remember(isExport) { mutableStateOf("") }
    var confirmText by remember(isExport) { mutableStateOf("") }
    var visible by remember(isExport) { mutableStateOf(false) }
    var errorText by remember(isExport) { mutableStateOf<String?>(null) }

    val minLength = ContactsSyncController.MIN_PASSPHRASE_LENGTH
    val minLengthError = stringResource(R.string.vault_passphrase_error_min_length, minLength)
    val mismatchError = stringResource(R.string.vault_passphrase_error_mismatch)
    val emptyError = stringResource(R.string.vault_passphrase_error_empty)

    DisposableEffect(isExport) {
        onDispose {
            passphraseText = ""
            confirmText = ""
        }
    }

    AlertDialog(
        onDismissRequest = {
            passphraseText = ""
            confirmText = ""
            onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(
                    if (isExport) R.string.vault_dialog_export_title else R.string.vault_dialog_import_title
                ),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = if (isExport) {
                        stringResource(R.string.vault_dialog_export_desc, minLength)
                    } else {
                        stringResource(R.string.vault_dialog_import_desc)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphraseText,
                    onValueChange = { updated ->
                        passphraseText = updated
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.vault_passphrase_label)) },
                    singleLine = true,
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = if (isExport) ImeAction.Next else ImeAction.Done
                    ),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(
                                    if (visible) R.string.vault_passphrase_hide else R.string.vault_passphrase_show
                                )
                            )
                        }
                    },
                    isError = errorText != null && !isExport,
                    supportingText = if (errorText != null && !isExport) {
                        { Text(errorText.orEmpty()) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (isExport) {
                    OutlinedTextField(
                        value = confirmText,
                        onValueChange = { updated ->
                            confirmText = updated
                            errorText = null
                        },
                        label = { Text(stringResource(R.string.vault_passphrase_confirm_label)) },
                        singleLine = true,
                        visualTransformation = if (visible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        isError = errorText != null,
                        supportingText = if (errorText != null) {
                            { Text(errorText.orEmpty()) }
                        } else {
                            { Text(stringResource(R.string.vault_passphrase_min_hint, minLength)) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val validationError = when {
                        passphraseText.isEmpty() -> emptyError
                        isExport && passphraseText.length < minLength -> minLengthError
                        isExport && passphraseText != confirmText -> mismatchError
                        else -> null
                    }
                    if (validationError != null) {
                        errorText = validationError
                        return@TextButton
                    }
                    val chars = passphraseText.toCharArray()
                    passphraseText = ""
                    confirmText = ""
                    try {
                        onConfirm(chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                }
            ) {
                Text(
                    text = stringResource(
                        if (isExport) R.string.vault_dialog_export_action else R.string.vault_dialog_import_action
                    ),
                    color = PharosTheme.colors.accentInk
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphraseText = ""
                    confirmText = ""
                    onDismiss()
                }
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun buildSyncStatusSummary(
    state: SyncSetupUiState,
    isOfflineFlavor: Boolean
): String {
    if (isOfflineFlavor) {
        return navLocalized("Отключена в офлайн-версии", "Disabled in offline edition")
    }
    val strings = SyncStrings.defaultFor()
    val provider = state.activeProvider
    if (!state.isConfigured || provider == null) {
        return navLocalized("Не настроена", "Not configured")
    }
    val stateLabel = when (state.status.state) {
        SyncState.UNCONFIGURED -> strings.statusDisabled
        SyncState.IDLE -> strings.statusIdle
        SyncState.SYNCING -> strings.statusSyncing
        SyncState.SUCCEEDED -> strings.statusSynced
        SyncState.OFFLINE -> strings.statusOffline
        SyncState.FAILED -> strings.statusError
    }
    return "${strings.providerTitle(provider)} · $stateLabel"
}

private fun writeVCardSelectionToUri(
    resolver: ContentResolver,
    uri: Uri,
    contacts: List<ContactRecord>
): Int {
    SafFileHelper.writeBytesAfterPrepare(resolver, uri) {
        VCardSerializer.serialize(contacts)
    }
    return contacts.size
}

private fun hasWriteContactsPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.WRITE_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED

private fun findContactByLookupOrId(
    contacts: List<ContactRecord>,
    lookupOrId: String
): ContactRecord? {
    val trimmed = lookupOrId.trim()
    if (trimmed.isEmpty()) return null
    val numericId = trimmed.toLongOrNull()?.takeIf { it > 0L }
    if (numericId != null) {
        contacts.firstOrNull { it.id == numericId }?.let { return it }
    }
    return contacts.firstOrNull { contact ->
        !contact.lookupKey.isNullOrBlank() && contact.lookupKey == trimmed
    }
}

private fun deleteContactPhoto(resolver: ContentResolver, contact: ContactRecord): Boolean {
    if (contact.id <= 0L) return false
    val rawContactId = contact.rawContactId?.takeIf { it > 0L } ?: runCatching {
        resolver.query(
            ContactsContract.RawContacts.CONTENT_URI,
            arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
            arrayOf(contact.id.toString()),
            "${ContactsContract.RawContacts._ID} ASC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0).takeIf { it > 0L } else null
        }
    }.getOrNull() ?: return false

    return runCatching {
        val deleted = resolver.delete(
            ContactsContract.Data.CONTENT_URI,
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(
                rawContactId.toString(),
                ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE
            )
        )
        deleted > 0
    }.getOrDefault(false)
}

private fun resolveContactsPermissionStatus(
    context: Context,
    hasRequestedBefore: Boolean
): ContactsPermissionStatus {
    val readGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED
    if (readGranted) return ContactsPermissionStatus.GRANTED
    if (!hasRequestedBefore) return ContactsPermissionStatus.NOT_REQUESTED
    val activity = context.findActivity()
    val shouldShowRationale = activity != null && (
        ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.READ_CONTACTS
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.WRITE_CONTACTS
        )
    )
    return if (shouldShowRationale) {
        ContactsPermissionStatus.DENIED_CAN_RETRY
    } else {
        ContactsPermissionStatus.PERMANENTLY_DENIED
    }
}

private fun openAppSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun CreateContactNoteDialog(
    contact: ContactRecord,
    unnamedLabel: String,
    onDismiss: () -> Unit,
    onCreate: (title: String, body: String, tags: String, label: String, contactRef: String?) -> Unit
) {
    val defaultTitle = remember(contact.displayName, unnamedLabel) {
        contact.displayName.trim().ifBlank { unnamedLabel }
    }
    val defaultTags = remember(contact.groups) {
        val firstGroup = contact.groups.firstOrNull { it.isNotBlank() }?.trim()
        if (firstGroup != null) "contact,$firstGroup" else "contact"
    }
    val defaultLabel = remember { navLocalized("Контакт", "Contact") }
    val contactRef = remember(contact.phoneEntries, contact.phones, contact.emailEntries, contact.emails, defaultTitle) {
        val phones = contact.effectivePhones().filter { it.number.isNotBlank() }
        phones.firstOrNull { it.isPrimary }?.number
            ?: phones.firstOrNull()?.number
            ?: contact.effectiveEmails().firstOrNull { it.address.isNotBlank() }?.address
            ?: defaultTitle
    }

    var titleText by remember(contact.id) { mutableStateOf(defaultTitle) }
    var tagsText by remember(contact.id) { mutableStateOf(defaultTags) }
    var labelText by remember(contact.id) { mutableStateOf(defaultLabel) }
    var bodyText by remember(contact.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = navLocalized("Новая заметка о контакте", "Create note for contact"),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text(navLocalized("Заголовок", "Title")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it },
                    label = { Text(navLocalized("Теги", "Tags")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = { Text(navLocalized("Метка", "Label")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bodyText,
                    onValueChange = { bodyText = it },
                    label = { Text(navLocalized("Текст заметки (необязательно)", "Note text (optional)")) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = titleText.isNotBlank(),
                onClick = {
                    onCreate(
                        titleText.trim(),
                        bodyText.trim(),
                        tagsText.trim(),
                        labelText.trim(),
                        contactRef.trim().takeIf { it.isNotEmpty() }
                    )
                }
            ) {
                Text(
                    text = navLocalized("Создать", "Create"),
                    color = if (titleText.isNotBlank()) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}
