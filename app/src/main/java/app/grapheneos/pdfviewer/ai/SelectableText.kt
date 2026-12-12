package app.grapheneos.pdfviewer.ai

import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Text the user can select with the system handles. The selection menu offers the
 * [SelectionAction]s so that, for example, text read out of an image can be explained or translated.
 */
@Composable
fun SelectableText(
    text: String,
    onAction: (SelectionAction, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnAction by rememberUpdatedState(onAction)
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextView(context).apply {
                setTextIsSelectable(true)
                textSize = 16f
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                customSelectionActionModeCallback = object : ActionMode.Callback {
                    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                        SelectionAction.entries.forEachIndexed { index, action ->
                            // Marking text only makes sense on the document page.
                            if (action.readerOnly) return@forEachIndexed
                            // Low order values put the assistant actions first in the menu.
                            menu.add(Menu.NONE, MENU_BASE + index, index, action.labelRes)
                        }
                        return true
                    }

                    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

                    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                        val action = SelectionAction.entries.getOrNull(item.itemId - MENU_BASE)
                            ?: return false
                        val start = selectionStart.coerceAtLeast(0)
                        val end = selectionEnd.coerceAtLeast(0)
                        val full = this@apply.text.toString()
                        val from = minOf(start, end).coerceAtMost(full.length)
                        val to = maxOf(start, end).coerceAtMost(full.length)
                        val selected = full.substring(from, to)
                        mode.finish()
                        if (selected.isNotBlank()) currentOnAction(action, selected)
                        return true
                    }

                    override fun onDestroyActionMode(mode: ActionMode) {}
                }
            }
        },
        update = {
            it.setTextColor(color)
            if (it.text.toString() != text) it.text = text
        }
    )
}

private const val MENU_BASE = 0x4100
