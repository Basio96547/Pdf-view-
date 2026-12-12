-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Tesseract OCR: the native code reads fields and calls methods of these classes by name.
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
