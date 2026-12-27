# R8 / ProGuard rules for PharosSuite (team.pharos.suite)

# Preserve readable stack traces and Kotlin/annotation metadata.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# ViewModel / AndroidViewModel constructors invoked reflectively by ViewModelProvider.
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
    public <init>(android.app.Application);
}

# Manifest-declared PackageInstaller status receiver.
-keep public class team.pharos.suite.installer.SuiteInstallResultReceiver {
    public <init>();
}

# WorkManager background update worker.
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep public class team.pharos.suite.**.SuiteBackgroundUpdateWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# AppEdition is persisted by enum name in SharedPreferences.
-keepclassmembers enum team.pharos.suite.catalog.AppEdition {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# SuiteAppEntry (data class), team.pharos.interop.ArcaSafeOpener (object), and
# team.pharos.interop.ArcaInstallStatus (sealed interface) use direct Kotlin calls only
# (no reflection, Parcelable, Serializable, or manifest instantiation), so no extra -keep is needed.
