# Shizuku instantiates ShellService reflectively by class name (Context or no-arg ctor).
# Keeping only constructors lets R8 inline, shrink, and obfuscate private helpers and fields.
-keep class dev.collinsthomas.memhogs.shizuku.ShellService {
    public <init>(...);
}

# Native Binder dispatches cross-process AIDL transactions into Stub.onTransact().
-keepclassmembers class dev.collinsthomas.memhogs.IShellService$Stub {
    public boolean onTransact(int, android.os.Parcel, android.os.Parcel, int);
}

# Flatten obfuscated packages and widen visibility for more aggressive cross-package inlining.
-repackageclasses ''
-allowaccessmodification

# Strip defensive Kotlin null-check intrinsics from precompiled libraries (Compose, Coroutines, Lifecycle).
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
    public static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String);
    public static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String, java.lang.String);
    public static void checkFieldIsNotNull(java.lang.Object, java.lang.String);
    public static void checkFieldIsNotNull(java.lang.Object, java.lang.String, java.lang.String);
}

# Eliminate coroutines debug assertions and stack-trace recovery in release builds.
-assumenosideeffects class kotlinx.coroutines.DebugKt {
    public static boolean getASSERTIONS_ENABLED() return false;
    public static boolean getDEBUG() return false;
    public static boolean getRECOVER_STACK_TRACES() return false;
}

# Strip verbose, debug, and info logging (and their string allocations) in release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...) return 0;
    public static int d(...) return 0;
    public static int i(...) return 0;
    public static boolean isLoggable(java.lang.String, int) return false;
}
