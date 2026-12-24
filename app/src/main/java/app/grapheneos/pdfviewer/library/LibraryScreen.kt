package app.grapheneos.pdfviewer.library

import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.grapheneos.pdfviewer.search.DocHit
import app.grapheneos.pdfviewer.study.DocKey
import app.grapheneos.pdfviewer.study.Progress
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.Backdrop
import app.grapheneos.pdfviewer.ui.DropExit
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassBackdrop
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassDrop
import app.grapheneos.pdfviewer.ui.GlassDropButton
import app.grapheneos.pdfviewer.ui.GlassIconButton
import app.grapheneos.pdfviewer.ui.GlassMenu
import app.grapheneos.pdfviewer.ui.GlassSegmented
import app.grapheneos.pdfviewer.ui.GlassTuck
import app.grapheneos.pdfviewer.ui.LiquidGlass
import app.grapheneos.pdfviewer.ui.LiquidGlassLayer
import app.grapheneos.pdfviewer.ui.PressDrop
import app.grapheneos.pdfviewer.ui.SwitchRow
import app.grapheneos.pdfviewer.ui.floatingGlassStyle
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassFieldColors
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.pressScale
import app.grapheneos.pdfviewer.ui.rememberBackdrop
import app.grapheneos.pdfviewer.ui.rememberDrop
import app.grapheneos.pdfviewer.ui.rememberGlassDrops
import app.grapheneos.pdfviewer.ui.rememberTouchExploration
import app.grapheneos.pdfviewer.ui.writtenAs
import java.text.DateFormat
import java.util.Date

/** An entry of the library's ⋯ menu. */
data class LibraryMenuItem(val label: String, val icon: ImageVector, val onClick: () -> Unit)

private val Side = 16.dp

/** From the bottom edge to above the bar, with room to breathe. */
private val BarRoom = 96.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onOpenFile: (PdfFile) -> Unit,
    onPickFile: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenAtPage: (uri: Uri, page: Int) -> Unit = { _, _ -> },
    menuItems: List<LibraryMenuItem> = emptyList()
) {
    val files by viewModel.files.collectAsStateWithLifecycle()
    val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val scanned by viewModel.scanned.collectAsStateWithLifecycle()
    val hits by viewModel.contentHits.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val indexing by viewModel.indexing.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    // Search results inside PDFs open the library's copy of the file, which the app can read.
    val shownHits = if (query.isBlank()) emptyList() else hits
    // The recently opened row is for coming back to work; it steps aside while searching.
    val shownRecent = if (query.isBlank()) recent else emptyList()

    val backdrop = rememberBackdrop()
    val list = rememberLazyListState()
    val tuck = remember { GlassTuck() }
    val density = LocalDensity.current.density
    val follow = remember(density) { tuck.follow(density) { !list.canScrollBackward } }
    val touchExploration = rememberTouchExploration()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    GlassBackdrop(
        backdrop = backdrop,
        overlay = {
            LibraryBar(
                backdrop = backdrop,
                tuck = tuck,
                query = query.takeIf { hasAccess },
                onQueryChange = viewModel::setQuery,
                onPickFile = onPickFile,
                onOpenAi = onOpenAi
            )
        }
    ) {
        // Pull down to rescan the phone for PDFs.
        val refreshState = rememberPullToRefreshState()
        val refreshing = loading && files.isNotEmpty()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (hasAccess) viewModel.refresh() },
            state = refreshState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = refreshState,
                    isRefreshing = refreshing,
                    color = glassStyle().ink,
                    containerColor = floatingGlassStyle().fillTop,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = top)
                )
            },
            modifier = Modifier.fillMaxSize().then(if (touchExploration) Modifier else Modifier.nestedScroll(follow))
        ) {
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(start = Side, end = Side, top = top + 10.dp, bottom = bottom + BarRoom),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(key = "title") { Header(if (hasAccess) files.size else null, indexing, menuItems) }
                if (!hasAccess) {
                    item(key = "permission") { PermissionPrompt(onRequestAccess, Modifier.animateItem()) }
                    return@LazyColumn
                }
                item(key = "sort") {
                    GlassSegmented(
                        options = listOf(
                            LibrarySort.Recent to stringResource(R.string.library_sort_recent),
                            LibrarySort.Name to stringResource(R.string.library_sort_name),
                            LibrarySort.Size to stringResource(R.string.library_sort_size)
                        ),
                        selected = sort,
                        onSelect = viewModel::setSort,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                when {
                    files.isNotEmpty() || shownHits.isNotEmpty() -> fileItems(
                        files = files,
                        hits = shownHits,
                        recent = shownRecent,
                        progress = progress,
                        // Page 0: open where the user stopped last time.
                        onOpenRecent = { onOpenAtPage(it.uri, 0) },
                        onRemoveRecent = { viewModel.removeRecent(it.key) },
                        onClearRecent = viewModel::clearRecent,
                        onOpenHit = { hit, page ->
                            val uri = viewModel.fileForKey(hit.key)?.uri ?: hit.uri
                            if (uri != null) onOpenAtPage(uri, page)
                        },
                        onOpenFile = onOpenFile
                    )
                    loading || !scanned -> item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = glassStyle().ink)
                        }
                    }
                    totalCount > 0 -> item(key = "none") {
                        GlassNotice(stringResource(R.string.library_no_results, query.trim()), null, Modifier.animateItem())
                    }
                    else -> item(key = "empty") {
                        GlassNotice(
                            stringResource(R.string.library_empty_title),
                            stringResource(R.string.library_empty_message),
                            Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

/**
 * The bar at the bottom in its three drops: open a file, search, and the AI. Scrolling swallows it into a small pill with
 * the name of the screen; writing in the search spreads that drop over the whole width. [query] null: nothing to search.
 */
@Composable
private fun LibraryBar(
    backdrop: Backdrop,
    tuck: GlassTuck,
    query: String?,
    onQueryChange: (String) -> Unit,
    onPickFile: () -> Unit,
    onOpenAi: () -> Unit
) {
    val glass = rememberGlassDrops(lite = !glassStyle().dark)
    val pill = glass.rememberDrop(exit = DropExit.Down, dense = 0.75f)
    val add = glass.rememberDrop(from = pill, exit = DropExit.Down)
    val spark = glass.rememberDrop(from = pill, exit = DropExit.Down)
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val searching = query != null && (focused || query.isNotEmpty())
    val tucked = tuck.tucked && !searching
    LaunchedEffect(searching, tucked) { glass.flow() }
    BackHandler(enabled = searching) {
        focus.clearFocus()
        onQueryChange("")
    }
    LiquidGlassLayer(glass, backdrop, Modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(13.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
        ) {
            GlassDropButton(
                glass, add, Icons.Default.Add, stringResource(R.string.action_open), onPickFile,
                Modifier.align(Alignment.BottomStart), shown = !tucked && !searching
            )
            GlassDrop(
                glass, pill,
                Modifier.align(Alignment.BottomCenter).then(
                    when {
                        tucked -> Modifier.size(150.dp, 38.dp)
                        searching -> Modifier.fillMaxWidth().height(56.dp)
                        else -> Modifier.padding(horizontal = 65.dp).fillMaxWidth().height(56.dp)
                    }
                ),
                // Without files the two others stand alone, but they still need the pill to flow into when tucked.
                shown = query != null || tucked
            ) {
                when {
                    tucked -> {
                        val interaction = remember { MutableInteractionSource() }
                        PressDrop(glass, pill, interaction)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize().clickable(
                                interaction, indication = null, role = Role.Button,
                                onClickLabel = stringResource(R.string.reader_show_bar), onClick = tuck::untuck
                            )
                        ) {
                            Text(
                                stringResource(R.string.library_title),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                    query != null -> SearchField(query, searching, onQueryChange, Modifier.onFocusChanged { focused = it.isFocused })
                }
            }
            GlassDropButton(
                glass, spark, Icons.Outlined.AutoAwesome, stringResource(R.string.ai_button_description), onOpenAi,
                Modifier.align(Alignment.BottomEnd), shown = !tucked && !searching
            )
        }
    }
}

/** The name of the screen, how many files there are, and the menu. */
@Composable
private fun Header(count: Int?, indexing: Pair<Int, Int>?, menuItems: List<LibraryMenuItem>) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Image(
            painterResource(R.drawable.app_logo),
            contentDescription = null,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(13.dp))
        )
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.library_title),
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            if (count != null) {
                AnimatedContent(
                    targetState = count,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
                    label = "count"
                ) { files ->
                    Text(
                        text = pluralStringResource(R.plurals.library_file_count, files, files) +
                            (indexing?.let { (done, total) -> " · " + stringResource(R.string.library_indexing, done, total) } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        LibraryMenu(menuItems)
    }
}

/** ⋮: the study tools and settings of the app, and whether its glass is liquid. */
@Composable
private fun LibraryMenu(items: List<LibraryMenuItem>) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        GlassIconButton(
            Icons.Default.MoreVert,
            contentDescription = stringResource(R.string.library_more),
            onClick = { open = true }
        )
        GlassMenu(expanded = open, onDismissRequest = { open = false }) {
            for (item in items) {
                DropdownMenuItem(
                    text = { Text(item.label) },
                    leadingIcon = { Icon(item.icon, contentDescription = null, tint = glassStyle().ink) },
                    onClick = {
                        open = false
                        item.onClick()
                    }
                )
            }
            if (LiquidGlass.supported) {
                SwitchRow(
                    title = stringResource(R.string.liquid_glass),
                    hint = null,
                    checked = LiquidGlass.on,
                    onCheckedChange = { LiquidGlass.set(context, it) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

/** Written on the search drop. [wide]: it is being used, and has the room to say what it searches. */
@Composable
private fun SearchField(query: String, wide: Boolean, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    TextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = {
            Text(
                stringResource(if (wide) R.string.library_search_hint else R.string.library_search_short),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = LocalContentColor.current) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.library_clear_search), tint = LocalContentColor.current)
                }
            }
        },
        colors = glassFieldColors(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = modifier.fillMaxWidth()
    )
}

private fun LazyListScope.fileItems(
    files: List<PdfFile>,
    hits: List<DocHit>,
    recent: List<RecentDoc>,
    progress: Map<String, Progress>,
    onOpenRecent: (RecentDoc) -> Unit,
    onRemoveRecent: (RecentDoc) -> Unit,
    onClearRecent: () -> Unit,
    onOpenHit: (DocHit, Int) -> Unit,
    onOpenFile: (PdfFile) -> Unit
) {
    if (recent.isNotEmpty()) {
        item(key = "recent") {
            RecentSection(
                recent = recent,
                progress = progress,
                onOpen = onOpenRecent,
                onRemove = onRemoveRecent,
                onClear = onClearRecent,
                // The row scrolls from screen edge to screen edge, past the list's side padding.
                sidePadding = Side,
                modifier = Modifier.animateItem()
            )
        }
    }
    if (hits.isNotEmpty()) {
        item(key = "hits-title") {
            Text(
                stringResource(R.string.library_inside_files),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
        items(hits, key = { "hit-" + it.key }) { hit ->
            HitCard(hit, onOpenPage = { onOpenHit(hit, it) }, modifier = Modifier.animateItem())
        }
        if (files.isNotEmpty()) {
            item(key = "files-title") {
                Text(
                    stringResource(R.string.library_matching_names),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp)
                )
            }
        }
    }
    items(files, key = { it.id }) { file ->
        FileRow(
            file,
            progress = progress[DocKey.of(file.name, file.sizeBytes)],
            onClick = { onOpenFile(file) },
            modifier = Modifier.animateItem(
                fadeInSpec = tween(260),
                placementSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                fadeOutSpec = tween(160)
            )
        )
    }
}

@Composable
private fun FileRow(file: PdfFile, progress: Progress?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val size = Formatter.formatShortFileSize(context, file.sizeBytes)
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
        .format(Date(file.modifiedSeconds * 1000))

    val style = glassStyle()
    GlassCard(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A small clear-glass tile, the same for every file: no colour, just the ink icon.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(46.dp)
                    .glass(style, RoundedCornerShape(14.dp), elevation = 3.dp)
            ) {
                Icon(
                    Icons.Outlined.PictureAsPdf,
                    contentDescription = null,
                    tint = style.ink
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$size · $date",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (file.folder.isNotEmpty()) {
                    Text(
                        text = file.folder,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (progress != null && progress.pages > 0) {
                    ReadingBar(progress, Modifier.padding(top = 6.dp))
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
    }
}

/** The library has nothing to show, and says why on a pane of glass; [action] is what helps. */
@Composable
private fun GlassNotice(title: String, message: String?, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    GlassCard(modifier.fillMaxWidth().padding(top = 24.dp), shape = RoundedCornerShape(34.dp), contentPadding = PaddingValues(28.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, tint = glassStyle().ink, modifier = Modifier.size(56.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (message != null) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (action != null) {
                Spacer(Modifier.height(6.dp))
                action()
            }
        }
    }
}

@Composable
private fun PermissionPrompt(onRequestAccess: () -> Unit, modifier: Modifier = Modifier) {
    GlassNotice(
        stringResource(R.string.library_permission_title),
        stringResource(R.string.library_permission_message),
        modifier
    ) {
        GlassButton(
            text = stringResource(R.string.library_permission_button),
            onClick = onRequestAccess,
            prominent = true
        )
    }
}

/** How far the lecture has been read: a thin ink bar and "page 12 of 40". */
@Composable
private fun ReadingBar(progress: Progress, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        ProgressTrack(progress, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(
            if (progress.page >= progress.pages) {
                stringResource(R.string.library_progress_done)
            } else {
                stringResource(R.string.library_progress, progress.page, progress.pages)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** A thin ink bar filled as far as the document has been read. */
@Composable
private fun ProgressTrack(progress: Progress, modifier: Modifier = Modifier) {
    val style = glassStyle()
    Box(
        modifier
            .height(4.dp)
            .clip(RoundedCornerShape(50))
            .background(style.ink.copy(alpha = 0.12f))
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.fraction.coerceIn(0.02f, 1f))
                .clip(RoundedCornerShape(50))
                .background(style.ink.copy(alpha = 0.75f))
        )
    }
}

/** "Recently opened": the last documents opened, newest first, in a row that scrolls sideways. */
@Composable
private fun RecentSection(
    recent: List<RecentDoc>,
    progress: Map<String, Progress>,
    onOpen: (RecentDoc) -> Unit,
    onRemove: (RecentDoc) -> Unit,
    onClear: () -> Unit,
    sidePadding: Dp,
    modifier: Modifier = Modifier
) {
    val style = glassStyle()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp)
        ) {
            Icon(Icons.Outlined.History, contentDescription = null, tint = style.ink, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.library_recent_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp)
            )
            GlassAction(onClear) { Text(stringResource(R.string.library_recent_clear)) }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = sidePadding, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .bleed(sidePadding)
        ) {
            items(recent, key = { it.key }) { doc ->
                RecentCard(
                    doc,
                    progress = progress[doc.key],
                    onClick = { onOpen(doc) },
                    onRemove = { onRemove(doc) },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}

/** Widens the content by [amount] on each side, so it reaches past the parent's side padding. */
private fun Modifier.bleed(amount: Dp): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val extra = (amount * 2).roundToPx()
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra)
    )
    layout((placeable.width - extra).coerceIn(constraints.minWidth, constraints.maxWidth), placeable.height) {
        placeable.place(-extra / 2, 0)
    }
}

/** A recently opened document: tap to continue reading, long press to take it off the row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentCard(
    doc: RecentDoc,
    progress: Progress?,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    var menuOpen by remember { mutableStateOf(false) }
    val opened = DateUtils.getRelativeTimeSpanString(
        doc.opened,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE
    ).toString()

    Box(modifier) {
        Column(
            modifier = Modifier
                .width(156.dp)
                .pressScale(interaction)
                .glass(style, RoundedCornerShape(20.dp), elevation = 6.dp)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.library_recent_remove),
                    onLongClick = { menuOpen = true },
                    onClick = onClick
                )
                .padding(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .glass(style, RoundedCornerShape(12.dp), elevation = 2.dp)
            ) {
                Icon(
                    Icons.Outlined.PictureAsPdf,
                    contentDescription = null,
                    tint = style.ink,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = doc.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = opened,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // Always takes the same height, so every card in the row lines up.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .height(16.dp)
            ) {
                if (progress != null && progress.pages > 0) {
                    ProgressTrack(progress, Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (progress.page >= progress.pages) {
                            stringResource(R.string.library_progress_done)
                        } else {
                            stringResource(R.string.library_progress_short, progress.page, progress.pages)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
        GlassMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_recent_remove)) },
                leadingIcon = { Icon(Icons.Default.Close, contentDescription = null, tint = style.ink) },
                onClick = {
                    menuOpen = false
                    onRemove()
                }
            )
        }
    }
}

/** A lecture that contains the search words, with the pages where they appear. */
@Composable
private fun HitCard(hit: DocHit, onOpenPage: (Int) -> Unit, modifier: Modifier = Modifier) {
    val style = glassStyle()
    GlassCard(
        onClick = { onOpenPage(hit.pages.firstOrNull()?.page ?: 1) },
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, contentDescription = null, tint = style.ink, modifier = Modifier.size(18.dp))
                Text(
                    hit.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
                Text(
                    pluralStringResource(R.plurals.library_hit_pages, hit.matches, hit.matches),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            for (page in hit.pages) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { onOpenPage(page.page) }
                        .heightIn(min = 48.dp)
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.page_short, page.page),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = style.ink,
                        modifier = Modifier
                            .glass(style, RoundedCornerShape(8.dp), elevation = 1.dp)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                    val highlight = style.ink.copy(alpha = 0.14f)
                    Text(
                        buildAnnotatedString {
                            var at = 0
                            for (range in page.ranges) {
                                if (range.first < at || range.last >= page.snippet.length) continue
                                append(page.snippet.substring(at, range.first))
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = highlight)) {
                                    append(page.snippet.substring(range.first, range.last + 1))
                                }
                                at = range.last + 1
                            }
                            append(page.snippet.substring(at))
                        },
                        style = MaterialTheme.typography.bodySmall.writtenAs(page.snippet),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp)
                    )
                }
            }
        }
    }
}
