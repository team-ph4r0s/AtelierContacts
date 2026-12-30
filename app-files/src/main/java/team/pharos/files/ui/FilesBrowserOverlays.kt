package team.pharos.files.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.files.R
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileEntry

@Stable
internal class FilesBrowserOverlayState {
    var sheetEntry by mutableStateOf<FileEntry?>(null)
    var showCreateSheet by mutableStateOf(false)
    var showNewFolderDialog by mutableStateOf(false)
    var renameTarget by mutableStateOf<FileEntry?>(null)
    var deleteTargets by mutableStateOf<List<FileEntry>>(emptyList())
    var archiveTargets by mutableStateOf<List<FileEntry>>(emptyList())
    var archiveInitialFormat by mutableStateOf(ArchiveFormat.ZIP)
    var multiPropertiesTargets by mutableStateOf<List<FileEntry>>(emptyList())
    var extractVaultTarget by mutableStateOf<FileEntry?>(null)
}

@Composable
internal fun BrowserMultiSelectActionBarHost(
    isSelectionMode: Boolean,
    selectedCount: Int,
    selectedEntries: List<FileEntry>,
    isBusy: Boolean,
    isRu: Boolean,
    overlayState: FilesBrowserOverlayState,
    runActionGuarded: (() -> Unit) -> Unit,
    startPendingTransfer: (List<String>, Boolean) -> Unit,
    onOpenVault: () -> Unit,
    onShareEntry: (FileEntry) -> Unit,
    onShareEntries: ((List<FileEntry>) -> Unit)?,
    onShowMessage: (String) -> Unit,
    onClearSelection: () -> Unit
) {
    AnimatedVisibility(visible = isSelectionMode) {
        FilesMultiSelectActionBar(
            selectedCount = selectedCount,
            isRu = isRu,
            onCopy = {
                if (!isBusy && selectedEntries.isNotEmpty()) {
                    runActionGuarded {
                        startPendingTransfer(selectedEntries.map { it.path }, false)
                    }
                }
            },
            onMove = {
                if (!isBusy && selectedEntries.isNotEmpty()) {
                    runActionGuarded {
                        startPendingTransfer(selectedEntries.map { it.path }, true)
                    }
                }
            },
            onArchive = {
                if (!isBusy && selectedEntries.isNotEmpty()) {
                    runActionGuarded {
                        overlayState.archiveInitialFormat = ArchiveFormat.ZIP
                        overlayState.archiveTargets = selectedEntries
                    }
                }
            },
            onVault = {
                if (!isBusy) {
                    runActionGuarded {
                        if (selectedEntries.isNotEmpty()) {
                            overlayState.archiveInitialFormat = ArchiveFormat.PHVAULT
                            overlayState.archiveTargets = selectedEntries
                        } else {
                            onOpenVault()
                        }
                    }
                }
            },
            onShare = {
                runActionGuarded {
                    val shareableFiles = selectedEntries.filter { !it.isDirectory }
                    when {
                        shareableFiles.isEmpty() -> onShowMessage(
                            if (isRu) {
                                "Выберите файл, чтобы поделиться"
                            } else {
                                "Select a file to share"
                            }
                        )
                        shareableFiles.size == 1 -> onShareEntry(shareableFiles.first())
                        onShareEntries != null -> onShareEntries(shareableFiles)
                        else -> onShareEntry(shareableFiles.first())
                    }
                }
            },
            onTrash = {
                if (!isBusy && selectedEntries.isNotEmpty()) {
                    runActionGuarded {
                        overlayState.deleteTargets = selectedEntries
                    }
                }
            },
            onProperties = {
                runActionGuarded {
                    when {
                        selectedEntries.size == 1 -> overlayState.sheetEntry = selectedEntries.first()
                        selectedEntries.size > 1 -> overlayState.multiPropertiesTargets = selectedEntries
                    }
                }
            },
            onClear = onClearSelection
        )
    }
}

@Composable
internal fun BrowserCreateImportFab(
    visible: Boolean,
    isBusy: Boolean,
    isRu: Boolean,
    runActionGuarded: (() -> Unit) -> Unit,
    onOpenCreateSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.88f),
        exit = fadeOut() + scaleOut(targetScale = 0.88f),
        modifier = modifier
    ) {
        FloatingActionButton(
            onClick = {
                if (!isBusy) {
                    runActionGuarded {
                        haptics.tick()
                        onOpenCreateSheet()
                    }
                }
            },
            shape = RoundedCornerShape(PharosCornerRadius.surface),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 2.dp,
                pressedElevation = 4.dp
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = if (isRu) "Создать или импортировать" else "Create or import"
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilesBrowserOverlays(
    overlayState: FilesBrowserOverlayState,
    uiState: FilesUiState,
    effectiveRootPath: String,
    locale: Locale,
    isRu: Boolean,
    dateFormatters: FileDateFormatters,
    runActionGuarded: (() -> Unit) -> Unit,
    startPendingTransfer: (List<String>, Boolean) -> Unit,
    onShowRecentsChange: (Boolean) -> Unit,
    onNavigateTo: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (FileEntry, String) -> Unit,
    onDeleteEntries: (List<FileEntry>) -> Unit,
    onMoveToTrash: ((List<String>) -> Unit)?,
    onShareEntry: (FileEntry) -> Unit,
    onImportFile: () -> Unit,
    onCreateArchive: (paths: List<String>, name: String, format: ArchiveFormat, passphrase: CharArray?) -> Unit,
    onExtractArchive: (entry: FileEntry, passphrase: CharArray?) -> Unit,
    onComputeChecksums: suspend (FileEntry) -> Result<ChecksumResult>,
    onShowMessage: (String) -> Unit,
    onUploadToRemote: ((FileEntry) -> Unit)?,
    onOpenInPharosApp: ((FileEntry) -> Unit)?,
    onOpenInArca: ((FileEntry) -> Unit)?
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val scope = rememberCoroutineScope()
    var sheetActionDispatched by remember(overlayState.sheetEntry?.path) { mutableStateOf(false) }
    var checksumState by remember(overlayState.sheetEntry?.path) { mutableStateOf<ChecksumState>(ChecksumState.Idle) }

    if (overlayState.showCreateSheet) {
        val createSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { overlayState.showCreateSheet = false },
            sheetState = createSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CreateEntrySheetContent(
                onNewFolder = {
                    overlayState.showCreateSheet = false
                    haptics.tick()
                    onShowRecentsChange(false)
                    overlayState.showNewFolderDialog = true
                },
                onImportFile = {
                    overlayState.showCreateSheet = false
                    haptics.tick()
                    onShowRecentsChange(false)
                    onImportFile()
                }
            )
        }
    }

    overlayState.sheetEntry?.let { entry ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { overlayState.sheetEntry = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            FilePropertiesSheetContent(
                entry = entry,
                workspaceRootPath = effectiveRootPath,
                locale = locale,
                isRu = isRu,
                dateFormatters = dateFormatters,
                checksumState = checksumState,
                onOpenFolder = {
                    if (sheetActionDispatched) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    onShowRecentsChange(false)
                    onNavigateTo(entry.path)
                },
                onShare = {
                    if (sheetActionDispatched) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    onShareEntry(entry)
                },
                onOpenInArca = if (!entry.isDirectory && !isEncryptedVault(entry.name) && onOpenInArca != null) {
                    {
                        if (!sheetActionDispatched) {
                            sheetActionDispatched = true
                            overlayState.sheetEntry = null
                            haptics.tick()
                            onOpenInArca(entry)
                        }
                    }
                } else {
                    null
                },
                onOpenInPharosApp = if (!entry.isDirectory && onOpenInPharosApp != null && isPharosOpenableExtension(entry.name)) {
                    {
                        if (!sheetActionDispatched) {
                            sheetActionDispatched = true
                            overlayState.sheetEntry = null
                            haptics.tick()
                            onOpenInPharosApp(entry)
                        }
                    }
                } else {
                    null
                },
                onUploadToRemote = if (!entry.isDirectory && onUploadToRemote != null) {
                    {
                        if (!sheetActionDispatched && !uiState.isBusy) {
                            sheetActionDispatched = true
                            overlayState.sheetEntry = null
                            haptics.tick()
                            onUploadToRemote(entry)
                        }
                    }
                } else {
                    null
                },
                onCopy = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    haptics.tick()
                    startPendingTransfer(listOf(entry.path), false)
                },
                onMove = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    haptics.tick()
                    startPendingTransfer(listOf(entry.path), true)
                },
                onRename = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    overlayState.renameTarget = entry
                },
                onArchive = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    overlayState.archiveInitialFormat = ArchiveFormat.ZIP
                    overlayState.archiveTargets = listOf(entry)
                },
                onExtract = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    if (isEncryptedVault(entry.name)) {
                        overlayState.extractVaultTarget = entry
                    } else {
                        onExtractArchive(entry, null)
                    }
                },
                onComputeChecksums = {
                    if (checksumState is ChecksumState.Loading) return@FilePropertiesSheetContent
                    val requestedPath = entry.path
                    checksumState = ChecksumState.Loading
                    scope.launch {
                        val result = onComputeChecksums(entry)
                        if (overlayState.sheetEntry?.path == requestedPath) {
                            checksumState = result.fold(
                                onSuccess = { ChecksumState.Ready(it) },
                                onFailure = { ChecksumState.Failed(it.localizedMessage) }
                            )
                        }
                    }
                },
                onCopyChecksum = { label, digest ->
                    runActionGuarded {
                        copyToClipboard(context, label, digest)
                        haptics.tick()
                        onShowMessage(context.getString(R.string.files_checksum_copied, label))
                    }
                },
                onDelete = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    overlayState.sheetEntry = null
                    overlayState.deleteTargets = listOf(entry)
                }
            )
        }
    }

    if (overlayState.showNewFolderDialog) {
        val existingNames = remember(uiState.currentEntries) {
            uiState.currentEntries.mapTo(HashSet(uiState.currentEntries.size)) { it.name }
        }
        NameEntryDialog(
            title = stringResource(R.string.files_dialog_new_folder_title),
            fieldLabel = stringResource(R.string.files_dialog_folder_name_label),
            confirmLabel = stringResource(R.string.files_dialog_create),
            initialValue = "",
            existingNames = existingNames,
            isRu = isRu,
            disallowUnchanged = false,
            isBusy = uiState.isBusy,
            onDismiss = { overlayState.showNewFolderDialog = false },
            onConfirm = { name ->
                overlayState.showNewFolderDialog = false
                haptics.confirm()
                onCreateFolder(name)
            }
        )
    }

    overlayState.renameTarget?.let { target ->
        val siblingNames = remember(uiState.currentEntries, target.path) {
            uiState.currentEntries.asSequence()
                .filter { it.path != target.path }
                .mapTo(HashSet()) { it.name }
        }
        NameEntryDialog(
            title = stringResource(R.string.files_dialog_rename_title),
            fieldLabel = stringResource(R.string.files_dialog_name_label),
            confirmLabel = stringResource(R.string.files_dialog_save),
            initialValue = target.name,
            existingNames = siblingNames,
            isRu = isRu,
            disallowUnchanged = true,
            isBusy = uiState.isBusy,
            onDismiss = { overlayState.renameTarget = null },
            onConfirm = { nextName ->
                overlayState.renameTarget = null
                haptics.confirm()
                onRenameEntry(target, nextName)
            }
        )
    }

    if (overlayState.deleteTargets.isNotEmpty()) {
        DeleteConfirmDialog(
            entries = overlayState.deleteTargets,
            isBusy = uiState.isBusy,
            onDismiss = { overlayState.deleteTargets = emptyList() },
            onConfirm = {
                val confirmed = overlayState.deleteTargets
                if (confirmed.isEmpty()) return@DeleteConfirmDialog
                overlayState.deleteTargets = emptyList()
                haptics.warning()
                if (onMoveToTrash != null) {
                    onMoveToTrash(confirmed.map { it.path })
                } else {
                    onDeleteEntries(confirmed)
                }
            }
        )
    }

    if (overlayState.multiPropertiesTargets.isNotEmpty()) {
        MultiSelectionPropertiesDialog(
            entries = overlayState.multiPropertiesTargets,
            locale = locale,
            isRu = isRu,
            onDismiss = { overlayState.multiPropertiesTargets = emptyList() }
        )
    }

    if (overlayState.archiveTargets.isNotEmpty()) {
        CreateArchiveDialog(
            entries = overlayState.archiveTargets,
            initialFormat = overlayState.archiveInitialFormat,
            isBusy = uiState.isBusy,
            onValidationError = { haptics.warning() },
            onTogglePassphraseVisibility = { haptics.tick() },
            onDismiss = { overlayState.archiveTargets = emptyList() },
            onConfirm = { name, format, passphrase ->
                val paths = overlayState.archiveTargets.map { it.path }
                if (paths.isEmpty()) {
                    passphrase?.fill('\u0000')
                    overlayState.archiveTargets = emptyList()
                    return@CreateArchiveDialog
                }
                overlayState.archiveTargets = emptyList()
                haptics.confirm()
                onCreateArchive(paths, name, format, passphrase)
            }
        )
    }

    overlayState.extractVaultTarget?.let { target ->
        ExtractVaultPassphraseDialog(
            entry = target,
            isBusy = uiState.isBusy,
            onTogglePassphraseVisibility = { haptics.tick() },
            onDismiss = { overlayState.extractVaultTarget = null },
            onConfirm = { passphrase ->
                overlayState.extractVaultTarget = null
                haptics.confirm()
                onExtractArchive(target, passphrase)
            }
        )
    }
}
