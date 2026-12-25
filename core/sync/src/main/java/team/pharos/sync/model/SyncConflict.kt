package team.pharos.sync.model

enum class ConflictResolution {
    KEEP_LOCAL,
    KEEP_REMOTE,
    MERGE_CUSTOM
}

data class SyncConflict(
    val id: String,
    val entityId: String,
    val entityType: String,
    val fieldName: String,
    val localValue: SyncFieldValue,
    val remoteValue: SyncFieldValue,
    val detectedAtMillis: Long
)
