package app.grapheneos.pdfviewer.study

import android.content.Context
import androidx.annotation.StringRes
import app.grapheneos.pdfviewer.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Highlight colours, in the order they are offered. The viewer draws them (marks.js). */
enum class HighlightColor(val jsName: String, val argb: Long, @StringRes val label: Int) {
    Yellow("yellow", 0xFFFFD60A, R.string.color_yellow),
    Green("green", 0xFF34C759, R.string.color_green),
    Blue("blue", 0xFF0A84FF, R.string.color_blue),
    Pink("pink", 0xFFFF375F, R.string.color_pink);

    companion object {
        fun of(name: String): HighlightColor = entries.firstOrNull { it.jsName == name } ?: Yellow
    }
}

/** Highlighted text on a page, with an optional note. Rectangles are in PDF units. */
@Serializable
data class Highlight(
    val id: String,
    val page: Int,
    val text: String,
    val rects: List<List<Float>>,
    val color: String = HighlightColor.Yellow.jsName,
    val note: String = "",
    val created: Long = 0L
)

/** One pen stroke: points are flat x, y pairs in PDF units. */
@Serializable
data class InkStroke(
    val tool: String = "pen",
    val color: String = "black",
    val width: Float = 1.4f,
    val points: List<Float> = emptyList()
)

/** Everything the user added to one document. Ink is keyed by page number. */
@Serializable
data class DocNotes(
    val name: String = "",
    val highlights: List<Highlight> = emptyList(),
    val ink: Map<String, List<InkStroke>> = emptyMap(),
    val updated: Long = 0L
) {
    val inkPages: List<Int> get() = ink.filterValues { it.isNotEmpty() }.keys.mapNotNull { it.toIntOrNull() }.sorted()
    val isEmpty: Boolean get() = highlights.isEmpty() && inkPages.isEmpty()
}

/** Notes of every document, one small JSON file each, in app-private storage. */
class AnnotationStore(context: Context) {
    private val dir = File(context.filesDir, "notes").apply { mkdirs() }

    private fun fileOf(key: String) = File(dir, "$key.json")

    fun load(key: String): DocNotes =
        SafeFile.read(fileOf(key)) { json.decodeFromString<DocNotes>(it) } ?: DocNotes()

    fun save(key: String, notes: DocNotes) {
        if (notes.isEmpty) {
            SafeFile.delete(fileOf(key))
        } else {
            SafeFile.write(fileOf(key), json.encodeToString(notes))
        }
    }

    /** All documents that have notes, by key. Used by backup. */
    fun all(): Map<String, DocNotes> =
        dir.list().orEmpty()
            .filter { it.endsWith(".json") || it.endsWith(".json.bak") }
            .map { it.removeSuffix(".bak").removeSuffix(".json") }
            .distinct()
            .associateWith { load(it) }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    }
}

/**
 * Notes of the document open in the reader. Changes are saved at once; the viewer reads the
 * page's highlights and ink through [marksJson] and [inkJson].
 */
class NotesController(context: Context) {
    private val store = AnnotationStore(context.applicationContext)
    private val lock = Any()

    @Volatile
    private var key: String? = null

    private val _notes = MutableStateFlow(DocNotes())
    val notes: StateFlow<DocNotes> = _notes.asStateFlow()

    /** Key of the document whose notes are open, so the viewer can draw them when they arrive. */
    private val _opened = MutableStateFlow<String?>(null)
    val opened: StateFlow<String?> = _opened.asStateFlow()

    /** The handwriting the viewer last had of each page: what it was given, or what it sent back. */
    private val viewerInk = mutableMapOf<Int, List<InkStroke>>()

    fun open(info: DocInfo?) = synchronized(lock) {
        key = info?.key
        viewerInk.clear()
        _notes.value = info?.let { store.load(it.key).copy(name = it.name) } ?: DocNotes()
        _opened.value = info?.key
    }

    /** Reads the notes again, after another screen of the app may have changed them. */
    fun reload() = synchronized(lock) {
        val current = key ?: return@synchronized
        _notes.value = store.load(current).copy(name = _notes.value.name)
    }

    private fun update(change: (DocNotes) -> DocNotes): Unit = synchronized(lock) {
        val current = key ?: return
        // The change is applied to what is saved now, not to the copy read when the lecture opened.
        val updated = synchronized(SafeFile) {
            val saved = store.load(current).copy(name = _notes.value.name)
            change(saved).copy(updated = System.currentTimeMillis()).also { store.save(current, it) }
        }
        _notes.value = updated
    }

    fun addHighlight(page: Int, text: String, rects: List<List<Float>>, color: HighlightColor): Highlight {
        val highlight = Highlight(
            id = UUID.randomUUID().toString().take(12),
            page = page,
            text = text,
            rects = rects,
            color = color.jsName,
            created = System.currentTimeMillis()
        )
        update { it.copy(highlights = it.highlights + highlight) }
        return highlight
    }

    fun editHighlight(id: String, note: String? = null, color: HighlightColor? = null) = update { notes ->
        notes.copy(highlights = notes.highlights.map { h ->
            if (h.id != id) h else h.copy(note = note ?: h.note, color = color?.jsName ?: h.color)
        })
    }

    fun deleteHighlight(id: String) = update { notes ->
        notes.copy(highlights = notes.highlights.filterNot { it.id == id })
    }

    fun highlight(id: String): Highlight? = _notes.value.highlights.firstOrNull { it.id == id }

    /**
     * The viewer's handwriting of [page]. It may not have all that is saved (a page drawn before the
     * notes were read, or written on in another window since), so then only what it changed counts.
     */
    fun setInk(page: Int, strokes: List<InkStroke>): Unit = synchronized(lock) {
        if (key == null) return
        val had = viewerInk.put(page, strokes).orEmpty()
        update { notes ->
            val saved = notes.ink[page.toString()].orEmpty()
            val result = if (saved == had) strokes else saved.without(had.without(strokes)) + strokes.without(had)
            notes.copy(ink = notes.ink - page.toString() + if (result.isEmpty()) emptyMap() else mapOf(page.toString() to result))
        }
    }

    /** This list less one of each of [others]. */
    private fun List<InkStroke>.without(others: List<InkStroke>): List<InkStroke> =
        toMutableList().also { left -> others.forEach { left.remove(it) } }

    fun marksJson(page: Int): String =
        AnnotationStore.json.encodeToString(_notes.value.highlights.filter { it.page == page })

    fun inkJson(page: Int): String = synchronized(lock) {
        val strokes = _notes.value.ink[page.toString()].orEmpty()
        viewerInk[page] = strokes
        AnnotationStore.json.encodeToString(strokes)
    }

    fun setInkJson(page: Int, value: String) {
        val strokes = try {
            AnnotationStore.json.decodeFromString<List<InkStroke>>(value)
        } catch (_: Exception) {
            return
        }
        setInk(page, strokes)
    }

    /** The notes as Markdown, to share or keep. */
    fun markdown(title: String, pageLabel: (Int) -> String): String = buildString {
        val notes = _notes.value
        append("# ").append(title.ifBlank { notes.name }).append("\n\n")
        notes.highlights.sortedWith(compareBy({ it.page }, { it.rects.firstOrNull()?.getOrNull(1)?.let { y -> -y } })).forEach { h ->
            append("> ").append(h.text.replace("\n", " ")).append("\n")
            append("— ").append(pageLabel(h.page)).append("\n")
            if (h.note.isNotBlank()) append("\n").append(h.note.trim()).append("\n")
            append("\n")
        }
    }
}
