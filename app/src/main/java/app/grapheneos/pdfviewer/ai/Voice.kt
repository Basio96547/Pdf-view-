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
import java.util.Locale

/** Reads text aloud with the phone's built-in text-to-speech (Google Arabic voices work offline). */
class TtsController(context: Context, private val onSpeakingChanged: (Boolean) -> Unit) {
    private var ready = false
    private var pending: String? = null
    private var remaining = 0
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = chunkFinished()
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = chunkFinished()
                })
                pending?.let { speak(it) }
            }
        }
    }

    @Synchronized
    private fun chunkFinished() {
        remaining = (remaining - 1).coerceAtLeast(0)
        if (remaining == 0) onSpeakingChanged(false)
    }

    private val appContext = context.applicationContext

    /** Chunks queued on the installed neural voice, when it speaks this text. */
    private val neuralListener = object : NeuralVoice.Listener {
        override fun onStart(id: String) {}
        override fun onDone(id: String) {
            if (id.startsWith(NEURAL_PREFIX)) chunkFinished()
        }
    }

    init {
        NeuralVoice.listeners += neuralListener
    }

    fun speak(text: String) {
        val voice = NeuralVoice.voiceFor(appContext, text)
        if (voice != null) {
            stop()
            val turn = turn
            Thread {
                val loaded = NeuralVoice.load(appContext, voice)
                // Loading takes a second or two: "stop" or another text may have come meanwhile.
                if (turn != this.turn) return@Thread
                if (loaded) {
                    val chunks = splitForSpeech(text, 400)
                    synchronized(this) { remaining = chunks.size }
                    onSpeakingChanged(chunks.isNotEmpty())
                    chunks.forEachIndexed { i, chunk -> NeuralVoice.enqueue(chunk, "$NEURAL_PREFIX$i", 1f) }
                } else {
                    speakWithSystem(text)
                }
            }.start()
            return
        }
        speakWithSystem(text)
    }

    private fun speakWithSystem(text: String) {
        if (!ready) {
            pending = text
            return
        }
        stop()
        val locale = if (AiPrompts.isArabic(text)) Locale.forLanguageTag("ar") else Locale.getDefault()
        val language = tts.isLanguageAvailable(locale)
        tts.language = if (language >= TextToSpeech.LANG_AVAILABLE) locale else Locale.ENGLISH
        val chunks = splitForSpeech(text, TextToSpeech.getMaxSpeechInputLength() - 100)
        synchronized(this) { remaining = chunks.size }
        onSpeakingChanged(chunks.isNotEmpty())
        chunks.forEachIndexed { index, chunk ->
            tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, "chunk-$index")
        }
    }

    /** Changes with every stop, so a text still waiting for its voice is not read after it. */
    @Volatile private var turn = 0

    fun stop() {
        turn++
        pending = null
        NeuralVoice.stop()
        tts.stop()
        synchronized(this) { remaining = 0 }
        onSpeakingChanged(false)
    }

    fun shutdown() {
        NeuralVoice.listeners -= neuralListener
        tts.stop()
        tts.shutdown()
    }

    companion object {
        private const val NEURAL_PREFIX = "tts-"

        /** Splits [text] at sentence or line ends into pieces of at most [maxLength] characters. */
        internal fun splitForSpeech(text: String, maxLength: Int): List<String> {
            val limit = maxLength.coerceAtLeast(200)
            val chunks = mutableListOf<String>()
            val current = StringBuilder()
            val sentences = text.trim().split(Regex("(?<=[.!?؟\\n])\\s+"))
            for (sentence in sentences) {
                var part = sentence
                while (part.length > limit) {
                    if (current.isNotEmpty()) { chunks += current.toString(); current.clear() }
                    // At the last space that fits: half a word is read as another word.
                    val cut = (limit downTo 1).firstOrNull { part[it].isWhitespace() } ?: limit
                    chunks += part.substring(0, cut)
                    part = part.substring(cut).trimStart()
                }
                if (current.length + part.length + 1 > limit && current.isNotEmpty()) {
                    chunks += current.toString()
                    current.clear()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(part)
            }
            if (current.isNotBlank()) chunks += current.toString()
            return chunks.filter { it.isNotBlank() }
        }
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
