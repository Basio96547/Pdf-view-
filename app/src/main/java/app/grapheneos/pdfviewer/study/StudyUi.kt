package app.grapheneos.pdfviewer.study

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.CleaningServices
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassAlertDialog
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassDialog
import app.grapheneos.pdfviewer.ui.GlassField
import app.grapheneos.pdfviewer.ui.GlassScreen
import app.grapheneos.pdfviewer.ui.ScreenAction
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.pressScale
import app.grapheneos.pdfviewer.ui.writtenAs

/** An ink colour offered for the S Pen: [jsName] is what the viewer calls it, [label] what TalkBack says. */
data class InkColor(val jsName: String, val color: Color, @StringRes val label: Int)

val InkColors = listOf(
    InkColor("black", Color(0xFF1C1C1E), R.string.color_black),
    InkColor("blue", Color(0xFF1E5EFF), R.string.color_blue),
    InkColor("red", Color(0xFFE5322D), R.string.color_red),
    InkColor("green", Color(0xFF1F9D55), R.string.color_green),
    InkColor("yellow", Color(0xFFF5C400), R.string.color_yellow)
)

private fun HighlightColor.color() = Color(argb)

/** A round colour swatch, ringed in ink when chosen. */
@Composable
private fun Swatch(color: Color, selected: Boolean, name: String, onClick: () -> Unit) {
    val ink = glassStyle().ink
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .pressScale(interaction)
            .clickable(interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = name
                this.selected = selected
            }
    ) {
        Box(
            Modifier
                .size(30.dp)
                .border(if (selected) 2.5.dp else 1.dp, if (selected) ink else ink.copy(alpha = 0.2f), CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/** Note, colour and actions of one highlight. */
@Composable
fun HighlightDialog(
    highlight: Highlight,
    onSave: (note: String, color: HighlightColor) -> Unit,
    onDelete: () -> Unit,
    onMakeCard: (note: String) -> Unit,
    onDismiss: () -> Unit
) {
    var note by remember(highlight.id) { mutableStateOf(highlight.note) }
    var color by remember(highlight.id) { mutableStateOf(HighlightColor.of(highlight.color)) }
    GlassAlertDialog(
        onDismissRequest = { onSave(note, color) },
        title = { Text(stringResource(R.string.highlight_title, highlight.page)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "“${highlight.text}”",
                    style = MaterialTheme.typography.bodyMedium.writtenAs(highlight.text),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(color.color().copy(alpha = 0.22f))
                        .padding(10.dp)
                )
                Row {
                    for (option in HighlightColor.entries) {
                        Swatch(option.color().copy(alpha = 1f), option == color, stringResource(option.label)) { color = option }
                    }
                }
                GlassField(
                    note, { note = it }, stringResource(R.string.highlight_note_hint), Modifier.fillMaxWidth(),
                    minLines = 2, maxLines = 6
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = stringResource(R.string.highlight_make_card),
                        icon = Icons.Outlined.Style,
                        onClick = { onMakeCard(note) }
                    )
                    GlassButton(
                        text = stringResource(R.string.highlight_delete),
                        icon = Icons.Outlined.Delete,
                        onClick = onDelete
                    )
                }
            }
        },
        confirmButton = {
            GlassAction(onClick = { onSave(note, color) }, prominent = true) {
                Text(stringResource(R.string.action_save_short))
            }
        },
        dismissButton = {
            GlassAction(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** Every highlight, note and handwritten page of the lecture, by page. */
@Composable
fun NotesScreen(
    notes: DocNotes,
    onOpenPage: (Int) -> Unit,
    onEdit: (Highlight) -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    GlassDialog(onDismiss) { close ->
        val style = glassStyle()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        GlassScreen(
            title = stringResource(R.string.notes_title),
            subtitle = stringResource(R.string.notes_count, notes.highlights.size, notes.inkPages.size),
            onClose = close,
            action = ScreenAction(Icons.Outlined.Share, stringResource(R.string.notes_share), !notes.isEmpty, onShare)
        ) { top ->
            val byPage = notes.highlights.groupBy { it.page }.toSortedMap()
            val inkOnly = notes.inkPages.filter { it !in byPage.keys }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 14.dp, bottom = bottom + 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (byPage.isEmpty() && inkOnly.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.notes_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
                for ((page, items) in byPage) {
                    item(key = "page-$page") {
                        PageHeader(page, hasInk = page in notes.inkPages, onOpen = { onOpenPage(page) })
                    }
                    items(items.sortedBy { it.rects.firstOrNull()?.getOrNull(1)?.let { y -> -y } ?: 0f }, key = { it.id }) { h ->
                        GlassCard(
                            onClick = { onEdit(h) },
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row {
                                Box(
                                    Modifier
                                        .width(4.dp)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(HighlightColor.of(h.color).color().copy(alpha = 1f))
                                )
                                Column(Modifier.padding(start = 10.dp)) {
                                    Text(h.text, style = MaterialTheme.typography.bodyMedium.writtenAs(h.text), maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    if (h.note.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            h.note,
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold).writtenAs(h.note),
                                            color = style.ink
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                for (page in inkOnly) {
                    item(key = "ink-$page") { PageHeader(page, hasInk = true, onOpen = { onOpenPage(page) }) }
                }
            }
        }
    }
}

@Composable
private fun PageHeader(page: Int, hasInk: Boolean, onOpen: () -> Unit) {
    val style = glassStyle()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 48.dp)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            stringResource(R.string.page_short, page),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = style.ink
        )
        if (hasInk) {
            Icon(
                Icons.Outlined.Gesture,
                contentDescription = stringResource(R.string.notes_has_ink),
                tint = style.ink.copy(alpha = 0.7f),
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(18.dp)
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.notes_open_page),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** A tool button of the floating bars: a circle, filled with ink when chosen. */
@Composable
private fun ToolButton(icon: ImageVector, description: String, selected: Boolean, onClick: () -> Unit) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .pressScale(interaction)
            .padding(3.dp)
            .clip(CircleShape)
            .background(if (selected) style.ink else Color.Transparent)
            .clickable(interaction, indication = null, onClickLabel = description, role = Role.Button, onClick = onClick)
    ) {
        Icon(icon, contentDescription = description, tint = if (selected) (if (style.dark) Color.Black else Color.White) else style.ink)
    }
}

/**
 * What is on the drop while writing with the S Pen: pen, highlighter, eraser, colours, undo and
 * done. A finger still scrolls the page; the pen's side button erases.
 */
@Composable
fun InkBar(
    tool: String,
    color: String,
    onTool: (String) -> Unit,
    onColor: (String) -> Unit,
    onUndo: () -> Unit,
    onClearPage: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolButton(Icons.Outlined.Draw, stringResource(R.string.ink_pen), tool == "pen") { onTool("pen") }
            ToolButton(Icons.Outlined.BorderColor, stringResource(R.string.ink_highlighter), tool == "highlighter") { onTool("highlighter") }
            ToolButton(Icons.Outlined.CleaningServices, stringResource(R.string.ink_eraser), tool == "eraser") { onTool("eraser") }
            Spacer(Modifier.width(6.dp))
            ToolButton(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.ink_undo), false, onUndo)
            ToolButton(Icons.Outlined.Delete, stringResource(R.string.ink_clear_page), false, onClearPage)
            ToolButton(Icons.Default.Check, stringResource(R.string.ink_done), true, onDone)
        }
        if (tool != "eraser") {
            Row {
                for (ink in InkColors) {
                    Swatch(ink.color, ink.jsName == color, stringResource(ink.label)) { onColor(ink.jsName) }
                }
            }
        }
    }
}

/** What is on the drop of listen mode: page, voice, play / pause, page skip, speed, stop. */
@Composable
fun ListenBar(
    state: ListenState,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRate: (Float) -> Unit,
    onStop: () -> Unit,
    voiceMenu: @Composable (expanded: Boolean, onDismissRequest: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    var choosingVoice by remember { mutableStateOf(false) }
    val style = glassStyle()
    Column(modifier = modifier.padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.listen_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    if (state.pageCount > 0) stringResource(R.string.listen_page, state.page, state.pageCount)
                    else stringResource(R.string.listen_preparing),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                ToolButton(Icons.Outlined.RecordVoiceOver, stringResource(R.string.voice_choose), false) { choosingVoice = true }
                voiceMenu(choosingVoice) { choosingVoice = false }
            }
            ToolButton(Icons.Default.SkipPrevious, stringResource(R.string.listen_previous_page), false, onPrevious)
            ToolButton(
                if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                stringResource(if (state.playing) R.string.listen_pause else R.string.listen_play),
                true,
                onToggle
            )
            ToolButton(Icons.Default.SkipNext, stringResource(R.string.listen_next_page), false, onNext)
            ToolButton(Icons.Default.Close, stringResource(R.string.listen_stop), false, onStop)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (rate in ListenPlayer.RATES) {
                val selected = rate == state.rate
                Text(
                    "${if (rate % 1f == 0f) rate.toInt().toString() else rate.toString()}×",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                    color = if (selected) (if (style.dark) Color.Black else Color.White) else style.ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .selectable(selected, role = Role.RadioButton) { onRate(rate) }
                        .padding(vertical = 8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) style.ink else style.ink.copy(alpha = 0.08f))
                        .heightIn(min = 32.dp)
                        .wrapContentHeight()
                )
            }
        }
    }
}
