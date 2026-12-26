# R8 / ProGuard rules for PharosFiles (team.pharos.files)

# Preserve readable stack traces and Kotlin/annotation metadata.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Room: app-files inherits SyncDatabase rules from :core:sync consumer-rules.pro.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class team.pharos.files.**_Impl {
    <init>();
}
-keep @androidx.room.Entity class team.pharos.files.** { *; }
-keep @androidx.room.Dao class team.pharos.files.** { *; }

# Manifest-declared FileProvider for sharing/opening local files.
-keep class androidx.core.content.FileProvider {
    <init>();
}

# ViewModel / AndroidViewModel constructors invoked reflectively by ViewModelProvider.
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
    public <init>(android.app.Application);
}
