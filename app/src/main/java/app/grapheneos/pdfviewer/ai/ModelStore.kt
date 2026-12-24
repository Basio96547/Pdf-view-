package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext

/** What an installed model file is for, by its extension. */
enum class ModelKind(val extension: String, private val magic: String) {
    /** LiteRT-LM package, for example Gemma 3n (text and images). */
    LiteRt(".litertlm", "LITERTLM"),
    /** GGUF language model run with llama.cpp, for example Qwen3. */
    Gguf(".gguf", "GGUF"),
    /** Whisper speech recognition model in ggml format, for example ggml-small.bin ("ggml" as a little-endian number). */
    Whisper(".bin", "lmgg");

    /** Whether a file that begins with [header] is what its extension says. */
    fun matches(header: ByteArray): Boolean = header.decodeToString().startsWith(magic)

    companion object {
        fun of(name: String): ModelKind? = entries.firstOrNull { name.endsWith(it.extension, ignoreCase = true) }
    }
}

/** A model file installed in the app's private storage. */
data class InstalledModel(val file: File) {
    val name: String get() = file.name
    val sizeBytes: Long get() = file.length()
    val kind: ModelKind get() = ModelKind.of(file.name) ?: ModelKind.LiteRt
}

sealed class InstallResult {
    data class Success(val model: InstalledModel) : InstallResult()
    data object NotAModel : InstallResult()
    data object NoSpace : InstallResult()
    data object Failed : InstallResult()
}

/**
 * Keeps on-device model files in app-private storage: language models (LiteRT-LM `.litertlm` or
 * GGUF `.gguf`) and a Whisper speech model (`.bin`). Models are copied from a file the user picked
 * from the phone's storage, so nothing is downloaded.
 */
object ModelStore {
    const val MODEL_EXTENSION = ".litertlm"
    private const val PREFS = "ai_prefs"
    private const val KEY_ACTIVE = "active_model"
    private const val FREE_SPACE_MARGIN = 100L * 1024 * 1024
    private const val HEADER_BYTES = 8

    fun directory(context: Context): File =
        File(context.filesDir, "models").also { it.mkdirs() }

    /** Installed language models. */
    fun list(context: Context): List<InstalledModel> =
        directory(context).listFiles { file ->
            val kind = ModelKind.of(file.name)
            file.isFile && (kind == ModelKind.LiteRt || kind == ModelKind.Gguf)
        }?.sortedBy { it.name.lowercase() }?.map { InstalledModel(it) } ?: emptyList()

    /** The installed Whisper model used for dictation, if any. */
    fun speechModel(context: Context): InstalledModel? =
        directory(context).listFiles { file -> file.isFile && ModelKind.of(file.name) == ModelKind.Whisper }
            ?.maxByOrNull { it.lastModified() }?.let { InstalledModel(it) }

    fun activeModel(context: Context): InstalledModel? {
        val models = list(context)
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE, null)
        return models.firstOrNull { it.name == saved } ?: models.firstOrNull()
    }

    fun setActive(context: Context, model: InstalledModel) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ACTIVE, model.name).apply()
    }

    fun delete(model: InstalledModel): Boolean = model.file.delete()

    /** Whether [name] looks like a model file the app can use. */
    internal fun isModelFileName(name: String): Boolean = ModelKind.of(name) != null

    /** Strips any path and unsafe characters from a user supplied file name. */
    internal fun safeFileName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        return base.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "model$MODEL_EXTENSION" }
    }

    /**
     * Copies the model at [uri] into private storage. [onProgress] gets (bytesCopied, totalBytes);
     * total is -1 when the size is unknown.
     */
    suspend fun install(
        context: Context,
        uri: Uri,
        onProgress: (Long, Long) -> Unit
    ): InstallResult = withContext(Dispatchers.IO) {
        var displayName: String? = null
        var size = -1L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) displayName = cursor.getString(nameIndex)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        val name = safeFileName(displayName ?: uri.lastPathSegment.orEmpty())
        if (!isModelFileName(name)) return@withContext InstallResult.NotAModel

        copyInto(directory(context), name, size, { context.contentResolver.openInputStream(uri) }, onProgress)
    }

    /** One copy at a time, so that every `.part` file found at the start is a leftover. */
    private val installing = Mutex()

    /**
     * Copies the stream [open] gives into [dir] as the model [name]. The models that are there stay
     * as they are until the whole file has arrived and is known to be a model.
     */
    internal suspend fun copyInto(
        dir: File,
        name: String,
        size: Long,
        open: () -> InputStream?,
        onProgress: (Long, Long) -> Unit
    ): InstallResult = installing.withLock {
        val kind = ModelKind.of(name) ?: return InstallResult.NotAModel
        // A copy the phone cut off with the app leaves gigabytes behind.
        dir.listFiles { file -> file.name.endsWith(".part") }?.forEach { it.delete() }
        if (size > 0 && dir.usableSpace < size + FREE_SPACE_MARGIN) return InstallResult.NoSpace

        val target = File(dir, name)
        val partial = File(dir, "$name.part")
        try {
            val stream = open() ?: return InstallResult.Failed
            var copied = 0L
            BufferedInputStream(stream).use { input ->
                input.mark(HEADER_BYTES)
                val header = ByteArray(HEADER_BYTES)
                var got = 0
                while (got < HEADER_BYTES) got += input.read(header, got, HEADER_BYTES - got).takeIf { it > 0 } ?: break
                if (!kind.matches(header)) return InstallResult.NotAModel
                input.reset()
                partial.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 20)
                    var lastReport = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (copied - lastReport >= (8L shl 20)) {
                            lastReport = copied
                            onProgress(copied, size)
                        }
                    }
                    onProgress(copied, size)
                }
            }
            // A cloud provider may end the stream early without an error.
            if (copied < size) return InstallResult.Failed
            if (!partial.renameTo(target)) return InstallResult.Failed
            // Only one speech model is kept.
            if (kind == ModelKind.Whisper) {
                dir.listFiles { file -> ModelKind.of(file.name) == kind && file != target }?.forEach { it.delete() }
            }
            InstallResult.Success(InstalledModel(target))
        } catch (e: IOException) {
            InstallResult.Failed
        } catch (e: SecurityException) {
            InstallResult.Failed
        } finally {
            // Gone when it became the model; otherwise (also when cancelled) a half-written file.
            partial.delete()
        }
    }
}
