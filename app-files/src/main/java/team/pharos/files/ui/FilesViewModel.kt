package team.pharos.files.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.DirectoryVaultEngine
import team.pharos.crypto.DirectoryVaultKeyHandle
import team.pharos.crypto.VaultCipherSuite
import team.pharos.crypto.VaultNodeEntry
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.FileTab
import team.pharos.files.core.FileTransferQueue
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.core.StorageRootType
import team.pharos.files.core.TransferKind
import team.pharos.files.core.VaultInspectionResult
import team.pharos.files.data.DeviceStorageVolumeProvider
import team.pharos.files.data.FilesRepository
import team.pharos.files.data.FilesTrashManager
import team.pharos.files.data.PHAROS_FILES_PREFS_NAME
import team.pharos.files.data.TrashEntry
import team.pharos.files.data.sortEntries
import team.pharos.files.vault.DirectoryVaultRegistry
import team.pharos.files.vault.RegisteredVaultInfo
import team.pharos.files.vault.VaultSessionManager
import team.pharos.interop.ArcaInstallStatus
import team.pharos.interop.ArcaSafeOpener
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncDatabase
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.PersistentNetworkAudit

private const val KEY_USE_GRID_VIEW = "pref_use_grid_view"
private const val KEY_SHOW_HIDDEN_FILES = "pref_show_hidden_files"
private const val KEY_SORT_BY = "pref_sort_by"
private const val KEY_SORT_DIR = "pref_sort_dir"
private const val KEY_ALL_FILES_ONBOARDING_DISMISSED = "pref_all_files_onboarding_dismissed"
private const val SEARCH_DEBOUNCE_MS = 150L
private const val AUDIT_LIMIT = 200
private const val TRASH_DIR_NAME = ".pharos_trash"
private const val MAX_VAULT_TEXT_PREVIEW_BYTES = 128 * 1024
private const val MAX_VAULT_TEXT_PREVIEW_FILE_BYTES = 2L * 1024L * 1024L
private const val MAX_VAULT_IMPORT_NAME_BYTES = 200
private const val MAX_VAULT_COLLISION_ATTEMPTS = 1000
private const val DEFAULT_VAULT_IMPORT_NAME = "file"
private const val DEFAULT_VAULT_MIME_TYPE = "*/*"
private val VAULT_TEXT_PREVIEW_EXTENSIONS = setOf(
    "txt", "md", "markdown", "log", "csv", "json", "xml", "yaml", "yml",
    "ini", "conf", "cfg", "properties", "toml", "kt", "kts", "java", "py",
    "js", "jsx", "ts", "tsx", "html", "htm", "css", "sql", "sh", "c", "cpp",
    "h", "hpp", "rs", "go", "gradle", "env", "rtf"
)

sealed interface VaultArcaHandoffEvent {
    val id: Long

    data class Ready(
        override val id: Long,
        val contentUri: Uri,
        val mimeType: String,
        val displayName: String
    ) : VaultArcaHandoffEvent

    data class Blocked(
        override val id: Long,
        val fileName: String,
        val isUntrusted: Boolean
    ) : VaultArcaHandoffEvent
}

class FilesViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PHAROS_FILES_PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = FilesRepository(appContext, prefs)
    private val vaultRegistry = DirectoryVaultRegistry(appContext)
    private val transferQueue = FileTransferQueue(viewModelScope)
    private val trashManager = FilesTrashManager(File(appContext.filesDir, TRASH_DIR_NAME))
    private val syncDao = SyncDatabase.getInstance(appContext).syncDao()
    private val networkAuditLogger = PersistentNetworkAudit.getOrCreate(appContext)
    private val fileActionGuard = IdempotentActionGuard()
    private val keyedActionGuard = KeyedActionGuard<String>()
    private val activeTrashEntryIds = ConcurrentHashMap.newKeySet<String>()
    private val activeBusyCount = AtomicInteger(0)
    private val vaultArcaEventSeq = AtomicLong(0L)

    private val _pendingVaultArcaEvent = MutableStateFlow<VaultArcaHandoffEvent?>(null)
    val pendingVaultArcaEvent: StateFlow<VaultArcaHandoffEvent?> = _pendingVaultArcaEvent.asStateFlow()

    private val initialSortBy = readSortBy()
    private val initialSortDir = readSortDir()
    private val initialGridView = prefs.getBoolean(KEY_USE_GRID_VIEW, false)
    private val initialShowHidden = prefs.getBoolean(KEY_SHOW_HIDDEN_FILES, false)
    private val initialOpenFilesOnlyInArca = repository.isOpenFilesOnlyInArca()
    private val initialAllFilesOnboardingDismissed =
        prefs.getBoolean(KEY_ALL_FILES_ONBOARDING_DISMISSED, false)
    private val initialTab = FileTab(
        id = UUID.randomUUID().toString(),
        title = msg("Файлы", "Files"),
        directoryPath = "",
        rootId = DeviceStorageVolumeProvider.ROOT_ID_SANDBOX
    )

    private val _uiState = MutableStateFlow(
        FilesUiState(
            tabs = listOf(initialTab),
            activeTabIndex = 0,
            workspaceRootPath = "",
            currentDirectoryPath = "",
            sortBy = initialSortBy,
            sortDir = initialSortDir,
            useGridView = initialGridView,
            showHiddenFiles = initialShowHidden,
            openFilesOnlyInArca = initialOpenFilesOnlyInArca,
            allFilesOnboardingDismissed = initialAllFilesOnboardingDismissed
        )
    )
    val uiState: StateFlow<FilesUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var refreshJob: Job? = null
    private var vaultRefreshJob: Job? = null
    private var navigateJob: Job? = null
    private var sortJob: Job? = null
    private var auditJob: Job? = null
    private var arcaStatusJob: Job? = null
    private var storageAccessJob: Job? = null
    private var recentFilesJob: Job? = null
    private var trashRefreshJob: Job? = null
    private var registeredVaultsJob: Job? = null
    private var vaultFolderJob: Job? = null
    private var hasInitializedStorageRoots = false

    private val isRu: Boolean
        get() = Locale.getDefault().language == "ru"

    init {
        observeTransferTasks()
        observeVaultSessions()
        refreshRegisteredVaults()
        initializeTrash()
        refreshStorageAccess()
        observeAuditLog()
        refreshArcaStatus()
    }

    fun refreshStorageAccess() {
        val snapshot = _uiState.value
        val languageRu = isRu
        storageAccessJob?.cancel()
        storageAccessJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable { VaultSessionManager.sweepStaleHandoffCache(appContext) }
                    runCatchingCancellable {
                        appContext.cacheDir?.let { FilesRepository.sweepExternalHandoffCache(it) }
                    }
                    runCatchingCancellable { VaultSessionManager.sweepExpiredSessions(appContext) }
                    val sandboxRoot = repository.workspaceRoot
                    val sandboxPath = sandboxRoot.canonicalPath
                    val accessStatus = DeviceStorageVolumeProvider.checkStorageAccess(appContext)
                    val roots = DeviceStorageVolumeProvider.listStorageRoots(
                        context = appContext,
                        sandboxRoot = sandboxRoot,
                        isRu = languageRu
                    )
                    val allowedRootFiles = roots
                        .filter { root ->
                            root.type != StorageRootType.SAF &&
                                root.type != StorageRootType.REMOTE &&
                                root.type != StorageRootType.VAULT
                        }
                        .map { File(it.rootPath) }
                    repository.updateAllowedRoots(allowedRootFiles)
                    val effectiveDefaultPath = repository.getEffectiveDefaultRoot(roots)
                    val onboardingDismissed = prefs.getBoolean(
                        KEY_ALL_FILES_ONBOARDING_DISMISSED,
                        false
                    )
                    val currentDirValid = snapshot.currentDirectoryPath.isNotBlank() &&
                        isReadableContainedDirectory(snapshot.currentDirectoryPath)
                    val invalidTabPaths = buildSet {
                        for (tab in snapshot.tabs) {
                            if (tab.directoryPath.isNotBlank() &&
                                !isReadableContainedDirectory(tab.directoryPath)
                            ) {
                                add(tab.directoryPath)
                            }
                        }
                    }
                    StorageAccessRefreshResult(
                        sandboxRootPath = sandboxPath,
                        accessStatus = accessStatus,
                        storageRoots = roots,
                        effectiveDefaultPath = effectiveDefaultPath,
                        onboardingDismissed = onboardingDismissed,
                        currentDirValid = currentDirValid,
                        invalidTabPaths = invalidTabPaths
                    )
                }
            }.onSuccess { result ->
                applyStorageAccessRefresh(result, snapshot.currentDirectoryPath)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (!hasInitializedStorageRoots) {
                    refreshCurrent()
                }
            }
        }
    }

    fun selectStorageRoot(root: StorageRoot) {
        if (root.type == StorageRootType.VAULT) {
            _uiState.update { state ->
                state.copy(
                    activeTab = PharosFilesTab.VAULT,
                    isDrawerOpen = false,
                    showTrashView = false
                )
            }
            refreshVaultFiles()
            refreshRegisteredVaults()
            return
        }
        if (root.type == StorageRootType.SAF ||
            root.type == StorageRootType.REMOTE ||
            root.rootPath.isBlank()
        ) {
            setDrawerOpen(false)
            return
        }
        navigateJob?.cancel()
        sortJob?.cancel()
        _uiState.update { state ->
            state.copy(
                isDrawerOpen = false,
                showTrashView = false
            )
        }
        navigateJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val resolved = repository.resolveContained(root.rootPath)
                    if (resolved.isDirectory && resolved.canRead()) resolved.canonicalPath else null
                }
            }.onSuccess { safeDir ->
                if (safeDir == null) {
                    showMessage(msg("Хранилище недоступно", "Storage is unavailable"))
                    return@onSuccess
                }
                applyNavigatedDirectory(
                    safeDir = safeDir,
                    explicitRootId = root.id,
                    explicitTitle = root.label.takeIf { it.isNotBlank() },
                    switchToBrowseTab = true
                )
            }.onFailure { error ->
                showMessage(
                    userErrorMessage(error, msg("Не удалось открыть хранилище", "Could not open storage"))
                )
            }
        }
    }

    fun dismissAllFilesOnboarding() {
        prefs.edit { putBoolean(KEY_ALL_FILES_ONBOARDING_DISMISSED, true) }
        _uiState.update { state ->
            if (state.allFilesOnboardingDismissed) {
                state
            } else {
                state.copy(allFilesOnboardingDismissed = true)
            }
        }
    }

    fun setRecentFilter(filter: RecentMediaFilter) {
        _uiState.update { state ->
            if (state.recentFilter == filter) {
                state
            } else {
                state.copy(recentFilter = filter)
            }
        }
    }

    fun refreshRecentFiles() {
        val showHidden = _uiState.value.showHiddenFiles
        recentFilesJob?.cancel()
        recentFilesJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    repository.ensureWorkspaceInitialized()
                    repository.listRecentFiles(showHidden = showHidden)
                }
            }.onSuccess { recents ->
                _uiState.update { state ->
                    if (state.showHiddenFiles == showHidden) {
                        state.copy(recentFiles = recents)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun openDownloadsDirectory(): Boolean {
        val stateSnapshot = _uiState.value
        val hasAllFilesAccess = stateSnapshot.storageAccessStatus != StorageAccessStatus.SAF_OR_SANDBOX_ONLY
        val internalRoot = stateSnapshot.storageRoots.firstOrNull {
            it.type == StorageRootType.INTERNAL && it.isPrimary
        } ?: stateSnapshot.storageRoots.firstOrNull {
            it.type == StorageRootType.INTERNAL
        }
        if (!hasAllFilesAccess || internalRoot == null) {
            return false
        }
        openCategoryDirectory(RecentMediaFilter.ALL)
        return true
    }

    fun openCategoryDirectory(filter: RecentMediaFilter) {
        val stateSnapshot = _uiState.value
        val candidates = publicFolderCandidatesFor(filter)
        val internalRoot = stateSnapshot.storageRoots.firstOrNull {
            it.type == StorageRootType.INTERNAL && it.isPrimary
        } ?: stateSnapshot.storageRoots.firstOrNull {
            it.type == StorageRootType.INTERNAL
        }

        if (internalRoot == null || candidates.isEmpty()) {
            if (filter == RecentMediaFilter.ALL &&
                stateSnapshot.storageAccessStatus == StorageAccessStatus.SAF_OR_SANDBOX_ONLY
            ) {
                showMessage(
                    msg(
                        "Чтобы открыть «Загрузки», разрешите доступ ко всем файлам",
                        "Allow access to all files to open Downloads"
                    )
                )
            } else {
                switchToRecentsWithFilter(filter)
            }
            return
        }

        navigateJob?.cancel()
        sortJob?.cancel()
        navigateJob = viewModelScope.launch {
            val accessibleFolder = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    candidates.firstNotNullOfOrNull { folderName ->
                        val candidate = File(internalRoot.rootPath, folderName)
                        val resolved = runCatchingCancellable {
                            repository.resolveContained(candidate.path)
                        }.getOrNull()
                        if (resolved != null &&
                            resolved.exists() &&
                            resolved.isDirectory &&
                            resolved.canRead()
                        ) {
                            resolved.canonicalPath
                        } else {
                            null
                        }
                    }
                }
            }.getOrNull()

            if (accessibleFolder != null) {
                applyNavigatedDirectory(
                    safeDir = accessibleFolder,
                    explicitRootId = internalRoot.id,
                    switchToBrowseTab = true
                )
            } else if (filter == RecentMediaFilter.ALL) {
                showMessage(
                    msg(
                        "Папка «Загрузки» недоступна",
                        "Downloads folder is unavailable"
                    )
                )
            } else {
                switchToRecentsWithFilter(filter)
            }
        }
    }

    fun setDrawerOpen(open: Boolean) {
        _uiState.update { state ->
            if (state.isDrawerOpen == open) {
                state
            } else {
                state.copy(isDrawerOpen = open)
            }
        }
    }

    fun setShowTrashView(show: Boolean) {
        _uiState.update { state ->
            val nextTab = if (show) PharosFilesTab.BROWSE else state.activeTab
            val nextDrawerOpen = if (show) false else state.isDrawerOpen
            val nextSelected = if (show) emptySet() else state.selectedPaths
            val nextPreview = if (show) null else state.previewEntry
            if (state.showTrashView == show &&
                state.activeTab == nextTab &&
                state.isDrawerOpen == nextDrawerOpen &&
                state.selectedPaths == nextSelected &&
                state.previewEntry == nextPreview
            ) {
                state
            } else {
                state.copy(
                    activeTab = nextTab,
                    showTrashView = show,
                    isDrawerOpen = nextDrawerOpen,
                    selectedPaths = nextSelected,
                    previewEntry = nextPreview
                )
            }
        }
        if (show) {
            refreshTrash()
        }
    }

    fun cancelTransferTask(id: String) {
        transferQueue.cancel(id)
    }

    fun dismissTransferTask(id: String) {
        transferQueue.dismiss(id)
    }

    fun openQuickPreview(entry: FileEntry?) {
        _uiState.update { state ->
            if (state.previewEntry == entry) {
                state
            } else {
                state.copy(previewEntry = entry)
            }
        }
    }

    fun dismissQuickPreview() {
        _uiState.update { state ->
            if (state.previewEntry == null) {
                state
            } else {
                state.copy(previewEntry = null)
            }
        }
    }

    fun refreshTrash() {
        trashRefreshJob?.cancel()
        trashRefreshJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    trashManager.listTrash()
                }
            }.onSuccess { entries ->
                _uiState.update { state ->
                    if (state.trashEntries == entries) {
                        state
                    } else {
                        state.copy(trashEntries = entries)
                    }
                }
            }
        }
    }

    fun moveSelectedToTrash(paths: List<String>) {
        val uniquePaths = paths.filter { it.isNotBlank() }.distinct()
        if (uniquePaths.isEmpty()) return
        val pathSet = uniquePaths.toHashSet()
        _uiState.update { state ->
            val nextSelected = if (state.selectedPaths.isEmpty()) {
                state.selectedPaths
            } else {
                state.selectedPaths - pathSet
            }
            val nextPreview = state.previewEntry?.takeUnless { it.path in pathSet }
            if (nextSelected == state.selectedPaths && nextPreview == state.previewEntry) {
                state
            } else {
                state.copy(selectedPaths = nextSelected, previewEntry = nextPreview)
            }
        }
        val title = if (uniquePaths.size == 1) {
            val name = File(uniquePaths.first()).name.ifBlank { msg("объект", "item") }
            msg("В корзину: $name", "Move to Trash: $name")
        } else {
            msg(
                "В корзину: ${uniquePaths.size} ${countItemsRu(uniquePaths.size)}",
                "Move to Trash: ${uniquePaths.size} ${countItemsEn(uniquePaths.size)}"
            )
        }
        val initialTotal = if (uniquePaths.size > 1) uniquePaths.size else 0
        transferQueue.enqueue(
            kind = TransferKind.TRASH,
            title = title,
            totalItems = initialTotal,
            isCancellable = true
        ) { reporter ->
            var movedCount = 0
            try {
                withContext(Dispatchers.IO) {
                    val allowedRoots = repository.getAllowedRootsSnapshot()
                    for (path in uniquePaths) {
                        coroutineContext.ensureActive()
                        if (uniquePaths.size > 1) {
                            reporter.reportProgress(completedItems = movedCount, totalItems = uniquePaths.size)
                        }
                        trashManager.moveToTrash(File(path), allowedRoots)
                        movedCount++
                        reporter.reportProgress(completedItems = movedCount, totalItems = uniquePaths.size)
                    }
                }
                showMessage(
                    if (movedCount == 1) {
                        msg(
                            "Перемещено в корзину (хранится 30 дней)",
                            "Moved to Trash (kept for 30 days)"
                        )
                    } else {
                        msg(
                            "В корзине: $movedCount ${countItemsRu(movedCount)}",
                            "Moved $movedCount ${countItemsEn(movedCount)} to Trash"
                        )
                    }
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(
                    userErrorMessage(error, msg("Не удалось переместить в корзину", "Could not move to Trash"))
                )
                throw error
            } finally {
                if (movedCount > 0) {
                    refreshCurrent()
                    refreshRecentFiles()
                    refreshTrash()
                }
            }
        }
    }

    fun restoreFromTrash(entry: TrashEntry) {
        if (!viewModelScope.isActive) return
        if (!activeTrashEntryIds.add(entry.id)) return
        val title = msg("Восстановление: ${entry.originalName}", "Restoring: ${entry.originalName}")
        transferQueue.enqueue(
            kind = TransferKind.RESTORE,
            title = title,
            totalItems = 0,
            isCancellable = true
        ) { reporter ->
            try {
                val restored = withContext(Dispatchers.IO) {
                    coroutineContext.ensureActive()
                    val allowedRoots = repository.getAllowedRootsSnapshot()
                    val fallbackDir = repository.ensureWorkspaceInitialized()
                    trashManager.restoreFromTrash(entry.id, allowedRoots, fallbackDir)
                }
                reporter.reportProgress(completedItems = 1, totalItems = 1)
                showMessage(
                    msg("Восстановлено: «${restored.name}»", "Restored \"${restored.name}\"")
                )
                refreshTrash()
                refreshCurrent()
                refreshRecentFiles()
            } catch (error: CancellationException) {
                refreshTrash()
                throw error
            } catch (error: Exception) {
                refreshTrash()
                showMessage(
                    userErrorMessage(error, msg("Не удалось восстановить объект", "Could not restore item"))
                )
                throw error
            } finally {
                activeTrashEntryIds.remove(entry.id)
            }
        }
    }

    fun deleteFromTrashPermanently(entry: TrashEntry) {
        if (!viewModelScope.isActive) return
        if (!activeTrashEntryIds.add(entry.id)) return
        val title = msg("Удаление: ${entry.originalName}", "Deleting: ${entry.originalName}")
        transferQueue.enqueue(
            kind = TransferKind.DELETE,
            title = title,
            totalItems = 0,
            isCancellable = false
        ) { reporter ->
            try {
                val deleted = withContext(Dispatchers.IO) {
                    trashManager.deletePermanently(entry.id)
                }
                reporter.reportProgress(completedItems = 1, totalItems = 1)
                refreshTrash()
                if (deleted) {
                    showMessage(
                        msg("Удалено навсегда: «${entry.originalName}»", "Deleted permanently: \"${entry.originalName}\"")
                    )
                }
            } catch (error: CancellationException) {
                refreshTrash()
                throw error
            } catch (error: Exception) {
                refreshTrash()
                showMessage(
                    userErrorMessage(error, msg("Не удалось удалить объект", "Could not delete item"))
                )
                throw error
            } finally {
                activeTrashEntryIds.remove(entry.id)
            }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            val result = runGuardedBusy("trash_empty", exclusive = true) {
                trashManager.emptyTrash()
            } ?: return@launch
            result.onSuccess {
                refreshTrash()
                showMessage(msg("Корзина очищена", "Trash emptied"))
            }.onFailure { error ->
                refreshTrash()
                showMessage(
                    userErrorMessage(error, msg("Не удалось очистить корзину", "Could not empty Trash"))
                )
            }
        }
    }

    fun setActiveTab(tab: PharosFilesTab) {
        _uiState.update { state ->
            state.copy(
                activeTab = tab,
                isDrawerOpen = false,
                showTrashView = if (tab == PharosFilesTab.BROWSE) state.showTrashView else false,
                previewEntry = if (tab == PharosFilesTab.BROWSE) state.previewEntry else null,
                vaultPreviewText = if (tab == PharosFilesTab.VAULT) state.vaultPreviewText else null
            )
        }
        if (tab == PharosFilesTab.VAULT) {
            refreshVaultFiles()
            refreshRegisteredVaults()
        }
    }

    fun openTab(directoryPath: String? = null) {
        val stateSnapshot = _uiState.value
        val activeRootPath = resolveActiveRootPath(stateSnapshot)
        val targetPath = directoryPath ?: activeRootPath
        navigateJob?.cancel()
        sortJob?.cancel()
        navigateJob = viewModelScope.launch {
            val safePath = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val initializedRoot = repository.ensureWorkspaceInitialized().canonicalPath
                    val resolvedTarget = targetPath.ifBlank { initializedRoot }
                    repository.resolveContained(resolvedTarget).canonicalPath
                }
            }.getOrDefault(activeRootPath)
            _uiState.update { state ->
                val resolvedRootId = findOwningStorageRoot(safePath, state.storageRoots)?.id
                    ?: state.activeRootId
                val newTab = buildTab(
                    directoryPath = safePath,
                    rootId = resolvedRootId,
                    storageRoots = state.storageRoots,
                    workspaceRootPath = state.workspaceRootPath
                )
                val nextTabs = state.tabs + newTab
                state.copy(
                    tabs = nextTabs,
                    activeTabIndex = nextTabs.lastIndex,
                    activeRootId = resolvedRootId,
                    currentDirectoryPath = safePath,
                    selectedPaths = emptySet(),
                    showTrashView = false,
                    isDrawerOpen = false
                )
            }
            refreshCurrent()
        }
    }

    fun switchTab(index: Int) {
        val state = _uiState.value
        if (index !in state.tabs.indices) return
        val target = state.tabs[index]
        navigateJob?.cancel()
        sortJob?.cancel()
        _uiState.update { current ->
            val targetRootId = findOwningStorageRoot(target.directoryPath, current.storageRoots)?.id
                ?: target.rootId.ifBlank { current.activeRootId }
            current.copy(
                activeTabIndex = index,
                activeRootId = targetRootId,
                currentDirectoryPath = target.directoryPath,
                selectedPaths = emptySet(),
                showTrashView = false
            )
        }
        refreshCurrent()
    }

    fun closeTab(index: Int) {
        val state = _uiState.value
        if (state.tabs.size <= 1 || index !in state.tabs.indices) return
        val nextTabs = state.tabs.filterIndexed { i, _ -> i != index }
        val nextIndex = when {
            state.activeTabIndex > index -> state.activeTabIndex - 1
            state.activeTabIndex == index -> index.coerceAtMost(nextTabs.lastIndex)
            else -> state.activeTabIndex
        }
        val nextTab = nextTabs[nextIndex]
        val nextDir = nextTab.directoryPath
        navigateJob?.cancel()
        sortJob?.cancel()
        _uiState.update { current ->
            val nextRootId = findOwningStorageRoot(nextDir, current.storageRoots)?.id
                ?: nextTab.rootId.ifBlank { current.activeRootId }
            current.copy(
                tabs = nextTabs,
                activeTabIndex = nextIndex,
                activeRootId = nextRootId,
                currentDirectoryPath = nextDir,
                selectedPaths = emptySet(),
                showTrashView = false
            )
        }
        refreshCurrent()
    }

    fun navigateTo(path: String) {
        navigateJob?.cancel()
        sortJob?.cancel()
        navigateJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val resolved = repository.resolveContained(path)
                    if (resolved.isDirectory) resolved.canonicalPath else null
                }
            }.onSuccess { safeDir ->
                if (safeDir == null) {
                    showMessage(msg("Выбранный элемент не является папкой", "Target is not a folder"))
                    return@onSuccess
                }
                applyNavigatedDirectory(safeDir)
            }.onFailure { error ->
                showMessage(userErrorMessage(error, msg("Не удалось открыть папку", "Could not open folder")))
            }
        }
    }

    fun navigateUp(): Boolean {
        val state = _uiState.value
        val currentDir = state.currentDirectoryPath
        if (currentDir.isBlank()) return false
        val owningRootPath = resolveOwningRootPath(state, currentDir)
        if (owningRootPath.isNotBlank() &&
            normalizePath(currentDir) == normalizePath(owningRootPath)
        ) {
            return false
        }
        val parentPath = File(currentDir).parent ?: return false
        navigateJob?.cancel()
        sortJob?.cancel()
        navigateJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val canonicalRoot = repository.resolveAllowedRoot(currentDir).canonicalPath
                    val canonicalParent = File(parentPath).canonicalPath
                    val safeParent = if (
                        canonicalParent == canonicalRoot ||
                        canonicalParent.startsWith(canonicalRoot + File.separator)
                    ) {
                        canonicalParent
                    } else {
                        canonicalRoot
                    }
                    val resolved = repository.resolveContained(safeParent)
                    if (resolved.isDirectory) resolved.canonicalPath else null
                }
            }.onSuccess { safeDir ->
                if (safeDir == null) {
                    showMessage(msg("Выбранный элемент не является папкой", "Target is not a folder"))
                    return@onSuccess
                }
                applyNavigatedDirectory(safeDir)
            }.onFailure { error ->
                showMessage(userErrorMessage(error, msg("Не удалось открыть папку", "Could not open folder")))
            }
        }
        return true
    }

    fun refreshCurrent() {
        val snapshot = _uiState.value
        val requestedDirPath = snapshot.currentDirectoryPath.ifBlank { resolveActiveRootPath(snapshot) }
        refreshJob?.cancel()
        vaultRefreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            runCatchingCancellable {
                val (rootPath, dirPath, rawEntries, vaults, roots) = withContext(Dispatchers.IO) {
                    val initializedRoot = repository.ensureWorkspaceInitialized().canonicalPath
                    val targetDir = requestedDirPath.ifBlank { initializedRoot }
                    val entries = repository.listDirectory(
                        dirPath = targetDir,
                        showHidden = snapshot.showHiddenFiles,
                        sortBy = snapshot.sortBy,
                        sortDir = snapshot.sortDir
                    )
                    val vaultEntries = repository.listVaultFiles(showHidden = snapshot.showHiddenFiles)
                    val safRoots = repository.getSafRoots()
                    RefreshIoResult(initializedRoot, targetDir, entries, vaultEntries, safRoots)
                }
                withContext(Dispatchers.Default) {
                    DirectoryRefreshSnapshot(
                        rootPath = rootPath,
                        dirPath = dirPath,
                        entries = rawEntries,
                        vaults = vaults,
                        roots = roots,
                        validPaths = rawEntries.mapTo(HashSet(rawEntries.size)) { it.path }
                    )
                }
            }.onSuccess { refreshed ->
                _uiState.update { state ->
                    val effectiveRoot = state.workspaceRootPath.ifBlank { refreshed.rootPath }
                    val effectiveCurrent = state.currentDirectoryPath.ifBlank { refreshed.dirPath }
                    val hydratedTabs = if (state.tabs.any { it.directoryPath.isBlank() }) {
                        val hydratedRootId = findOwningStorageRoot(refreshed.dirPath, state.storageRoots)?.id
                            ?: state.activeRootId
                        state.tabs.map { tab ->
                            if (tab.directoryPath.isBlank()) {
                                tab.copy(
                                    title = tabTitleFor(
                                        directoryPath = refreshed.dirPath,
                                        storageRoots = state.storageRoots,
                                        workspaceRootPath = effectiveRoot
                                    ),
                                    directoryPath = refreshed.dirPath,
                                    rootId = hydratedRootId
                                )
                            } else {
                                tab
                            }
                        }
                    } else {
                        state.tabs
                    }
                    val sameDir = effectiveCurrent == refreshed.dirPath
                    val sameSort = state.sortBy == snapshot.sortBy && state.sortDir == snapshot.sortDir
                    val sameHidden = state.showHiddenFiles == snapshot.showHiddenFiles
                    if (!sameDir || !sameHidden) {
                        state.copy(
                            workspaceRootPath = effectiveRoot,
                            currentDirectoryPath = effectiveCurrent,
                            tabs = hydratedTabs,
                            safRoots = refreshed.roots
                        )
                    } else if (!sameSort) {
                        state.copy(
                            workspaceRootPath = effectiveRoot,
                            currentDirectoryPath = effectiveCurrent,
                            tabs = hydratedTabs,
                            vaultFiles = refreshed.vaults,
                            safRoots = refreshed.roots
                        )
                    } else {
                        state.copy(
                            workspaceRootPath = effectiveRoot,
                            currentDirectoryPath = effectiveCurrent,
                            tabs = hydratedTabs,
                            currentEntries = refreshed.entries,
                            vaultFiles = refreshed.vaults,
                            selectedPaths = if (state.selectedPaths.isEmpty()) {
                                state.selectedPaths
                            } else {
                                state.selectedPaths.intersect(refreshed.validPaths)
                            },
                            safRoots = refreshed.roots
                        )
                    }
                }
            }.onFailure { error ->
                showMessage(userErrorMessage(error, msg("Ошибка чтения папки", "Failed to read folder")))
            }
        }
    }

    fun toggleSelection(path: String) {
        _uiState.update { state ->
            val next = if (path in state.selectedPaths) {
                state.selectedPaths - path
            } else {
                state.selectedPaths + path
            }
            state.copy(selectedPaths = next)
        }
    }

    fun selectAll() {
        _uiState.update { state ->
            state.copy(selectedPaths = state.currentEntries.mapTo(LinkedHashSet()) { it.path })
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
    }

    fun setSort(sortBy: FileSortBy, sortDir: FileSortDir) {
        prefs.edit {
            putString(KEY_SORT_BY, sortBy.name)
            putString(KEY_SORT_DIR, sortDir.name)
        }
        val canSortInMemory = navigateJob?.isActive != true
        val snapshotEntries = _uiState.value.currentEntries
        val snapshotDir = _uiState.value.currentDirectoryPath
        _uiState.update { it.copy(sortBy = sortBy, sortDir = sortDir) }
        sortJob?.cancel()
        if (canSortInMemory && snapshotEntries.isNotEmpty()) {
            sortJob = viewModelScope.launch {
                val sorted = withContext(Dispatchers.Default) {
                    sortEntries(snapshotEntries, sortBy, sortDir)
                }
                _uiState.update { state ->
                    if (state.currentDirectoryPath == snapshotDir &&
                        state.sortBy == sortBy &&
                        state.sortDir == sortDir &&
                        state.currentEntries === snapshotEntries
                    ) {
                        state.copy(currentEntries = sorted)
                    } else {
                        state
                    }
                }
            }
        }
        refreshCurrent()
    }

    fun setUseGridView(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_USE_GRID_VIEW, enabled) }
        _uiState.update { it.copy(useGridView = enabled) }
    }

    fun setShowHiddenFiles(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_HIDDEN_FILES, enabled) }
        sortJob?.cancel()
        _uiState.update { it.copy(showHiddenFiles = enabled) }
        refreshCurrent()
        refreshRecentFiles()
        val query = _uiState.value.searchQuery
        if (query.isNotBlank()) {
            onSearchQueryChange(query)
        }
    }

    fun setOpenFilesOnlyInArca(enabled: Boolean) {
        repository.setOpenFilesOnlyInArca(enabled)
        _uiState.update { state ->
            if (state.openFilesOnlyInArca == enabled) {
                state
            } else {
                state.copy(openFilesOnlyInArca = enabled)
            }
        }
    }

    fun refreshArcaStatus() {
        arcaStatusJob?.cancel()
        arcaStatusJob = viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    ArcaSafeOpener.inspectArca(appContext)
                }.getOrDefault(ArcaInstallStatus.NotInstalled)
            }
            _uiState.update { state ->
                if (state.arcaStatus == status) {
                    state
                } else {
                    state.copy(arcaStatus = status)
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList()) }
            return
        }
        val stateSnapshot = _uiState.value
        val showHidden = stateSnapshot.showHiddenFiles
        val activeRootPath = resolveActiveRootPath(stateSnapshot)
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val readableRoots = repository.getReadableRootsSnapshot()
                    val orderedRoots = buildList {
                        if (activeRootPath.isNotBlank()) {
                            val activeDir = runCatchingCancellable {
                                repository.resolveContained(activeRootPath)
                            }.getOrNull()
                            if (activeDir != null && activeDir.isDirectory && activeDir.canRead()) {
                                add(activeDir)
                            }
                        }
                        for (root in readableRoots) {
                            if (none { it.canonicalPath == root.canonicalPath }) {
                                add(root)
                            }
                        }
                    }
                    if (orderedRoots.isEmpty()) {
                        repository.searchRecursive(
                            query = query,
                            showHidden = showHidden
                        )
                    } else {
                        val combined = LinkedHashMap<String, FileEntry>()
                        for (root in orderedRoots) {
                            val remaining = FilesRepository.DEFAULT_MAX_SEARCH_RESULTS - combined.size
                            if (remaining <= 0) break
                            val hits = repository.searchRecursive(
                                query = query,
                                startDirPath = root.canonicalPath,
                                showHidden = showHidden,
                                maxResults = remaining
                            )
                            for (hit in hits) {
                                combined.putIfAbsent(hit.path, hit)
                            }
                        }
                        sortEntries(combined.values.toList(), FileSortBy.NAME, FileSortDir.ASC)
                    }
                }
            }.onSuccess { results ->
                _uiState.update { state ->
                    if (state.searchQuery == query && state.showHiddenFiles == showHidden) {
                        state.copy(searchResults = results)
                    } else {
                        state
                    }
                }
            }.onFailure { error ->
                showMessage(userErrorMessage(error, msg("Ошибка поиска", "Search failed")))
            }
        }
    }

    fun createFolder(name: String) {
        val dirPath = _uiState.value.currentDirectoryPath
        runBusyAction(
            actionKey = "folder_create:$dirPath:${name.trim()}",
            fallbackError = msg("Не удалось создать папку", "Could not create folder"),
            action = {
                val created = repository.createFolder(dirPath, name)
                msg("Папка «${created.name}» создана", "Folder \"${created.name}\" created")
            }
        )
    }

    fun renameEntry(entry: FileEntry, newName: String) {
        runBusyAction(
            actionKey = "rename:${entry.path}",
            fallbackError = msg("Не удалось переименовать", "Could not rename entry"),
            action = {
                val renamed = repository.renameEntry(entry.path, newName)
                _uiState.update { state ->
                    if (state.previewEntry?.path == entry.path) {
                        state.copy(previewEntry = null)
                    } else {
                        state
                    }
                }
                msg("Переименовано в «${renamed.name}»", "Renamed to \"${renamed.name}\"")
            }
        )
    }

    fun copyEntries(sourcePaths: List<String>, targetDirPath: String) {
        val uniquePaths = sourcePaths.filter { it.isNotBlank() }.distinct()
        if (uniquePaths.isEmpty() || targetDirPath.isBlank()) return
        val title = if (uniquePaths.size == 1) {
            val name = File(uniquePaths.first()).name.ifBlank { msg("объект", "item") }
            msg("Копирование: $name", "Copying: $name")
        } else {
            msg(
                "Копирование: ${uniquePaths.size} ${countItemsRu(uniquePaths.size)}",
                "Copying: ${uniquePaths.size} ${countItemsEn(uniquePaths.size)}"
            )
        }
        val initialTotal = if (uniquePaths.size > 1) uniquePaths.size else 0
        transferQueue.enqueue(
            kind = TransferKind.COPY,
            title = title,
            totalItems = initialTotal,
            isCancellable = true
        ) { reporter ->
            var copiedCount = 0
            try {
                withContext(Dispatchers.IO) {
                    for (path in uniquePaths) {
                        coroutineContext.ensureActive()
                        if (uniquePaths.size > 1) {
                            reporter.reportProgress(completedItems = copiedCount, totalItems = uniquePaths.size)
                        }
                        val copied = repository.copyEntries(listOf(path), targetDirPath)
                        copiedCount += copied.size
                        reporter.reportProgress(completedItems = copiedCount, totalItems = uniquePaths.size)
                    }
                }
                _uiState.update { state ->
                    state.copy(
                        selectedPaths = emptySet(),
                        pendingSnackbarMessage = msg(
                            "Скопировано: $copiedCount ${countItemsRu(copiedCount)}",
                            "Copied $copiedCount ${countItemsEn(copiedCount)}"
                        )
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(
                    userErrorMessage(error, msg("Не удалось скопировать файлы", "Could not copy items"))
                )
                throw error
            } finally {
                if (copiedCount > 0) {
                    refreshCurrent()
                    refreshRecentFiles()
                }
            }
        }
    }

    fun moveEntries(sourcePaths: List<String>, targetDirPath: String) {
        val uniquePaths = sourcePaths.filter { it.isNotBlank() }.distinct()
        if (uniquePaths.isEmpty() || targetDirPath.isBlank()) return
        val title = if (uniquePaths.size == 1) {
            val name = File(uniquePaths.first()).name.ifBlank { msg("объект", "item") }
            msg("Перемещение: $name", "Moving: $name")
        } else {
            msg(
                "Перемещение: ${uniquePaths.size} ${countItemsRu(uniquePaths.size)}",
                "Moving: ${uniquePaths.size} ${countItemsEn(uniquePaths.size)}"
            )
        }
        val initialTotal = if (uniquePaths.size > 1) uniquePaths.size else 0
        transferQueue.enqueue(
            kind = TransferKind.MOVE,
            title = title,
            totalItems = initialTotal,
            isCancellable = true
        ) { reporter ->
            var movedCount = 0
            try {
                withContext(Dispatchers.IO) {
                    for (path in uniquePaths) {
                        coroutineContext.ensureActive()
                        if (uniquePaths.size > 1) {
                            reporter.reportProgress(completedItems = movedCount, totalItems = uniquePaths.size)
                        }
                        val moved = repository.moveEntries(listOf(path), targetDirPath)
                        movedCount += moved.size
                        reporter.reportProgress(completedItems = movedCount, totalItems = uniquePaths.size)
                    }
                }
                _uiState.update { state ->
                    val movedSet = uniquePaths.toHashSet()
                    val nextPreview = state.previewEntry?.takeUnless { it.path in movedSet }
                    state.copy(
                        selectedPaths = emptySet(),
                        previewEntry = nextPreview,
                        pendingSnackbarMessage = msg(
                            "Перемещено: $movedCount ${countItemsRu(movedCount)}",
                            "Moved $movedCount ${countItemsEn(movedCount)}"
                        )
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(
                    userErrorMessage(error, msg("Не удалось переместить файлы", "Could not move items"))
                )
                throw error
            } finally {
                if (movedCount > 0) {
                    refreshCurrent()
                    refreshRecentFiles()
                }
            }
        }
    }

    fun deleteSelected() {
        val paths = _uiState.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        val pathSet = paths.toHashSet()
        val key = "delete:${paths.sorted().joinToString("\u0000")}"
        runBusyAction(
            actionKey = key,
            fallbackError = msg("Не удалось удалить файлы", "Could not delete items"),
            clearSelectionOnSuccess = true,
            action = {
                val count = repository.deleteEntries(paths)
                _uiState.update { state ->
                    if (state.previewEntry?.path in pathSet) {
                        state.copy(previewEntry = null)
                    } else {
                        state
                    }
                }
                msg(
                    "Удалено: $count ${countItemsRu(count)}",
                    "Deleted $count ${countItemsEn(count)}"
                )
            }
        )
    }

    fun deleteEntry(entry: FileEntry) {
        runBusyAction(
            actionKey = "delete:${entry.path}",
            fallbackError = msg("Не удалось удалить элемент", "Could not delete item"),
            action = {
                val count = repository.deleteEntries(listOf(entry.path))
                if (count > 0) {
                    _uiState.update { state ->
                        if (state.previewEntry?.path == entry.path) {
                            state.copy(previewEntry = null)
                        } else {
                            state
                        }
                    }
                    msg("Удалено: «${entry.name}»", "Deleted \"${entry.name}\"")
                } else {
                    msg("Элемент не найден", "Item not found")
                }
            }
        )
    }

    fun importUriToCurrentDir(uri: Uri) {
        val dirPath = _uiState.value.currentDirectoryPath
        runBusyAction(
            actionKey = "import:$dirPath:$uri",
            fallbackError = msg("Не удалось импортировать файл", "Could not import file"),
            action = {
                val imported = repository.importFromUri(uri, dirPath)
                msg("Импортировано: «${imported.name}»", "Imported \"${imported.name}\"")
            }
        )
    }

    fun createArchiveFromPaths(
        paths: List<String>,
        archiveName: String,
        format: ArchiveFormat,
        passphrase: CharArray? = null,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM
    ) {
        val secretCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        val uniquePaths = paths.filter { it.isNotBlank() }.distinct()
        if (uniquePaths.isEmpty() || !viewModelScope.isActive) {
            secretCopy?.fill('\u0000')
            return
        }
        val dirPath = _uiState.value.currentDirectoryPath
        val kind = if (format == ArchiveFormat.PHVAULT) TransferKind.VAULT else TransferKind.ARCHIVE
        val trimmedName = archiveName.trim()
        val title = if (format == ArchiveFormat.PHVAULT) {
            if (trimmedName.isNotEmpty()) {
                msg("Шифрование сейфа: $trimmedName", "Encrypting vault: $trimmedName")
            } else {
                msg("Шифрование сейфа", "Encrypting vault")
            }
        } else {
            if (trimmedName.isNotEmpty()) {
                msg("Создание архива: $trimmedName", "Creating archive: $trimmedName")
            } else {
                msg("Создание архива", "Creating archive")
            }
        }
        _uiState.update { state ->
            if (state.selectedPaths.isEmpty()) state else state.copy(selectedPaths = emptySet())
        }
        transferQueue.enqueue(
            kind = kind,
            title = title,
            totalItems = 0,
            isCancellable = true
        ) { reporter ->
            var pendingCreatedPath: String? = null
            try {
                val created = withContext(Dispatchers.IO) {
                    coroutineContext.ensureActive()
                    repository.createArchive(
                        sourcePaths = uniquePaths,
                        targetDirPath = dirPath,
                        archiveName = archiveName,
                        format = format,
                        passphrase = secretCopy,
                        cipherSuite = cipherSuite
                    )
                }
                pendingCreatedPath = created.path
                reporter.reportProgress(completedItems = 1, totalItems = 1)
                pendingCreatedPath = null
                _uiState.update { state ->
                    state.copy(
                        selectedPaths = emptySet(),
                        pendingSnackbarMessage = msg(
                            "Архив «${created.name}» создан",
                            "Archive \"${created.name}\" created"
                        )
                    )
                }
                refreshCurrent()
                refreshRecentFiles()
                if (format == ArchiveFormat.PHVAULT) {
                    refreshVaultFiles()
                }
            } catch (error: CancellationException) {
                val orphanPath = pendingCreatedPath
                if (orphanPath != null) {
                    withContext(NonCancellable + Dispatchers.IO) {
                        runCatching { repository.deleteEntries(listOf(orphanPath)) }
                    }
                }
                refreshCurrent()
                refreshRecentFiles()
                if (format == ArchiveFormat.PHVAULT) {
                    refreshVaultFiles()
                }
                throw error
            } catch (error: Exception) {
                showMessage(
                    userErrorMessage(error, msg("Не удалось создать архив", "Could not create archive"))
                )
                throw error
            } finally {
                secretCopy?.fill('\u0000')
            }
        }
    }

    fun extractArchive(file: FileEntry, passphrase: CharArray? = null) {
        val secretCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        if (!viewModelScope.isActive) {
            secretCopy?.fill('\u0000')
            return
        }
        val title = msg("Распаковка: ${file.name}", "Extracting: ${file.name}")
        transferQueue.enqueue(
            kind = TransferKind.EXTRACT,
            title = title,
            totalItems = 0,
            isCancellable = true
        ) { reporter ->
            try {
                val count = withContext(Dispatchers.IO) {
                    coroutineContext.ensureActive()
                    repository.extractArchive(
                        archivePath = file.path,
                        destDirPath = null,
                        passphrase = secretCopy
                    )
                }
                reporter.reportProgress(completedItems = 1, totalItems = 1)
                showMessage(
                    msg(
                        "Распаковано: $count ${countItemsRu(count)}",
                        "Extracted $count ${countItemsEn(count)}"
                    )
                )
                refreshCurrent()
                refreshRecentFiles()
            } catch (error: CancellationException) {
                refreshCurrent()
                refreshRecentFiles()
                throw error
            } catch (error: Exception) {
                showMessage(
                    userErrorMessage(
                        error,
                        msg("Не удалось распаковать архив", "Could not extract archive")
                    )
                )
                throw error
            } finally {
                secretCopy?.fill('\u0000')
            }
        }
    }

    suspend fun listArchiveEntries(
        file: FileEntry,
        passphrase: CharArray? = null
    ): Result<List<ArchiveEntryInfo>> {
        return inspectVaultArchive(file, passphrase).map { it.entries }
    }

    suspend fun inspectVaultArchive(
        file: FileEntry,
        passphrase: CharArray? = null
    ): Result<VaultInspectionResult> {
        val secretCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        return try {
            runGuardedBusy("archive_list:${file.path}") {
                repository.inspectArchive(file.path, secretCopy)
            } ?: Result.failure(
                IllegalStateException(msg("Операция уже выполняется", "Operation already in progress"))
            )
        } finally {
            secretCopy?.fill('\u0000')
        }
    }

    suspend fun readTextExcerpt(
        entry: FileEntry,
        maxChars: Int = FilesRepository.DEFAULT_TEXT_EXCERPT_MAX_CHARS
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            repository.readTextExcerpt(entry.path, maxChars)
        }
    }

    suspend fun computeFileChecksums(entry: FileEntry): Result<ChecksumResult> =
        runGuardedBusy("checksum:${entry.path}") {
            val ctx = coroutineContext
            repository.computeChecksums(entry.path) { !ctx.isActive }
        } ?: Result.failure(
            IllegalStateException(msg("Операция уже выполняется", "Operation already in progress"))
        )

    suspend fun getShareableUri(entry: FileEntry): Uri? = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            repository.getShareableUri(entry.path)
        }.onFailure { error ->
            showMessage(userErrorMessage(error, msg("Не удалось подготовить файл", "Could not share file")))
        }.getOrNull()
    }

    fun addSafTree(uri: Uri) {
        viewModelScope.launch {
            val result = runGuardedBusy("saf_add:$uri") {
                val bookmark = repository.addSafRoot(uri)
                bookmark to repository.getSafRoots()
            } ?: return@launch
            result.onSuccess { (bookmark, roots) ->
                _uiState.update {
                    it.copy(
                        safRoots = roots,
                        pendingSnackbarMessage = msg(
                            "Папка «${bookmark.displayName}» добавлена",
                            "Added folder \"${bookmark.displayName}\""
                        )
                    )
                }
            }.onFailure { error ->
                showMessage(userErrorMessage(error, msg("Не удалось добавить папку", "Could not add folder")))
            }
        }
    }

    fun removeSafTree(uriString: String) {
        viewModelScope.launch {
            val result = runGuardedBusy("saf_remove:$uriString") {
                val removed = repository.removeSafRoot(uriString)
                removed to repository.getSafRoots()
            } ?: return@launch
            result.onSuccess { (removed, roots) ->
                if (removed) {
                    _uiState.update {
                        it.copy(
                            safRoots = roots,
                            pendingSnackbarMessage = msg("Закладка удалена", "Bookmark removed")
                        )
                    }
                }
            }.onFailure { error ->
                showMessage(
                    userErrorMessage(error, msg("Не удалось удалить закладку", "Could not remove bookmark"))
                )
            }
        }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            val result = runGuardedBusy("audit_clear") {
                PersistentNetworkAudit.clear(appContext)
                syncDao.clearAuditLog()
            } ?: return@launch
            result.onSuccess {
                showMessage(msg("Журнал очищен", "Audit log cleared"))
            }.onFailure { error ->
                showMessage(
                    userErrorMessage(error, msg("Не удалось очистить журнал", "Could not clear audit log"))
                )
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(pendingSnackbarMessage = null) }
    }

    fun clearPendingVaultArcaEvent(id: Long) {
        _pendingVaultArcaEvent.update { current ->
            if (current != null && current.id == id) null else current
        }
    }

    fun sweepVaultHandoffCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    VaultSessionManager.sweepStaleHandoffCache(appContext)
                }
            }
        }
    }

    fun sweepExpiredVaultSessions() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    VaultSessionManager.sweepExpiredSessions(appContext)
                }
            }
        }
    }

    fun refreshRegisteredVaults() {
        registeredVaultsJob?.cancel()
        registeredVaultsJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    VaultSessionManager.sweepExpiredSessions(appContext)
                    val vaults = vaultRegistry.listVaults()
                    val unlocked = VaultSessionManager.unlockedVaultIds.value
                    vaults to unlocked
                }
            }.onSuccess { (vaults, unlocked) ->
                var clearedActiveVault = false
                _uiState.update { state ->
                    val activeStillExists = state.activeVaultId != null &&
                        state.activeVaultId in unlocked &&
                        vaults.any { it.vaultId == state.activeVaultId }
                    if (activeStillExists || state.activeVaultId == null) {
                        state.copy(
                            registeredVaults = vaults,
                            unlockedVaultIds = unlocked
                        )
                    } else {
                        clearedActiveVault = true
                        state.copy(
                            registeredVaults = vaults,
                            unlockedVaultIds = unlocked,
                            activeVaultId = null,
                            activeVaultDirId = "",
                            activeVaultBreadcrumbs = emptyList(),
                            activeVaultEntries = emptyList(),
                            vaultPreviewText = null,
                            previewEntry = null
                        )
                    }
                }
                if (clearedActiveVault) {
                    _pendingVaultArcaEvent.value = null
                }
            }
        }
    }

    fun createDirectoryVault(
        displayName: String,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM
    ) {
        val secretCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (!viewModelScope.isActive) {
            secretCopy.fill('\u0000')
            return
        }
        viewModelScope.launch {
            try {
                val result = runGuardedBusy("dirvault_create", exclusive = true) {
                    val trimmedName = displayName.trim()
                    require(trimmedName.isNotEmpty()) { "Vault name must not be empty" }
                    require(secretCopy.size >= ArchiveEngine.MIN_PASSPHRASE_LENGTH) {
                        "Passphrase is too short"
                    }
                    val vaultsRoot = vaultRegistry.defaultVaultsRoot()
                    val vaultDir = File(vaultsRoot, "vault_${UUID.randomUUID()}")
                    var registered: RegisteredVaultInfo? = null
                    try {
                        val config = DirectoryVaultEngine.createVault(
                            vaultDir = vaultDir,
                            displayName = trimmedName,
                            passphrase = secretCopy,
                            cipherSuite = cipherSuite
                        )
                        val info = vaultRegistry.registerVault(config, vaultDir)
                        registered = info
                        VaultSessionManager.unlockWithPassphrase(appContext, info, secretCopy)
                        val vaults = vaultRegistry.listVaults()
                        val unlocked = VaultSessionManager.unlockedVaultIds.value
                        Triple(info, vaults, unlocked)
                    } catch (error: Throwable) {
                        if (registered == null) {
                            deleteDirectoryQuietly(vaultDir)
                        }
                        throw error
                    }
                } ?: return@launch

                result.onSuccess { (info, vaults, unlocked) ->
                    _uiState.update { state ->
                        state.copy(
                            registeredVaults = vaults,
                            unlockedVaultIds = unlocked,
                            activeVaultId = info.vaultId,
                            activeVaultDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                            activeVaultBreadcrumbs = listOf(DirectoryVaultEngine.ROOT_DIR_ID to info.displayName),
                            activeVaultEntries = emptyList(),
                            vaultPreviewText = null,
                            pendingSnackbarMessage = msg(
                                "Сейф «${info.displayName}» создан",
                                "Vault \"${info.displayName}\" created"
                            )
                        )
                    }
                }.onFailure { error ->
                    showMessage(
                        userErrorMessage(
                            error,
                            msg("Не удалось создать сейф", "Could not create vault")
                        )
                    )
                }
            } finally {
                secretCopy.fill('\u0000')
            }
        }
    }

    fun unlockDirectoryVault(
        vaultId: String,
        passphrase: CharArray,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        val secretCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (vaultId.isBlank() || !viewModelScope.isActive) {
            secretCopy.fill('\u0000')
            onResult?.invoke(false)
            return
        }
        viewModelScope.launch {
            try {
                val result = runGuardedBusy("dirvault_unlock:$vaultId") {
                    val info = vaultRegistry.findVault(vaultId)
                        ?: throw IOException("Vault not found")
                    val handle = VaultSessionManager.unlockWithPassphrase(appContext, info, secretCopy)
                    val entries = DirectoryVaultEngine.listDirectory(
                        vaultDir = File(info.path),
                        handle = handle,
                        dirId = DirectoryVaultEngine.ROOT_DIR_ID
                    )
                    val vaults = vaultRegistry.listVaults()
                    val unlocked = VaultSessionManager.unlockedVaultIds.value
                    VaultUnlockSnapshot(info, entries, vaults, unlocked)
                }
                if (result == null) {
                    onResult?.invoke(false)
                    return@launch
                }
                result.onSuccess { snapshot ->
                    applyOpenedVaultSnapshot(snapshot)
                    onResult?.invoke(true)
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    if (onResult == null) {
                        showMessage(
                            msg(
                                "Не удалось открыть сейф. Проверьте пароль и повторите попытку.",
                                "Could not unlock vault. Check the password and try again."
                            )
                        )
                    }
                    onResult?.invoke(false)
                }
            } finally {
                secretCopy.fill('\u0000')
            }
        }
    }

    fun unlockDirectoryVaultWithBiometric(
        vaultId: String,
        cipher: Cipher,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        if (vaultId.isBlank() || !viewModelScope.isActive) {
            onResult?.invoke(false)
            return
        }
        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_unlock_bio:$vaultId") {
                val info = vaultRegistry.findVault(vaultId)
                    ?: throw IOException("Vault not found")
                val handle = VaultSessionManager.unlockWithBiometricCipher(appContext, info, cipher)
                val entries = DirectoryVaultEngine.listDirectory(
                    vaultDir = File(info.path),
                    handle = handle,
                    dirId = DirectoryVaultEngine.ROOT_DIR_ID
                )
                val vaults = vaultRegistry.listVaults()
                val unlocked = VaultSessionManager.unlockedVaultIds.value
                VaultUnlockSnapshot(info, entries, vaults, unlocked)
            }
            if (result == null) {
                onResult?.invoke(false)
                return@launch
            }
            result.onSuccess { snapshot ->
                applyOpenedVaultSnapshot(snapshot)
                onResult?.invoke(true)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                withContext(Dispatchers.IO) {
                    if (!VaultSessionManager.hasBiometricWrappedKey(appContext, vaultId)) {
                        runCatchingCancellable {
                            vaultRegistry.updateVaultSettings(vaultId, biometricEnabled = false)
                        }
                    }
                }
                refreshRegisteredVaults()
                showMessage(
                    msg(
                        "Не удалось открыть сейф по отпечатку. Введите пароль.",
                        "Could not unlock with fingerprint. Enter your password."
                    )
                )
                onResult?.invoke(false)
            }
        }
    }

    suspend fun prepareBiometricUnlockCipher(vaultId: String): Cipher? = withContext(Dispatchers.IO) {
        if (vaultId.isBlank()) return@withContext null
        val cipher = runCatchingCancellable {
            VaultSessionManager.prepareBiometricUnwrapCipher(appContext, vaultId)
        }.getOrNull()
        if (cipher == null && !VaultSessionManager.hasBiometricWrappedKey(appContext, vaultId)) {
            runCatchingCancellable {
                vaultRegistry.updateVaultSettings(vaultId, biometricEnabled = false)
            }
            refreshRegisteredVaults()
        }
        cipher
    }

    suspend fun prepareBiometricEnrollmentCipher(vaultId: String): Cipher? = withContext(Dispatchers.IO) {
        if (vaultId.isBlank()) return@withContext null
        runCatchingCancellable {
            VaultSessionManager.prepareBiometricWrapCipher(vaultId)
        }.getOrNull()
    }

    fun completeBiometricEnrollment(vaultId: String, authenticatedCipher: Cipher) {
        if (vaultId.isBlank()) return
        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_bio_enroll:$vaultId") {
                val info = vaultRegistry.findVault(vaultId)
                    ?: throw IOException("Vault not found")
                val handle = VaultSessionManager.getActiveHandle(vaultId)
                    ?: throw IllegalStateException("Vault is locked")
                val saved = VaultSessionManager.saveBiometricWrappedKey(
                    context = appContext,
                    info = info,
                    handle = handle,
                    authenticatedCipher = authenticatedCipher
                )
                if (!saved) {
                    throw IOException("Could not wrap biometric key")
                }
                vaultRegistry.updateVaultSettings(vaultId, biometricEnabled = true)
                VaultSessionManager.notifyVaultConfigChanged(appContext)
                vaultRegistry.listVaults()
            } ?: return@launch

            result.onSuccess { vaults ->
                _uiState.update { state ->
                    state.copy(
                        registeredVaults = vaults,
                        pendingSnackbarMessage = msg(
                            "Открытие по отпечатку включено",
                            "Fingerprint unlock enabled"
                        )
                    )
                }
            }.onFailure { error ->
                showMessage(
                    userErrorMessage(
                        error,
                        msg("Не удалось настроить отпечаток", "Could not enable fingerprint unlock")
                    )
                )
            }
        }
    }

    fun openUnlockedVault(vaultId: String) {
        if (vaultId.isBlank()) return
        vaultFolderJob?.cancel()
        vaultFolderJob = viewModelScope.launch {
            val result = runGuardedBusy("dirvault_open:$vaultId") {
                val info = vaultRegistry.findVault(vaultId) ?: return@runGuardedBusy null
                val handle = VaultSessionManager.getActiveHandle(vaultId) ?: return@runGuardedBusy null
                val entries = DirectoryVaultEngine.listDirectory(
                    vaultDir = File(info.path),
                    handle = handle,
                    dirId = DirectoryVaultEngine.ROOT_DIR_ID
                )
                val vaults = vaultRegistry.listVaults()
                val unlocked = VaultSessionManager.unlockedVaultIds.value
                VaultUnlockSnapshot(info, entries, vaults, unlocked)
            } ?: return@launch

            result.onSuccess { snapshot ->
                if (snapshot == null) {
                    refreshRegisteredVaults()
                    showMessage(msg("Сейф заблокирован", "Vault is locked"))
                } else {
                    applyOpenedVaultSnapshot(snapshot)
                }
            }.onFailure { error ->
                showMessage(
                    userErrorMessage(
                        error,
                        msg("Не удалось открыть сейф", "Could not open vault")
                    )
                )
            }
        }
    }

    fun lockDirectoryVault(vaultId: String) {
        if (vaultId.isBlank()) return
        vaultFolderJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    VaultSessionManager.lockVault(appContext, vaultId)
                }
            }
            val unlocked = VaultSessionManager.unlockedVaultIds.value
            if (_uiState.value.activeVaultId == vaultId) {
                _pendingVaultArcaEvent.value = null
            }
            _uiState.update { state ->
                if (state.activeVaultId == vaultId) {
                    state.copy(
                        unlockedVaultIds = unlocked,
                        activeVaultId = null,
                        activeVaultDirId = "",
                        activeVaultBreadcrumbs = emptyList(),
                        activeVaultEntries = emptyList(),
                        vaultPreviewText = null,
                        previewEntry = null,
                        pendingSnackbarMessage = msg("Сейф заблокирован", "Vault locked")
                    )
                } else {
                    state.copy(
                        unlockedVaultIds = unlocked,
                        pendingSnackbarMessage = msg("Сейф заблокирован", "Vault locked")
                    )
                }
            }
        }
    }

    fun lockAllVaults() {
        vaultFolderJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    VaultSessionManager.lockAll(appContext)
                    VaultSessionManager.sweepStaleHandoffCache(appContext)
                }
            }
            _pendingVaultArcaEvent.value = null
            _uiState.update { state ->
                state.copy(
                    unlockedVaultIds = emptySet(),
                    activeVaultId = null,
                    activeVaultDirId = "",
                    activeVaultBreadcrumbs = emptyList(),
                    activeVaultEntries = emptyList(),
                    vaultPreviewText = null,
                    previewEntry = null,
                    pendingSnackbarMessage = msg("Все сейфы заблокированы", "All vaults locked")
                )
            }
        }
    }

    fun openVaultFolder(dirId: String, folderName: String? = null) {
        val snapshot = _uiState.value
        val vaultId = snapshot.activeVaultId ?: return
        val vault = snapshot.registeredVaults.firstOrNull { it.vaultId == vaultId } ?: return
        val resolvedLabel = folderName
            ?: snapshot.activeVaultEntries.firstOrNull { it.isDirectory && it.childDirId == dirId }?.name
        val nextBreadcrumbs = when {
            dirId == DirectoryVaultEngine.ROOT_DIR_ID -> listOf(DirectoryVaultEngine.ROOT_DIR_ID to vault.displayName)
            snapshot.activeVaultBreadcrumbs.any { it.first == dirId } -> {
                val index = snapshot.activeVaultBreadcrumbs.indexOfFirst { it.first == dirId }
                snapshot.activeVaultBreadcrumbs.take(index + 1)
            }
            else -> {
                val base = snapshot.activeVaultBreadcrumbs.ifEmpty {
                    listOf(DirectoryVaultEngine.ROOT_DIR_ID to vault.displayName)
                }
                base + (dirId to (resolvedLabel ?: dirId))
            }
        }
        loadVaultDirectory(vaultId = vaultId, dirId = dirId, breadcrumbs = nextBreadcrumbs)
    }

    fun navigateVaultBreadcrumb(dirId: String) {
        val snapshot = _uiState.value
        val vaultId = snapshot.activeVaultId ?: return
        val vault = snapshot.registeredVaults.firstOrNull { it.vaultId == vaultId } ?: return
        val existingIdx = snapshot.activeVaultBreadcrumbs.indexOfFirst { it.first == dirId }
        val nextBreadcrumbs = if (existingIdx >= 0) {
            snapshot.activeVaultBreadcrumbs.take(existingIdx + 1)
        } else {
            listOf(DirectoryVaultEngine.ROOT_DIR_ID to vault.displayName)
        }
        val targetDirId = nextBreadcrumbs.last().first
        loadVaultDirectory(vaultId = vaultId, dirId = targetDirId, breadcrumbs = nextBreadcrumbs)
    }

    fun navigateVaultUp(): Boolean {
        val snapshot = _uiState.value
        if (snapshot.activeVaultId == null) return false
        if (snapshot.activeVaultBreadcrumbs.size > 1) {
            val parentDirId = snapshot.activeVaultBreadcrumbs[snapshot.activeVaultBreadcrumbs.lastIndex - 1].first
            navigateVaultBreadcrumb(parentDirId)
        } else {
            closeActiveVault()
        }
        return true
    }

    fun closeActiveVault() {
        vaultFolderJob?.cancel()
        _pendingVaultArcaEvent.value = null
        _uiState.update { state ->
            if (state.activeVaultId == null && state.vaultPreviewText == null) {
                state
            } else {
                state.copy(
                    activeVaultId = null,
                    activeVaultDirId = "",
                    activeVaultBreadcrumbs = emptyList(),
                    activeVaultEntries = emptyList(),
                    vaultPreviewText = null
                )
            }
        }
    }

    fun createVaultSubfolder(name: String) {
        val snapshot = _uiState.value
        val vaultId = snapshot.activeVaultId ?: return
        val parentDirId = snapshot.activeVaultDirId
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return

        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_mkdir:$vaultId:$parentDirId:$trimmed", exclusive = true) {
                val (vault, handle) = requireActiveVault(vaultId)
                val created = DirectoryVaultEngine.createSubdirectory(
                    vaultDir = File(vault.path),
                    handle = handle,
                    parentDirId = parentDirId,
                    name = trimmed
                )
                val entries = DirectoryVaultEngine.listDirectory(File(vault.path), handle, parentDirId)
                created to entries
            } ?: return@launch

            result.onSuccess { (created, entries) ->
                _uiState.update { state ->
                    if (state.activeVaultId == vaultId && state.activeVaultDirId == parentDirId) {
                        state.copy(
                            activeVaultEntries = entries,
                            pendingSnackbarMessage = msg(
                                "Папка «${created.name}» создана",
                                "Folder \"${created.name}\" created"
                            )
                        )
                    } else {
                        state
                    }
                }
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось создать папку в сейфе", "Could not create folder in vault")
                )
            }
        }
    }

    fun importUriIntoActiveVault(uri: Uri) {
        importUrisIntoActiveVault(listOf(uri))
    }

    fun importUrisIntoActiveVault(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val snapshot = _uiState.value
        val vaultId = snapshot.activeVaultId ?: return
        val parentDirId = snapshot.activeVaultDirId

        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_import:$vaultId:$parentDirId", exclusive = true) {
                val (vault, handle) = requireActiveVault(vaultId)
                val vaultDir = File(vault.path)
                val existingNames = DirectoryVaultEngine.listDirectory(vaultDir, handle, parentDirId)
                    .mapTo(HashSet()) { it.name }
                var importedCount = 0
                var lastImportedName = ""
                for (uri in uris) {
                    coroutineContext.ensureActive()
                    val desiredName = querySanitizedUriName(uri)
                    val uniqueName = resolveUniqueVaultNodeName(desiredName, existingNames)
                    val input = appContext.contentResolver.openInputStream(uri)
                        ?: throw IOException("Unable to read selected file")
                    input.use { stream ->
                        val written = DirectoryVaultEngine.writeFileStream(
                            vaultDir = vaultDir,
                            handle = handle,
                            parentDirId = parentDirId,
                            name = uniqueName,
                            input = stream
                        )
                        existingNames.add(written.name)
                        lastImportedName = written.name
                        importedCount++
                    }
                }
                val entries = DirectoryVaultEngine.listDirectory(vaultDir, handle, parentDirId)
                Triple(importedCount, lastImportedName, entries)
            } ?: return@launch

            result.onSuccess { (count, lastName, entries) ->
                val message = if (count == 1) {
                    msg("Добавлено в сейф: «$lastName»", "Added to vault: \"$lastName\"")
                } else {
                    msg(
                        "Добавлено в сейф: $count ${countItemsRu(count)}",
                        "Added $count ${countItemsEn(count)} to vault"
                    )
                }
                _uiState.update { state ->
                    if (state.activeVaultId == vaultId && state.activeVaultDirId == parentDirId) {
                        state.copy(
                            activeVaultEntries = entries,
                            pendingSnackbarMessage = message
                        )
                    } else {
                        state.copy(pendingSnackbarMessage = message)
                    }
                }
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось добавить файл в сейф", "Could not add file to vault")
                )
            }
        }
    }

    fun openVaultFile(entry: VaultNodeEntry) {
        if (entry.isDirectory) {
            val childId = entry.childDirId ?: return
            openVaultFolder(childId, entry.name)
            return
        }
        val vaultId = _uiState.value.activeVaultId ?: return
        val shouldTryTextPreview = isVaultTextPreviewCandidate(entry.name) &&
            entry.sizeBytes in 0L..MAX_VAULT_TEXT_PREVIEW_FILE_BYTES
        if (!shouldTryTextPreview) {
            openVaultFileInArca(entry)
            return
        }

        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_preview:${entry.nodeId}") {
                val (vault, handle) = requireActiveVault(vaultId)
                val capture = BoundedMemoryPreviewOutputStream(MAX_VAULT_TEXT_PREVIEW_BYTES)
                DirectoryVaultEngine.readFileStream(
                    vaultDir = File(vault.path),
                    handle = handle,
                    parentDirId = entry.parentDirId,
                    name = entry.name,
                    output = capture
                )
                val bytes = capture.toByteArray()
                try {
                    if (containsNullByte(bytes)) {
                        null
                    } else {
                        val decoded = decodeBoundedUtf8Preview(bytes, capture.wasTruncated)
                        if (capture.wasTruncated) {
                            "$decoded\n\n…"
                        } else {
                            decoded
                        }
                    }
                } finally {
                    bytes.fill(0)
                    capture.wipe()
                }
            } ?: return@launch

            result.onSuccess { previewText ->
                if (previewText == null) {
                    openVaultFileInArca(entry)
                } else {
                    _uiState.update { state ->
                        if (state.activeVaultId == vaultId && VaultSessionManager.isUnlocked(vaultId)) {
                            state.copy(vaultPreviewText = entry.name to previewText)
                        } else {
                            state
                        }
                    }
                }
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось открыть файл из сейфа", "Could not open file from vault")
                )
            }
        }
    }

    fun dismissVaultTextPreview() {
        _uiState.update { state ->
            if (state.vaultPreviewText == null) state else state.copy(vaultPreviewText = null)
        }
    }

    fun openVaultFileInArca(entry: VaultNodeEntry) {
        if (entry.isDirectory) return
        val vaultId = _uiState.value.activeVaultId ?: return

        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_arca:${entry.nodeId}") {
                when (ArcaSafeOpener.inspectArca(appContext)) {
                    ArcaInstallStatus.NotInstalled -> {
                        return@runGuardedBusy VaultArcaHandoffEvent.Blocked(
                            id = vaultArcaEventSeq.incrementAndGet(),
                            fileName = entry.name,
                            isUntrusted = false
                        )
                    }
                    is ArcaInstallStatus.InstalledUntrustedSignature -> {
                        return@runGuardedBusy VaultArcaHandoffEvent.Blocked(
                            id = vaultArcaEventSeq.incrementAndGet(),
                            fileName = entry.name,
                            isUntrusted = true
                        )
                    }
                    is ArcaInstallStatus.InstalledOfficial -> Unit
                }
                val (vault, _) = requireActiveVault(vaultId)
                val staged = VaultSessionManager.stageFileForArcaHandoff(
                    context = appContext,
                    info = vault,
                    parentDirId = entry.parentDirId,
                    fileName = entry.name
                )
                val contentUri = VaultSessionManager.getHandoffContentUri(appContext, staged)
                val mimeType = inferMimeTypeForFileName(entry.name)
                VaultArcaHandoffEvent.Ready(
                    id = vaultArcaEventSeq.incrementAndGet(),
                    contentUri = contentUri,
                    mimeType = mimeType,
                    displayName = entry.name
                )
            } ?: return@launch

            result.onSuccess { event ->
                val isStillOpen = _uiState.value.activeVaultId == vaultId &&
                    VaultSessionManager.isUnlocked(vaultId)
                if (event is VaultArcaHandoffEvent.Ready && !isStillOpen) {
                    sweepVaultHandoffCache()
                } else {
                    _pendingVaultArcaEvent.value = event
                }
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось открыть файл в Arca", "Could not open file in Arca")
                )
            }
        }
    }

    fun exportVaultFileDecrypted(entry: VaultNodeEntry, targetUri: Uri) {
        if (entry.isDirectory) return
        val vaultId = _uiState.value.activeVaultId
        if (vaultId == null || !VaultSessionManager.isUnlocked(vaultId)) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    deleteExportDocumentQuietly(targetUri)
                }
            }
            showMessage(
                msg(
                    "Сейф заблокирован. Откройте его снова.",
                    "Vault is locked. Unlock it again."
                )
            )
            return
        }

        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_export:${entry.nodeId}", exclusive = true) {
                try {
                    val (vault, handle) = requireActiveVault(vaultId)
                    val out = appContext.contentResolver.openOutputStream(targetUri, "wt")
                        ?: appContext.contentResolver.openOutputStream(targetUri)
                        ?: throw IOException("Unable to write to selected destination")
                    out.use { stream ->
                        DirectoryVaultEngine.readFileStream(
                            vaultDir = File(vault.path),
                            handle = handle,
                            parentDirId = entry.parentDirId,
                            name = entry.name,
                            output = stream
                        )
                        stream.flush()
                    }
                } catch (error: Throwable) {
                    deleteExportDocumentQuietly(targetUri)
                    throw error
                }
            } ?: return@launch

            result.onSuccess {
                showMessage(
                    msg(
                        "Копия «${entry.name}» сохранена без шифрования",
                        "Saved unencrypted copy of \"${entry.name}\""
                    )
                )
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось сохранить копию файла", "Could not save decrypted copy")
                )
            }
        }
    }

    fun renameVaultNode(entry: VaultNodeEntry, newName: String) {
        val snapshot = _uiState.value
        val vaultId = snapshot.activeVaultId ?: return
        val parentDirId = entry.parentDirId
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == entry.name) return

        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_rename:${entry.nodeId}", exclusive = true) {
                val (vault, handle) = requireActiveVault(vaultId)
                val renamed = DirectoryVaultEngine.renameNode(
                    vaultDir = File(vault.path),
                    handle = handle,
                    parentDirId = parentDirId,
                    oldName = entry.name,
                    newName = trimmed
                )
                val entries = DirectoryVaultEngine.listDirectory(File(vault.path), handle, parentDirId)
                renamed to entries
            } ?: return@launch

            result.onSuccess { (renamed, entries) ->
                _uiState.update { state ->
                    if (state.activeVaultId == vaultId && state.activeVaultDirId == parentDirId) {
                        state.copy(
                            activeVaultEntries = entries,
                            vaultPreviewText = if (state.vaultPreviewText?.first == entry.name) {
                                null
                            } else {
                                state.vaultPreviewText
                            },
                            pendingSnackbarMessage = msg(
                                "Переименовано в «${renamed.name}»",
                                "Renamed to \"${renamed.name}\""
                            )
                        )
                    } else {
                        state
                    }
                }
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось переименовать элемент", "Could not rename item")
                )
            }
        }
    }

    fun deleteVaultNode(entry: VaultNodeEntry) {
        val snapshot = _uiState.value
        val vaultId = snapshot.activeVaultId ?: return
        val parentDirId = entry.parentDirId

        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_delete:${entry.nodeId}", exclusive = true) {
                val (vault, handle) = requireActiveVault(vaultId)
                val deleted = DirectoryVaultEngine.deleteNode(
                    vaultDir = File(vault.path),
                    handle = handle,
                    parentDirId = parentDirId,
                    name = entry.name
                )
                val entries = DirectoryVaultEngine.listDirectory(File(vault.path), handle, parentDirId)
                deleted to entries
            } ?: return@launch

            result.onSuccess { (deleted, entries) ->
                val message = if (deleted) {
                    msg("Удалено из сейфа: «${entry.name}»", "Deleted from vault: \"${entry.name}\"")
                } else {
                    msg("Элемент не найден", "Item not found")
                }
                _uiState.update { state ->
                    val nextPreview = if (state.vaultPreviewText?.first == entry.name) {
                        null
                    } else {
                        state.vaultPreviewText
                    }
                    if (state.activeVaultId == vaultId && state.activeVaultDirId == parentDirId) {
                        state.copy(
                            activeVaultEntries = entries,
                            vaultPreviewText = nextPreview,
                            pendingSnackbarMessage = message
                        )
                    } else {
                        state.copy(
                            vaultPreviewText = nextPreview,
                            pendingSnackbarMessage = message
                        )
                    }
                }
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось удалить элемент из сейфа", "Could not delete item from vault")
                )
            }
        }
    }

    fun updateVaultSettings(
        vaultId: String,
        exposeInDocumentsProvider: Boolean? = null,
        autoLockMinutes: Int? = null,
        biometricEnabled: Boolean? = null
    ) {
        if (vaultId.isBlank()) return
        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_settings:$vaultId") {
                if (biometricEnabled == false) {
                    VaultSessionManager.clearBiometricKey(appContext, vaultId)
                }
                val effectiveBiometric = when (biometricEnabled) {
                    true -> VaultSessionManager.hasBiometricWrappedKey(appContext, vaultId)
                    else -> biometricEnabled
                }
                val updated = vaultRegistry.updateVaultSettings(
                    vaultId = vaultId,
                    exposeInDocumentsProvider = exposeInDocumentsProvider,
                    autoLockMinutes = autoLockMinutes,
                    biometricEnabled = effectiveBiometric
                )
                if (autoLockMinutes != null) {
                    VaultSessionManager.updateActiveSessionAutoLock(vaultId, autoLockMinutes, appContext)
                }
                VaultSessionManager.notifyVaultConfigChanged(appContext)
                updated to vaultRegistry.listVaults()
            } ?: return@launch

            result.onSuccess { (_, vaults) ->
                _uiState.update { state ->
                    state.copy(
                        registeredVaults = vaults,
                        unlockedVaultIds = VaultSessionManager.unlockedVaultIds.value
                    )
                }
            }.onFailure { error ->
                showMessage(
                    userErrorMessage(
                        error,
                        msg("Не удалось обновить настройки сейфа", "Could not update vault settings")
                    )
                )
            }
        }
    }

    fun changeVaultPassword(vaultId: String, newPassphrase: CharArray) {
        val secretCopy = newPassphrase.copyOf()
        newPassphrase.fill('\u0000')
        if (vaultId.isBlank() || !viewModelScope.isActive) {
            secretCopy.fill('\u0000')
            return
        }
        viewModelScope.launch {
            try {
                val result = runGuardedBusy("dirvault_passwd:$vaultId", exclusive = true) {
                    require(secretCopy.size >= ArchiveEngine.MIN_PASSPHRASE_LENGTH) {
                        "Passphrase is too short"
                    }
                    val (vault, handle) = requireActiveVault(vaultId)
                    DirectoryVaultEngine.changePassphrase(
                        vaultDir = File(vault.path),
                        handle = handle,
                        newPassphrase = secretCopy
                    )
                    VaultSessionManager.notifyVaultConfigChanged(appContext)
                } ?: return@launch

                result.onSuccess {
                    showMessage(msg("Пароль сейфа обновлён", "Vault password updated"))
                }.onFailure { error ->
                    handleVaultOperationFailure(
                        vaultId = vaultId,
                        error = error,
                        fallback = msg("Не удалось сменить пароль сейфа", "Could not update vault password")
                    )
                }
            } finally {
                secretCopy.fill('\u0000')
            }
        }
    }

    fun unregisterVault(vaultId: String, deleteFiles: Boolean) {
        if (vaultId.isBlank()) return
        vaultFolderJob?.cancel()
        viewModelScope.launch {
            val result = runGuardedBusy("dirvault_unregister:$vaultId", exclusive = true) {
                VaultSessionManager.lockVault(appContext, vaultId)
                VaultSessionManager.clearBiometricKey(appContext, vaultId)
                val removed = vaultRegistry.unregisterVault(vaultId, deleteFiles = deleteFiles)
                VaultSessionManager.notifyVaultConfigChanged(appContext)
                removed to vaultRegistry.listVaults()
            } ?: return@launch

            result.onSuccess { (removed, vaults) ->
                val unlocked = VaultSessionManager.unlockedVaultIds.value
                if (_uiState.value.activeVaultId == vaultId) {
                    _pendingVaultArcaEvent.value = null
                }
                _uiState.update { state ->
                    val clearedActive = state.activeVaultId == vaultId
                    state.copy(
                        registeredVaults = vaults,
                        unlockedVaultIds = unlocked,
                        activeVaultId = if (clearedActive) null else state.activeVaultId,
                        activeVaultDirId = if (clearedActive) "" else state.activeVaultDirId,
                        activeVaultBreadcrumbs = if (clearedActive) emptyList() else state.activeVaultBreadcrumbs,
                        activeVaultEntries = if (clearedActive) emptyList() else state.activeVaultEntries,
                        vaultPreviewText = if (clearedActive) null else state.vaultPreviewText,
                        previewEntry = if (clearedActive) null else state.previewEntry,
                        pendingSnackbarMessage = if (removed) {
                            msg("Сейф удалён", "Vault deleted")
                        } else {
                            state.pendingSnackbarMessage
                        }
                    )
                }
            }.onFailure { error ->
                showMessage(
                    userErrorMessage(
                        error,
                        msg("Не удалось удалить сейф", "Could not delete vault")
                    )
                )
            }
        }
    }

    fun migrateLegacyPhvaultToVault(
        legacyEntry: FileEntry,
        legacyPassphrase: CharArray,
        targetVaultName: String,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        val secretCopy = legacyPassphrase.copyOf()
        legacyPassphrase.fill('\u0000')
        if (!viewModelScope.isActive) {
            secretCopy.fill('\u0000')
            onResult?.invoke(false)
            return
        }
        viewModelScope.launch {
            try {
                val result = runGuardedBusy("dirvault_migrate:${legacyEntry.path}", exclusive = true) {
                    val trimmedName = targetVaultName.trim()
                    require(trimmedName.isNotEmpty()) { "Vault name must not be empty" }
                    require(secretCopy.size >= ArchiveEngine.MIN_PASSPHRASE_LENGTH) {
                        "Passphrase is too short"
                    }
                    val archiveFile = repository.resolveContained(legacyEntry.path)
                    if (!archiveFile.exists() || !archiveFile.isFile) {
                        throw IOException("Legacy archive file not found")
                    }
                    val vaultsRoot = vaultRegistry.defaultVaultsRoot()
                    val vaultDir = File(vaultsRoot, "vault_${UUID.randomUUID()}")
                    var tempHandle: DirectoryVaultKeyHandle? = null
                    var succeeded = false
                    try {
                        val config = DirectoryVaultEngine.createVault(
                            vaultDir = vaultDir,
                            displayName = trimmedName,
                            passphrase = secretCopy,
                            cipherSuite = cipherSuite
                        )
                        val unlockedTemp = DirectoryVaultEngine.unlockVault(vaultDir, secretCopy)
                        tempHandle = unlockedTemp
                        val importedCount = vaultRegistry.importLegacyPhvaultToDirectoryVault(
                            legacyArchive = archiveFile,
                            passphrase = secretCopy,
                            targetVaultDir = vaultDir,
                            handle = unlockedTemp
                        )
                        unlockedTemp.wipe()
                        tempHandle = null
                        val registered = vaultRegistry.registerVault(config, vaultDir)
                        val activeHandle = VaultSessionManager.unlockWithPassphrase(
                            context = appContext,
                            info = registered,
                            passphrase = secretCopy
                        )
                        val entries = DirectoryVaultEngine.listDirectory(
                            vaultDir = File(registered.path),
                            handle = activeHandle,
                            dirId = DirectoryVaultEngine.ROOT_DIR_ID
                        )
                        val vaults = vaultRegistry.listVaults()
                        val unlocked = VaultSessionManager.unlockedVaultIds.value
                        succeeded = true
                        VaultMigrationSnapshot(registered, entries, vaults, unlocked, importedCount)
                    } finally {
                        tempHandle?.wipe()
                        if (!succeeded) {
                            deleteDirectoryQuietly(vaultDir)
                        }
                    }
                }
                if (result == null) {
                    onResult?.invoke(false)
                    return@launch
                }
                result.onSuccess { snapshot ->
                    _uiState.update { state ->
                        state.copy(
                            registeredVaults = snapshot.vaults,
                            unlockedVaultIds = snapshot.unlockedIds,
                            activeVaultId = snapshot.vault.vaultId,
                            activeVaultDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                            activeVaultBreadcrumbs = listOf(
                                DirectoryVaultEngine.ROOT_DIR_ID to snapshot.vault.displayName
                            ),
                            activeVaultEntries = snapshot.entries,
                            vaultPreviewText = null,
                            pendingSnackbarMessage = msg(
                                "Архив перенесён в «${snapshot.vault.displayName}» (${snapshot.importedCount})",
                                "Archive migrated to \"${snapshot.vault.displayName}\" (${snapshot.importedCount})"
                            )
                        )
                    }
                    onResult?.invoke(true)
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    val message = when {
                        error is DecryptionAuthException -> msg(
                            "Неверный пароль архива",
                            "Incorrect archive password"
                        )
                        error.message?.contains("PHSTE1", ignoreCase = true) == true -> msg(
                            "Резервные копии Pharos Suite нельзя перенести в файловый сейф",
                            "Pharos Suite backups cannot be imported into a file vault"
                        )
                        else -> msg(
                            "Не удалось перенести архив. Проверьте пароль и повторите попытку.",
                            "Could not migrate archive. Check the password and try again."
                        )
                    }
                    showMessage(message)
                    onResult?.invoke(false)
                }
            } finally {
                secretCopy.fill('\u0000')
            }
        }
    }

    private fun applyStorageAccessRefresh(
        result: StorageAccessRefreshResult,
        snapshotCurrentDir: String
    ) {
        var shouldReloadDirectory = false
        var shouldReloadRecents = false
        val isFirstLoad = !hasInitializedStorageRoots
        hasInitializedStorageRoots = true

        _uiState.update { state ->
            shouldReloadDirectory = false
            shouldReloadRecents = false
            val previousStatus = state.storageAccessStatus
            val previousRootPaths = state.storageRoots.map { normalizePath(it.rootPath) }
            val newRootPaths = result.storageRoots.map { normalizePath(it.rootPath) }
            val rootsChanged = previousRootPaths != newRootPaths

            val hadFullAccess = previousStatus != StorageAccessStatus.SAF_OR_SANDBOX_ONLY
            val hasFullAccess = result.accessStatus != StorageAccessStatus.SAF_OR_SANDBOX_ONLY
            val gainedFullAccess = !hadFullAccess && hasFullAccess

            val currentDirNormalized = normalizePath(state.currentDirectoryPath)
            val sandboxNormalized = normalizePath(result.sandboxRootPath)
            val isSittingOnSandboxRoot = currentDirNormalized.isEmpty() ||
                (currentDirNormalized == sandboxNormalized &&
                    state.activeRootId == DeviceStorageVolumeProvider.ROOT_ID_SANDBOX)

            val defaultRoot = findOwningStorageRoot(result.effectiveDefaultPath, result.storageRoots)
                ?: result.storageRoots.firstOrNull {
                    it.id == DeviceStorageVolumeProvider.ROOT_ID_SANDBOX
                }
            val defaultRootId = defaultRoot?.id ?: DeviceStorageVolumeProvider.ROOT_ID_SANDBOX
            val defaultTitle = tabTitleFor(
                directoryPath = result.effectiveDefaultPath,
                storageRoots = result.storageRoots,
                workspaceRootPath = result.sandboxRootPath
            )
            val onboardingDismissed = state.allFilesOnboardingDismissed || result.onboardingDismissed

            val currentDirInvalidated = !isFirstLoad &&
                state.currentDirectoryPath.isNotBlank() &&
                state.currentDirectoryPath == snapshotCurrentDir &&
                !result.currentDirValid

            val shouldSwitchToDefaultRoot = isFirstLoad ||
                state.currentDirectoryPath.isBlank() ||
                (gainedFullAccess && isSittingOnSandboxRoot) ||
                currentDirInvalidated

            if (shouldSwitchToDefaultRoot) {
                shouldReloadDirectory = true
                shouldReloadRecents = true
                val updatedTabs = state.tabs.mapIndexed { idx, tab ->
                    val shouldReplaceTab = idx == state.activeTabIndex ||
                        tab.directoryPath.isBlank() ||
                        tab.directoryPath in result.invalidTabPaths
                    if (shouldReplaceTab) {
                        tab.copy(
                            title = defaultTitle,
                            directoryPath = result.effectiveDefaultPath,
                            rootId = defaultRootId
                        )
                    } else {
                        tab
                    }
                }
                state.copy(
                    tabs = updatedTabs,
                    workspaceRootPath = result.sandboxRootPath,
                    currentDirectoryPath = result.effectiveDefaultPath,
                    selectedPaths = if (currentDirNormalized != normalizePath(result.effectiveDefaultPath)) {
                        emptySet()
                    } else {
                        state.selectedPaths
                    },
                    storageAccessStatus = result.accessStatus,
                    storageRoots = result.storageRoots,
                    activeRootId = defaultRootId,
                    allFilesOnboardingDismissed = onboardingDismissed
                )
            } else {
                if (gainedFullAccess || rootsChanged) {
                    shouldReloadRecents = true
                }
                val owningRoot = findOwningStorageRoot(state.currentDirectoryPath, result.storageRoots)
                val resolvedActiveRootId = owningRoot?.id
                    ?: result.storageRoots.firstOrNull { it.id == state.activeRootId }?.id
                    ?: defaultRootId
                val sanitizedTabs = state.tabs.map { tab ->
                    if (tab.directoryPath in result.invalidTabPaths) {
                        tab.copy(
                            title = defaultTitle,
                            directoryPath = result.effectiveDefaultPath,
                            rootId = defaultRootId
                        )
                    } else {
                        val updatedTitle = tabTitleFor(
                            directoryPath = tab.directoryPath,
                            storageRoots = result.storageRoots,
                            workspaceRootPath = result.sandboxRootPath
                        )
                        val updatedRootId = findOwningStorageRoot(tab.directoryPath, result.storageRoots)?.id
                            ?: tab.rootId
                        if (tab.title != updatedTitle || tab.rootId != updatedRootId) {
                            tab.copy(title = updatedTitle, rootId = updatedRootId)
                        } else {
                            tab
                        }
                    }
                }
                state.copy(
                    tabs = sanitizedTabs,
                    workspaceRootPath = result.sandboxRootPath,
                    storageAccessStatus = result.accessStatus,
                    storageRoots = result.storageRoots,
                    activeRootId = resolvedActiveRootId,
                    allFilesOnboardingDismissed = onboardingDismissed
                )
            }
        }

        if (shouldReloadDirectory) {
            refreshCurrent()
        }
        if (shouldReloadRecents) {
            refreshRecentFiles()
        }
    }

    private fun switchToRecentsWithFilter(filter: RecentMediaFilter) {
        var needsDirectoryRefresh = false
        var needsRecentsRefresh = false
        _uiState.update { state ->
            needsDirectoryRefresh = false
            needsRecentsRefresh = state.recentFiles.isEmpty()
            val targetRoot = state.storageRoots.firstOrNull { it.id == state.activeRootId }
                ?: state.storageRoots.firstOrNull {
                    it.type == StorageRootType.INTERNAL && it.isPrimary
                }
                ?: state.storageRoots.firstOrNull()
            val targetRootPath = targetRoot?.rootPath?.takeIf { it.isNotBlank() }
                ?: state.workspaceRootPath
            val targetRootId = targetRoot?.id ?: state.activeRootId
            val atTargetRoot = targetRootPath.isBlank() ||
                normalizePath(state.currentDirectoryPath) == normalizePath(targetRootPath)

            if (atTargetRoot) {
                state.copy(
                    activeTab = PharosFilesTab.BROWSE,
                    recentFilter = filter,
                    showTrashView = false,
                    isDrawerOpen = false
                )
            } else {
                needsDirectoryRefresh = true
                val targetTitle = targetRoot?.label?.takeIf { it.isNotBlank() }
                    ?: tabTitleFor(targetRootPath, state.storageRoots, state.workspaceRootPath)
                val updatedTabs = state.tabs.mapIndexed { idx, tab ->
                    if (idx == state.activeTabIndex) {
                        tab.copy(
                            title = targetTitle,
                            directoryPath = targetRootPath,
                            rootId = targetRootId
                        )
                    } else {
                        tab
                    }
                }
                state.copy(
                    activeTab = PharosFilesTab.BROWSE,
                    tabs = updatedTabs,
                    activeRootId = targetRootId,
                    currentDirectoryPath = targetRootPath,
                    selectedPaths = emptySet(),
                    recentFilter = filter,
                    showTrashView = false,
                    isDrawerOpen = false
                )
            }
        }
        if (needsDirectoryRefresh) {
            refreshCurrent()
        }
        if (needsRecentsRefresh) {
            refreshRecentFiles()
        }
    }

    private fun isReadableContainedDirectory(path: String): Boolean =
        runCatchingCancellable {
            val resolved = repository.resolveContained(path)
            resolved.exists() && resolved.isDirectory && resolved.canRead()
        }.getOrDefault(false)

    private fun publicFolderCandidatesFor(filter: RecentMediaFilter): List<String> = when (filter) {
        RecentMediaFilter.ALL -> listOf("Download", "Downloads")
        RecentMediaFilter.IMAGES -> listOf("DCIM", "Pictures")
        RecentMediaFilter.VIDEOS -> listOf("Movies")
        RecentMediaFilter.AUDIO -> listOf("Music")
        RecentMediaFilter.DOCUMENTS -> listOf("Documents")
        RecentMediaFilter.ARCHIVES -> emptyList()
        RecentMediaFilter.APK -> emptyList()
    }

    private fun resolveActiveRootPath(state: FilesUiState): String {
        val activeRoot = state.storageRoots.firstOrNull { it.id == state.activeRootId }
        if (activeRoot != null && activeRoot.rootPath.isNotBlank()) {
            return activeRoot.rootPath
        }
        val owningRoot = findOwningStorageRoot(state.currentDirectoryPath, state.storageRoots)
        if (owningRoot != null && owningRoot.rootPath.isNotBlank()) {
            return owningRoot.rootPath
        }
        return state.workspaceRootPath
    }

    private fun resolveOwningRootPath(state: FilesUiState, directoryPath: String): String {
        val owningRoot = findOwningStorageRoot(directoryPath, state.storageRoots)
        if (owningRoot != null && owningRoot.rootPath.isNotBlank()) {
            return owningRoot.rootPath
        }
        return resolveActiveRootPath(state)
    }

    private fun findOwningStorageRoot(
        path: String,
        roots: List<StorageRoot>
    ): StorageRoot? {
        val normalizedPath = normalizePath(path)
        if (normalizedPath.isEmpty()) return null
        return roots
            .asSequence()
            .filter { it.rootPath.isNotBlank() }
            .filter { root ->
                val normalizedRoot = normalizePath(root.rootPath)
                normalizedPath == normalizedRoot ||
                    normalizedPath.startsWith(normalizedRoot + File.separator)
            }
            .maxByOrNull { normalizePath(it.rootPath).length }
    }

    private fun normalizePath(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withoutTrailing = trimmed.trimEnd('/', '\\')
        return if (withoutTrailing.isEmpty()) File.separator else withoutTrailing
    }

    private fun applyNavigatedDirectory(
        safeDir: String,
        explicitRootId: String? = null,
        explicitTitle: String? = null,
        switchToBrowseTab: Boolean = false
    ) {
        _uiState.update { state ->
            val resolvedRootId = explicitRootId
                ?: findOwningStorageRoot(safeDir, state.storageRoots)?.id
                ?: state.activeRootId
            val resolvedTitle = explicitTitle
                ?: tabTitleFor(safeDir, state.storageRoots, state.workspaceRootPath)
            val updatedTabs = state.tabs.mapIndexed { idx, tab ->
                if (idx == state.activeTabIndex) {
                    tab.copy(
                        title = resolvedTitle,
                        directoryPath = safeDir,
                        rootId = resolvedRootId
                    )
                } else {
                    tab
                }
            }
            state.copy(
                activeTab = if (switchToBrowseTab) PharosFilesTab.BROWSE else state.activeTab,
                tabs = updatedTabs,
                activeRootId = resolvedRootId,
                currentDirectoryPath = safeDir,
                selectedPaths = emptySet(),
                showTrashView = false,
                isDrawerOpen = false
            )
        }
        refreshCurrent()
    }

    private fun refreshVaultFiles() {
        val showHidden = _uiState.value.showHiddenFiles
        vaultRefreshJob?.cancel()
        vaultRefreshJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    repository.listVaultFiles(showHidden = showHidden)
                }
            }.onSuccess { vaults ->
                _uiState.update { state ->
                    if (state.showHiddenFiles == showHidden) {
                        state.copy(vaultFiles = vaults)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun observeTransferTasks() {
        viewModelScope.launch {
            transferQueue.tasks.collect { tasks ->
                _uiState.update { state ->
                    if (state.transferTasks == tasks) {
                        state
                    } else {
                        state.copy(transferTasks = tasks)
                    }
                }
            }
        }
    }

    private fun observeVaultSessions() {
        viewModelScope.launch {
            VaultSessionManager.unlockedVaultIds.collect { unlocked ->
                var clearedActiveVault = false
                _uiState.update { state ->
                    val activeLost = state.activeVaultId != null && state.activeVaultId !in unlocked
                    if (!activeLost && state.unlockedVaultIds == unlocked) {
                        state
                    } else if (activeLost) {
                        clearedActiveVault = true
                        state.copy(
                            unlockedVaultIds = unlocked,
                            activeVaultId = null,
                            activeVaultDirId = "",
                            activeVaultBreadcrumbs = emptyList(),
                            activeVaultEntries = emptyList(),
                            vaultPreviewText = null,
                            previewEntry = null
                        )
                    } else {
                        state.copy(unlockedVaultIds = unlocked)
                    }
                }
                if (clearedActiveVault) {
                    _pendingVaultArcaEvent.value = null
                }
            }
        }
        viewModelScope.launch {
            VaultSessionManager.sessionChanges.collect {
                refreshRegisteredVaults()
            }
        }
    }

    private fun applyOpenedVaultSnapshot(snapshot: VaultUnlockSnapshot) {
        _uiState.update { state ->
            state.copy(
                activeTab = PharosFilesTab.VAULT,
                isDrawerOpen = false,
                showTrashView = false,
                registeredVaults = snapshot.vaults,
                unlockedVaultIds = snapshot.unlockedIds,
                activeVaultId = snapshot.vault.vaultId,
                activeVaultDirId = DirectoryVaultEngine.ROOT_DIR_ID,
                activeVaultBreadcrumbs = listOf(
                    DirectoryVaultEngine.ROOT_DIR_ID to snapshot.vault.displayName
                ),
                activeVaultEntries = snapshot.entries,
                vaultPreviewText = null
            )
        }
    }

    private fun loadVaultDirectory(
        vaultId: String,
        dirId: String,
        breadcrumbs: List<Pair<String, String>>
    ) {
        vaultFolderJob?.cancel()
        vaultFolderJob = viewModelScope.launch {
            val result = runGuardedBusy("dirvault_list:$vaultId:$dirId") {
                val (vault, handle) = requireActiveVault(vaultId)
                DirectoryVaultEngine.listDirectory(File(vault.path), handle, dirId)
            } ?: return@launch

            result.onSuccess { entries ->
                _uiState.update { state ->
                    if (state.activeVaultId == vaultId) {
                        state.copy(
                            activeVaultDirId = dirId,
                            activeVaultBreadcrumbs = breadcrumbs,
                            activeVaultEntries = entries
                        )
                    } else {
                        state
                    }
                }
            }.onFailure { error ->
                handleVaultOperationFailure(
                    vaultId = vaultId,
                    error = error,
                    fallback = msg("Не удалось открыть папку в сейфе", "Could not open folder in vault")
                )
            }
        }
    }

    private fun requireActiveVault(vaultId: String): Pair<RegisteredVaultInfo, DirectoryVaultKeyHandle> {
        val vault = vaultRegistry.findVault(vaultId)
            ?: throw IOException("Vault not found")
        val handle = VaultSessionManager.getActiveHandle(vaultId)
            ?: throw VaultLockedException()
        return vault to handle
    }

    private fun handleVaultOperationFailure(
        vaultId: String,
        error: Throwable,
        fallback: String
    ) {
        if (error is CancellationException) throw error
        if (error is VaultLockedException || !VaultSessionManager.isUnlocked(vaultId)) {
            if (_uiState.value.activeVaultId == vaultId) {
                _pendingVaultArcaEvent.value = null
            }
            _uiState.update { state ->
                val unlocked = VaultSessionManager.unlockedVaultIds.value
                if (state.activeVaultId == vaultId) {
                    state.copy(
                        unlockedVaultIds = unlocked,
                        activeVaultId = null,
                        activeVaultDirId = "",
                        activeVaultBreadcrumbs = emptyList(),
                        activeVaultEntries = emptyList(),
                        vaultPreviewText = null,
                        previewEntry = null,
                        pendingSnackbarMessage = msg(
                            "Сейф заблокирован. Откройте его снова.",
                            "Vault is locked. Unlock it again."
                        )
                    )
                } else {
                    state.copy(
                        unlockedVaultIds = unlocked,
                        pendingSnackbarMessage = msg(
                            "Сейф заблокирован. Откройте его снова.",
                            "Vault is locked. Unlock it again."
                        )
                    )
                }
            }
            return
        }
        showMessage(userErrorMessage(error, fallback))
    }

    private fun querySanitizedUriName(uri: Uri): String {
        val raw = runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
            ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?: DEFAULT_VAULT_IMPORT_NAME
        val cleaned = SafFileHelper.sanitizeFileName(raw, DEFAULT_VAULT_IMPORT_NAME)
            .replace('/', '_')
            .replace('\\', '_')
            .replace('\u0000', '_')
            .trim()
            .ifBlank { DEFAULT_VAULT_IMPORT_NAME }
        return truncateUtf8Filename(cleaned, MAX_VAULT_IMPORT_NAME_BYTES)
    }

    private fun truncateUtf8Filename(name: String, maxBytes: Int): String {
        if (name.toByteArray(StandardCharsets.UTF_8).size <= maxBytes) return name
        val dot = name.lastIndexOf('.')
        val hasExt = dot > 0 && dot < name.length - 1
        val ext = if (hasExt) name.substring(dot) else ""
        val extBytes = ext.toByteArray(StandardCharsets.UTF_8).size
        val stemBudget = (maxBytes - extBytes).coerceAtLeast(1)
        val stem = if (hasExt) name.substring(0, dot) else name
        val sb = StringBuilder()
        var used = 0
        for (ch in stem) {
            val chBytes = ch.toString().toByteArray(StandardCharsets.UTF_8).size
            if (used + chBytes > stemBudget) break
            sb.append(ch)
            used += chBytes
        }
        val trimmedStem = sb.toString().ifBlank { DEFAULT_VAULT_IMPORT_NAME }
        return if (extBytes < maxBytes) trimmedStem + ext else trimmedStem
    }

    private fun resolveUniqueVaultNodeName(
        baseName: String,
        existingNames: Set<String>
    ): String {
        if (baseName !in existingNames) return baseName
        val dot = baseName.lastIndexOf('.')
        val hasExt = dot > 0 && dot < baseName.length - 1
        val stem = if (hasExt) baseName.substring(0, dot) else baseName
        val ext = if (hasExt) baseName.substring(dot) else ""
        for (counter in 1..MAX_VAULT_COLLISION_ATTEMPTS) {
            val candidate = "$stem ($counter)$ext"
            if (candidate !in existingNames) return candidate
        }
        return "${stem}_${UUID.randomUUID().toString().take(8)}$ext"
    }

    private fun isVaultTextPreviewCandidate(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext.isNotEmpty() && ext in VAULT_TEXT_PREVIEW_EXTENSIONS
    }

    private fun containsNullByte(bytes: ByteArray): Boolean {
        for (b in bytes) {
            if (b.toInt() == 0) return true
        }
        return false
    }

    private fun decodeBoundedUtf8Preview(bytes: ByteArray, wasTruncated: Boolean): String {
        if (bytes.isEmpty()) return ""
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val decoded = decoder.decode(ByteBuffer.wrap(bytes)).toString()
        return if (wasTruncated) decoded.trimEnd('\uFFFD') else decoded
    }

    private fun inferMimeTypeForFileName(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isEmpty()) return DEFAULT_VAULT_MIME_TYPE
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "md", "markdown" -> "text/markdown"
                "json" -> "application/json"
                "pdf" -> "application/pdf"
                else -> DEFAULT_VAULT_MIME_TYPE
            }
    }

    private fun deleteExportDocumentQuietly(uri: Uri) {
        runCatching {
            DocumentsContract.deleteDocument(appContext.contentResolver, uri)
        }
    }

    private fun deleteDirectoryQuietly(dir: File) {
        runCatching {
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    private fun initializeTrash() {
        viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    trashManager.purgeExpired()
                    trashManager.listTrash()
                }
            }.onSuccess { entries ->
                _uiState.update { state ->
                    if (state.trashEntries == entries) {
                        state
                    } else {
                        state.copy(trashEntries = entries)
                    }
                }
            }
        }
    }

    private fun observeAuditLog() {
        auditJob?.cancel()
        auditJob = viewModelScope.launch {
            syncDao.observeAuditLog(AUDIT_LIMIT)
                .catch {
                    val fallback = withContext(Dispatchers.IO) {
                        networkAuditLogger.entries()
                            .asReversed()
                            .take(AUDIT_LIMIT)
                    }
                    _uiState.update { state ->
                        state.copy(auditEntries = fallback)
                    }
                }
                .collect { rows ->
                    val mapped = withContext(Dispatchers.Default) {
                        rows.map(NetworkAuditLogEntity::toAuditEntry)
                    }
                    _uiState.update { state ->
                        state.copy(auditEntries = mapped)
                    }
                }
        }
    }

    private fun runBusyAction(
        actionKey: String,
        fallbackError: String,
        clearSelectionOnSuccess: Boolean = false,
        action: () -> String
    ) {
        viewModelScope.launch {
            val result = runGuardedBusy(actionKey, exclusive = true) { action() } ?: return@launch
            result.onSuccess { message ->
                _uiState.update { state ->
                    state.copy(
                        selectedPaths = if (clearSelectionOnSuccess) emptySet() else state.selectedPaths,
                        pendingSnackbarMessage = message
                    )
                }
                refreshCurrent()
                refreshRecentFiles()
            }.onFailure { error ->
                showMessage(userErrorMessage(error, fallbackError))
            }
        }
    }

    private suspend fun <T> runGuardedBusy(
        actionKey: String,
        exclusive: Boolean = false,
        block: suspend () -> T
    ): Result<T>? = if (exclusive) {
        fileActionGuard.runOrSkip { executeKeyedBusy(actionKey, block) }
    } else {
        executeKeyedBusy(actionKey, block)
    }

    private suspend fun <T> executeKeyedBusy(
        actionKey: String,
        block: suspend () -> T
    ): Result<T>? = keyedActionGuard.runOrSkip(actionKey) {
        beginBusy()
        try {
            runCatchingCancellable { withContext(Dispatchers.IO) { block() } }
        } finally {
            endBusy()
        }
    }

    private fun beginBusy() {
        if (activeBusyCount.incrementAndGet() == 1) {
            _uiState.update { it.copy(isBusy = true) }
        }
    }

    private fun endBusy() {
        val remaining = activeBusyCount.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) {
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    private fun userErrorMessage(error: Throwable, fallback: String): String {
        if (error is CancellationException) throw error
        if (error is FileAlreadyExistsException ||
            error is kotlin.io.FileAlreadyExistsException ||
            error.message == "Folder already exists" ||
            error.message == "Destination already exists"
        ) {
            return msg(
                "Элемент с таким именем уже существует",
                "An item with this name already exists"
            )
        }
        return fallback
    }

    private fun countItemsRu(count: Int): String {
        val abs = if (count < 0) -count else count
        val mod100 = abs % 100
        val mod10 = abs % 10
        return when {
            mod100 in 11..14 -> "элементов"
            mod10 == 1 -> "элемент"
            mod10 in 2..4 -> "элемента"
            else -> "элементов"
        }
    }

    private fun countItemsEn(count: Int): String = if (count == 1) "item" else "items"

    private fun readSortBy(): FileSortBy {
        val raw = prefs.getString(KEY_SORT_BY, FileSortBy.NAME.name)
        return FileSortBy.entries.firstOrNull { it.name == raw } ?: FileSortBy.NAME
    }

    private fun readSortDir(): FileSortDir {
        val raw = prefs.getString(KEY_SORT_DIR, FileSortDir.ASC.name)
        return FileSortDir.entries.firstOrNull { it.name == raw } ?: FileSortDir.ASC
    }

    private fun buildTab(
        directoryPath: String,
        rootId: String = _uiState.value.activeRootId,
        storageRoots: List<StorageRoot> = _uiState.value.storageRoots,
        workspaceRootPath: String = _uiState.value.workspaceRootPath
    ): FileTab = FileTab(
        id = UUID.randomUUID().toString(),
        title = tabTitleFor(directoryPath, storageRoots, workspaceRootPath),
        directoryPath = directoryPath,
        rootId = rootId
    )

    private fun tabTitleFor(
        directoryPath: String,
        storageRoots: List<StorageRoot> = _uiState.value.storageRoots,
        workspaceRootPath: String = _uiState.value.workspaceRootPath
    ): String {
        if (directoryPath.isBlank()) {
            return msg("Файлы", "Files")
        }
        val normalized = normalizePath(directoryPath)
        val matchingRoot = storageRoots.firstOrNull { normalizePath(it.rootPath) == normalized }
        if (matchingRoot != null) {
            return matchingRoot.label.ifBlank { msg("Файлы", "Files") }
        }
        if (workspaceRootPath.isNotBlank() && normalized == normalizePath(workspaceRootPath)) {
            return msg("Память приложения", "App storage")
        }
        return File(directoryPath).name.ifBlank { msg("Файлы", "Files") }
    }

    private fun showMessage(message: String) {
        _uiState.update { it.copy(pendingSnackbarMessage = message) }
    }

    private fun msg(ru: String, en: String): String = if (isRu) ru else en
}

private data class StorageAccessRefreshResult(
    val sandboxRootPath: String,
    val accessStatus: StorageAccessStatus,
    val storageRoots: List<StorageRoot>,
    val effectiveDefaultPath: String,
    val onboardingDismissed: Boolean,
    val currentDirValid: Boolean,
    val invalidTabPaths: Set<String>
)

private data class RefreshIoResult(
    val rootPath: String,
    val dirPath: String,
    val entries: List<FileEntry>,
    val vaults: List<FileEntry>,
    val roots: List<SafRootBookmark>
)

private data class DirectoryRefreshSnapshot(
    val rootPath: String,
    val dirPath: String,
    val entries: List<FileEntry>,
    val vaults: List<FileEntry>,
    val roots: List<SafRootBookmark>,
    val validPaths: Set<String>
)

private data class VaultUnlockSnapshot(
    val vault: RegisteredVaultInfo,
    val entries: List<VaultNodeEntry>,
    val vaults: List<RegisteredVaultInfo>,
    val unlockedIds: Set<String>
)

private data class VaultMigrationSnapshot(
    val vault: RegisteredVaultInfo,
    val entries: List<VaultNodeEntry>,
    val vaults: List<RegisteredVaultInfo>,
    val unlockedIds: Set<String>,
    val importedCount: Int
)

private class VaultLockedException : IllegalStateException("Vault is locked")

internal class BoundedMemoryPreviewOutputStream(
    private val maxCaptureBytes: Int
) : OutputStream() {
    private val buffer = WipeablePreviewBuffer(minOf(maxCaptureBytes.coerceAtLeast(0), 16 * 1024))
    var wasTruncated: Boolean = false
        private set

    override fun write(b: Int) {
        if (buffer.size() < maxCaptureBytes) {
            buffer.write(b)
        } else {
            wasTruncated = true
        }
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        val remaining = maxCaptureBytes - buffer.size()
        if (remaining > 0) {
            val toWrite = minOf(len, remaining)
            buffer.write(b, off, toWrite)
            if (toWrite < len) {
                wasTruncated = true
            }
        } else {
            wasTruncated = true
        }
    }

    fun toByteArray(): ByteArray = buffer.toByteArray()

    internal fun bufferRefForTest(): ByteArray = buffer.bufferRefForTest()

    fun wipe() {
        buffer.wipe()
    }

    private class WipeablePreviewBuffer(
        initialCapacity: Int
    ) : ByteArrayOutputStream(initialCapacity) {
        @Synchronized
        override fun write(b: Int) {
            ensureZeroedCapacity(count.toLong() + 1L)
            buf[count] = b.toByte()
            count += 1
        }

        @Synchronized
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (off < 0 || off > b.size || len < 0 || len > b.size - off) {
                throw IndexOutOfBoundsException()
            }
            if (len == 0) return
            ensureZeroedCapacity(count.toLong() + len.toLong())
            System.arraycopy(b, off, buf, count, len)
            count += len
        }

        private fun ensureZeroedCapacity(minCapacity: Long) {
            require(minCapacity <= Int.MAX_VALUE.toLong()) { "Preview buffer exceeds supported size" }
            val target = minCapacity.toInt()
            if (target <= buf.size) return
            val doubled = maxOf(buf.size.toLong() * 2L, 32L)
            val newSize = maxOf(doubled, minCapacity).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val next = ByteArray(newSize)
            System.arraycopy(buf, 0, next, 0, count)
            buf.fill(0)
            buf = next
        }

        @Synchronized
        fun bufferRefForTest(): ByteArray = buf

        @Synchronized
        fun wipe() {
            buf.fill(0)
            count = 0
        }
    }
}

private fun NetworkAuditLogEntity.toAuditEntry(): NetworkAuditEntry = NetworkAuditEntry(
    timestampMillis = timestampMillis,
    method = method,
    host = host,
    sanitizedPath = sanitizedPath,
    requestBytes = requestBytes,
    responseBytes = responseBytes,
    statusCode = statusCode,
    durationMs = durationMs,
    providerType = providerType,
    blocked = blocked,
    errorNote = errorNote
)
