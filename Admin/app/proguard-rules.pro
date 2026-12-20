# Nova Desk (Admin) release rules.
# Keep rules for serialized/network models and manifest services under R8.

-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod
-keepclassmembers class **$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class com.nova.** {
    <fields>;
    <init>(...);
    static ** Companion;
    static ** serializer(...);
}
-keepclassmembers enum com.nova.** { *; }

-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-keep class com.nova.admin.platform.DeskMessagingService { *; }
