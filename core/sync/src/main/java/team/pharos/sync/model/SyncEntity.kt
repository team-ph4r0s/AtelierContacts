package team.pharos.sync.model

data class SyncFieldValue(
    val value: String,
    val hlc: String,
    val deleted: Boolean = false
)

data class SyncEntity(
    val entityId: String,
    val entityType: String,
    val fields: Map<String, SyncFieldValue>,
    val updatedHlc: String,
    val deleted: Boolean = false
)
