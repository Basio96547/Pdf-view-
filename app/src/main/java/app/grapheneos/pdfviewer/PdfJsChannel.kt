package app.grapheneos.pdfviewer

import android.webkit.JavascriptInterface
import app.grapheneos.pdfviewer.viewModel.PdfViewModel

class PdfJsChannel(private val viewModel: PdfViewModel) {

    companion object {
        internal const val MIN_ZOOM_RATIO = 0.2f
        internal const val MAX_ZOOM_RATIO = 10f
        private const val MAX_RENDER_PIXELS = 8_388_608
    }

    @JavascriptInterface
    fun setHasDocumentOutline(hasOutline: Boolean) {
        viewModel.setHasOutline(hasOutline)
    }

    @JavascriptInterface
    fun setDocumentOutline(outline: String) {
        viewModel.parseOutlineString(outline)
    }

    /** The page to show; a remembered page beyond the end of the document falls back to page 1. */
    @JavascriptInterface
    fun getPage(): Int {
        // Runs on a background thread: wait for the remembered page to be looked up.
        viewModel.awaitIdentified()
        val page = viewModel.page.value
        val pages = viewModel.numPages.value
        return if (pages > 0 && page > pages) 1 else page.coerceAtLeast(1)
    }

    /** The page now on screen after the reader scrolled the page column. */
    @JavascriptInterface
    fun onPageScrolled(page: Int) {
        viewModel.onPageScrolled(page)
    }

    /** Highlights of [page] as JSON (see Annotations.kt). */
    @JavascriptInterface
    fun getMarks(page: Int): String = viewModel.notes.marksJson(page)

    /** Handwriting of [page] as JSON. */
    @JavascriptInterface
    fun getInk(page: Int): String = viewModel.notes.inkJson(page)

    /** Saves the handwriting of [page] after the user wrote or erased. */
    @JavascriptInterface
    fun setInk(page: Int, strokes: String) {
        viewModel.notes.setInkJson(page, strokes)
    }

    /** A piece of the exported copy (see exportWithNotes in the viewer). */
    @JavascriptInterface
    fun exportChunk(base64: String) = viewModel.addExportChunk(base64)

    @JavascriptInterface
    fun exportDone(ok: Boolean) = viewModel.finishExport(ok)

    @JavascriptInterface
    fun getZoomRatio(): Float = viewModel.zoomRatio.value

    @JavascriptInterface
    fun setZoomRatio(ratio: Float) {
        viewModel.setZoomRatio(ratio.coerceIn(MIN_ZOOM_RATIO, MAX_ZOOM_RATIO))
    }

    @JavascriptInterface
    fun getMaxRenderPixels(): Int = MAX_RENDER_PIXELS

    @JavascriptInterface
    fun getZoomFocusX(): Float = viewModel.zoomFocusX

    @JavascriptInterface
    fun getZoomFocusY(): Float = viewModel.zoomFocusY

    @JavascriptInterface
    fun getMinZoomRatio(): Float = MIN_ZOOM_RATIO

    @JavascriptInterface
    fun getMaxZoomRatio(): Float = MAX_ZOOM_RATIO

    @JavascriptInterface
    fun getInsetLeft(): Float = viewModel.insetLeft

    @JavascriptInterface
    fun getInsetTop(): Float = viewModel.insetTop

    @JavascriptInterface
    fun getInsetRight(): Float = viewModel.insetRight

    @JavascriptInterface
    fun getInsetBottom(): Float = viewModel.insetBottom

    @JavascriptInterface
    fun getDocumentOrientationDegrees(): Int = viewModel.documentOrientationDegrees.value

    @JavascriptInterface
    fun setNumPages(numPages: Int) {
        viewModel.setNumPages(numPages)
    }

    @JavascriptInterface
    fun setDocumentProperties(properties: String) {
        if (!viewModel.documentPropertiesLoaded.compareAndSet(false, true)) {
            throw SecurityException("setDocumentProperties already called")
        }
        val numPages = viewModel.numPages.value
        val uri = viewModel.uri.value ?: return
        viewModel.retrieveDocumentProperties(properties, numPages, uri)
    }

    @JavascriptInterface
    fun showPasswordPrompt() {
        viewModel.requestPasswordPrompt()
    }

    @JavascriptInterface
    fun invalidPassword() {
        viewModel.invalidPassword()
    }

    @JavascriptInterface
    fun onLoaded() {
        viewModel.validated()
    }

    @JavascriptInterface
    fun onLoadError() {
        viewModel.handleLoadError()
    }

    @JavascriptInterface
    fun onPageText(requestId: Int, text: String) {
        viewModel.pageContent.deliverText(requestId, text)
    }

    @JavascriptInterface
    fun onPageImage(requestId: Int, base64Jpeg: String) {
        viewModel.pageContent.deliverImage(requestId, base64Jpeg)
    }

    @JavascriptInterface
    fun getReadingMode(): String = viewModel.readingMode.value.jsName

    /** Strength of the paper's fibres, for `viewer/js/paper.js`. */
    @JavascriptInterface
    fun getPaperTexture(): Float = viewModel.paperTexture.value.strength

    @JavascriptInterface
    fun getTrimMargins(): Boolean = viewModel.trimMargins.value

    @JavascriptInterface
    fun getPassword(): String = viewModel.encryptedDocumentPassword
}
