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
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    /**
     * A model is chosen and answers questions. [gpu] names the GPU it runs on (null on the CPU),
     * [contextTokens] is how much text it takes in at once, and [asleep] means it is out of memory
     * until the next question wakes it.
     */
    data class Ready(
        val modelName: String,
        val supportsImages: Boolean,
        val gpu: String? = null,
        val contextTokens: Int = AiEngine.DEFAULT_CONTEXT,
        val asleep: Boolean = false
    ) : EngineState
    data class Error(val message: String) : EngineState
}

/**
 * The context of a LiteRT-LM model: [request] is what the engine is asked for (null leaves the
 * size built into the model) and [tokens] is what it then runs with, as shown in the panel.
 */
internal data class LiteRtContext(val request: Int?, val tokens: Int)

/**
 * [modelMax] and [dynamic] come from the model file. A model with a fixed context runs with it
 * whatever is asked; one with a dynamic context is asked for the usual size, or its largest when
 * that is smaller.
 */
internal fun liteRtContext(modelMax: Int?, dynamic: Boolean): LiteRtContext = when {
    modelMax == null || modelMax <= 0 -> LiteRtContext(null, AiEngine.DEFAULT_CONTEXT)
    dynamic -> minOf(modelMax, AiEngine.DEFAULT_CONTEXT).let { LiteRtContext(it, it) }
    else -> LiteRtContext(null, modelMax)
}

/**
 * Process-wide wrapper around the loaded model: a LiteRT-LM [Engine], or a GGUF model run by
 * llama.cpp ([LlamaBridge]). Only one model is loaded at a time because on-device models take
 * gigabytes of memory.
 *
 * Sleep mode: a model that has not answered for [IDLE_MILLIS] is taken out of memory (it stops
 * using the processor, GPU and RAM) and is loaded again by the next question.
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

    /** True while a model is chosen, awake or asleep: a question wakes a sleeping model. */
    val isReady: Boolean get() = _state.value is EngineState.Ready

    val supportsImages: Boolean get() = (_state.value as? EngineState.Ready)?.supportsImages == true

    /** Context of the current model in tokens. */
    val contextTokens: Int get() = (_state.value as? EngineState.Ready)?.contextTokens ?: DEFAULT_CONTEXT

    // Settings.
    private const val PREFS = "ai_prefs"
    private const val KEY_GPU = "use_gpu"
    private const val KEY_GPU_LIMIT = "gpu_limit"
    private const val KEY_SLEEP = "sleep"
    private const val KEY_CONTEXT = "context_tokens"

    const val DEFAULT_CONTEXT = 8192

    /** Context sizes to choose from; a long one fits whole lectures but takes more memory. */
    val CONTEXT_CHOICES = listOf(8192, 16384, 32768)

    /** A sleeping model is loaded again on the next question; one minute keeps follow-ups quick. */
    private const val IDLE_MILLIS = 60_000L

    /**
     * The choices for how busy the GPU may be, in percent. Apps cannot set GPU clocks; keeping the
     * GPU idle part of the time makes the phone run it at lower clocks instead. On the S25 Ultra
     * (Adreno 830, about 1.2 GHz at most) 85% is roughly a 1000 MHz ceiling.
     */
    val GPU_LIMITS = listOf(50, 70, 85, 100)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether models run on the GPU when the phone has a usable one (on by default). */
    fun useGpu(context: Context): Boolean = prefs(context).getBoolean(KEY_GPU, true)

    fun setUseGpu(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_GPU, enabled).apply()
    }

    fun gpuLimit(context: Context): Int = prefs(context).getInt(KEY_GPU_LIMIT, 85)

    fun setGpuLimit(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_GPU_LIMIT, percent).apply()
        LlamaBridge.setGpuLimit(percent)
    }

    /** Whether an idle model leaves memory until the next question (on by default). */
    fun sleepEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_SLEEP, true)

    fun setSleepEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SLEEP, enabled).apply()
        if (enabled) scheduleSleep() else sleepJob?.cancel()
    }

    /** The context size asked for, in tokens (long by default; less is used when memory is short). */
    fun contextSetting(context: Context): Int = prefs(context).getInt(KEY_CONTEXT, 32768)

    fun setContextSetting(context: Context, tokens: Int) {
        prefs(context).edit().putInt(KEY_CONTEXT, tokens).apply()
    }

    // Sleep mode.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile
    private var sleepJob: Job? = null
    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var lastModel: InstalledModel? = null

    private fun scheduleSleep() {
        sleepJob?.cancel()
        val context = appContext ?: return
        if (!sleepEnabled(context)) return
        sleepJob = scope.launch {
            delay(IDLE_MILLIS)
            mutex.withLock {
                val ready = _state.value as? EngineState.Ready ?: return@withLock
                if (ready.asleep) return@withLock
                withContext(Dispatchers.IO) { closeEngine() }
                _state.value = ready.copy(asleep = true)
            }
        }
    }

    suspend fun load(context: Context, model: InstalledModel) {
        val app = context.applicationContext
        appContext = app
        lastModel = model
        sleepJob?.cancel()
        mutex.withLock { loadLocked(app, model) }
        scheduleSleep()
    }

    /** Loads [model]; the caller holds [mutex]. */
    private suspend fun loadLocked(appContext: Context, model: InstalledModel) {
        _state.value = EngineState.Loading
        withContext(Dispatchers.IO) {
            closeEngine()
            if (model.kind == ModelKind.Gguf) {
                _loadProgress.value = 0f
                if (LlamaBridge.init(appContext)) LlamaBridge.setGpuLimit(gpuLimit(appContext))
                val error = LlamaBridge.load(
                    appContext, model.file.path, useGpu(appContext), contextSetting(appContext)
                ) { _loadProgress.value = it }
                _loadProgress.value = null
                if (error == null) {
                    llamaLoaded = true
                    _state.value = EngineState.Ready(
                        model.name,
                        supportsImages = false,
                        gpu = LlamaBridge.gpuName(),
                        contextTokens = LlamaBridge.contextSize().takeIf { it > 0 } ?: DEFAULT_CONTEXT
                    )
                } else {
                    _state.value = EngineState.Error(error)
                }
                return@withContext
            }
            val cacheDir = appContext.cacheDir.path
            val context = liteRtContextOf(model.file.path)
            try {
                // GPU first when allowed, then the CPU, which always works. Multimodal models
                // (for example Gemma 3n) can read images; others fall back to text only.
                val gpuFirst = useGpu(appContext)
                var loaded = false
                for (onGpu in if (gpuFirst) listOf(true, false) else listOf(false)) {
                    val backend = { if (onGpu) Backend.GPU() else Backend.CPU() }
                    val gpuName = if (onGpu) "GPU" else null
                    val multimodal = tryCreate(
                        EngineConfig(
                            modelPath = model.file.path,
                            backend = backend(),
                            visionBackend = backend(),
                            maxNumTokens = context.request,
                            cacheDir = cacheDir
                        )
                    )
                    if (multimodal != null) {
                        engine = multimodal
                        _state.value = EngineState.Ready(
                            model.name, supportsImages = true, gpu = gpuName, contextTokens = context.tokens
                        )
                        loaded = true
                        break
                    }
                    val textOnly = tryCreate(
                        EngineConfig(
                            modelPath = model.file.path,
                            backend = backend(),
                            maxNumTokens = context.request,
                            cacheDir = cacheDir
                        )
                    )
                    if (textOnly != null) {
                        engine = textOnly
                        _state.value = EngineState.Ready(
                            model.name, supportsImages = false, gpu = gpuName, contextTokens = context.tokens
                        )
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
                    // Without a size asked for, only a fixed context is known.
                    _state.value = EngineState.Ready(
                        model.name,
                        supportsImages = false,
                        contextTokens = if (context.request == null) context.tokens else DEFAULT_CONTEXT
                    )
                }
            } catch (e: Throwable) {
                closeEngine()
                _state.value = EngineState.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Reads the model's own context size, so the one shown is the one it runs with. */
    private fun liteRtContextOf(path: String): LiteRtContext = runCatching {
        ModelInfo.from(path).use { liteRtContext(it.maxContextTokens(), it.isDynamicContext()) }
    }.getOrElse { liteRtContext(modelMax = null, dynamic = false) }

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
        sleepJob?.cancel()
        lastModel = null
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

    /**
     * Streams the model's answer to [prompt] as text chunks. One request runs at a time. A sleeping
     * model is woken (loaded again) first, and goes back to sleep after a quiet minute.
     */
    fun generate(prompt: Prompt, temperature: Double = 0.4): Flow<String> = flow {
        sleepJob?.cancel()
        try {
            mutex.withLock {
                val ready = _state.value as? EngineState.Ready
                if (ready?.asleep == true) {
                    val context = appContext
                    val model = lastModel
                    if (context == null || model == null) throw IllegalStateException("No model is loaded")
                    loadLocked(context, model)
                    if (_state.value !is EngineState.Ready) {
                        throw IllegalStateException((_state.value as? EngineState.Error)?.message ?: "The model could not wake up")
                    }
                }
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
        } finally {
            scheduleSleep()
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
