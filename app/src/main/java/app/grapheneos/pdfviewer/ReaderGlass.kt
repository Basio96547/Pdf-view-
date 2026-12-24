package app.grapheneos.pdfviewer

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grapheneos.pdfviewer.ai.AiOutput
import app.grapheneos.pdfviewer.ai.AiTask
import app.grapheneos.pdfviewer.ai.AiViewModel
import app.grapheneos.pdfviewer.ai.AssistantMenu
import app.grapheneos.pdfviewer.ai.AssistantNote
import app.grapheneos.pdfviewer.ai.GlassSelectionMenu
import app.grapheneos.pdfviewer.ai.PageAccess
import app.grapheneos.pdfviewer.ai.SelectionMenuItem
import app.grapheneos.pdfviewer.ai.SelectionMenuState
import app.grapheneos.pdfviewer.ui.Backdrop
import app.grapheneos.pdfviewer.ui.Drop
import app.grapheneos.pdfviewer.ui.DropExit
import app.grapheneos.pdfviewer.ui.DropIcon
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassDrop
import app.grapheneos.pdfviewer.ui.GlassDropButton
import app.grapheneos.pdfviewer.ui.GlassDrops
import app.grapheneos.pdfviewer.ui.GlassTuck
import app.grapheneos.pdfviewer.ui.LiquidGlassLayer
import app.grapheneos.pdfviewer.ui.PressDrop
import app.grapheneos.pdfviewer.ui.rememberDrop
import app.grapheneos.pdfviewer.ui.rememberGlassDrops
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** What the glass over the page is doing. */
internal enum class ReaderMode { Read, More, Assistant, Note, Lens }

/** The bar over the page: which of its forms it has, and whether scrolling has tucked it away. */
@Stable
internal class ReaderGlassState {
    var mode by mutableStateOf(ReaderMode.Read)
    val tuck = GlassTuck()
}

/** Dark ink on light glass, or the other way round, over a page of this [brightness] (0..1); between the two it stays. */
internal fun wantsLightGlass(brightness: Float, now: Boolean): Boolean = when {
    brightness > 0.58f -> true
    brightness < 0.5f -> false
    else -> now
}

/** Height of the row of drops at the top, below the status bar; the first page starts under it. */
private val TopRow = 64.dp
private val Side = 13.dp

/** Everything made of glass over the page, in one layer: the bar in its drops, its menus, the lens and the floating bars. */
@Composable
internal fun ReaderGlass(
    state: ReaderGlassState,
    backdrop: Backdrop?,
    light: Boolean,
    /** The bars are wanted (a tap on the page hides them). */
    visible: Boolean,
    /** The page has just changed while the bars are hidden: its number shows for a moment. */
    showPage: Boolean,
    title: String,
    page: Int,
    numPages: Int,
    /** A file was chosen; false on the empty reader. */
    hasDocument: Boolean,
    documentLoaded: Boolean,
    enabled: Boolean,
    usable: Boolean,
    inkEnabled: Boolean,
    assistant: AiViewModel,
    pageAccess: PageAccess?,
    listening: Boolean,
    selection: SelectionMenuState?,
    actions: ReaderActions,
    onTopHeight: (Float) -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    listenBar: @Composable () -> Unit,
    showListenBar: Boolean,
    inkBar: @Composable () -> Unit,
    showInkBar: Boolean
) {
    val glass = rememberGlassDrops(light)
    val mode = state.mode
    val open = mode == ReaderMode.Assistant || mode == ReaderMode.Note
    val read = visible && (mode == ReaderMode.Read || mode == ReaderMode.Lens)
    val tucked = read && state.tuck.tucked && mode == ReaderMode.Read
    // The number of the page stays when the rest is swallowed, and comes back for a moment in full screen.
    val paged = documentLoaded && numPages > 0
    val small = paged && (tucked || !visible)

    val pill = glass.rememberDrop(exit = DropExit.Down)
    val spark = glass.rememberDrop(from = pill, exit = DropExit.Down, dense = if (open) 1f else 0f)
    val left = glass.rememberDrop(from = pill, exit = DropExit.Down)
    val back = glass.rememberDrop(exit = DropExit.Up)
    val more = glass.rememberDrop(exit = DropExit.Up, dense = if (mode == ReaderMode.More) 1f else 0f)
    val name = glass.rememberDrop(from = more, exit = DropExit.Up)
    val lens = glass.rememberDrop(from = left, dense = 1f)
    val listen = glass.rememberDrop(from = pill, exit = DropExit.Down, dense = 1f)
    val ink = glass.rememberDrop(from = pill, exit = DropExit.Down, dense = 1f)
    val chosen = glass.rememberDrop(dense = 1f)

    // The bar flows from one form into the next instead of jumping.
    LaunchedEffect(mode, tucked, visible) { glass.flow() }
    val output by assistant.output.collectAsStateWithLifecycle()
    val writing = output is AiOutput.Working
    LaunchedEffect(writing, mode) {
        glass.glow(spark, if (writing && mode == ReaderMode.Note) 1f else 0f)
        glass.glow(lens, if (writing && mode == ReaderMode.Lens) 0.6f else 0f)
    }

    val close = { state.mode = ReaderMode.Read }
    BackHandler(enabled = visible && mode != ReaderMode.Read, onBack = close)
    LaunchedEffect(visible, documentLoaded) { if (!visible || !documentLoaded) state.mode = ReaderMode.Read }

    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    LiquidGlassLayer(glass, backdrop, Modifier.fillMaxSize()) {
        if (mode == ReaderMode.More || open) {
            // A tap beside the menu closes it; the page does not see that tap.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } })
        }

        GlassSelectionMenu(glass, chosen, selection, topInset = if (visible) TopRow else 0.dp, onItem = actions.onSelectionItem)

        // --- the top: back, the name of the lecture, and the menu that pours out of ⋮
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val menuHeight = maxHeight - 150.dp
            Box(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { if (visible && mode != ReaderMode.More) onTopHeight(it.height.toFloat()) }
                    .windowInsetsPadding(bars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = Side)
                    .padding(top = 4.dp)
                    .heightIn(min = TopRow - 4.dp)
            ) {
                GlassDropButton(
                    glass, back, Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), actions.onBack,
                    Modifier.align(Alignment.TopStart), shown = visible && !tucked, size = 52.dp
                )
                GlassDrop(
                    glass, name,
                    Modifier.align(Alignment.TopCenter).padding(horizontal = 61.dp).widthIn(max = 520.dp).fillMaxWidth().height(52.dp),
                    shown = read && !tucked
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize().padding(start = 18.dp, end = 4.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = if (documentLoaded) 4.dp else 14.dp)
                        )
                        if (documentLoaded) {
                            DropIcon(
                                glass, name,
                                rememberVectorPainter(if (inkEnabled) Icons.Filled.Draw else Icons.Outlined.Draw),
                                stringResource(R.string.ink_toggle), actions.onDraw
                            )
                        }
                    }
                }
                GlassDrop(
                    glass, more,
                    Modifier.align(Alignment.TopEnd).then(if (mode == ReaderMode.More) Modifier.widthIn(max = 300.dp).fillMaxWidth() else Modifier.size(52.dp)),
                    shown = visible && !tucked && !open && documentLoaded,
                    radius = if (mode == ReaderMode.More) 32.dp else androidx.compose.ui.unit.Dp.Unspecified,
                    speed = if (mode == ReaderMode.More) 190f else 230f,
                    zeta = if (mode == ReaderMode.More) 0.8f else 0.62f
                ) {
                    if (mode == ReaderMode.More) {
                        Column(
                            Modifier
                                .heightIn(max = menuHeight)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(32.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(top = 52.dp, bottom = 12.dp)
                        ) { menu(close) }
                    }
                    // The dots stay where they are and close the menu again.
                    DropIcon(
                        glass, more, rememberVectorPainter(Icons.Default.MoreVert), TestTags.OVERFLOW_MENU,
                        { state.mode = if (mode == ReaderMode.More) ReaderMode.Read else ReaderMode.More },
                        Modifier.align(Alignment.TopEnd).size(52.dp)
                    )
                }
            }
        }

        if (mode == ReaderMode.Lens || lens.present) {
            TranslationLens(glass, lens, mode == ReaderMode.Lens && visible, output, actions, assistant, pageAccess)
        }

        // --- the bottom: the lens, the page, the AI
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(bars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .imePadding()
                .padding(Side)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (visible) 68.dp else 0.dp)
            ) {
                GlassDrop(glass, listen, Modifier.widthIn(max = 460.dp), shown = showListenBar && !open, radius = 28.dp) { listenBar() }
                GlassDrop(glass, ink, shown = showInkBar && !open, radius = 28.dp) { inkBar() }
            }
            Box(Modifier.align(Alignment.BottomCenter).widthIn(max = 460.dp).fillMaxWidth()) {
                GlassDrop(
                    glass, pill,
                    Modifier.align(Alignment.BottomCenter).then(
                        when {
                            small -> Modifier.size(150.dp, 38.dp)
                            // While the file opens the bar is one drop; the rest comes out of it with the pages.
                            hasDocument && !paged -> Modifier.size(56.dp)
                            else -> Modifier.padding(horizontal = 65.dp).fillMaxWidth().height(56.dp)
                        }
                    ),
                    shown = read || (!visible && showPage && paged)
                ) {
                    when {
                        small -> PageButton(glass, pill, stringResource(R.string.page_of_short, page, numPages), stringResource(R.string.reader_show_bar)) {
                            state.tuck.untuck()
                            if (!visible) actions.onShowBars()
                        }
                        paged -> PagePill(glass, pill, mode, page, numPages, enabled, actions)
                        else -> OpenPill(glass, pill, words = !hasDocument, usable, actions.onOpen)
                    }
                }
                GlassDropButton(
                    glass, left,
                    if (mode == ReaderMode.Lens) Icons.Default.Close else Icons.Outlined.Translate,
                    stringResource(if (mode == ReaderMode.Lens) R.string.lens_close else R.string.lens_open),
                    { state.mode = if (mode == ReaderMode.Lens) ReaderMode.Read else ReaderMode.Lens },
                    Modifier.align(Alignment.BottomStart),
                    shown = read && !tucked && paged,
                    enabled = enabled
                )
                GlassDrop(
                    glass, spark,
                    if (open) Modifier.align(Alignment.BottomCenter).fillMaxWidth() else Modifier.align(Alignment.BottomEnd).size(56.dp),
                    shown = (read && !tucked) || (visible && open),
                    radius = if (open) 38.dp else androidx.compose.ui.unit.Dp.Unspecified,
                    speed = if (open) 190f else 230f,
                    zeta = if (open) 0.8f else 0.62f
                ) {
                    when (mode) {
                        ReaderMode.Assistant -> AssistantMenu(
                            viewModel = assistant,
                            pageAccess = pageAccess,
                            listening = listening,
                            onNote = { state.mode = ReaderMode.Note },
                            onLens = { state.mode = ReaderMode.Lens },
                            onListen = { close(); actions.onListen() },
                            onAssistant = { review -> close(); actions.onAssistant(review) },
                            onClose = close
                        )
                        ReaderMode.Note -> AssistantNote(
                            viewModel = assistant,
                            pageAccess = pageAccess,
                            onAssistant = { close(); actions.onAssistant(false) },
                            onClose = { if (writing) assistant.stop(); close() }
                        )
                        else -> DropIcon(
                            glass, spark, rememberVectorPainter(Icons.Outlined.AutoAwesome), stringResource(R.string.ai_button_description),
                            { if (enabled && paged) state.mode = ReaderMode.Assistant else actions.onAssistant(false) },
                            Modifier.fillMaxSize(), enabled = usable
                        )
                    }
                }
            }
        }
    }
}

/** What the glass over the page can ask for. */
internal class ReaderActions(
    val onBack: () -> Unit,
    val onOpen: () -> Unit,
    val onPrevious: () -> Unit,
    val onNext: () -> Unit,
    val onJumpToPage: () -> Unit,
    val onDraw: () -> Unit,
    val onListen: () -> Unit,
    val onAssistant: (review: Boolean) -> Unit,
    val onShowBars: () -> Unit,
    val onSelectionItem: (SelectionMenuItem) -> Unit,
    /** The text of the page between two heights of the screen (px). */
    val textBetween: suspend (top: Float, bottom: Float) -> String
)

@Composable
private fun PagePill(
    glass: GlassDrops,
    pill: Drop,
    mode: ReaderMode,
    page: Int,
    numPages: Int,
    enabled: Boolean,
    actions: ReaderActions
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
        DropIcon(
            glass, pill, painterResource(R.drawable.ic_navigate_before_24dp), stringResource(R.string.action_previous),
            actions.onPrevious, enabled = enabled && page > 1
        )
        if (mode == ReaderMode.Lens) {
            Text(
                stringResource(R.string.lens_hint),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                modifier = Modifier.weight(1f)
            )
        } else {
            PageButton(
                glass, pill, stringResource(R.string.page_of, page, numPages), stringResource(R.string.action_jump_to_page),
                Modifier.weight(1f), enabled, actions.onJumpToPage
            )
        }
        DropIcon(
            glass, pill, painterResource(R.drawable.ic_navigate_next_24dp), stringResource(R.string.action_next),
            actions.onNext, enabled = enabled && page < numPages
        )
    }
}

@Composable
private fun PageButton(
    glass: GlassDrops,
    pill: Drop,
    text: String,
    action: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    PressDrop(glass, pill, interaction)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxSize().clickable(interaction, null, enabled, onClickLabel = action, role = Role.Button, onClick = onClick)
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/** No page is there yet: the pill opens a file. [words]: with its name written beside the picture. */
@Composable
private fun OpenPill(glass: GlassDrops, pill: Drop, words: Boolean, enabled: Boolean, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    PressDrop(glass, pill, interaction)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxSize().clickable(interaction, null, enabled, role = Role.Button, onClick = onOpen)
    ) {
        val name = stringResource(R.string.action_open)
        Icon(painterResource(R.drawable.ic_open_file_24dp), contentDescription = name)
        if (words) {
            Text(
                name,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.clearAndSetSemantics { }
            )
        }
    }
}

/**
 * The translation lens: a drop that slides over the page and shows, in the reader's language, what is written under it. It
 * reads when the finger lets go.
 */
@Composable
private fun BoxScope.TranslationLens(
    glass: GlassDrops,
    drop: Drop,
    shown: Boolean,
    output: AiOutput,
    actions: ReaderActions,
    assistant: AiViewModel,
    pageAccess: PageAccess?
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val height = 186.dp
    var top by remember { mutableFloatStateOf(with(density) { 150.dp.toPx() }) }
    var room by remember { mutableFloatStateOf(0f) }
    // Only what the lens itself asked for is shown in it.
    var asked by remember { mutableStateOf(false) }
    var empty by remember { mutableStateOf(false) }
    val heightPx = with(density) { height.toPx() }

    fun place(y: Float) { top = y.coerceIn(with(density) { 90.dp.toPx() }, (room - with(density) { 100.dp.toPx() } - heightPx).coerceAtLeast(with(density) { 90.dp.toPx() })) }
    fun read() {
        scope.launch {
            val text = actions.textBetween(top, top + heightPx)
            empty = text.isBlank()
            asked = !empty
            if (!empty) assistant.run(AiTask.TranslateSelection, pageAccess, text)
        }
    }
    LaunchedEffect(shown) { if (shown) read() }

    Box(Modifier.fillMaxSize().onSizeChanged { room = it.height.toFloat() }) {
        val up = stringResource(R.string.lens_up)
        val down = stringResource(R.string.lens_down)
        GlassDrop(
            glass, drop,
            Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, top.roundToInt()) }
                .padding(horizontal = 14.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .height(height),
            shown = shown,
            radius = 58.dp,
            speed = 260f
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .draggable(
                        rememberDraggableState { place(top + it) },
                        Orientation.Vertical,
                        onDragStopped = { read() }
                    )
                    .semantics {
                        paneTitle = up
                        customActions = listOf(
                            CustomAccessibilityAction(up) { place(top - heightPx); read(); true },
                            CustomAccessibilityAction(down) { place(top + heightPx); read(); true }
                        )
                    }
                    .padding(horizontal = 26.dp, vertical = 20.dp)
            ) {
                val failed = asked && output is AiOutput.Failure
                val words = when {
                    empty -> stringResource(R.string.lens_empty)
                    !asked -> ""
                    output is AiOutput.Working -> output.text
                    output is AiOutput.Answer -> output.text
                    output is AiOutput.Failure -> output.message
                    else -> ""
                }
                Text(
                    words,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = if (empty || failed) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
                if (failed) {
                    GlassAction(onClick = { actions.onAssistant(false) }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.ai_open_all))
                    }
                }
            }
        }
    }
}

/** Brightness (0..1) of what the pages on the screen show, or -1; read by [wantsLightGlass]. */
internal const val PAGE_BRIGHTNESS_JS = "(function(){var s=0,n=0,c=document.createElement('canvas');c.width=c.height=8;" +
    "var x=c.getContext('2d',{willReadFrequently:true});document.querySelectorAll('.page > canvas').forEach(function(v){" +
    "var r=v.getBoundingClientRect();if(!v.width||!v.height||r.bottom<0||r.top>innerHeight)return;x.drawImage(v,0,0,8,8);" +
    "var d=x.getImageData(0,0,8,8).data;for(var i=0;i<256;i+=4){s+=0.3*d[i]+0.59*d[i+1]+0.11*d[i+2];n++}});" +
    "return n?s/n/255:-1})()"

/** The text of the page between two heights of the screen (px), in reading order, a line per line. */
internal fun textBetweenJs(top: Float, bottom: Float): String =
    "(function(t,b){var k=devicePixelRatio,o=[],y=null;document.querySelectorAll('.textLayer span').forEach(function(s){" +
        "if(s.children.length||!s.textContent.trim())return;var r=s.getBoundingClientRect(),m=(r.top+r.bottom)/2*k;" +
        "if(r.width>0&&m>=t&&m<=b){if(y!==null&&Math.abs(m-y)>r.height*k*0.6)o.push('\\n');y=m;o.push(s.textContent,' ')}});" +
        "return o.join('').trim()})($top,$bottom)"

/** The answer of the page to [js], as WebView hands it over: JSON. */
internal suspend fun WebView.valueOf(js: String): String = suspendCancellableCoroutine { answer ->
    evaluateJavascript(js) { answer.resume(it.orEmpty()) }
}
