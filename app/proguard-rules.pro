# R8 / ProGuard configuration for Sensei Pingüi

# Preserve line numbers and source filenames for clear crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep DataStore / Coroutines / Kotlin metadata
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }

# Keep Firebase AI Logic, App Check & Google Services types
-keep class com.google.firebase.ai.** { *; }
-keep class com.google.firebase.appcheck.** { *; }
-keep class com.google.firebase.FirebaseApp { *; }
-keepnames class com.google.firebase.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}

# Keep Room Database, DAOs, and Entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface *
-keepclassmembers class com.example.data.local.** { *; }
-keepclassmembers class com.example.model.** { *; }

# Keep PdfBox-Android & FontBox classes used for chunked local PDF extraction
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.logging.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

# Keep ONNX Runtime Android JNI classes (used by local Supertonic 3 TTS)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

