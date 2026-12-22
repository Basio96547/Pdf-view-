package app.grapheneos.pdfviewer.ai

import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.BookmarkAdd
import app.grapheneos.pdfviewer.study.AnswerStore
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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.Backdrop
import app.grapheneos.pdfviewer.ui.GlassBackdrop
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassIconButton
import app.grapheneos.pdfviewer.ui.GlassSegmented
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassChrome
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.pressScale
import app.grapheneos.pdfviewer.ui.rememberBackdrop

/**
 * Full-screen AI assistant. [pageAccess] is null on the home screen, where only model management,
 * free questions and flashcard review are available.
 *
 * Layout, top to bottom: title, a one-line model pill (expands to manage models), page/whole scope,
 * tools in three small groups, the result, and the question bar pinned to the bottom.
 */
@Composable
fun AiPanel(
    viewModel: AiViewModel,
    pageAccess: PageAccess?,
    onDismiss: () -> Unit,
    startReviewing: Boolean = false
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        var reviewing by rememberSaveable { mutableStateOf(startReviewing) }
        val dueCards by viewModel.dueCards.collectAsStateWithLifecycle()
        val notice by viewModel.notice.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val density = LocalDensity.current
        val backdrop = rememberBackdrop()
        var headerHeight by remember { mutableStateOf(0.dp) }
        var askHeight by remember { mutableStateOf(0.dp) }

        LaunchedEffect(notice) {
            notice?.let {
                android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
                viewModel.clearNotice()
            }
        }

        // Sheet-like entrance: the content rises and fades in with a spring, the bars fade in.
        val visible = remember { MutableTransitionState(false).apply { targetState = true } }
        GlassBackdrop(
            backdrop = backdrop,
            overlay = {
                AnimatedVisibility(visibleState = visible, enter = fadeIn(tween(260))) {
                    Box(Modifier.fillMaxSize().imePadding()) {
                        // Title bar: glass over the scrolling tools, which show through blurred.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
                                .glassChrome(backdrop, HeaderShape)
                                .statusBarsPadding()
                                .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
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
                        AnimatedVisibility(
                            visible = !reviewing,
                            enter = fadeIn() + slideInVertically { it / 2 },
                            exit = fadeOut() + slideOutVertically { it / 2 },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .onSizeChanged { askHeight = with(density) { it.height.toDp() } }
                        ) {
                            AskBar(
                                viewModel,
                                pageAccess,
                                backdrop,
                                Modifier
                                    .navigationBarsPadding()
                                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp)
                            )
                        }
                    }
                }
            }
        ) {
            AnimatedVisibility(
                visibleState = visible,
                enter = slideInVertically(
                    spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)
                ) { it / 6 } + fadeIn(tween(220))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = headerHeight + 12.dp,
                            bottom = (if (reviewing) 0.dp else askHeight) + 16.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AnimatedContent(
                        targetState = reviewing,
                        transitionSpec = {
                            (fadeIn(tween(220)) + scaleIn(initialScale = 0.96f)) togetherWith fadeOut(tween(120))
                        },
                        label = "page"
                    ) { isReviewing ->
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (isReviewing) {
                                GlassCard(modifier = Modifier.fillMaxWidth()) {
                                    ReviewView(due = dueCards, onRate = viewModel::rate)
                                }
                            } else {
                                ModelPill(viewModel)
                                ToolsSection(viewModel, pageAccess, dueCards.size, onReview = {
                                    viewModel.refreshDeck()
                                    reviewing = true
                                })
                                OutputSection(viewModel, pageAccess)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val HeaderShape = RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    )
}

/**
 * One line that says whether the assistant is ready, with a single obvious action (load / install).
 * Tapping it opens the full model list.
 */
@Composable
private fun ModelPill(viewModel: AiViewModel) {
    val models by viewModel.models.collectAsStateWithLifecycle()
    val active by viewModel.activeModel.collectAsStateWithLifecycle()
    val state by viewModel.engineState.collectAsStateWithLifecycle()
    val progress by viewModel.installProgress.collectAsStateWithLifecycle()
    val speechModel by viewModel.speechModel.collectAsStateWithLifecycle()
    val voice by viewModel.voice.collectAsStateWithLifecycle()
    val autoTashkeel by viewModel.autoTashkeel.collectAsStateWithLifecycle()
    val usePhoneVoice by viewModel.usePhoneVoice.collectAsStateWithLifecycle()
    val useGpu by viewModel.useGpu.collectAsStateWithLifecycle()
    val gpuLimit by viewModel.gpuLimit.collectAsStateWithLifecycle()
    val sleepEnabled by viewModel.sleepEnabled.collectAsStateWithLifecycle()
    val contextSetting by viewModel.contextSetting.collectAsStateWithLifecycle()
    val loadProgress by viewModel.loadProgress.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val style = glassStyle()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.install(uri)
    }

    // Status without colour: a solid dot when ready, a breathing one while loading, a ring otherwise.
    val breathing by rememberInfiniteTransition(label = "status").animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "breath"
    )
    val dotAlpha = when (state) {
        is EngineState.Ready -> 1f
        EngineState.Loading -> breathing
        else -> 0f
    }
    val statusText = if (models.isEmpty()) stringResource(R.string.ai_model_none_short) else when (val s = state) {
        EngineState.Unloaded -> active?.name ?: stringResource(R.string.ai_model_not_loaded)
        EngineState.Loading -> stringResource(R.string.ai_model_loading)
        is EngineState.Ready -> stringResource(
            if (s.supportsImages) R.string.ai_model_ready_images else R.string.ai_model_ready,
            s.modelName
        ) + " · " + stringResource(
            when {
                s.asleep -> R.string.ai_asleep
                s.gpu != null -> R.string.ai_on_gpu
                else -> R.string.ai_on_cpu
            }
        )
        is EngineState.Error -> stringResource(R.string.ai_model_error, s.message)
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        shape = RoundedCornerShape(24.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val rowInteraction = remember { MutableInteractionSource() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(interactionSource = rowInteraction, indication = null) { expanded = !expanded }
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, style.ink.copy(alpha = 0.7f), CircleShape)
                        .background(style.ink.copy(alpha = dotAlpha))
                )
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                )
                // The one action that matters right now, so most people never need to expand.
                when {
                    progress != null -> Unit
                    models.isEmpty() -> GlassButton(
                        text = stringResource(R.string.ai_install_model),
                        icon = Icons.Outlined.FileOpen,
                        onClick = { picker.launch(arrayOf("*/*")) },
                        prominent = true
                    )
                    state == EngineState.Unloaded || state is EngineState.Error -> GlassButton(
                        text = stringResource(R.string.ai_model_load),
                        onClick = viewModel::loadActiveModel,
                        enabled = active != null,
                        prominent = true
                    )
                    else -> Unit
                }
                val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = stringResource(R.string.ai_model_manage),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp).rotate(rotation)
                )
            }

            if (state == EngineState.Loading) {
                val loaded by animateFloatAsState(loadProgress ?: 0f, label = "load")
                GlassProgress(if (loadProgress == null) null else loaded)
            }
            progress?.let { installing ->
                if (installing >= 0f) {
                    Text(stringResource(R.string.ai_installing, (installing * 100).toInt()))
                    GlassProgress(installing)
                } else {
                    Text(stringResource(R.string.ai_installing_unknown))
                    GlassProgress()
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                .padding(horizontal = 10.dp, vertical = 4.dp)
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
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                            )
                            IconButton(onClick = { viewModel.deleteModel(model) }) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.ai_model_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (models.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.ai_use_gpu), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    (state as? EngineState.Ready)?.gpu
                                        ?.let { stringResource(R.string.ai_use_gpu_running, it) }
                                        ?: stringResource(R.string.ai_use_gpu_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = useGpu,
                                onCheckedChange = viewModel::setUseGpu,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = if (style.dark) Color.Black else Color.White,
                                    checkedTrackColor = style.ink
                                )
                            )
                        }
                        if (useGpu) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                            ) {
                                Text(stringResource(R.string.ai_gpu_limit), style = MaterialTheme.typography.bodyMedium)
                                GlassSegmented(
                                    options = AiEngine.GPU_LIMITS.map { it to "$it%" },
                                    selected = gpuLimit,
                                    onSelect = viewModel::setGpuLimit,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    stringResource(R.string.ai_gpu_limit_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (models.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.ai_sleep), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    stringResource(R.string.ai_sleep_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = sleepEnabled,
                                onCheckedChange = viewModel::setSleepEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = if (style.dark) Color.Black else Color.White,
                                    checkedTrackColor = style.ink
                                )
                            )
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                        ) {
                            Text(stringResource(R.string.ai_context), style = MaterialTheme.typography.bodyMedium)
                            GlassSegmented(
                                options = AiEngine.CONTEXT_CHOICES.map { it to "${it / 1024}K" },
                                selected = contextSetting,
                                onSelect = viewModel::setContextSetting,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val actual = (state as? EngineState.Ready)?.contextTokens
                            Text(
                                if (actual != null && actual < contextSetting && (state as? EngineState.Ready)?.asleep == false) {
                                    stringResource(R.string.ai_context_reduced, "${actual / 1024}K")
                                } else {
                                    stringResource(R.string.ai_context_hint)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    speechModel?.let { speech ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                Icons.Default.Mic,
                                contentDescription = null,
                                tint = style.accent
                            )
                            Text(
                                stringResource(R.string.ai_speech_model, speech.name),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                            )
                            IconButton(onClick = viewModel::deleteSpeechModel) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.ai_model_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    voice?.let { installed ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                Icons.Outlined.RecordVoiceOver,
                                contentDescription = null,
                                tint = style.accent
                            )
                            Text(
                                stringResource(R.string.ai_voice_model, installed.name),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                            )
                            IconButton(onClick = viewModel::previewVoice) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.VolumeUp,
                                    contentDescription = stringResource(R.string.ai_voice_preview),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = viewModel::deleteVoice) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.ai_model_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(start = 44.dp, end = 10.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.ai_phone_voice), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    stringResource(R.string.ai_phone_voice_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = usePhoneVoice, onCheckedChange = viewModel::setUsePhoneVoice)
                        }
                        if (installed.isArabic && !usePhoneVoice) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(start = 44.dp, end = 10.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.ai_auto_tashkeel), style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        stringResource(
                                            if (state is EngineState.Ready) R.string.ai_auto_tashkeel_hint
                                            else R.string.ai_auto_tashkeel_needs_model
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = autoTashkeel,
                                    onCheckedChange = viewModel::setAutoTashkeel,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = if (style.dark) Color.Black else Color.White,
                                        checkedTrackColor = style.ink
                                    )
                                )
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.ai_model_types),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        if (state is EngineState.Ready) {
                            GlassButton(
                                text = stringResource(R.string.ai_model_unload),
                                onClick = viewModel::unloadModel,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        GlassButton(
                            text = stringResource(
                                if (models.isEmpty()) R.string.ai_install_model else R.string.ai_install_another
                            ),
                            icon = Icons.Outlined.FileOpen,
                            onClick = { picker.launch(arrayOf("*/*")) },
                            enabled = progress == null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/** Thin rounded progress bar in the ink colour. */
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
    val review = ToolSpec(R.string.ai_short_review, Icons.Outlined.Style, true, dueCount, onReview)

    if (pageAccess == null) {
        // Home screen: nothing to read, only the flashcard deck.
        ToolGroup(R.string.ai_group_study, listOf(review))
        return
    }

    fun run(task: AiTask) = viewModel.run(task, pageAccess)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassSegmented(
            options = listOf(
                false to stringResource(R.string.ai_scope_page),
                true to stringResource(R.string.ai_scope_document)
            ),
            selected = whole,
            onSelect = { viewModel.wholeDocument.value = it },
            modifier = Modifier.fillMaxWidth()
        )
        ToolGroup(
            R.string.ai_group_understand,
            listOf(
                ToolSpec(R.string.ai_short_explain, Icons.Outlined.Lightbulb, ready) { run(AiTask.Explain) },
                ToolSpec(R.string.ai_short_summary, Icons.Outlined.Summarize, ready) { run(AiTask.Summarize) },
                ToolSpec(R.string.ai_short_translate, Icons.Outlined.Translate, ready) { run(AiTask.Translate) }
            )
        )
        ToolGroup(
            R.string.ai_group_study,
            listOf(
                ToolSpec(R.string.ai_short_mindmap, Icons.Outlined.AccountTree, ready) { run(AiTask.MindMap) },
                ToolSpec(R.string.ai_short_quiz, Icons.Outlined.Quiz, ready) { run(AiTask.Quiz) },
                review
            )
        )
        ToolGroup(
            R.string.ai_group_pharmacy,
            listOf(ToolSpec(R.string.ai_short_drugs, Icons.Outlined.Medication, ready) { run(AiTask.DrugCards) })
        )
        ToolGroup(
            R.string.ai_group_media,
            listOf(
                ToolSpec(R.string.ai_short_images, Icons.Outlined.Image, ready) { run(AiTask.Visual) },
                // OCR and reading aloud run on the device without a model.
                ToolSpec(R.string.ai_short_ocr, Icons.Outlined.DocumentScanner, true) { run(AiTask.ExtractText) },
                ToolSpec(
                    if (speaking) R.string.ai_short_stop else R.string.ai_short_listen,
                    if (speaking) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
                    true
                ) { viewModel.readPageAloud(pageAccess) }
            )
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

/** A small caption and up to three equal tiles in one row. */
@Composable
private fun ToolGroup(titleRes: Int, tools: List<ToolSpec>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(titleRes),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            tools.forEach { ToolTile(it, Modifier.weight(1f)) }
            repeat(3 - tools.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Glass tile with the icon above a one-word label, like iOS control centre buttons. */
@Composable
private fun ToolTile(spec: ToolSpec, modifier: Modifier = Modifier) {
    val style = glassStyle()
    val alpha = if (spec.enabled) 1f else 0.4f
    Box(modifier) {
        GlassCard(
            onClick = if (spec.enabled) spec.onClick else null,
            shape = RoundedCornerShape(22.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth().height(86.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(style.selectedFill, style.fillBottom)))
                        .border(1.dp, style.edgeLight, CircleShape)
                ) {
                    Icon(
                        spec.icon,
                        contentDescription = null,
                        tint = style.ink.copy(alpha = alpha),
                        modifier = Modifier.size(21.dp)
                    )
                }
                Text(
                    stringResource(spec.labelRes),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
        val count = spec.count ?: 0
        if (count > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(style.ink)
            ) {
                Text(
                    if (count > 99) "99+" else count.toString(),
                    color = if (style.dark) Color.Black else Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

/** Message-app style question bar: language chip, text, mic, send. Pinned to the bottom. */
@Composable
private fun AskBar(
    viewModel: AiViewModel,
    pageAccess: PageAccess?,
    backdrop: Backdrop,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val text by viewModel.askText.collectAsStateWithLifecycle()
    val listening by viewModel.listening.collectAsStateWithLifecycle()
    val transcribing by viewModel.transcribing.collectAsStateWithLifecycle()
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

    TextField(
        value = text,
        onValueChange = { viewModel.askText.value = it },
        placeholder = {
            Text(
                stringResource(if (transcribing) R.string.ai_transcribing else R.string.ai_ask_hint),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        shape = RoundedCornerShape(28.dp),
        maxLines = 4,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = style.accent
        ),
        modifier = modifier
            .fillMaxWidth()
            .glassChrome(backdrop, RoundedCornerShape(28.dp), elevation = 14.dp),
        leadingIcon = {
            // Dictation language: one tap switches between Arabic and English.
            val interaction = remember { MutableInteractionSource() }
            val label = stringResource(if (arabic) R.string.ai_lang_toggle_ar else R.string.ai_lang_toggle_en)
            val description = stringResource(R.string.ai_lang_toggle_desc)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(34.dp)
                    .pressScale(interaction, 0.9f)
                    .clip(CircleShape)
                    .glass(style, CircleShape, elevation = 2.dp)
                    .clickable(interactionSource = interaction, indication = null) { arabic = !arabic }
                    .semantics { contentDescription = description }
            ) {
                AnimatedContent(
                    targetState = label,
                    transitionSpec = { (fadeIn(tween(160)) + scaleIn(initialScale = 0.7f)) togetherWith fadeOut(tween(90)) },
                    label = "lang"
                ) { value ->
                    Text(
                        value,
                        color = style.accent,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (transcribing) {
                    CircularProgressIndicator(
                        color = style.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.padding(12.dp).size(22.dp)
                    )
                } else IconButton(onClick = ::toggleDictation) {
                    Icon(
                        if (listening) Icons.Default.MicOff else Icons.Default.Mic,
                        tint = style.ink,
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
                            .background(style.ink.copy(alpha = if (canSend) 1f else 0.18f))
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            tint = if (style.dark) Color.Black else Color.White,
                            contentDescription = stringResource(R.string.ai_ask_send),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    )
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
                    val jump = pageAccess?.jumpToPage
                    if (out.pages.isNotEmpty() && jump != null) {
                        CitedPages(out.pages, onOpen = jump)
                    }
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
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
                        val title = stringResource(out.titleRes)
                        var saved by remember(out) { mutableStateOf(false) }
                        GlassButton(
                            text = stringResource(if (saved) R.string.answer_saved else R.string.action_save_short),
                            icon = Icons.Outlined.BookmarkAdd,
                            onClick = {
                                if (!saved) AnswerStore(context.applicationContext).add(title, out.text)
                                saved = true
                            }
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
                QuizView(out.quiz, out.savedCards, onWrongAnswer = viewModel::saveMistake)
            }
            is AiOutput.Failure -> GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(out.message, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** The pages an answer comes from, as glass chips that open the page. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CitedPages(pages: List<Int>, onOpen: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.ai_sources),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (page in pages) {
                GlassButton(
                    text = stringResource(R.string.page_short, page),
                    icon = Icons.Outlined.Description,
                    onClick = { onOpen(page) }
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("AI", text))
}
