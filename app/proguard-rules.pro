-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.logging.**
