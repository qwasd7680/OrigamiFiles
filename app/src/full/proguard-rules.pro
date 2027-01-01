# JNI entry points for on-device lyric alignment
-keep class com.origami.files.media.alignment.LyricAlignNativeBridge { *; }
-keep class org.pytorch.executorch.** { *; }
-keep class com.facebook.jni.** { *; }

# apksig reads the annotated ASN.1 containers and their fields by reflection
# during signing. Keep the codec metadata even when nothing reads a field directly.
-keep class com.android.apksig.internal.asn1.** { *; }
-keep @com.android.apksig.internal.asn1.Asn1Class class * { *; }
-dontwarn com.android.apksig.**
-dontwarn com.reandroid.**
