package app.grapheneos.pdfviewer.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.ui.Drop
import app.grapheneos.pdfviewer.ui.GlassDrop
import app.grapheneos.pdfviewer.ui.GlassDrops
import app.grapheneos.pdfviewer.ui.pressScale

private fun SelectionAction.icon(): ImageVector = when (this) {
    SelectionAction.Highlight -> Icons.Outlined.BorderColor
    SelectionAction.Note -> Icons.Outlined.EditNote
    SelectionAction.Summarize -> Icons.Outlined.Summarize
    SelectionAction.Explain -> Icons.Outlined.Lightbulb
    SelectionAction.ReadAloud -> Icons.AutoMirrored.Outlined.VolumeUp
    SelectionAction.Simplify -> Icons.Outlined.AutoFixHigh
    SelectionAction.Translate -> Icons.Outlined.Translate
}

/**
 * The menu of a text selection, a drop of the glass over the page: the assistant actions with icons, then the usual copy /
 * select all / share entries. Above the selection, or below it when there is no room, and never under the top row
 * ([topInset] below the status bar).
 */
@Composable
internal fun GlassSelectionMenu(
    glass: GlassDrops,
    drop: Drop,
    state: SelectionMenuState?,
    topInset: Dp,
    onItem: (SelectionMenuItem) -> Unit
) {
    // Keep the last menu while its drop leaves.
    var last by remember { mutableStateOf<SelectionMenuState?>(null) }
    if (state != null) last = state
    val menu = last ?: return
    val statusBar = WindowInsets.statusBars

    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            GlassDrop(glass, drop, shown = state != null && !state.hidden, radius = 30.dp, speed = 260f, zeta = 0.8f) {
                MenuBody(menu, onItem)
            }
        }
    ) { measurables, constraints ->
        // Nothing is there once the drop has left.
        if (measurables.isEmpty()) return@Layout layout(constraints.maxWidth, constraints.maxHeight) {}
        val margin = 12.dp.roundToPx()
        val gap = 10.dp.roundToPx()
        // Leave room for the selection handles when the menu goes below the selection.
        val handleRoom = 34.dp.roundToPx()
        val placeable = measurables.first().measure(
            constraints.copy(minWidth = 0, minHeight = 0, maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(0))
        )
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val anchor = menu.anchor
        val x = (anchor.centerX() - placeable.width / 2)
            .coerceIn(margin, (width - margin - placeable.width).coerceAtLeast(margin))
        val above = anchor.top - gap - placeable.height
        val top = statusBar.getTop(this) + topInset.roundToPx() + margin / 2
        val y = if (above >= top) {
            above
        } else {
            (anchor.bottom + handleRoom).coerceAtMost(height - placeable.height - margin)
        }.coerceAtLeast(top)
        layout(width, height) { placeable.place(x, y) }
    }
}

@Composable
private fun MenuBody(state: SelectionMenuState, onItem: (SelectionMenuItem) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(30.dp))
            .horizontalScroll(rememberScrollState())
            .padding(6.dp)
    ) {
        var dividerShown = false
        state.items.forEachIndexed { index, item ->
            val action = item.action
            if (action == null && !dividerShown && index > 0) {
                dividerShown = true
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .width(1.dp)
                        .height(36.dp)
                        .background(LocalContentColor.current.copy(alpha = 0.16f))
                )
            }
            MenuEntry(item, first = index == 0, onClick = { onItem(item) })
        }
    }
}

@Composable
private fun MenuEntry(item: SelectionMenuItem, first: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val action = item.action
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .pressScale(interaction)
            .clip(RoundedCornerShape(24.dp))
            .background(if (first) LocalContentColor.current.copy(alpha = 0.1f) else Color.Transparent)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .height(56.dp)
            .widthIn(min = 48.dp)
            .padding(horizontal = 10.dp)
    ) {
        if (action != null) Icon(action.icon(), contentDescription = null, modifier = Modifier.size(20.dp))
        Text(
            item.title,
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(top = if (action != null) 3.dp else 0.dp)
        )
    }
}
