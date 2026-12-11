package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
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
                pending = null
            }
        }
    }

    @Synchronized
    private fun chunkFinished() {
        remaining = (remaining - 1).coerceAtLeast(0)
        if (remaining == 0) onSpeakingChanged(false)
    }

    fun speak(text: String) {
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

    fun stop() {
        tts.stop()
        synchronized(this) { remaining = 0 }
        onSpeakingChanged(false)
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }

    companion object {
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
                    chunks += part.substring(0, limit)
                    part = part.substring(limit)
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

/** Dictation with the phone's speech recognizer (Arabic and English, offline when installed). */
class SttController(
    private val context: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: () -> Unit,
    private val onListeningChanged: (Boolean) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null

    val isAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    /** Must be called on the main thread. [languageTag] is for example "ar-SA" or "en-US". */
    fun start(languageTag: String) {
        stop()
        val created = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = created
        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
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
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        created.startListening(intent)
    }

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
