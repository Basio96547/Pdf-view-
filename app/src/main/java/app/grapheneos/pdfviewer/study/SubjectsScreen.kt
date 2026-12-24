package app.grapheneos.pdfviewer.study

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.DeckStore
import app.grapheneos.pdfviewer.library.PdfFile
import app.grapheneos.pdfviewer.search.SearchIndex
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassField
import app.grapheneos.pdfviewer.ui.GlassList
import app.grapheneos.pdfviewer.ui.glass
import app.grapheneos.pdfviewer.ui.glassStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/** The pages of the subject's lectures that are in the search index. */
internal fun loadLectures(context: Context, subject: Subject): List<LecturePages> {
    val index = SearchIndex.get(context)
    return subject.lectures.map { LecturePages(it.key, it.name, index.pageTexts(it.key)) }
}

private enum class SubjectTool { None, Lectures, Ask, PastExam, Exam, Plan }

/**
 * Courses and their study tools. [files] are the lectures on the phone; [onOpen] opens one of
 * them at a page.
 */
@Composable
fun SubjectsScreen(files: List<PdfFile>, onOpen: (Uri, Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val store = remember { SubjectStore(context) }
    var subjects by remember { mutableStateOf(store.all()) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var tool by rememberSaveable { mutableStateOf(SubjectTool.None) }
    var name by rememberSaveable { mutableStateOf("") }
    val subject = subjects.firstOrNull { it.id == openId }

    fun save(changed: Subject) {
        store.put(changed)
        subjects = store.all()
    }

    fun open(lecture: LecturePage) {
        val file = files.firstOrNull { DocKey.of(it.name, it.sizeBytes) == lecture.key } ?: return
        onOpen(file.uri, lecture.page)
    }

    if (subject == null) {
        FullScreenPanel(stringResource(R.string.subjects_title), onDismiss) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassField(name, { name = it }, stringResource(R.string.subject_name), Modifier.weight(1f), singleLine = true)
                GlassAction(
                    enabled = name.isNotBlank(),
                    prominent = true,
                    onClick = {
                        val created = Subject(UUID.randomUUID().toString(), name.trim())
                        save(created)
                        name = ""
                        openId = created.id
                        tool = SubjectTool.Lectures
                    }
                ) { Text(stringResource(R.string.subject_add)) }
            }
            GlassList {
                items(subjects, key = { it.id }) { item ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = { openId = item.id }) {
                        Column {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.subject_lectures_count, item.lectures.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val back = { tool = SubjectTool.None }
    when (tool) {
        SubjectTool.Lectures -> LecturePicker(files, subject, onChange = ::save, onDismiss = back)
        SubjectTool.Ask -> SubjectAskScreen(subject, onOpen = ::open, onDismiss = back)
        SubjectTool.PastExam -> PastExamScreen(subject, onOpen = ::open, onDismiss = back)
        SubjectTool.Exam -> ExamScreen(subject, onDismiss = back)
        SubjectTool.Plan -> PlanScreen(subject, onChange = ::save, onOpen = ::open, onDismiss = back)
        SubjectTool.None -> {
            // Cards of this subject's lectures, to show how far the memorizing has come.
            val stats by produceState(Triple(0, 0, 0), subject) {
                value = withContext(Dispatchers.IO) {
                    val names = subject.lectures.map { it.name }.toSet()
                    val cards = DeckStore(context).all().filter { it.source in names }
                    val now = System.currentTimeMillis()
                    Triple(cards.size, cards.count { it.due <= now }, cards.count { it.lapses > 1 })
                }
            }
            var confirmDelete by remember { mutableStateOf(false) }
            FullScreenPanel(subject.name, { openId = null }) {
                Text(stringResource(R.string.subject_stats, stats.first, stats.second, stats.third))
                val tools = listOf(
                    R.string.subject_lectures to SubjectTool.Lectures,
                    R.string.subject_ask to SubjectTool.Ask,
                    R.string.past_exam_title to SubjectTool.PastExam,
                    R.string.exam_title to SubjectTool.Exam,
                    R.string.plan_title to SubjectTool.Plan
                )
                for ((label, target) in tools) {
                    GlassButton(
                        text = stringResource(label),
                        onClick = { tool = target },
                        enabled = target == SubjectTool.Lectures || subject.lectures.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                GlassAction(onClick = {
                    if (confirmDelete) {
                        store.delete(subject.id)
                        subjects = store.all()
                        openId = null
                    } else {
                        confirmDelete = true
                    }
                }) {
                    Text(
                        stringResource(if (confirmDelete) R.string.deck_delete_confirm else R.string.subject_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun LecturePicker(files: List<PdfFile>, subject: Subject, onChange: (Subject) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val chosen = subject.lectures.map { it.key }.toSet()
    val context = LocalContext.current.applicationContext
    val indexed by produceState(emptySet<String>()) {
        value = withContext(Dispatchers.IO) { SearchIndex.get(context).indexedKeys() }
    }
    FullScreenPanel(stringResource(R.string.subject_lectures), onDismiss) {
        GlassField(
            query, { query = it }, stringResource(R.string.search_document_hint), Modifier.fillMaxWidth(),
            singleLine = true, icon = Icons.Default.Search
        )
        GlassButton(stringResource(R.string.subject_done, chosen.size), onDismiss, prominent = true)
        val shown = files.filter { it.name.contains(query.trim(), true) }
            .sortedByDescending { DocKey.of(it.name, it.sizeBytes) in chosen }
        GlassList {
            items(shown, key = { it.id }) { file ->
                val key = DocKey.of(file.name, file.sizeBytes)
                fun toggle() {
                    val rest = subject.lectures.filterNot { it.key == key }
                    onChange(subject.copy(lectures = if (key in chosen) rest else rest + Lecture(key, file.name)))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .glass(glassStyle(), RoundedCornerShape(22.dp), elevation = 8.dp)
                        .toggleable(key in chosen, role = Role.Checkbox) { toggle() }
                        .padding(4.dp)
                ) {
                    // The line itself is the button; the box only shows its state.
                    Checkbox(key in chosen, onCheckedChange = null, Modifier.padding(12.dp))
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(file.name)
                        if (key !in indexed) {
                            Text(
                                stringResource(R.string.subject_not_indexed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
