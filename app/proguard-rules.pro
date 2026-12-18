# ==============================================================================
# TeckFirst Habit Helper — Release R8 / ProGuard Keep Rules (V105)
# ==============================================================================
# Keep rules are scoped tightly to reflection and serialization entry points so
# R8 full mode can shrink, optimize, and obfuscate the rest of the application.

# ------------------------------------------------------------------------------
# Room 3 (androidx.room3)
# ------------------------------------------------------------------------------
# Preserve RoomDatabase subclasses, KSP-generated *_Impl classes, entities, and DAOs.
-keep class * extends androidx.room3.RoomDatabase { <init>(); }
-keep @androidx.room3.Database class * { *; }
-keep @androidx.room3.Entity class * { <fields>; <init>(...); }
-keep @androidx.room3.Dao interface * { *; }
-keep @androidx.room3.Dao class * { *; }

# ------------------------------------------------------------------------------
# kotlinx.serialization
# ------------------------------------------------------------------------------
# Preserve serializer() entry points and generated $$serializer / Companion types
# used by HabitBackupService JSON export/import under R8 full mode.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.TeckFirst.TeckFirstHabitHelper.**$$serializer { *; }
-keepclassmembers class com.TeckFirst.TeckFirstHabitHelper.** {
    *** Companion;
}
-keepclasseswithmembers class com.TeckFirst.TeckFirstHabitHelper.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ------------------------------------------------------------------------------
# Kotlin Coroutines & Reflection Metadata
# ------------------------------------------------------------------------------
# Preserve kotlin.Metadata, generic signatures, ServiceLoader dispatcher discovery,
# and atomic updater volatile fields used by kotlinx.coroutines.
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, Signature, EnclosingMethod
-keep class kotlin.Metadata { *; }
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.debug.**

# ------------------------------------------------------------------------------
# WorkManager & Play Console Crash Retracing
# ------------------------------------------------------------------------------
# Preserve reflective Worker instantiation for reminder scheduling.
-keep class com.TeckFirst.TeckFirstHabitHelper.notifications.HabitReminderWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
# Retain file names and line numbers for Google Play Console mapping.txt retracing.
-keepattributes SourceFile,LineNumberTable
