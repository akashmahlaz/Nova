# Nova Driver release rules.
# Keep rules for serialized/network models and reflection-based APIs used at runtime.

# Kotlinx serialization generates serializers by reflection/metadata.
-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod
-keepclassmembers class **$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class com.nova.** {
    <fields>;
    <init>(...);
    static ** Companion;
    static ** serializer(...);
}
-keepclassmembers enum com.nova.** { *; }

# OkHttp/WebRTC keep generic signatures; R8 must preserve WebRTC JNI-invoked classes/callbacks.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Google Maps / Play services are consumer-proguarded, but keep manifest/service entries.
-keep class com.nova.driver.data.ShiftService { *; }
-keep class com.nova.driver.push.NovaMessagingService { *; }
