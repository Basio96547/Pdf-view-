package app.grapheneos.pdfviewer.ai

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ocr.OcrEngine
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the user can ask the assistant to do. */
enum class AiTask(@StringRes val titleRes: Int) {
    Explain(R.string.ai_tool_explain),
    Translate(R.string.ai_tool_translate),
    MindMap(R.string.ai_tool_mindmap),
    Quiz(R.string.ai_tool_quiz),
    Visual(R.string.ai_tool_visual),
    ExtractText(R.string.ai_tool_ocr),
    Ask(R.string.ai_task_answer),
    SummarizeSelection(R.string.ai_action_summarize),
    ExplainSelection(R.string.ai_action_explain),
    SimplifySelection(R.string.ai_action_simplify),
    TranslateSelection(R.string.ai_action_translate)
}

/** What a text selection can be sent to, in the order the selection menu shows them. */
enum class SelectionAction(@StringRes val labelRes: Int) {
    Summarize(R.string.ai_action_summarize),
    Explain(R.string.ai_action_explain),
    ReadAloud(R.string.ai_action_read),
    Simplify(R.string.ai_action_simplify),
    Translate(R.string.ai_action_translate)
}

/** Access to the page currently shown in the viewer. */
class PageAccess(
    val pageText: suspend () -> String,
    val documentText: suspend () -> String,
    /** JPEG of the page as shown, with its longest side at most the given size. */
    val pageImage: suspend (maxSide: Int) -> ByteArray?
)

sealed interface AiOutput {
    data object Idle : AiOutput
    data class Working(@StringRes val titleRes: Int, val text: String) : AiOutput
    data class Answer(@StringRes val titleRes: Int, val text: String, val note: String? = null) : AiOutput
    data class MindMapResult(val root: MindNode) : AiOutput
    data class QuizResult(val quiz: Quiz, val savedCards: Int) : AiOutput
    data class Failure(val message: String) : AiOutput
}

class AiViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val deck = DeckStore(application)

    val engineState: StateFlow<EngineState> = AiEngine.state

    private val _models = MutableStateFlow(ModelStore.list(app))
    val models: StateFlow<List<InstalledModel>> = _models.asStateFlow()

    private val _activeModel = MutableStateFlow(ModelStore.activeModel(app))
    val activeModel: StateFlow<InstalledModel?> = _activeModel.asStateFlow()

    /** Install progress 0..1, -1 when the size is unknown, null when not installing. */
    private val _installProgress = MutableStateFlow<Float?>(null)
    val installProgress: StateFlow<Float?> = _installProgress.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()
    fun clearNotice() { _notice.value = null }

    private val _output = MutableStateFlow<AiOutput>(AiOutput.Idle)
    val output: StateFlow<AiOutput> = _output.asStateFlow()

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    val askText = MutableStateFlow("")

    /** When true, explain / translate / mind map / quiz / questions use the whole document. */
    val wholeDocument = MutableStateFlow(false)

    private val _dueCards = MutableStateFlow<List<Flashcard>>(emptyList())
    val dueCards: StateFlow<List<Flashcard>> = _dueCards.asStateFlow()

    private var job: Job? = null
    private var installJob: Job? = null

    private val tts by lazy { TtsController(app) { _speaking.value = it } }
    private val stt by lazy {
        SttController(
            context = app,
            onPartial = { askText.value = it },
            onFinal = { askText.value = it },
            onError = { _notice.value = app.getString(R.string.ai_stt_failed) },
            onListeningChanged = { _listening.value = it }
        )
    }

    init {
        refreshDeck()
    }

    // region model management

    fun install(uri: android.net.Uri) {
        if (installJob?.isActive == true) return
        installJob = viewModelScope.launch {
            _installProgress.value = -1f
            val result = ModelStore.install(app, uri) { copied, total ->
                _installProgress.value = if (total > 0) copied.toFloat() / total else -1f
            }
            _installProgress.value = null
            when (result) {
                is InstallResult.Success -> {
                    _models.value = ModelStore.list(app)
                    ModelStore.setActive(app, result.model)
                    _activeModel.value = result.model
                    _notice.value = app.getString(R.string.ai_install_done)
                }
                InstallResult.NotAModel -> _notice.value = app.getString(R.string.ai_install_bad_type)
                InstallResult.NoSpace -> _notice.value = app.getString(R.string.ai_install_no_space)
                InstallResult.Failed -> _notice.value = app.getString(R.string.ai_install_failed)
            }
        }
    }

    fun selectModel(model: InstalledModel) {
        ModelStore.setActive(app, model)
        _activeModel.value = model
    }

    fun loadActiveModel() {
        val model = _activeModel.value ?: return
        viewModelScope.launch { AiEngine.load(app, model) }
    }

    fun unloadModel() {
        job?.cancel()
        viewModelScope.launch { AiEngine.unload() }
    }

    fun deleteModel(model: InstalledModel) {
        viewModelScope.launch {
            if ((AiEngine.state.value as? EngineState.Ready)?.modelName == model.name) {
                AiEngine.unload()
            }
            ModelStore.delete(model)
            _models.value = ModelStore.list(app)
            _activeModel.value = ModelStore.activeModel(app)
        }
    }

    // endregion

    // region assistant tasks

    fun stop() {
        job?.cancel()
        if (_output.value is AiOutput.Working) _output.value = AiOutput.Idle
    }

    fun onSelection(action: SelectionAction, text: String, access: PageAccess?) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        when (action) {
            SelectionAction.ReadAloud -> tts.speak(clean)
            SelectionAction.Summarize -> run(AiTask.SummarizeSelection, access, clean)
            SelectionAction.Explain -> run(AiTask.ExplainSelection, access, clean)
            SelectionAction.Simplify -> run(AiTask.SimplifySelection, access, clean)
            SelectionAction.Translate -> run(AiTask.TranslateSelection, access, clean)
        }
    }

    fun ask(access: PageAccess?) {
        val question = askText.value.trim()
        if (question.isNotEmpty()) run(AiTask.Ask, access, question)
    }

    fun readPageAloud(access: PageAccess) {
        if (_speaking.value) {
            tts.stop()
            return
        }
        viewModelScope.launch {
            val text = access.pageText()
            if (text.isBlank()) _notice.value = app.getString(R.string.ai_error_no_text) else tts.speak(text)
        }
    }

    fun speak(text: String) = tts.speak(text)
    fun stopSpeaking() = tts.stop()

    fun run(task: AiTask, access: PageAccess?, input: String = "") {
        job?.cancel()
        job = viewModelScope.launch {
            // Text extraction uses on-device OCR and works without a model.
            if (task != AiTask.ExtractText && !AiEngine.isReady) {
                _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_model))
                return@launch
            }
            _output.value = AiOutput.Working(task.titleRes, "")
            try {
                execute(task, access, input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _output.value = AiOutput.Failure(
                    app.getString(R.string.ai_error_generic, e.message ?: e.javaClass.simpleName)
                )
            }
        }
    }

    private suspend fun execute(task: AiTask, access: PageAccess?, input: String) {
        when (task) {
            AiTask.SummarizeSelection -> answer(task, AiPrompts.summarize(input))
            AiTask.ExplainSelection -> answer(task, AiPrompts.explainTerm(input))
            AiTask.SimplifySelection -> answer(task, AiPrompts.simplify(input))
            AiTask.TranslateSelection -> answer(task, AiPrompts.translate(input))
            AiTask.Ask -> {
                val pageText = sourceText(task, access)
                answer(task, AiPrompts.ask(input, pageText))
            }
            AiTask.Explain, AiTask.Translate, AiTask.MindMap, AiTask.Quiz -> {
                val text = sourceText(task, access)
                if (text.isBlank()) {
                    _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_text))
                    return
                }
                when (task) {
                    AiTask.Explain -> answer(task, AiPrompts.explain(text))
                    AiTask.Translate -> answer(task, AiPrompts.translate(text))
                    AiTask.MindMap -> mindMap(text)
                    else -> quiz(text)
                }
            }
            AiTask.Visual -> {
                if (!AiEngine.supportsImages) {
                    _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_images))
                    return
                }
                val image = access?.pageImage(VISION_IMAGE_SIDE)
                if (image == null) {
                    _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_page))
                    return
                }
                val contents = Contents.of(Content.ImageBytes(image), Content.Text(AiPrompts.describeVisuals()))
                answer(task, contents)
            }
            AiTask.ExtractText -> {
                val image = access?.pageImage(OCR_IMAGE_SIDE)
                if (image == null) {
                    _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_page))
                    return
                }
                val lines = OcrEngine.recognize(app, image)
                _output.value = when {
                    lines == null -> AiOutput.Failure(app.getString(R.string.ocr_failed))
                    lines.isEmpty() -> AiOutput.Failure(app.getString(R.string.ai_ocr_empty))
                    else -> AiOutput.Answer(task.titleRes, lines.joinToString("\n") { it.text })
                }
            }
        }
    }

    /** The text a task works on: the current page, or the whole document shortened to fit. */
    private suspend fun sourceText(task: AiTask, access: PageAccess?): String {
        if (access == null) return ""
        if (!wholeDocument.value) return access.pageText()
        _output.value = AiOutput.Working(task.titleRes, "")
        var text = access.documentText()
        // Long documents are condensed piece by piece until they fit the model's context.
        var rounds = 0
        while (text.length > AiPrompts.MAX_CONTEXT_CHARS && rounds < 3) {
            val parts = AiPrompts.chunk(text)
            val notes = StringBuilder()
            parts.forEachIndexed { index, part ->
                _output.value = AiOutput.Working(task.titleRes, "${index + 1} / ${parts.size}")
                notes.append(collect(Contents.of(AiPrompts.notes(part, index + 1, parts.size)))).append("\n\n")
            }
            text = notes.toString().trim()
            rounds++
        }
        return text
    }

    private suspend fun collect(contents: Contents): String {
        val builder = StringBuilder()
        AiEngine.generate(contents).collect { builder.append(it) }
        return AiPrompts.cleanAnswer(builder.toString())
    }

    private suspend fun stream(contents: Contents, task: AiTask): String {
        val builder = StringBuilder()
        AiEngine.generate(contents).collect { chunk ->
            builder.append(chunk)
            _output.value = AiOutput.Working(task.titleRes, AiPrompts.cleanAnswer(builder.toString()))
        }
        return AiPrompts.cleanAnswer(builder.toString())
    }

    private suspend fun answer(task: AiTask, prompt: String) = answer(task, Contents.of(prompt))

    private suspend fun answer(task: AiTask, contents: Contents) {
        val text = stream(contents, task)
        _output.value = AiOutput.Answer(task.titleRes, text)
    }

    private suspend fun mindMap(text: String) {
        val raw = stream(Contents.of(AiPrompts.mindMap(text)), AiTask.MindMap)
        val root = AiPrompts.parseMindMap(raw)
        _output.value = if (root != null) {
            AiOutput.MindMapResult(root)
        } else {
            AiOutput.Answer(AiTask.MindMap.titleRes, raw, app.getString(R.string.ai_error_parse))
        }
    }

    private suspend fun quiz(text: String) {
        val raw = stream(Contents.of(AiPrompts.quiz(text)), AiTask.Quiz)
        val quiz = AiPrompts.parseQuiz(raw)
        if (quiz == null) {
            _output.value = AiOutput.Answer(AiTask.Quiz.titleRes, raw, app.getString(R.string.ai_error_parse))
            return
        }
        val saved = deck.add(AiPrompts.cardsFor(quiz))
        refreshDeck()
        _output.value = AiOutput.QuizResult(quiz, saved)
    }

    // endregion

    // region dictation

    val sttAvailable: Boolean get() = stt.isAvailable

    fun startDictation(languageTag: String) {
        if (!stt.isAvailable) {
            _notice.value = app.getString(R.string.ai_stt_unavailable)
            return
        }
        stt.start(languageTag)
    }

    fun stopDictation() = stt.stop()

    fun notify(message: String) { _notice.value = message }

    // endregion

    // region flashcards

    fun refreshDeck() {
        _dueCards.value = deck.dueCards(System.currentTimeMillis())
    }

    fun rate(card: Flashcard, rating: Rating) {
        deck.update(Fsrs.review(card, rating, System.currentTimeMillis()))
        refreshDeck()
    }

    // endregion

    companion object {
        /** Longest side of the page picture sent to a vision model. */
        const val VISION_IMAGE_SIDE = 1280

        /** Longest side of the page picture used for OCR; small text needs more pixels. */
        const val OCR_IMAGE_SIDE = 2500
    }

    override fun onCleared() {
        job?.cancel()
        if (_speaking.value) tts.stop()
        tts.shutdown()
        stt.stop()
    }
}
