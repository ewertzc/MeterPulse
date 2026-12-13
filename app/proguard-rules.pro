# ==============================================================================
# MeterPulse Release R8 / ProGuard Rules
# ==============================================================================

-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, AnnotationDefault

# ---- Kotlinx Serialization (Backup v1, Home Assistant API, Navigation routes, OCR handoff) ----
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.meterpulse.app.**$$serializer { *; }
-keepclassmembers class com.meterpulse.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.meterpulse.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.meterpulse.app.** { *; }

# ---- Enum stability (Room TypeConverters, DataStore prefs, Backup v1 & HA enum .name persistence) ----
-keepclassmembers enum com.meterpulse.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- Backup v1 & Home Assistant DTOs / Repositories (domain + data) ----
-keep class com.meterpulse.app.domain.backup.** { *; }
-keep class com.meterpulse.app.domain.homeassistant.** { *; }
-keep class com.meterpulse.app.data.backup.** { *; }
-keep class com.meterpulse.app.data.homeassistant.** { *; }

# ---- Room Database, DAOs, Entities, Relations & TypeConverters ----
-keep class com.meterpulse.app.data.local.MeterPulseDatabase { *; }
-keep class com.meterpulse.app.data.local.MeterPulseDatabase_Impl { *; }
-keep class com.meterpulse.app.data.local.dao.** { *; }
-keep class com.meterpulse.app.data.local.entity.** { *; }
-keep class com.meterpulse.app.data.local.relation.** { *; }
-keep class com.meterpulse.app.data.local.converter.** { *; }

# ---- Hilt & WorkManager (@HiltWorker) ----
-keep class com.meterpulse.app.data.homeassistant.HomeAssistantSyncWorker { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters, ...);
}

# ---- Google Tink (Android Keystore AEAD) ----
-keep class com.google.crypto.tink.proto.** { *; }
-dontwarn com.google.crypto.tink.**

# ---- AndroidX Startup Initializers (defensive R8 Full Mode no-arg constructor keep) ----
-keep class * implements androidx.startup.Initializer {
    public <init>();
}

# ---- CameraX (Camera2 default provider reflection) ----
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }

# ---- ML Kit Text Recognition & Firebase Component Discovery (R8 Full Mode fix) ----
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
-keep class com.google.firebase.components.** { *; }
-keep class com.google.mlkit.common.** { *; }
-keep class com.google.mlkit.vision.common.** { *; }
-keep class com.google.mlkit.vision.text.** { *; }
-dontwarn com.google.mlkit.**

# ---- Vico Compose Charts ----
-keep class com.patrykandpatrick.vico.** { *; }

# ---- Jetpack Glance Homescreen Widget (R8 Full Mode safety) ----
-keep class com.meterpulse.app.data.widget.** { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver {
    public <init>();
}
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
-keep class androidx.glance.appwidget.proto.** { *; }
-keep class * extends androidx.glance.appwidget.protobuf.GeneratedMessageLite { *; }

# ---- Compile-time-only J2ObjC annotation referenced by Guava (CameraX/Tink/ML Kit transitive) ----
-dontwarn com.google.j2objc.annotations.RetainedWith
