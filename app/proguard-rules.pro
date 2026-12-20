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
