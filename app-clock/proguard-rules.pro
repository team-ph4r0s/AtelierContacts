# R8 / ProGuard rules for PharosClock (team.pharos.clock)

# Preserve readable stack traces and Kotlin/annotation metadata.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Room: PharosClockDatabase, generated *_Impl classes, entities, and DAOs.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class team.pharos.clock.**_Impl {
    <init>();
}
-keep @androidx.room.Entity class team.pharos.clock.** { *; }
-keep @androidx.room.Dao class team.pharos.clock.** { *; }

# Manifest-declared BroadcastReceivers for alarm delivery and boot rescheduling.
-keep public class team.pharos.clock.alarm.AlarmReceiver {
    public <init>();
}
-keep public class team.pharos.clock.alarm.ClockBootReceiver {
    public <init>();
}

# ViewModel / AndroidViewModel constructors invoked reflectively by ViewModelProvider.
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
    public <init>(android.app.Application);
}
