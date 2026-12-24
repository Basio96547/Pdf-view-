package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.provider.OpenableColumns
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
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
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.ZipInputStream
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

    /** Whether the user chose the phone's own voice over the installed one. */
    fun usePhoneVoice(context: Context): Boolean =
        context.getSharedPreferences("voice", Context.MODE_PRIVATE).getBoolean("use_phone_voice", false)

    fun setUsePhoneVoice(context: Context, enabled: Boolean) {
        context.getSharedPreferences("voice", Context.MODE_PRIVATE).edit().putBoolean("use_phone_voice", enabled).apply()
    }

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
 * Speaks with the installed neural voice (sherpa-onnx), fully on the phone. Sentences are queued
 * and played one after another; audio is streamed while it is generated, so speech starts quickly.
 * Callbacks come from a background thread.
 */
object NeuralVoice {
    interface Listener {
        fun onStart(id: String)
        fun onDone(id: String)
    }

    /** A sentence to say; [prepared] is its text with tashkeel, worked out ahead of playback. */
    private class Item(val text: String, val id: String, val speed: Float, val generation: Int, val prepared: Deferred<String>)

    /** Tashkeel runs on the language model while earlier sentences play; cancelled on stop. */
    private var prepJob = SupervisorJob()
    private val prepScope get() = CoroutineScope(Dispatchers.Default + prepJob)
    @Volatile private var appContext: Context? = null

    /** Everyone told when a sentence starts and ends; each one knows its own ids. */
    val listeners = java.util.concurrent.CopyOnWriteArraySet<Listener>()
    private val queue = LinkedBlockingQueue<Item>()
    @Volatile private var generation = 0
    private val tts = NativeSlot<OfflineTts> { it.release() }
    /** Folder of the voice in [tts], null when there is none. */
    @Volatile private var loadedFrom: File? = null
    private var worker: Thread? = null
    private var track: AudioTrack? = null
    private val lock = Any()

    /** The installed voice, when there is one that speaks the language of [text]. */
    fun voiceFor(context: Context, text: String): InstalledVoice? {
        if (VoiceStore.usePhoneVoice(context)) return null
        val voice = VoiceStore.installed(context) ?: return null
        return if (voice.isArabic == AiPrompts.isArabic(text)) voice else null
    }

    fun isLoaded(voice: InstalledVoice): Boolean = loadedFrom == voice.dir

    /** Loads the voice (a second or two the first time). False when it cannot be used. */
    fun load(context: Context, voice: InstalledVoice): Boolean = synchronized(lock) {
        appContext = context.applicationContext
        if (loadedFrom == voice.dir) return true
        releaseLocked()
        val model = voice.model ?: return false
        val tokens = voice.tokens ?: return false
        return try {
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = model.absolutePath,
                        lexicon = voice.lexicon?.absolutePath.orEmpty(),
                        tokens = tokens.absolutePath,
                        dataDir = voice.espeakData?.absolutePath.orEmpty()
                    ),
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                    debug = false,
                    provider = "cpu"
                ),
                maxNumSentences = 1
            )
            tts.set(OfflineTts(assetManager = null, config = config))
            loadedFrom = voice.dir
            true
        } catch (e: Throwable) {
            false
        }
    }

    fun enqueue(text: String, id: String, speed: Float) {
        val context = appContext
        val prepared = if (context == null) {
            CompletableDeferred(text)
        } else {
            prepScope.async { Diacritizer.diacritize(context, text) }
        }
        queue.put(Item(text, id, speed, generation, prepared))
        ensureWorker()
    }

    /** Stops speaking and forgets the queue. */
    fun stop() {
        generation++
        queue.clear()
        prepJob.cancel()
        prepJob = SupervisorJob()
        track?.let {
            try {
                it.pause()
                it.flush()
            } catch (_: IllegalStateException) {
            }
        }
    }

    fun release() = synchronized(lock) { releaseLocked() }

    private fun releaseLocked() {
        stop()
        tts.set(null)
        loadedFrom = null
    }

    private fun ensureWorker(): Unit = synchronized(lock) {
        if (worker?.isAlive == true) return
        worker = Thread({ run() }, "neural-voice").apply {
            isDaemon = true
            start()
        }
    }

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
            .setBufferSizeInBytes(minBuffer.coerceAtLeast(sampleRate))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { track = it }
    }

    private fun run() {
        while (true) {
            val item = queue.take()
            if (item.generation != generation) continue
            val spoken = try {
                runBlocking { item.prepared.await() }
            } catch (_: Throwable) {
                item.text
            }
            tts.use { engine -> if (item.generation == generation) say(engine, item, spoken) }
        }
    }

    private fun say(engine: OfflineTts, item: Item, spoken: String) {
        val player = audioTrack(engine.sampleRate())
        var written = 0L
        var started = false
        val startHead = player.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        try {
            player.play()
            engine.generateWithCallback(spoken, 0, item.speed) { samples ->
                if (item.generation != generation) return@generateWithCallback 0
                if (!started) {
                    started = true
                    listeners.forEach { it.onStart(item.id) }
                }
                player.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                written += samples.size
                1
            }
            // Wait until what was written has been heard, so the next sentence starts on time.
            while (item.generation == generation) {
                val played = (player.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - startHead
                if (played >= written) break
                Thread.sleep(15)
            }
        } catch (_: Throwable) {
        }
        if (item.generation == generation) {
            if (!started) listeners.forEach { it.onStart(item.id) }
            listeners.forEach { it.onDone(item.id) }
        }
    }
}
