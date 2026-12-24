package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import app.grapheneos.pdfviewer.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Says sentences with the voice the user chose (see [VoiceChoice]), and tells when each one starts and
 * ends. The phone's voice steps in for an installed voice that does not speak the language of the text,
 * and the natural voice for a phone that has no voice for it. Use and callbacks are on the main thread.
 */
class SentenceSpeaker(context: Context, private val name: String, private val listener: Listener) {
    interface Listener {
        fun onStart(index: Int)
        fun onDone(index: Int)
        /** No voice could read the text; the user has been told. */
        fun onUnavailable()
    }

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    /** Changes with every text and every stop, so what an earlier text still reports is ignored. */
    private var turn = 0
    private var phone: TextToSpeech? = null
    private var phoneEngine: String? = null
    /** The engine the user was told cannot read the text, so that listen mode does not say so on each page. */
    private var replaced: String? = null

    private val neuralListener = object : NeuralVoice.Listener {
        override fun onStart(id: String) = report(id, listener::onStart)
        override fun onDone(id: String) = report(id, listener::onDone)
    }

    private val phoneListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = report(utteranceId, listener::onStart)
        override fun onDone(utteranceId: String?) = report(utteranceId, listener::onDone)
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = onDone(utteranceId)
    }

    init {
        NeuralVoice.listeners += neuralListener
    }

    private fun report(id: String?, tell: (Int) -> Unit) {
        val parts = id?.split(':') ?: return
        if (parts.size != 3 || parts[0] != name) return
        val index = parts[2].toIntOrNull() ?: return
        scope.launch { if (parts[1] == turn.toString()) tell(index) }
    }

    fun say(sentences: List<String>, rate: Float = 1f) {
        stop()
        val text = sentences.joinToString(" ")
        job = scope.launch {
            val choice = VoiceChoice.load(app)
            val reader = NeuralVoice.readerFor(app, choice, text)
            if (reader != null && sayWith(reader, sentences, rate)) return@launch
            if (sayWithPhone((choice as? VoiceChoice.Phone)?.engine, text, sentences, rate)) return@launch
            val natural = reader != NeuralReader.NATURAL && sayWith(NeuralReader.NATURAL, sentences, rate)
            if (!natural) {
                tell(app.getString(R.string.voice_unavailable))
                listener.onUnavailable()
            } else if (choice is VoiceChoice.Phone && replaced != choice.engine) {
                replaced = choice.engine
                tell(app.getString(R.string.voice_replaced, PhoneEngine.label(app, choice.engine)))
            }
        }
    }

    private fun tell(message: String) = Toast.makeText(app, message, Toast.LENGTH_LONG).show()

    private suspend fun sayWith(reader: NeuralReader, sentences: List<String>, rate: Float): Boolean {
        if (!withContext(Dispatchers.IO) { NeuralVoice.load(app, reader) }) return false
        sentences.forEachIndexed { i, sentence -> NeuralVoice.enqueue(app, reader, sentence, "$name:$turn:$i", rate) }
        return true
    }

    private suspend fun sayWithPhone(engine: String?, text: String, sentences: List<String>, rate: Float): Boolean {
        val tts = phone(engine) ?: return false
        val locale = when {
            AiPrompts.isArabic(text) -> Locale.forLanguageTag("ar")
            // An Arabic voice does not read English well.
            Locale.getDefault().language == "ar" -> Locale.ENGLISH
            else -> Locale.getDefault()
        }
        if (tts.isLanguageAvailable(locale) < TextToSpeech.LANG_AVAILABLE) return false
        tts.language = locale
        tts.setSpeechRate(rate)
        sentences.forEachIndexed { i, sentence -> tts.speak(sentence, TextToSpeech.QUEUE_ADD, null, "$name:$turn:$i") }
        return true
    }

    /** The phone's speech engine, started when it is first needed; null when it does not start. */
    private suspend fun phone(engine: String?): TextToSpeech? {
        phone?.let { if (engine == phoneEngine) return it else it.shutdown() }
        phone = null
        val started = CompletableDeferred<Int>()
        val tts = TextToSpeech(app, { started.complete(it) }, engine)
        val ready = try {
            withTimeoutOrNull(ENGINE_START_MILLIS) { started.await() } == TextToSpeech.SUCCESS
        } catch (e: CancellationException) {
            tts.shutdown()
            throw e
        }
        if (!ready) {
            tts.shutdown()
            return null
        }
        tts.setOnUtteranceProgressListener(phoneListener)
        phone = tts
        phoneEngine = engine
        return tts
    }

    fun stop() {
        turn++
        job?.cancel()
        NeuralVoice.stop()
        phone?.stop()
    }

    fun shutdown() {
        stop()
        scope.cancel()
        NeuralVoice.listeners -= neuralListener
        phone?.shutdown()
        phone = null
    }

    private companion object {
        const val ENGINE_START_MILLIS = 10_000L
    }
}

/**
 * Dictation with the phone's speech recognizer (Arabic and English). On Android 12+ the on-device
 * recognizer is used when the phone has one, so dictation works offline.
 */
class SttController(
    private val context: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: () -> Unit,
    private val onListeningChanged: (Boolean) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    val isAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    /** Must be called on the main thread. [languageTag] is for example "ar-SA" or "en-US". */
    fun start(languageTag: String) = start(languageTag, allowOnDevice = true)

    private fun start(languageTag: String, allowOnDevice: Boolean) {
        stop()
        // Android 12+ can recognize speech fully on the phone; prefer that, so dictation works
        // offline and the audio never leaves the device.
        val onDevice = allowOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        val created = if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer = created
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
                if (onDevice && isMissingLanguage(error)) {
                    // The on-device model for this language is not installed: ask the phone to
                    // download it for next time and use the regular recognizer now.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runCatching { created.triggerModelDownload(intent) }
                    }
                    mainHandler.post { start(languageTag, allowOnDevice = false) }
                    return
                }
                onListeningChanged(false)
                this@SttController.onError()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                firstResult(partialResults)?.let(onPartial)
            }
            override fun onResults(results: Bundle?) {
                onListeningChanged(false)
                firstResult(results)?.let(onFinal)
            }
        })
        created.startListening(intent)
    }

    private fun isMissingLanguage(error: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)

    fun stop() {
        recognizer?.let {
            runCatching { it.stopListening() }
            runCatching { it.destroy() }
        }
        recognizer = null
        onListeningChanged(false)
    }

    private fun firstResult(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
}
