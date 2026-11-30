# Add project specific ProGuard rules here.
-keepattributes SourceFile,LineNumberTable,*Annotation*,JavascriptInterface
-keep class com.jo.notubeplayer.** { *; }
-keepclassmembers class com.jo.notubeplayer.** {
    @android.webkit.JavascriptInterface <methods>;
}
