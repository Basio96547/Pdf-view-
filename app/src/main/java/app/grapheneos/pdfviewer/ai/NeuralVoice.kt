package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import kotlin.coroutines.coroutineContext

/** An installed voice: a folder with a VITS / Piper model in the sherpa-onnx layout. */
data class InstalledVoice(val dir: File) {
    val name: String get() = dir.name
    val model: File? get() = dir.walkTopDown().filter { it.isFile && it.name.endsWith(".onnx") }.maxByOrNull { it.length() }
    val tokens: File? get() = dir.walkTopDown().firstOrNull { it.isFile && it.name == "tokens.txt" }
    val lexicon: File? get() = dir.walkTopDown().firstOrNull { it.isFile && it.name == "lexicon.txt" }
    val espeakData: File? get() = dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }
    val sizeBytes: Long get() = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    val isUsable: Boolean get() = model != null && tokens != null

    /** Whether the voice speaks Arabic, from its name (ar_JO-kareem, vits-mms-ara, …). */
    val isArabic: Boolean
        get() = Regex("(^|[^a-z])(ar|ara|arabic|saudi|sa|najdi|hijazi|khaleeji|gulf)([^a-z]|$)").containsMatchIn(name.lowercase())
}

sealed class VoiceInstallResult {
    data class Success(val voice: InstalledVoice) : VoiceInstallResult()
    data object NotAVoice : VoiceInstallResult()
    data object NoSpace : VoiceInstallResult()
    data object Failed : VoiceInstallResult()
}

/**
 * Voices installed from the phone's storage: a sherpa-onnx voice archive (`.tar.bz2`, `.tar.gz`,
 * `.tar` or `.zip`) holding a Piper or VITS model (`*.onnx`), `tokens.txt` and, for Piper voices,
 * `espeak-ng-data`. Only one voice is kept; nothing is downloaded.
 */
object VoiceStore {
    private val ARCHIVES = listOf(".tar.bz2", ".tbz2", ".tar.gz", ".tgz", ".tar", ".zip")
    private const val FREE_SPACE_MARGIN = 100L * 1024 * 1024

    fun isVoiceArchive(name: String): Boolean = ARCHIVES.any { name.endsWith(it, ignoreCase = true) }

    fun directory(context: Context): File = File(context.filesDir, "voices").also { it.mkdirs() }

    fun installed(context: Context): InstalledVoice? =
        directory(context).listFiles { f -> f.isDirectory && !f.name.endsWith(".part") }
            ?.map(::InstalledVoice)?.filter { it.isUsable }?.maxByOrNull { it.dir.lastModified() }

    fun delete(context: Context) {
        NeuralVoice.release()
        directory(context).deleteRecursively()
    }

    /** Name and size the provider gives for [uri]. */
    fun describe(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment.orEmpty()
        var size = -1L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val n = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = cursor.getString(n).orEmpty()
                    if (s >= 0 && !cursor.isNull(s)) size = cursor.getLong(s)
                }
            }
        } catch (_: Exception) {
        }
        return name to size
    }

    suspend fun install(context: Context, uri: Uri, onProgress: (Long, Long) -> Unit): VoiceInstallResult =
        withContext(Dispatchers.IO) {
            val (displayName, size) = describe(context, uri)
            val lower = displayName.lowercase()
            if (!isVoiceArchive(lower)) return@withContext VoiceInstallResult.NotAVoice
            val root = directory(context)
            // Unpacked voices are a few times larger than their compressed archive.
            if (size > 0 && root.usableSpace < size * 4 + FREE_SPACE_MARGIN) return@withContext VoiceInstallResult.NoSpace

            val base = ARCHIVES.fold(displayName.substringAfterLast('/')) { n, ext ->
                if (n.endsWith(ext, ignoreCase = true)) n.dropLast(ext.length) else n
            }.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "voice" }
            val partial = File(root, "$base.part")
            partial.deleteRecursively()
            partial.mkdirs()
            try {
                val stream = context.contentResolver.openInputStream(uri) ?: return@withContext VoiceInstallResult.Failed
                CountingInput(BufferedInputStream(stream, 1 shl 16)) { read -> onProgress(read, size) }.use { counted ->
                    if (lower.endsWith(".zip")) unzip(counted, partial) else untar(open(counted, lower), partial)
                }
                val voice = InstalledVoice(partial)
                if (!voice.isUsable) {
                    partial.deleteRecursively()
                    return@withContext VoiceInstallResult.NotAVoice
                }
                // Keep one voice: replace the old one.
                NeuralVoice.release()
                root.listFiles { f -> f != partial }?.forEach { it.deleteRecursively() }
                val target = File(root, base)
                if (!partial.renameTo(target)) {
                    partial.deleteRecursively()
                    return@withContext VoiceInstallResult.Failed
                }
                target.setLastModified(System.currentTimeMillis())
                VoiceInstallResult.Success(InstalledVoice(target))
            } catch (e: IOException) {
                partial.deleteRecursively()
                VoiceInstallResult.Failed
            } catch (e: SecurityException) {
                partial.deleteRecursively()
                VoiceInstallResult.Failed
            } finally {
                if (partial.exists()) partial.deleteRecursively()
            }
        }

    private fun open(input: InputStream, name: String): ArchiveInputStream<*> = when {
        name.endsWith(".bz2") || name.endsWith(".tbz2") -> TarArchiveInputStream(BZip2CompressorInputStream(input))
        name.endsWith(".gz") || name.endsWith(".tgz") -> TarArchiveInputStream(GzipCompressorInputStream(input))
        else -> TarArchiveInputStream(input)
    }

    private suspend fun untar(archive: ArchiveInputStream<*>, dest: File) {
        while (true) {
            coroutineContext.ensureActive()
            val entry = archive.nextEntry ?: break
            val out = safeChild(dest, entry.name) ?: continue
            if (entry.isDirectory) {
                out.mkdirs()
            } else {
                out.parentFile?.mkdirs()
                out.outputStream().use { archive.copyTo(it, 1 shl 16) }
            }
        }
    }

    private suspend fun unzip(input: InputStream, dest: File) {
        ZipInputStream(input).use { zip ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = zip.nextEntry ?: break
                val out = safeChild(dest, entry.name) ?: continue
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it, 1 shl 16) }
                }
            }
        }
    }

    /** The file for an archive entry, or null when its path would leave [dest]. */
    internal fun safeChild(dest: File, entryName: String): File? {
        val clean = entryName.replace('\\', '/').trimStart('/')
        if (clean.isEmpty() || clean.split('/').any { it == ".." }) return null
        val file = File(dest, clean)
        return if (file.canonicalPath.startsWith(dest.canonicalPath + File.separator)) file else null
    }

    private class CountingInput(private val input: InputStream, private val onRead: (Long) -> Unit) : InputStream() {
        private var count = 0L
        private var reported = 0L
        override fun read(): Int = input.read().also { if (it >= 0) add(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) add(it.toLong()) }
        private fun add(n: Long) {
            count += n
            if (count - reported >= (2L shl 20)) {
                reported = count
                onRead(count)
            }
        }
        override fun close() = input.close()
    }
}

/**
 * Holds a native object that one thread works with while others may replace it: an object that is
 * in use is freed when the work ends, not under it.
 */
internal class NativeSlot<T : Any>(private val free: (T) -> Unit) {
    private var current: T? = null
    private var inUse: T? = null

    /** Puts [value] in place and frees the object that was there, now or when [use] is done with it. */
    @Synchronized
    fun set(value: T?) {
        val old = current
        current = value
        if (old != null && old !== inUse) free(old)
    }

    /** Runs [block] with the object, which stays alive until it returns; nothing when there is none. */
    fun use(block: (T) -> Unit) {
        val value = synchronized(this) { current.also { inUse = it } } ?: return
        try {
            block(value)
        } finally {
            synchronized(this) {
                inUse = null
                if (value !== current) free(value)
            }
        }
    }
}

/**
 * Hands each piece of sound to [onSamples], which says whether to go on. The native code looks up
 * `invoke(float[]): Integer` by name and crashes the app when it is missing, as it is from a lambda:
 * so this has to stay a class (see proguard-rules.pro).
 */
internal class SamplesCallback(private val onSamples: (FloatArray) -> Boolean) : Function1<FloatArray, Int> {
    override fun invoke(samples: FloatArray): Int = if (onSamples(samples)) 1 else 0
}

/**
 * A neural voice to read with: the natural voice of the app ([installed] is null) with one of its
 * speakers, or the voice the user installed.
 */
data class NeuralReader(val installed: InstalledVoice?, val speaker: Int = 0) {
    companion object {
        val NATURAL = NeuralReader(null, VoiceChoice.Speaker.Woman.id)
    }
}

/**
 * Speaks with a neural voice (sherpa-onnx), fully on the phone. One thread turns the queued sentences
 * into sound and stays a little ahead of another one that plays it, so that there is no silence
 * between sentences. Callbacks come from a background thread.
 */
object NeuralVoice {
    interface Listener {
        fun onStart(id: String)
        fun onDone(id: String)
    }

    /** A sentence to say; [prepared] is its text as the voice needs it, worked out ahead of playback. */
    private class Item(val reader: NeuralReader, val id: String, val speed: Float, val generation: Int, val prepared: Deferred<String>)

    /** A piece of the sound of [item]; its end when [samples] is null. */
    private class Sound(val item: Item, val samples: FloatArray?, val sampleRate: Int)

    /** Tashkeel runs on the language model while earlier sentences play; cancelled on stop. */
    private var prepJob = SupervisorJob()
    private val prepScope get() = CoroutineScope(Dispatchers.Default + prepJob)

    /** Everyone told when a sentence starts and ends; each one knows its own ids. */
    val listeners = java.util.concurrent.CopyOnWriteArraySet<Listener>()
    private val queue = LinkedBlockingQueue<Item>()
    /** Sound that waits to be heard. When it is full, the next sentence waits too. */
    private val sounds = ArrayBlockingQueue<Sound>(4)
    @Volatile private var generation = 0
    private val tts = NativeSlot<OfflineTts> { it.release() }
    /** The voice in [tts] ([NATURAL_ID] or the folder of an installed one), null when there is none. */
    private var loaded: String? = null
    private var maker: Thread? = null
    private var player: Thread? = null
    @Volatile private var track: AudioTrack? = null
    private val lock = Any()
    private val threadLock = Any()

    /** The neural voice [choice] reads [text] with, or null when that is for the phone's voice. */
    fun readerFor(context: Context, choice: VoiceChoice, text: String): NeuralReader? = when (choice) {
        is VoiceChoice.Natural -> NeuralReader(null, choice.speaker.id)
        // An installed voice reads its own language only.
        VoiceChoice.Installed -> VoiceStore.installed(context)
            ?.takeIf { it.isArabic == AiPrompts.isArabic(text) }?.let { NeuralReader(it) }
        is VoiceChoice.Phone -> null
    }

    /** Loads the voice (a second or two the first time). False when it cannot be used. */
    fun load(context: Context, reader: NeuralReader): Boolean = synchronized(lock) {
        val id = reader.installed?.dir?.path ?: NATURAL_ID
        if (loaded == id) return true
        releaseLocked()
        return try {
            val model = if (reader.installed == null) naturalModel() else installedModel(reader.installed) ?: return false
            model.numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            tts.set(
                OfflineTts(
                    assetManager = if (reader.installed == null) context.assets else null,
                    config = OfflineTtsConfig(model = model, maxNumSentences = 1)
                )
            )
            loaded = id
            true
        } catch (e: Throwable) {
            Log.w(TAG, "The voice did not load", e)
            false
        }
    }

    private fun naturalModel() = OfflineTtsModelConfig(
        supertonic = OfflineTtsSupertonicModelConfig(
            durationPredictor = "$NATURAL_ID/duration_predictor.int8.onnx",
            textEncoder = "$NATURAL_ID/text_encoder.int8.onnx",
            vectorEstimator = "$NATURAL_ID/vector_estimator.int8.onnx",
            vocoder = "$NATURAL_ID/vocoder.int8.onnx",
            ttsJson = "$NATURAL_ID/tts.json",
            unicodeIndexer = "$NATURAL_ID/unicode_indexer.bin",
            voiceStyle = "$NATURAL_ID/voice.bin"
        )
    )

    private fun installedModel(voice: InstalledVoice): OfflineTtsModelConfig? = OfflineTtsModelConfig(
        vits = OfflineTtsVitsModelConfig(
            model = voice.model?.absolutePath ?: return null,
            lexicon = voice.lexicon?.absolutePath.orEmpty(),
            tokens = voice.tokens?.absolutePath ?: return null,
            dataDir = voice.espeakData?.absolutePath.orEmpty()
        )
    )

    fun enqueue(context: Context, reader: NeuralReader, text: String, id: String, speed: Float) {
        val app = context.applicationContext
        val prepared = when {
            reader.installed != null -> prepScope.async { Diacritizer.diacritize(app, text) }
            // The natural voice knows the vowels, but not how to say numbers and units in Arabic.
            AiPrompts.isArabic(text) -> CompletableDeferred(SpokenText.arabic(text))
            else -> CompletableDeferred(text)
        }
        queue.put(Item(reader, id, speed, generation, prepared))
        ensureThreads()
    }

    /** Stops speaking and forgets the queue. */
    fun stop() {
        generation++
        queue.clear()
        sounds.clear()
        prepJob.cancel()
        prepJob = SupervisorJob()
        track?.let {
            try {
                it.empty()
            } catch (_: IllegalStateException) {
                // The player let go of this track, so it is silent already.
            }
        }
    }

    fun release() = synchronized(lock) { releaseLocked() }

    private fun releaseLocked() {
        stop()
        tts.set(null)
        loaded = null
    }

    private fun ensureThreads(): Unit = synchronized(threadLock) {
        if (maker?.isAlive != true) maker = thread(isDaemon = true, name = "neural-voice") { makeSounds() }
        if (player?.isAlive != true) player = thread(isDaemon = true, name = "neural-voice-player") { playSounds() }
    }

    private fun makeSounds() {
        while (true) {
            val item = queue.take()
            if (item.generation != generation) continue
            val text = try {
                runBlocking { item.prepared.await() }
            } catch (_: CancellationException) {
                continue
            }
            var rate = 0
            tts.use { engine ->
                if (item.generation != generation) return@use
                rate = engine.sampleRate()
                try {
                    generate(engine, item, text, SamplesCallback { samples ->
                        // The voice may use its buffer again, so the player gets a copy.
                        if (item.generation == generation) sounds.put(Sound(item, samples.copyOf(), rate))
                        item.generation == generation
                    })
                } catch (e: Exception) {
                    Log.w(TAG, "A sentence could not be said", e)
                }
            }
            if (item.generation == generation) sounds.put(Sound(item, null, rate))
        }
    }

    private fun generate(engine: OfflineTts, item: Item, text: String, onSamples: SamplesCallback) {
        if (item.reader.installed != null) {
            engine.generateWithCallback(text, 0, item.speed, onSamples)
            return
        }
        val config = GenerationConfig(
            sid = item.reader.speaker,
            numSteps = NATURAL_STEPS,
            extra = mapOf("lang" to if (AiPrompts.isArabic(text)) "ar" else "en")
        )
        engine.generateWithConfigAndCallback(text, config, onSamples)
    }

    private fun playSounds() {
        var playing: Item? = null
        /** Frames given to the track since it was made or last emptied. */
        var written = 0L
        while (true) {
            val sound = sounds.take()
            val item = sound.item
            if (item.generation != generation) continue
            // A stop empties the track, and may have left a piece of the sentence it cut off.
            val afterStop = playing?.generation != item.generation
            if (item !== playing) {
                playing = item
                listeners.forEach { it.onStart(item.id) }
            }
            try {
                if (sound.samples != null) {
                    val before = track
                    val track = audioTrack(sound.sampleRate)
                    if (afterStop) track.empty()
                    if (afterStop || track !== before) written = 0L
                    // The natural voice blurs its words when it is made to hurry, so its sound is sped up instead.
                    track.playbackParams = PlaybackParams().setSpeed(if (item.reader.installed == null) item.speed else 1f)
                    track.play()
                    written += track.write(sound.samples, item)
                    continue
                }
                track?.let { track ->
                    val end = written
                    // The track starts to play only once it is full, which a very short sentence does not do.
                    val missing = track.bufferSizeInFrames - written
                    if (missing > 0) written += track.write(FloatArray(missing.toInt()), item)
                    track.awaitHead(end, item)
                }
            } catch (e: IllegalStateException) {
                Log.w(TAG, "The sound could not be played", e)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "The sound could not be played", e)
            }
            if (sound.samples == null && item.generation == generation) listeners.forEach { it.onDone(item.id) }
        }
    }

    /** Writes [samples] a little at a time, so that a stop is heard at once. Returns what was written. */
    private fun AudioTrack.write(samples: FloatArray, item: Item): Int {
        var at = 0
        while (at < samples.size && item.generation == generation) {
            val count = write(samples, at, minOf(sampleRate / 10, samples.size - at), AudioTrack.WRITE_BLOCKING)
            if (count <= 0) break
            at += count
        }
        return at
    }

    /** Waits until the frames up to [end] have been heard, so that the next sentence starts on time. */
    private fun AudioTrack.awaitHead(end: Long, item: Item) {
        var last = head()
        var still = 0
        while (last < end && item.generation == generation && still < MAX_STILL_MILLIS) {
            Thread.sleep(15)
            val now = head()
            still = if (now == last) still + 15 else 0
            last = now
        }
    }

    private fun AudioTrack.empty() {
        pause()
        flush()
    }

    private fun AudioTrack.head(): Long = playbackHeadPosition.toLong() and 0xFFFFFFFFL

    private fun audioTrack(sampleRate: Int): AudioTrack {
        track?.let { if (it.sampleRate == sampleRate) return it else it.release() }
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            // Room for playing at double speed.
            .setBufferSizeInBytes((minBuffer * 3).coerceAtLeast(sampleRate))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { track = it }
    }

    private const val TAG = "NeuralVoice"
    /** A track that does not move for this long will not go on (the phone took the sound away). */
    private const val MAX_STILL_MILLIS = 1500
    /** The folder of the natural voice in the app's assets (see fetchNaturalVoice in build.gradle.kts). */
    private const val NATURAL_ID = "natural-voice"
    /** Rounds of refining the sound: more is clearer and slower; 8 is what its makers use. */
    private const val NATURAL_STEPS = 8
}
