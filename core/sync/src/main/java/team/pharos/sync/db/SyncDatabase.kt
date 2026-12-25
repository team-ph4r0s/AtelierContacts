package team.pharos.sync.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SyncItemEntity::class,
        SyncProviderConfigEntity::class,
        SyncConflictEntity::class,
        NetworkAuditLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SyncDatabase : RoomDatabase() {
    abstract fun syncDao(): SyncDao

    companion object {
        const val DATABASE_NAME = "pharos_sync.db"

        @Volatile
        private var instance: SyncDatabase? = null

        fun getInstance(context: Context): SyncDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SyncDatabase::class.java,
                    DATABASE_NAME
                ).build().also { created ->
                    instance = created
                }
            }
    }
}
