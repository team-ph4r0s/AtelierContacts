package team.pharos.suite.ui

import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.InstalledAppStatus
import team.pharos.suite.catalog.SuiteAppEntry
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.SemVerComparator
import team.pharos.sync.update.UpdateCheckInterval
import team.pharos.sync.update.UpdateFailureReason

enum class SuiteTab {
    CATALOG,
    UPDATES,
    SETTINGS
}

enum class CatalogFilter {
    ALL,
    INSTALLED,
    UPDATES
}

enum class InstallErrorKind {
    PERMISSION_REQUIRED,
    MISSING_ASSET,
    MISSING_CHECKSUMS,
    HASH_MISMATCH,
    SIGNATURE_MISMATCH,
    DOWNGRADE_REJECTED,
    OFFLINE_HAS_INTERNET,
    NETWORK_ERROR,
    BLOCKED_URL,
    INSTALL_FAILED,
    CANCELLED
}

sealed interface InstallStage {
    data object Idle : InstallStage
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : InstallStage
    data object VerifyingSha256 : InstallStage
    data object VerifyingSignature : InstallStage
    data object Installing : InstallStage
    data object Installed : InstallStage
    data class Error(val messageKey: InstallErrorKind, val detail: String = "") : InstallStage
}

data class SuiteAppItemState(
    val entry: SuiteAppEntry,
    val installed: InstalledAppStatus,
    val latestRelease: GitHubReleaseInfo?,
    val recentReleases: List<GitHubReleaseInfo>,
    val selectedEdition: AppEdition,
    val installStage: InstallStage = InstallStage.Idle,
    val releaseError: UpdateFailureReason? = null
) {
    val hasUpdate: Boolean
        get() {
            val currentVersion = installed.versionName
            val candidateVersion = latestRelease?.versionName
            if (!installed.isInstalled || currentVersion.isNullOrBlank() || candidateVersion.isNullOrBlank()) {
                return false
            }
            return SemVerComparator.isNewerVersion(candidateVersion, currentVersion)
        }

    val offlineAsset: GitHubReleaseAsset?
        get() {
            val release = latestRelease ?: return null
            if (!entry.supportsOfflineEdition) return null
            return entry.resolveApkAsset(release, AppEdition.OFFLINE)
        }

    val standardAsset: GitHubReleaseAsset?
        get() {
            val release = latestRelease ?: return null
            if (!entry.supportsStandardEdition) return null
            return entry.resolveApkAsset(release, AppEdition.STANDARD)
        }

    val checksumsAsset: GitHubReleaseAsset?
        get() {
            val release = latestRelease ?: return null
            return entry.resolveChecksumsAsset(release, assetForEdition(selectedEdition))
        }

    fun checksumsAssetForEdition(edition: AppEdition): GitHubReleaseAsset? {
        val release = latestRelease ?: return null
        return entry.resolveChecksumsAsset(release, assetForEdition(edition))
    }

    fun assetForEdition(edition: AppEdition): GitHubReleaseAsset? = when (edition) {
        AppEdition.OFFLINE -> offlineAsset
        AppEdition.STANDARD -> standardAsset
    }

    companion object {
        const val SHA256SUMS_FILE_NAME = "SHA256SUMS.txt"
    }
}

data class SuiteUiState(
    val apps: List<SuiteAppItemState> = emptyList(),
    val hubState: SuiteAppItemState? = null,
    val isRefreshing: Boolean = false,
    val lastCheckEpochMs: Long = 0L,
    val activeTab: SuiteTab = SuiteTab.CATALOG,
    val catalogFilter: CatalogFilter = CatalogFilter.ALL,
    val selectedAppId: String? = null,
    val selectedChangelogAppId: String? = null,
    val defaultEdition: AppEdition = AppEdition.OFFLINE,
    val updateInterval: UpdateCheckInterval = UpdateCheckInterval.EVERY_7_DAYS,
    val notificationsEnabled: Boolean = true,
    val canInstallPackages: Boolean = false,
    val showInstallPermissionSheet: Boolean = false,
    val updateQueueTotal: Int = 0,
    val updateQueueCompleted: Int = 0,
    val isQueueRunning: Boolean = false,
    val auditEntries: List<NetworkAuditEntry> = emptyList(),
    val cacheSizeBytes: Long = 0L,
    val statusMessage: String? = null
) {
    val installedCount: Int
        get() = apps.count { it.installed.isInstalled }

    val updateCount: Int
        get() = apps.count { it.hasUpdate } + if (hubState?.hasUpdate == true) 1 else 0
}
