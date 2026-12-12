package app.grapheneos.pdfviewer.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Dictation with a Whisper model: records from the microphone until [stop] (or a minute), then
 * transcribes on the phone. Nothing leaves the device. Callbacks run on the scope's dispatcher,
 * except [onListeningChanged], which may run on a background thread.
 */
class WhisperDictation(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onTranscribing: (Boolean) -> Unit,
    private val onResult: (String) -> Unit,
    private val onError: () -> Unit,
    private val onListeningChanged: (Boolean) -> Unit
) {
    private var job: Job? = null

    @Volatile
    private var recording = false

    val isActive: Boolean get() = job?.isActive == true

    /** Starts recording; the caller has checked the microphone permission. */
    fun start(model: File, languageTag: String) {
        if (isActive) return
        val language = languageTag.substringBefore('-').ifEmpty { "auto" }
        recording = true
        job = scope.launch {
            val pcm = withContext(Dispatchers.IO) { record() }
            onListeningChanged(false)
            if (pcm == null || pcm.size < SAMPLE_RATE / 4) {
                if (pcm == null) onError()
                return@launch
            }
            onTranscribing(true)
            val text = try {
                WhisperBridge.transcribe(context, model, pcm, language)
            } finally {
                onTranscribing(false)
            }
            if (text.isNullOrBlank()) onError() else onResult(text)
        }
    }

    /** Stops recording and transcribes what was said. */
    fun stop() {
        recording = false
    }

    /** Stops everything without a result. */
    fun cancel() {
        recording = false
        job?.cancel()
        WhisperBridge.cancel()
    }

    @SuppressLint("MissingPermission")
    private fun record(): FloatArray? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT
        )
        if (minBuffer <= 0) return null
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT,
                maxOf(minBuffer, SAMPLE_RATE * 4 / 2)
            )
        } catch (e: RuntimeException) {
            return null
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return null
        }
        val samples = FloatArray(MAX_SAMPLES)
        val chunk = FloatArray(SAMPLE_RATE / 10)
        var count = 0
        try {
            recorder.startRecording()
            onListeningChanged(true)
            while (recording && count < MAX_SAMPLES) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, MAX_SAMPLES - count), AudioRecord.READ_BLOCKING)
                if (read < 0) break
                System.arraycopy(chunk, 0, samples, count, read)
                count += read
            }
        } catch (e: RuntimeException) {
            return null
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        return samples.copyOf(count)
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val MAX_SAMPLES = SAMPLE_RATE * 60
    }
}
