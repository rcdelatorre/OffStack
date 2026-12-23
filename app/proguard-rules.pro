# Preserve line numbers and anonymized source filenames for readable crash traces.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room generated implementations and entities accessed via reflection.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Keep explicitly annotated classes/members if added.
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Preserve Kotlin coroutines ServiceLoader-based factories used internally.
-dontwarn kotlinx.coroutines.**
