# Menjaga class internal Neo SDK Call
-keep class com.neo.lib_call.** { *; }

# Menjaga class Linphone SDK & native methods
-keep class org.linphone.** { *; }
-dontwarn org.linphone.**

# Menjaga stack protokol pendukung (SIP stack & media engine)
-keep class org.bellesip.** { *; }
-dontwarn org.bellesip.**

-keep class org.mediastreamer2.** { *; }
-dontwarn org.mediastreamer2.**

# Menjaga deklarasi method native JNI di seluruh proyek
-keepclasseswithmembernames class * {
    native <methods>;
}

# Menjaga metadata class, signature, dan anotasi untuk callback
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature, Exceptions, LineNumberTable