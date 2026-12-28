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
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.core.StorageRootType
import team.pharos.files.core.VaultInspectionResult
import team.pharos.files.data.DeviceStorageVolumeProvider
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
private const val KEY_ALL_FILES_ONBOARDING_DISMISSED = "pref_all_files_onboarding_dismissed"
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
    private var hasInitializedStorageRoots = false

    private val isRu: Boolean
        get() = Locale.getDefault().language == "ru"

    init {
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

    fun openCategoryDirectory(filter: RecentMediaFilter) {
        val stateSnapshot = _uiState.value
        val candidates = publicFolderCandidatesFor(filter)
        val internalRoot = stateSnapshot.storageRoots.firstOrNull {
            it.type == StorageRootType.INTERNAL && it.isPrimary
        } ?: stateSnapshot.storageRoots.firstOrNull {
            it.type == StorageRootType.INTERNAL
        }

        if (internalRoot == null || candidates.isEmpty()) {
            switchToRecentsWithFilter(filter)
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
            if (state.showTrashView == show &&
                state.activeTab == nextTab &&
                state.isDrawerOpen == nextDrawerOpen &&
                state.selectedPaths == nextSelected
            ) {
                state
            } else {
                state.copy(
                    activeTab = nextTab,
                    showTrashView = show,
                    isDrawerOpen = nextDrawerOpen,
                    selectedPaths = nextSelected
                )
            }
        }
    }

    fun setActiveTab(tab: PharosFilesTab) {
        _uiState.update { state ->
            state.copy(
                activeTab = tab,
                isDrawerOpen = false,
                showTrashView = if (tab == PharosFilesTab.BROWSE) state.showTrashView else false
            )
        }
        if (tab == PharosFilesTab.VAULT) {
            refreshVaultFiles()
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
                    refreshRecentFiles()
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
                    refreshRecentFiles()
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
