# R8 / ProGuard rules for PharosMessages (team.pharos.messages)

# Preserve readable stack traces and Kotlin/annotation metadata.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Room: PharosMessagesDatabase, generated *_Impl classes, entities, FTS4 tables, and DAOs.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class team.pharos.messages.**_Impl {
    <init>();
}
-keep @androidx.room.Entity class team.pharos.messages.** { *; }
-keep @androidx.room.Fts4 class team.pharos.messages.** { *; }
-keep @androidx.room.Dao class team.pharos.messages.** { *; }

# ViewModel / AndroidViewModel constructors invoked reflectively by ViewModelProvider.
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
    public <init>(android.app.Application);
}

# Manifest-declared FileProvider (scoped strictly to cacheDir/mms_handoff/) and isolated sandbox service.
-keep class androidx.core.content.FileProvider {
    <init>();
}
-keep class team.pharos.messages.sandbox.GuestAttachmentSandboxService {
    <init>();
}

# Keep GuestSafetyLevel enum helpers for IPC/serialization safety.
-keepclassmembers enum team.pharos.messages.sandbox.GuestSafetyLevel {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
