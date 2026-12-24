package app.grapheneos.pdfviewer.study

import android.os.SystemClock
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.AnswerOption
import app.grapheneos.pdfviewer.ai.CardDraft
import app.grapheneos.pdfviewer.ai.DeckStore
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassList
import app.grapheneos.pdfviewer.ui.GlassMessage
import app.grapheneos.pdfviewer.ui.correctInk
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.writtenAs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SECONDS_PER_QUESTION = 60

/**
 * A timed practice exam from the questions written for the subject's lectures. Answers are shown
 * only at the end; wrong ones become flashcards.
 */
@Composable
fun ExamScreen(subject: Subject, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val bank by produceState<List<BankQuestion>?>(null, subject) {
        val keys = subject.lectures.map { it.key }.toSet()
        value = withContext(Dispatchers.IO) { QuestionBank(context).all().filter { it.key in keys } }
    }
    var questions by remember { mutableStateOf(emptyList<BankQuestion>()) }
    var chosen by remember { mutableStateOf(emptyList<Int>()) }
    var deadline by remember { mutableLongStateOf(0L) }
    var remaining by remember { mutableLongStateOf(0L) }
    val finished = questions.isNotEmpty() && (chosen.size == questions.size || remaining <= 0L)

    LaunchedEffect(deadline) {
        while (deadline > 0L) {
            remaining = ((deadline - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
            if (remaining <= 0L) break
            delay(500)
        }
    }
    LaunchedEffect(finished) {
        if (!finished) return@LaunchedEffect
        val wrong = questions.filterIndexed { i, q -> chosen.getOrNull(i) != q.question.answer }
        scope.launch(Dispatchers.IO) {
            val deck = DeckStore(context)
            for (item in wrong) {
                val mcq = item.question
                val front = mcq.question + mcq.options.mapIndexed { i, o -> "\n${'A' + i}. $o" }.joinToString("")
                val back = "${'A' + mcq.answer}. ${mcq.options[mcq.answer]}\n\n${mcq.explanation}"
                deck.add(listOf(CardDraft(front, back)), tag = "mistake", source = item.lecture)
            }
        }
    }

    fun start(count: Int) {
        questions = bank.orEmpty().shuffled().take(count)
        chosen = emptyList()
        remaining = questions.size.toLong() * SECONDS_PER_QUESTION
        deadline = SystemClock.elapsedRealtime() + remaining * 1000
    }

    FullScreenPanel(stringResource(R.string.exam_title), onDismiss) {
        val available = bank ?: return@FullScreenPanel
        if (questions.isEmpty()) {
            GlassMessage(stringResource(R.string.exam_available, available.size))
            if (available.isEmpty()) GlassMessage(stringResource(R.string.exam_none))
            for (count in listOf(10, 25, 50).filter { it < available.size } + listOf(available.size)) {
                if (count > 0) {
                    GlassButton(stringResource(R.string.exam_start, count, count), { start(count) }, Modifier.fillMaxWidth(), prominent = true)
                }
            }
        } else if (!finished) {
            val item = questions[chosen.size]
            Text("${chosen.size + 1} / ${questions.size}  ·  ${DateUtils.formatElapsedTime(remaining)}")
            GlassCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(item.question.question, style = MaterialTheme.typography.titleMedium.writtenAs(item.question.question))
                    item.question.options.forEachIndexed { i, option ->
                        AnswerOption("${'A' + i}. $option", mark = null, enabled = true) { chosen = chosen + i }
                    }
                }
            }
        } else {
            val right = questions.indices.count { chosen.getOrNull(it) == questions[it].question.answer }
            Text(stringResource(R.string.exam_score, right, questions.size), style = MaterialTheme.typography.headlineMedium)
            // The lectures that cost the most marks come first.
            val wrong = questions.filterIndexed { i, q -> chosen.getOrNull(i) != q.question.answer }
            GlassList {
                items(wrong.groupBy { it.lecture }.entries.sortedByDescending { it.value.size }) { (lecture, missed) ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text(stringResource(R.string.exam_weak, lecture, missed.size), style = MaterialTheme.typography.titleSmall)
                            for (item in missed) {
                                Text(item.question.question, Modifier.padding(top = 10.dp))
                                Text("✓ ${item.question.options[item.question.answer]}", color = correctInk(glassStyle().dark))
                                if (item.question.explanation.isNotBlank()) {
                                    Text(item.question.explanation, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
