package app.grapheneos.pdfviewer.ai

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.GlassBackdrop
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassIconButton
import app.grapheneos.pdfviewer.ui.GlassSegmented
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.pressScale

/**
 * Full-screen AI assistant. [pageAccess] is null on the home screen, where only model management,
 * free questions and flashcard review are available.
 */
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
        GlassBackdrop {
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

            // Sheet-like entrance: the content rises and fades in with a spring.
            val visible = remember { MutableTransitionState(false).apply { targetState = true } }
            AnimatedVisibility(
                visibleState = visible,
                enter = slideInVertically(
                    spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)
                ) { it / 6 } + fadeIn(tween(220))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
                    ) {
                        AnimatedContent(
                            targetState = reviewing,
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                            label = "title",
                            modifier = Modifier.weight(1f)
                        ) { isReviewing ->
                            Text(
                                stringResource(if (isReviewing) R.string.ai_review_title else R.string.ai_title),
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        GlassIconButton(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            onClick = { if (reviewing) reviewing = false else onDismiss() }
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AnimatedContent(
                            targetState = reviewing,
                            transitionSpec = {
                                (fadeIn(tween(220)) + scaleIn(initialScale = 0.96f)) togetherWith fadeOut(tween(120))
                            },
                            label = "page"
                        ) { isReviewing ->
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (isReviewing) {
                                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                                        ReviewView(due = dueCards, onRate = viewModel::rate)
                                    }
                                } else {
                                    ModelSection(viewModel)
                                    ToolsSection(viewModel, pageAccess, dueCards.size, onReview = {
                                        viewModel.refreshDeck()
                                        reviewing = true
                                    })
                                    AskSection(viewModel, pageAccess)
                                    OutputSection(viewModel, pageAccess)
                                }
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    )
}

@Composable
private fun ModelSection(viewModel: AiViewModel) {
    val models by viewModel.models.collectAsStateWithLifecycle()
    val active by viewModel.activeModel.collectAsStateWithLifecycle()
    val state by viewModel.engineState.collectAsStateWithLifecycle()
    val progress by viewModel.installProgress.collectAsStateWithLifecycle()
    val style = glassStyle()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.install(uri)
    }

    GlassCard(modifier = Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle(stringResource(R.string.ai_section_model))

            if (models.isEmpty()) {
                Text(
                    stringResource(R.string.ai_no_model),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                models.forEach { model ->
                    val isActive = model.name == active?.name
                    val interaction = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .pressScale(interaction, 0.98f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (isActive) style.selectedFill.copy(alpha = 0.6f) else Color.Transparent)
                            .clickable(interactionSource = interaction, indication = null) {
                                viewModel.selectModel(model)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            if (isActive) Icons.Outlined.CheckCircle else Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = if (isActive) style.accent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            model.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        )
                        TextButton(onClick = { viewModel.deleteModel(model) }) {
                            Text(stringResource(R.string.ai_model_delete), color = MaterialTheme.colorScheme.error)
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
                AnimatedContent(targetState = statusText, label = "status") { text ->
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state == EngineState.Loading) GlassProgress()

                if (state is EngineState.Ready) {
                    GlassButton(
                        text = stringResource(R.string.ai_model_unload),
                        onClick = viewModel::unloadModel,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    GlassButton(
                        text = stringResource(R.string.ai_model_load),
                        onClick = viewModel::loadActiveModel,
                        enabled = state != EngineState.Loading && active != null,
                        prominent = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            val installing = progress
            if (installing != null) {
                if (installing >= 0f) {
                    Text(stringResource(R.string.ai_installing, (installing * 100).toInt()))
                    GlassProgress(installing)
                } else {
                    Text(stringResource(R.string.ai_installing_unknown))
                    GlassProgress()
                }
            } else {
                GlassButton(
                    text = stringResource(
                        if (models.isEmpty()) R.string.ai_install_model else R.string.ai_install_another
                    ),
                    icon = Icons.Outlined.FileOpen,
                    onClick = { picker.launch(arrayOf("*/*")) },
                    prominent = models.isEmpty(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** Thin rounded progress bar in the accent colour. */
@Composable
private fun GlassProgress(progress: Float? = null) {
    val style = glassStyle()
    val modifier = Modifier
        .fillMaxWidth()
        .height(6.dp)
        .clip(RoundedCornerShape(50))
    if (progress == null) {
        LinearProgressIndicator(
            modifier = modifier,
            color = style.accent,
            trackColor = style.accent.copy(alpha = 0.15f),
            strokeCap = StrokeCap.Round
        )
    } else {
        LinearProgressIndicator(
            progress = { progress },
            modifier = modifier,
            color = style.accent,
            trackColor = style.accent.copy(alpha = 0.15f),
            strokeCap = StrokeCap.Round
        )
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
    val whole by viewModel.wholeDocument.collectAsStateWithLifecycle()
    val ready = state is EngineState.Ready
    val hasPage = pageAccess != null

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (hasPage) {
            GlassSegmented(
                options = listOf(
                    false to stringResource(R.string.ai_scope_page),
                    true to stringResource(R.string.ai_scope_document)
                ),
                selected = whole,
                onSelect = { viewModel.wholeDocument.value = it },
                modifier = Modifier.fillMaxWidth()
            )
            ToolRow(
                ToolSpec(R.string.ai_tool_explain, Icons.Outlined.Lightbulb, ready) {
                    viewModel.run(AiTask.Explain, pageAccess)
                },
                ToolSpec(R.string.ai_tool_translate, Icons.Outlined.Translate, ready) {
                    viewModel.run(AiTask.Translate, pageAccess)
                }
            )
            ToolRow(
                ToolSpec(R.string.ai_tool_mindmap, Icons.Outlined.AccountTree, ready) {
                    viewModel.run(AiTask.MindMap, pageAccess)
                },
                ToolSpec(R.string.ai_tool_quiz, Icons.Outlined.Quiz, ready) {
                    viewModel.run(AiTask.Quiz, pageAccess)
                }
            )
            ToolRow(
                ToolSpec(R.string.ai_tool_visual, Icons.Outlined.Image, ready) {
                    viewModel.run(AiTask.Visual, pageAccess)
                },
                // OCR runs on the device without a model.
                ToolSpec(R.string.ai_tool_ocr, Icons.Outlined.DocumentScanner, true) {
                    viewModel.run(AiTask.ExtractText, pageAccess)
                }
            )
        }
        ToolRow(
            if (hasPage) {
                ToolSpec(
                    if (speaking) R.string.ai_tool_stop_reading else R.string.ai_tool_read,
                    if (speaking) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
                    true
                ) { pageAccess?.let { viewModel.readPageAloud(it) } }
            } else {
                null
            },
            ToolSpec(R.string.ai_tool_review, Icons.Outlined.Style, true, dueCount, onReview)
        )
    }
}

private class ToolSpec(
    val labelRes: Int,
    val icon: ImageVector,
    val enabled: Boolean,
    val count: Int? = null,
    val onClick: () -> Unit
)

@Composable
private fun ToolRow(first: ToolSpec?, second: ToolSpec?) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        listOf(first, second).forEach { spec ->
            if (spec == null) {
                Spacer(Modifier.weight(1f))
            } else {
                ToolTile(spec, Modifier.weight(1f))
            }
        }
    }
}

/** Glass tile with an icon bubble and a label, like iOS control centre tiles. */
@Composable
private fun ToolTile(spec: ToolSpec, modifier: Modifier = Modifier) {
    val style = glassStyle()
    val label = if (spec.count != null) {
        stringResource(spec.labelRes, spec.count)
    } else {
        stringResource(spec.labelRes)
    }
    GlassCard(
        onClick = if (spec.enabled) spec.onClick else null,
        shape = RoundedCornerShape(22.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        modifier = modifier.height(64.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(style.accent.copy(alpha = if (spec.enabled) 0.16f else 0.06f))
            ) {
                Icon(
                    spec.icon,
                    contentDescription = null,
                    tint = style.accent.copy(alpha = if (spec.enabled) 1f else 0.4f),
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (spec.enabled) 1f else 0.4f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp)
            )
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
    val style = glassStyle()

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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextField(
            value = text,
            onValueChange = { viewModel.askText.value = it },
            placeholder = { Text(stringResource(R.string.ai_ask_hint)) },
            shape = RoundedCornerShape(26.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = style.accent
            ),
            modifier = Modifier
                .fillMaxWidth()
                .glass(style, RoundedCornerShape(26.dp), elevation = 8.dp),
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::toggleDictation) {
                        Icon(
                            if (listening) Icons.Default.MicOff else Icons.Default.Mic,
                            tint = if (listening) MaterialTheme.colorScheme.error else style.accent,
                            contentDescription = stringResource(
                                if (listening) R.string.ai_mic_stop else R.string.ai_mic_start
                            )
                        )
                    }
                    val canSend = state is EngineState.Ready && text.isNotBlank()
                    IconButton(onClick = { viewModel.ask(pageAccess) }, enabled = canSend) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (canSend) style.accent else style.accent.copy(alpha = 0.25f))
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                tint = Color.White,
                                contentDescription = stringResource(R.string.ai_ask_send),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        )
        GlassSegmented(
            options = listOf(
                true to stringResource(R.string.ai_lang_ar),
                false to stringResource(R.string.ai_lang_en)
            ),
            selected = arabic,
            onSelect = { arabic = it },
            modifier = Modifier.fillMaxWidth()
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

    // Animate between kinds of output (working → answer, map, quiz...), not on every streamed word.
    AnimatedContent(
        targetState = output,
        contentKey = { it::class },
        transitionSpec = {
            (fadeIn(tween(260)) + slideInVertically(spring(dampingRatio = 0.85f)) { it / 10 }) togetherWith
                fadeOut(tween(120))
        },
        label = "output"
    ) { out ->
        when (out) {
            AiOutput.Idle -> Spacer(Modifier.height(1.dp))
            is AiOutput.Working -> GlassCard(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle(stringResource(out.titleRes))
                    GlassProgress()
                    if (out.text.isNotEmpty()) SelectableText(out.text, onAction)
                    GlassButton(
                        text = stringResource(R.string.ai_stop),
                        icon = Icons.Outlined.StopCircle,
                        onClick = viewModel::stop
                    )
                }
            }
            is AiOutput.Answer -> GlassCard(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle(stringResource(out.titleRes))
                    out.note?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SelectableText(out.text, onAction)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(
                            text = stringResource(if (speaking) R.string.ai_tool_stop_reading else R.string.ai_action_read),
                            icon = if (speaking) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
                            onClick = { if (speaking) viewModel.stopSpeaking() else viewModel.speak(out.text) }
                        )
                        GlassButton(
                            text = stringResource(R.string.ai_action_copy),
                            icon = Icons.Outlined.ContentCopy,
                            onClick = { copyToClipboard(context, out.text) }
                        )
                    }
                }
            }
            is AiOutput.MindMapResult -> GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle(stringResource(R.string.ai_tool_mindmap))
                    MindMapView(out.root)
                }
            }
            is AiOutput.QuizResult -> GlassCard(modifier = Modifier.fillMaxWidth()) {
                QuizView(out.quiz, out.savedCards)
            }
            is AiOutput.Failure -> GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(out.message, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("AI", text))
}
