# Preserve WebView, Shizuku AIDL, JNI, and Room classes under R8
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Shizuku UserService & AIDL
-keep class com.example.shizuku.ShizukuShellService { *; }
-keep class com.example.shizuku.IShizukuShellService { *; }
-keep class com.example.shizuku.IShizukuShellService$Stub { *; }
-keep class com.example.shizuku.IShizukuShellService$Stub$Proxy { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# Native JNI methods in :performance
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.example.performance.** { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
