package app.grapheneos.pdfviewer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R

/** A further button beside the name of a [GlassScreen]. */
class ScreenAction(val icon: ImageVector, val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

private val HeaderHeight = 52.dp

/**
 * A whole screen of the app: its name, [action] and the close button are drops of one live glass, and what [content] scrolls
 * goes by under them. [content] gets the room they take at the top; so does [bottom], which may add drops of its own.
 */
@Composable
fun GlassScreen(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: ScreenAction? = null,
    bottom: @Composable BoxScope.(glass: GlassDrops, top: Dp) -> Unit = { _, _ -> },
    content: @Composable BoxScope.(top: Dp) -> Unit
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val glass = rememberGlassDrops(lite = ink.luminance() < 0.5f)
    val name = glass.rememberDrop(exit = DropExit.Up, dense = 1f)
    val close = glass.rememberDrop(from = name)
    val extra = glass.rememberDrop(from = name)
    val backdrop = rememberBackdrop()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 4.dp + HeaderHeight
    GlassBackdrop(
        modifier = modifier,
        backdrop = backdrop,
        overlay = {
            LiquidGlassLayer(glass, backdrop, Modifier.fillMaxSize()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 13.dp, end = 13.dp, top = 4.dp)
                ) {
                    GlassDrop(glass, name, Modifier.weight(1f).height(HeaderHeight)) {
                        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 20.dp)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                            if (subtitle != null) {
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (action != null) {
                        GlassDropButton(glass, extra, action.icon, action.label, action.onClick, enabled = action.enabled, size = HeaderHeight)
                    }
                    GlassDropButton(glass, close, Icons.Filled.Close, stringResource(R.string.action_close), onClose, size = HeaderHeight)
                }
                bottom(glass, top)
            }
        }
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) { content(top) }
    }
}

/** A [GlassScreen] laid over the current one, with a column of content. It grows out of what was touched. */
@Composable
fun FullScreenPanel(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassDialog(onDismiss) { close ->
        GlassScreen(title, close) { top ->
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = 16.dp, end = 16.dp, top = top + 14.dp),
                content = content
            )
        }
    }
}
