# Keep JNA and UniFFI generated bindings intact for native calls
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.quietbox_android.** { *; }
-dontwarn com.sun.jna.**
