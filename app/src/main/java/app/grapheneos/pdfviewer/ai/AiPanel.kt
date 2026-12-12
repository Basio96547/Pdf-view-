package app.grapheneos.pdfviewer.ai

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grapheneos.pdfviewer.R

/**
 * Full-screen AI assistant. [pageAccess] is null on the home screen, where only model management,
 * free questions and flashcard review are available.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiPanel(
    viewModel: AiViewModel,
    pageAccess: PageAccess?,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var reviewing by rememberSaveable { mutableStateOf(false) }
            val dueCards by viewModel.dueCards.collectAsStateWithLifecycle()
            val notice by viewModel.notice.collectAsStateWithLifecycle()
            val context = LocalContext.current

            LaunchedEffect(notice) {
                notice?.let {
                    android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
                    viewModel.clearNotice()
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        Text(stringResource(if (reviewing) R.string.ai_review_title else R.string.ai_title))
                    },
                    actions = {
                        IconButton(onClick = {
                            if (reviewing) reviewing = false else onDismiss()
                        }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                        }
                    }
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (reviewing) {
                        ReviewView(due = dueCards, onRate = viewModel::rate)
                    } else {
                        ModelSection(viewModel)
                        ToolsSection(viewModel, pageAccess, dueCards.size, onReview = {
                            viewModel.refreshDeck()
                            reviewing = true
                        })
                        AskSection(viewModel, pageAccess)
                        OutputSection(viewModel, pageAccess)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun ModelSection(viewModel: AiViewModel) {
    val models by viewModel.models.collectAsStateWithLifecycle()
    val active by viewModel.activeModel.collectAsStateWithLifecycle()
    val state by viewModel.engineState.collectAsStateWithLifecycle()
    val progress by viewModel.installProgress.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.install(uri)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ai_section_model), style = MaterialTheme.typography.titleMedium)

            if (models.isEmpty()) {
                Text(stringResource(R.string.ai_no_model), style = MaterialTheme.typography.bodyMedium)
            } else {
                models.forEach { model ->
                    val isActive = model.name == active?.name
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = isActive,
                            onClick = { viewModel.selectModel(model) },
                            label = { Text(model.name, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.deleteModel(model) }) {
                            Text(stringResource(R.string.ai_model_delete))
                        }
                    }
                }
                val statusText = when (val s = state) {
                    EngineState.Unloaded -> stringResource(R.string.ai_model_not_loaded)
                    EngineState.Loading -> stringResource(R.string.ai_model_loading)
                    is EngineState.Ready -> stringResource(
                        if (s.supportsImages) R.string.ai_model_ready_images else R.string.ai_model_ready,
                        s.modelName
                    )
                    is EngineState.Error -> stringResource(R.string.ai_model_error, s.message)
                }
                Text(statusText, style = MaterialTheme.typography.bodyMedium)
                if (state == EngineState.Loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state is EngineState.Ready) {
                        OutlinedButton(onClick = viewModel::unloadModel) {
                            Text(stringResource(R.string.ai_model_unload))
                        }
                    } else {
                        Button(
                            onClick = viewModel::loadActiveModel,
                            enabled = state != EngineState.Loading && active != null
                        ) {
                            Text(stringResource(R.string.ai_model_load))
                        }
                    }
                }
            }

            val installing = progress
            if (installing != null) {
                if (installing >= 0f) {
                    Text(stringResource(R.string.ai_installing, (installing * 100).toInt()))
                    LinearProgressIndicator(progress = { installing }, modifier = Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.ai_installing_unknown))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            } else {
                FilledTonalButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text(
                        stringResource(
                            if (models.isEmpty()) R.string.ai_install_model else R.string.ai_install_another
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolsSection(
    viewModel: AiViewModel,
    pageAccess: PageAccess?,
    dueCount: Int,
    onReview: () -> Unit
) {
    val state by viewModel.engineState.collectAsStateWithLifecycle()
    val speaking by viewModel.speaking.collectAsStateWithLifecycle()
    val ready = state is EngineState.Ready
    val hasPage = pageAccess != null

    val whole by viewModel.wholeDocument.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasPage) {
            FilterChip(
                selected = whole,
                onClick = { viewModel.wholeDocument.value = !whole },
                label = {
                    Text(stringResource(if (whole) R.string.ai_scope_document else R.string.ai_scope_page))
                }
            )
            ToolRow(
                ToolSpec(R.string.ai_tool_explain, ready) { viewModel.run(AiTask.Explain, pageAccess) },
                ToolSpec(R.string.ai_tool_translate, ready) { viewModel.run(AiTask.Translate, pageAccess) }
            )
            ToolRow(
                ToolSpec(R.string.ai_tool_mindmap, ready) { viewModel.run(AiTask.MindMap, pageAccess) },
                ToolSpec(R.string.ai_tool_quiz, ready) { viewModel.run(AiTask.Quiz, pageAccess) }
            )
            ToolRow(
                ToolSpec(R.string.ai_tool_visual, ready) { viewModel.run(AiTask.Visual, pageAccess) },
                // OCR runs on the device without a model.
                ToolSpec(R.string.ai_tool_ocr, true) { viewModel.run(AiTask.ExtractText, pageAccess) }
            )
        }
        ToolRow(
            if (hasPage) {
                ToolSpec(
                    if (speaking) R.string.ai_tool_stop_reading else R.string.ai_tool_read,
                    true
                ) { pageAccess?.let { viewModel.readPageAloud(it) } }
            } else {
                null
            },
            ToolSpec(R.string.ai_tool_review, true, dueCount, onReview)
        )
    }
}

private class ToolSpec(
    val labelRes: Int,
    val enabled: Boolean,
    val count: Int? = null,
    val onClick: () -> Unit
)

@Composable
private fun ToolRow(first: ToolSpec?, second: ToolSpec?) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        listOf(first, second).forEach { spec ->
            if (spec == null) {
                Spacer(Modifier.weight(1f))
            } else {
                FilledTonalButton(
                    onClick = spec.onClick,
                    enabled = spec.enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    val label = if (spec.count != null) {
                        stringResource(spec.labelRes, spec.count)
                    } else {
                        stringResource(spec.labelRes)
                    }
                    Text(label, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun AskSection(viewModel: AiViewModel, pageAccess: PageAccess?) {
    val context = LocalContext.current
    val text by viewModel.askText.collectAsStateWithLifecycle()
    val listening by viewModel.listening.collectAsStateWithLifecycle()
    val state by viewModel.engineState.collectAsStateWithLifecycle()
    var arabic by rememberSaveable { mutableStateOf(true) }
    val languageTag = if (arabic) "ar-SA" else "en-US"

    val permissionDenied = stringResource(R.string.ai_stt_permission)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            viewModel.startDictation(languageTag)
        } else {
            viewModel.notify(permissionDenied)
        }
    }

    fun toggleDictation() {
        if (listening) {
            viewModel.stopDictation()
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.startDictation(languageTag)
        } else {
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { viewModel.askText.value = it },
            placeholder = { Text(stringResource(R.string.ai_ask_hint)) },
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::toggleDictation) {
                        Icon(
                            if (listening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = stringResource(
                                if (listening) R.string.ai_mic_stop else R.string.ai_mic_start
                            )
                        )
                    }
                    IconButton(
                        onClick = { viewModel.ask(pageAccess) },
                        enabled = state is EngineState.Ready && text.isNotBlank()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.ai_ask_send))
                    }
                }
            }
        )
        FilterChip(
            selected = arabic,
            onClick = { arabic = !arabic },
            label = {
                Text(stringResource(if (arabic) R.string.ai_lang_ar else R.string.ai_lang_en))
            }
        )
    }
}

@Composable
private fun OutputSection(viewModel: AiViewModel, pageAccess: PageAccess?) {
    val output by viewModel.output.collectAsStateWithLifecycle()
    val speaking by viewModel.speaking.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val onAction: (SelectionAction, String) -> Unit = { action, selected ->
        viewModel.onSelection(action, selected, pageAccess)
    }

    when (val out = output) {
        AiOutput.Idle -> {}
        is AiOutput.Working -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(out.titleRes), style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (out.text.isNotEmpty()) SelectableText(out.text, onAction)
            OutlinedButton(onClick = viewModel::stop) { Text(stringResource(R.string.ai_stop)) }
        }
        is AiOutput.Answer -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(out.titleRes), style = MaterialTheme.typography.titleMedium)
            out.note?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            SelectableText(out.text, onAction)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (speaking) viewModel.stopSpeaking() else viewModel.speak(out.text)
                }) {
                    Text(stringResource(if (speaking) R.string.ai_tool_stop_reading else R.string.ai_action_read))
                }
                OutlinedButton(onClick = { copyToClipboard(context, out.text) }) {
                    Text(stringResource(R.string.ai_action_copy))
                }
            }
        }
        is AiOutput.MindMapResult -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ai_tool_mindmap), style = MaterialTheme.typography.titleMedium)
            MindMapView(out.root)
        }
        is AiOutput.QuizResult -> QuizView(out.quiz, out.savedCards)
        is AiOutput.Failure -> Text(out.message, color = MaterialTheme.colorScheme.error)
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("AI", text))
}
