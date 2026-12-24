package app.grapheneos.pdfviewer.search

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import app.grapheneos.pdfviewer.library.PdfFile
import app.grapheneos.pdfviewer.study.DocInfo
import app.grapheneos.pdfviewer.study.DocKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.lang.reflect.Method
import kotlin.coroutines.coroutineContext

/**
 * Reads the text of library PDFs in the background so they can be searched before they are opened.
 * Uses the text extraction of the system PDF renderer, which newer Android versions have; on older
 * ones a lecture is indexed when it is first read in the viewer.
 */
object LibraryIndexer {

    private val getTextContents: Method? by lazy {
        try {
            PdfRenderer.Page::class.java.getMethod("getTextContents")
        } catch (_: ReflectiveOperationException) {
            null
        }
    }

    val isSupported: Boolean get() = getTextContents != null

    /** How many of a document's [pageCount] pages are read: all of them, or search misses the rest. */
    internal fun pagesToRead(pageCount: Int): Int = pageCount

    /**
     * Whether an open lecture's text must be read for search: it is not in the index, or the index
     * holds only the first [indexedPages] of its [documentPages] pages.
     */
    internal fun needsReading(indexedPages: Int?, documentPages: Int): Boolean =
        indexedPages == null || indexedPages < documentPages

    /** Indexes the files that are not in the index yet, newest first. Returns how many were added. */
    suspend fun indexNew(context: Context, files: List<PdfFile>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Int =
        withContext(Dispatchers.IO) {
            val index = SearchIndex.get(context)
            val keyed = files.associateBy { DocKey.of(it.name, it.sizeBytes) }
            // No file at all is a phone whose media list is not ready, not a deleted library.
            if (keyed.isNotEmpty()) index.retain(keyed.mapValues { it.value.uri })
            if (!isSupported) return@withContext 0
            val known = index.indexedKeys()
            val todo = keyed.filterKeys { it !in known }.entries.sortedByDescending { it.value.modifiedSeconds }
            var added = 0
            for ((i, entry) in todo.withIndex()) {
                coroutineContext.ensureActive()
                onProgress(i, todo.size)
                val file = entry.value
                val texts = readTexts(context, file) ?: continue
                index.indexDocument(DocInfo(entry.key, file.name, file.sizeBytes), file.uri, texts)
                added++
            }
            onProgress(todo.size, todo.size)
            added
        }

    /** Text of each page, or null when the file cannot be read (locked, damaged, gone). */
    private suspend fun readTexts(context: Context, file: PdfFile): List<String>? {
        val method = getTextContents ?: return null
        return try {
            context.contentResolver.openFileDescriptor(file.uri, "r")?.use { descriptor: ParcelFileDescriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val count = pagesToRead(renderer.pageCount)
                    buildList {
                        for (i in 0 until count) {
                            coroutineContext.ensureActive()
                            renderer.openPage(i).use { page -> add(pageText(method, page)) }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    private fun pageText(method: Method, page: PdfRenderer.Page): String {
        val contents = method.invoke(page) as? List<*> ?: return ""
        return contents.joinToString("\n") { item ->
            item?.javaClass?.getMethod("getText")?.invoke(item) as? String ?: ""
        }
    }
}
