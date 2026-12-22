package app.grapheneos.pdfviewer.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
    var job by remember { mutableStateOf<Job?>(null) }
    val engine by AiEngine.state.collectAsState()
    val lectures by produceState<List<LecturePages>?>(null, subject) {
        value = withContext(Dispatchers.IO) { loadLectures(context, subject) }
    }

    fun search(ask: Boolean) {
        val all = lectures ?: return
        job?.cancel()
        answer = ""
        job = scope.launch {
            pages = withContext(Dispatchers.Default) { StudyLogic.bestPages(question, all, if (ask) 6 else 30) }
            if (!ask || pages.isEmpty()) return@launch
            // Sources are numbered for the model; the list below says which lecture each one is.
            val room = AiPrompts.MAX_CONTEXT_CHARS / pages.size
            val excerpts = pages.mapIndexed { i, hit ->
                val text = all.first { it.key == hit.key }.pages[hit.page - 1]
                Excerpt(i + 1, text.take(room))
            }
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
        }
    }

    FullScreenPanel(stringResource(R.string.subject_ask), onDismiss) {
        OutlinedTextField(
            value = question,
            onValueChange = { question = it },
            placeholder = { Text(stringResource(R.string.subject_question)) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { search(false) }, enabled = question.isNotBlank() && lectures != null) {
                Text(stringResource(R.string.subject_search))
            }
            if (engine is EngineState.Ready) {
                Button(onClick = { search(true) }, enabled = question.isNotBlank() && lectures != null) {
                    Text(stringResource(R.string.subject_ask_ai))
                }
            } else {
                ModelStore.activeModel(context)?.let { model ->
                    Button(onClick = { scope.launch { AiEngine.load(context, model) } }, enabled = engine !is EngineState.Loading) {
                        Text(stringResource(R.string.subject_load_model))
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (answer.isNotEmpty()) item { SelectionContainer { Text(answer, Modifier.padding(bottom = 12.dp)) } }
            items(pages.withIndex().toList(), key = { "${it.value.key}-${it.value.page}" }) { (i, hit) ->
                Text(
                    "[${i + 1}] ${hit.name} · " + stringResource(R.string.page_short, hit.page),
                    Modifier.fillMaxWidth().clickable { onOpen(hit) }.padding(vertical = 10.dp)
                )
                HorizontalDivider()
            }
        }
    }
}
