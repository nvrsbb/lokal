# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.lokal.studio.model.**$$serializer { *; }
-keepclassmembers class com.lokal.studio.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.lokal.studio.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
