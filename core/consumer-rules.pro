# Consumer R8/ProGuard rules for :core (Room 3 + kotlinx.serialization + Coroutines)

# Keep Room 3 generated database implementations, entities, and DAOs.
-keep class * extends androidx.room3.RoomDatabase { <init>(); }
-keep @androidx.room3.Database class * { *; }
-keep @androidx.room3.Entity class * { <fields>; <init>(...); }
-keep @androidx.room3.Dao interface * { *; }
-keep @androidx.room3.Dao class * { *; }

# Keep kotlinx.serialization generated serializers for local JSON backup DTOs.
-keep,includedescriptorclasses class com.TeckFirst.TeckFirstHabitHelper.**$$serializer { *; }
-keepclassmembers class com.TeckFirst.TeckFirstHabitHelper.** {
    *** Companion;
}
-keepclasseswithmembers class com.TeckFirst.TeckFirstHabitHelper.** {
    kotlinx.serialization.KSerializer serializer(...);
}
