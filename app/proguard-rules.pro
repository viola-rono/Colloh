# Telefam Release Hardening & Aggressive R8 Rules
-optimizationpasses 5
-allowaccessmodification
-overloadaggressively
-repackageclasses 't'
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Strip all Android logging in release builds to prevent sensitive leakage
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int d(...);
    public static int w(...);
    public static int e(...);
}

# Preserve @Keep models & JNI bridge signatures
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class com.telefam.developersforrum.app.core.NativeCoreEngine {
    native <methods>;
}

# Credential Manager & Google Identity
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }

# Play Integrity
-keep class com.google.android.play.core.integrity.** { *; }

# Tink Crypto
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { *; }
-dontwarn com.google.crypto.tink.**

# Moshi Codegen
-keepclassmembers class * {
    @com.squareup.moshi.FromJson <methods>;
    @com.squareup.moshi.ToJson <methods>;
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# libsignal-android native & protocol classes
-keep class org.signal.libsignal.** { *; }
-dontwarn org.signal.libsignal.**

# WorkManager background outbox workers
-keep class * extends androidx.work.CoroutineWorker { <init>(...); }

# Coil animated GIF/WebP decoders
-keep class coil.decode.** { *; }

