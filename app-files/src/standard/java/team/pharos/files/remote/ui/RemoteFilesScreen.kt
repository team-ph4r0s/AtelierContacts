package team.pharos.files.remote.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.remote.HostKeyVerificationResult
import team.pharos.files.remote.RemoteAuditAdapter
import team.pharos.files.remote.RemoteAuthMode
import team.pharos.files.remote.RemoteClientFactory
import team.pharos.files.remote.RemoteConnectionStore
import team.pharos.files.remote.RemoteEntry
import team.pharos.files.remote.RemoteErrorCode
import team.pharos.files.remote.RemoteOpResult
import team.pharos.files.remote.RemotePathSanitizer
import team.pharos.files.remote.RemoteProfile
import team.pharos.files.remote.RemoteProtocol
import team.pharos.files.remote.RemoteSecret
import team.pharos.files.remote.RemoteSecretResult
import team.pharos.files.remote.RemoteStorageClient
import team.pharos.files.remote.SshKeyManager
import team.pharos.files.remote.TofuHostKeyStore

private val IconPlateSize = 40.dp
private val FileIconSize = 20.dp
private val SmallIconSize = 18.dp
private val ListBottomPadding = 88.dp
private const val MIME_ANY = "*/*"
private const val MAX_NAME_LENGTH = 120

/**
 * Executes [operation] against a freshly created [RemoteStorageClient] on [Dispatchers.IO].
 * Guarantees both `client.close()` and `secret.wipe()` execute in `finally`.
 */
internal suspend fun <T> executeWithRemoteClient(
    profile: RemoteProfile,
    connectionStore: RemoteConnectionStore,
    sshKeyManager: SshKeyManager,
    tofuStore: TofuHostKeyStore,
    auditAdapter: RemoteAuditAdapter,
    operation: (RemoteStorageClient) -> RemoteOpResult<T>
): RemoteOpResult<T> = withContext(Dispatchers.IO) {
    var secret: RemoteSecret? = null
    if (profile.authMode != RemoteAuthMode.GUEST) {
        when (val secretResult = connectionStore.getSecret(profile.id)) {
            is RemoteSecretResult.Success -> secret = secretResult.secret
            is RemoteSecretResult.NotFound -> secret = null
            is RemoteSecretResult.KeyInvalidated -> {
                return@withContext RemoteOpResult.Failure(
                    RemoteErrorCode.AUTH_FAILED,
                    secretResult.message
                )
            }
            is RemoteSecretResult.CorruptedOrTampered -> {
                return@withContext RemoteOpResult.Failure(
                    RemoteErrorCode.AUTH_FAILED,
                    secretResult.message
                )
            }
        }
    }

    var client: RemoteStorageClient? = null
    try {
        client = RemoteClientFactory.create(
            profile = profile,
            secret = secret,
            sshKeyManager = sshKeyManager,
            tofuStore = tofuStore,
            auditAdapter = auditAdapter
        )
        operation(client)
    } finally {
        try {
            client?.close()
        } catch (_: Exception) {
            // Best-effort close.
        }
        secret?.wipe()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteFilesScreen(
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val isRu = isRussianLocale()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    val dateFormatter = remember(locale) {
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale)
    }

    val connectionStore = remember(appContext) { RemoteConnectionStore(appContext) }
    val sshKeyManager = remember(appContext) { SshKeyManager(appContext) }
    val tofuStore = remember(appContext) { TofuHostKeyStore.fromContext(appContext) }
    val auditAdapter = remember(appContext) { RemoteAuditAdapter.create(appContext) }

    var profiles by remember { mutableStateOf<List<RemoteProfile>>(emptyList()) }
    var activeProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var currentPath by remember { mutableStateOf("/") }
    var entries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var transferStatus by remember { mutableStateOf<String?>(null) }

    var showSshKeysSheet by remember { mutableStateOf(false) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var profileToDelete by remember { mutableStateOf<RemoteProfile?>(null) }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var entryToRename by remember { mutableStateOf<RemoteEntry?>(null) }
    var entryToDelete by remember { mutableStateOf<RemoteEntry?>(null) }
    var pendingDownloadEntry by remember { mutableStateOf<RemoteEntry?>(null) }

    var pendingChallenge by remember { mutableStateOf<HostKeyVerificationResult?>(null) }
    var pendingRetryAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun reloadProfiles() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { connectionStore.listProfiles() }.getOrElse { emptyList() }
            }
            profiles = loaded
        }
    }

    LaunchedEffect(connectionStore) {
        reloadProfiles()
    }

    fun handleHostKeyChallenge(
        verification: HostKeyVerificationResult,
        retryAction: () -> Unit
    ) {
        haptics.warning()
        pendingRetryAction = retryAction
        pendingChallenge = verification
    }

    fun listDirectory(
        profile: RemoteProfile,
        targetPath: String,
        pullRefresh: Boolean = false
    ) {
        val safePath = runCatching { RemotePathSanitizer.normalize(targetPath) }.getOrDefault("/")
        if (pullRefresh) {
            isRefreshing = true
        } else {
            isLoading = true
        }
        errorMessage = null
        scope.launch {
            val result = executeWithRemoteClient(
                profile = profile,
                connectionStore = connectionStore,
                sshKeyManager = sshKeyManager,
                tofuStore = tofuStore,
                auditAdapter = auditAdapter
            ) { client ->
                client.list(safePath)
            }
            isLoading = false
            isRefreshing = false
            when (result) {
                is RemoteOpResult.Success -> {
                    activeProfile = profile
                    currentPath = safePath
                    entries = result.value.sortedWith(
                        compareByDescending<RemoteEntry> { it.isDirectory }
                            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    )
                }

                is RemoteOpResult.HostKeyChallenge -> {
                    handleHostKeyChallenge(result.verification) {
                        listDirectory(profile, safePath, pullRefresh = false)
                    }
                }

                is RemoteOpResult.Failure -> {
                    activeProfile = profile
                    haptics.warning()
                    errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                }
            }
        }
    }

    fun runUploadUri(profile: RemoteProfile, dirPath: String, uri: Uri) {
        isLoading = true
        errorMessage = null
        transferStatus = if (isRu) "Загрузка файла…" else "Uploading file…"
        scope.launch {
            val displayName = withContext(Dispatchers.IO) {
                resolveDisplayName(context, uri)
            }
            val safeName = SafFileHelper.sanitizeFileName(displayName, fallback = "upload.bin")
            val targetPath = try {
                RemotePathSanitizer.join(dirPath, safeName)
            } catch (_: IllegalArgumentException) {
                isLoading = false
                transferStatus = null
                errorMessage = if (isRu) "Недопустимое имя файла." else "Invalid file name."
                return@launch
            }
            val result = executeWithRemoteClient(
                profile = profile,
                connectionStore = connectionStore,
                sshKeyManager = sshKeyManager,
                tofuStore = tofuStore,
                auditAdapter = auditAdapter
            ) { client ->
                try {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: return@executeWithRemoteClient RemoteOpResult.Failure(
                            RemoteErrorCode.IO_ERROR,
                            if (isRu) "Не удалось открыть выбранный файл." else "Unable to open selected file."
                        )
                    stream.use { input ->
                        client.upload(targetPath, input)
                    }
                } catch (_: IOException) {
                    RemoteOpResult.Failure(
                        RemoteErrorCode.IO_ERROR,
                        if (isRu) "Ошибка чтения файла." else "Failed to read selected file."
                    )
                }
            }
            isLoading = false
            transferStatus = null
            when (result) {
                is RemoteOpResult.Success -> {
                    haptics.confirm()
                    onStatusMessage(
                        if (isRu) "Файл «$safeName» загружен" else "Uploaded '$safeName'"
                    )
                    listDirectory(profile, dirPath)
                }

                is RemoteOpResult.HostKeyChallenge -> {
                    handleHostKeyChallenge(result.verification) {
                        runUploadUri(profile, dirPath, uri)
                    }
                }

                is RemoteOpResult.Failure -> {
                    haptics.warning()
                    errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                }
            }
        }
    }

    fun runDownloadToUri(profile: RemoteProfile, entry: RemoteEntry, uri: Uri) {
        isLoading = true
        errorMessage = null
        transferStatus = if (isRu) "Скачивание «${entry.name}»…" else "Downloading '${entry.name}'…"
        scope.launch {
            val result = executeWithRemoteClient(
                profile = profile,
                connectionStore = connectionStore,
                sshKeyManager = sshKeyManager,
                tofuStore = tofuStore,
                auditAdapter = auditAdapter
            ) { client ->
                try {
                    SafFileHelper.openTruncatedOutputStream(context.contentResolver, uri).use { out ->
                        client.download(entry.path, out)
                    }
                } catch (_: IOException) {
                    RemoteOpResult.Failure(
                        RemoteErrorCode.IO_ERROR,
                        if (isRu) "Не удалось сохранить файл." else "Failed to write destination file."
                    )
                }
            }
            isLoading = false
            transferStatus = null
            when (result) {
                is RemoteOpResult.Success -> {
                    haptics.confirm()
                    onStatusMessage(
                        if (isRu) "Файл «${entry.name}» скачан" else "Downloaded '${entry.name}'"
                    )
                }

                is RemoteOpResult.HostKeyChallenge -> {
                    handleHostKeyChallenge(result.verification) {
                        runDownloadToUri(profile, entry, uri)
                    }
                }

                is RemoteOpResult.Failure -> {
                    haptics.warning()
                    errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                }
            }
        }
    }

    fun runMkdir(profile: RemoteProfile, dirPath: String, folderName: String) {
        val targetPath = try {
            RemotePathSanitizer.join(dirPath, folderName)
        } catch (_: IllegalArgumentException) {
            errorMessage = if (isRu) "Недопустимое имя папки." else "Invalid folder name."
            return
        }
        isLoading = true
        errorMessage = null
        scope.launch {
            val result = executeWithRemoteClient(
                profile = profile,
                connectionStore = connectionStore,
                sshKeyManager = sshKeyManager,
                tofuStore = tofuStore,
                auditAdapter = auditAdapter
            ) { client ->
                client.mkdir(targetPath)
            }
            isLoading = false
            when (result) {
                is RemoteOpResult.Success -> {
                    haptics.confirm()
                    onStatusMessage(if (isRu) "Папка создана" else "Folder created")
                    listDirectory(profile, dirPath)
                }

                is RemoteOpResult.HostKeyChallenge -> {
                    handleHostKeyChallenge(result.verification) {
                        runMkdir(profile, dirPath, folderName)
                    }
                }

                is RemoteOpResult.Failure -> {
                    haptics.warning()
                    errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                }
            }
        }
    }

    fun runRename(profile: RemoteProfile, entry: RemoteEntry, newName: String) {
        val parentDir = runCatching { RemotePathSanitizer.parent(entry.path) }.getOrDefault(currentPath)
        val destinationPath = try {
            RemotePathSanitizer.join(parentDir, newName)
        } catch (_: IllegalArgumentException) {
            errorMessage = if (isRu) "Недопустимое имя." else "Invalid name."
            return
        }
        isLoading = true
        errorMessage = null
        scope.launch {
            val result = executeWithRemoteClient(
                profile = profile,
                connectionStore = connectionStore,
                sshKeyManager = sshKeyManager,
                tofuStore = tofuStore,
                auditAdapter = auditAdapter
            ) { client ->
                client.rename(entry.path, destinationPath)
            }
            isLoading = false
            when (result) {
                is RemoteOpResult.Success -> {
                    haptics.confirm()
                    onStatusMessage(if (isRu) "Переименовано" else "Renamed")
                    listDirectory(profile, currentPath)
                }

                is RemoteOpResult.HostKeyChallenge -> {
                    handleHostKeyChallenge(result.verification) {
                        runRename(profile, entry, newName)
                    }
                }

                is RemoteOpResult.Failure -> {
                    haptics.warning()
                    errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                }
            }
        }
    }

    fun runDelete(profile: RemoteProfile, entry: RemoteEntry) {
        isLoading = true
        errorMessage = null
        scope.launch {
            val result = executeWithRemoteClient(
                profile = profile,
                connectionStore = connectionStore,
                sshKeyManager = sshKeyManager,
                tofuStore = tofuStore,
                auditAdapter = auditAdapter
            ) { client ->
                client.delete(entry.path, entry.isDirectory)
            }
            isLoading = false
            when (result) {
                is RemoteOpResult.Success -> {
                    haptics.warning()
                    onStatusMessage(if (isRu) "Удалено" else "Deleted")
                    listDirectory(profile, currentPath)
                }

                is RemoteOpResult.HostKeyChallenge -> {
                    handleHostKeyChallenge(result.verification) {
                        runDelete(profile, entry)
                    }
                }

                is RemoteOpResult.Failure -> {
                    haptics.warning()
                    errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                }
            }
        }
    }

    val uploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val profile = activeProfile ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            runUploadUri(profile, currentPath, uri)
        }
    }

    val downloadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MIME_ANY)
    ) { uri ->
        val profile = activeProfile
        val entry = pendingDownloadEntry
        pendingDownloadEntry = null
        if (uri != null && profile != null && entry != null) {
            runDownloadToUri(profile, entry, uri)
        }
    }

    BackHandler(enabled = activeProfile != null) {
        val profile = activeProfile ?: return@BackHandler
        if (currentPath != "/" && currentPath != profile.basePath) {
            val parent = runCatching { RemotePathSanitizer.parent(currentPath) }.getOrDefault("/")
            listDirectory(profile, parent)
        } else {
            activeProfile = null
            entries = emptyList()
            errorMessage = null
            transferStatus = null
        }
    }

    val connectedProfile = activeProfile
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = PharosSpacing.screenHorizontal)
    ) {
        if (connectedProfile == null) {
            RemoteProfilesListView(
                profiles = profiles,
                isRu = isRu,
                onAddConnection = {
                    haptics.tick()
                    editingProfile = null
                    showEditorSheet = true
                },
                onOpenSshKeys = {
                    haptics.tick()
                    showSshKeysSheet = true
                },
                onConnectProfile = { profile ->
                    haptics.tick()
                    entries = emptyList()
                    errorMessage = null
                    listDirectory(profile, profile.basePath)
                },
                onEditProfile = { profile ->
                    haptics.tick()
                    editingProfile = profile
                    showEditorSheet = true
                },
                onDeleteProfile = { profile ->
                    haptics.tick()
                    profileToDelete = profile
                }
            )
        } else {
            RemoteBrowserView(
                profile = connectedProfile,
                currentPath = currentPath,
                entries = entries,
                isLoading = isLoading,
                isRefreshing = isRefreshing,
                transferStatus = transferStatus,
                errorMessage = errorMessage,
                isRu = isRu,
                locale = locale,
                dateFormatter = dateFormatter,
                onDisconnect = {
                    haptics.tick()
                    activeProfile = null
                    entries = emptyList()
                    errorMessage = null
                    transferStatus = null
                },
                onNavigateUp = {
                    haptics.tick()
                    val parent = runCatching { RemotePathSanitizer.parent(currentPath) }.getOrDefault("/")
                    listDirectory(connectedProfile, parent)
                },
                onRefresh = {
                    haptics.tick()
                    listDirectory(connectedProfile, currentPath, pullRefresh = true)
                },
                onOpenDirectory = { dir ->
                    haptics.tick()
                    listDirectory(connectedProfile, dir.path)
                },
                onNewFolder = {
                    haptics.tick()
                    showNewFolderDialog = true
                },
                onUploadFile = {
                    haptics.tick()
                    uploadLauncher.launch(arrayOf(MIME_ANY))
                },
                onDownloadFile = { fileEntry ->
                    haptics.tick()
                    pendingDownloadEntry = fileEntry
                    downloadLauncher.launch(SafFileHelper.sanitizeFileName(fileEntry.name))
                },
                onRenameEntry = { entry ->
                    haptics.tick()
                    entryToRename = entry
                },
                onDeleteEntry = { entry ->
                    haptics.tick()
                    entryToDelete = entry
                },
                onRetry = {
                    listDirectory(connectedProfile, currentPath)
                }
            )
        }
    }

    if (showSshKeysSheet) {
        SshKeyManagerSheet(
            sshKeyManager = sshKeyManager,
            onDismiss = { showSshKeysSheet = false },
            onStatusMessage = onStatusMessage
        )
    }

    if (showEditorSheet) {
        RemoteConnectionEditorSheet(
            existingProfile = editingProfile,
            connectionStore = connectionStore,
            sshKeyManager = sshKeyManager,
            tofuStore = tofuStore,
            auditAdapter = auditAdapter,
            onSaved = { saved ->
                showEditorSheet = false
                editingProfile = null
                reloadProfiles()
                if (activeProfile?.id == saved.id) {
                    activeProfile = saved
                }
            },
            onDismiss = {
                showEditorSheet = false
                editingProfile = null
            },
            onStatusMessage = onStatusMessage
        )
    }

    val deleteProfileTarget = profileToDelete
    if (deleteProfileTarget != null) {
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            title = {
                Text(
                    text = if (isRu) "Удалить подключение?" else "Delete connection?",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Text(
                    text = if (isRu) {
                        "Профиль «${deleteProfileTarget.label}» и его сохранённые учётные данные будут удалены."
                    } else {
                        "Profile '${deleteProfileTarget.label}' and its saved credentials will be removed."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        profileToDelete = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                connectionStore.deleteProfile(deleteProfileTarget.id)
                            }
                            haptics.warning()
                            reloadProfiles()
                            onStatusMessage(
                                if (isRu) "Подключение удалено" else "Connection removed"
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PharosTheme.colors.danger),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = if (isRu) "Удалить" else "Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { profileToDelete = null },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = if (isRu) "Отмена" else "Cancel")
                }
            }
        )
    }

    if (showNewFolderDialog && connectedProfile != null) {
        RemoteNameInputDialog(
            title = if (isRu) "Новая папка" else "New folder",
            label = if (isRu) "Имя папки" else "Folder name",
            initialValue = "",
            confirmLabel = if (isRu) "Создать" else "Create",
            isRu = isRu,
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                runMkdir(connectedProfile, currentPath, name)
            }
        )
    }

    val renameTarget = entryToRename
    if (renameTarget != null && connectedProfile != null) {
        RemoteNameInputDialog(
            title = if (isRu) "Переименовать" else "Rename",
            label = if (isRu) "Новое имя" else "New name",
            initialValue = renameTarget.name,
            confirmLabel = if (isRu) "Сохранить" else "Rename",
            isRu = isRu,
            onDismiss = { entryToRename = null },
            onConfirm = { newName ->
                entryToRename = null
                runRename(connectedProfile, renameTarget, newName)
            }
        )
    }

    val deleteEntryTarget = entryToDelete
    if (deleteEntryTarget != null && connectedProfile != null) {
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = {
                Text(
                    text = if (isRu) "Удалить элемент?" else "Delete item?",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Text(
                    text = if (isRu) {
                        "«${deleteEntryTarget.name}» будет удалён с удалённого сервера."
                    } else {
                        "'${deleteEntryTarget.name}' will be deleted from the remote server."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        entryToDelete = null
                        runDelete(connectedProfile, deleteEntryTarget)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PharosTheme.colors.danger),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = if (isRu) "Удалить" else "Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { entryToDelete = null },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = if (isRu) "Отмена" else "Cancel")
                }
            }
        )
    }

    val challenge = pendingChallenge
    if (challenge != null) {
        TofuPromptDialog(
            verification = challenge,
            onTrustUnknown = { unknown ->
                val retry = pendingRetryAction
                pendingChallenge = null
                pendingRetryAction = null
                scope.launch {
                    val pinned = withContext(Dispatchers.IO) {
                        runCatching {
                            tofuStore.pin(
                                host = unknown.host,
                                port = unknown.port,
                                algorithm = unknown.algorithm,
                                fingerprintSha256 = unknown.fingerprintSha256
                            )
                        }
                    }
                    pinned.onSuccess {
                        retry?.invoke()
                    }.onFailure {
                        errorMessage = if (isRu) {
                            "Не удалось сохранить ключ сервера."
                        } else {
                            "Could not save server key."
                        }
                    }
                }
            },
            onReplaceMismatch = { mismatch ->
                val retry = pendingRetryAction
                pendingChallenge = null
                pendingRetryAction = null
                scope.launch {
                    val replaced = withContext(Dispatchers.IO) {
                        runCatching {
                            tofuStore.replacePin(
                                host = mismatch.host,
                                port = mismatch.port,
                                algorithm = mismatch.algorithm,
                                newFingerprintSha256 = mismatch.actualFingerprint
                            )
                        }
                    }
                    replaced.onSuccess {
                        retry?.invoke()
                    }.onFailure {
                        errorMessage = if (isRu) {
                            "Не удалось обновить ключ сервера."
                        } else {
                            "Could not update server key."
                        }
                    }
                }
            },
            onCancel = {
                pendingChallenge = null
                pendingRetryAction = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteProfilesListView(
    profiles: List<RemoteProfile>,
    isRu: Boolean,
    onAddConnection: () -> Unit,
    onOpenSshKeys: () -> Unit,
    onConnectProfile: (RemoteProfile) -> Unit,
    onEditProfile: (RemoteProfile) -> Unit,
    onDeleteProfile: (RemoteProfile) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = PharosSpacing.sm, bottom = ListBottomPadding),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        item {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Button(
                    onClick = onAddConnection,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(SmallIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Добавить сервер" else "Add server",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onOpenSshKeys,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        modifier = Modifier.size(SmallIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "SSH-ключи" else "SSH Keys",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (profiles.isEmpty()) {
            item {
                PharosEmptyState(
                    icon = Icons.Rounded.Cloud,
                    title = if (isRu) "Нет удалённых подключений" else "No remote connections",
                    description = if (isRu) {
                        "Добавьте сервер SFTP, FTPS, WebDAV или SMB для просмотра и обмена файлами."
                    } else {
                        "Add an SFTP, FTPS, WebDAV, or SMB server to browse and transfer files."
                    },
                    actionLabel = if (isRu) "Добавить сервер" else "Add server",
                    onAction = onAddConnection
                )
            }
        } else {
            item {
                PharosGroupedSection(
                    title = if (isRu) "Подключения" else "Connections"
                ) {
                    profiles.forEachIndexed { index, profile ->
                        RemoteProfileRow(
                            profile = profile,
                            isRu = isRu,
                            onConnect = { onConnectProfile(profile) },
                            onEdit = { onEditProfile(profile) },
                            onDelete = { onDeleteProfile(profile) }
                        )
                        if (index < profiles.lastIndex) {
                            PharosInsetDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteProfileRow(
    profile: RemoteProfile,
    isRu: Boolean,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isPlaintextFtp = profile.protocol == RemoteProtocol.FTP
    val accentColor = if (isPlaintextFtp) PharosTheme.colors.danger else MaterialTheme.colorScheme.primary

    PharosListRow(
        title = profile.label,
        subtitle = "${protocolShortBadge(profile.protocol)} • ${profile.host}:${profile.port}",
        meta = if (isPlaintextFtp) {
            if (isRu) "Без шифр." else "Plaintext"
        } else {
            null
        },
        leading = {
            Box(
                modifier = Modifier
                    .size(IconPlateSize)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(accentColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaintextFtp) Icons.Rounded.LockOpen else Icons.Rounded.Dns,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(FileIconSize)
                )
            }
        },
        trailing = {
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = if (isRu) "Действия" else "Actions"
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(if (isRu) "Подключиться" else "Connect") },
                        onClick = {
                            menuExpanded = false
                            onConnect()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isRu) "Изменить" else "Edit") },
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isRu) "Удалить" else "Delete",
                                color = PharosTheme.colors.danger
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = PharosTheme.colors.danger
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        },
        onClick = onConnect
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RemoteBrowserView(
    profile: RemoteProfile,
    currentPath: String,
    entries: List<RemoteEntry>,
    isLoading: Boolean,
    isRefreshing: Boolean,
    transferStatus: String?,
    errorMessage: String?,
    isRu: Boolean,
    locale: Locale,
    dateFormatter: DateTimeFormatter,
    onDisconnect: () -> Unit,
    onNavigateUp: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDirectory: (RemoteEntry) -> Unit,
    onNewFolder: () -> Unit,
    onUploadFile: () -> Unit,
    onDownloadFile: (RemoteEntry) -> Unit,
    onRenameEntry: (RemoteEntry) -> Unit,
    onDeleteEntry: (RemoteEntry) -> Unit,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDisconnect,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = if (isRu) "Назад к списку серверов" else "Back to servers"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.label,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${protocolShortBadge(profile.protocol)} • ${profile.host}:${profile.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = !isLoading && !isRefreshing,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = if (isRu) "Обновить" else "Refresh"
                )
            }
        }

        if (profile.protocol == RemoteProtocol.FTP) {
            PlaintextFtpWarningBanner(isRu = isRu)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(PharosCornerRadius.chip),
            color = PharosTheme.colors.surfaceSubtle,
            border = BorderStroke(0.5.dp, PharosTheme.colors.hairline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .padding(horizontal = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateUp,
                    enabled = currentPath != "/" && !isLoading,
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = if (isRu) "Уровень вверх" else "Up one level"
                    )
                }
                Text(
                    text = currentPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            OutlinedButton(
                onClick = onNewFolder,
                enabled = !isLoading,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CreateNewFolder,
                    contentDescription = null,
                    modifier = Modifier.size(SmallIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = if (isRu) "Папка" else "New folder",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onUploadFile,
                enabled = !isLoading,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Outlined.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(SmallIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = if (isRu) "Загрузить" else "Upload",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (transferStatus != null) {
            Text(
                text = transferStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (errorMessage != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                color = PharosTheme.colors.danger.copy(alpha = 0.12f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PharosSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(text = if (isRu) "Повтор" else "Retry")
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (entries.isEmpty() && !isLoading && errorMessage == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    PharosEmptyState(
                        icon = Icons.Rounded.Folder,
                        title = if (isRu) "Папка пуста" else "Folder is empty",
                        description = if (isRu) {
                            "Загрузите файл или создайте новую папку."
                        } else {
                            "Upload a file or create a new folder."
                        }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = ListBottomPadding)
                ) {
                    items(entries, key = { it.path }) { entry ->
                        RemoteEntryRow(
                            entry = entry,
                            isRu = isRu,
                            locale = locale,
                            dateFormatter = dateFormatter,
                            onTap = {
                                if (entry.isDirectory) {
                                    onOpenDirectory(entry)
                                } else {
                                    onDownloadFile(entry)
                                }
                            },
                            onDownload = { onDownloadFile(entry) },
                            onRename = { onRenameEntry(entry) },
                            onDelete = { onDeleteEntry(entry) }
                        )
                        PharosInsetDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteEntryRow(
    entry: RemoteEntry,
    isRu: Boolean,
    locale: Locale,
    dateFormatter: DateTimeFormatter,
    onTap: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val subtitle = buildString {
        if (entry.isDirectory) {
            append(if (isRu) "Папка" else "Folder")
        } else {
            append(SafFileHelper.formatFileSize(entry.sizeBytes, locale))
        }
        if (entry.modifiedAtMillis > 0L) {
            val formattedDate = runCatching {
                dateFormatter.format(
                    Instant.ofEpochMilli(entry.modifiedAtMillis).atZone(ZoneId.systemDefault())
                )
            }.getOrNull()
            if (!formattedDate.isNullOrBlank()) {
                append(" • ")
                append(formattedDate)
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onTap)
            .padding(horizontal = PharosSpacing.xxs, vertical = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(IconPlateSize)
                .clip(RoundedCornerShape(PharosCornerRadius.control))
                .background(
                    if (entry.isDirectory) {
                        PharosTheme.colors.accentSoft
                    } else {
                        PharosTheme.colors.surfaceSubtle
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (entry.isDirectory) {
                    Icons.Rounded.Folder
                } else {
                    Icons.AutoMirrored.Rounded.InsertDriveFile
                },
                contentDescription = null,
                tint = if (entry.isDirectory) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(FileIconSize)
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = if (isRu) "Действия" else "Actions"
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                if (!entry.isDirectory) {
                    DropdownMenuItem(
                        text = { Text(if (isRu) "Скачать" else "Download") },
                        leadingIcon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDownload()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (isRu) "Переименовать" else "Rename") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isRu) "Удалить" else "Delete",
                            color = PharosTheme.colors.danger
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = PharosTheme.colors.danger
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun RemoteNameInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmLabel: String,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val valueState = remember(initialValue) { mutableStateOf(initialValue) }
    var value by valueState
    val trimmed = value.trim()
    val valid = trimmed.isNotEmpty() && SafFileHelper.isValidEntryName(trimmed, MAX_NAME_LENGTH)

    DisposableEffect(valueState) {
        onDispose { valueState.value = "" }
    }

    AlertDialog(
        onDismissRequest = {
            valueState.value = ""
            onDismiss()
        },
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(MAX_NAME_LENGTH) },
                    label = { Text(label) },
                    singleLine = true,
                    isError = value.isNotEmpty() && !valid,
                    modifier = Modifier.fillMaxWidth()
                )
                if (value.isNotEmpty() && !valid) {
                    Text(
                        text = if (isRu) {
                            "Недопустимое имя файла или папки."
                        } else {
                            "Invalid file or folder name."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val submitted = trimmed
                    valueState.value = ""
                    onConfirm(submitted)
                },
                enabled = valid,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    valueState.value = ""
                    onDismiss()
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = if (isRu) "Отмена" else "Cancel")
            }
        }
    )
}

private fun resolveDisplayName(context: Context, uri: Uri): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "upload.bin"
}

internal fun localizedRemoteErrorMessage(code: RemoteErrorCode, isRu: Boolean): String = when (code) {
    RemoteErrorCode.AUTH_FAILED -> if (isRu) {
        "Не удалось выполнить вход. Проверьте учётные данные."
    } else {
        "Authentication failed. Check your credentials."
    }

    RemoteErrorCode.HOST_KEY_UNKNOWN -> if (isRu) {
        "Ключ сервера ещё не подтверждён."
    } else {
        "Server host key has not been verified yet."
    }

    RemoteErrorCode.HOST_KEY_MISMATCH -> if (isRu) {
        "Ключ сервера изменился. Проверьте подключение."
    } else {
        "Server host key changed. Verify the connection."
    }

    RemoteErrorCode.PLAINTEXT_BLOCKED -> if (isRu) {
        "Незашифрованное подключение заблокировано настройками профиля."
    } else {
        "Unencrypted connection is blocked by profile settings."
    }

    RemoteErrorCode.TLS_ERROR -> if (isRu) {
        "Не удалось установить защищённое соединение."
    } else {
        "Could not establish a secure connection."
    }

    RemoteErrorCode.CONNECTION_FAILED -> if (isRu) {
        "Не удалось подключиться к серверу."
    } else {
        "Could not connect to the server."
    }

    RemoteErrorCode.TIMEOUT -> if (isRu) {
        "Время ожидания ответа сервера истекло."
    } else {
        "The server timed out."
    }

    RemoteErrorCode.NOT_FOUND -> if (isRu) {
        "Файл или папка не найдены."
    } else {
        "File or folder not found."
    }

    RemoteErrorCode.PERMISSION_DENIED -> if (isRu) {
        "Недостаточно прав для выполнения операции."
    } else {
        "Permission denied for this operation."
    }

    RemoteErrorCode.INVALID_PATH -> if (isRu) {
        "Указан недопустимый путь."
    } else {
        "The specified path is invalid."
    }

    RemoteErrorCode.UNSUPPORTED -> if (isRu) {
        "Операция не поддерживается для этого подключения."
    } else {
        "This operation is not supported for this connection."
    }

    RemoteErrorCode.SIZE_LIMIT_EXCEEDED -> if (isRu) {
        "Файл превышает допустимый размер передачи."
    } else {
        "File exceeds the maximum transfer size."
    }

    RemoteErrorCode.IO_ERROR -> if (isRu) {
        "Ошибка передачи данных."
    } else {
        "Data transfer failed."
    }
}
