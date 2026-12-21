# Nova Desk (Admin) release rules.
# Keep rules for Navigation 3 NavKey routes, kotlinx.serialization models, and manifest services under R8.

-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod

# Navigation 3 polymorphic SavedState serialization reflects on NavKey subclasses and their serializers.
-keep,includedescriptorclasses class * implements androidx.navigation3.runtime.NavKey { *; }
-keep,includedescriptorclasses class com.nova.admin.navigation.** { *; }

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

-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-keep class com.nova.admin.platform.DeskMessagingService { *; }
