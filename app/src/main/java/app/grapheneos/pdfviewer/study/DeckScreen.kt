package app.grapheneos.pdfviewer.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.CardDraft
import app.grapheneos.pdfviewer.ai.DeckStore
import app.grapheneos.pdfviewer.ai.Flashcard
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import app.grapheneos.pdfviewer.ui.GlassAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every flashcard: search, add, edit and delete. */
@Composable
fun DeckScreen(onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val store = remember { DeckStore(context) }
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Flashcard?>(null) }
    var adding by remember { mutableStateOf(false) }
    val cards by produceState(emptyList<Flashcard>(), version) {
        value = withContext(Dispatchers.IO) { store.all() }
    }
    val shown = cards.filter {
        query.isBlank() || it.front.contains(query.trim(), true) || it.back.contains(query.trim(), true)
    }

    fun change(action: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { action() }
            version++
            onChanged()
        }
    }

    FullScreenPanel(stringResource(R.string.deck_title, cards.size), onDismiss) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.deck_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.deck_add))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.id }) { card ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { editing = card }
                        .padding(vertical = 10.dp)
                ) {
                    Text(card.front, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(
                        card.back,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider()
            }
        }
    }

    if (adding || editing != null) {
        val card = editing
        CardEditor(
            card = card,
            onSave = { front, back ->
                adding = false
                editing = null
                change {
                    if (card == null) store.add(listOf(CardDraft(front, back)))
                    else store.update(card.copy(front = front.trim(), back = back.trim()))
                }
            },
            onDelete = card?.let { { editing = null; change { store.delete(it.id) } } },
            onDismiss = { adding = false; editing = null }
        )
    }
}

@Composable
private fun CardEditor(
    card: Flashcard?,
    onSave: (String, String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var front by remember { mutableStateOf(card?.front.orEmpty()) }
    var back by remember { mutableStateOf(card?.back.orEmpty()) }
    // Deleting asks twice: the card and its review history cannot be brought back.
    var confirmDelete by remember { mutableStateOf(false) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (card == null) R.string.deck_add else R.string.deck_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(front, { front = it }, label = { Text(stringResource(R.string.deck_front)) }, maxLines = 6)
                OutlinedTextField(back, { back = it }, label = { Text(stringResource(R.string.deck_back)) }, maxLines = 8)
                if (onDelete != null) {
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Text(
                            stringResource(if (confirmDelete) R.string.deck_delete_confirm else R.string.highlight_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(front, back) }, enabled = front.isNotBlank() && (back.isNotBlank() || card?.image?.isNotEmpty() == true)) {
                Text(stringResource(R.string.action_save_short))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
