package team.pharos.sync.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sync_items",
    indices = [
        Index(value = ["appId", "entityType"]),
        Index(value = ["appId", "dirty"])
    ]
)
data class SyncItemEntity(
    @PrimaryKey val entityId: String,
    val appId: String,
    val entityType: String,
    val fieldsJson: String,
    val updatedHlc: String,
    val contentHash: String,
    val deleted: Boolean,
    val dirty: Boolean,
    val updatedAtMillis: Long
)

@Entity(tableName = "sync_provider_configs")
data class SyncProviderConfigEntity(
    @PrimaryKey val appId: String,
    val providerType: String,
    val enabled: Boolean,
    val remoteEndpoint: String?,
    val safTreeUri: String?,
    val autoSyncWifiOnly: Boolean,
    val autoSyncChargingOnly: Boolean,
    val intervalMinutes: Int,
    val lastSyncMillis: Long,
    val lastSnapshotHash: String?
)

@Entity(
    tableName = "sync_conflicts",
    indices = [
        Index(value = ["appId", "entityId"])
    ]
)
data class SyncConflictEntity(
    @PrimaryKey val id: String,
    val appId: String,
    val entityId: String,
    val entityType: String,
    val fieldName: String,
    val localValue: String,
    val localHlc: String,
    val remoteValue: String,
    val remoteHlc: String,
    val detectedAtMillis: Long
)

@Entity(
    tableName = "network_audit_log",
    indices = [
        Index(value = ["timestampMillis"])
    ]
)
data class NetworkAuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val method: String,
    val host: String,
    val sanitizedPath: String,
    val requestBytes: Long,
    val responseBytes: Long,
    val statusCode: Int,
    val durationMs: Long,
    val providerType: String,
    val blocked: Boolean,
    val errorNote: String?
)
