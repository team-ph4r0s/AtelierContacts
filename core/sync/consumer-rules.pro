# Consumer R8 / ProGuard rules for :core:sync (team.pharos.sync).

# WorkManager instantiates ListenableWorker / CoroutineWorker subclasses (e.g. PharosSyncWorker) reflectively.
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Room: SyncDatabase, generated *_Impl classes, entities, and DAOs.
-keep class team.pharos.sync.** extends androidx.room.RoomDatabase {
    <init>();
}
-keep class team.pharos.sync.**_Impl {
    <init>();
}
-keep @androidx.room.Entity class team.pharos.sync.** { *; }
-keep @androidx.room.Dao class team.pharos.sync.** { *; }
