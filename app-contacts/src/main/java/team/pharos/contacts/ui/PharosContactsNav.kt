package team.pharos.contacts.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EnhancedEncryption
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SupportLinks
import team.pharos.contacts.BuildConfig
import team.pharos.contacts.R
import team.pharos.contacts.core.VCardSerializer
import team.pharos.contacts.data.ContactActionsHelper
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.ui.WebDavDialog
import team.pharos.sync.ui.WebDavTestState

private const val PERMISSION_PREFS_NAME = "pharos_contacts_permissions"
private const val KEY_CONTACTS_PERMISSION_REQUESTED = "contacts_permission_requested"

private val CONTACTS_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.WRITE_CONTACTS
)

private fun tabFromId(id: String): PharosContactsTab =
    PharosContactsTab.entries.firstOrNull { it.name == id } ?: PharosContactsTab.CONTACTS

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosContactsApp(
    viewModel: ContactsViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val blockedNumbers by viewModel.blockedNumbers.collectAsStateWithLifecycle()
    val duplicateClusters by viewModel.duplicateClusters.collectAsStateWithLifecycle()
    val trashedContacts by viewModel.trashedContacts.collectAsStateWithLifecycle()
    val undoHistory by viewModel.undoHistory.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val backupStatusMessage by viewModel.backupStatusMessage.collectAsStateWithLifecycle()

    val permissionPrefs = remember(context) {
        (context.applicationContext ?: context)
            .getSharedPreferences(PERMISSION_PREFS_NAME, Context.MODE_PRIVATE)
    }
    var hasRequestedPermission by rememberSaveable {
        mutableStateOf(permissionPrefs.getBoolean(KEY_CONTACTS_PERMISSION_REQUESTED, false))
    }

    val selectedTab = uiState.activeTab
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var detailContactId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingContact by remember { mutableStateOf<ContactRecord?>(null) }
    var isCreatingContact by remember { mutableStateOf(false) }
    var showQrForContact by remember { mutableStateOf<ContactRecord?>(null) }
    var ringtoneTargetContact by remember { mutableStateOf<ContactRecord?>(null) }
    var showDuplicates by rememberSaveable { mutableStateOf(false) }
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var showVaultBackup by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showWebDavDialog by remember { mutableStateOf(false) }
    var webDavTestState by remember { mutableStateOf<WebDavTestState>(WebDavTestState.Idle) }
    var showSyncPassphraseDialog by remember { mutableStateOf(false) }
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

    val detailContact = detailContactId?.let { targetId ->
        uiState.allContacts.firstOrNull { it.id == targetId }
    }
    val isEditorOpen = isCreatingContact || editingContact != null

    val latestHasRequested by rememberUpdatedState(hasRequestedPermission)
    val refreshPermissionStatus = remember(context, viewModel) {
        { requested: Boolean ->
            val status = resolveContactsPermissionStatus(context, requested)
            viewModel.onPermissionStatusChanged(status)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        hasRequestedPermission = true
        permissionPrefs.edit { putBoolean(KEY_CONTACTS_PERMISSION_REQUESTED, true) }
        refreshPermissionStatus(true)
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = ringtoneTargetContact
        ringtoneTargetContact = null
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
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.saveSafFolder(uri)
        }
    }

    BackHandler(enabled = isEditorOpen) {
        editingContact = null
        isCreatingContact = false
    }

    BackHandler(enabled = !isEditorOpen && detailContact != null && showQrForContact == null) {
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
            !showVaultBackup && showTrash
    ) {
        showTrash = false
    }

    BackHandler(
        enabled = !isEditorOpen && detailContact == null && !showAuditLog && !showCloudSync &&
            !showVaultBackup && !showTrash && showDuplicates
    ) {
        showDuplicates = false
    }

    LaunchedEffect(Unit) {
        refreshPermissionStatus(latestHasRequested)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissionStatus(latestHasRequested)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val undoLabel = stringResource(R.string.action_undo)
    val phoneCopiedMsg = stringResource(R.string.phone_copied)
    val shortcutRequestedMsg = stringResource(R.string.contact_shortcut_requested)
    val unnamedLabel = stringResource(R.string.contacts_unnamed)

    LaunchedEffect(uiState.pendingSnackbarMessage, uiState.canUndo) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (uiState.canUndo) undoLabel else null,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && uiState.canUndo) {
            viewModel.undoLastAction()
        }
        viewModel.clearSnackbar()
    }

    val navItems = listOf(
        PharosNavItem(
            id = PharosContactsTab.CONTACTS.name,
            label = stringResource(R.string.tab_contacts),
            icon = Icons.Rounded.Contacts
        ),
        PharosNavItem(
            id = PharosContactsTab.HYGIENE.name,
            label = stringResource(R.string.tab_hygiene),
            icon = Icons.Rounded.CleaningServices,
            badgeCount = uiState.needsAttentionCount + uiState.duplicateClusterCount
        ),
        PharosNavItem(
            id = PharosContactsTab.BIRTHDAYS.name,
            label = stringResource(R.string.tab_birthdays),
            icon = Icons.Rounded.Cake,
            badgeCount = uiState.birthdayCount
        ),
        PharosNavItem(
            id = PharosContactsTab.SETTINGS.name,
            label = stringResource(R.string.tab_settings),
            icon = Icons.Rounded.Settings
        )
    )

    val appName = stringResource(R.string.app_name)
    val isOfflineFlavor = BuildConfig.FLAVOR == "offline"
    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )
    val isPermissionGranted = uiState.permissionStatus == ContactsPermissionStatus.GRANTED
    val showContactsSubtitle = isPermissionGranted && !uiState.isLoading

    val hasOverlayScreen = detailContact != null ||
        isEditorOpen ||
        showDuplicates ||
        showTrash ||
        showVaultBackup ||
        showCloudSync ||
        showAuditLog

    Box(modifier = Modifier.fillMaxSize()) {
        PharosScaffold(
            topBar = {
                PharosContactsTopBar(
                    selectedTab = selectedTab,
                    appName = appName,
                    uiState = uiState,
                    showContactsSubtitle = showContactsSubtitle,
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
                if (selectedTab == PharosContactsTab.CONTACTS && isPermissionGranted && !uiState.isMultiSelectActive) {
                    FloatingActionButton(
                        onClick = {
                            haptics.tick()
                            editingContact = null
                            isCreatingContact = true
                        },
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
                    viewModel.selectTab(nextTab)
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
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
                                onRefresh = { viewModel.refreshContacts() }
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
                        BirthdaysSummaryTab(
                            contacts = uiState.allContacts,
                            unnamedLabel = unnamedLabel,
                            onContactClick = { contact -> detailContactId = contact.id }
                        )
                    }

                    PharosContactsTab.SETTINGS -> {
                        SettingsTab(
                            editionLabel = editionLabel,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            dynamicColor = dynamicColor,
                            onDynamicColorChange = onDynamicColorChange,
                            hapticsEnabled = hapticsEnabled,
                            onHapticsEnabledChange = onHapticsEnabledChange,
                            onOpenVaultBackup = { showVaultBackup = true },
                            onOpenAboutSheet = { showAboutSheet = true },
                            onOpenSupportUrl = {
                                if (!openExternalUrl(context, SupportLinks.DONATION_URL)) {
                                    ContactActionsHelper.copyToClipboard(
                                        context,
                                        SupportLinks.DONATION_URL,
                                        SupportLinks.DONATION_URL
                                    )
                                    scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                                }
                            }
                        )
                    }
                }
            }
        }

        if (showDuplicates) {
            DuplicatesScreen(
                clusters = duplicateClusters,
                onBack = { showDuplicates = false },
                onMergeCluster = viewModel::mergeDuplicateCluster
            )
        }

        if (showTrash) {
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

        if (showVaultBackup) {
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
                onOpenAuditLog = { showAuditLog = true }
            )
        }

        if (showCloudSync) {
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

        if (showAuditLog) {
            NetworkAuditLogScreen(
                entries = auditEntries,
                onBack = { showAuditLog = false },
                onClearLog = viewModel::clearAuditLog
            )
        }

        if (detailContact != null) {
            val isBlocked = remember(detailContact, blockedNumbers) {
                detailContact.effectivePhones().any { entry ->
                    val normalized = PhoneNormalizer.normalize(entry.number) ?: entry.number.trim()
                    normalized.isNotEmpty() && normalized in blockedNumbers
                }
            }
            ContactDetailScreen(
                contact = detailContact,
                isBlocked = isBlocked,
                onBack = { detailContactId = null },
                onEdit = {
                    isCreatingContact = false
                    editingContact = detailContact
                },
                onCall = { phone -> ContactActionsHelper.dial(context, phone) },
                onSms = { phone -> ContactActionsHelper.sendSms(context, phone) },
                onEmail = { email -> ContactActionsHelper.sendEmail(context, email) },
                onOpenMap = { address -> ContactActionsHelper.openMaps(context, address) },
                onOpenWebsite = { url -> ContactActionsHelper.openWebsite(context, url) },
                onCopy = { label, value ->
                    ContactActionsHelper.copyToClipboard(context, label, value)
                    scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                },
                onToggleFavorite = { viewModel.toggleFavorite(detailContact) },
                onShowQr = { showQrForContact = detailContact },
                onShareVCard = {
                    val vCardText = runCatching {
                        String(VCardSerializer.serialize(listOf(detailContact)), Charsets.UTF_8)
                    }.getOrNull()
                    if (vCardText != null) {
                        ContactActionsHelper.shareVCard(context, detailContact, vCardText)
                    }
                },
                onShareText = { ContactActionsHelper.shareText(context, detailContact) },
                onPinShortcut = {
                    if (ContactActionsHelper.pinContactShortcut(context, detailContact)) {
                        scope.launch { snackbarHostState.showSnackbar(shortcutRequestedMsg) }
                    }
                },
                onPickRingtone = {
                    ringtoneTargetContact = detailContact
                    runCatching {
                        ringtoneLauncher.launch(
                            ContactActionsHelper.createRingtonePickerIntent(detailContact.ringtoneUri)
                        )
                    }.onFailure {
                        ringtoneTargetContact = null
                    }
                },
                onToggleBlock = { viewModel.toggleBlockContact(detailContact) },
                onDeleteToTrash = {
                    viewModel.deleteContactToTrash(detailContact)
                    detailContactId = null
                }
            )
        }

        if (isEditorOpen) {
            ContactEditorScreen(
                initialContact = editingContact,
                onSave = { contact, photoBytes ->
                    viewModel.saveContact(contact, photoBytes)
                    editingContact = null
                    isCreatingContact = false
                },
                onCancel = {
                    editingContact = null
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
    }
    if (activeQrContact != null) {
        val qrPayload = remember(activeQrContact) {
            ContactActionsHelper.buildCompactQrVCard(activeQrContact)
        }
        val qrName = activeQrContact.displayName.ifBlank { unnamedLabel }
        ModalBottomSheet(
            onDismissRequest = { showQrForContact = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            QrContactSheetContent(
                contactName = qrName,
                vCardPayload = qrPayload,
                onCopyVCard = {
                    ContactActionsHelper.copyToClipboard(context, qrName, qrPayload)
                    scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                },
                onShareQrImage = { bitmap ->
                    ContactActionsHelper.shareQrBitmap(context, qrName, bitmap)
                    showQrForContact = null
                },
                onDismiss = { showQrForContact = null }
            )
        }
    }

    if (showWebDavDialog) {
        val webDavUnavailableMessage = stringResource(R.string.sync_failed)
        WebDavDialog(
            testState = webDavTestState,
            onDismiss = {
                showWebDavDialog = false
                webDavTestState = WebDavTestState.Idle
            },
            onTestConnection = { _ ->
                webDavTestState = WebDavTestState.Error(webDavUnavailableMessage)
            },
            onSave = { _ ->
                webDavTestState = WebDavTestState.Error(webDavUnavailableMessage)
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
                onOpenUrl = { url ->
                    if (!openExternalUrl(context, url)) {
                        ContactActionsHelper.copyToClipboard(context, url, url)
                        scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                    }
                },
                onCopyText = { label, text ->
                    ContactActionsHelper.copyToClipboard(context, label, text)
                    scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                }
            )
        }
    }
}

@Composable
private fun PharosContactsTopBar(
    selectedTab: PharosContactsTab,
    appName: String,
    uiState: ContactsUiState,
    showContactsSubtitle: Boolean,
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
                title = appName,
                subtitle = subtitle,
                actions = {
                    if (showContactsSubtitle && uiState.allContacts.isNotEmpty()) {
                        IconButton(onClick = onToggleSortByLastName) {
                            Icon(
                                imageVector = Icons.Rounded.SortByAlpha,
                                contentDescription = stringResource(sortDescriptionRes)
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
                text = stringResource(R.string.vault_dialog_import_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = stringResource(R.string.vault_dialog_import_desc),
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
                    onConfirm(chars)
                }
            ) {
                Text(
                    text = stringResource(R.string.vault_dialog_export_action),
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
private fun BirthdaysSummaryTab(
    contacts: List<ContactRecord>,
    unnamedLabel: String,
    onContactClick: (ContactRecord) -> Unit
) {
    val withBirthdays = remember(contacts) {
        contacts
            .filter { !it.birthday.isNullOrBlank() }
            .sortedWith(compareBy({ it.birthday.orEmpty() }, { it.displayName.lowercase() }))
    }

    if (withBirthdays.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            PharosEmptyState(
                icon = Icons.Rounded.Cake,
                title = stringResource(R.string.birthdays_empty_title),
                description = stringResource(R.string.birthdays_empty_desc)
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        PharosGroupedSection {
            withBirthdays.forEachIndexed { index, contact ->
                val resolvedName = contact.displayName.ifBlank { unnamedLabel }
                PharosListRow(
                    title = resolvedName,
                    subtitle = contact.organization.takeIf { it.isNotBlank() },
                    meta = contact.birthday,
                    leading = {
                        PharosAvatar(
                            name = resolvedName,
                            isStarred = contact.favorite
                        )
                    },
                    onClick = { onContactClick(contact) }
                )
                if (index < withBirthdays.lastIndex) {
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    editionLabel: String,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenVaultBackup: () -> Unit,
    onOpenAboutSheet: () -> Unit,
    onOpenSupportUrl: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
    ) {
        PharosGroupedSection(title = stringResource(R.string.vault_screen_title)) {
            PharosListRow(
                title = stringResource(R.string.settings_backup_sync),
                subtitle = stringResource(R.string.settings_backup_sync_desc),
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.EnhancedEncryption,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(22.dp)
                    )
                },
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = onOpenVaultBackup
            )
        }

        PharosGroupedSection(title = stringResource(R.string.settings_appearance)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = stringResource(R.string.settings_theme_mode),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ThemeModeSelectorRow(
                    selected = themeMode,
                    onSelect = onThemeModeChange
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    trailing = {
                        Switch(
                            checked = dynamicColor,
                            onCheckedChange = onDynamicColorChange
                        )
                    },
                    onClick = { onDynamicColorChange(!dynamicColor) }
                )
            }

            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_haptics),
                trailing = {
                    Switch(
                        checked = hapticsEnabled,
                        onCheckedChange = onHapticsEnabledChange
                    )
                },
                onClick = { onHapticsEnabledChange(!hapticsEnabled) }
            )
        }

        PharosGroupedSection(title = stringResource(R.string.settings_about_section)) {
            PharosListRow(
                title = editionLabel,
                meta = BuildConfig.VERSION_NAME
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_version_row),
                meta = BuildConfig.VERSION_NAME
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_about_support),
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = onOpenAboutSheet
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_support_link),
                subtitle = stringResource(R.string.settings_support_desc),
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = onOpenSupportUrl
            )
        }
    }
}

@Composable
private fun ThemeModeSelectorRow(
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val options = listOf(
        PharosThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
        PharosThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
        PharosThemeMode.DARK to stringResource(R.string.settings_theme_dark),
        PharosThemeMode.AMOLED to stringResource(R.string.settings_theme_amoled)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (mode, label) ->
            val isSelected = mode == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(
                        if (isSelected) {
                            PharosTheme.colors.accentSoft
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                        }
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) }
                    )
                    .padding(horizontal = PharosSpacing.xxs, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
