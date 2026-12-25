package team.pharos.sync.model

sealed class SyncResult {
    data class Success(
        val pushed: Int,
        val pulled: Int,
        val merged: Int,
        val conflicts: Int,
        val bytesTransferred: Long
    ) : SyncResult()

    data class Skipped(
        val reason: String
    ) : SyncResult()

    data class Failure(
        val message: String,
        val cause: Throwable? = null,
        val requiresReauth: Boolean = false
    ) : SyncResult()
}
