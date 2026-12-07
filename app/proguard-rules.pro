# kotlinx.serialization: keep generated serializers for DTOs
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class io.github.nexaris.sonae.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# MapLibre uses JNI
-keep class org.maplibre.** { *; }
-dontwarn org.maplibre.**
