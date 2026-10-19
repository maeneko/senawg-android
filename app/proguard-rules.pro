# gomobile: the Go runtime looks these classes and their members up by name from native code.
-keep class go.** { *; }
-keep class org.maeneko.senawg.mobile.** { *; }

# WorkManager's Room database is created by reflection (its generated class is looked up by name).
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.work.impl.** extends androidx.room.RoomDatabase { *; }

# ML Kit builds its components from the registrars named in the manifest, and reads its own models by name.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrarProcessor { *; }
-keep class com.google.android.datatransport.** { *; }
-dontwarn com.google.mlkit.**
