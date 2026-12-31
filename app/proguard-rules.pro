# Negarit AI — R8 / ProGuard Keep Rules for Release Builds

# Preserve source file and line numbers for readable crash stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin Metadata & Coroutines
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod

# Room Database Entities, DAOs, Migrations, and Generated Implementations
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.migration.Migration { *; }
-keep @androidx.room.Entity class *
-keep class com.example.data.local.** { *; }

# Jetpack Compose & ViewModels (augments Compose consumer rules)
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# WorkManager CoroutineWorkers (instantiated reflectively by WorkerFactory)
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.service.ModelDownloadWorker { *; }

# BroadcastReceivers & Services declared in AndroidManifest.xml
-keep class com.example.service.** { *; }

# BiometricPrompt / FragmentActivity reflection safety
-keep class androidx.biometric.** { *; }

# OkHttp optional platform/conscrypt references
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn kotlinx.serialization.**

# Model registry & manifest data models
-keep class com.example.model.** { *; }
-keep class com.example.engine.ModelRegistryDocument { *; }
-keep class com.example.engine.ModelRegistryEntry { *; }

# Native JNI boundaries (Sherpa-ONNX / TinyASR / LiteRT-LM)
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.example.engine.AsrEngine { *; }
-keep class com.example.engine.SpeechEngine { *; }
-keep class com.example.engine.LiteRtPlanner { *; }
-keep class com.example.engine.SlmPlanner { *; }
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.k2fsa.sherpa.onnx.**
