package app.grapheneos.pdfviewer.study

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassList
import app.grapheneos.pdfviewer.ui.GlassMessage

/** The answers the user kept, newest first. */
@Composable
fun AnswersScreen(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember { AnswerStore(context.applicationContext) }
    var answers by remember { mutableStateOf(store.all()) }
    var open by remember { mutableStateOf<String?>(null) }

    FullScreenPanel(stringResource(R.string.answers_title), onDismiss) {
        if (answers.isEmpty()) GlassMessage(stringResource(R.string.answers_empty))
        GlassList {
            items(answers, key = { it.id }) { answer ->
                GlassCard(Modifier.fillMaxWidth()) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(answer.title, style = MaterialTheme.typography.titleSmall)
                    SelectionContainer {
                        Text(answer.text, maxLines = if (open == answer.id) Int.MAX_VALUE else 4)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassAction(onClick = { open = if (open == answer.id) null else answer.id }) {
                            Text(stringResource(if (open == answer.id) R.string.answers_less else R.string.answers_more))
                        }
                        GlassAction(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "${answer.title}\n\n${answer.text}")
                            }
                            context.startActivity(Intent.createChooser(send, null))
                        }) { Text(stringResource(R.string.action_share)) }
                        GlassAction(onClick = { store.delete(answer.id); answers = store.all() }) {
                            Text(stringResource(R.string.highlight_delete))
                        }
                    }
                } }
            }
        }
    }
}
