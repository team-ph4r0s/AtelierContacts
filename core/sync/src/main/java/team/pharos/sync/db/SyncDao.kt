package team.pharos.sync.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncDao {

    @Query("SELECT * FROM sync_items WHERE entityId = :entityId")
    suspend fun getItem(entityId: String): SyncItemEntity?

    @Query("SELECT * FROM sync_items WHERE appId = :appId ORDER BY updatedHlc ASC")
    suspend fun getItemsForApp(appId: String): List<SyncItemEntity>

    @Query("SELECT * FROM sync_items WHERE appId = :appId AND entityType = :entityType ORDER BY updatedHlc ASC")
    suspend fun getItemsByType(appId: String, entityType: String): List<SyncItemEntity>

    @Query("SELECT * FROM sync_items WHERE appId = :appId AND dirty = 1 ORDER BY updatedHlc ASC")
    suspend fun getDirtyItems(appId: String): List<SyncItemEntity>

    @Query("SELECT COUNT(*) FROM sync_items WHERE appId = :appId AND dirty = 1")
    suspend fun countDirtyItems(appId: String): Int

    @Query("SELECT * FROM sync_items WHERE appId = :appId ORDER BY updatedHlc ASC")
    fun observeItemsForApp(appId: String): Flow<List<SyncItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: SyncItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<SyncItemEntity>)

    @Query("UPDATE sync_items SET dirty = 0 WHERE entityId IN (:entityIds)")
    suspend fun markItemsClean(entityIds: List<String>)

    @Query("DELETE FROM sync_items WHERE entityId = :entityId")
    suspend fun deleteItem(entityId: String)

    @Query("DELETE FROM sync_items WHERE appId = :appId")
    suspend fun deleteItemsForApp(appId: String)

    @Query("SELECT * FROM sync_provider_configs WHERE appId = :appId")
    suspend fun getProviderConfig(appId: String): SyncProviderConfigEntity?

    @Query("SELECT * FROM sync_provider_configs ORDER BY appId ASC")
    suspend fun getAllProviderConfigs(): List<SyncProviderConfigEntity>

    @Query("SELECT * FROM sync_provider_configs WHERE appId = :appId")
    fun observeProviderConfig(appId: String): Flow<SyncProviderConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProviderConfig(config: SyncProviderConfigEntity)

    @Query(
        "UPDATE sync_provider_configs " +
            "SET lastSyncMillis = :lastSyncMillis, lastSnapshotHash = :lastSnapshotHash " +
            "WHERE appId = :appId"
    )
    suspend fun updateSyncCheckpoint(
        appId: String,
        lastSyncMillis: Long,
        lastSnapshotHash: String?
    )

    @Query("DELETE FROM sync_provider_configs WHERE appId = :appId")
    suspend fun deleteProviderConfig(appId: String)

    @Query("SELECT * FROM sync_conflicts WHERE appId = :appId ORDER BY detectedAtMillis DESC")
    fun observeConflicts(appId: String): Flow<List<SyncConflictEntity>>

    @Query("SELECT * FROM sync_conflicts WHERE appId = :appId ORDER BY detectedAtMillis DESC")
    suspend fun getConflicts(appId: String): List<SyncConflictEntity>

    @Query("SELECT * FROM sync_conflicts WHERE id = :id")
    suspend fun getConflict(id: String): SyncConflictEntity?

    @Query("SELECT COUNT(*) FROM sync_conflicts WHERE appId = :appId")
    suspend fun countConflicts(appId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConflict(conflict: SyncConflictEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConflicts(conflicts: List<SyncConflictEntity>)

    @Query("DELETE FROM sync_conflicts WHERE id = :id")
    suspend fun deleteConflict(id: String)

    @Query("DELETE FROM sync_conflicts WHERE appId = :appId AND entityId = :entityId")
    suspend fun deleteConflictsForEntity(appId: String, entityId: String)

    @Query("DELETE FROM sync_conflicts WHERE appId = :appId")
    suspend fun deleteConflictsForApp(appId: String)

    @Insert
    suspend fun insertAuditLog(entry: NetworkAuditLogEntity): Long

    @Query(
        "SELECT * FROM network_audit_log " +
            "ORDER BY timestampMillis DESC, id DESC " +
            "LIMIT :limit"
    )
    fun observeAuditLog(limit: Int = 200): Flow<List<NetworkAuditLogEntity>>

    @Query(
        "SELECT * FROM network_audit_log " +
            "ORDER BY timestampMillis DESC, id DESC " +
            "LIMIT :limit"
    )
    suspend fun getRecentAuditLog(limit: Int = 200): List<NetworkAuditLogEntity>

    @Query(
        "DELETE FROM network_audit_log " +
            "WHERE id NOT IN (" +
            "SELECT id FROM network_audit_log ORDER BY id DESC LIMIT :keepCount" +
            ")"
    )
    suspend fun pruneAuditLog(keepCount: Int = 500): Int

    @Query("DELETE FROM network_audit_log")
    suspend fun clearAuditLog(): Int
}
