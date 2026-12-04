# Keep WorkManager worker constructors instantiated via reflection.
-keepclassmembers class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep kotlinx.serialization Companion / $$serializer entry points in app & core models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class com.victormanuel.nozzlecast.** {
    *** Companion;
}
-keepclasseswithmembers class com.victormanuel.nozzlecast.**$* {
    <init>(...);
    *** serializer(...);
}

# Optional JVM/logging/TLS provider classes referenced by Ktor / OkHttp / Tink.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn java.lang.instrument.**
