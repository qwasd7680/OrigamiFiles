# Origami Files ProGuard / R8 rules

# SMBJ & ASN.1
-keep class com.hierynomus.** { *; }
-keep interface com.hierynomus.** { *; }
-keep class com.hierynomus.asn1.** { *; }
-dontwarn com.hierynomus.**

# BouncyCastle
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# SLF4J
-keep class org.slf4j.** { *; }
-dontwarn org.slf4j.**

# Desktop / optional JDK modules referenced by SMBJ/BC
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn java.lang.management.**
-dontwarn net.engio.mbassy.**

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
