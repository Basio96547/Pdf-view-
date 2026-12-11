package app.grapheneos.pdfviewer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.grapheneos.pdfviewer.PdfViewer.Companion.PDF_MIME
import app.grapheneos.pdfviewer.ai.AiPanel
import app.grapheneos.pdfviewer.ai.AiViewModel
import app.grapheneos.pdfviewer.library.LibraryScreen
import app.grapheneos.pdfviewer.library.LibraryViewModel
import app.grapheneos.pdfviewer.library.PdfScanner
import app.grapheneos.pdfviewer.ui.PdfViewerTheme

/** Launcher screen: lists every PDF on the phone with a search bar. */
class LibraryActivity : ComponentActivity() {

    private val viewModel: LibraryViewModel by viewModels()
    private val aiViewModel: AiViewModel by viewModels()
    private var showAi by mutableStateOf(false)
    private var hasAccess by mutableStateOf(false)

    private val requestStoragePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            updateAccess()
        }

    private val pickDocument =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openPdf(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hasAccess = PdfScanner.hasStorageAccess(this)

        setContent {
            PdfViewerTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    hasAccess = hasAccess,
                    onRequestAccess = ::requestAccess,
                    onOpenFile = { openPdf(it.uri) },
                    onPickFile = { pickDocument.launch(arrayOf(PDF_MIME)) },
                    onOpenAi = { showAi = true }
                )
                if (showAi) {
                    AiPanel(viewModel = aiViewModel, pageAccess = null, onDismiss = { showAi = false })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have just granted access from the system settings screen.
        updateAccess()
    }

    private fun updateAccess() {
        hasAccess = PdfScanner.hasStorageAccess(this)
        if (hasAccess) viewModel.refresh()
    }

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appSettings = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.fromParts("package", packageName, null)
            )
            try {
                startActivity(appSettings)
            } catch (_: ActivityNotFoundException) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestStoragePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun openPdf(uri: Uri) {
        val intent = Intent(this, PdfViewer::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(uri, PDF_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }
}
