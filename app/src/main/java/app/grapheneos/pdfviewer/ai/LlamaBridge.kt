package app.grapheneos.pdfviewer.ai

import android.content.Context
import app.grapheneos.pdfviewer.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/**
 * Runs GGUF language models (for example Qwen3 or Gemma) on the phone with llama.cpp, through the
 * `pdfllm` native library (llm_engine.cpp). One model is loaded at a time; [AiEngine] serialises
 * requests.
 *
 * ggml's CPU code ships as several libraries built for different ARM generations
 * (libggml-cpu-android_armv8.2_1.so, …); [init] lets ggml pick the fastest one the phone supports.
 */
internal object LlamaBridge {
    /** Native result codes (see llm_engine.h). */
    private const val OK = 0
    private const val PROMPT_TOO_LONG = 2
    private const val CANCELLED = 4

    /** Default context size in tokens: a page or condensed document plus the answer (8-bit cache). */
    const val CONTEXT_TOKENS = 8192
    private const val MAX_ANSWER_TOKENS = 1536

    /** Called from native code with each piece of the answer as complete UTF-8. */
    fun interface TokenCallback {
        fun onToken(bytes: ByteArray)
    }

    /** Called from native code while the model loads, with progress from 0 to 1. */
    fun interface ProgressListener {
        fun onProgress(progress: Float)
    }

    @Volatile
    private var available: Boolean? = null

    /** Loads the native libraries once. Returns false when llama.cpp cannot run here. */
    @Synchronized
    fun init(context: Context): Boolean {
        available?.let { return it }
        val ok = runCatching {
            System.loadLibrary("pdfllm")
            nativeInit(context.applicationInfo.nativeLibraryDir)
            true
        }.getOrDefault(false)
        available = ok
        return ok
    }

    /** Loads the model, replacing any loaded one. Blocking; returns an error message or null. */
    fun load(
        context: Context,
        path: String,
        useGpu: Boolean,
        contextTokens: Int = CONTEXT_TOKENS,
        onProgress: (Float) -> Unit = {}
    ): String? {
        if (!init(context)) return context.getString(R.string.ai_llama_unavailable)
        return when (nativeLoad(path, contextTokens, useGpu, ProgressListener(onProgress))) {
            OK -> null
            1 -> context.getString(R.string.ai_model_unreadable)
            else -> context.getString(R.string.ai_model_no_memory)
        }
    }

    /** The GPU the loaded model runs on (for example "QUALCOMM Adreno(TM) 750"), or null on the CPU. */
    fun gpuName(): String? = if (available == true) nativeGpuName().takeIf { it.isNotBlank() } else null

    /** Caps how busy the GPU may be (10 to 100 percent); takes effect at the next step. */
    fun setGpuLimit(percent: Int) {
        if (available == true) nativeSetGpuLimit(percent)
    }

    /** Context size of the loaded model in tokens, or 0 when none is loaded. */
    fun contextSize(): Int = if (available == true) nativeContextSize() else 0

    fun unload() {
        if (available == true) nativeUnload()
    }

    /** Streams the answer to [prompt]; cancelling the collector stops generation. */
    fun generate(prompt: String, temperature: Float): Flow<String> = callbackFlow {
        launch(Dispatchers.Default) {
            val callback = TokenCallback { bytes -> trySendBlocking(bytes.toString(Charsets.UTF_8)) }
            when (nativeGenerate(prompt.toByteArray(), MAX_ANSWER_TOKENS, temperature, callback)) {
                OK, CANCELLED -> close()
                PROMPT_TOO_LONG -> close(IllegalStateException("The text is too long for the model"))
                else -> close(IllegalStateException("The model could not answer"))
            }
        }
        awaitClose { nativeCancel() }
    }

    private external fun nativeInit(libDir: String)
    private external fun nativeLoad(
        path: String,
        contextTokens: Int,
        useGpu: Boolean,
        listener: ProgressListener
    ): Int
    private external fun nativeGpuName(): String
    private external fun nativeContextSize(): Int
    private external fun nativeSetGpuLimit(percent: Int)
    private external fun nativeGenerate(
        prompt: ByteArray,
        maxTokens: Int,
        temperature: Float,
        callback: TokenCallback
    ): Int
    private external fun nativeCancel()
    private external fun nativeUnload()
}
