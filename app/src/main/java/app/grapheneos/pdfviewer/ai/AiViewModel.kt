package app.grapheneos.pdfviewer.ai

import app.grapheneos.pdfviewer.study.DocInfo
import app.grapheneos.pdfviewer.study.ListenPlayer
import app.grapheneos.pdfviewer.study.QuestionBank
import app.grapheneos.pdfviewer.study.BankQuestion
import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ocr.OcrEngine
import app.grapheneos.pdfviewer.search.PageRetriever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the user can ask the assistant to do. */
enum class AiTask(@StringRes val titleRes: Int) {
    Explain(R.string.ai_tool_explain),
    Summarize(R.string.ai_action_summarize),
    Translate(R.string.ai_tool_translate),
    MindMap(R.string.ai_tool_mindmap),
    Quiz(R.string.ai_tool_quiz),
    Visual(R.string.ai_tool_visual),
    DrugCards(R.string.ai_tool_drugs),
    ExtractText(R.string.ai_tool_ocr),
    Ask(R.string.ai_task_answer),
    SummarizeSelection(R.string.ai_action_summarize),
    ExplainSelection(R.string.ai_action_explain),
    SimplifySelection(R.string.ai_action_simplify),
    TranslateSelection(R.string.ai_action_translate)
}

/** What a text selection can be sent to, in the order the selection menu shows them. */
enum class SelectionAction(@StringRes val labelRes: Int, val readerOnly: Boolean = false) {
    /** Marks the selection on the page; handled by the reader, not the assistant. */
    Highlight(R.string.ai_action_highlight, readerOnly = true),
    /** Marks the selection and opens a note for it; handled by the reader. */
    Note(R.string.ai_action_note, readerOnly = true),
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
    val pageImage: suspend (maxSide: Int) -> ByteArray?,
    /** Text of every page, for questions about the whole lecture with page citations. */
    val pagesText: (suspend () -> List<String>)? = null,
    /** Opens a page of the document (from a citation). */
    val jumpToPage: ((Int) -> Unit)? = null,
    /** The open lecture, so that what is made from it remembers where it came from. */
    val lecture: () -> DocInfo? = { null }
)

sealed interface AiOutput {
    data object Idle : AiOutput
    data class Working(@StringRes val titleRes: Int, val text: String) : AiOutput
    data class Answer(
        @StringRes val titleRes: Int,
        val text: String,
        val note: String? = null,
        /** Pages the answer cites, which can be opened. */
        val pages: List<Int> = emptyList()
    ) : AiOutput
    data class MindMapResult(val root: MindNode) : AiOutput
    data class QuizResult(val quiz: Quiz, val savedCards: Int) : AiOutput
    data class Failure(val message: String) : AiOutput
}

class AiViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val deck = DeckStore(application)

    val engineState: StateFlow<EngineState> = AiEngine.state
    val loadProgress: StateFlow<Float?> = AiEngine.loadProgress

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

    /** True while a Whisper model turns the recorded speech into text. */
    private val _transcribing = MutableStateFlow(false)
    val transcribing: StateFlow<Boolean> = _transcribing.asStateFlow()

    /** Installed Whisper model used for dictation instead of the phone's recognizer. */
    private val _speechModel = MutableStateFlow(ModelStore.speechModel(app))
    val speechModel: StateFlow<InstalledModel?> = _speechModel.asStateFlow()

    /** Installed neural voice that reads aloud (for example an Arabic Piper voice), if any. */
    private val _voice = MutableStateFlow(VoiceStore.installed(app))
    val voice: StateFlow<InstalledVoice?> = _voice.asStateFlow()

    /** Whether models run on the GPU; a loaded model is loaded again so the change applies at once. */
    private val _useGpu = MutableStateFlow(AiEngine.useGpu(app))
    val useGpu: StateFlow<Boolean> = _useGpu.asStateFlow()
    fun setUseGpu(enabled: Boolean) {
        AiEngine.setUseGpu(app, enabled)
        _useGpu.value = enabled
        if (AiEngine.isReady) loadActiveModel()
    }

    /** Whether an idle model leaves memory until the next question. */
    private val _sleepEnabled = MutableStateFlow(AiEngine.sleepEnabled(app))
    val sleepEnabled: StateFlow<Boolean> = _sleepEnabled.asStateFlow()
    fun setSleepEnabled(enabled: Boolean) {
        AiEngine.setSleepEnabled(app, enabled)
        _sleepEnabled.value = enabled
    }

    /** Context size asked for, in tokens; an awake model is loaded again with it. */
    private val _contextSetting = MutableStateFlow(AiEngine.contextSetting(app))
    val contextSetting: StateFlow<Int> = _contextSetting.asStateFlow()
    fun setContextSetting(tokens: Int) {
        AiEngine.setContextSetting(app, tokens)
        _contextSetting.value = tokens
        val ready = AiEngine.state.value as? EngineState.Ready
        if (ready != null && !ready.asleep) loadActiveModel()
    }

    /** How busy the GPU may be, in percent (see [AiEngine.GPU_LIMITS]); applies at once. */
    private val _gpuLimit = MutableStateFlow(AiEngine.gpuLimit(app))
    val gpuLimit: StateFlow<Int> = _gpuLimit.asStateFlow()
    fun setGpuLimit(percent: Int) {
        AiEngine.setGpuLimit(app, percent)
        _gpuLimit.value = percent
    }

    /** Whether the language model adds tashkeel before the voice reads Arabic text. */
    private val _autoTashkeel = MutableStateFlow(Diacritizer.isEnabled(app))
    val autoTashkeel: StateFlow<Boolean> = _autoTashkeel.asStateFlow()
    fun setAutoTashkeel(enabled: Boolean) {
        Diacritizer.setEnabled(app, enabled)
        _autoTashkeel.value = enabled
    }

    /** Who reads aloud. */
    private val _voiceChoice = MutableStateFlow(VoiceChoice.load(app))
    val voiceChoice: StateFlow<VoiceChoice> = _voiceChoice.asStateFlow()

    /** Reads with [choice] from now on; listen mode goes on with it, and otherwise it says a sample. */
    fun chooseVoice(choice: VoiceChoice) {
        saveVoiceChoice(choice)
        if (ListenPlayer.state.value.playing) ListenPlayer.restartSentence() else previewVoice()
    }

    private fun saveVoiceChoice(choice: VoiceChoice) {
        VoiceChoice.save(app, choice)
        _voiceChoice.value = choice
    }

    /** Forgets the installed voice; the natural voice reads instead of it. */
    fun deleteVoice() {
        stopSpeaking()
        _voice.value = null
        if (_voiceChoice.value == VoiceChoice.Installed) saveVoiceChoice(VoiceChoice.parse(null))
        // Waits for the sentence being made with the voice.
        viewModelScope.launch(Dispatchers.IO) { VoiceStore.delete(app) }
    }

    /** Says a short sentence, to hear how the chosen voice sounds. */
    fun previewVoice() {
        val english = _voiceChoice.value == VoiceChoice.Installed && _voice.value?.isArabic == false
        speak(app.getString(if (english) R.string.ai_voice_sample_en else R.string.ai_voice_sample_ar))
    }

    val askText = MutableStateFlow("")

    /** When true, explain / translate / mind map / quiz / questions use the whole document. */
    val wholeDocument = MutableStateFlow(false)

    private val _dueCards = MutableStateFlow<List<Flashcard>>(emptyList())
    val dueCards: StateFlow<List<Flashcard>> = _dueCards.asStateFlow()

    private var job: Job? = null
    private var installJob: Job? = null

    private val speaker by lazy {
        SentenceSpeaker(app, "read", object : SentenceSpeaker.Listener {
            override fun onStart(index: Int) = Unit
            override fun onDone(index: Int) {
                if (index == lastSentence) _speaking.value = false
            }
            override fun onUnavailable() {
                _speaking.value = false
            }
        })
    }
    /** The number of the last sentence being read. */
    private var lastSentence = 0
    private val stt by lazy {
        SttController(
            context = app,
            onPartial = { askText.value = it },
            onFinal = { askText.value = it },
            onError = { _notice.value = app.getString(R.string.ai_stt_failed) },
            onListeningChanged = { _listening.value = it }
        )
    }
    private val whisper by lazy {
        WhisperDictation(
            context = app,
            scope = viewModelScope,
            onTranscribing = { _transcribing.value = it },
            onResult = { askText.value = it },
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
            val (name, _) = VoiceStore.describe(app, uri)
            if (VoiceStore.isVoiceArchive(name.lowercase())) {
                val result = VoiceStore.install(app, uri) { read, total ->
                    _installProgress.value = if (total > 0) (read.toFloat() / total).coerceAtMost(1f) else -1f
                }
                _installProgress.value = null
                _notice.value = when (result) {
                    is VoiceInstallResult.Success -> {
                        _voice.value = result.voice
                        saveVoiceChoice(VoiceChoice.Installed)
                        app.getString(R.string.ai_install_voice_done)
                    }
                    VoiceInstallResult.NotAVoice -> app.getString(R.string.ai_install_voice_bad)
                    VoiceInstallResult.NoSpace -> app.getString(R.string.ai_install_no_space)
                    VoiceInstallResult.Failed -> app.getString(R.string.ai_install_failed)
                }
                return@launch
            }
            val result = ModelStore.install(app, uri) { copied, total ->
                _installProgress.value = if (total > 0) copied.toFloat() / total else -1f
            }
            _installProgress.value = null
            when (result) {
                is InstallResult.Success if result.model.kind == ModelKind.Whisper -> {
                    _speechModel.value = ModelStore.speechModel(app)
                    _notice.value = app.getString(R.string.ai_install_speech_done)
                }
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

    fun deleteSpeechModel() {
        whisper.cancel()
        WhisperBridge.release()
        _speechModel.value?.let { ModelStore.delete(it) }
        _speechModel.value = ModelStore.speechModel(app)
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
            SelectionAction.Highlight, SelectionAction.Note -> Unit
            SelectionAction.ReadAloud -> speak(clean)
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
            stopSpeaking()
            return
        }
        viewModelScope.launch {
            val text = access.pageText()
            if (text.isBlank()) _notice.value = app.getString(R.string.ai_error_no_text) else speak(text)
        }
    }

    fun speak(text: String) {
        val sentences = SpokenText.sentences(text)
        if (sentences.isEmpty()) return
        ListenPlayer.pause()
        lastSentence = sentences.size - 1
        _speaking.value = true
        speaker.say(sentences)
    }

    fun stopSpeaking() {
        if (!_speaking.value) return
        speaker.stop()
        _speaking.value = false
    }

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
                val pagesText = access?.pagesText
                if (wholeDocument.value && pagesText != null) {
                    askWholeLecture(input, pagesText)
                } else {
                    val pageText = sourceText(task, access)
                    answer(task, AiPrompts.ask(input, pageText))
                }
            }
            AiTask.Explain, AiTask.Summarize, AiTask.Translate, AiTask.MindMap, AiTask.Quiz -> {
                val text = sourceText(task, access)
                if (text.isBlank()) {
                    _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_text))
                    return
                }
                when (task) {
                    AiTask.Explain -> answer(task, AiPrompts.explain(text))
                    AiTask.Summarize -> answer(task, AiPrompts.summarize(text))
                    AiTask.Translate -> answer(task, AiPrompts.translate(text))
                    AiTask.MindMap -> mindMap(text)
                    else -> quiz(text, access?.lecture?.invoke())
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
                answer(task, Prompt(AiPrompts.describeVisuals(), image))
            }
            AiTask.DrugCards -> drugCards(access)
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
                notes.append(collect(Prompt(AiPrompts.notes(part, index + 1, parts.size)))).append("\n\n")
            }
            text = notes.toString().trim()
            rounds++
        }
        return text
    }

    private suspend fun collect(contents: Prompt): String {
        val builder = StringBuilder()
        AiEngine.generate(contents).collect { builder.append(it) }
        return AiPrompts.cleanAnswer(builder.toString())
    }

    private suspend fun stream(contents: Prompt, task: AiTask): String {
        val builder = StringBuilder()
        AiEngine.generate(contents).collect { chunk ->
            builder.append(chunk)
            _output.value = AiOutput.Working(task.titleRes, AiPrompts.cleanAnswer(builder.toString()))
        }
        return AiPrompts.cleanAnswer(builder.toString())
    }

    private suspend fun answer(task: AiTask, prompt: String) = answer(task, Prompt(prompt))

    private suspend fun answer(task: AiTask, contents: Prompt) {
        val text = stream(contents, task)
        _output.value = AiOutput.Answer(task.titleRes, text)
    }

    /** Answers from the pages that match the question best, citing them. */
    private suspend fun askWholeLecture(question: String, pagesText: suspend () -> List<String>) {
        _output.value = AiOutput.Working(AiTask.Ask.titleRes, app.getString(R.string.ai_reading_lecture))
        val pages = pagesText()
        if (pages.all { it.isBlank() }) {
            _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_text))
            return
        }
        val excerpts = PageRetriever.excerpts(pages, question, AiPrompts.MAX_CONTEXT_CHARS + 1_500)
        val text = stream(Prompt(AiPrompts.askCited(question, excerpts)), AiTask.Ask)
        val cited = PageRetriever.citedPages(text, pages.size)
        _output.value = AiOutput.Answer(
            AiTask.Ask.titleRes,
            text,
            pages = cited.ifEmpty { excerpts.map { it.page }.take(4) }
        )
    }

    private suspend fun mindMap(text: String) {
        val raw = stream(Prompt(AiPrompts.mindMap(text)), AiTask.MindMap)
        val root = AiPrompts.parseMindMap(raw)
        _output.value = if (root != null) {
            AiOutput.MindMapResult(root)
        } else {
            AiOutput.Answer(AiTask.MindMap.titleRes, raw, app.getString(R.string.ai_error_parse))
        }
    }

    /** Reads the whole lecture and makes one flashcard for every drug it teaches. */
    private suspend fun drugCards(access: PageAccess?) {
        val pagesText = access?.pagesText
        _output.value = AiOutput.Working(AiTask.DrugCards.titleRes, app.getString(R.string.ai_reading_lecture))
        val pages = pagesText?.invoke().orEmpty()
        if (pages.all { it.isBlank() }) {
            _output.value = AiOutput.Failure(app.getString(R.string.ai_error_no_text))
            return
        }
        val parts = DrugExtraction.parts(pages, AiPrompts.MAX_CONTEXT_CHARS)
        val found = mutableListOf<Drug>()
        var unread = 0
        parts.forEachIndexed { index, part ->
            _output.value = AiOutput.Working(AiTask.DrugCards.titleRes, "${index + 1} / ${parts.size}")
            val drugs = DrugExtraction.parse(collect(Prompt(DrugExtraction.prompt(part, AiPrompts.answerLanguage()))))
            if (drugs == null) unread++ else found += drugs
        }
        val drugs = DrugExtraction.merge(found, pages)
        if (drugs.isEmpty()) {
            _output.value = AiOutput.Failure(app.getString(R.string.ai_drugs_none))
            return
        }
        val lecture = access?.lecture?.invoke()?.name.orEmpty()
        val cards = drugs.map { CardDraft(if (lecture.isEmpty()) it.name else "${it.name} ($lecture)", it.describe()) }
        val saved = deck.add(cards, tag = "drug", source = lecture)
        refreshDeck()
        _output.value = AiOutput.Answer(
            AiTask.DrugCards.titleRes,
            drugs.joinToString("\n\n") { "${it.name}\n${it.describe()}" },
            note = app.getString(R.string.ai_drugs_note, saved, unread),
            pages = drugs.mapNotNull { it.page.takeIf { page -> page > 0 } }.distinct().sorted()
        )
    }

    private suspend fun quiz(text: String, lecture: DocInfo?) {
        val raw = stream(Prompt(AiPrompts.quiz(text)), AiTask.Quiz)
        val quiz = AiPrompts.parseQuiz(raw)
        if (quiz == null) {
            _output.value = AiOutput.Answer(AiTask.Quiz.titleRes, raw, app.getString(R.string.ai_error_parse))
            return
        }
        val saved = deck.add(AiPrompts.cardsFor(quiz), source = lecture?.name.orEmpty())
        QuestionBank(app).add(quiz.mcq.map { BankQuestion(it, lecture?.key.orEmpty(), lecture?.name.orEmpty()) })
        refreshDeck()
        _output.value = AiOutput.QuizResult(quiz, saved)
    }

    // endregion

    // region dictation

    val sttAvailable: Boolean get() = stt.isAvailable

    fun startDictation(languageTag: String) {
        val speech = _speechModel.value
        if (speech != null && speech.file.exists()) {
            whisper.start(speech.file, languageTag)
            return
        }
        if (!stt.isAvailable) {
            _notice.value = app.getString(R.string.ai_stt_unavailable)
            return
        }
        stt.start(languageTag)
    }

    fun stopDictation() {
        if (whisper.isActive) whisper.stop() else stt.stop()
    }

    fun notify(message: String) { _notice.value = message }

    // endregion

    // region flashcards

    fun refreshDeck() {
        _dueCards.value = deck.dueCards(System.currentTimeMillis())
    }

    /** A quiz question answered wrongly becomes a flashcard, so it comes back in the review. */
    fun saveMistake(question: Mcq) {
        val front = buildString {
            append(question.question.trim())
            question.options.forEachIndexed { i, option -> append("\n").append('A' + i).append(". ").append(option.trim()) }
        }
        val right = question.options.getOrNull(question.answer)?.let { "${'A' + question.answer}. ${it.trim()}" }.orEmpty()
        val back = listOf(right, question.explanation.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
        viewModelScope.launch(Dispatchers.IO) {
            deck.add(listOf(CardDraft(front, back)), tag = "mistake")
            refreshDeck()
        }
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
        stopSpeaking()
        speaker.shutdown()
        stt.stop()
        if (_speechModel.value != null) {
            whisper.cancel()
            WhisperBridge.release()
        }
    }
}
