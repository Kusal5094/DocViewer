# Keep JExcelApi classes used reflectively (logger, BIFF records)
-keep class jxl.** { *; }
-dontwarn jxl.**
-dontwarn org.apache.log4j.**

# Keep bundled ML Kit Text Recognition, VisionKit native pipeline & protobuf/component registrars intact
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_bundled_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.common.** { *; }
-keep class com.google.firebase.components.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.libraries.vision.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.firebase.**

# Keep JNI native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Strip debug Log calls in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
