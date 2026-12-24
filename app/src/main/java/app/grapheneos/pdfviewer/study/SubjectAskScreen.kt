package app.grapheneos.pdfviewer.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.AiEngine
import app.grapheneos.pdfviewer.ai.AiPrompts
import app.grapheneos.pdfviewer.ai.EngineState
import app.grapheneos.pdfviewer.ai.ModelStore
import app.grapheneos.pdfviewer.ai.Prompt
import app.grapheneos.pdfviewer.search.Excerpt
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassField
import app.grapheneos.pdfviewer.ui.GlassLine
import app.grapheneos.pdfviewer.ui.GlassList
import app.grapheneos.pdfviewer.ui.GlassProgress
import app.grapheneos.pdfviewer.ui.rememberGlassGlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Searches, or asks the model about, all the lectures of a subject at once. */
@Composable
fun SubjectAskScreen(subject: Subject, onOpen: (LecturePage) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var question by rememberSaveable { mutableStateOf("") }
    var pages by remember { mutableStateOf(emptyList<LecturePage>()) }
    var answer by remember { mutableStateOf("") }
    var writing by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val engine by AiEngine.state.collectAsState()
    val lectures by produceState<List<LecturePages>?>(null, subject) {
        value = withContext(Dispatchers.IO) { loadLectures(context, subject) }
    }

    fun search(ask: Boolean) {
        val all = lectures ?: return
        job?.cancel()
        answer = ""
        writing = false
        job = scope.launch {
            pages = withContext(Dispatchers.Default) { StudyLogic.bestPages(question, all, if (ask) 6 else 30) }
            if (!ask || pages.isEmpty()) return@launch
            // Sources are numbered for the model; the list below says which lecture each one is.
            val room = AiPrompts.MAX_CONTEXT_CHARS / pages.size
            val excerpts = pages.mapIndexed { i, hit ->
                val text = all.first { it.key == hit.key }.pages[hit.page - 1]
                Excerpt(i + 1, text.take(room))
            }
            writing = true
            try {
                val builder = StringBuilder()
                AiEngine.generate(Prompt(AiPrompts.askCited(question, excerpts))).collect {
                    builder.append(it)
                    answer = AiPrompts.cleanAnswer(builder.toString())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                answer = e.message ?: e.javaClass.simpleName
            }
            writing = false
        }
    }

    FullScreenPanel(stringResource(R.string.subject_ask), onDismiss) {
        GlassField(question, { question = it }, stringResource(R.string.subject_question), Modifier.fillMaxWidth(), maxLines = 5)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(stringResource(R.string.subject_search), { search(false) }, enabled = question.isNotBlank() && lectures != null)
            if (engine is EngineState.Ready) {
                GlassButton(
                    stringResource(R.string.subject_ask_ai), { search(true) },
                    enabled = question.isNotBlank() && lectures != null, prominent = true
                )
            } else {
                ModelStore.activeModel(context)?.let { model ->
                    GlassButton(
                        stringResource(R.string.subject_load_model), { scope.launch { AiEngine.load(context, model) } },
                        enabled = engine !is EngineState.Loading, prominent = true
                    )
                }
            }
        }
        GlassList {
            if (writing || answer.isNotEmpty()) item {
                GlassCard(Modifier.fillMaxWidth(), glow = rememberGlassGlow(writing)) {
                    if (answer.isEmpty()) GlassProgress() else SelectionContainer { Text(answer) }
                }
            }
            if (pages.isNotEmpty()) item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        pages.forEachIndexed { i, hit ->
                            GlassLine("[${i + 1}] ${hit.name} · " + stringResource(R.string.page_short, hit.page)) { onOpen(hit) }
                        }
                    }
                }
            }
        }
    }
}
