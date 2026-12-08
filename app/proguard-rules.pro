# ==============================================================================
# Alkamel Card Printer — R8 / ProGuard Commercial Release Rules
# Protects Room, Jetpack Compose, ViewModels, RouterOS API, ZXing, Biometric,
# while fully minifying & obfuscating licensing logic (data.license.*).
# ==============================================================================

-optimizationpasses 5
-allowaccessmodification
-repackageclasses 'o'

# Strip debug/verbose/info logs in release APK
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Room Database, Entities, DAOs, Models & TypeConverters
-keep class com.alkamel.cardprinter.data.local.entity.** { *; }
-keep class com.alkamel.cardprinter.data.local.model.** { *; }
-keep class com.alkamel.cardprinter.data.local.converter.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface *
-dontwarn androidx.room.paging.**

# Enums used by Room TypeConverters, DataStore, and HMAC License Payload
# Keep exact enum constant names (LIFETIME / EXPIRING) for cryptographic parity,
# while allowing all other licensing classes and methods to be obfuscated.
-keep enum com.alkamel.cardprinter.data.license.LicenseType { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# MikroTik RouterOS API & Data Models
-keep class com.alkamel.cardprinter.data.mikrotik.MikrotikCredentials { *; }
-keep class com.alkamel.cardprinter.data.mikrotik.MikrotikSystemStatus { *; }
-keep class com.alkamel.cardprinter.data.mikrotik.MikrotikVlanInterfaceTraffic { *; }
-keep class com.alkamel.cardprinter.data.mikrotik.MikrotikLiveReportsMetrics { *; }
-dontwarn javax.net.ssl.**

# Jetpack Compose, Lifecycle ViewModels & Kotlin Coroutines
-keep class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.compose.**

# DataStore Preferences
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# ZXing QR Code, Biometric & Coil
-keep class com.google.zxing.** { *; }
-keep class androidx.biometric.** { *; }
-dontwarn com.google.zxing.**
-dontwarn coil.**

# WebView JavaScript Interface (Interactive Map Picker)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
