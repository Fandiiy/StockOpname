# Add project specific ProGuard rules here.
# Preserve line numbers and file names for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Keep Firestore data models accessed via reflection (toObject / set).
-keep @androidx.annotation.Keep class * { *; }
-keep @com.google.firebase.firestore.IgnoreExtraProperties class com.example.data.** {
    <init>(...);
    <fields>;
    public <methods>;
}
-keep class com.example.data.** {
    <init>(...);
    <fields>;
    public get*(...);
    public set*(...);
    public is*(...);
}
-keepclassmembers enum com.example.data.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Firebase Firestore annotations & reflection helpers.
-dontwarn com.google.firebase.firestore.**
-keepattributes *Annotation*

# ML Kit Barcode Scanning (bundled/unbundled reflection classes).
-keep class com.google.mlkit.vision.barcode.** { *; }
-keep class com.google.mlkit.vision.common.** { *; }
-dontwarn com.google.mlkit.**

# Jetpack Credential Manager & Google Identity (Google Sign-In).
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn androidx.credentials.**

# Coroutines & CameraX.
-dontwarn kotlinx.coroutines.**
-keep class androidx.camera.** { *; }
