package app.grapheneos.pdfviewer.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.study.CardPicture
import app.grapheneos.pdfviewer.ui.Drop
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassDrop
import app.grapheneos.pdfviewer.ui.GlassDrops
import app.grapheneos.pdfviewer.ui.PressDrop
import app.grapheneos.pdfviewer.ui.motionAllowed
import app.grapheneos.pdfviewer.ui.rememberDrop
import app.grapheneos.pdfviewer.ui.writtenAs
import kotlinx.coroutines.delay

private val Ratings = listOf(
    R.string.ai_rating_again to Rating.Again,
    R.string.ai_rating_hard to Rating.Hard,
    R.string.ai_rating_good to Rating.Good,
    R.string.ai_rating_easy to Rating.Easy
)

/** How long the chosen rating shines before the next card comes. */
private const val CHOSEN_MS = 620L

/**
 * The next due flashcard, as a drop of the screen's [glass]. With its answer, four drops part from it: again, hard, good, easy.
 * The chosen one swells and lights up, the others flow back into the card, and the next card comes.
 */
@Composable
internal fun BoxScope.ReviewView(glass: GlassDrops, due: List<Flashcard>, top: Dp, onRate: (Flashcard, Rating) -> Unit) {
    val body = glass.rememberDrop(dense = 1f)
    // Rated at once, but the card stays until its rating has shone.
    var rated by remember { mutableStateOf<Flashcard?>(null) }
    var chosen by remember { mutableStateOf(-1) }
    val card = rated ?: due.firstOrNull()
    var revealed by rememberSaveable(card?.id) { mutableStateOf(false) }
    LaunchedEffect(rated) {
        if (rated == null) return@LaunchedEffect
        if (motionAllowed()) delay(CHOSEN_MS)
        revealed = false
        chosen = -1
        rated = null
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().navigationBarsPadding().padding(start = 13.dp, end = 13.dp, top = top + 16.dp, bottom = 116.dp)
    ) {
        GlassDrop(glass, body, Modifier.widthIn(max = 460.dp).fillMaxWidth(), radius = 40.dp, speed = 170f, zeta = 0.8f) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp).verticalScroll(rememberScrollState()).padding(24.dp)
            ) {
                if (card == null) {
                    Text(stringResource(R.string.ai_review_empty), style = MaterialTheme.typography.titleMedium)
                } else {
                    Text(
                        stringResource(R.string.ai_review_left, due.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(card.front, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold).writtenAs(card.front))
                    if (card.image.isNotEmpty()) CardPicture(card.image, card.mask, revealed)
                    if (revealed) {
                        Text(card.back, style = MaterialTheme.typography.bodyLarge.writtenAs(card.back))
                    } else {
                        GlassAction({ revealed = true }, Modifier.fillMaxWidth(), prominent = true) {
                            Text(stringResource(R.string.ai_review_show))
                        }
                    }
                }
            }
        }
    }

    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp).widthIn(max = 380.dp).fillMaxWidth()
    ) {
        Ratings.forEachIndexed { i, (label, rating) ->
            Box(Modifier.weight(1f).height(84.dp), contentAlignment = Alignment.Center) {
                RatingDrop(
                    glass, body, stringResource(label),
                    shown = card != null && revealed && (chosen < 0 || chosen == i),
                    chosen = chosen == i,
                    speed = if (chosen < 0) 130f + i * 14 else 200f
                ) {
                    if (card != null && chosen < 0) {
                        chosen = i
                        rated = card
                        onRate(card, rating)
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingDrop(
    glass: GlassDrops,
    card: Drop,
    label: String,
    shown: Boolean,
    chosen: Boolean,
    speed: Float,
    onClick: () -> Unit
) {
    val drop = glass.rememberDrop(from = card, dense = 1f)
    val interaction = remember { MutableInteractionSource() }
    PressDrop(glass, drop, interaction)
    LaunchedEffect(chosen) { glass.glow(drop, if (chosen) 1f else 0f) }
    GlassDrop(glass, drop, Modifier.size(if (chosen) 84.dp else 72.dp), shown, speed = speed) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().clickable(interaction, indication = null, enabled = shown, role = Role.Button, onClick = onClick)
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        }
    }
}
