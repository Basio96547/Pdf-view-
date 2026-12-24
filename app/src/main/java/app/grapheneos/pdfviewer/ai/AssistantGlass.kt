package app.grapheneos.pdfviewer.ai

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.pressScale

/** What the ✨ drop over the page pours into: the eight tools and a question. */
@Composable
internal fun AssistantMenu(
    viewModel: AiViewModel,
    pageAccess: PageAccess?,
    listening: Boolean,
    onNote: () -> Unit,
    onLens: () -> Unit,
    onListen: () -> Unit,
    onAssistant: (review: Boolean) -> Unit,
    onClose: () -> Unit
) {
    // The short tools work on the page that is being read; the whole lecture is a choice of the full assistant.
    fun note(task: AiTask) { viewModel.wholeDocument.value = false; viewModel.run(task, pageAccess); onNote() }
    fun full(task: AiTask) { viewModel.wholeDocument.value = false; viewModel.run(task, pageAccess); onAssistant(false) }
    val tools = listOf(
        MenuTool(R.string.ai_short_explain, Icons.Outlined.Lightbulb) { note(AiTask.Explain) },
        MenuTool(R.string.ai_short_summary, Icons.Outlined.Summarize) { note(AiTask.Summarize) },
        MenuTool(R.string.ai_short_translate, Icons.Outlined.Translate, onLens),
        MenuTool(R.string.ai_short_mindmap, Icons.Outlined.AccountTree) { full(AiTask.MindMap) },
        MenuTool(R.string.ai_short_quiz, Icons.Outlined.Quiz) { full(AiTask.Quiz) },
        MenuTool(R.string.ai_short_review, Icons.Outlined.Style) { viewModel.refreshDeck(); onAssistant(true) },
        MenuTool(
            if (listening) R.string.ai_short_stop else R.string.ai_short_listen,
            if (listening) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
            onListen
        ),
        MenuTool(R.string.ai_short_images, Icons.Outlined.Image) { note(AiTask.Visual) }
    )
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 16.dp)) {
        PanelHeader(stringResource(R.string.ai_title), { onAssistant(false) }, onClose)
        for (row in tools.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                for (tool in row) ToolCell(tool, Modifier.weight(1f))
            }
        }
        AskRow(viewModel, onSend = { viewModel.wholeDocument.value = false; viewModel.ask(pageAccess); onNote() }, Modifier.padding(top = 12.dp))
    }
}

private class MenuTool(@StringRes val label: Int, val icon: ImageVector, val onClick: () -> Unit)

@Composable
private fun ToolCell(tool: MenuTool, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        modifier = modifier
            .height(92.dp)
            .pressScale(interaction)
            .clip(RoundedCornerShape(22.dp))
            .clickable(interaction, indication = null, role = Role.Button, onClick = tool.onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(CircleShape).background(LocalContentColor.current.copy(alpha = 0.08f))
        ) { Icon(tool.icon, contentDescription = null) }
        Text(
            stringResource(tool.label),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AskRow(viewModel: AiViewModel, onSend: () -> Unit, modifier: Modifier) {
    val text by viewModel.askText.collectAsStateWithLifecycle()
    val ink = LocalContentColor.current
    val send = { if (text.isNotBlank()) onSend() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.07f))
            .padding(start = 18.dp, end = 4.dp)
    ) {
        BasicTextField(
            value = text,
            onValueChange = { viewModel.askText.value = it },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
            cursorBrush = SolidColor(ink),
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(vertical = 14.dp)) {
                    if (text.isEmpty()) Text(
                        stringResource(R.string.ai_ask_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    field()
                }
            },
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = send, enabled = text.isNotBlank()) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.ai_ask_send))
        }
    }
}

/** The answer, written word by word into the drop it came out of; the light in the glass runs while the model writes. */
@Composable
internal fun AssistantNote(
    viewModel: AiViewModel,
    pageAccess: PageAccess?,
    onAssistant: () -> Unit,
    onClose: () -> Unit
) {
    val output by viewModel.output.collectAsStateWithLifecycle()
    val out = output
    val writing = out is AiOutput.Working
    // The height stays while the text grows, so the glass does not tremble with every word.
    Column(Modifier.fillMaxWidth().height(340.dp).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 16.dp)) {
        val title = when (out) {
            is AiOutput.Working -> out.titleRes
            is AiOutput.Answer -> out.titleRes
            else -> R.string.ai_title
        }
        PanelHeader(stringResource(title), onAssistant, onClose)
        val scroll = rememberScrollState()
        LaunchedEffect(scroll.maxValue) { if (writing) scroll.scrollTo(scroll.maxValue) }
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                // Said once, when the answer is finished.
                .semantics { if (!writing) liveRegion = LiveRegionMode.Polite }
        ) {
            when (out) {
                is AiOutput.Working -> Text(
                    out.text.ifEmpty { stringResource(R.string.ai_note_reading) },
                    style = MaterialTheme.typography.bodyLarge
                )
                is AiOutput.Answer -> {
                    out.note?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    SelectableText(out.text, { action, selected -> viewModel.onSelection(action, selected, pageAccess) })
                }
                is AiOutput.Failure -> {
                    Text(out.message, style = MaterialTheme.typography.bodyLarge)
                    GlassAction(onClick = onAssistant) { Text(stringResource(R.string.ai_open_all)) }
                }
                else -> Unit
            }
        }
        GlassAction(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (writing) R.string.ai_stop else R.string.ai_note_done))
        }
    }
}

/** Title of a panel over the page, with the way to the full assistant and out. */
@Composable
private fun PanelHeader(title: String, onAssistant: () -> Unit, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() }
        )
        IconButton(onClick = onAssistant) {
            Icon(Icons.Outlined.OpenInFull, contentDescription = stringResource(R.string.ai_open_all), modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
        }
    }
}
