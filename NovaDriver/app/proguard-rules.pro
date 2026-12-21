# Nova Driver release rules.
# Keep rules for Navigation 3 NavKey routes, kotlinx.serialization models, and JNI/manifest entries.

-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod

# Navigation 3 polymorphic SavedState serialization reflects on NavKey subclasses and their serializers.
-keep,includedescriptorclasses class * implements androidx.navigation3.runtime.NavKey { *; }
-keep,includedescriptorclasses class com.nova.driver.navigation.** { *; }

# Keep @Serializable classes, data objects (INSTANCE + instance serializer()), and Companion serializers.
-keep,includedescriptorclasses @kotlinx.serialization.Serializable class com.nova.** {
    <fields>;
    <init>(...);
    public static final ** INSTANCE;
    public static ** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.nova.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class **$$serializer { *; }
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
