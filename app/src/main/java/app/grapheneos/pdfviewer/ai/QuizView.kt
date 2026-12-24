package app.grapheneos.pdfviewer.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.correctInk
import app.grapheneos.pdfviewer.ui.glassStyle
import app.grapheneos.pdfviewer.ui.writtenAs

/** Multiple-choice questions the user answers one by one, with feedback and explanations. */
@Composable
fun QuizView(
    quiz: Quiz,
    savedCards: Int,
    modifier: Modifier = Modifier,
    onWrongAnswer: (Mcq) -> Unit = {}
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (quiz.mcq.isNotEmpty()) {
            Text(stringResource(R.string.ai_quiz_questions), style = MaterialTheme.typography.titleMedium)
        }
        if (savedCards > 0) {
            Text(stringResource(R.string.ai_quiz_saved, savedCards), style = MaterialTheme.typography.labelLarge)
        }
        quiz.mcq.forEachIndexed { index, question ->
            QuestionCard(index, question, onWrongAnswer)
        }
    }
}

@Composable
private fun QuestionCard(index: Int, question: Mcq, onWrongAnswer: (Mcq) -> Unit) {
    var selected by rememberSaveable(question.question) { mutableStateOf(-1) }
    val correctColor = correctInk(glassStyle().dark)
    val wrongColor = MaterialTheme.colorScheme.error
    GlassCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${index + 1}. ${question.question}", style = MaterialTheme.typography.titleSmall.writtenAs(question.question))
            question.options.forEachIndexed { optionIndex, option ->
                val answered = selected >= 0
                val mark = when {
                    !answered -> null
                    optionIndex == question.answer -> correctColor
                    optionIndex == selected -> wrongColor
                    else -> null
                }
                AnswerOption("${'A' + optionIndex}. $option", mark, enabled = !answered) {
                    selected = optionIndex
                    if (optionIndex != question.answer) onWrongAnswer(question)
                }
            }
            if (selected >= 0) {
                val correct = selected == question.answer
                Text(
                    stringResource(if (correct) R.string.ai_quiz_correct else R.string.ai_quiz_wrong),
                    color = if (correct) correctColor else wrongColor,
                    style = MaterialTheme.typography.labelLarge
                )
                if (question.explanation.isNotBlank()) {
                    Text(question.explanation, style = MaterialTheme.typography.bodySmall)
                }
                if (!correct) {
                    Text(
                        stringResource(R.string.ai_quiz_mistake_saved),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** One answer, set into the glass of its question; [mark] rings it once the question is answered. */
@Composable
internal fun AnswerOption(text: String, mark: Color?, enabled: Boolean, onClick: () -> Unit) {
    val ink = glassStyle().ink
    val shape = RoundedCornerShape(18.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ink.copy(alpha = 0.06f))
            .border(if (mark != null) 2.dp else 1.dp, mark ?: ink.copy(alpha = 0.14f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium.writtenAs(text))
    }
}
