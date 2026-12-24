package app.grapheneos.pdfviewer.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val BRANCH_COLORS = listOf(
    Color(0xFF3B7DD8), Color(0xFF2E9D6B), Color(0xFFD9822B), Color(0xFF8E5BD0),
    Color(0xFFC8372D), Color(0xFF1F9AA6)
)

/**
 * Draws a mind map as a left-to-right tree: the root on the left and its branches fanning out to
 * the right. The tree is always laid out left to right, also in Arabic, so the connecting lines
 * line up.
 */
@Composable
fun MindMapView(root: MindNode, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier = modifier.horizontalScroll(rememberScrollState())) {
            NodeWithChildren(root, depth = 0, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun NodeWithChildren(node: MindNode, depth: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        NodeBox(node.title, depth, color)
        if (node.children.isNotEmpty()) {
            Column {
                node.children.forEachIndexed { index, child ->
                    val branchColor = if (depth == 0) BRANCH_COLORS[index % BRANCH_COLORS.size] else color
                    BranchRow(
                        isFirst = index == 0,
                        isLast = index == node.children.lastIndex,
                        color = branchColor
                    ) {
                        NodeWithChildren(child, depth + 1, branchColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun BranchRow(
    isFirst: Boolean,
    isLast: Boolean,
    color: Color,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.drawBehind {
            val x = 8.dp.toPx()
            val centerY = size.height / 2
            val top = if (isFirst) centerY else 0f
            val bottom = if (isLast) centerY else size.height
            drawLine(color, Offset(x, top), Offset(x, bottom), strokeWidth = 2.dp.toPx())
            drawLine(color, Offset(x, centerY), Offset(size.width.coerceAtMost(x + 18.dp.toPx()), centerY), strokeWidth = 2.dp.toPx())
        }
    ) {
        Spacer(Modifier.width(26.dp))
        content()
    }
}

/** One idea: the branch colour is its edge, the words keep the ink of the glass. */
@Composable
private fun NodeBox(title: String, depth: Int, color: Color) {
    val ink = LocalContentColor.current
    val shape = RoundedCornerShape(16.dp)
    Text(
        text = title,
        style = if (depth == 0) {
            MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
        } else {
            MaterialTheme.typography.bodySmall
        },
        modifier = Modifier
            .padding(vertical = 4.dp)
            .widthIn(max = 220.dp)
            .clip(shape)
            .background(if (depth <= 1) color.copy(alpha = 0.16f) else ink.copy(alpha = 0.05f))
            .border(if (depth <= 1) 2.dp else 1.dp, color, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}
