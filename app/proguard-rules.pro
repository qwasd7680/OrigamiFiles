# Origami Files ProGuard / R8 rules

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# JNI entry points for on-device lyric alignment
-keep class com.origami.files.media.alignment.LyricAlignNativeBridge { *; }
-keep class org.pytorch.executorch.** { *; }
-keep class com.facebook.jni.** { *; }

# MBassador EventBus (used reflectively by SMBJ)
-keep class net.engio.mbassy.** { *; }
-keep interface net.engio.mbassy.** { *; }
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler *;
}
-dontwarn net.engio.mbassy.**

# SMBJ & ASN.1
-keep class com.hierynomus.** { *; }
-keep interface com.hierynomus.** { *; }
-keep class com.hierynomus.asn1.** { *; }
-dontwarn com.hierynomus.**

# BouncyCastle
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# JSch (SFTP)
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**

# Apache Commons Net (FTP)
-keep class org.apache.commons.net.** { *; }
-dontwarn org.apache.commons.net.**

# OkHttp / Okio (WebDAV)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# SLF4J
-keep class org.slf4j.** { *; }
-dontwarn org.slf4j.**

# Desktop / optional JDK modules referenced by SMBJ/BC
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn java.lang.management.**

# Coil 3
-keep class coil3.** { *; }
-dontwarn coil3.**

# Media3
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Haze & Capsule
-keep class dev.chrisbanes.haze.** { *; }
-dontwarn dev.chrisbanes.haze.**
-keep class com.kyant.capsule.** { *; }
-dontwarn com.kyant.capsule.**

# Coroutines & DataStore
-keepclassmembers class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Google apksig & REAndroid ARSCLib (APK Toolkit)
-keep class com.android.apksig.** { *; }
-dontwarn com.android.apksig.**
-keep class com.reandroid.** { *; }
-dontwarn com.reandroid.**

# Never allow R8 to obfuscate Android XML framework interfaces
-keep class org.xmlpull.v1.** { *; }
-keep class android.content.res.XmlResourceParser { *; }
-keep class android.util.AttributeSet { *; }

# jsoup 的 re2j 依赖是可选的，缺失时会自动回退到 JDK 正则，忽略 R8 报错
-dontwarn com.google.re2j.**
