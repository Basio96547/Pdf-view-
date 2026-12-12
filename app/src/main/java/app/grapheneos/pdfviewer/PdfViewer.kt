package app.grapheneos.pdfviewer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import app.grapheneos.pdfviewer.ui.PdfViewerTheme
import app.grapheneos.pdfviewer.viewModel.PdfViewModel

class PdfViewer : ComponentActivity() {

    companion object {
        private const val TAG = "PdfViewer"
        const val PDF_MIME = "application/pdf"
        /** Page to open at (1-based), for search results and notes. */
        const val EXTRA_PAGE = "app.grapheneos.pdfviewer.PAGE"
    }

    val viewModel: PdfViewModel by viewModels()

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
            // Many apps send PDFs as application/octet-stream (or x-pdf); trust the file itself.
            if (type != null && type != PDF_MIME && !looksLikePdf(uri)) {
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

    /** Whether the file at [uri] starts like a PDF ("%PDF" within its first bytes). */
    private fun looksLikePdf(uri: Uri?): Boolean {
        uri ?: return false
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                val head = ByteArray(1024)
                val read = input.read(head)
                read > 4 && String(head, 0, read, Charsets.ISO_8859_1).contains("%PDF")
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.maybeCloseInputStream()
    }
}
