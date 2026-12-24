package app.grapheneos.pdfviewer.study

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.DeckStore
import app.grapheneos.pdfviewer.ai.Flashcard
import app.grapheneos.pdfviewer.ui.FullScreenPanel
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassButton
import app.grapheneos.pdfviewer.ui.GlassField
import app.grapheneos.pdfviewer.ui.GlassMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

/** A rectangle in fractions of the picture as [left, top, width, height]. */
private fun rect(a: Offset, b: Offset): List<Float> =
    listOf(minOf(a.x, b.x), minOf(a.y, b.y), abs(a.x - b.x), abs(a.y - b.y))

/**
 * The page as a picture: drag over the names or parts to memorize, and each becomes a card that
 * shows the page with that part hidden.
 */
@Composable
fun OcclusionScreen(
    page: Int,
    lecture: String,
    loadImage: suspend () -> ByteArray?,
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var jpeg by remember { mutableStateOf<ByteArray?>(null) }
    var masks by remember { mutableStateOf(emptyList<List<Float>>()) }
    var drag by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var label by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(page) { jpeg = loadImage() }
    val bitmap = remember(jpeg) { jpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
    val question = stringResource(R.string.occlusion_question, lecture, page)

    FullScreenPanel(stringResource(R.string.occlusion_title), onDismiss) {
        val picture = bitmap ?: run {
            GlassMessage(stringResource(R.string.past_exam_working))
            return@FullScreenPanel
        }
        Text(stringResource(R.string.occlusion_hint))
        Box(
            Modifier
                .weight(1f, fill = false)
                .aspectRatio(picture.width.toFloat() / picture.height)
                .clip(RoundedCornerShape(22.dp))
        ) {
            Image(picture.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth())
            Canvas(
                Modifier
                    .matchParentSize()
                    .pointerInput(picture) {
                        fun fraction(p: Offset) = Offset(
                            (p.x / size.width).coerceIn(0f, 1f),
                            (p.y / size.height).coerceIn(0f, 1f)
                        )
                        detectDragGestures(
                            onDragStart = { drag = fraction(it) to fraction(it) },
                            onDrag = { change, _ -> drag = drag?.let { it.first to fraction(change.position) } },
                            onDragCancel = { drag = null },
                            onDragEnd = {
                                drag?.let { (a, b) ->
                                    val made = rect(a, b)
                                    // Smaller than this is a slip of the finger.
                                    if (made[2] > 0.02f && made[3] > 0.008f) masks = masks + listOf(made)
                                }
                                drag = null
                            }
                        )
                    }
            ) {
                for (mask in masks + listOfNotNull(drag?.let { rect(it.first, it.second) })) {
                    drawRect(
                        Color(0xE6FFB020),
                        topLeft = Offset(mask[0] * size.width, mask[1] * size.height),
                        size = Size(mask[2] * size.width, mask[3] * size.height)
                    )
                }
            }
        }
        GlassField(label, { label = it }, stringResource(R.string.occlusion_label), Modifier.fillMaxWidth(), singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            GlassButton(stringResource(R.string.occlusion_undo), { masks = masks.dropLast(1) }, enabled = masks.isNotEmpty())
            GlassAction(
                enabled = masks.isNotEmpty() && !saving,
                prominent = true,
                onClick = {
                    saving = true
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val image = CardImages.save(context, jpeg!!)
                            DeckStore(context).addCards(masks.map {
                                Flashcard(
                                    id = UUID.randomUUID().toString(),
                                    front = question,
                                    back = label.trim(),
                                    source = lecture,
                                    image = image,
                                    mask = it
                                )
                            })
                        }
                        onSaved()
                        onDismiss()
                    }
                }
            ) { Text(stringResource(R.string.occlusion_save, masks.size)) }
        }
    }
}
