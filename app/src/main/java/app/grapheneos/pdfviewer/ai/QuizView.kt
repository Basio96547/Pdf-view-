package app.grapheneos.pdfviewer.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R

private val CorrectColor = Color(0xFF2E9D6B)
private val WrongColor = Color(0xFFC8372D)

/** Multiple-choice questions the user answers one by one, with feedback and explanations. */
@Composable
fun QuizView(
    quiz: Quiz,
    savedCards: Int,
    modifier: Modifier = Modifier,
    onWrongAnswer: (Mcq) -> Unit = {}
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (savedCards > 0) {
            Text(
                stringResource(R.string.ai_quiz_saved, savedCards),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (quiz.mcq.isNotEmpty()) {
            Text(stringResource(R.string.ai_quiz_questions), style = MaterialTheme.typography.titleMedium)
        }
        quiz.mcq.forEachIndexed { index, question ->
            QuestionCard(index, question, onWrongAnswer)
        }
    }
}

@Composable
private fun QuestionCard(index: Int, question: Mcq, onWrongAnswer: (Mcq) -> Unit) {
    var selected by rememberSaveable(question.question) { mutableStateOf(-1) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${index + 1}. ${question.question}", style = MaterialTheme.typography.titleSmall)
            question.options.forEachIndexed { optionIndex, option ->
                val answered = selected >= 0
                val color = when {
                    !answered -> MaterialTheme.colorScheme.outline
                    optionIndex == question.answer -> CorrectColor
                    optionIndex == selected -> WrongColor
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(if (answered && color != MaterialTheme.colorScheme.outlineVariant) 2.dp else 1.dp, color),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !answered) {
                            selected = optionIndex
                            if (optionIndex != question.answer) onWrongAnswer(question)
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text("${'A' + optionIndex}. $option", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (selected >= 0) {
                val correct = selected == question.answer
                Text(
                    stringResource(if (correct) R.string.ai_quiz_correct else R.string.ai_quiz_wrong),
                    color = if (correct) CorrectColor else WrongColor,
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
