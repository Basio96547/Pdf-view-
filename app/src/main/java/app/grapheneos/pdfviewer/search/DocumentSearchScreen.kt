package app.grapheneos.pdfviewer.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import app.grapheneos.pdfviewer.ui.GlassCard
import app.grapheneos.pdfviewer.ui.GlassField
import app.grapheneos.pdfviewer.ui.GlassList
import app.grapheneos.pdfviewer.ui.GlassMessage
import app.grapheneos.pdfviewer.ui.GlassProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Search inside the lecture that is open; tapping a result goes to its page. */
@Composable
fun DocumentSearchScreen(
    loadPages: suspend () -> List<String>,
    onOpenPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val pages by produceState<List<String>?>(null) { value = loadPages() }
    val hits by produceState(emptyList<PageHit>(), query, pages) {
        value = withContext(Dispatchers.Default) { DocumentSearch.find(pages.orEmpty(), query) }
    }
    val highlight = remember { SpanStyle(fontWeight = FontWeight.Bold) }

    FullScreenPanel(stringResource(R.string.search_document), onDismiss) {
        GlassField(
            query, { query = it }, stringResource(R.string.search_document_hint), Modifier.fillMaxWidth(),
            singleLine = true, icon = Icons.Default.Search
        )
        if (pages == null) {
            GlassProgress()
        } else if (pages!!.all { it.isBlank() }) {
            GlassMessage(stringResource(R.string.ai_error_no_text))
        } else if (query.isNotBlank() && hits.isEmpty()) {
            GlassMessage(stringResource(R.string.library_no_results, query.trim()))
        }
        GlassList {
            items(hits, key = { it.page }) { hit ->
                GlassCard(Modifier.fillMaxWidth(), onClick = { onOpenPage(hit.page) }) { Column {
                    Text(
                        stringResource(R.string.page_short, hit.page),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(buildAnnotatedString {
                        append(hit.snippet)
                        hit.ranges.forEach {
                            if (it.first >= 0 && it.last < hit.snippet.length) addStyle(highlight, it.first, it.last + 1)
                        }
                    })
                } }
            }
        }
    }
}
