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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.FileTab
import team.pharos.files.data.FilesRepository
import team.pharos.files.data.PHAROS_FILES_PREFS_NAME
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncDatabase
import team.pharos.sync.network.NetworkAuditEntry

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

    private val initialRoot = repository.workspaceRootPath
    private val initialSortBy = readSortBy()
    private val initialSortDir = readSortDir()
    private val initialGridView = prefs.getBoolean(KEY_USE_GRID_VIEW, false)
    private val initialShowHidden = prefs.getBoolean(KEY_SHOW_HIDDEN_FILES, false)
    private val initialTab = buildTab(initialRoot)

    private val _uiState = MutableStateFlow(
        FilesUiState(
            tabs = listOf(initialTab),
            activeTabIndex = 0,
            workspaceRootPath = initialRoot,
            currentDirectoryPath = initialRoot,
            sortBy = initialSortBy,
            sortDir = initialSortDir,
            useGridView = initialGridView,
            showHiddenFiles = initialShowHidden,
            safRoots = repository.getSafRoots()
        )
    )
    val uiState: StateFlow<FilesUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    private val isRu: Boolean
        get() = Locale.getDefault().language == "ru"

    init {
        refreshCurrent()
        observeAuditLog()
    }

    fun setActiveTab(tab: PharosFilesTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == PharosFilesTab.VAULT) {
            refreshVaultFiles()
        }
    }

    fun openTab(directoryPath: String? = null) {
        val targetPath = directoryPath ?: _uiState.value.workspaceRootPath
        val safePath = runCatching { repository.resolveContained(targetPath).canonicalPath }
            .getOrDefault(_uiState.value.workspaceRootPath)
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

    fun switchTab(index: Int) {
        val state = _uiState.value
        if (index !in state.tabs.indices) return
        val target = state.tabs[index]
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
        viewModelScope.launch {
            try {
                val safeDir = withContext(Dispatchers.IO) {
                    val resolved = repository.resolveContained(path)
                    if (!resolved.isDirectory) {
                        error(if (isRu) "Выбранный элемент не является папкой" else "Target is not a folder")
                    }
                    resolved.canonicalPath
                }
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
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: msg("Не удалось открыть папку", "Could not open folder"))
            }
        }
    }

    fun navigateUp(): Boolean {
        val state = _uiState.value
        val rootPath = state.workspaceRootPath
        if (state.currentDirectoryPath == rootPath) return false
        val parent = File(state.currentDirectoryPath).parentFile?.canonicalPath ?: return false
        val safeParent = if (parent == rootPath || parent.startsWith(rootPath + File.separator)) {
            parent
        } else {
            rootPath
        }
        navigateTo(safeParent)
        return true
    }

    fun refreshCurrent() {
        val snapshot = _uiState.value
        val dirPath = snapshot.currentDirectoryPath.ifBlank { snapshot.workspaceRootPath }
        viewModelScope.launch {
            try {
                val entries = withContext(Dispatchers.IO) {
                    repository.listDirectory(
                        dirPath = dirPath,
                        showHidden = snapshot.showHiddenFiles,
                        sortBy = snapshot.sortBy,
                        sortDir = snapshot.sortDir
                    )
                }
                val vaults = withContext(Dispatchers.IO) {
                    repository.listVaultFiles(showHidden = snapshot.showHiddenFiles)
                }
                val validPaths = entries.mapTo(HashSet()) { it.path }
                _uiState.update { state ->
                    state.copy(
                        currentEntries = entries,
                        vaultFiles = vaults,
                        selectedPaths = state.selectedPaths.intersect(validPaths),
                        safRoots = repository.getSafRoots()
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: msg("Ошибка чтения папки", "Failed to read folder"))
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
        _uiState.update { it.copy(sortBy = sortBy, sortDir = sortDir) }
        refreshCurrent()
    }

    fun setUseGridView(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_USE_GRID_VIEW, enabled) }
        _uiState.update { it.copy(useGridView = enabled) }
    }

    fun setShowHiddenFiles(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_HIDDEN_FILES, enabled) }
        _uiState.update { it.copy(showHiddenFiles = enabled) }
        refreshCurrent()
        val query = _uiState.value.searchQuery
        if (query.isNotBlank()) {
            onSearchQueryChange(query)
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
            try {
                val results = withContext(Dispatchers.IO) {
                    repository.searchRecursive(
                        query = query,
                        showHidden = showHidden
                    )
                }
                _uiState.update { state ->
                    if (state.searchQuery == query) {
                        state.copy(searchResults = results)
                    } else {
                        state
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: msg("Ошибка поиска", "Search failed"))
            }
        }
    }

    fun createFolder(name: String) {
        val dirPath = _uiState.value.currentDirectoryPath
        runBusyAction(
            fallbackError = msg("Не удалось создать папку", "Could not create folder"),
            action = {
                val created = repository.createFolder(dirPath, name)
                msg("Папка «${created.name}» создана", "Folder \"${created.name}\" created")
            }
        )
    }

    fun renameEntry(entry: FileEntry, newName: String) {
        runBusyAction(
            fallbackError = msg("Не удалось переименовать", "Could not rename entry"),
            action = {
                val renamed = repository.renameEntry(entry.path, newName)
                msg("Переименовано в «${renamed.name}»", "Renamed to \"${renamed.name}\"")
            }
        )
    }

    fun deleteSelected() {
        val paths = _uiState.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        runBusyAction(
            fallbackError = msg("Не удалось удалить файлы", "Could not delete items"),
            clearSelectionOnSuccess = true,
            action = {
                val count = repository.deleteEntries(paths)
                msg("Удалено объектов: $count", "Deleted $count item(s)")
            }
        )
    }

    fun deleteEntry(entry: FileEntry) {
        runBusyAction(
            fallbackError = msg("Не удалось удалить объект", "Could not delete item"),
            action = {
                val count = repository.deleteEntries(listOf(entry.path))
                if (count > 0) {
                    msg("Удалено: «${entry.name}»", "Deleted \"${entry.name}\"")
                } else {
                    msg("Объект не найден", "Item not found")
                }
            }
        )
    }

    fun importUriToCurrentDir(uri: Uri) {
        val dirPath = _uiState.value.currentDirectoryPath
        runBusyAction(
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
        passphrase: CharArray? = null
    ) {
        val secretCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        val dirPath = _uiState.value.currentDirectoryPath
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val created = withContext(Dispatchers.IO) {
                    repository.createArchive(
                        sourcePaths = paths,
                        targetDirPath = dirPath,
                        archiveName = archiveName,
                        format = format,
                        passphrase = secretCopy
                    )
                }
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
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: msg("Не удалось создать архив", "Could not create archive"))
            } finally {
                secretCopy?.fill('\u0000')
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun extractArchive(file: FileEntry, passphrase: CharArray? = null) {
        val secretCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val count = withContext(Dispatchers.IO) {
                    repository.extractArchive(
                        archivePath = file.path,
                        destDirPath = null,
                        passphrase = secretCopy
                    )
                }
                showMessage(msg("Распаковано объектов: $count", "Extracted $count item(s)"))
                refreshCurrent()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: msg("Не удалось распаковать архив", "Could not extract archive"))
            } finally {
                secretCopy?.fill('\u0000')
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    suspend fun listArchiveEntries(
        file: FileEntry,
        passphrase: CharArray? = null
    ): Result<List<ArchiveEntryInfo>> {
        val secretCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        return try {
            val entries = withContext(Dispatchers.IO) {
                repository.listArchive(file.path, secretCopy)
            }
            Result.success(entries)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            secretCopy?.fill('\u0000')
        }
    }

    suspend fun computeFileChecksums(entry: FileEntry): Result<ChecksumResult> = try {
        val result = withContext(Dispatchers.IO) {
            repository.computeChecksums(entry.path)
        }
        Result.success(result)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }

    fun getShareableUri(entry: FileEntry): Uri? = try {
        repository.getShareableUri(entry.path)
    } catch (error: Exception) {
        showMessage(error.message ?: msg("Не удалось подготовить файл", "Could not share file"))
        null
    }

    fun addSafTree(uri: Uri) {
        viewModelScope.launch {
            try {
                val bookmark = withContext(Dispatchers.IO) {
                    repository.addSafRoot(uri)
                }
                _uiState.update {
                    it.copy(
                        safRoots = repository.getSafRoots(),
                        pendingSnackbarMessage = msg(
                            "Папка «${bookmark.displayName}» добавлена",
                            "Added folder \"${bookmark.displayName}\""
                        )
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: msg("Не удалось добавить папку", "Could not add folder"))
            }
        }
    }

    fun removeSafTree(uriString: String) {
        viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                repository.removeSafRoot(uriString)
            }
            if (removed) {
                _uiState.update {
                    it.copy(
                        safRoots = repository.getSafRoots(),
                        pendingSnackbarMessage = msg("Закладка удалена", "Bookmark removed")
                    )
                }
            }
        }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    syncDao.clearAuditLog()
                }
                showMessage(msg("Журнал очищен", "Audit log cleared"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: msg("Не удалось очистить журнал", "Could not clear audit log"))
            }
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(pendingSnackbarMessage = null) }
    }

    private fun refreshVaultFiles() {
        val showHidden = _uiState.value.showHiddenFiles
        viewModelScope.launch {
            try {
                val vaults = withContext(Dispatchers.IO) {
                    repository.listVaultFiles(showHidden = showHidden)
                }
                _uiState.update { it.copy(vaultFiles = vaults) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Keep previous list on transient error.
            }
        }
    }

    private fun observeAuditLog() {
        viewModelScope.launch {
            syncDao.observeAuditLog(AUDIT_LIMIT)
                .catch { emit(emptyList()) }
                .collect { rows ->
                    _uiState.update { state ->
                        state.copy(auditEntries = rows.map(NetworkAuditLogEntity::toAuditEntry))
                    }
                }
        }
    }

    private fun runBusyAction(
        fallbackError: String,
        clearSelectionOnSuccess: Boolean = false,
        action: () -> String
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val message = withContext(Dispatchers.IO) { action() }
                _uiState.update { state ->
                    state.copy(
                        selectedPaths = if (clearSelectionOnSuccess) emptySet() else state.selectedPaths,
                        pendingSnackbarMessage = message
                    )
                }
                refreshCurrent()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showMessage(error.message ?: fallbackError)
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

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
        return if (directoryPath == repository.workspaceRootPath) {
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
