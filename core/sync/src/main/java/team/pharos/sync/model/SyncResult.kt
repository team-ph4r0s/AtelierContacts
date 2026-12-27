package team.pharos.sync.model

enum class SyncFailureReason {
    AUTH_FAILED,
    CORRUPT_SNAPSHOT,
    APP_MISMATCH,
    UPLOAD_FAILED,
    REAUTH_REQUIRED,
    NETWORK_ERROR,
    STORAGE_ERROR,
    UNKNOWN
}

sealed class SyncResult {
    data class Success(
        val pushed: Int,
        val pulled: Int,
        val merged: Int,
        val bytesTransferred: Long,
        val conflicts: List<SyncConflict> = emptyList(),
        val snapshotHash: String? = null
    ) : SyncResult()

    data class Skipped(
        val reason: String
    ) : SyncResult()

    data class Failure(
        val message: String,
        val cause: Throwable? = null,
        val requiresReauth: Boolean = false,
        val reason: SyncFailureReason = SyncFailureReason.UNKNOWN,
        val retryable: Boolean = true
    ) : SyncResult()
}
