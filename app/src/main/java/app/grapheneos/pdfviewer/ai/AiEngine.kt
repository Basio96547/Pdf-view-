package app.grapheneos.pdfviewer.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface EngineState {
    data object Unloaded : EngineState
    data object Loading : EngineState
    data class Ready(val modelName: String, val supportsImages: Boolean) : EngineState
    data class Error(val message: String) : EngineState
}

/**
 * Process-wide wrapper around a single LiteRT-LM [Engine]. Only one model is loaded at a time
 * because on-device models take gigabytes of memory.
 */
object AiEngine {
    private val mutex = Mutex()
    private var engine: Engine? = null

    private val _state = MutableStateFlow<EngineState>(EngineState.Unloaded)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    val isReady: Boolean get() = _state.value is EngineState.Ready
    val supportsImages: Boolean get() = (_state.value as? EngineState.Ready)?.supportsImages == true

    suspend fun load(context: Context, model: InstalledModel) {
        val appContext = context.applicationContext
        mutex.withLock {
            _state.value = EngineState.Loading
            withContext(Dispatchers.IO) {
                closeEngine()
                val cacheDir = appContext.cacheDir.path
                try {
                    // Multimodal models (for example Gemma 3n) can read images; fall back to
                    // text only for models that cannot.
                    val multimodal = tryCreate(
                        EngineConfig(
                            modelPath = model.file.path,
                            backend = Backend.CPU(),
                            visionBackend = Backend.CPU(),
                            cacheDir = cacheDir
                        )
                    )
                    if (multimodal != null) {
                        engine = multimodal
                        _state.value = EngineState.Ready(model.name, supportsImages = true)
                    } else {
                        val textOnly = Engine(
                            EngineConfig(
                                modelPath = model.file.path,
                                backend = Backend.CPU(),
                                cacheDir = cacheDir
                            )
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
    }

    /** Streams the model's answer to [contents] as text chunks. One request runs at a time. */
    fun generate(contents: Contents, temperature: Double = 0.4): Flow<String> = flow {
        mutex.withLock {
            val active = engine ?: throw IllegalStateException("No model is loaded")
            val config = ConversationConfig(
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = temperature)
            )
            active.createConversation(config).use { conversation ->
                conversation.sendMessageStream(contents).collect { message ->
                    val chunk = message.toString()
                    if (chunk.isNotEmpty()) emit(chunk)
                }
            }
        }
    }.flowOn(Dispatchers.Default)
}
