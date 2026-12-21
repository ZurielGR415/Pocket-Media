# youtubedl-android & FFmpeg JNI / reflection
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.mediapocket.app.domain.parser.**$$serializer { *; }
-keepclassmembers class com.mediapocket.app.domain.parser.** {
    *** Companion;
}

# Room entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# WorkManager workers
-keep class com.mediapocket.app.worker.DownloadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
