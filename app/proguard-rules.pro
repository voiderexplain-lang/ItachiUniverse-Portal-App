# Preserve JavascriptInterface bridge methods for WebView
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
-keep class com.itachi.universe.NativeBridge { *; }
