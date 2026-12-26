# PharosDialer R8 / ProGuard rules
# WorkManager and sync consumer rules are owned by :core:sync/consumer-rules.pro.

# Keep line numbers and reflection metadata while scrubbing developer source paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Room: database, KSP-generated *_Impl classes, entities, and DAOs.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class team.pharos.dialer.data.*_Impl {
    <init>();
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# Manifest-declared telecom services, receiver, provider, and reflectively loaded InCallActivity.
# CallNotificationManager resolves InCallActivity via Class.forName().
-keep public class team.pharos.dialer.ui.InCallActivity {
    public <init>();
}
-keep public class team.pharos.dialer.telecom.CallNotificationReceiver {
    public <init>();
}
-keep public class team.pharos.dialer.telecom.PharosInCallService {
    public <init>();
}
-keep public class team.pharos.dialer.telecom.PharosCallScreeningService {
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
