# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.freemusicplayer.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.freemusicplayer.app.data.remote.** { *; }
# Retrofit interfaces
-keep,allowobfuscation interface com.freemusicplayer.app.data.remote.**
-dontwarn org.slf4j.**
-dontwarn com.google.errorprone.annotations.**
