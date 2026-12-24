package app.grapheneos.pdfviewer

import app.grapheneos.pdfviewer.study.OcclusionScreen
import app.grapheneos.pdfviewer.search.DocumentSearchScreen
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.icu.text.DecimalFormatSymbols
import android.icu.text.NumberFormat
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.core.os.ConfigurationCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.grapheneos.pdfviewer.PdfJsChannel.Companion.MAX_ZOOM_RATIO
import app.grapheneos.pdfviewer.PdfJsChannel.Companion.MIN_ZOOM_RATIO
import app.grapheneos.pdfviewer.PdfViewer.Companion.PDF_MIME
import app.grapheneos.pdfviewer.ai.AiPanel
import app.grapheneos.pdfviewer.ai.AiPrompts
import app.grapheneos.pdfviewer.ai.AiViewModel
import app.grapheneos.pdfviewer.ai.VoiceMenu
import app.grapheneos.pdfviewer.ai.AiWebView
import app.grapheneos.pdfviewer.ai.CardDraft
import app.grapheneos.pdfviewer.ai.DeckStore
import app.grapheneos.pdfviewer.ai.PageAccess
import app.grapheneos.pdfviewer.ai.SelectionAction
import app.grapheneos.pdfviewer.ai.SelectionMenuState
import app.grapheneos.pdfviewer.ai.decodeJsString
import app.grapheneos.pdfviewer.ocr.OcrEngine
import app.grapheneos.pdfviewer.outline.OutlineScreen
import app.grapheneos.pdfviewer.properties.DocumentProperty
import app.grapheneos.pdfviewer.search.LibraryIndexer
import app.grapheneos.pdfviewer.search.SearchIndex
import app.grapheneos.pdfviewer.study.Highlight
import app.grapheneos.pdfviewer.study.HighlightColor
import app.grapheneos.pdfviewer.study.HighlightDialog
import app.grapheneos.pdfviewer.study.InkBar
import app.grapheneos.pdfviewer.study.ListenBar
import app.grapheneos.pdfviewer.study.ListenPlayer
import app.grapheneos.pdfviewer.study.NotesScreen
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassAlertDialog
import app.grapheneos.pdfviewer.ui.GlassBackdrop
import app.grapheneos.pdfviewer.ui.GlassFieldShape
import app.grapheneos.pdfviewer.ui.GlassSegmented
import app.grapheneos.pdfviewer.ui.GlassSnackbarHost
import app.grapheneos.pdfviewer.ui.LiquidGlass
import app.grapheneos.pdfviewer.ui.SwitchRow
import app.grapheneos.pdfviewer.ui.backdropSource
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassFieldColors
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.rememberBackdrop
import app.grapheneos.pdfviewer.ui.rememberTouchExploration
import app.grapheneos.pdfviewer.viewModel.PdfViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONArray

private const val TAG = "PdfViewerScreen"
private const val MIN_WEBVIEW_RELEASE = 133
private val ZOOM_PRESETS = intArrayOf(25, 50, 75, 100, 125, 150, 200, 300, 500, 750, 1000)

private fun nextZoomPreset(ratio: Float): Float? {
    val currentPercent = (ratio * 100).roundToInt()
    return ZOOM_PRESETS.firstOrNull { it > currentPercent }?.let { it / 100f }
}

private fun previousZoomPreset(ratio: Float): Float? {
    val currentPercent = (ratio * 100).roundToInt()
    return ZOOM_PRESETS.lastOrNull { it < currentPercent }?.let { it / 100f }
}

private const val CONTENT_SECURITY_POLICY =
    "default-src 'none'; " +
            "form-action 'none'; " +
            "connect-src 'self'; " +
            "img-src blob: data: 'self'; " +
            "script-src 'self'; " +
            "style-src 'self'; " +
            "worker-src 'self'; " +
            "frame-ancestors 'none'; " +
            "base-uri 'none'"

// Workers need a separate set of CSP.
// MDN reference: https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Content-Security-Policy#csp_in_workers
private const val WORKER_CONTENT_SECURITY_POLICY =
    "default-src 'none'; " +
            "script-src 'self' 'wasm-unsafe-eval'; " +
            "connect-src 'self'"

private const val PERMISSIONS_POLICY =
    "accelerometer=(), " +
            "ambient-light-sensor=(), " +
            "autoplay=(), " +
            "battery=(), " +
            "camera=(), " +
            "clipboard-read=(), " +
            "clipboard-write=(), " +
            "display-capture=(), " +
            "document-domain=(), " +
            "encrypted-media=(), " +
            "fullscreen=(), " +
            "gamepad=(), " +
            "geolocation=(), " +
            "gyroscope=(), " +
            "hid=(), " +
            "idle-detection=(), " +
            "interest-cohort=(), " +
            "magnetometer=(), " +
            "microphone=(), " +
            "midi=(), " +
            "payment=(), " +
            "picture-in-picture=(), " +
            "publickey-credentials-get=(), " +
            "screen-wake-lock=(), " +
            "serial=(), " +
            "speaker-selection=(), " +
            "sync-xhr=(), " +
            "usb=(), " +
            "xr-spatial-tracking=()"

private val ICC_PATH_RE = Regex("^/viewer/iccs/.*\\.icc$")
private val BCMAP_PATH_RE = Regex("^/viewer/cmaps/.*\\.bcmap$")
private val PFB_PATH_RE = Regex("^/viewer/standard_fonts/.*\\.pfb$")
private val TTF_PATH_RE = Regex("^/viewer/standard_fonts/.*\\.ttf$")

private val JS_PATHS = setOf(
    "/viewer/js/index.js",
    "/viewer/wasm/openjpeg_nowasm_fallback.js",
    "/viewer/wasm/jbig2_nowasm_fallback.js",
    "/viewer/wasm/quickjs-eval.js"
)

private val WASM_PATHS = setOf(
    "/viewer/wasm/openjpeg.wasm",
    "/viewer/wasm/qcms_bg.wasm",
    "/viewer/wasm/jbig2.wasm",
    "/viewer/wasm/quickjs-eval.wasm"
)

private fun getWebViewRelease(): Int {
    val versionName = WebView.getCurrentWebViewPackage()?.versionName ?: return 0
    return versionName.substringBefore(".").toIntOrNull() ?: 0
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun PdfViewerScreen(
    viewModel: PdfViewModel = viewModel(),
    initialMimeError: Boolean = false,
    onRequestRecreate: () -> Unit = {},
    onWebViewCreated: (WebView) -> Unit = {},
    onWebViewDestroyed: () -> Unit = {}
) {
    val context = LocalContext.current
    // Strings for callbacks; read through LocalResources so they follow configuration changes.
    val resources = LocalResources.current
    val activity = context as Activity
    val view = LocalView.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val snackbarHostState = remember { SnackbarHostState() }

    val uri by viewModel.uri.collectAsStateWithLifecycle()
    val documentLoaded by viewModel.documentLoaded.collectAsStateWithLifecycle()
    val webViewCrashed by viewModel.webViewCrashed.collectAsStateWithLifecycle()
    val numPages by viewModel.numPages.collectAsStateWithLifecycle()
    val page by viewModel.page.collectAsStateWithLifecycle()
    val documentName by viewModel.documentName.collectAsStateWithLifecycle()
    val documentProperties by viewModel.documentProperties.collectAsStateWithLifecycle()
    val outlineStatus by viewModel.outline.collectAsStateWithLifecycle()
    val showPasswordDialog by viewModel.showPasswordDialog.collectAsStateWithLifecycle()
    val pageIndicator by viewModel.pageIndicator.collectAsStateWithLifecycle()
    val readingMode by viewModel.readingMode.collectAsStateWithLifecycle()
    val paperTexture by viewModel.paperTexture.collectAsStateWithLifecycle()
    val trimMargins by viewModel.trimMargins.collectAsStateWithLifecycle()
    var showPageIndicator by remember { mutableStateOf(false) }

    val isToolbarVisible by viewModel.toolbarVisible.collectAsStateWithLifecycle()
    var showOutline by rememberSaveable { mutableStateOf(false) }
    var showJumpToPage by rememberSaveable { mutableStateOf(false) }
    var showDocProperties by rememberSaveable { mutableStateOf(false) }
    var showCustomZoom by rememberSaveable { mutableStateOf(false) }
    var showReadingMode by rememberSaveable { mutableStateOf(false) }
    val glass = remember { ReaderGlassState() }
    // The page under the glass; without the shader the bars stay plain and nothing is recorded.
    val backdrop = if (LiquidGlass.on) rememberBackdrop(picture = true) else null
    val paperBehind = !isSystemInDarkTheme()
    // Goes by the page once one is there, and by the window until then.
    var light by remember { mutableStateOf(paperBehind) }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var webViewRelease by remember { mutableIntStateOf(getWebViewRelease()) }
    val webViewOk = webViewRelease >= MIN_WEBVIEW_RELEASE
    var toolbarHeightPx by remember { mutableFloatStateOf(0f) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    val aiViewModel = androidx.lifecycle.viewmodel.compose.viewModel<AiViewModel>()
    var showAi by rememberSaveable { mutableStateOf(false) }
    var reviewInAi by remember { mutableStateOf(false) }
    val docNotes by viewModel.notes.notes.collectAsStateWithLifecycle()
    val ink by viewModel.ink.collectAsStateWithLifecycle()
    val identifying by viewModel.identifying.collectAsStateWithLifecycle()
    // Nothing can be written until the notes it belongs to are open.
    val writing = ink.enabled && !identifying
    val listen by ListenPlayer.state.collectAsStateWithLifecycle()
    var editingHighlight by remember { mutableStateOf<Highlight?>(null) }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showOcclusion by rememberSaveable { mutableStateOf(false) }
    var keepScreenOn by remember { mutableStateOf(ReadingPrefs.loadKeepScreenOn(context)) }
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    var followLight by remember { mutableStateOf(ReadingPrefs.loadFollowLight(context)) }
    var lightShift by remember { mutableFloatStateOf(ReadingPrefs.loadLightShift(context)) }
    FollowRoomLight(
        activity = activity,
        active = followLight && documentLoaded && readingMode != ReadingMode.Original,
        shift = lightShift
    )
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(PDF_MIME)
    ) { target ->
        if (target != null) {
            viewModel.startExport(target)
            webView?.evaluateJavascript("exportWithNotes()", null)
        }
    }
    val runScript: (String) -> Unit = { js -> webView?.let { wv -> wv.post { wv.evaluateJavascript(js, null) } } }
    val currentRunScript by rememberUpdatedState(runScript)
    val pageAccess = remember(webView) {
        PageAccess(
            pageText = {
                viewModel.pageContent.requestText { js ->
                    webView?.post { webView?.evaluateJavascript(js, null) }
                }
            },
            documentText = {
                viewModel.pageContent.requestDocumentText(AiPrompts.MAX_DOCUMENT_CHARS) { js ->
                    webView?.post { webView?.evaluateJavascript(js, null) }
                }
            },
            pageImage = { maxSide ->
                viewModel.pageContent.requestImage(maxSide) { js ->
                    webView?.post { webView?.evaluateJavascript(js, null) }
                }
            },
            pagesText = { viewModel.allPagesText { js -> currentRunScript(js) } },
            lecture = { viewModel.docInfo },
            jumpToPage = { target ->
                showAi = false
                jumpToPage(viewModel, webView, target)
            }
        )
    }
    val onSelectionAction: (SelectionAction) -> Unit = { action ->
        if (action == SelectionAction.Highlight || action == SelectionAction.Note) {
            // Mark the selection on the page; a note opens its editor at once.
            webView?.evaluateJavascript("highlightSelection()") { value ->
                val found = parseSelectionHighlight(decodeJsString(value))
                if (found != null && viewModel.docInfo != null) {
                    val created = viewModel.notes.addHighlight(found.first, found.second, found.third, HighlightColor.Yellow)
                    webView?.evaluateJavascript("refreshMarks()", null)
                    if (action == SelectionAction.Note) editingHighlight = created
                } else {
                    viewModel.postSnackbar(R.string.highlight_failed)
                }
            }
        } else {
            webView?.evaluateJavascript("getSelectedText()") { value ->
                aiViewModel.onSelection(action, decodeJsString(value), pageAccess)
                if (action != SelectionAction.ReadAloud) showAi = true
            }
        }
    }
    val currentSelectionAction by rememberUpdatedState(onSelectionAction)
    val ocrScope = rememberCoroutineScope()
    var ocrRunning by remember { mutableStateOf(false) }
    val ocrRunningMessage = stringResource(R.string.ocr_running)
    val ocrFailedMessage = stringResource(R.string.ocr_failed)
    val appContext = LocalContext.current.applicationContext
    // Recognizes text inside pictures on the page and lays it over the page as selectable text.
    val onOcr: () -> Unit = {
        val view = webView
        if (!ocrRunning && view != null) {
            ocrRunning = true
            viewModel.postSnackbar(ocrRunningMessage)
            ocrScope.launch {
                try {
                    val image = viewModel.pageContent.requestOcrImage(AiViewModel.OCR_IMAGE_SIDE) { js ->
                        view.post { view.evaluateJavascript(js, null) }
                    }
                    val lines = image?.let { OcrEngine.recognize(appContext, it.second) }
                    if (image == null || lines == null) {
                        viewModel.postSnackbar(ocrFailedMessage)
                    } else {
                        view.evaluateJavascript(
                            "applyOcrResult(${image.first}, ${OcrEngine.toJson(lines)})"
                        ) { value -> viewModel.postOcrResult(value?.toIntOrNull() ?: 0) }
                    }
                } finally {
                    ocrRunning = false
                }
            }
        }
    }

    LifecycleResumeEffect(Unit) {
        webViewRelease = getWebViewRelease()
        onPauseOrDispose {}
    }

    LaunchedEffect(Unit) {
        var snackbarJob: Job? = null
        viewModel.snackbarEvent.collect { event ->
            snackbarJob?.cancel()
            snackbarJob = launch {
                snackbarHostState.showSnackbar(
                    message = event.message,
                    duration = if (event.long) SnackbarDuration.Long else SnackbarDuration.Short
                )
            }
        }
    }

    val mimeErrorMessage = stringResource(R.string.invalid_mime_type)
    LaunchedEffect(initialMimeError) {
        if (initialMimeError) {
            snackbarHostState.showSnackbar(
                message = mimeErrorMessage,
                duration = SnackbarDuration.Long
            )
        }
    }

    val channel = remember { PdfJsChannel(viewModel) }

    // The clock and the battery stand on the page itself, so they take the ink of the glass beside them.
    val darkIcons = if (showOutline || webViewCrashed || !webViewOk) paperBehind else light
    SideEffect {
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }

    val touchExploration = rememberTouchExploration()
    val scrolls = remember { MutableStateFlow(0) }
    DisposableEffect(webView, touchExploration) {
        val wv = webView as? AiWebView
        wv?.onScrolled = { y, byHand ->
            val dp = y / density.density
            if (byHand && !touchExploration) glass.tuck.scrolled(dp) else glass.tuck.moved(dp)
            scrolls.value++
        }
        onDispose { wv?.onScrolled = null }
    }
    // When the page has come to rest: is what lies under the glass bright or dark?
    LaunchedEffect(webView, documentLoaded, readingMode, page) {
        val wv = webView
        if (!documentLoaded || wv == null) return@LaunchedEffect
        scrolls.collectLatest {
            // The page may still be on its way to the screen.
            repeat(8) {
                delay(280L)
                val brightness = wv.valueOf(PAGE_BRIGHTNESS_JS).toFloatOrNull() ?: -1f
                if (brightness >= 0f) {
                    light = wantsLightGlass(brightness, light)
                    return@collectLatest
                }
            }
        }
    }

    // Full screen: hiding the toolbar also hides the status and navigation bars. A swipe from the
    // edge shows them briefly; a tap on the page brings everything back.
    LaunchedEffect(isToolbarVisible) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        if (isToolbarVisible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Hidden bars report no insets, so in full screen the page only keeps clear of a camera cutout.
    val systemInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val insetLeftPx = systemInsets.getLeft(density, layoutDirection).toFloat()
    val insetRightPx = systemInsets.getRight(density, layoutDirection).toFloat()
    val insetBottomPx = systemInsets.getBottom(density).toFloat()
    val insetTopPx = if (isToolbarVisible) toolbarHeightPx else systemInsets.getTop(density).toFloat()
    SideEffect {
        viewModel.insetLeft = insetLeftPx
        viewModel.insetRight = insetRightPx
        viewModel.insetBottom = insetBottomPx
        viewModel.insetTop = insetTopPx
    }
    // Apply new margins to the page in place, without re-rendering. The short delay lets the bar
    // animation settle so the page moves once.
    LaunchedEffect(insetLeftPx, insetTopPx, insetRightPx, insetBottomPx, webView) {
        delay(60L)
        webView?.evaluateJavascript("if (globalThis.updateInsets) updateInsets()", null)
    }

    LaunchedEffect(outlineStatus) {
        if (outlineStatus is PdfViewModel.OutlineStatus.Requested) {
            viewModel.setLoadingOutline()
            webView?.evaluateJavascript("getDocumentOutline()", null)
        }
    }

    LaunchedEffect(pageIndicator) {
        if (pageIndicator > 0) {
            showPageIndicator = true
            delay(1500L)
            showPageIndicator = false
        }
    }

    DisposableEffect(webView) {
        val wv = webView ?: return@DisposableEffect onDispose {}
        GestureHelper.attach(context, wv, object : GestureHelper.GestureListener {
            override fun onTapUp(): Boolean {
                if (viewModel.uri.value == null) return false
                // A locked document whose password prompt was cancelled: a tap asks again.
                if (viewModel.reopenPasswordPrompt()) return true
                // While writing, pen dots are strokes, not taps.
                if (viewModel.ink.value.enabled) return true
                // Both asked at once: by the time of a second question the tap has often
                // cleared the selection, and the toolbar went away with it.
                wv.evaluateJavascript("[takeMarkTap(), isTextSelected()]") { result ->
                    // "null" while the page is still loading.
                    val answer = runCatching { JSONArray(result) }.getOrNull()
                    val highlight = answer?.optString(0)?.takeIf { it.isNotEmpty() }?.let(viewModel.notes::highlight)
                    if (highlight != null) {
                        editingHighlight = highlight
                    } else if (answer?.optBoolean(1) != true) {
                        viewModel.setToolbarVisible(!viewModel.toolbarVisible.value)
                    }
                }
                return true
            }

            // Pages scroll up and down in one column; a sideways swipe only pans a zoomed page.
            override fun onFling(
                e1: MotionEvent?, e2: MotionEvent,
                velocityX: Float, velocityY: Float
            ): Boolean = false

            override fun onZoom(scaleFactor: Float, focusX: Float, focusY: Float) {
                if (viewModel.zoomRatio.value <= 0f) return
                viewModel.scaleZoomRatio(scaleFactor, MIN_ZOOM_RATIO, MAX_ZOOM_RATIO)
                viewModel.zoomFocusX = focusX
                viewModel.zoomFocusY = focusY
                wv.evaluateJavascript("onRenderPage(2)", null)
            }

            override fun onZoomEnd() {
                wv.evaluateJavascript("onRenderPage(1)", null)
            }
        })
        onDispose {
            wv.setOnTouchListener(null)
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        result.data?.data?.let { newUri ->
            viewModel.setUri(newUri)
            viewModel.resetDocumentState()
            viewModel.identifyDocument()
            viewModel.setToolbarVisible(true)
            loadPdf(viewModel, webView)
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        result.data?.data?.let { saveUri ->
            viewModel.uri.value?.let { sourceUri ->
                viewModel.saveDocumentAs(context.contentResolver, sourceUri, saveUri)
            }
        }
    }

    val legacyFileUriMessage = stringResource(R.string.legacy_file_uri)
    LaunchedEffect(webView) {
        val wv = webView ?: return@LaunchedEffect
        val currentUri = viewModel.uri.value ?: return@LaunchedEffect
        if (viewModel.webViewCrashed.value) return@LaunchedEffect
        if (currentUri.scheme == "file") {
            snackbarHostState.showSnackbar(
                message = legacyFileUriMessage,
                duration = SnackbarDuration.Long
            )
            return@LaunchedEffect
        }
        viewModel.setToolbarVisible(true)
        loadPdf(viewModel, wv)
    }

    // A new mode soaks into the pages from the bar's menu button, where it was chosen.
    LaunchedEffect(readingMode, paperTexture, webView, documentLoaded) {
        val wv = webView
        if (documentLoaded && wv != null) {
            val fromEnd = with(density) { 28.dp.toPx() }
            val x = if (layoutDirection == LayoutDirection.Rtl) insetLeftPx + fromEnd else wv.width - insetRightPx - fromEnd
            val y = (toolbarHeightPx - with(density) { 32.dp.toPx() }).coerceAtLeast(0f)
            wv.evaluateJavascript(
                "setReadingMode('${readingMode.jsName}', ${paperTexture.strength}, $x, $y)", null
            )
        }
    }

    LaunchedEffect(trimMargins, webView, documentLoaded) {
        if (documentLoaded) {
            webView?.evaluateJavascript("setTrimMargins($trimMargins)", null)
        }
    }

    // Another window on the same lecture, or a restore, may have changed the notes. A lecture that
    // takes long to identify (a cloud file) is drawn before its notes are open: draw them then.
    val notesOpened by viewModel.notes.opened.collectAsStateWithLifecycle()
    LifecycleResumeEffect(webView, documentLoaded, notesOpened) {
        if (documentLoaded) {
            viewModel.notes.reload()
            webView?.evaluateJavascript("refreshMarks()", null)
        }
        onPauseOrDispose { }
    }

    LaunchedEffect(ink, writing, webView, documentLoaded) {
        if (documentLoaded) {
            webView?.evaluateJavascript(
                "setInkMode({enabled: $writing, tool: '${ink.tool}', color: '${ink.color}'})", null
            )
        }
    }

    // Listen mode: follow the page being read and mark the sentence on it.
    LaunchedEffect(listen.page, listen.sentence, listen.active, documentLoaded) {
        val info = viewModel.docInfo
        if (!documentLoaded || !listen.active || info == null || listen.key != info.key) return@LaunchedEffect
        if (listen.page != viewModel.page.value) {
            jumpToPage(viewModel, webView, listen.page)
            delay(400L)
        }
        if (listen.sentence.isNotEmpty()) {
            webView?.evaluateJavascript("markSpoken(${org.json.JSONObject.quote(listen.sentence)})", null)
        }
    }

    // Read the lecture's text for search across all PDFs (older Android cannot do it in the library).
    LaunchedEffect(documentLoaded, numPages) {
        val info = viewModel.docInfo ?: return@LaunchedEffect
        if (!documentLoaded || numPages <= 0) return@LaunchedEffect
        val indexed = withContext(Dispatchers.IO) { SearchIndex.get(appContext).indexedPages(info.key) }
        if (LibraryIndexer.needsReading(indexed, numPages)) {
            delay(4_000L)
            viewModel.allPagesText(runScript)
        }
    }

    val hasPages = numPages > 0
    val enabled = documentLoaded && !webViewCrashed
    val displayName = documentName.ifEmpty { stringResource(R.string.app_name) }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            webViewCrashed -> WebViewAlertScreen(
                title = stringResource(R.string.webview_crash_title),
                message = stringResource(R.string.webview_crash_message),
                showReload = true,
                onReload = {
                    viewModel.setWebViewCrashed(false)
                    onRequestRecreate()
                },
                modifier = Modifier.testTag(TestTags.WEBVIEW_ALERT)
            )
            !webViewOk -> WebViewAlertScreen(
                title = stringResource(R.string.webview_out_of_date_title),
                message = stringResource(
                    R.string.webview_out_of_date_message,
                    webViewRelease, MIN_WEBVIEW_RELEASE
                ),
                showReload = false,
                onReload = {},
                modifier = Modifier.testTag(TestTags.WEBVIEW_ALERT)
            )
            else -> {
                AndroidView(
                    factory = { ctx ->
                        AiWebView(ctx).apply {
                            selectionActionHandler = { action -> currentSelectionAction(action) }
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            settings.apply {
                                allowContentAccess = false
                                allowFileAccess = false
                                blockNetworkLoads = true
                                cacheMode = WebSettings.LOAD_NO_CACHE
                                javaScriptEnabled = true
                                layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
                                minimumFontSize = 1
                            }
                            CookieManager.getInstance().setAcceptCookie(false)
                            addJavascriptInterface(channel, "channel")
                            webViewClient = createWebViewClient(ctx, viewModel)
                        }.also {
                            webView = it
                            onWebViewCreated(it)
                        }
                    },
                    onRelease = { releasingWebView ->
                        webView = null
                        onWebViewDestroyed()
                        purgeWebView(releasingWebView)
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (backdrop != null) Modifier.backdropSource(backdrop) else Modifier)
                        .testTag(TestTags.WEBVIEW)
                )
            }
        }

        // Glass menu for text selected on the page (replaces the system floating toolbar).
        val aiWebView = webView as? AiWebView
        val selectionMenu by remember(aiWebView) {
            aiWebView?.selectionMenu ?: MutableStateFlow<SelectionMenuState?>(null)
        }.collectAsStateWithLifecycle()
        val onOpen: () -> Unit = {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = PDF_MIME
            }
            openDocumentLauncher.launch(intent)
        }
        val listening = listen.active && listen.key == viewModel.docInfo?.key
        val onListen: () -> Unit = {
            if (listening) {
                ListenPlayer.stop(context)
            } else {
                aiViewModel.stopSpeaking()
                ListenPlayer.start(context, viewModel.docInfo?.key.orEmpty(), displayName, page) {
                    viewModel.allPagesText(runScript)
                }
            }
        }
        ReaderGlass(
            state = glass,
            backdrop = backdrop,
            light = light,
            visible = isToolbarVisible,
            showPage = showPageIndicator,
            title = displayName,
            page = page,
            numPages = numPages,
            hasDocument = uri != null,
            documentLoaded = documentLoaded,
            enabled = enabled,
            usable = !webViewCrashed && webViewOk,
            inkEnabled = ink.enabled,
            assistant = aiViewModel,
            pageAccess = if (documentLoaded) pageAccess else null,
            listening = listening,
            selection = selectionMenu,
            actions = ReaderActions(
                onBack = { backDispatcher?.onBackPressed() },
                onOpen = onOpen,
                onPrevious = { jumpToPage(viewModel, webView, page - 1) },
                onNext = { jumpToPage(viewModel, webView, page + 1) },
                onJumpToPage = { showJumpToPage = true },
                onDraw = { viewModel.setInk(ink.copy(enabled = !ink.enabled)) },
                onListen = onListen,
                onAssistant = { review -> reviewInAi = review; showAi = true },
                onShowBars = { viewModel.setToolbarVisible(true) },
                onSelectionItem = { item -> aiWebView?.onSelectionMenuItem(item) },
                textBetween = { top, bottom ->
                    webView?.let { decodeJsString(it.valueOf(textBetweenJs(top, bottom))) }.orEmpty()
                }
            ),
            onTopHeight = { toolbarHeightPx = it },
            menu = { close ->
                ReaderMenu(
                    close = close,
                    canOpen = !webViewCrashed && webViewOk,
                    onOpen = onOpen,
                    hasPages = hasPages,
                    enabled = enabled,
                    hasOutline = viewModel.hasOutline(),
                    hasDocumentProperties = documentProperties != null,
                    hasUri = uri != null,
                    onFirst = { jumpToPage(viewModel, webView, 1) },
                    onLast = { jumpToPage(viewModel, webView, numPages) },
                    onJumpToPage = { showJumpToPage = true },
                    onRotateClockwise = { rotateDocument(viewModel, webView, 90) },
                    onRotateCounterClockwise = { rotateDocument(viewModel, webView, -90) },
                    zoomRatioFlow = viewModel.zoomRatio,
                    onZoomIn = {
                        nextZoomPreset(viewModel.zoomRatio.value)?.let { preset ->
                            zoomDocument(viewModel, webView, preset)
                        }
                    },
                    onZoomOut = {
                        previousZoomPreset(viewModel.zoomRatio.value)?.let { preset ->
                            zoomDocument(viewModel, webView, preset)
                        }
                    },
                    onCustomZoom = { showCustomZoom = true },
                    onReadingMode = { showReadingMode = true },
                    onOcr = onOcr,
                    onNotes = { showNotes = true },
                    onListen = onListen,
                    listening = listening,
                    onOutline = { showOutline = true },
                    onShare = { shareDocument(context, viewModel) },
                    onSaveAs = {
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = PDF_MIME
                            putExtra(Intent.EXTRA_TITLE, documentName)
                        }
                        saveAsLauncher.launch(intent)
                    },
                    onDocumentProperties = { showDocProperties = true },
                    extraItems = listOf(
                        R.string.search_document to { showSearch = true },
                        R.string.occlusion_title to { showOcclusion = true },
                        R.string.export_notes to { exportLauncher.launch(documentName) }
                    ),
                    onToggleTextLayer = {
                        webView?.evaluateJavascript("toggleTextLayerVisibility()", null)
                    },
                    onCrashWebView = { webView?.loadUrl("chrome://crash") }
                )
            },
            listenBar = {
                ListenBar(
                    state = listen,
                    onToggle = ListenPlayer::toggle,
                    onPrevious = ListenPlayer::previousPage,
                    onNext = ListenPlayer::nextPage,
                    onRate = ListenPlayer::setRate,
                    onStop = { ListenPlayer.stop(context) },
                    voiceMenu = { expanded, onDismissRequest -> VoiceMenu(aiViewModel, expanded, onDismissRequest) }
                )
            },
            showListenBar = listening,
            inkBar = {
                InkBar(
                    tool = ink.tool,
                    color = ink.color,
                    onTool = { viewModel.setInk(ink.copy(tool = it)) },
                    onColor = { viewModel.setInk(ink.copy(color = it)) },
                    onUndo = { webView?.evaluateJavascript("undoInk()", null) },
                    onClearPage = { webView?.evaluateJavascript("clearInk()", null) },
                    onDone = { viewModel.setInk(ink.copy(enabled = false)) }
                )
            },
            showInkBar = writing && documentLoaded
        )

        GlassSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.systemBars)
                // Above the bar.
                .padding(bottom = if (isToolbarVisible) 78.dp else 0.dp)
        )

        AnimatedVisibility(
            visible = showOutline,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.fillMaxSize()
        ) {
            OutlineScreen(
                pdfViewModel = viewModel,
                docTitle = documentName,
                onPageSelected = { selectedPage ->
                    showOutline = false
                    if (viewModel.shouldAbortOutline()) {
                        webView?.evaluateJavascript("abortDocumentOutline()", null)
                        viewModel.clearOutline()
                    } else {
                        jumpToPage(viewModel, webView, selectedPage)
                    }
                },
                onDismiss = {
                    showOutline = false
                    if (viewModel.shouldAbortOutline()) {
                        webView?.evaluateJavascript("abortDocumentOutline()", null)
                        viewModel.clearOutline()
                    }
                }
            )
        }
    }

    if (showCustomZoom) {
        val currentZoom = remember { viewModel.zoomRatio.value }
        CustomZoomDialog(
            currentZoomRatio = currentZoom,
            onZoom = { newRatio ->
                showCustomZoom = false
                zoomDocument(viewModel, webView, newRatio)
            },
            onDismiss = { showCustomZoom = false }
        )
    }

    if (showAi) {
        AiPanel(
            viewModel = aiViewModel,
            pageAccess = if (documentLoaded) pageAccess else null,
            onDismiss = { showAi = false },
            startReviewing = reviewInAi
        )
    }

    editingHighlight?.let { highlight ->
        val cardAdded = stringResource(R.string.highlight_card_added)
        HighlightDialog(
            highlight = highlight,
            onSave = { note, color ->
                viewModel.notes.editHighlight(highlight.id, note = note, color = color)
                webView?.evaluateJavascript("refreshMarks()", null)
                editingHighlight = null
            },
            onDelete = {
                viewModel.notes.deleteHighlight(highlight.id)
                webView?.evaluateJavascript("refreshMarks()", null)
                editingHighlight = null
            },
            onMakeCard = { note ->
                viewModel.notes.editHighlight(highlight.id, note = note)
                val back = note.ifBlank { resources.getString(R.string.highlight_card_source, displayName, highlight.page) }
                ocrScope.launch(Dispatchers.IO) {
                    DeckStore(appContext).add(listOf(CardDraft(highlight.text, back)), source = viewModel.docInfo?.name.orEmpty())
                    aiViewModel.refreshDeck()
                    viewModel.postSnackbar(cardAdded)
                }
                editingHighlight = null
            },
            onDismiss = { editingHighlight = null }
        )
    }

    if (showSearch && documentLoaded) {
        DocumentSearchScreen(
            loadPages = { viewModel.allPagesText(runScript) },
            onOpenPage = { target ->
                showSearch = false
                jumpToPage(viewModel, webView, target)
            },
            onDismiss = { showSearch = false }
        )
    }

    if (showOcclusion && documentLoaded) {
        val saved = stringResource(R.string.occlusion_saved)
        OcclusionScreen(
            page = page,
            lecture = viewModel.docInfo?.name ?: displayName,
            loadImage = {
                viewModel.pageContent.requestImage(1600) { js -> webView?.post { webView?.evaluateJavascript(js, null) } }
            },
            onSaved = {
                aiViewModel.refreshDeck()
                viewModel.postSnackbar(saved)
            },
            onDismiss = { showOcclusion = false }
        )
    }

    if (showNotes) {
        NotesScreen(
            notes = docNotes,
            onOpenPage = { target ->
                showNotes = false
                jumpToPage(viewModel, webView, target)
            },
            onEdit = { editingHighlight = it },
            onShare = {
                val text = viewModel.notes.markdown(displayName) { resources.getString(R.string.page_short, it) }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, displayName)
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                context.startActivity(Intent.createChooser(send, resources.getString(R.string.notes_share)))
            },
            onDismiss = { showNotes = false }
        )
    }

    if (showReadingMode) {
        val zoom by viewModel.zoomRatio.collectAsStateWithLifecycle()
        // Height of this page's small letters at zoom 1 in dp; 0 for a scan, which has no text.
        var xHeight by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(webView, page) {
            webView?.evaluateJavascript("pageXHeight()") { value -> xHeight = value?.toFloatOrNull() ?: 0f }
        }
        ReadingModeDialog(
            selected = readingMode,
            texture = paperTexture,
            onTextureChange = viewModel::setPaperTexture,
            hasLightSensor = remember { hasLightSensor(context) },
            followLight = followLight,
            onFollowLightChange = {
                followLight = it
                ReadingPrefs.saveFollowLight(context, it)
            },
            lightShift = lightShift,
            onLightShiftChange = {
                lightShift = it
                ReadingPrefs.saveLightShift(context, it)
            },
            hasText = xHeight > 0f,
            onEnlargeText = comfortableZoom(xHeight, zoom)?.let { target ->
                {
                    showReadingMode = false
                    zoomDocument(viewModel, webView, target)
                }
            },
            trimMargins = trimMargins,
            onTrimMarginsChange = viewModel::setTrimMargins,
            keepScreenOn = keepScreenOn,
            onKeepScreenOnChange = {
                keepScreenOn = it
                ReadingPrefs.saveKeepScreenOn(context, it)
            },
            onSelect = { mode ->
                showReadingMode = false
                viewModel.setReadingMode(mode)
            },
            onDismiss = { showReadingMode = false }
        )
    }

    if (showJumpToPage && hasPages) {
        JumpToPageDialog(
            currentPage = page,
            numPages = numPages,
            onJump = { selectedPage ->
                showJumpToPage = false
                jumpToPage(viewModel, webView, selectedPage)
            },
            onDismiss = { showJumpToPage = false }
        )
    }

    if (showDocProperties) {
        DocumentPropertiesDialog(
            properties = documentProperties,
            onDismiss = { showDocProperties = false }
        )
    }

    if (showPasswordDialog) {
        PasswordPromptDialog(
            invalidPasswordEvent = viewModel.invalidPasswordEvent,
            onSubmit = { password ->
                loadPdfWithPassword(viewModel, webView, password)
            },
            onCancel = { viewModel.dismissPasswordPrompt() }
        )
    }
}

/** The page, text and rectangles of the selection the viewer just marked, from its JSON. */
private fun parseSelectionHighlight(value: String): Triple<Int, String, List<List<Float>>>? {
    if (value.isEmpty()) return null
    return try {
        val o = org.json.JSONObject(value)
        val rects = o.getJSONArray("rects")
        val list = (0 until rects.length()).map { i ->
            val r = rects.getJSONArray(i)
            (0 until r.length()).map { r.getDouble(it).toFloat() }
        }.filter { it.size == 4 }
        val text = o.optString("text").trim()
        val page = o.getInt("page")
        if (list.isEmpty() || page < 1) null else Triple(page, text, list)
    } catch (_: org.json.JSONException) {
        null
    }
}

private fun createWebViewClient(context: Context, viewModel: PdfViewModel): WebViewClient {
    val assets = context.assets

    fun fromAsset(
        mime: String,
        path: String,
        vararg extraHeaders: Pair<String, String>
    ): WebResourceResponse? = try {
        val stream = assets.open(path.substring(1))
        WebResourceResponse(mime, null, stream).apply {
            responseHeaders = mutableMapOf(
                "X-Content-Type-Options" to "nosniff",
                *extraHeaders
            )
        }
    } catch (_: IOException) {
        null
    }

    return object : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest
        ): WebResourceResponse? {
            if (viewModel.uri.value == null) return null
            if (request.method != "GET") return null

            val url = request.url
            if (url.host != "localhost") return null
            val path = url.path ?: return null
            Log.d(TAG, "path $path")

            if (path == "/placeholder.pdf") {
                synchronized(viewModel.streamLock) {
                    viewModel.maybeCloseInputStream()
                    val stream: InputStream = try {
                        val pdfUri = viewModel.uri.value ?: return null
                        context.contentResolver.openInputStream(pdfUri)
                            ?: throw FileNotFoundException()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to open input stream", e)
                        viewModel.postSnackbar(R.string.error_while_opening)
                        return null
                    }
                    viewModel.inputStream = stream
                    return WebResourceResponse(PDF_MIME, null, stream)
                }
            }

            return when (path) {
                "/viewer/index.html" -> fromAsset(
                    "text/html", path,
                    "Content-Security-Policy" to CONTENT_SECURITY_POLICY,
                    "Permissions-Policy" to PERMISSIONS_POLICY
                )
                "/viewer/main.css" -> fromAsset("text/css", path)
                "/viewer/js/worker.js" -> fromAsset(
                    "application/javascript", path,
                    "Content-Security-Policy" to WORKER_CONTENT_SECURITY_POLICY
                    // Permissions-Policy does not apply to workers.
                    // See: https://github.com/w3c/webappsec-permissions-policy/issues/207
                )
                in JS_PATHS -> fromAsset("application/javascript", path)
                in WASM_PATHS -> fromAsset("application/wasm", path)
                else -> when {
                    ICC_PATH_RE.matches(path) -> fromAsset("application/vnd.iccprofile", path)
                    BCMAP_PATH_RE.matches(path) -> fromAsset("application/octet-stream", path)
                    PFB_PATH_RE.matches(path) -> fromAsset("application/octet-stream", path)
                    TTF_PATH_RE.matches(path) -> fromAsset("font/sfnt", path)
                    else -> null
                }
            }
        }

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest
        ): Boolean = true

        override fun onPageFinished(view: WebView, url: String) {
            viewModel.setDocumentLoaded(true)
            loadPdfWithPassword(viewModel, view, viewModel.encryptedDocumentPassword)
        }

        override fun onRenderProcessGone(
            view: WebView,
            detail: RenderProcessGoneDetail
        ): Boolean {
            if (detail.didCrash()) {
                viewModel.setWebViewCrashed(true)
                return true
            }
            return false
        }
    }
}

private fun loadPdf(viewModel: PdfViewModel, webView: WebView?) {
    webView ?: return
    viewModel.prepareForLoad()
    webView.loadUrl("https://localhost/viewer/index.html")
}

private fun loadPdfWithPassword(viewModel: PdfViewModel, webView: WebView?, password: String) {
    webView ?: return
    viewModel.encryptedDocumentPassword = password
    webView.evaluateJavascript("loadDocument()", null)
}

internal fun jumpToPage(viewModel: PdfViewModel, webView: WebView?, selectedPage: Int) {
    webView ?: return
    val num = viewModel.numPages.value
    if (selectedPage in 1..num && viewModel.page.value != selectedPage) {
        viewModel.setPage(selectedPage)
        webView.evaluateJavascript("onRenderPage(0)", null)
        viewModel.showPageIndicator()
    }
}

private fun rotateDocument(viewModel: PdfViewModel, webView: WebView?, offset: Int) {
    webView ?: return
    var degrees = (viewModel.documentOrientationDegrees.value + offset) % 360
    if (degrees < 0) degrees += 360
    viewModel.setDocumentOrientationDegrees(degrees)
    webView.evaluateJavascript("onRenderPage(0)", null)
}

private fun zoomDocument(viewModel: PdfViewModel, webView: WebView?, ratio: Float) {
    webView ?: return
    viewModel.setZoomRatio(ratio.coerceIn(MIN_ZOOM_RATIO, MAX_ZOOM_RATIO))
    webView.evaluateJavascript("onRenderPage(1)", null)
}

private fun shareDocument(context: Context, viewModel: PdfViewModel) {
    val uri = viewModel.uri.value ?: return
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        setDataAndTypeAndNormalize(uri, PDF_MIME)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(shareIntent, context.getString(R.string.action_share))
    )
}

private fun purgeWebView(webView: WebView) {
    webView.removeJavascriptInterface("channel")
    (webView.parent as? ViewGroup)?.removeView(webView)
    webView.destroy()
}

/** The menu that pours out of ⋮. */
@Composable
private fun ReaderMenu(
    close: () -> Unit,
    canOpen: Boolean,
    onOpen: () -> Unit,
    hasPages: Boolean,
    enabled: Boolean,
    hasOutline: Boolean,
    hasDocumentProperties: Boolean,
    hasUri: Boolean,
    onFirst: () -> Unit,
    onLast: () -> Unit,
    onJumpToPage: () -> Unit,
    onRotateClockwise: () -> Unit,
    onRotateCounterClockwise: () -> Unit,
    zoomRatioFlow: StateFlow<Float>,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCustomZoom: () -> Unit,
    onReadingMode: () -> Unit,
    onOcr: () -> Unit,
    onNotes: () -> Unit,
    onListen: () -> Unit,
    listening: Boolean,
    onOutline: () -> Unit,
    onShare: () -> Unit,
    onSaveAs: () -> Unit,
    onDocumentProperties: () -> Unit,
    extraItems: List<Pair<Int, () -> Unit>>,
    onToggleTextLayer: () -> Unit,
    onCrashWebView: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_open)) },
        onClick = { close(); onOpen() },
        enabled = canOpen,
        leadingIcon = {
            Icon(
                painterResource(R.drawable.ic_open_file_24dp),
                contentDescription = null
            )
        }
    )
    if (hasPages) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_first)) },
            onClick = { close(); onFirst() },
            enabled = enabled,
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_first_page_24dp),
                    contentDescription = null
                )
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_last)) },
            onClick = { close(); onLast() },
            enabled = enabled,
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_last_page_24dp),
                    contentDescription = null
                )
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_jump_to_page)) },
            onClick = { close(); onJumpToPage() },
            enabled = enabled,
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_pageview_24dp),
                    contentDescription = null
                )
            }
        )
    }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_rotate_clockwise)) },
        onClick = { close(); onRotateClockwise() },
        enabled = enabled,
        leadingIcon = {
            Icon(
                painterResource(R.drawable.ic_rotate_right_24dp),
                contentDescription = null
            )
        }
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_rotate_counterclockwise)) },
        onClick = { close(); onRotateCounterClockwise() },
        enabled = enabled,
        leadingIcon = {
            Icon(
                painterResource(R.drawable.ic_rotate_left_24dp),
                contentDescription = null
            )
        }
    )
    ZoomRow(
        zoomRatioFlow = zoomRatioFlow,
        onZoomIn = onZoomIn,
        onZoomOut = onZoomOut,
        onCustomZoom = { close(); onCustomZoom() },
        enabled = enabled
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.notes_title)) },
        onClick = { close(); onNotes() },
        enabled = enabled,
        leadingIcon = { Icon(Icons.Outlined.EditNote, contentDescription = null) }
    )
    DropdownMenuItem(
        text = { Text(stringResource(if (listening) R.string.listen_stop else R.string.listen_start)) },
        onClick = { close(); onListen() },
        enabled = enabled && hasPages,
        leadingIcon = { Icon(Icons.Outlined.Headphones, contentDescription = null) }
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_reading_mode)) },
        onClick = { close(); onReadingMode() },
        enabled = enabled,
        leadingIcon = {
            Icon(Icons.Outlined.Description, contentDescription = null)
        }
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_ocr)) },
        onClick = { close(); onOcr() },
        enabled = enabled,
        leadingIcon = {
            Icon(Icons.Outlined.DocumentScanner, contentDescription = null)
        }
    )
    if (hasOutline) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_outline)) },
            onClick = { close(); onOutline() },
            enabled = enabled,
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_outline_bulletlist_24dp),
                    contentDescription = null
                )
            }
        )
    }
    if (hasUri) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_share)) },
            onClick = { close(); onShare() },
            enabled = enabled,
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_share_24dp),
                    contentDescription = null
                )
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_save_as)) },
            onClick = { close(); onSaveAs() },
            enabled = enabled,
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_save_24dp),
                    contentDescription = null
                )
            }
        )
    }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.action_view_document_properties)) },
        onClick = { close(); onDocumentProperties() },
        enabled = enabled && hasDocumentProperties,
        leadingIcon = {
            Icon(Icons.Outlined.Info, contentDescription = null)
        }
    )
    if (BuildConfig.DEBUG) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.debug_action_toggle_text_layer_visibility)) },
            onClick = { close(); onToggleTextLayer() },
            enabled = enabled
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.debug_action_crash_webview)) },
            onClick = { close(); onCrashWebView() },
            enabled = enabled
        )
    }
    for ((label, action) in extraItems) {
        DropdownMenuItem(
            text = { Text(stringResource(label)) },
            onClick = { close(); action() },
            enabled = hasPages
        )
    }
}

@Composable
private fun WebViewAlertScreen(
    title: String,
    message: String,
    showReload: Boolean,
    onReload: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassBackdrop(modifier) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .padding(24.dp)
                    .widthIn(max = 420.dp)
                    .glass(glassStyle(), RoundedCornerShape(38.dp))
                    .padding(28.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_error_24dp),
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (showReload) {
                    GlassAction(
                        onClick = onReload,
                        prominent = true,
                        modifier = Modifier
                            .padding(top = 16.dp)
                            .testTag(TestTags.RELOAD_BUTTON)
                    ) {
                        Text(stringResource(R.string.reload))
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomRow(
    zoomRatioFlow: StateFlow<Float>,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCustomZoom: () -> Unit,
    enabled: Boolean
) {
    val zoomRatio by zoomRatioFlow.collectAsStateWithLifecycle()
    if (zoomRatio <= 0f) return

    val locale = currentLocale()
    val zoomFormat = remember(locale) { NumberFormat.getPercentInstance(locale) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth()
    ) {
        IconButton(
            onClick = onZoomOut,
            enabled = enabled && previousZoomPreset(zoomRatio) != null
        ) {
            Icon(
                painterResource(R.drawable.ic_remove_24dp),
                contentDescription = stringResource(R.string.zoom_out)
            )
        }

        TextButton(
            onClick = onCustomZoom,
            enabled = enabled,
            modifier = Modifier.testTag(TestTags.ZOOM_PERCENTAGE)
            .semantics { liveRegion = LiveRegionMode.Polite }
        ) {
            Text(zoomFormat.format(zoomRatio))
        }

        IconButton(
            onClick = onZoomIn,
            enabled = enabled && nextZoomPreset(zoomRatio) != null
        ) {
            Icon(
                painterResource(R.drawable.ic_add_24dp),
                contentDescription = stringResource(R.string.zoom_in)
            )
        }
    }
}

@Composable
private fun CustomZoomDialog(
    currentZoomRatio: Float,
    onZoom: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val minPercent = (MIN_ZOOM_RATIO * 100).roundToInt()
    val maxPercent = (MAX_ZOOM_RATIO * 100).roundToInt()
    val maxLength = maxPercent.toString().length

    val locale = currentLocale()
    val percentSymbol = remember(locale) {
        DecimalFormatSymbols.getInstance(locale).percent.toString()
    }
    val percentIsPrefix = remember(locale) {
        val formatted = NumberFormat.getPercentInstance(locale).format(1)
        val digitIndex = formatted.indexOfFirst { it.isDigit() }
        val symbolIndex = formatted.indexOfFirst { !it.isDigit() && !it.isWhitespace() }
        symbolIndex in 0 until digitIndex
    }

    var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val initial = (currentZoomRatio * 100).roundToInt().toString()
        mutableStateOf(
            TextFieldValue(
                text = initial,
                selection = TextRange(0, initial.length)
            )
        )
    }
    val parsed = textFieldValue.text.toIntOrNull()
    val isValid = parsed != null && parsed in minPercent..maxPercent
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            GlassAction(
                onClick = { parsed?.let { onZoom(it / 100f) } },
                enabled = isValid
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            GlassAction(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        title = { Text(stringResource(R.string.zoom)) },
        text = {
            Column {
                Text(stringResource(R.string.zoom_range, minPercent, maxPercent))
                TextField(
                    value = textFieldValue,
                    onValueChange = { newValue ->
                        val filtered = newValue.text.filter { it.isDigit() }.take(maxLength)
                        textFieldValue = if (filtered == newValue.text) {
                            newValue
                        } else {
                            newValue.copy(
                                text = filtered,
                                selection = TextRange(
                                    minOf(newValue.selection.end, filtered.length)
                                )
                            )
                        }
                    },
                    singleLine = true,
                    isError = textFieldValue.text.isNotEmpty() && !isValid,
                    prefix = if (percentIsPrefix) ({ Text(percentSymbol) }) else null,
                    suffix = if (percentIsPrefix) null else ({ Text(percentSymbol) }),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (isValid) onZoom(parsed / 100f) }
                    ),
                    shape = GlassFieldShape,
                    colors = glassFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .glass(glassStyle(), GlassFieldShape, elevation = 6.dp)
                        .focusRequester(focusRequester)
                        .testTag(TestTags.CUSTOM_ZOOM_FIELD)
                )
            }
        }
    )
}

@Composable
private fun JumpToPageDialog(
    currentPage: Int,
    numPages: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val maxLength = numPages.toString().length
    var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val initial = currentPage.toString()
        mutableStateOf(
            TextFieldValue(
                text = initial,
                selection = TextRange(0, initial.length)
            )
        )
    }
    val parsed = textFieldValue.text.toIntOrNull()
    val isValid = parsed != null && parsed in 1..numPages
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            GlassAction(
                onClick = { parsed?.let(onJump) },
                enabled = isValid
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            GlassAction(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        title = { Text(stringResource(R.string.action_jump_to_page)) },
        text = {
            Column {
                Text(stringResource(R.string.jump_to_page_range, numPages))
                TextField(
                    value = textFieldValue,
                    onValueChange = { newValue ->
                        val filtered = newValue.text.filter { it.isDigit() }.take(maxLength)
                        textFieldValue = if (filtered == newValue.text) {
                            newValue
                        } else {
                            newValue.copy(
                                text = filtered,
                                selection = TextRange(
                                    minOf(newValue.selection.end, filtered.length)
                                )
                            )
                        }
                    },
                    singleLine = true,
                    isError = textFieldValue.text.isNotEmpty() && !isValid,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (isValid) parsed?.let(onJump) }
                    ),
                    shape = GlassFieldShape,
                    colors = glassFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .glass(glassStyle(), GlassFieldShape, elevation = 6.dp)
                        .focusRequester(focusRequester)
                        .testTag(TestTags.JUMP_TO_PAGE_FIELD)
                )
            }
        }
    )
}

@Composable
private fun DocumentPropertiesDialog(
    properties: Map<DocumentProperty, String>?,
    onDismiss: () -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            GlassAction(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
        title = {
            Text(
                if (!properties.isNullOrEmpty())
                    stringResource(R.string.action_view_document_properties)
                else
                    stringResource(R.string.document_properties_retrieval_failed)
            )
        },
        text = {
            if (!properties.isNullOrEmpty()) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    for ((property, value) in properties) {
                        val name = stringResource(property.nameResource)
                        Text(
                            text = buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                    append(name)
                                }
                                append(":\n")
                                append(value)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun ReadingModeDialog(
    selected: ReadingMode,
    texture: PaperTexture,
    onTextureChange: (PaperTexture) -> Unit,
    hasLightSensor: Boolean,
    followLight: Boolean,
    onFollowLightChange: (Boolean) -> Unit,
    lightShift: Float,
    onLightShiftChange: (Float) -> Unit,
    hasText: Boolean,
    onEnlargeText: (() -> Unit)?,
    trimMargins: Boolean,
    onTrimMarginsChange: (Boolean) -> Unit,
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onSelect: (ReadingMode) -> Unit,
    onDismiss: () -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            GlassAction(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
        title = { Text(stringResource(R.string.action_reading_mode)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                for (mode in ReadingMode.entries) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = mode == selected,
                                onClick = { onSelect(mode) },
                                role = Role.RadioButton
                            )
                            .padding(vertical = 4.dp)
                    ) {
                        RadioButton(selected = mode == selected, onClick = null)
                        Text(
                            text = stringResource(mode.labelRes),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 16.dp)
                        )
                    }
                }
                // The original pages have no paper to texture or to light.
                if (selected != ReadingMode.Original) {
                    Text(
                        stringResource(R.string.paper_texture),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)
                    )
                    GlassSegmented(
                        options = PaperTexture.entries.map { it to stringResource(it.labelRes) },
                        selected = texture,
                        onSelect = onTextureChange,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (hasLightSensor) {
                        SwitchRow(
                            stringResource(R.string.follow_light), stringResource(R.string.follow_light_summary),
                            followLight, onFollowLightChange, Modifier.padding(top = 12.dp, bottom = 4.dp)
                        )
                        if (followLight) {
                            val description = stringResource(R.string.light_shift)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    stringResource(R.string.light_shift_darker),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Slider(
                                    value = lightShift,
                                    onValueChange = onLightShiftChange,
                                    valueRange = LIGHT_SHIFT_RANGE,
                                    modifier = Modifier
                                        .weight(1f)
                                        .semantics { contentDescription = description }
                                )
                                Text(
                                    stringResource(R.string.light_shift_lighter),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
                if (hasText) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(
                                if (onEnlargeText == null) R.string.text_size_comfortable else R.string.text_size_small
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        if (onEnlargeText != null) {
                            GlassAction(onClick = onEnlargeText) {
                                Text(stringResource(R.string.text_size_enlarge))
                            }
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SwitchRow(
                    stringResource(R.string.trim_margins), stringResource(R.string.trim_margins_summary),
                    trimMargins, onTrimMarginsChange, Modifier.padding(vertical = 4.dp)
                )
                SwitchRow(
                    stringResource(R.string.keep_screen_on), null,
                    keepScreenOn, onKeepScreenOnChange, Modifier.padding(vertical = 4.dp)
                )
            }
        }
    )
}

@Composable
private fun PasswordPromptDialog(
    invalidPasswordEvent: Flow<Unit>,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        invalidPasswordEvent.collect {
            password = ""
            showError = true
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    GlassAlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        title = { Text(stringResource(R.string.password_prompt_description)) },
        confirmButton = {
            GlassAction(
                onClick = { if (password.isNotEmpty()) onSubmit(password) },
                enabled = password.isNotEmpty()
            ) {
                Text(stringResource(R.string.open))
            }
        },
        dismissButton = {
            GlassAction(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        },
        text = {
            TextField(
                value = password,
                onValueChange = { newValue ->
                    if (newValue != password) {
                        password = newValue
                        showError = false
                    }
                },
                label = { Text(stringResource(R.string.password_prompt_hint)) },
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) {
                                Icons.Filled.VisibilityOff
                            } else {
                                Icons.Filled.Visibility
                            },
                            contentDescription = stringResource(if (passwordVisible) R.string.password_hide else R.string.password_show)
                        )
                    }
                },
                singleLine = true,
                isError = showError,
                supportingText = if (showError) {
                    { Text(stringResource(R.string.invalid_password)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { if (password.isNotEmpty()) onSubmit(password) }
                ),
                shape = GlassFieldShape,
                colors = glassFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .glass(glassStyle(), GlassFieldShape, elevation = 6.dp)
                    .focusRequester(focusRequester)
                    .testTag(TestTags.PASSWORD_FIELD)
            )
        }
    )
}

@Composable
@ReadOnlyComposable
@SuppressLint("NonObservableLocale")
private fun currentLocale(): Locale =
    ConfigurationCompat.getLocales(LocalConfiguration.current)[0]
        ?: Locale.getDefault()
