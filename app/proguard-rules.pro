# Release saat ini tidak memakai minify/obfuscation.
# Jika nanti isMinifyEnabled diaktifkan, jaga WebView JavascriptInterface ini:
-keepclassmembers class app.rustmaker.browser.MainActivity$* {
    @android.webkit.JavascriptInterface <methods>;
}
