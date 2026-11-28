# Fetchbird Proguard Rules
-keep class uniffi.fetchbird.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
-keep class com.yausername.** { *; }
