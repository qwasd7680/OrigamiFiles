# JNI entry points for on-device lyric alignment
-keep class com.origami.files.media.alignment.LyricAlignNativeBridge { *; }
-keep class org.pytorch.executorch.** { *; }
-keep class com.facebook.jni.** { *; }

# Google apksig & REAndroid ARSCLib (APK Toolkit)
-keep class com.android.apksig.** { *; }
-dontwarn com.android.apksig.**
-keep class com.reandroid.** { *; }
-dontwarn com.reandroid.**
