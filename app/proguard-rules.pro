-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Tesseract OCR: the native code reads fields and calls methods of these classes by name.
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# llama.cpp / whisper.cpp bridges: JNI function names depend on these class and method names.
-keep class app.grapheneos.pdfviewer.ai.LlamaBridge { *; }
-keep class app.grapheneos.pdfviewer.ai.WhisperBridge { *; }
-keep interface app.grapheneos.pdfviewer.ai.LlamaBridge$TokenCallback { *; }
-keep class * implements app.grapheneos.pdfviewer.ai.LlamaBridge$TokenCallback { *; }
-keep interface app.grapheneos.pdfviewer.ai.LlamaBridge$ProgressListener { *; }
-keep class * implements app.grapheneos.pdfviewer.ai.LlamaBridge$ProgressListener { *; }

# sherpa-onnx: the native code reads the config fields and calls back by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class app.grapheneos.pdfviewer.ai.SamplesCallback { *; }
# commons-compress: formats the app does not use refer to optional libraries.
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
