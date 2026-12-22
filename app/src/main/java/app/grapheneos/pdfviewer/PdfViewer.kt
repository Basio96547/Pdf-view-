package app.grapheneos.pdfviewer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import app.grapheneos.pdfviewer.ui.PdfViewerTheme
import app.grapheneos.pdfviewer.ui.AutoRefreshRate
import app.grapheneos.pdfviewer.viewModel.PdfViewModel

class PdfViewer : ComponentActivity() {

    companion object {
        private const val TAG = "PdfViewer"
        const val PDF_MIME = "application/pdf"

        /** Types other apps send PDFs with; anything else is refused as not a PDF. */
        val PDF_LIKE_TYPES = setOf(PDF_MIME, "application/x-pdf", "application/acrobat", "application/octet-stream")
        /** Page to open at (1-based), for search results and notes. */
        const val EXTRA_PAGE = "app.grapheneos.pdfviewer.PAGE"
    }

    val viewModel: PdfViewModel by viewModels()
    private val refreshRate = AutoRefreshRate(this)

    @VisibleForTesting
    internal var webView: WebView? = null

    @VisibleForTesting
    fun onJumpToPageInDocument(selectedPage: Int) {
        jumpToPage(viewModel, webView, selectedPage)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        var initialMimeError = false
        if (savedInstanceState == null &&
            (intent.action == Intent.ACTION_VIEW || intent.action == Intent.ACTION_SEND)
        ) {
            val type = intent.type
            val uri = if (intent.action == Intent.ACTION_SEND) {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            } else {
                intent.data
            }
            // Many apps send PDFs as application/octet-stream (or x-pdf); those are opened, and a file
            // that is not really a PDF fails in the viewer with its usual error.
            if (type != null && type !in PDF_LIKE_TYPES) {
                initialMimeError = true
            } else {
                if (type == null) {
                    Log.w(TAG, "MIME type is null, but we'll try to load it anyway")
                }
                viewModel.setUri(uri)
                viewModel.resetDocumentState()
                viewModel.identifyDocument(intent.getIntExtra(EXTRA_PAGE, 0).takeIf { it > 0 })
            }
        } else if (savedInstanceState != null && viewModel.docInfo == null && viewModel.uri.value != null) {
            // Back after the process was stopped: find the notes again, keep the restored page.
            viewModel.identifyDocument(viewModel.page.value)
        }

        setContent {
            PdfViewerTheme {
                PdfViewerScreen(
                    viewModel = viewModel,
                    initialMimeError = initialMimeError,
                    onRequestRecreate = { recreate() },
                    onWebViewCreated = { webView = it },
                    onWebViewDestroyed = { webView = null }
                )
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        refreshRate.onTouch(event)
        return super.dispatchTouchEvent(event)
    }

    override fun onDestroy() {
        refreshRate.stop()
        super.onDestroy()
        viewModel.maybeCloseInputStream()
    }
}
