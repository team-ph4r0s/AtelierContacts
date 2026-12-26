# PharosContacts R8 / ProGuard rules
# WorkManager and sync consumer rules are owned by :core:sync/consumer-rules.pro.

# Keep line numbers and reflection metadata while scrubbing developer source paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Room: database, KSP-generated *_Impl classes, entities, DAOs, and type converters.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class team.pharos.contacts.data.*_Impl {
    <init>();
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class team.pharos.contacts.data.PharosContactsConverters {
    @androidx.room.TypeConverter *;
}

# Manifest-declared providers and app widgets.
-keep public class androidx.core.content.FileProvider {
    public <init>();
}
-keep public class team.pharos.contacts.widget.FavoritesWidgetProvider {
    public <init>();
}
-keep public class team.pharos.contacts.widget.QuickContactWidgetProvider {
    public <init>();
}

# ViewModel constructors invoked reflectively via viewModel() / ViewModelProvider.
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
}
