package app.grapheneos.pdfviewer.study

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext

/** The picture of a card, with its part covered until [revealed]. */
@Composable
fun CardPicture(image: String, mask: List<Float>, revealed: Boolean) {
    val context = LocalContext.current
    val bitmap = remember(image) { BitmapFactory.decodeFile(CardImages.file(context, image).path) } ?: return
    Box(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)) {
        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth())
        if (mask.size == 4) {
            Canvas(Modifier.matchParentSize()) {
                val topLeft = Offset(mask[0] * size.width, mask[1] * size.height)
                val box = Size(mask[2] * size.width, mask[3] * size.height)
                if (revealed) {
                    drawRect(Color(0xFFE08600), topLeft, box, style = Stroke(width = 4f))
                } else {
                    drawRect(Color(0xFFFFB020), topLeft, box)
                }
            }
        }
    }
}
