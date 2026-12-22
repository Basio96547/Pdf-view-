package app.grapheneos.pdfviewer.ai

import app.grapheneos.pdfviewer.study.CardPicture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R

/** Shows the next due flashcard and schedules it with spaced repetition after the user rates it. */
@Composable
fun ReviewView(
    due: List<Flashcard>,
    onRate: (Flashcard, Rating) -> Unit,
    modifier: Modifier = Modifier
) {
    val card = due.firstOrNull()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (card == null) {
            Text(stringResource(R.string.ai_review_empty), style = MaterialTheme.typography.titleMedium)
            return@Column
        }
        var revealed by rememberSaveable(card.id) { mutableStateOf(false) }
        Text(
            stringResource(R.string.ai_review_left, due.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(card.front, style = MaterialTheme.typography.titleMedium)
                if (card.image.isNotEmpty()) CardPicture(card.image, card.mask, revealed)
                if (revealed) {
                    Text(card.back, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (!revealed) {
            Button(onClick = { revealed = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.ai_review_show))
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                RatingButton(R.string.ai_rating_again, Rating.Again, card, onRate)
                RatingButton(R.string.ai_rating_hard, Rating.Hard, card, onRate)
                RatingButton(R.string.ai_rating_good, Rating.Good, card, onRate)
                RatingButton(R.string.ai_rating_easy, Rating.Easy, card, onRate)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.RatingButton(
    labelRes: Int,
    rating: Rating,
    card: Flashcard,
    onRate: (Flashcard, Rating) -> Unit
) {
    FilledTonalButton(
        onClick = { onRate(card, rating) },
        modifier = Modifier.weight(1f),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 8.dp)
    ) {
        Text(stringResource(labelRes), maxLines = 1)
    }
}
