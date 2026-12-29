package team.pharos.files.ui

import androidx.compose.runtime.Immutable
import team.pharos.crypto.VaultNodeEntry
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.FileTab
import team.pharos.files.core.FileTransferTask
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.data.TrashEntry
import team.pharos.files.vault.RegisteredVaultInfo
import team.pharos.interop.ArcaInstallStatus
import team.pharos.sync.network.NetworkAuditEntry

enum class PharosFilesTab { BROWSE, SEARCH, VAULT, SETTINGS }

@Immutable
data class FilesUiState(
    val activeTab: PharosFilesTab = PharosFilesTab.BROWSE,
    val tabs: List<FileTab> = emptyList(),
    val activeTabIndex: Int = 0,
    val workspaceRootPath: String = "",
    val currentDirectoryPath: String = "",
    val currentEntries: List<FileEntry> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<FileEntry> = emptyList(),
    val sortBy: FileSortBy = FileSortBy.NAME,
    val sortDir: FileSortDir = FileSortDir.ASC,
    val useGridView: Boolean = false,
    val showHiddenFiles: Boolean = false,
    val openFilesOnlyInArca: Boolean = true,
    val arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    val selectedPaths: Set<String> = emptySet(),
    val safRoots: List<SafRootBookmark> = emptyList(),
    val vaultFiles: List<FileEntry> = emptyList(),
    val auditEntries: List<NetworkAuditEntry> = emptyList(),
    val isBusy: Boolean = false,
    val pendingSnackbarMessage: String? = null,
    val storageAccessStatus: StorageAccessStatus = StorageAccessStatus.SAF_OR_SANDBOX_ONLY,
    val storageRoots: List<StorageRoot> = emptyList(),
    val activeRootId: String = "sandbox",
    val recentFiles: List<FileEntry> = emptyList(),
    val recentFilter: RecentMediaFilter = RecentMediaFilter.ALL,
    val allFilesOnboardingDismissed: Boolean = false,
    val showTrashView: Boolean = false,
    val isDrawerOpen: Boolean = false,
    val transferTasks: List<FileTransferTask> = emptyList(),
    val trashEntries: List<TrashEntry> = emptyList(),
    val previewEntry: FileEntry? = null,
    val registeredVaults: List<RegisteredVaultInfo> = emptyList(),
    val unlockedVaultIds: Set<String> = emptySet(),
    val activeVaultId: String? = null,
    val activeVaultDirId: String = "",
    val activeVaultBreadcrumbs: List<Pair<String, String>> = emptyList(),
    val activeVaultEntries: List<VaultNodeEntry> = emptyList(),
    val vaultPreviewText: Pair<String, String>? = null
) {
    val selectionCount: Int
        get() = selectedPaths.size

    val isAllSelected: Boolean
        get() = currentEntries.isNotEmpty() && currentEntries.all { it.path in selectedPaths }
}
