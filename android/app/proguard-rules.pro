# Fetchbird Proguard Rules
-keep class uniffi.fetchbird.** { *; }
-keep interface uniffi.fetchbird.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
-keepclassmembers class * extends com.sun.jna.Callback { *; }
-dontwarn com.sun.jna.**

# youtubedl-android & Jackson models
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**

# Apache Commons Compress & IO used by youtubedl-android ZipUtils (ExtraFieldUtils uses reflection)
-keep class org.apache.commons.** { *; }
-dontwarn org.apache.commons.**

# Room database entities & generated impls
-keep class org.fetchbird.android.data.local.** { *; }

# Strip verbose/debug/info Android logs in minified release/benchmark builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
