# Keep JExcelApi classes used reflectively (logger, BIFF records)
-keep class jxl.** { *; }
-dontwarn jxl.**
-dontwarn org.apache.log4j.**

# Bundled ML Kit Text Recognition (on-device OCR)
-dontwarn com.google.mlkit.**

# Strip debug Log calls in release builds & aggressively repackage obfuscated classes
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
-repackageclasses 'o'
-allowaccessmodification
