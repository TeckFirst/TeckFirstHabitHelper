# Keep Room 3 generated database implementations under R8 minification.
-keep class * extends androidx.room3.RoomDatabase { <init>(); }
