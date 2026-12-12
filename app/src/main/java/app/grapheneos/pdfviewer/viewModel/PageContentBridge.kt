package app.grapheneos.pdfviewer.viewModel

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lets Kotlin ask the PDF viewer page (running in the WebView) for the current page's text or a
 * picture of it. The WebView answers through [PdfJsChannel], which completes the matching request.
 */
class PageContentBridge {
    private val nextId = AtomicInteger(1)
    private val texts = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val images = ConcurrentHashMap<Int, CompletableDeferred<String>>()

    /** [runScript] must execute the given JavaScript in the viewer WebView. */
    suspend fun requestText(runScript: (String) -> Unit): String {
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<String>()
        texts[id] = deferred
        runScript("requestPageText($id)")
        return try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MILLIS) { deferred.await() }.orEmpty()
        } finally {
            texts.remove(id)
        }
    }

    /** Text of the whole document (up to [maxChars]); reading many pages can take a while. */
    suspend fun requestDocumentText(maxChars: Int, runScript: (String) -> Unit): String {
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<String>()
        texts[id] = deferred
        runScript("requestDocumentText($id, $maxChars)")
        return try {
            withTimeoutOrNull(DOCUMENT_TIMEOUT_MILLIS) { deferred.await() }.orEmpty()
        } finally {
            texts.remove(id)
        }
    }

    /** Text of each page from [from] to the end (index 0 is page [from]); empty when unavailable. */
    suspend fun requestPagesText(from: Int, runScript: (String) -> Unit): List<String> {
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<String>()
        texts[id] = deferred
        runScript("requestPagesText($id, $from)")
        val raw = try {
            withTimeoutOrNull(DOCUMENT_TIMEOUT_MILLIS) { deferred.await() }.orEmpty()
        } finally {
            texts.remove(id)
        }
        return try {
            val array = JSONArray(raw)
            List(array.length()) { array.optString(it) }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    /** Returns JPEG bytes of the rendered page, or null when it is not available. */
    suspend fun requestImage(maxSide: Int, runScript: (String) -> Unit): ByteArray? =
        image("requestPageImage", nextId.getAndIncrement(), maxSide, runScript)

    /**
     * Like [requestImage], for OCR: the viewer remembers which page the picture shows, and the
     * returned id is passed back to `applyOcrResult` to lay the recognized text over that page.
     */
    suspend fun requestOcrImage(maxSide: Int, runScript: (String) -> Unit): Pair<Int, ByteArray>? {
        val id = nextId.getAndIncrement()
        return image("requestOcrImage", id, maxSide, runScript)?.let { id to it }
    }

    private suspend fun image(
        function: String,
        id: Int,
        maxSide: Int,
        runScript: (String) -> Unit
    ): ByteArray? {
        val deferred = CompletableDeferred<String>()
        images[id] = deferred
        runScript("$function($id, $maxSide)")
        val encoded = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MILLIS) { deferred.await() }
        } finally {
            images.remove(id)
        }
        if (encoded.isNullOrEmpty()) return null
        return try {
            Base64.decode(encoded, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun deliverText(id: Int, text: String) {
        texts[id]?.complete(text)
    }

    fun deliverImage(id: Int, base64: String) {
        images[id]?.complete(base64)
    }

    private companion object {
        const val REQUEST_TIMEOUT_MILLIS = 15_000L
        const val DOCUMENT_TIMEOUT_MILLIS = 120_000L
    }
}
