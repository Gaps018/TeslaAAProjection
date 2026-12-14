# Keep Kotlinx Serialization models for Ktor / WebSocket JSON payloads
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }

-keep,includedescriptorclasses class com.tesla.aaprojection.**$$serializer { *; }
-keepclassmembers class com.tesla.aaprojection.** {
    *** Companion;
}
-keepclasseswithmembers class com.tesla.aaprojection.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Ktor / CIO / Netty & SLF4J
-dontwarn io.ktor.**
-dontwarn io.netty.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
-keep class io.ktor.** { *; }
-keep class io.netty.** { *; }

# Protobuf Lite (Phase 2 AAP messages)
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
