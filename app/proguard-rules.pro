# kotlinx.serialization: keep generated serializers
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}
# libmpv calls back into these from native code
-keep class dev.jdtech.mpv.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Navigation's type-safe routes find enum argument classes by name (Class.forName on the
# serial name), so serializable enums must keep their names. Without this, release builds
# crash at startup while building the nav graph (DetailsRoute.kind: MediaKind).
-keep @kotlinx.serialization.Serializable enum ** { *; }

# Hero trailer WebView bridge: methods are called from JavaScript by name.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

# Room (used by WorkManager, which the home-screen widget brings in) creates each database's
# generated *_Impl class by reflection. R8 stripped WorkDatabase_Impl's constructor in 0.10.0,
# crashing the app at startup inside androidx.startup, before our crash reporter was installed.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Credential Manager (passkeys) finds its Play services part, used on Android 12 and 13, by name.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
