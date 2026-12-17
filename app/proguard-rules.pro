# kotlinx.serialization reaches the generated serializers only by reflection, so R8 would
# drop them and the first API call would fail.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class org.tabulis.**$$serializer { *; }
-keepclassmembers class org.tabulis.** {
    *** Companion;
}
-keepclasseswithmembers class org.tabulis.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Field names are the JSON keys.
-keep @kotlinx.serialization.Serializable class org.tabulis.** { *; }
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Tink references compile-time annotations that are not shipped.
-dontwarn com.google.errorprone.annotations.**

# jsoup's optional re2j support is not shipped.
-dontwarn com.google.re2j.**

# The rich text editor calls these from JavaScript by name.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
