package app.grapheneos.pdfviewer.outline

import androidx.activity.compose.BackHandler
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.TestTags
import app.grapheneos.pdfviewer.ui.GlassBackdrop
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassChrome
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.rememberBackdrop
import app.grapheneos.pdfviewer.viewModel.PdfViewModel
import kotlinx.serialization.Serializable

@Serializable
data class OutlineLevel(val nodeId: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutlineScreen(
    pdfViewModel: PdfViewModel,
    docTitle: String,
    onPageSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val outlineStatus by pdfViewModel.outline.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        pdfViewModel.requestOutlineIfNotAvailable()
    }

    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()

    val currentNodeId = remember(currentEntry) {
        runCatching { currentEntry?.toRoute<OutlineLevel>()?.nodeId }.getOrNull() ?: -1
    }

    val loaded = outlineStatus as? PdfViewModel.OutlineStatus.Loaded
    val subtitle = when {
        currentNodeId == -1 -> docTitle
        else -> loaded?.lookup?.get(currentNodeId)?.title?.trim() ?: docTitle
    }

    BackHandler {
        if (!navController.popBackStack()) onDismiss()
    }

    val backdrop = rememberBackdrop()
    val density = LocalDensity.current
    var barHeight by remember { mutableStateOf(0.dp) }

    GlassBackdrop(
        backdrop = backdrop,
        overlay = {
            // The bar is glass over the chapters, which scroll under it blurred.
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.action_outline))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                modifier = Modifier
                    .onSizeChanged { barHeight = with(density) { it.height.toDp() } }
                    .glassChrome(backdrop, BarShape)
            )
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (val status = outlineStatus) {
                is PdfViewModel.OutlineStatus.Loaded -> {
                    if (status.outline.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(top = barHeight), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.outline_not_available))
                        }
                    } else {
                        NavHost(
                            navController = navController,
                            startDestination = OutlineLevel(nodeId = -1),
                            enterTransition = {
                                slideInHorizontally(initialOffsetX = { it })
                            },
                            exitTransition = {
                                slideOutHorizontally(targetOffsetX = { -it })
                            },
                            popEnterTransition = {
                                slideInHorizontally(initialOffsetX = { -it })
                            },
                            popExitTransition = {
                                slideOutHorizontally(targetOffsetX = { it })
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable<OutlineLevel> { entry ->
                                val level = entry.toRoute<OutlineLevel>()
                                val items = if (level.nodeId == -1) {
                                    status.outline
                                } else {
                                    status.lookup[level.nodeId]?.children.orEmpty()
                                }
                                OutlineLevelList(
                                    nodes = items,
                                    topPadding = barHeight,
                                    onItemClick = { onPageSelected(it.pageNumber) },
                                    onChildrenClick = {
                                        navController.navigate(OutlineLevel(it.id))
                                    }
                                )
                            }
                        }
                    }
                }
                is PdfViewModel.OutlineStatus.NoOutline -> {
                    Box(Modifier.fillMaxSize().padding(top = barHeight), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.outline_not_available))
                    }
                }
                else -> {
                    Box(Modifier.fillMaxSize().padding(top = barHeight), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

private val BarShape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)

@Composable
private fun OutlineLevelList(
    nodes: List<OutlineNode>,
    topPadding: Dp,
    onItemClick: (OutlineNode) -> Unit,
    onChildrenClick: (OutlineNode) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topPadding + 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(nodes, key = { it.id }) { node ->
            OutlineItem(
                node = node,
                onItemClick = { onItemClick(node) },
                onChildrenClick = { onChildrenClick(node) }
            )
        }
    }
}

@Composable
private fun OutlineItem(
    node: OutlineNode,
    onItemClick: () -> Unit,
    onChildrenClick: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glass(glassStyle(), shape, elevation = 8.dp)
            .clickable(onClick = onItemClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(TestTags.OUTLINE_ITEM),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = node.pageNumber.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (node.children.isNotEmpty()) {
            IconButton(onClick = onChildrenClick) {
                Icon(
                    painterResource(R.drawable.ic_navigate_next_24dp),
                    contentDescription = stringResource(R.string.outline_child_button_description)
                )
            }
        }
    }
}
