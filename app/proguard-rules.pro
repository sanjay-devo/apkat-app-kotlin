# Apkat release rules.
# Firebase, WorkManager, Compose and DataStore ship their own consumer rules.
# The app parses Realtime Database snapshots by hand (no getValue(Class) reflection),
# so no model classes need to be kept.

-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod

# Components referenced from the manifest are kept by AAPT; keep their names stable for
# the accessibility and device-admin settings screens, which show the component.
-keep class com.apkat.app.services.system.ApkatAccessibilityService { *; }
-keep class com.apkat.app.services.system.ApkatDeviceAdminReceiver { *; }

# Strip verbose/debug logs from release builds (no sensitive data is logged in any build).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
