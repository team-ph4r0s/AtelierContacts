package team.pharos.sync

import kotlinx.coroutines.flow.StateFlow

enum class SyncProviderType {
    GOOGLE_DRIVE,
    YANDEX_DISK,
    WEBDAV,
    PROTON_DRIVE_BRIDGE,
    SYSTEM_LOCAL
}

enum class SyncState {
    IDLE,
    SYNCING,
    SUCCEEDED,
    FAILED,
    OFFLINE,
    UNCONFIGURED
}

data class SyncStatus(
    val provider: SyncProviderType,
    val state: SyncState,
    val lastSyncEpochMillis: Long? = null,
    val pendingChanges: Int = 0,
    val errorMessage: String? = null
)

interface CloudSyncProvider {
    val providerType: SyncProviderType
    val status: StateFlow<SyncStatus>

    suspend fun isConfigured(): Boolean
    suspend fun push(encryptedPayload: ByteArray): Result<SyncStatus>
    suspend fun pull(): Result<ByteArray>
    suspend fun clearCredentials(): Result<Unit>
}
