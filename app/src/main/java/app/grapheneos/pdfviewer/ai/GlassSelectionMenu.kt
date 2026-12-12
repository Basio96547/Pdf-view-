package app.grapheneos.pdfviewer.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.ui.floatingGlassStyle
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassStyle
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
 * Liquid-glass menu for a text selection: the assistant actions with icons, then the usual
 * copy / select all / share entries. Placed above the selection, or below it when there is no
 * room, and never under the top bar ([topInsetPx]).
 */
@Composable
fun GlassSelectionMenu(
    state: SelectionMenuState?,
    topInsetPx: Float,
    onItem: (SelectionMenuItem) -> Unit,
    modifier: Modifier = Modifier
) {
    // Keep the last menu during the exit animation.
    var last by remember { mutableStateOf<SelectionMenuState?>(null) }
    if (state != null) last = state
    val shown = last ?: return
    val visible = state != null && !state.hidden

    Layout(
        modifier = modifier,
        content = {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(140)) +
                    scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), initialScale = 0.85f),
                exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.92f)
            ) {
                MenuBody(shown, onItem)
            }
        }
    ) { measurables, constraints ->
        // Nothing is emitted once the exit animation has finished.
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
        val anchor = shown.anchor
        val x = (anchor.centerX() - placeable.width / 2)
            .coerceIn(margin, (width - margin - placeable.width).coerceAtLeast(margin))
        val above = anchor.top - gap - placeable.height
        val top = topInsetPx.toInt() + margin / 2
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
    val style = floatingGlassStyle()
    val shape = RoundedCornerShape(24.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .glass(style, shape, elevation = 18.dp)
            .clip(shape)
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
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                )
            }
            MenuEntry(item, first = index == 0, onClick = { onItem(item) })
        }
    }
}

@Composable
private fun MenuEntry(item: SelectionMenuItem, first: Boolean, onClick: () -> Unit) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    val action = item.action
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .pressScale(interaction, 0.9f)
            .clip(RoundedCornerShape(18.dp))
            .background(if (first) style.ink.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .height(56.dp)
            .padding(horizontal = 10.dp)
    ) {
        if (action != null) {
            Icon(
                action.icon(),
                contentDescription = null,
                tint = style.ink,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            item.title,
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = if (action != null) 3.dp else 0.dp)
        )
    }
}
