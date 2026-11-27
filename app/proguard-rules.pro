# Keep Tink and Serialization classes intact if minification is enabled later
-keepattributes *Annotation*
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep class kotlinx.serialization.** { *; }
-dontwarn org.maplibre.**
