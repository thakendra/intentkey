# kotlinx.serialization: keep generated serializers for the wire models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class ai.intentkey.**$$serializer { *; }
-keepclassmembers class ai.intentkey.** { *** Companion; }
-keepclasseswithmembers class ai.intentkey.** { kotlinx.serialization.KSerializer serializer(...); }

# The input method service and settings activity are referenced from XML metadata.
-keep class ai.intentkey.ime.IntentKeyIme
