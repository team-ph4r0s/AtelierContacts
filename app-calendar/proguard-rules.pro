# PharosCalendar R8 / ProGuard rules
# WorkManager and sync consumer rules are owned by :core:sync/consumer-rules.pro.

# Keep line numbers and reflection metadata while scrubbing developer source paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Room: database, KSP-generated *_Impl classes, entities, and DAOs.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class team.pharos.calendar.data.*_Impl {
    <init>();
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# Manifest-declared receivers, app widgets, and provider.
-keep public class team.pharos.calendar.reminder.CalendarReminderReceiver {
    public <init>();
}
-keep public class team.pharos.calendar.reminder.CalendarBootReceiver {
    public <init>();
}
-keep public class team.pharos.calendar.widget.AgendaWidgetProvider {
    public <init>();
}
-keep public class team.pharos.calendar.widget.CompactMonthWidgetProvider {
    public <init>();
}
-keep public class androidx.core.content.FileProvider {
    public <init>();
}

# ViewModel constructors invoked reflectively via viewModel() / ViewModelProvider.
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
}
