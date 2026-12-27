package team.pharos.files.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.VaultCipherSuite
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.FileTab
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.core.VaultInspectionResult
import team.pharos.files.data.FilesRepository
import team.pharos.files.data.PHAROS_FILES_PREFS_NAME
import team.pharos.files.data.sortEntries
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
private const val SEARCH_DEBOUNCE_MS = 150L
private const val AUDIT_LIMIT = 200

class FilesViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PHAROS_FILES_PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = FilesRepository(appContext, prefs)
    private val syncDao = SyncDatabase.getInstance(appContext).syncDao()
    private val networkAuditLogger = PersistentNetworkAudit.getOrCreate(appContext)
    private val fileActionGuard = IdempotentActionGuard()
    private val keyedActionGuard = KeyedActionGuard<String>()
    private val activeBusyCount = AtomicInteger(0)

    private val initialSortBy = readSortBy()
    private val initialSortDir = readSortDir()
    private val initialGridView = prefs.getBoolean(KEY_USE_GRID_VIEW, false)
    private val initialShowHidden = prefs.getBoolean(KEY_SHOW_HIDDEN_FILES, false)
    private val initialOpenFilesOnlyInArca = repository.isOpenFilesOnlyInArca()
    private val initialTab = FileTab(
        id = UUID.randomUUID().toString(),
        title = msg("Файлы", "Files"),
        directoryPath = ""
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
            openFilesOnlyInArca = initialOpenFilesOnlyInArca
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

    private val isRu: Boolean
        get() = Locale.getDefault().language == "ru"

    init {
        refreshCurrent()
        observeAuditLog()
        refreshArcaStatus()
    }

    fun setActiveTab(tab: PharosFilesTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == PharosFilesTab.VAULT) {
            refreshVaultFiles()
        }
    }

    fun openTab(directoryPath: String? = null) {
        val rootPath = _uiState.value.workspaceRootPath
        val targetPath = directoryPath ?: rootPath
        navigateJob?.cancel()
        sortJob?.cancel()
        navigateJob = viewModelScope.launch {
            val safePath = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val initializedRoot = repository.ensureWorkspaceInitialized().canonicalPath
                    val resolvedTarget = targetPath.ifBlank { initializedRoot }
                    repository.resolveContained(resolvedTarget).canonicalPath
                }
            }.getOrDefault(rootPath)
            val newTab = buildTab(safePath)
            _uiState.update { state ->
                val nextTabs = state.tabs + newTab
                state.copy(
                    tabs = nextTabs,
                    activeTabIndex = nextTabs.lastIndex,
                    currentDirectoryPath = safePath,
                    selectedPaths = emptySet()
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
        _uiState.update {
            it.copy(
                activeTabIndex = index,
                currentDirectoryPath = target.directoryPath,
                selectedPaths = emptySet()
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
        val nextDir = nextTabs[nextIndex].directoryPath
        navigateJob?.cancel()
        sortJob?.cancel()
        _uiState.update {
            it.copy(
                tabs = nextTabs,
                activeTabIndex = nextIndex,
                currentDirectoryPath = nextDir,
                selectedPaths = emptySet()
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
        val rootPath = state.workspaceRootPath
        if (state.currentDirectoryPath == rootPath) return false
        val parentPath = File(state.currentDirectoryPath).parent ?: return false
        navigateJob?.cancel()
        sortJob?.cancel()
        navigateJob = viewModelScope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    val canonicalRoot = File(rootPath).canonicalPath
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
        val requestedDirPath = snapshot.currentDirectoryPath.ifBlank { snapshot.workspaceRootPath }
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
                        state.tabs.map { tab ->
                            if (tab.directoryPath.isBlank()) tab.copy(directoryPath = refreshed.rootPath) else tab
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
        val showHidden = _uiState.value.showHiddenFiles
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    repository.searchRecursive(
                        query = query,
                        showHidden = showHidden
                    )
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
                msg("Переименовано в «${renamed.name}»", "Renamed to \"${renamed.name}\"")
            }
        )
    }

    fun copyEntries(sourcePaths: List<String>, targetDirPath: String) {
        if (sourcePaths.isEmpty()) return
        val key = "copy:${targetDirPath}:${sourcePaths.sorted().joinToString("\u0000")}"
        runBusyAction(
            actionKey = key,
            fallbackError = msg("Не удалось скопировать файлы", "Could not copy items"),
            clearSelectionOnSuccess = true,
            action = {
                val copied = repository.copyEntries(sourcePaths, targetDirPath)
                val count = copied.size
                msg(
                    "Скопировано: $count ${countItemsRu(count)}",
                    "Copied $count ${countItemsEn(count)}"
                )
            }
        )
    }

    fun moveEntries(sourcePaths: List<String>, targetDirPath: String) {
        if (sourcePaths.isEmpty()) return
        val key = "move:${targetDirPath}:${sourcePaths.sorted().joinToString("\u0000")}"
        runBusyAction(
            actionKey = key,
            fallbackError = msg("Не удалось переместить файлы", "Could not move items"),
            clearSelectionOnSuccess = true,
            action = {
                val moved = repository.moveEntries(sourcePaths, targetDirPath)
                val count = moved.size
                msg(
                    "Перемещено: $count ${countItemsRu(count)}",
                    "Moved $count ${countItemsEn(count)}"
                )
            }
        )
    }

    fun deleteSelected() {
        val paths = _uiState.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        val key = "delete:${paths.sorted().joinToString("\u0000")}"
        runBusyAction(
            actionKey = key,
            fallbackError = msg("Не удалось удалить файлы", "Could not delete items"),
            clearSelectionOnSuccess = true,
            action = {
                val count = repository.deleteEntries(paths)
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
        val dirPath = _uiState.value.currentDirectoryPath
        val actionKey = "archive_create:$dirPath:${archiveName.trim()}:${format.name}:${cipherSuite.name}"
        viewModelScope.launch {
            try {
                val result = runGuardedBusy(actionKey, exclusive = true) {
                    repository.createArchive(
                        sourcePaths = paths,
                        targetDirPath = dirPath,
                        archiveName = archiveName,
                        format = format,
                        passphrase = secretCopy,
                        cipherSuite = cipherSuite
                    )
                } ?: return@launch
                result.onSuccess { created ->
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
                }.onFailure { error ->
                    showMessage(
                        userErrorMessage(error, msg("Не удалось создать архив", "Could not create archive"))
                    )
                }
            } finally {
                secretCopy?.fill('\u0000')
            }
        }.invokeOnCompletion {
            secretCopy?.fill('\u0000')
        }
    }

    fun extractArchive(file: FileEntry, passphrase: CharArray? = null) {
        val secretCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        val actionKey = "archive_extract:${file.path}"
        viewModelScope.launch {
            try {
                val result = runGuardedBusy(actionKey, exclusive = true) {
                    repository.extractArchive(
                        archivePath = file.path,
                        destDirPath = null,
                        passphrase = secretCopy
                    )
                } ?: return@launch
                result.onSuccess { count ->
                    showMessage(
                        msg(
                            "Распаковано: $count ${countItemsRu(count)}",
                            "Extracted $count ${countItemsEn(count)}"
                        )
                    )
                    refreshCurrent()
                }.onFailure { error ->
                    showMessage(
                        userErrorMessage(
                            error,
                            msg("Не удалось распаковать архив", "Could not extract archive")
                        )
                    )
                }
            } finally {
                secretCopy?.fill('\u0000')
            }
        }.invokeOnCompletion {
            secretCopy?.fill('\u0000')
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

    private fun applyNavigatedDirectory(safeDir: String) {
        _uiState.update { state ->
            val updatedTabs = state.tabs.mapIndexed { idx, tab ->
                if (idx == state.activeTabIndex) {
                    tab.copy(title = tabTitleFor(safeDir), directoryPath = safeDir)
                } else {
                    tab
                }
            }
            state.copy(
                tabs = updatedTabs,
                currentDirectoryPath = safeDir,
                selectedPaths = emptySet()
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

    private fun buildTab(directoryPath: String): FileTab = FileTab(
        id = UUID.randomUUID().toString(),
        title = tabTitleFor(directoryPath),
        directoryPath = directoryPath
    )

    private fun tabTitleFor(directoryPath: String): String {
        val rootPath = _uiState.value.workspaceRootPath
        return if (directoryPath.isBlank() || directoryPath == rootPath) {
            msg("Файлы", "Files")
        } else {
            File(directoryPath).name.ifBlank { msg("Файлы", "Files") }
        }
    }

    private fun showMessage(message: String) {
        _uiState.update { it.copy(pendingSnackbarMessage = message) }
    }

    private fun msg(ru: String, en: String): String = if (isRu) ru else en
}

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
