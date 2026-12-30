package team.pharos.suite.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.InstalledAppInspector
import team.pharos.suite.catalog.InstalledAppStatus
import team.pharos.suite.catalog.SuiteAppEntry
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.suite.data.RepoReleaseSnapshot
import team.pharos.suite.data.SuitePreferences
import team.pharos.suite.data.SuiteUpdateRepository
import team.pharos.suite.installer.InstallResultEvent
import team.pharos.suite.installer.InstallResultStatus
import team.pharos.suite.installer.PackageChangeReceiver
import team.pharos.suite.installer.SuiteInstallResultReceiver
import team.pharos.suite.installer.SuitePackageInstaller
import team.pharos.suite.security.ApkIntegrityVerifier
import team.pharos.suite.security.Sha256SumsParser
import team.pharos.suite.security.SuiteDownloadClient
import team.pharos.suite.security.VerificationFailureReason
import team.pharos.suite.security.VerificationResult
import team.pharos.suite.work.SuiteBackgroundUpdateWorker
import team.pharos.suite.work.SuiteNotificationHelper
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncDatabase
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.update.UpdateCheckInterval
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Application-scoped state holder for Pharos Suite catalog, verified APK downloads,
 * package installation handoff, update queue orchestration, and privacy controls.
 */
class SuiteViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application
    private val prefs = SuitePreferences(appContext)
    private val updateRepository = SuiteUpdateRepository(appContext)
    private val downloadClient = SuiteDownloadClient(PersistentNetworkAudit.getOrCreate(appContext))

    private val installJobs = ConcurrentHashMap<String, Job>()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val pendingInstallResults = ConcurrentHashMap<String, CompletableDeferred<InstallResultStatus>>()
    private var queueJob: Job? = null
    private var refreshJob: Job? = null

    private val packageChangeReceiver = PackageChangeReceiver { _ ->
        onPackageChanged()
    }

    private val _uiState = MutableStateFlow(
        SuiteUiState(
            apps = SuiteCatalog.APPS.map { entry ->
                SuiteAppItemState(
                    entry = entry,
                    installed = notInstalledStatus(entry),
                    latestRelease = null,
                    recentReleases = emptyList(),
                    selectedEdition = initialDefaultEdition(entry)
                )
            },
            hubState = SuiteAppItemState(
                entry = SuiteCatalog.HUB,
                installed = notInstalledStatus(SuiteCatalog.HUB),
                latestRelease = null,
                recentReleases = emptyList(),
                selectedEdition = AppEdition.STANDARD
            ),
            lastCheckEpochMs = prefs.lastCheckEpochMs,
            defaultEdition = prefs.defaultEdition,
            updateInterval = prefs.updateInterval,
            notificationsEnabled = prefs.notificationsEnabled,
            canInstallPackages = SuitePackageInstaller.canRequestPackageInstalls(appContext)
        )
    )
    val uiState: StateFlow<SuiteUiState> = _uiState.asStateFlow()

    init {
        packageChangeReceiver.register(appContext)
        observeInstallResults()
        loadInitialState()
    }

    override fun onCleared() {
        super.onCleared()
        packageChangeReceiver.unregister(appContext)
        queueJob?.cancel()
        refreshJob?.cancel()
        for ((appId, flag) in cancelFlags) {
            flag.set(true)
            installJobs[appId]?.cancel()
        }
        installJobs.clear()
        cancelFlags.clear()
        pendingInstallResults.clear()
    }

    private fun loadInitialState() {
        viewModelScope.launch(Dispatchers.IO) {
            val installedMap = InstalledAppInspector.inspectAll(appContext, SuiteCatalog.ALL_WITH_HUB)
            val cachedSnapshots = updateRepository.loadCachedSnapshots()
            val cacheBytes = computeDownloadCacheSizeBytes()
            val canInstall = SuitePackageInstaller.canRequestPackageInstalls(appContext)
            val audit = loadAuditEntriesInternal()

            _uiState.update { current ->
                applySnapshotsAndInstalled(
                    current = current,
                    installedMap = installedMap,
                    snapshots = cachedSnapshots,
                    canInstallPackages = canInstall,
                    cacheSizeBytes = cacheBytes,
                    auditEntries = audit
                )
            }
        }
    }

    private fun observeInstallResults() {
        viewModelScope.launch {
            SuiteInstallResultReceiver.results.collect { event ->
                handleInstallResultEvent(event)
            }
        }
    }

    private fun handleInstallResultEvent(event: InstallResultEvent) {
        val entry = SuiteCatalog.byPackageId(event.packageId) ?: return
        val deferred = pendingInstallResults.remove(event.packageId)

        when (event.status) {
            InstallResultStatus.SUCCESS -> {
                updateItemStage(entry.id, InstallStage.Installed)
                deferred?.complete(event.status)
                refreshInstalled()
                SuiteNotificationHelper.cancelUpdatesNotification(appContext)
            }
            InstallResultStatus.PENDING_USER_ACTION -> {
                updateItemStage(entry.id, InstallStage.Installing)
            }
            InstallResultStatus.CANCELLED -> {
                updateItemStage(
                    entry.id,
                    InstallStage.Error(InstallErrorKind.CANCELLED, event.message)
                )
                deferred?.complete(event.status)
            }
            InstallResultStatus.FAILED_CONFLICT -> {
                updateItemStage(
                    entry.id,
                    InstallStage.Error(InstallErrorKind.SIGNATURE_MISMATCH, event.message)
                )
                deferred?.complete(event.status)
            }
            InstallResultStatus.FAILED,
            InstallResultStatus.FAILED_INCOMPATIBLE,
            InstallResultStatus.FAILED_STORAGE,
            InstallResultStatus.FAILED_INVALID -> {
                updateItemStage(
                    entry.id,
                    InstallStage.Error(InstallErrorKind.INSTALL_FAILED, event.message)
                )
                deferred?.complete(event.status)
            }
        }
    }

    fun onPackageChanged() {
        refreshInstalled()
    }

    fun refreshInstalled() {
        viewModelScope.launch(Dispatchers.IO) {
            val installedMap = InstalledAppInspector.inspectAll(appContext, SuiteCatalog.ALL_WITH_HUB)
            val canInstall = SuitePackageInstaller.canRequestPackageInstalls(appContext)
            val cacheBytes = computeDownloadCacheSizeBytes()
            _uiState.update { current ->
                val updatedApps = current.apps.map { item ->
                    val status = installedMap[item.entry.id] ?: item.installed
                    val edition = resolveEditionAfterInspection(item, status)
                    item.copy(installed = status, selectedEdition = edition)
                }
                val updatedHub = current.hubState?.let { hub ->
                    val status = installedMap[hub.entry.id] ?: hub.installed
                    hub.copy(installed = status, selectedEdition = AppEdition.STANDARD)
                }
                current.copy(
                    apps = updatedApps,
                    hubState = updatedHub,
                    canInstallPackages = canInstall,
                    cacheSizeBytes = cacheBytes
                )
            }
        }
    }

    fun checkForUpdates(force: Boolean = true) {
        if (!force && !prefs.shouldRunScheduledCheck()) {
            return
        }
        if (refreshJob?.isActive == true) {
            return
        }

        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, statusMessage = null) }
            try {
                val snapshots = updateRepository.refreshAll()
                val installedMap = withContext(Dispatchers.IO) {
                    InstalledAppInspector.inspectAll(appContext, SuiteCatalog.ALL_WITH_HUB)
                }
                val nowMs = System.currentTimeMillis()
                prefs.lastCheckEpochMs = nowMs
                val audit = withContext(Dispatchers.IO) { loadAuditEntriesInternal() }

                _uiState.update { current ->
                    applySnapshotsAndInstalled(
                        current = current.copy(isRefreshing = false, lastCheckEpochMs = nowMs),
                        installedMap = installedMap,
                        snapshots = snapshots,
                        canInstallPackages = SuitePackageInstaller.canRequestPackageInstalls(appContext),
                        cacheSizeBytes = current.cacheSizeBytes,
                        auditEntries = audit
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isRefreshing = false) }
                throw ce
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        statusMessage = "Unable to refresh releases"
                    )
                }
            }
        }
    }

    fun installOrUpdate(appId: String, edition: AppEdition? = null) {
        val canInstall = SuitePackageInstaller.canRequestPackageInstalls(appContext)
        if (!canInstall) {
            _uiState.update {
                it.copy(
                    canInstallPackages = false,
                    showInstallPermissionSheet = true
                )
            }
            return
        }

        if (installJobs[appId]?.isActive == true) {
            return
        }

        val item = findItemState(appId) ?: return
        val targetEdition = resolveTargetEdition(item, edition)
        val cancelFlag = AtomicBoolean(false)
        cancelFlags[appId] = cancelFlag

        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                executeVerifiedInstall(
                    item = item,
                    targetEdition = targetEdition,
                    cancelFlag = cancelFlag
                )
            } finally {
                installJobs.remove(appId)
                cancelFlags.remove(appId)
                val cacheBytes = computeDownloadCacheSizeBytes()
                val audit = loadAuditEntriesInternal()
                _uiState.update {
                    it.copy(cacheSizeBytes = cacheBytes, auditEntries = audit)
                }
            }
        }
        installJobs[appId] = job
    }

    fun cancelInstall(appId: String) {
        cancelFlags[appId]?.set(true)
        installJobs[appId]?.cancel()
        installJobs.remove(appId)
        cancelFlags.remove(appId)
        val item = findItemState(appId)
        if (item != null) {
            pendingInstallResults.remove(item.entry.packageId)?.complete(InstallResultStatus.CANCELLED)
        }
        updateItemStage(appId, InstallStage.Error(InstallErrorKind.CANCELLED))
    }

    fun updateAll() {
        val canInstall = SuitePackageInstaller.canRequestPackageInstalls(appContext)
        if (!canInstall) {
            _uiState.update {
                it.copy(
                    canInstallPackages = false,
                    showInstallPermissionSheet = true
                )
            }
            return
        }
        if (queueJob?.isActive == true) {
            return
        }

        val snapshot = _uiState.value
        val queue = buildList {
            addAll(snapshot.apps.filter { it.hasUpdate })
            snapshot.hubState?.takeIf { it.hasUpdate }?.let(::add)
        }
        if (queue.isEmpty()) return

        queueJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isQueueRunning = true,
                    updateQueueTotal = queue.size,
                    updateQueueCompleted = 0
                )
            }
            try {
                var completed = 0
                for (item in queue) {
                    val targetEdition = resolveTargetEdition(item, edition = null)
                    val cancelFlag = AtomicBoolean(false)
                    cancelFlags[item.entry.id] = cancelFlag
                    val deferred = CompletableDeferred<InstallResultStatus>()
                    pendingInstallResults[item.entry.packageId] = deferred

                    val handoffOk = try {
                        withContext(Dispatchers.IO) {
                            executeVerifiedInstall(item, targetEdition, cancelFlag)
                        }
                    } finally {
                        cancelFlags.remove(item.entry.id)
                    }

                    if (handoffOk) {
                        withTimeoutOrNull(QUEUE_INSTALL_WAIT_TIMEOUT_MS) {
                            deferred.await()
                        }
                    }
                    pendingInstallResults.remove(item.entry.packageId)
                    completed++
                    _uiState.update { it.copy(updateQueueCompleted = completed) }
                }
            } finally {
                val cacheBytes = withContext(Dispatchers.IO) { computeDownloadCacheSizeBytes() }
                val audit = withContext(Dispatchers.IO) { loadAuditEntriesInternal() }
                _uiState.update {
                    it.copy(
                        isQueueRunning = false,
                        cacheSizeBytes = cacheBytes,
                        auditEntries = audit
                    )
                }
            }
        }
    }

    private suspend fun executeVerifiedInstall(
        item: SuiteAppItemState,
        targetEdition: AppEdition,
        cancelFlag: AtomicBoolean
    ): Boolean {
        val entry = item.entry
        val apkAsset = item.assetForEdition(targetEdition)
        if (apkAsset == null) {
            val missingLabel = if (entry.id == SuiteCatalog.ARCA_ID) {
                "${entry.shortName}-*.apk"
            } else {
                entry.apkFileName(targetEdition)
            }
            updateItemStage(
                entry.id,
                InstallStage.Error(InstallErrorKind.MISSING_ASSET, missingLabel)
            )
            return false
        }

        val checksumsAsset = item.checksumsAssetForEdition(targetEdition)
        if (checksumsAsset == null) {
            updateItemStage(
                entry.id,
                InstallStage.Error(
                    InstallErrorKind.MISSING_CHECKSUMS,
                    "Checksum file not found for ${apkAsset.name}"
                )
            )
            return false
        }

        var downloadedPart: File? = null
        return try {
            val sumsBytes = downloadClient.downloadText(
                url = checksumsAsset.downloadUrl,
                expectedRepo = entry.repoName,
                expectedFileName = checksumsAsset.name
            )
            val sumsMap = try {
                Sha256SumsParser.parseBytes(sumsBytes)
            } catch (e: IllegalArgumentException) {
                updateItemStage(
                    entry.id,
                    InstallStage.Error(InstallErrorKind.MISSING_CHECKSUMS, e.message.orEmpty())
                )
                return false
            }

            val expectedHash = sumsMap[apkAsset.name]
            if (expectedHash.isNullOrBlank()) {
                updateItemStage(
                    entry.id,
                    InstallStage.Error(
                        InstallErrorKind.MISSING_CHECKSUMS,
                        "No checksum entry for ${apkAsset.name}"
                    )
                )
                return false
            }

            if (cancelFlag.get()) {
                updateItemStage(entry.id, InstallStage.Error(InstallErrorKind.CANCELLED))
                return false
            }

            val declaredTotal = apkAsset.sizeBytes
            updateItemStage(entry.id, InstallStage.Downloading(0L, declaredTotal))

            var lastReportedBytes = 0L
            var lastReportedAtMs = 0L
            val downloadDir = File(appContext.cacheDir, SuiteDownloadClient.DOWNLOAD_SUBDIR)

            downloadedPart = downloadClient.downloadFile(
                url = apkAsset.downloadUrl,
                expectedRepo = entry.repoName,
                expectedFileName = apkAsset.name,
                destinationDir = downloadDir,
                isCancelled = { cancelFlag.get() },
                onProgress = { downloaded, total ->
                    val now = System.currentTimeMillis()
                    val resolvedTotal = if (total > 0L) total else declaredTotal
                    val finished = resolvedTotal > 0L && downloaded >= resolvedTotal
                    if (finished ||
                        downloaded - lastReportedBytes >= PROGRESS_BYTE_STEP ||
                        now - lastReportedAtMs >= PROGRESS_TIME_STEP_MS
                    ) {
                        lastReportedBytes = downloaded
                        lastReportedAtMs = now
                        updateItemStage(
                            entry.id,
                            InstallStage.Downloading(downloaded, resolvedTotal)
                        )
                    }
                }
            )

            if (cancelFlag.get()) {
                deleteQuietly(downloadedPart)
                updateItemStage(entry.id, InstallStage.Error(InstallErrorKind.CANCELLED))
                return false
            }

            updateItemStage(entry.id, InstallStage.VerifyingSha256)
            val freshInstalled = InstalledAppInspector.inspect(appContext, entry)
            val isEditionSwitch = freshInstalled.isInstalled &&
                freshInstalled.detectedEdition != null &&
                freshInstalled.detectedEdition != targetEdition

            val verification = ApkIntegrityVerifier.verifyApk(
                context = appContext,
                apkFile = downloadedPart,
                expectedSha256Hex = expectedHash,
                entry = entry,
                expectedEdition = targetEdition,
                installedVersionCode = if (freshInstalled.isInstalled) freshInstalled.versionCode else 0L,
                isEditionSwitch = isEditionSwitch
            )

            when (verification) {
                is VerificationResult.Invalid -> {
                    deleteQuietly(downloadedPart)
                    updateItemStage(
                        entry.id,
                        InstallStage.Error(
                            messageKey = mapVerificationError(verification.reason),
                            detail = verification.detail
                        )
                    )
                    false
                }
                is VerificationResult.Valid -> {
                    updateItemStage(entry.id, InstallStage.VerifyingSignature)
                    if (cancelFlag.get()) {
                        deleteQuietly(downloadedPart)
                        updateItemStage(entry.id, InstallStage.Error(InstallErrorKind.CANCELLED))
                        return false
                    }
                    updateItemStage(entry.id, InstallStage.Installing)
                    SuitePackageInstaller.installVerifiedApk(
                        context = appContext,
                        apkFile = downloadedPart,
                        expectedPackageId = entry.packageId,
                        expectedSha256Hex = expectedHash
                    )
                    true
                }
            }
        } catch (ce: CancellationException) {
            deleteQuietly(downloadedPart)
            updateItemStage(entry.id, InstallStage.Error(InstallErrorKind.CANCELLED))
            throw ce
        } catch (de: SuiteDownloadClient.DownloadError) {
            deleteQuietly(downloadedPart)
            updateItemStage(
                entry.id,
                InstallStage.Error(mapDownloadError(de), de.message.orEmpty())
            )
            false
        } catch (e: Exception) {
            deleteQuietly(downloadedPart)
            updateItemStage(
                entry.id,
                InstallStage.Error(InstallErrorKind.INSTALL_FAILED, e.message.orEmpty())
            )
            false
        }
    }

    fun selectEdition(appId: String, edition: AppEdition) {
        val entry = SuiteCatalog.byId(appId) ?: return
        val resolved = entry.normalizeEdition(edition)
        prefs.setPreferredEditionOverride(appId, resolved)

        _uiState.update { current ->
            val updatedApps = current.apps.map { item ->
                if (item.entry.id == appId) item.copy(selectedEdition = resolved) else item
            }
            val updatedHub = current.hubState?.let { hub ->
                if (hub.entry.id == appId) hub.copy(selectedEdition = resolved) else hub
            }
            current.copy(apps = updatedApps, hubState = updatedHub)
        }
    }

    fun setDefaultEdition(edition: AppEdition) {
        prefs.defaultEdition = edition
        _uiState.update { current ->
            val updatedApps = current.apps.map { item ->
                val hasOverride = prefs.getPreferredEditionOverride(item.entry.id) != null
                if (!item.installed.isInstalled &&
                    !hasOverride &&
                    item.entry.supportsOfflineEdition &&
                    item.entry.supportsStandardEdition
                ) {
                    item.copy(selectedEdition = edition)
                } else {
                    item
                }
            }
            current.copy(defaultEdition = edition, apps = updatedApps)
        }
    }

    fun setUpdateInterval(interval: UpdateCheckInterval) {
        prefs.updateInterval = interval
        SuiteBackgroundUpdateWorker.schedule(appContext, interval)
        _uiState.update { it.copy(updateInterval = interval) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.notificationsEnabled = enabled
        if (!enabled) {
            SuiteNotificationHelper.cancelUpdatesNotification(appContext)
        }
        _uiState.update { it.copy(notificationsEnabled = enabled) }
    }

    fun clearDownloadCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val freed = SuiteDownloadClient.clearDownloadCache(appContext)
            val remaining = computeDownloadCacheSizeBytes()
            _uiState.update {
                it.copy(
                    cacheSizeBytes = remaining,
                    statusMessage = if (freed > 0L) "Download cache cleared" else "Cache is already empty"
                )
            }
        }
    }

    fun refreshAuditLog() {
        viewModelScope.launch(Dispatchers.IO) {
            val entries = loadAuditEntriesInternal()
            _uiState.update { it.copy(auditEntries = entries) }
        }
    }

    fun clearAuditLog() {
        PersistentNetworkAudit.clear(appContext)
        _uiState.update { it.copy(auditEntries = emptyList()) }
    }

    fun launchApp(packageId: String): Boolean {
        return InstalledAppInspector.launchApp(appContext, packageId)
    }

    fun setActiveTab(tab: SuiteTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setCatalogFilter(filter: CatalogFilter) {
        _uiState.update { it.copy(catalogFilter = filter) }
    }

    fun selectApp(appId: String?) {
        _uiState.update { it.copy(selectedAppId = appId) }
    }

    fun selectChangelogApp(appId: String?) {
        _uiState.update { it.copy(selectedChangelogAppId = appId) }
    }

    fun showInstallPermissionSheet() {
        _uiState.update { it.copy(showInstallPermissionSheet = true) }
    }

    fun dismissInstallPermissionSheet() {
        _uiState.update {
            it.copy(
                showInstallPermissionSheet = false,
                canInstallPackages = SuitePackageInstaller.canRequestPackageInstalls(appContext)
            )
        }
    }

    fun openInstallPermissionSettings(): Boolean {
        val intent = SuitePackageInstaller.buildInstallPermissionIntent(appContext).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun applySnapshotsAndInstalled(
        current: SuiteUiState,
        installedMap: Map<String, InstalledAppStatus>,
        snapshots: Map<String, RepoReleaseSnapshot>,
        canInstallPackages: Boolean,
        cacheSizeBytes: Long,
        auditEntries: List<NetworkAuditEntry>
    ): SuiteUiState {
        val existingById = buildMap {
            for (item in current.apps) put(item.entry.id, item)
            current.hubState?.let { put(it.entry.id, it) }
        }

        val apps = SuiteCatalog.APPS.map { entry ->
            buildItemState(entry, existingById[entry.id], installedMap[entry.id], snapshots[entry.repoName])
        }
        val hub = buildItemState(
            SuiteCatalog.HUB,
            existingById[SuiteCatalog.HUB.id],
            installedMap[SuiteCatalog.HUB.id],
            snapshots[SuiteCatalog.HUB.repoName]
        )

        return current.copy(
            apps = apps,
            hubState = hub,
            canInstallPackages = canInstallPackages,
            cacheSizeBytes = cacheSizeBytes,
            auditEntries = auditEntries
        )
    }

    private fun buildItemState(
        entry: SuiteAppEntry,
        existing: SuiteAppItemState?,
        installedStatus: InstalledAppStatus?,
        snapshot: RepoReleaseSnapshot?
    ): SuiteAppItemState {
        val installed = installedStatus ?: existing?.installed ?: notInstalledStatus(entry)
        val edition = when {
            !entry.supportsOfflineEdition -> AppEdition.STANDARD
            !entry.supportsStandardEdition -> AppEdition.OFFLINE
            installed.isInstalled && installed.detectedEdition != null -> installed.detectedEdition
            else -> prefs.getPreferredEditionOverride(entry.id) ?: prefs.defaultEdition
        }

        return SuiteAppItemState(
            entry = entry,
            installed = installed,
            latestRelease = snapshot?.latestRelease ?: existing?.latestRelease,
            recentReleases = snapshot?.recentReleases ?: existing?.recentReleases.orEmpty(),
            selectedEdition = edition,
            installStage = existing?.installStage ?: InstallStage.Idle,
            releaseError = snapshot?.error
        )
    }

    private fun resolveEditionAfterInspection(
        item: SuiteAppItemState,
        status: InstalledAppStatus
    ): AppEdition {
        if (!item.entry.supportsOfflineEdition) return AppEdition.STANDARD
        if (!item.entry.supportsStandardEdition) return AppEdition.OFFLINE
        return if (status.isInstalled && status.detectedEdition != null) {
            status.detectedEdition
        } else {
            prefs.getPreferredEditionOverride(item.entry.id) ?: prefs.defaultEdition
        }
    }

    private fun resolveTargetEdition(
        item: SuiteAppItemState,
        edition: AppEdition?
    ): AppEdition {
        if (!item.entry.supportsOfflineEdition) return AppEdition.STANDARD
        if (!item.entry.supportsStandardEdition) return AppEdition.OFFLINE
        if (edition != null) return edition
        if (item.installed.isInstalled && item.installed.detectedEdition != null) {
            return item.installed.detectedEdition
        }
        return item.selectedEdition
    }

    private fun initialDefaultEdition(entry: SuiteAppEntry): AppEdition {
        if (!entry.supportsOfflineEdition) return AppEdition.STANDARD
        if (!entry.supportsStandardEdition) return AppEdition.OFFLINE
        return prefs.getPreferredEditionOverride(entry.id) ?: prefs.defaultEdition
    }

    private fun findItemState(appId: String): SuiteAppItemState? {
        val state = _uiState.value
        return state.apps.firstOrNull { it.entry.id == appId }
            ?: state.hubState?.takeIf { it.entry.id == appId }
    }

    private fun updateItemStage(appId: String, stage: InstallStage) {
        _uiState.update { current ->
            val updatedApps = current.apps.map { item ->
                if (item.entry.id == appId) item.copy(installStage = stage) else item
            }
            val updatedHub = current.hubState?.let { hub ->
                if (hub.entry.id == appId) hub.copy(installStage = stage) else hub
            }
            current.copy(apps = updatedApps, hubState = updatedHub)
        }
    }

    private fun mapDownloadError(error: SuiteDownloadClient.DownloadError): InstallErrorKind =
        when (error) {
            is SuiteDownloadClient.DownloadError.Cancelled -> InstallErrorKind.CANCELLED
            is SuiteDownloadClient.DownloadError.BlockedUrl,
            is SuiteDownloadClient.DownloadError.TooManyRedirects -> InstallErrorKind.BLOCKED_URL
            is SuiteDownloadClient.DownloadError.TooLarge,
            is SuiteDownloadClient.DownloadError.HttpError,
            is SuiteDownloadClient.DownloadError.NetworkError -> InstallErrorKind.NETWORK_ERROR
        }

    private fun mapVerificationError(reason: VerificationFailureReason): InstallErrorKind =
        when (reason) {
            VerificationFailureReason.HASH_MISMATCH -> InstallErrorKind.HASH_MISMATCH
            VerificationFailureReason.SIGNATURE_MISMATCH,
            VerificationFailureReason.MULTI_SIGNER_REJECTED,
            VerificationFailureReason.PACKAGE_MISMATCH -> InstallErrorKind.SIGNATURE_MISMATCH
            VerificationFailureReason.DOWNGRADE_REJECTED -> InstallErrorKind.DOWNGRADE_REJECTED
            VerificationFailureReason.OFFLINE_HAS_INTERNET -> InstallErrorKind.OFFLINE_HAS_INTERNET
            VerificationFailureReason.MISSING_FILE,
            VerificationFailureReason.INVALID_ARCHIVE -> InstallErrorKind.INSTALL_FAILED
        }

    private suspend fun loadAuditEntriesInternal(): List<NetworkAuditEntry> {
        val fromDb = runCatching {
            SyncDatabase.getInstance(appContext)
                .syncDao()
                .getRecentAuditLog(MAX_AUDIT_ENTRIES)
                .map { it.toAuditEntry() }
        }.getOrNull()

        return if (!fromDb.isNullOrEmpty()) {
            fromDb
        } else {
            PersistentNetworkAudit.getOrCreate(appContext).entries().asReversed()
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

    private fun computeDownloadCacheSizeBytes(): Long {
        val cacheRoot = File(appContext.cacheDir, SuiteDownloadClient.DOWNLOAD_SUBDIR)
        if (!cacheRoot.exists()) return 0L
        val canonicalRoot = try {
            cacheRoot.canonicalFile
        } catch (_: IOException) {
            return 0L
        }
        val rootPrefix = canonicalRoot.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }
        return directorySizeBytes(canonicalRoot, rootPrefix)
    }

    private fun directorySizeBytes(dir: File, rootPrefix: String): Long {
        val children = dir.listFiles() ?: return 0L
        var total = 0L
        for (child in children) {
            val canonicalChild = try {
                child.canonicalFile
            } catch (_: IOException) {
                continue
            }
            if (!canonicalChild.path.startsWith(rootPrefix)) continue
            total += if (canonicalChild.isDirectory) {
                directorySizeBytes(canonicalChild, rootPrefix)
            } else {
                canonicalChild.length()
            }
        }
        return total
    }

    private fun deleteQuietly(file: File?) {
        if (file == null) return
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (_: SecurityException) {
            // Ignore cleanup failure for unreachable temp file.
        }
    }

    private fun notInstalledStatus(entry: SuiteAppEntry): InstalledAppStatus = InstalledAppStatus(
        packageId = entry.packageId,
        isInstalled = false,
        versionName = null,
        versionCode = 0L,
        detectedEdition = null,
        isOfficialSignature = false,
        signerSha256Hex = null
    )

    companion object {
        private const val PROGRESS_BYTE_STEP = 64L * 1024L
        private const val PROGRESS_TIME_STEP_MS = 100L
        private const val QUEUE_INSTALL_WAIT_TIMEOUT_MS = 180_000L
        private const val MAX_AUDIT_ENTRIES = 200
    }
}
