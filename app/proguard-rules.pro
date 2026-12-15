# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.heyiq.**$$serializer { *; }
-keepclassmembers class com.heyiq.** {
    *** Companion;
}
-keepclasseswithmembers class com.heyiq.** {
    kotlinx.serialization.KSerializer serializer(...);
}
