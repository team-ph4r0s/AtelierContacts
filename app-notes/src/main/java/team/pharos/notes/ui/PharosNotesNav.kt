package team.pharos.notes.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import team.pharos.common.SupportLinks
import team.pharos.crypto.DecryptionAuthException
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.interop.PharosDeepLink
import team.pharos.notes.BuildConfig
import team.pharos.notes.R
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.Notebook
import team.pharos.notes.crypto.LockedNoteCrypto
import team.pharos.notes.export.NoteExportEngine
import team.pharos.notes.sync.NotesSyncController
import team.pharos.sync.SyncProviderType
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen

private const val FLAVOR_OFFLINE = "offline"
private const val DEFAULT_ZIP_FILENAME = "pharos-notes.zip"
private const val DEFAULT_VAULT_FILENAME = "pharos-notes.phvault"
private val VAULT_IMPORT_MIME_TYPES = arrayOf("application/octet-stream", "*/*")
private val NotebookColorDotSize = 14.dp
private val DefaultBadgeMaxWidth = 104.dp
private val ColorSwatchSize = 36.dp
private val ActionIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val DialogChevronSize = 20.dp
private val HairlineWidth = 0.5.dp
private val SelectedRingWidth = 2.dp

private enum class NotesPassphraseDialogMode {
    EXPORT_VAULT,
    IMPORT_VAULT,
    SYNC,
}

private data class NotebookColorOption(
    val colorArgb: Int,
    val labelRes: Int,
)

private val NotebookColorOptions = listOf(
    NotebookColorOption(0xFF9C580C.toInt(), R.string.notes_editor_color_amber),
    NotebookColorOption(0xFF1D5BD6.toInt(), R.string.notes_editor_color_cobalt),
    NotebookColorOption(0xFF0B7550.toInt(), R.string.notes_editor_color_emerald),
    NotebookColorOption(0xFF0B7A8C.toInt(), R.string.notes_editor_color_teal),
    NotebookColorOption(0xFF6B3FA0.toInt(), R.string.notes_editor_color_plum),
    NotebookColorOption(0xFF475569.toInt(), R.string.notes_editor_color_slate),
    NotebookColorOption(0xFFB44332.toInt(), R.string.notes_notebooks_color_terracotta),
    NotebookColorOption(0xFF4D6B53.toInt(), R.string.notes_notebooks_color_sage),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosNotesApp(
    viewModel: NotesViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    pendingDeepLink: PharosDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val useMasonryGrid by viewModel.useMasonryGrid.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val displayedNotes = remember(uiState) { computeDisplayedNotes(uiState) }
    val isOfflineFlavor = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    var showEditor by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<NoteItem?>(null) }
    var editorPlaintext by remember { mutableStateOf("") }
    var latestEditorNote by remember { mutableStateOf<NoteItem?>(null) }
    var latestEditorPlaintext by remember { mutableStateOf("") }

    var showTemplatesSheet by rememberSaveable { mutableStateOf(false) }
    var showGraph by rememberSaveable { mutableStateOf(false) }
    var graphFocusNote by remember { mutableStateOf<NoteItem?>(null) }
    var showVaultBackupDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }

    var pendingExportNote by remember { mutableStateOf<NoteItem?>(null) }
    var pendingExportPlaintext by remember { mutableStateOf("") }
    var pendingVaultUri by remember { mutableStateOf<Uri?>(null) }
    var passphraseDialogMode by remember { mutableStateOf<NotesPassphraseDialogMode?>(null) }
    var syncAfterPassphrase by remember { mutableStateOf(false) }
    var syncPassphrase by remember { mutableStateOf<CharArray?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            syncPassphrase?.fill('\u0000')
            syncPassphrase = null
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasAudioPermission by remember(context) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAudioPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val noteId = editingNote?.id ?: 0L
        if (uri != null && noteId > 0L) {
            viewModel.attachPhotoFromUri(noteId, uri)
        }
    }
    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportAllNotesZipToUri(uri)
        }
    }
    val exportNoteMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.MARKDOWN)
        }
    }
    val exportNoteTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.PLAIN_TEXT)
        }
    }
    val exportNoteHtmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/html"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.HTML)
        }
    }
    val exportNotePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.PDF)
        }
    }
    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) {
            pendingVaultUri = uri
            passphraseDialogMode = NotesPassphraseDialogMode.EXPORT_VAULT
        }
    }
    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingVaultUri = uri
            passphraseDialogMode = NotesPassphraseDialogMode.IMPORT_VAULT
        }
    }
    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            viewModel.saveSafFolder(uri)
        }
    }

    val currentEditingNoteId = editingNote?.id ?: 0L
    val editorRevisionsFlow = remember(currentEditingNoteId) {
        if (currentEditingNoteId > 0L) {
            viewModel.observeRevisions(currentEditingNoteId)
        } else {
            flowOf(emptyList())
        }
    }
    val editorAttachmentsFlow = remember(currentEditingNoteId) {
        if (currentEditingNoteId > 0L) {
            viewModel.observeAttachments(currentEditingNoteId)
        } else {
            flowOf(emptyList())
        }
    }
    val editorRevisions by editorRevisionsFlow.collectAsStateWithLifecycle(emptyList())
    val editorAttachments by editorAttachmentsFlow.collectAsStateWithLifecycle(emptyList())

    var pendingUnlockNote by remember { mutableStateOf<NoteItem?>(null) }
    var unlockErrorRes by remember { mutableStateOf<Int?>(null) }
    var isUnlocking by remember { mutableStateOf(false) }

    var showAboutSheet by rememberSaveable { mutableStateOf(false) }

    var showNotebookDialog by remember { mutableStateOf(false) }
    var editingNotebook by remember { mutableStateOf<Notebook?>(null) }
    var pendingDeleteNotebook by remember { mutableStateOf<Notebook?>(null) }

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )
    val linkCopiedMessage = stringResource(R.string.notes_snackbar_link_copied)
    val copiedMessage = stringResource(R.string.notes_snackbar_copied)

    val notesLabel = stringResource(R.string.notes_tab_notes)
    val notebooksLabel = stringResource(R.string.notes_tab_notebooks)
    val archiveLabel = stringResource(R.string.notes_tab_archive)
    val settingsLabel = stringResource(R.string.notes_tab_settings)

    val navItems = remember(notesLabel, notebooksLabel, archiveLabel, settingsLabel) {
        listOf(
            PharosNavItem(
                id = PharosNotesTab.NOTES.name,
                label = notesLabel,
                icon = Icons.Rounded.Description,
            ),
            PharosNavItem(
                id = PharosNotesTab.NOTEBOOKS.name,
                label = notebooksLabel,
                icon = Icons.Rounded.Folder,
            ),
            PharosNavItem(
                id = PharosNotesTab.ARCHIVE.name,
                label = archiveLabel,
                icon = Icons.Rounded.Archive,
            ),
            PharosNavItem(
                id = PharosNotesTab.SETTINGS.name,
                label = settingsLabel,
                icon = Icons.Rounded.Settings,
            ),
        )
    }

    val closeEditor: () -> Unit = {
        val currentId = editingNote?.id ?: 0L
        if (currentId > 0L) {
            viewModel.clearUnlockedSession(currentId)
        }
        showEditor = false
        editingNote = null
        editorPlaintext = ""
        latestEditorNote = null
        latestEditorPlaintext = ""
    }

    val openNewNoteEditor: () -> Unit = {
        val currentId = editingNote?.id ?: 0L
        if (currentId > 0L) {
            viewModel.clearUnlockedSession(currentId)
        }
        editingNote = null
        editorPlaintext = ""
        latestEditorNote = null
        latestEditorPlaintext = ""
        showEditor = true
    }

    val openNoteForEditing: (NoteItem) -> Unit = { note ->
        if (note.isLocked || note.hasEncryptedPayload) {
            unlockErrorRes = null
            pendingUnlockNote = note
        } else {
            val currentId = editingNote?.id ?: 0L
            if (currentId > 0L && currentId != note.id) {
                viewModel.clearUnlockedSession(currentId)
            }
            editingNote = note
            editorPlaintext = note.contentMarkdown
            latestEditorNote = note
            latestEditorPlaintext = note.contentMarkdown
            showEditor = true
        }
    }

    val topBarTitle = when (uiState.activeTab) {
        PharosNotesTab.NOTES -> notesLabel
        PharosNotesTab.NOTEBOOKS -> notebooksLabel
        PharosNotesTab.ARCHIVE -> archiveLabel
        PharosNotesTab.SETTINGS -> settingsLabel
    }

    val showFab = uiState.activeTab == PharosNotesTab.NOTES ||
        uiState.activeTab == PharosNotesTab.NOTEBOOKS

    val defaultNotebookId = remember(uiState.notebooks, uiState.selectedNotebookId) {
        uiState.selectedNotebookId?.takeIf { id -> uiState.notebooks.any { it.id == id } }
            ?: uiState.notebooks.firstOrNull { it.isDefault }?.id
            ?: uiState.notebooks.firstOrNull()?.id
            ?: 0L
    }

    LaunchedEffect(pendingDeepLink, uiState.isLoading, uiState.allNonTrashedNotes, defaultNotebookId) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        if (uiState.isLoading) return@LaunchedEffect
        when (link) {
            is PharosDeepLink.OpenNote -> {
                showAuditLog = false
                showCloudSync = false
                showGraph = false
                showTemplatesSheet = false
                showAboutSheet = false
                viewModel.selectFilterMode(NoteFilterMode.ALL)
                viewModel.selectTab(PharosNotesTab.NOTES)
                val targetUid = link.noteUid?.trim()?.takeIf { it.isNotEmpty() }
                val targetTitle = link.title?.trim()?.takeIf { it.isNotEmpty() }
                val match = (if (targetUid != null) {
                    uiState.allNonTrashedNotes.firstOrNull { !it.isTrashed && it.uid == targetUid }
                } else {
                    null
                }) ?: if (targetTitle != null) {
                    uiState.allNonTrashedNotes.firstOrNull {
                        !it.isTrashed && it.title.trim().equals(targetTitle, ignoreCase = true)
                    }
                } else {
                    null
                }
                if (match != null) {
                    openNoteForEditing(match)
                }
            }

            is PharosDeepLink.CreateNote -> {
                showAuditLog = false
                showCloudSync = false
                showGraph = false
                showTemplatesSheet = false
                showAboutSheet = false
                viewModel.selectFilterMode(NoteFilterMode.ALL)
                viewModel.selectTab(PharosNotesTab.NOTES)
                val currentId = editingNote?.id ?: 0L
                if (currentId > 0L) {
                    viewModel.clearUnlockedSession(currentId)
                }
                val draft = NoteItem(
                    id = 0L,
                    uid = "${UUID.randomUUID()}@pharos.local",
                    notebookId = defaultNotebookId,
                    title = link.title.orEmpty(),
                    contentMarkdown = link.body.orEmpty(),
                )
                editingNote = draft
                editorPlaintext = draft.contentMarkdown
                latestEditorNote = draft
                latestEditorPlaintext = draft.contentMarkdown
                showEditor = true
            }

            else -> Unit
        }
        onDeepLinkConsumed()
    }

    when {
        showAuditLog -> {
            BackHandler { showAuditLog = false }
            Box(modifier = Modifier.fillMaxSize()) {
                NetworkAuditLogScreen(
                    entries = auditEntries,
                    onBack = { showAuditLog = false },
                    onClearLog = viewModel::clearAuditLog,
                )
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding(),
                )
            }
        }

        showCloudSync -> {
            BackHandler { showCloudSync = false }
            Box(modifier = Modifier.fillMaxSize()) {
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
                        viewModel.showOAuthNotConfiguredMessage()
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
                                passphraseDialogMode = NotesPassphraseDialogMode.SYNC
                            } else {
                                viewModel.syncNowWithSaf(currentPassphrase.copyOf())
                            }
                        }
                    },
                    onSetupPassphrase = {
                        haptics.tick()
                        syncAfterPassphrase = false
                        passphraseDialogMode = NotesPassphraseDialogMode.SYNC
                    },
                    onToggleWifiOnly = viewModel::toggleWifiOnly,
                    onToggleChargingOnly = viewModel::toggleChargingOnly,
                    onOpenConflicts = {
                        haptics.tick()
                        viewModel.refreshSyncState(
                            passphraseConfigured = syncPassphrase?.isNotEmpty() == true,
                        )
                    },
                    onOpenAuditLog = {
                        haptics.tick()
                        showAuditLog = true
                    },
                )
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding(),
                )
            }
        }

        else -> {
            Box(modifier = Modifier.fillMaxSize()) {
                PharosScaffold(
                    topBar = {
                        PharosTopBar(
                            title = topBarTitle,
                            showBottomHairline = true,
                            actions = {
                                if (uiState.activeTab == PharosNotesTab.NOTES) {
                                    IconButton(
                                        onClick = {
                                            haptics.tick()
                                            showTemplatesSheet = true
                                        },
                                        modifier = Modifier.size(PharosSpacing.minTouchTarget),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PostAdd,
                                            contentDescription = stringResource(R.string.notes_templates_title),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            haptics.tick()
                                            graphFocusNote = null
                                            showGraph = true
                                        },
                                        modifier = Modifier.size(PharosSpacing.minTouchTarget),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Hub,
                                            contentDescription = stringResource(R.string.notes_graph_title),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            },
                        )
                    },
                    floatingActionButton = {
                        if (showFab) {
                            FloatingActionButton(
                                onClick = {
                                    haptics.tick()
                                    openNewNoteEditor()
                                },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.notes_list_create_note),
                                )
                            }
                        }
                    },
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    navItems = navItems,
                    selectedNavId = uiState.activeTab.name,
                    onNavSelect = { id ->
                        val target = PharosNotesTab.entries.firstOrNull { it.name == id }
                            ?: return@PharosScaffold
                        if (target != uiState.activeTab) {
                            val previousTab = uiState.activeTab
                            haptics.tick()
                            when (target) {
                                PharosNotesTab.ARCHIVE -> viewModel.selectFilterMode(NoteFilterMode.ARCHIVED)
                                PharosNotesTab.NOTES -> {
                                    if (previousTab == PharosNotesTab.ARCHIVE) {
                                        viewModel.selectFilterMode(NoteFilterMode.ALL)
                                    }
                                }
                                PharosNotesTab.NOTEBOOKS, PharosNotesTab.SETTINGS -> Unit
                            }
                            viewModel.selectTab(target)
                        }
                    },
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (uiState.activeTab) {
                            PharosNotesTab.NOTES, PharosNotesTab.ARCHIVE -> {
                                NotesListScreen(
                                    uiState = uiState,
                                    displayedNotes = displayedNotes,
                                    onSearchQueryChange = viewModel::onSearchQueryChange,
                                    onSelectFilterMode = viewModel::selectFilterMode,
                                    onSelectNotebook = viewModel::selectNotebook,
                                    onSelectTag = viewModel::selectTag,
                                    onSelectSortOrder = viewModel::selectSortOrder,
                                    onNoteClick = openNoteForEditing,
                                    onTogglePin = viewModel::togglePin,
                                    onArchiveNote = { note ->
                                        if (note.isArchived) {
                                            viewModel.unarchiveNote(note.id)
                                        } else {
                                            viewModel.archiveNote(note.id)
                                        }
                                    },
                                    onTrashNote = { note -> viewModel.trashNote(note.id) },
                                    onRestoreNote = { note -> viewModel.restoreNote(note.id) },
                                    onDeletePermanently = { note -> viewModel.deleteNotePermanently(note.id) },
                                    onToggleSelection = viewModel::toggleSelection,
                                    onClearSelection = viewModel::clearSelection,
                                    onBulkTrash = viewModel::bulkTrashSelected,
                                    onCreateNote = openNewNoteEditor,
                                    useMasonryGrid = useMasonryGrid,
                                    onToggleMasonryGrid = { viewModel.setUseMasonryGrid(!useMasonryGrid) },
                                )
                            }

                            PharosNotesTab.NOTEBOOKS -> {
                                val noteCountsByNotebook = remember(uiState.allNonTrashedNotes) {
                                    uiState.allNonTrashedNotes.groupingBy { it.notebookId }.eachCount()
                                }
                                NotebooksTabContent(
                                    notebooks = uiState.notebooks,
                                    noteCounts = noteCountsByNotebook,
                                    onSelectNotebook = { notebook ->
                                        haptics.tick()
                                        viewModel.selectNotebook(notebook.id)
                                        viewModel.selectFilterMode(NoteFilterMode.ALL)
                                        viewModel.selectTab(PharosNotesTab.NOTES)
                                    },
                                    onCreateNotebook = {
                                        haptics.tick()
                                        editingNotebook = null
                                        showNotebookDialog = true
                                    },
                                    onEditNotebook = { notebook ->
                                        haptics.tick()
                                        editingNotebook = notebook
                                        showNotebookDialog = true
                                    },
                                    onRequestDeleteNotebook = { notebook ->
                                        haptics.warning()
                                        pendingDeleteNotebook = notebook
                                    },
                                )
                            }

                            PharosNotesTab.SETTINGS -> {
                                NotesSettingsScreen(
                                    editionLabel = editionLabel,
                                    versionName = BuildConfig.VERSION_NAME,
                                    isOfflineFlavor = isOfflineFlavor,
                                    notesCount = uiState.activeNotes.size,
                                    archivedCount = uiState.archivedNotes.size,
                                    trashedCount = uiState.trashedNotes.size,
                                    lockedCount = uiState.lockedNotes.size,
                                    useMasonryGrid = useMasonryGrid,
                                    onUseMasonryGridChange = { enabled ->
                                        haptics.tick()
                                        viewModel.setUseMasonryGrid(enabled)
                                    },
                                    themeMode = themeMode,
                                    onThemeModeChange = onThemeModeChange,
                                    dynamicColor = dynamicColor,
                                    onDynamicColorChange = onDynamicColorChange,
                                    hapticsEnabled = hapticsEnabled,
                                    onHapticsEnabledChange = onHapticsEnabledChange,
                                    onOpenGraph = {
                                        haptics.tick()
                                        graphFocusNote = null
                                        showGraph = true
                                    },
                                    onExportAllZip = {
                                        haptics.tick()
                                        exportZipLauncher.launch(DEFAULT_ZIP_FILENAME)
                                    },
                                    onEmptyTrash = {
                                        haptics.warning()
                                        viewModel.emptyTrash()
                                    },
                                    onOpenCloudSync = {
                                        haptics.tick()
                                        viewModel.refreshSyncState(
                                            passphraseConfigured = syncPassphrase?.isNotEmpty() == true,
                                        )
                                        showCloudSync = true
                                    },
                                    onOpenVaultBackup = {
                                        haptics.tick()
                                        showVaultBackupDialog = true
                                    },
                                    onOpenAuditLog = {
                                        haptics.tick()
                                        showAuditLog = true
                                    },
                                    onOpenDonation = {
                                        if (!openExternalUrl(context, SupportLinks.DONATION_URL)) {
                                            scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
                                        }
                                    },
                                    onOpenAbout = { showAboutSheet = true },
                                )
                            }
                        }
                    }
                }

                if (showEditor) {
                    NoteEditorScreen(
                        initialNote = editingNote,
                        initialPlaintext = editorPlaintext,
                        unlockedPassphrase = null,
                        notebooks = uiState.notebooks,
                        allNotes = uiState.allNonTrashedNotes,
                        onSave = { note, plaintext, createRevision ->
                            latestEditorNote = note
                            latestEditorPlaintext = plaintext
                            viewModel.saveNote(note, plaintext, createRevision)
                        },
                        onLockNote = { noteId, passphrase ->
                            viewModel.lockNote(noteId, passphrase)
                            closeEditor()
                        },
                        onUnlockRemoveLock = { noteId, passphrase ->
                            viewModel.removeLock(noteId, passphrase) { result ->
                                result.onSuccess { decryptedPlaintext ->
                                    val unlocked = editingNote?.copy(
                                        isLocked = false,
                                        hasEncryptedPayload = false,
                                        contentMarkdown = decryptedPlaintext,
                                    )
                                    editingNote = unlocked
                                    editorPlaintext = decryptedPlaintext
                                    latestEditorNote = unlocked
                                    latestEditorPlaintext = decryptedPlaintext
                                }
                            }
                        },
                        onTogglePin = viewModel::togglePin,
                        onArchive = { note ->
                            if (note.isArchived) {
                                viewModel.unarchiveNote(note.id)
                            } else {
                                viewModel.archiveNote(note.id)
                            }
                            closeEditor()
                        },
                        onTrash = { note ->
                            viewModel.trashNote(note.id)
                            closeEditor()
                        },
                        onNavigateToWikilink = { targetTitle ->
                            val normalizedTarget = targetTitle.trim()
                            if (normalizedTarget.isEmpty()) return@NoteEditorScreen
                            val existing = uiState.allNonTrashedNotes.firstOrNull { candidate ->
                                !candidate.isTrashed &&
                                    candidate.title.trim().equals(normalizedTarget, ignoreCase = true)
                            }
                            if (existing != null) {
                                if (existing.isLocked || existing.hasEncryptedPayload) {
                                    closeEditor()
                                    unlockErrorRes = null
                                    pendingUnlockNote = existing
                                } else {
                                    openNoteForEditing(existing)
                                }
                            } else {
                                val currentId = editingNote?.id ?: 0L
                                if (currentId > 0L) {
                                    viewModel.clearUnlockedSession(currentId)
                                }
                                val draft = NoteItem(
                                    id = 0L,
                                    uid = "${UUID.randomUUID()}@pharos.local",
                                    notebookId = defaultNotebookId,
                                    title = normalizedTarget,
                                    contentMarkdown = "",
                                )
                                editingNote = draft
                                editorPlaintext = ""
                                latestEditorNote = draft
                                latestEditorPlaintext = ""
                                showEditor = true
                            }
                        },
                        onDismiss = closeEditor,
                        allTags = uiState.allTags,
                        revisions = editorRevisions,
                        attachments = editorAttachments,
                        hasAudioPermission = hasAudioPermission,
                        onRequestAudioPermission = {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onPickPhoto = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onSaveSketch = { relativePath, sizeBytes ->
                            val noteId = editingNote?.id ?: 0L
                            if (noteId > 0L) {
                                viewModel.addSketchAttachment(noteId, relativePath, sizeBytes)
                            }
                        },
                        onSaveVoiceMemo = { relativePath, sizeBytes, durationMillis ->
                            val noteId = editingNote?.id ?: 0L
                            if (noteId > 0L) {
                                viewModel.addVoiceMemoAttachment(noteId, relativePath, sizeBytes, durationMillis)
                            }
                        },
                        onDeleteAttachment = viewModel::deleteAttachment,
                        onExportNote = { format ->
                            val targetNote = latestEditorNote ?: editingNote
                            if (targetNote != null) {
                                val stem = NoteExportEngine.sanitizeFileName(targetNote.title)
                                pendingExportNote = targetNote
                                pendingExportPlaintext = latestEditorPlaintext
                                when (format) {
                                    NoteExportFormat.MARKDOWN -> exportNoteMdLauncher.launch("$stem.md")
                                    NoteExportFormat.PLAIN_TEXT -> exportNoteTxtLauncher.launch("$stem.txt")
                                    NoteExportFormat.HTML -> exportNoteHtmlLauncher.launch("$stem.html")
                                    NoteExportFormat.PDF -> exportNotePdfLauncher.launch("$stem.pdf")
                                }
                            }
                        },
                        onOpenBacklinks = {
                            graphFocusNote = latestEditorNote ?: editingNote
                            showGraph = true
                        },
                        onError = { message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                        },
                    )
                }

                if (showGraph) {
                    BackHandler {
                        showGraph = false
                        graphFocusNote = null
                    }
                    BacklinksAndGraphScreen(
                        notes = uiState.allNonTrashedNotes,
                        focusNote = graphFocusNote,
                        onOpenNote = { note ->
                            showGraph = false
                            graphFocusNote = null
                            openNoteForEditing(note)
                        },
                        onClose = {
                            showGraph = false
                            graphFocusNote = null
                        },
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .windowInsetsPadding(
                                WindowInsets.systemBars
                                    .union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Horizontal)
                            ),
                    )
                }
            }
        }
    }

    pendingUnlockNote?.let { lockedNote ->
        val displayTitle = lockedNote.title.ifBlank {
            stringResource(R.string.notes_list_untitled)
        }
        UnlockNoteDialog(
            noteTitle = displayTitle,
            isLoading = isUnlocking,
            errorRes = unlockErrorRes,
            onClearError = { unlockErrorRes = null },
            onSubmit = { passphraseChars ->
                if (isUnlocking) {
                    LockedNoteCrypto.wipeChars(passphraseChars)
                    return@UnlockNoteDialog
                }
                isUnlocking = true
                unlockErrorRes = null
                scope.launch {
                    val result = viewModel.unlockNoteContent(lockedNote.id, passphraseChars)
                    isUnlocking = false
                    result.onSuccess { decrypted ->
                        val prevId = editingNote?.id ?: 0L
                        if (prevId > 0L && prevId != lockedNote.id) {
                            viewModel.clearUnlockedSession(prevId)
                        }
                        pendingUnlockNote = null
                        editingNote = lockedNote
                        editorPlaintext = decrypted
                        latestEditorNote = lockedNote
                        latestEditorPlaintext = decrypted
                        showEditor = true
                    }.onFailure { error ->
                        unlockErrorRes = if (error is DecryptionAuthException) {
                            R.string.notes_unlock_dialog_wrong_passphrase
                        } else {
                            R.string.notes_unlock_dialog_error
                        }
                    }
                }
            },
            onDismiss = {
                if (!isUnlocking) {
                    pendingUnlockNote = null
                    unlockErrorRes = null
                }
            },
        )
    }

    if (showNotebookDialog) {
        NotebookEditorDialog(
            existing = editingNotebook,
            onSave = { name, colorArgb ->
                val target = editingNotebook
                if (target == null) {
                    viewModel.createNotebook(name, colorArgb)
                } else {
                    viewModel.updateNotebook(target.id, name, colorArgb)
                }
                showNotebookDialog = false
                editingNotebook = null
            },
            onDismiss = {
                showNotebookDialog = false
                editingNotebook = null
            },
        )
    }

    pendingDeleteNotebook?.let { notebook ->
        AlertDialog(
            onDismissRequest = { pendingDeleteNotebook = null },
            title = { Text(text = stringResource(R.string.notes_notebooks_delete_confirm_title)) },
            text = {
                Text(text = stringResource(R.string.notes_notebooks_delete_confirm_body, notebook.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteNotebook(notebook.id)
                        pendingDeleteNotebook = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.notes_notebooks_delete),
                        color = PharosTheme.colors.danger,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteNotebook = null }) {
                    Text(text = stringResource(R.string.notes_notebooks_cancel))
                }
            },
        )
    }

    if (showTemplatesSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTemplatesSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            NoteTemplatesSheetContent(
                onSelectTemplate = { title, body, tags ->
                    showTemplatesSheet = false
                    val currentId = editingNote?.id ?: 0L
                    if (currentId > 0L) {
                        viewModel.clearUnlockedSession(currentId)
                    }
                    val draft = NoteItem(
                        id = 0L,
                        uid = "${UUID.randomUUID()}@pharos.local",
                        notebookId = defaultNotebookId,
                        title = title,
                        contentMarkdown = body,
                        tags = tags,
                    )
                    editingNote = draft
                    editorPlaintext = body
                    latestEditorNote = draft
                    latestEditorPlaintext = body
                    showEditor = true
                },
                onDismiss = { showTemplatesSheet = false },
            )
        }
    }

    if (showVaultBackupDialog) {
        NotesVaultBackupActionDialog(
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
            onDismiss = { showVaultBackupDialog = false },
        )
    }

    val activePassphraseMode = passphraseDialogMode
    if (activePassphraseMode != null) {
        NotesVaultPassphraseDialog(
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
                when (activePassphraseMode) {
                    NotesPassphraseDialogMode.EXPORT_VAULT -> {
                        if (targetUri != null) {
                            viewModel.exportVaultToUri(targetUri, chars)
                        } else {
                            LockedNoteCrypto.wipeChars(chars)
                        }
                    }
                    NotesPassphraseDialogMode.IMPORT_VAULT -> {
                        if (targetUri != null) {
                            viewModel.importVaultFromUri(targetUri, chars)
                        } else {
                            LockedNoteCrypto.wipeChars(chars)
                        }
                    }
                    NotesPassphraseDialogMode.SYNC -> {
                        syncPassphrase?.fill('\u0000')
                        syncPassphrase = chars.copyOf()
                        LockedNoteCrypto.wipeChars(chars)
                        viewModel.refreshSyncState(passphraseConfigured = true)
                        if (shouldSyncNow) {
                            val activePass = syncPassphrase
                            if (activePass != null && activePass.isNotEmpty()) {
                                viewModel.syncNowWithSaf(activePass.copyOf())
                            }
                        }
                    }
                }
            },
        )
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PharosAboutSupportContent(
                appName = appName,
                versionName = BuildConfig.VERSION_NAME,
                editionLabel = editionLabel,
                onOpenUrl = { url ->
                    if (!openExternalUrl(context, url)) {
                        scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
                    }
                },
                onCopyText = { label, text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                    scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                },
            )
        }
    }
}

@Composable
private fun NotebooksTabContent(
    notebooks: List<Notebook>,
    noteCounts: Map<Long, Int>,
    onSelectNotebook: (Notebook) -> Unit,
    onCreateNotebook: () -> Unit,
    onEditNotebook: (Notebook) -> Unit,
    onRequestDeleteNotebook: (Notebook) -> Unit,
) {
    if (notebooks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(PharosSpacing.md),
            contentAlignment = Alignment.Center,
        ) {
            PharosEmptyState(
                icon = Icons.Outlined.Folder,
                title = stringResource(R.string.notes_notebooks_empty_title),
                description = stringResource(R.string.notes_notebooks_empty_desc),
                actionLabel = stringResource(R.string.notes_notebooks_new),
                onAction = onCreateNotebook,
            )
        }
        return
    }

    val canDeleteAny = notebooks.size > 1
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = PharosSpacing.screenHorizontal,
            end = PharosSpacing.screenHorizontal,
            top = PharosSpacing.md,
            bottom = PharosSpacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md),
    ) {
        item(key = "notebooks_header_action") {
            OutlinedButton(
                onClick = onCreateNotebook,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(ExternalIconSize),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(text = stringResource(R.string.notes_notebooks_new))
            }
        }

        item(key = "notebooks_group") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(PharosCornerRadius.surface),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    notebooks.forEachIndexed { index, notebook ->
                        val count = noteCounts[notebook.id] ?: 0
                        val canDelete = canDeleteAny && !notebook.isDefault
                        NotebookRow(
                            notebook = notebook,
                            noteCount = count,
                            canDelete = canDelete,
                            onClick = { onSelectNotebook(notebook) },
                            onEdit = { onEditNotebook(notebook) },
                            onDelete = { onRequestDeleteNotebook(notebook) },
                        )
                        if (index < notebooks.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotebookRow(
    notebook: Notebook,
    noteCount: Int,
    canDelete: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val countLabel = pluralStringResource(R.plurals.notes_count, noteCount, noteCount)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xs, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(NotebookColorDotSize)
                .clip(CircleShape)
                .background(Color(notebook.colorArgb))
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            ) {
                Text(
                    text = notebook.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (notebook.isDefault) {
                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.chip),
                        color = PharosTheme.colors.accentSoft,
                        modifier = Modifier.widthIn(max = DefaultBadgeMaxWidth),
                    ) {
                        Text(
                            text = stringResource(R.string.notes_notebooks_default_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = PharosTheme.colors.accentInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = countLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onEdit,
            modifier = Modifier.size(PharosSpacing.minTouchTarget),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.notes_notebooks_edit_action),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(ActionIconSize),
            )
        }
        if (canDelete) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.notes_notebooks_delete_action),
                    tint = PharosTheme.colors.danger,
                    modifier = Modifier.size(ActionIconSize),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotebookEditorDialog(
    existing: Notebook?,
    onSave: (name: String, colorArgb: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var selectedColor by remember(existing?.id) {
        mutableIntStateOf(existing?.colorArgb ?: DEFAULT_NOTEBOOK_COLOR_ARGB)
    }
    val canSave = name.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (existing == null) R.string.notes_notebooks_new_title
                    else R.string.notes_notebooks_edit_title
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(text = stringResource(R.string.notes_notebooks_name_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { if (canSave) onSave(name.trim(), selectedColor) }
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    Text(
                        text = stringResource(R.string.notes_notebooks_color_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                    ) {
                        NotebookColorOptions.forEach { option ->
                            val isSelected = option.colorArgb == selectedColor
                            val optionLabel = stringResource(option.labelRes)
                            Box(
                                modifier = Modifier
                                    .size(ColorSwatchSize)
                                    .clip(CircleShape)
                                    .background(Color(option.colorArgb))
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                width = SelectedRingWidth,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                shape = CircleShape,
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .semantics {
                                        contentDescription = optionLabel
                                        selected = isSelected
                                    }
                                    .clickable { selectedColor = option.colorArgb },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(ExternalIconSize),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), selectedColor) },
                enabled = canSave,
            ) {
                Text(text = stringResource(R.string.notes_notebooks_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_notebooks_cancel))
            }
        },
    )
}

@Composable
private fun UnlockNoteDialog(
    noteTitle: String,
    isLoading: Boolean,
    errorRes: Int?,
    onClearError: () -> Unit,
    onSubmit: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }

    val submitNow: () -> Unit = {
        val chars = passphrase.toCharArray()
        passphrase = ""
        onSubmit(chars)
    }

    AlertDialog(
        onDismissRequest = {
            passphrase = ""
            onDismiss()
        },
        icon = {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
            )
        },
        title = { Text(text = stringResource(R.string.notes_unlock_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = stringResource(R.string.notes_unlock_dialog_desc, noteTitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        if (errorRes != null) onClearError()
                    },
                    label = { Text(text = stringResource(R.string.notes_editor_passphrase_label)) },
                    singleLine = true,
                    enabled = !isLoading,
                    isError = errorRes != null,
                    supportingText = errorRes?.let { resId ->
                        { Text(text = stringResource(resId)) }
                    },
                    visualTransformation = if (showSecret) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (passphrase.isNotEmpty() && !isLoading) {
                                submitNow()
                            }
                        }
                    ),
                    trailingIcon = {
                        val toggleDesc = stringResource(
                            if (showSecret) R.string.notes_editor_passphrase_hide
                            else R.string.notes_editor_passphrase_show
                        )
                        IconButton(onClick = { showSecret = !showSecret }) {
                            Icon(
                                imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = toggleDesc,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = submitNow,
                enabled = passphrase.isNotEmpty() && !isLoading,
            ) {
                Text(text = stringResource(R.string.notes_unlock_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphrase = ""
                    onDismiss()
                },
                enabled = !isLoading,
            ) {
                Text(text = stringResource(R.string.notes_list_cancel))
            }
        },
    )
}

@Composable
private fun NotesVaultBackupActionDialog(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.notes_vault_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
                Text(
                    text = stringResource(R.string.notes_vault_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PharosGroupedSection {
                    PharosListRow(
                        title = stringResource(R.string.notes_vault_action_export),
                        subtitle = stringResource(R.string.notes_vault_action_export_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize),
                            )
                        },
                        onClick = onExport,
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    PharosListRow(
                        title = stringResource(R.string.notes_vault_action_import),
                        subtitle = stringResource(R.string.notes_vault_action_import_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize),
                            )
                        },
                        onClick = onImport,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.notes_action_close))
            }
        },
    )
}

@Composable
private fun NotesVaultPassphraseDialog(
    mode: NotesPassphraseDialogMode,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    val minLength = NotesSyncController.MIN_PASSPHRASE_LENGTH
    var passphrase by remember(mode) { mutableStateOf("") }
    var confirmPassphrase by remember(mode) { mutableStateOf("") }
    var visible by remember(mode) { mutableStateOf(false) }

    val requiresConfirm = mode == NotesPassphraseDialogMode.EXPORT_VAULT
    val requiresMinLength = mode != NotesPassphraseDialogMode.IMPORT_VAULT
    val isTooShort = requiresMinLength && passphrase.isNotEmpty() && passphrase.length < minLength
    val isMismatch = requiresConfirm && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val isValid = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> passphrase.length >= minLength && passphrase == confirmPassphrase
        NotesPassphraseDialogMode.IMPORT_VAULT -> passphrase.isNotEmpty()
        NotesPassphraseDialogMode.SYNC -> passphrase.length >= minLength
    }

    val titleRes = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> R.string.notes_passphrase_export_title
        NotesPassphraseDialogMode.IMPORT_VAULT -> R.string.notes_passphrase_import_title
        NotesPassphraseDialogMode.SYNC -> R.string.notes_passphrase_sync_title
    }
    val bodyText = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> stringResource(R.string.notes_passphrase_export_body, minLength)
        NotesPassphraseDialogMode.IMPORT_VAULT -> stringResource(R.string.notes_passphrase_import_body)
        NotesPassphraseDialogMode.SYNC -> stringResource(R.string.notes_passphrase_sync_body, minLength)
    }
    val confirmRes = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> R.string.notes_passphrase_export_confirm
        NotesPassphraseDialogMode.IMPORT_VAULT -> R.string.notes_passphrase_import_confirm
        NotesPassphraseDialogMode.SYNC -> R.string.notes_passphrase_continue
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
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.notes_passphrase_label)) },
                    singleLine = true,
                    isError = isTooShort,
                    supportingText = if (isTooShort) {
                        { Text(stringResource(R.string.notes_passphrase_min_length, minLength)) }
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
                        autoCorrectEnabled = false,
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { visible = !visible },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget),
                        ) {
                            Icon(
                                imageVector = if (visible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = stringResource(
                                    if (visible) R.string.notes_passphrase_hide_cd else R.string.notes_passphrase_show_cd
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (requiresConfirm) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = { Text(stringResource(R.string.notes_passphrase_confirm_label)) },
                        singleLine = true,
                        isError = isMismatch,
                        supportingText = if (isMismatch) {
                            { Text(stringResource(R.string.notes_passphrase_mismatch)) }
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
                            autoCorrectEnabled = false,
                        ),
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.fillMaxWidth(),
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
                    onConfirm(chars)
                },
            ) {
                Text(stringResource(confirmRes))
            }
        },
        dismissButton = {
            TextButton(onClick = clearAndDismiss) {
                Text(stringResource(R.string.notes_list_cancel))
            }
        },
    )
}
