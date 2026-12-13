package app.grapheneos.pdfviewer.library

import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.grapheneos.pdfviewer.search.DocHit
import app.grapheneos.pdfviewer.study.DocKey
import app.grapheneos.pdfviewer.study.Progress
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FolderOpen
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
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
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
import app.grapheneos.pdfviewer.ui.GlassBackdrop
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassIconButton
import app.grapheneos.pdfviewer.ui.GlassSegmented
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassChrome
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.pressScale
import app.grapheneos.pdfviewer.ui.rememberBackdrop
import java.text.DateFormat
import java.util.Date

/** An entry of the library's ⋯ menu. */
data class LibraryMenuItem(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/** The floating top bar: square under the status bar, rounded where it meets the list. */
private val ChromeShape = RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)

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
    val density = LocalDensity.current
    var chromeHeight by remember { mutableStateOf(0.dp) }
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    GlassBackdrop(
        backdrop = backdrop,
        overlay = {
            // Title, search and sort float as one glass bar; the files scroll under it, blurred.
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { chromeHeight = with(density) { it.height.toDp() } }
                    .glassChrome(backdrop, ChromeShape)
                    .statusBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Header(onOpenAi = onOpenAi, onPickFile = onPickFile, menuItems = menuItems)
                if (hasAccess) {
                    SearchField(
                        query = query,
                        onQueryChange = viewModel::setQuery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )
                    GlassSegmented(
                        options = listOf(
                            LibrarySort.Recent to stringResource(R.string.library_sort_recent),
                            LibrarySort.Name to stringResource(R.string.library_sort_name),
                            LibrarySort.Size to stringResource(R.string.library_sort_size)
                        ),
                        selected = sort,
                        onSelect = viewModel::setSort,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )
                }
            }
        }
    ) {
        if (!hasAccess) {
            PermissionPrompt(onRequestAccess, Modifier.padding(top = chromeHeight))
            return@GlassBackdrop
        }

        // Pull down to rescan the phone for PDFs.
        val refreshState = rememberPullToRefreshState()
        val refreshing = loading && files.isNotEmpty()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = viewModel::refresh,
            state = refreshState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = refreshState,
                    isRefreshing = refreshing,
                    color = glassStyle().ink,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = chromeHeight)
                )
            },
            modifier = Modifier.fillMaxSize()
        ) {
            val state = when {
                files.isNotEmpty() || shownHits.isNotEmpty() -> 0
                loading || !scanned -> 1
                totalCount > 0 -> 2
                else -> 3
            }
            Crossfade(targetState = state, animationSpec = tween(250), label = "library") { shown ->
                when (shown) {
                    0 -> FileList(
                        files = files,
                        hits = shownHits,
                        recent = shownRecent,
                        progress = progress,
                        indexing = indexing,
                        // Page 0: open where the user stopped last time.
                        onOpenRecent = { onOpenAtPage(it.uri, 0) },
                        onRemoveRecent = { viewModel.removeRecent(it.key) },
                        onClearRecent = viewModel::clearRecent,
                        onOpenHit = { hit, page ->
                            val uri = viewModel.fileForKey(hit.key)?.uri ?: hit.uri
                            if (uri != null) onOpenAtPage(uri, page)
                        },
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = chromeHeight + 10.dp,
                            bottom = bottomInset + 32.dp
                        ),
                        onOpenFile = onOpenFile
                    )
                    1 -> Box(Modifier.fillMaxSize().padding(top = chromeHeight), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = glassStyle().ink)
                    }
                    2 -> EmptyState(
                        title = stringResource(R.string.library_no_results, query.trim()),
                        message = null,
                        topPadding = chromeHeight
                    )
                    else -> EmptyState(
                        title = stringResource(R.string.library_empty_title),
                        message = stringResource(R.string.library_empty_message),
                        topPadding = chromeHeight
                    )
                }
            }
        }
    }
}

/** iOS style large title with round glass buttons. */
@Composable
private fun Header(
    onOpenAi: () -> Unit,
    onPickFile: () -> Unit,
    menuItems: List<LibraryMenuItem>
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
    ) {
        Image(
            painterResource(R.drawable.app_logo),
            contentDescription = null,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
        )
        Text(
            stringResource(R.string.library_title),
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        GlassIconButton(
            Icons.Outlined.AutoAwesome,
            contentDescription = stringResource(R.string.ai_button_description),
            onClick = onOpenAi
        )
        GlassIconButton(
            Icons.Default.FolderOpen,
            contentDescription = stringResource(R.string.action_open),
            onClick = onPickFile
        )
        if (menuItems.isNotEmpty()) {
            var open by remember { mutableStateOf(false) }
            Box {
                GlassIconButton(
                    Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.library_more),
                    onClick = { open = true }
                )
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = glassStyle().chromeSolid
                ) {
                    for (item in menuItems) {
                        DropdownMenuItem(
                            text = { Text(item.label) },
                            leadingIcon = { Icon(item.icon, contentDescription = null, tint = glassStyle().ink) },
                            onClick = {
                                open = false
                                item.onClick()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val style = glassStyle()
    TextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.library_search_hint)) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut()
            ) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        Icons.Default.Clear,
                        contentDescription = stringResource(R.string.library_clear_search)
                    )
                }
            }
        },
        shape = RoundedCornerShape(50),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = style.accent
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = modifier.glass(style, RoundedCornerShape(50), elevation = 8.dp)
    )
}

@Composable
private fun FileList(
    files: List<PdfFile>,
    hits: List<DocHit>,
    recent: List<RecentDoc>,
    progress: Map<String, Progress>,
    indexing: Pair<Int, Int>?,
    onOpenRecent: (RecentDoc) -> Unit,
    onRemoveRecent: (RecentDoc) -> Unit,
    onClearRecent: () -> Unit,
    onOpenHit: (DocHit, Int) -> Unit,
    contentPadding: PaddingValues,
    onOpenFile: (PdfFile) -> Unit
) {
    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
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
                    sidePadding = 16.dp,
                    modifier = Modifier.animateItem()
                )
            }
        }
        item(key = "count") {
            AnimatedContent(
                targetState = files.size,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
                label = "count",
                modifier = Modifier.padding(horizontal = 6.dp)
            ) { count ->
                val text = pluralStringResource(R.plurals.library_file_count, count, count) +
                    (indexing?.let { (done, total) -> " · " + stringResource(R.string.library_indexing, done, total) } ?: "")
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun EmptyState(title: String, message: String?, topPadding: Dp) {
    // A scrollable container so pull-to-refresh also works when the list is empty.
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item { EmptyStateContent(title, message, Modifier.fillParentMaxSize().padding(top = topPadding)) }
    }
}

@Composable
private fun EmptyStateContent(title: String, message: String?, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(32.dp)
    ) {
        Icon(
            Icons.Outlined.PictureAsPdf,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PermissionPrompt(onRequestAccess: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp)
    ) {
        Icon(
            Icons.Outlined.PictureAsPdf,
            contentDescription = null,
            tint = glassStyle().ink,
            modifier = Modifier.size(64.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.library_permission_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.library_permission_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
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
            Text(
                stringResource(R.string.library_recent_clear),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = style.ink,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(role = Role.Button, onClick = onClear)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = sidePadding, vertical = 4.dp),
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
                .pressScale(interaction, 0.97f)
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
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            shape = RoundedCornerShape(18.dp),
            containerColor = style.chromeSolid
        ) {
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenPage(page.page) }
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
                        style = MaterialTheme.typography.bodySmall,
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
