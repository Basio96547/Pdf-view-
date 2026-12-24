package app.grapheneos.pdfviewer.viewModel

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.grapheneos.pdfviewer.copyDocument
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.PaperTexture
import app.grapheneos.pdfviewer.ReadingMode
import app.grapheneos.pdfviewer.ReadingPrefs
import app.grapheneos.pdfviewer.library.RecentFiles
import app.grapheneos.pdfviewer.outline.OutlineNode
import app.grapheneos.pdfviewer.properties.DEFAULT_VALUE
import app.grapheneos.pdfviewer.properties.DocumentPropertiesRetriever
import app.grapheneos.pdfviewer.properties.DocumentProperty
import app.grapheneos.pdfviewer.search.SearchIndex
import app.grapheneos.pdfviewer.study.DocIdentity
import app.grapheneos.pdfviewer.study.DocInfo
import app.grapheneos.pdfviewer.study.DocKey
import app.grapheneos.pdfviewer.study.NotesController
import app.grapheneos.pdfviewer.study.ReadingProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

class PdfViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val STATE_URI: String = "uri"
        private const val STATE_PAGE: String = "page"
        private const val STATE_DOCUMENT_ORIENTATION_DEGREES: String = "documentOrientationDegrees"
        private const val STATE_DOCUMENT_PROPERTIES = "documentProperties"
        private const val STATE_DOCUMENT_NAME = "documentName"
    }

    val uri: StateFlow<Uri?> = savedStateHandle.getStateFlow(STATE_URI, null)
    fun setUri(value: Uri?) { savedStateHandle[STATE_URI] = value }

    val page: StateFlow<Int> = savedStateHandle.getStateFlow(STATE_PAGE, 0)
    fun setPage(value: Int) { savedStateHandle[STATE_PAGE] = value }

    /** The viewer scrolled to [value] (called from the WebView's JavaScript thread). */
    fun onPageScrolled(value: Int) {
        viewModelScope.launch(Dispatchers.Main) {
            if (value in 1..numPages.value && value != page.value) {
                setPage(value)
                showPageIndicator()
            }
        }
    }

    val documentOrientationDegrees: StateFlow<Int> =
        savedStateHandle.getStateFlow(STATE_DOCUMENT_ORIENTATION_DEGREES, 0)
    fun setDocumentOrientationDegrees(value: Int) {
        savedStateHandle[STATE_DOCUMENT_ORIENTATION_DEGREES] = value
    }

    val documentProperties: StateFlow<Map<DocumentProperty, String>?> =
        savedStateHandle.getStateFlow(STATE_DOCUMENT_PROPERTIES, null)

    val documentName: StateFlow<String> =
        savedStateHandle.getStateFlow(STATE_DOCUMENT_NAME, "")

    private val _numPages = MutableStateFlow(0)
    val numPages: StateFlow<Int> = _numPages.asStateFlow()
    fun setNumPages(value: Int) {
        _numPages.value = value
        // A remembered page past the end (stale link or another file with the same key): the viewer
        // shows page 1, so the state must say so too or paging and progress stop working.
        if (value > 0) {
            viewModelScope.launch {
                if (page.value > value || page.value < 1) setPage(1)
            }
        }
    }

    private val _documentLoaded = MutableStateFlow(false)
    val documentLoaded: StateFlow<Boolean> = _documentLoaded.asStateFlow()
    fun setDocumentLoaded(value: Boolean) { _documentLoaded.value = value }

    private val _webViewCrashed = MutableStateFlow(false)
    val webViewCrashed: StateFlow<Boolean> = _webViewCrashed.asStateFlow()
    fun setWebViewCrashed(value: Boolean) { _webViewCrashed.value = value }

    private val _toolbarVisible = MutableStateFlow(true)
    val toolbarVisible: StateFlow<Boolean> = _toolbarVisible.asStateFlow()
    fun setToolbarVisible(value: Boolean) { _toolbarVisible.value = value }

    private val _pageIndicator = MutableStateFlow(0)
    val pageIndicator: StateFlow<Int> = _pageIndicator.asStateFlow()

    fun showPageIndicator() {
        _pageIndicator.value++
    }

    private val _showPasswordDialog = MutableStateFlow(false)
    val showPasswordDialog: StateFlow<Boolean> = _showPasswordDialog.asStateFlow()

    private val _invalidPasswordEvent = Channel<Unit>(Channel.BUFFERED)
    val invalidPasswordEvent: Flow<Unit> = _invalidPasswordEvent.receiveAsFlow()

    // True from the first password request until the document opens: a cancelled prompt can then
    // be brought back by tapping the page.
    @Volatile var passwordAsked = false
        private set

    /** Shows the password prompt again after it was cancelled; returns whether it did. */
    fun reopenPasswordPrompt(): Boolean {
        if (!passwordAsked || _showPasswordDialog.value) return false
        _showPasswordDialog.value = true
        return true
    }

    fun requestPasswordPrompt() {
        passwordAsked = true
        _showPasswordDialog.value = true
    }

    fun dismissPasswordPrompt() {
        _showPasswordDialog.value = false
    }

    fun invalidPassword() {
        _invalidPasswordEvent.trySend(Unit)
    }

    fun validated() {
        passwordAsked = false
        dismissPasswordPrompt()
    }

    private val outlineScope = CoroutineScope(Dispatchers.IO)

    sealed class OutlineStatus {
        data object NotLoaded : OutlineStatus()
        data object NoOutline : OutlineStatus()
        data object Available : OutlineStatus()
        data object Requested : OutlineStatus()
        data object Loading : OutlineStatus()
        class Loaded(val outline: List<OutlineNode>) : OutlineStatus() {
            val lookup: Map<Int, OutlineNode> by lazy {
                buildMap {
                    fun collect(nodes: List<OutlineNode>) {
                        for (node in nodes) {
                            put(node.id, node)
                            collect(node.children)
                        }
                    }
                    collect(outline)
                }
            }
        }
    }

    // Outline status as StateFlow. The composable observes it to trigger evaluateJavascript calls.
    // Lazily loaded, and will be cached until a different PDF is loaded.
    private val _outline = MutableStateFlow<OutlineStatus>(OutlineStatus.NotLoaded)
    val outline: StateFlow<OutlineStatus> = _outline.asStateFlow()

    fun hasOutline(): Boolean {
        val status = _outline.value
        return status != OutlineStatus.NoOutline && status != OutlineStatus.NotLoaded
    }

    fun shouldAbortOutline(): Boolean {
        val status = _outline.value
        return status is OutlineStatus.Requested || status is OutlineStatus.Loading
    }

    fun requestOutlineIfNotAvailable() {
        if (_outline.value == OutlineStatus.Available) {
            _outline.value = OutlineStatus.Requested
        }
    }

    fun setLoadingOutline() {
        _outline.value = OutlineStatus.Loading
    }

    fun setHasOutline(hasOutline: Boolean) {
        if (_outline.value == OutlineStatus.NotLoaded) {
            _outline.value = if (hasOutline) OutlineStatus.Available else OutlineStatus.NoOutline
        }
    }

    // Bumped for every new document, so work started for an old one cannot change the new one.
    @Volatile private var outlineGeneration = 0

    fun clearOutline() {
        outlineGeneration++
        _outline.value = OutlineStatus.NotLoaded
        outlineScope.coroutineContext.cancelChildren()
    }

    fun parseOutlineString(outlineString: String?) {
        if (outlineString != null) {
            val generation = outlineGeneration
            outlineScope.launch {
                val parsed = OutlineNode.parse(outlineString)
                if (generation == outlineGeneration) _outline.value = OutlineStatus.Loaded(parsed)
            }
        } else {
            _outline.value = OutlineStatus.Loaded(emptyList())
        }
    }

    private val _readingMode = MutableStateFlow(ReadingPrefs.load(application))
    val readingMode: StateFlow<ReadingMode> = _readingMode.asStateFlow()
    fun setReadingMode(mode: ReadingMode) {
        _readingMode.value = mode
        ReadingPrefs.save(getApplication(), mode)
    }

    private val _paperTexture = MutableStateFlow(ReadingPrefs.loadPaperTexture(application))
    val paperTexture: StateFlow<PaperTexture> = _paperTexture.asStateFlow()
    fun setPaperTexture(texture: PaperTexture) {
        _paperTexture.value = texture
        ReadingPrefs.savePaperTexture(getApplication(), texture)
    }

    /** Whether wide white page margins are trimmed so the content fills the screen. */
    private val _trimMargins = MutableStateFlow(ReadingPrefs.loadTrimMargins(application))
    val trimMargins: StateFlow<Boolean> = _trimMargins.asStateFlow()
    fun setTrimMargins(enabled: Boolean) {
        _trimMargins.value = enabled
        ReadingPrefs.saveTrimMargins(getApplication(), enabled)
    }

    val pageContent = PageContentBridge()

    /** Highlights, notes and handwriting of the open document. */
    val notes = NotesController(application)

    /** Name, size and key of the open document, or null when the provider does not say. */
    @Volatile var docInfo: DocInfo? = null
        private set

    /**
     * Finds out which document is open, loads its notes and moves to [startPage], or else to the
     * page where the user stopped last time. Call before the document is loaded.
     */
    fun identifyDocument(startPage: Int? = null) {
        val current = uri.value
        val generation = ++identifyGeneration
        _identifying.value = true
        // The provider can be slow (cloud storage), so it is asked off the main thread. The page
        // the viewer asks for waits for this (see [awaitIdentified]).
        identifyJob = viewModelScope.launch {
            val (info, resume) = withContext(Dispatchers.IO) {
                val found = current?.let { DocKey.info(getApplication(), it) }
                // A renamed lecture gets its notes and position back.
                if (found != null && current != null) {
                    DocIdentity.fingerprint(getApplication(), current)?.let {
                        DocIdentity.adopt(getApplication(), found.key, it)
                    }
                }
                // Listed under "recently opened" on the library screen.
                if (found != null && current != null) RecentFiles.record(getApplication(), found, current)
                found to (startPage ?: found?.let { ReadingProgress.get(getApplication(), it.key)?.page })
            }
            // Another document was opened meanwhile: this answer is for the old one.
            if (generation != identifyGeneration) return@launch
            docInfo = info
            notes.open(info)
            _identifying.value = false
            pagesTextCache = null
            if (resume != null && resume > 1) setPage(resume)
        }
    }

    /**
     * True until the document is identified. Its notes are not open before that, so the pen waits:
     * what it wrote could not be saved.
     */
    private val _identifying = MutableStateFlow(false)
    val identifying: StateFlow<Boolean> = _identifying.asStateFlow()

    @Volatile private var identifyGeneration = 0
    @Volatile private var identifyJob: Job? = null

    /** Waits (on a background thread) until the open document is identified, at most [millis]. */
    fun awaitIdentified(millis: Long = 3_000L) {
        val job = identifyJob ?: return
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(millis) { job.join() } }
    }

    /** Text of every page, read once per document (for questions about the whole lecture). */
    @Volatile private var pagesTextCache: List<String>? = null

    suspend fun allPagesText(runScript: (String) -> Unit): List<String> {
        pagesTextCache?.let { return it }
        val texts = pageContent.requestPagesText(1, runScript)
        if (texts.isNotEmpty()) {
            pagesTextCache = texts
            docInfo?.let { info ->
                withContext(Dispatchers.IO) { SearchIndex.get(getApplication()).indexDocument(info, uri.value, texts) }
            }
        }
        return texts
    }

    /** S Pen writing: whether it is on, and the tool and colour in use. */
    data class InkSettings(val enabled: Boolean = false, val tool: String = "pen", val color: String = "black")

    private val _ink = MutableStateFlow(InkSettings())
    val ink: StateFlow<InkSettings> = _ink.asStateFlow()
    fun setInk(value: InkSettings) { _ink.value = value }

    init {
        // Remember the page so the document opens where the user stopped.
        viewModelScope.launch {
            combine(page, numPages) { p, n -> p to n }.collect { (p, n) ->
                val info = docInfo
                if (info != null && n > 0 && p in 1..n) {
                    withContext(Dispatchers.IO) { ReadingProgress.save(getApplication(), info.key, p, n) }
                }
            }
        }
    }

    /** Where the copy with notes is being written, and what has arrived of it. */
    private var exportTarget: android.net.Uri? = null
    private val exportBytes = java.io.ByteArrayOutputStream()

    @Synchronized
    fun startExport(target: android.net.Uri) {
        exportTarget = target
        exportBytes.reset()
    }

    @Synchronized
    fun addExportChunk(base64: String) {
        exportBytes.write(android.util.Base64.decode(base64, android.util.Base64.DEFAULT))
    }

    @Synchronized
    fun finishExport(ok: Boolean) {
        val target = exportTarget ?: return
        exportTarget = null
        val bytes = exportBytes.toByteArray()
        exportBytes.reset()
        viewModelScope.launch {
            val saved = ok && withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(target, "wt")
                        ?.use { it.write(bytes) } != null
                }.getOrDefault(false)
            }
            postSnackbar(if (saved) R.string.export_notes_done else R.string.export_failed)
        }
    }

    private val _zoomRatio = MutableStateFlow(0f)
    val zoomRatio: StateFlow<Float> = _zoomRatio.asStateFlow()
    fun setZoomRatio(value: Float) { _zoomRatio.value = value }

    /** Applies a pinch; ignored until the viewer has reported the document's zoom. */
    fun scaleZoomRatio(factor: Float, min: Float, max: Float) {
        _zoomRatio.update { current -> if (current <= 0f) current else (current * factor).coerceIn(min, max) }
    }

    @Volatile var encryptedDocumentPassword: String = ""
    @Volatile var zoomFocusX = 0f
    @Volatile var zoomFocusY = 0f
    @Volatile var insetLeft = 0f
    @Volatile var insetTop = 0f
    @Volatile var insetRight = 0f
    @Volatile var insetBottom = 0f

    val streamLock = Any()
    @Volatile var inputStream: InputStream? = null

    fun maybeCloseInputStream() {
        synchronized(streamLock) {
            val stream = inputStream ?: return
            inputStream = null
            try {
                stream.close()
            } catch (_: IOException) {}
        }
    }

    data class SnackbarEvent(val message: String, val long: Boolean = false)

    private val _snackbarEvent = Channel<SnackbarEvent>(Channel.BUFFERED)
    val snackbarEvent: Flow<SnackbarEvent> = _snackbarEvent.receiveAsFlow()

    fun postSnackbar(@StringRes messageResId: Int) {
        _snackbarEvent.trySend(
            SnackbarEvent(getApplication<Application>().getString(messageResId), long = true)
        )
    }

    fun postSnackbar(text: String) {
        _snackbarEvent.trySend(SnackbarEvent(text))
    }

    /** Tells the user how many lines OCR laid over the page. */
    fun postOcrResult(lines: Int) {
        val resources = getApplication<Application>().resources
        val message = if (lines > 0) {
            resources.getQuantityString(R.plurals.ocr_done, lines, lines)
        } else {
            resources.getString(R.string.ocr_none)
        }
        _snackbarEvent.trySend(SnackbarEvent(message, long = true))
    }


    val documentPropertiesLoaded = AtomicBoolean(false)
    private var documentPropertiesJob: Job? = null

    fun retrieveDocumentProperties(properties: String, numPages: Int, uri: Uri) {
        documentPropertiesJob?.cancel()
        documentPropertiesJob = viewModelScope.launch(Dispatchers.IO) {
            val retriever = DocumentPropertiesRetriever(getApplication(), properties, numPages, uri)
            val result = retriever.retrieve()
            ensureActive()
            val name = resolveDocumentName(result)
            withContext(Dispatchers.Main) {
                savedStateHandle[STATE_DOCUMENT_PROPERTIES] = result
                savedStateHandle[STATE_DOCUMENT_NAME] = name
            }
        }
    }

    fun clearDocumentProperties() {
        documentPropertiesJob?.cancel()
        documentPropertiesJob = null
        savedStateHandle[STATE_DOCUMENT_PROPERTIES] = null
        savedStateHandle[STATE_DOCUMENT_NAME] = ""
    }

    private fun resolveDocumentName(properties: Map<DocumentProperty, String>): String {
        val fileName = properties[DocumentProperty.FileName].orEmpty()
        if (fileName.isNotEmpty() && fileName != DEFAULT_VALUE) return fileName
        val title = properties[DocumentProperty.Title].orEmpty()
        if (title.isNotEmpty() && title != DEFAULT_VALUE) return title
        return ""
    }

    fun saveDocumentAs(contentResolver: ContentResolver, source: Uri, destination: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                copyDocument(
                    { contentResolver.openInputStream(source) },
                    { mode -> contentResolver.openOutputStream(destination, mode) },
                    File.createTempFile("save", ".pdf", getApplication<Application>().cacheDir)
                )
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                when (e) {
                    is IOException, is IllegalArgumentException,
                    is IllegalStateException, is SecurityException -> {
                        postSnackbar(R.string.error_while_saving)
                    }
                    else -> throw e
                }
            }
        }
    }

    fun resetDocumentState() {
        // Forget the old document first, so its remembered page is not overwritten with page 1.
        identifyGeneration++
        identifyJob?.cancel()
        docInfo = null
        // Nothing may show, or write into, the previous document's notes while the new one is identified.
        notes.open(null)
        setPage(1)
        _numPages.value = 0
        _zoomRatio.value = 0f
        setDocumentOrientationDegrees(0)
        encryptedDocumentPassword = ""
        clearOutline()
        clearDocumentProperties()
        dismissPasswordPrompt()
    }

    // Bumped for every load, so a late error from the previous document is ignored.
    @Volatile private var loadGeneration = 0

    fun prepareForLoad() {
        loadGeneration++
        passwordAsked = false
        documentPropertiesLoaded.set(false)
        _documentLoaded.value = false
        _zoomRatio.value = 0f
    }

    fun handleLoadError() {
        val generation = loadGeneration
        maybeCloseInputStream()
        viewModelScope.launch {
            if (generation != loadGeneration) return@launch
            resetDocumentState()
            // Forget the broken file so turning the phone does not load it and fail again.
            setUri(null)
        }
        postSnackbar(R.string.error_while_opening)
    }

    override fun onCleared() {
        maybeCloseInputStream()
        outlineScope.cancel()
    }

    @VisibleForTesting
    fun setDocumentPropertiesForTest(value: Map<DocumentProperty, String>?) {
        savedStateHandle[STATE_DOCUMENT_PROPERTIES] = value
    }

    @VisibleForTesting
    fun setDocumentNameForTest(value: String) {
        savedStateHandle[STATE_DOCUMENT_NAME] = value
    }

    @VisibleForTesting
    fun setOutlineForTest(value: OutlineStatus) {
        _outline.value = value
    }
}
