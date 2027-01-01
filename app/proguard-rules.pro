# Origami Files ProGuard / R8 rules

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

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

# Keep the provider, algorithm implementations and their class names intact.
# The certificate and CMS helpers are linked directly and may be shrunk.
-keep class org.bouncycastle.jcajce.** { *; }
-keep class org.bouncycastle.jce.** { *; }
-keep class org.bouncycastle.pqc.** { *; }
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.x509.** { *; }
-dontwarn org.bouncycastle.**

# JSch (SFTP)
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**

# Commons Net can select a server-specific directory parser by class name.
-keep,allowoptimization class org.apache.commons.net.ftp.parser.** implements org.apache.commons.net.ftp.FTPFileEntryParser {
    public <init>(...);
}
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

# Rely on Media3, Coil and coroutines' consumer rules. The FFmpeg renderer
# is discovered by name and the decoder calls back into Java through JNI.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class androidx.media3.decoder.SimpleDecoderOutputBuffer { *; }

# Never allow R8 to obfuscate Android XML framework interfaces
-keep class org.xmlpull.v1.** { *; }
-keep class android.content.res.XmlResourceParser { *; }
-keep class android.util.AttributeSet { *; }

# jsoup 的 re2j 依赖是可选的，缺失时会自动回退到 JDK 正则，忽略 R8 报错
-dontwarn com.google.re2j.**
