package app.grapheneos.pdfviewer

import androidx.compose.material.icons.outlined.School
import app.grapheneos.pdfviewer.study.SubjectsScreen
import androidx.compose.material.icons.outlined.Bookmarks
import app.grapheneos.pdfviewer.study.DeckScreen
import app.grapheneos.pdfviewer.study.AnswersScreen
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Style
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import android.widget.Toast
import app.grapheneos.pdfviewer.library.LibraryMenuItem
import app.grapheneos.pdfviewer.library.ReminderDialog
import app.grapheneos.pdfviewer.study.ReviewReminder
import app.grapheneos.pdfviewer.study.StudyBackup
import app.grapheneos.pdfviewer.ui.FilePortal
import app.grapheneos.pdfviewer.ui.GlassTouch
import app.grapheneos.pdfviewer.ui.LiquidGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.grapheneos.pdfviewer.PdfViewer.Companion.PDF_MIME
import app.grapheneos.pdfviewer.ai.AiPanel
import app.grapheneos.pdfviewer.ai.AiViewModel
import app.grapheneos.pdfviewer.library.LibraryScreen
import app.grapheneos.pdfviewer.library.LibraryViewModel
import app.grapheneos.pdfviewer.library.PdfScanner
import app.grapheneos.pdfviewer.ui.PdfViewerTheme
import app.grapheneos.pdfviewer.ui.AutoRefreshRate

/** Launcher screen: lists every PDF on the phone with a search bar. */
class LibraryActivity : ComponentActivity() {

    companion object {
        /** Opens the flashcard review at once (from the reminder and the widget). */
        const val EXTRA_OPEN_REVIEW = "app.grapheneos.pdfviewer.OPEN_REVIEW"
    }

    private val viewModel: LibraryViewModel by viewModels()
    private val refreshRate = AutoRefreshRate(this)
    private val aiViewModel: AiViewModel by viewModels()
    private var showAi by mutableStateOf(false)
    private var aiStartsReviewing by mutableStateOf(false)
    private var showReminder by mutableStateOf(false)
    private var showDeck by mutableStateOf(false)
    private var showSubjects by mutableStateOf(false)
    private var showAnswers by mutableStateOf(false)
    private var hasAccess by mutableStateOf(false)

    private val requestStoragePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            updateAccess()
        }

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) toast(getString(R.string.reminder_permission_denied))
        }

    private val exportBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) writeTo(uri, R.string.backup_done) { StudyBackup.export(this) }
        }

    private val importBackup =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) restoreFrom(uri)
        }

    private val pickDocument =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) openPdf(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        LiquidGlass.load(this)
        hasAccess = PdfScanner.hasStorageAccess(this)
        if (savedInstanceState == null) handleReviewIntent(intent)

        setContent {
            PdfViewerTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    hasAccess = hasAccess,
                    onRequestAccess = ::requestAccess,
                    onOpenFile = { openPdf(it.uri, portal = true) },
                    onPickFile = { pickDocument.launch(arrayOf(PDF_MIME)) },
                    onOpenAi = {
                        aiStartsReviewing = false
                        showAi = true
                    },
                    onOpenAtPage = { uri, page -> openPdf(uri, page, portal = true) },
                    menuItems = listOf(
                        LibraryMenuItem(getString(R.string.menu_review), Icons.Outlined.Style) { openReview() },
                        LibraryMenuItem(getString(R.string.subjects_title), Icons.Outlined.School) { showSubjects = true },
                        LibraryMenuItem(getString(R.string.menu_cards), Icons.Outlined.Style) { showDeck = true },
                        LibraryMenuItem(getString(R.string.answers_title), Icons.Outlined.Bookmarks) { showAnswers = true },
                        LibraryMenuItem(getString(R.string.menu_reminder), Icons.Outlined.NotificationsActive) {
                            showReminder = true
                        },
                        LibraryMenuItem(getString(R.string.menu_backup), Icons.Outlined.Backup) {
                            exportBackup.launch("pdfviewer-backup-${today()}.json")
                        },
                        LibraryMenuItem(getString(R.string.menu_restore), Icons.Outlined.Restore) {
                            importBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        }
                    )
                )
                if (showAi) {
                    AiPanel(
                        viewModel = aiViewModel,
                        pageAccess = null,
                        onDismiss = { showAi = false },
                        startReviewing = aiStartsReviewing
                    )
                }
                if (showSubjects) {
                    SubjectsScreen(
                        files = viewModel.everyFile,
                        onOpen = { uri, page -> openPdf(uri, page) },
                        onDismiss = { showSubjects = false }
                    )
                }
                if (showDeck) DeckScreen(onDismiss = { showDeck = false }, onChanged = aiViewModel::refreshDeck)
                if (showAnswers) AnswersScreen(onDismiss = { showAnswers = false })
                if (showReminder) {
                    ReminderDialog(
                        initial = ReviewReminder.settings(this),
                        onSave = { settings ->
                            showReminder = false
                            ReviewReminder.save(this, settings)
                            if (settings.enabled && !ReviewReminder.canNotify(this) &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ) {
                                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onDismiss = { showReminder = false }
                    )
                }
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        refreshRate.onTouch(event)
        return super.dispatchTouchEvent(event)
    }

    override fun onPause() {
        super.onPause()
        FilePortal.leaving(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) FilePortal.forget()
    }

    override fun onDestroy() {
        refreshRate.stop()
        FilePortal.forget()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReviewIntent(intent)
    }

    private fun handleReviewIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_REVIEW, false) == true) {
            intent.removeExtra(EXTRA_OPEN_REVIEW)
            openReview()
        }
    }

    private fun openReview() {
        aiStartsReviewing = true
        showAi = true
    }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun writeTo(uri: Uri, doneMessage: Int, content: () -> String) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    writeDocument({ mode -> contentResolver.openOutputStream(uri, mode) }) { content().toByteArray() }
                } catch (_: Exception) {
                    false
                }
            }
            toast(getString(if (ok) doneMessage else R.string.export_failed))
        }
    }

    private fun restoreFrom(uri: Uri) {
        lifecycleScope.launch {
            val summary = withContext(Dispatchers.IO) {
                try {
                    val text = contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                    text?.let { StudyBackup.restore(this@LibraryActivity, it) }
                } catch (_: Exception) {
                    null
                }
            }
            if (summary == null) {
                toast(getString(R.string.restore_failed))
            } else {
                toast(getString(R.string.restore_done, summary.cards, summary.documents))
                aiViewModel.refreshDeck()
                viewModel.reloadProgress()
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

    /** [portal]: it was touched in the list, where the page grows out of it and goes back to on Back. */
    private fun openPdf(uri: Uri, page: Int = 0, portal: Boolean = false) {
        val intent = Intent(this, PdfViewer::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(uri, PDF_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (page > 0) putExtra(PdfViewer.EXTRA_PAGE, page)
        }
        // A file opened earlier from another app may no longer be readable (its access was only
        // for that time), or may have been deleted.
        val cover = if (portal) GlassTouch.recent() else null
        try {
            startActivity(intent, cover?.let { FilePortal.open(this, intent, it) })
        } catch (_: SecurityException) {
            toast(getString(R.string.library_file_unavailable))
        } catch (_: android.content.ActivityNotFoundException) {
            toast(getString(R.string.library_file_unavailable))
        }
    }
}
