# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.

# Keep Retrofit
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>

# Keep Gson
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
# Gson TypeToken subclasses need their generic signature under R8 full mode.
-keep class * extends com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Keep OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Keep Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep @dagger.hilt.android.HiltAndroidApp class * { *; }
-keep @dagger.hilt.android.AndroidEntryPoint class * { *; }
-keep @dagger.hilt.InstallIn class * { *; }

# Keep data classes (Task model and related)
-keep class com.orchestrator.app.data.model.** { *; }

# Keep app's Application class
-keep class com.orchestrator.app.OrchestratorApp { *; }

# Suppress missing annotation-only classes from Google Tink / Error Prone
-dontwarn com.google.errorprone.annotations.**

# Type-safe navigation routes (kotlinx.serialization)
-keep class com.orchestrator.app.nav.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}

# Telemetry API DTOs live outside data.model
-keep class com.orchestrator.app.data.repository.DeviceToken* { *; }
-keep interface com.orchestrator.app.data.repository.TelemetryApi { *; }

# Gson DTO for POST auth/device-session (lives outside data.model)
-keep class com.orchestrator.app.data.api.DeviceSessionClient$SessionResponse { *; }
