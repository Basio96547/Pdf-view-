package app.grapheneos.pdfviewer.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A request to the model: text, optionally with a page image for models that read images. */
class Prompt(val text: String, val image: ByteArray? = null)

sealed interface EngineState {
    data object Unloaded : EngineState
    data object Loading : EngineState
    /** [gpu] names the GPU the model runs on, or is null when it runs on the CPU. */
    data class Ready(val modelName: String, val supportsImages: Boolean, val gpu: String? = null) : EngineState
    data class Error(val message: String) : EngineState
}

/**
 * Process-wide wrapper around the loaded model: a LiteRT-LM [Engine], or a GGUF model run by
 * llama.cpp ([LlamaBridge]). Only one model is loaded at a time because on-device models take
 * gigabytes of memory.
 */
object AiEngine {
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var llamaLoaded = false

    private val _state = MutableStateFlow<EngineState>(EngineState.Unloaded)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _loadProgress = MutableStateFlow<Float?>(null)

    /** How much of a GGUF model has loaded (0 to 1), or null when unknown or not loading. */
    val loadProgress: StateFlow<Float?> = _loadProgress.asStateFlow()

    val isReady: Boolean get() = _state.value is EngineState.Ready

    private const val PREFS = "ai_prefs"
    private const val KEY_GPU = "use_gpu"

    /** Whether models run on the GPU when the phone has a usable one (on by default). */
    fun useGpu(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_GPU, true)

    private const val KEY_GPU_LIMIT = "gpu_limit"

    /**
     * The choices for how busy the GPU may be, in percent. Apps cannot set GPU clocks; keeping the
     * GPU idle part of the time makes the phone run it at lower clocks instead. On the S25 Ultra
     * (Adreno 830, about 1.2 GHz at most) 85% is roughly a 1000 MHz ceiling.
     */
    val GPU_LIMITS = listOf(50, 70, 85, 100)

    fun gpuLimit(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_GPU_LIMIT, 85)

    fun setGpuLimit(context: Context, percent: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_GPU_LIMIT, percent).apply()
        LlamaBridge.setGpuLimit(percent)
    }

    fun setUseGpu(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_GPU, enabled).apply()
    }
    val supportsImages: Boolean get() = (_state.value as? EngineState.Ready)?.supportsImages == true

    suspend fun load(context: Context, model: InstalledModel) {
        val appContext = context.applicationContext
        mutex.withLock {
            _state.value = EngineState.Loading
            withContext(Dispatchers.IO) {
                closeEngine()
                if (model.kind == ModelKind.Gguf) {
                    _loadProgress.value = 0f
                    if (LlamaBridge.init(appContext)) LlamaBridge.setGpuLimit(gpuLimit(appContext))
                    val error = LlamaBridge.load(appContext, model.file.path, useGpu(appContext)) {
                        _loadProgress.value = it
                    }
                    _loadProgress.value = null
                    if (error == null) {
                        llamaLoaded = true
                        _state.value = EngineState.Ready(model.name, supportsImages = false, gpu = LlamaBridge.gpuName())
                    } else {
                        _state.value = EngineState.Error(error)
                    }
                    return@withContext
                }
                val cacheDir = appContext.cacheDir.path
                try {
                    // GPU first when allowed, then the CPU, which always works. Multimodal models
                    // (for example Gemma 3n) can read images; others fall back to text only.
                    val gpuFirst = useGpu(appContext)
                    var loaded = false
                    for (onGpu in if (gpuFirst) listOf(true, false) else listOf(false)) {
                        val backend = { if (onGpu) Backend.GPU() else Backend.CPU() }
                        val multimodal = tryCreate(
                            EngineConfig(
                                modelPath = model.file.path,
                                backend = backend(),
                                visionBackend = backend(),
                                cacheDir = cacheDir
                            )
                        )
                        val gpuName = if (onGpu) "GPU" else null
                        if (multimodal != null) {
                            engine = multimodal
                            _state.value = EngineState.Ready(model.name, supportsImages = true, gpu = gpuName)
                            loaded = true
                            break
                        }
                        val textOnly = tryCreate(
                            EngineConfig(modelPath = model.file.path, backend = backend(), cacheDir = cacheDir)
                        )
                        if (textOnly != null) {
                            engine = textOnly
                            _state.value = EngineState.Ready(model.name, supportsImages = false, gpu = gpuName)
                            loaded = true
                            break
                        }
                    }
                    if (!loaded) {
                        // Let the CPU engine report why it failed.
                        val textOnly = Engine(
                            EngineConfig(modelPath = model.file.path, backend = Backend.CPU(), cacheDir = cacheDir)
                        )
                        textOnly.initialize()
                        engine = textOnly
                        _state.value = EngineState.Ready(model.name, supportsImages = false)
                    }
                } catch (e: Throwable) {
                    closeEngine()
                    _state.value = EngineState.Error(e.message ?: e.javaClass.simpleName)
                }
            }
        }
    }

    private fun tryCreate(config: EngineConfig): Engine? {
        val candidate = Engine(config)
        return try {
            candidate.initialize()
            candidate
        } catch (e: Throwable) {
            runCatching { candidate.close() }
            null
        }
    }

    suspend fun unload() {
        mutex.withLock {
            withContext(Dispatchers.IO) { closeEngine() }
            _state.value = EngineState.Unloaded
        }
    }

    private fun closeEngine() {
        engine?.let { runCatching { it.close() } }
        engine = null
        if (llamaLoaded) {
            LlamaBridge.unload()
            llamaLoaded = false
        }
    }

    /** Streams the model's answer to [prompt] as text chunks. One request runs at a time. */
    fun generate(prompt: Prompt, temperature: Double = 0.4): Flow<String> = flow {
        mutex.withLock {
            if (llamaLoaded) {
                LlamaBridge.generate(prompt.text, temperature.toFloat()).collect { emit(it) }
                return@withLock
            }
            val active = engine ?: throw IllegalStateException("No model is loaded")
            val image = prompt.image
            val contents = if (image != null) {
                Contents.of(Content.ImageBytes(image), Content.Text(prompt.text))
            } else {
                Contents.of(prompt.text)
            }
            val config = ConversationConfig(
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = temperature)
            )
            active.createConversation(config).use { conversation ->
                conversation.streamText(contents).collect { emit(it) }
            }
        }
    }.flowOn(Dispatchers.Default)
}

/** Streams the model's reply to [contents] as text chunks; cancelling the collector stops the model. */
private fun Conversation.streamText(contents: Contents): Flow<String> = callbackFlow {
    var finished = false
    val callback = object : MessageCallback {
        override fun onMessage(message: Message) {
            val chunk = message.toString()
            if (chunk.isNotEmpty()) trySend(chunk)
        }

        override fun onDone() {
            finished = true
            close()
        }

        override fun onError(throwable: Throwable) {
            finished = true
            close(throwable)
        }
    }
    sendMessageAsync(contents, callback)
    awaitClose {
        if (!finished) runCatching { cancelProcess() }
    }
}
