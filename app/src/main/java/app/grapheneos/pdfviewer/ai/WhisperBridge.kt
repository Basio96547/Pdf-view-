package app.grapheneos.pdfviewer.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Offline speech recognition with a Whisper model (ggml `.bin` file installed by the user) through
 * whisper.cpp in the `pdfwhisper` native library.
 */
internal object WhisperBridge {
    private val mutex = Mutex()
    private var loadedPath: String? = null

    @Volatile
    private var available = false

    /** Loads the native libraries once; whisper.cpp shares ggml's CPU variants with llama.cpp. */
    @Synchronized
    fun init(context: Context): Boolean {
        if (!available) {
            available = runCatching {
                System.loadLibrary("pdfwhisper")
                nativeInit(context.applicationInfo.nativeLibraryDir)
                true
            }.getOrDefault(false)
        }
        return available
    }

    /**
     * Transcribes 16 kHz mono [pcm] in [language] ("ar", "en" or "auto"). Returns null when the
     * model cannot be used or recognition failed.
     */
    suspend fun transcribe(context: Context, model: File, pcm: FloatArray, language: String): String? =
        withContext(Dispatchers.Default) {
            if (!init(context) || pcm.isEmpty()) return@withContext null
            mutex.withLock {
                if (loadedPath != model.path) {
                    if (nativeLoad(model.path) != 0) {
                        loadedPath = null
                        return@withLock null
                    }
                    loadedPath = model.path
                }
                nativeTranscribe(pcm, language)?.toString(Charsets.UTF_8)?.trim()
            }
        }

    fun cancel() {
        if (available) nativeCancel()
    }

    /** Frees the model's memory; it is loaded again on the next use. */
    fun release() {
        if (!available) return
        nativeUnload()
        loadedPath = null
    }

    private external fun nativeInit(libDir: String)
    private external fun nativeLoad(path: String): Int
    private external fun nativeTranscribe(pcm: FloatArray, language: String): ByteArray?
    private external fun nativeCancel()
    private external fun nativeUnload()
}
