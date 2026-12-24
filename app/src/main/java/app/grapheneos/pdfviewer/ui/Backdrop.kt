package app.grapheneos.pdfviewer.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Real frosted glass: content marked with [backdropSource] is recorded once into a GPU layer, and
 * glass surfaces drawn with [backdropBlur] show the part of it that lies behind them, blurred and
 * slightly more saturated (the "vibrancy" of iOS glass). Nothing is copied to the CPU, so scrolling
 * content stays smooth under the glass.
 *
 * A glass surface must not be inside the content it samples (it would draw itself), so the usual
 * layout is a [GlassBackdrop] holding the scrolling content with the glass bars as its overlay.
 */
@Stable
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    /** Where the recorded content starts, in window coordinates. */
    internal var origin by mutableStateOf(Offset.Zero)
}

/** [picture]: keep what is behind as a finished picture. A WebView needs it: it must not be drawn a second time for the glass. */
@Composable
fun rememberBackdrop(picture: Boolean = false): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) {
        if (picture) layer.compositingStrategy = CompositingStrategy.Offscreen
        Backdrop(layer)
    }
}

/** Blur needs RenderEffect (Android 12 and later); older phones get denser glass instead. */
val backdropBlurSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Records this content so that glass surfaces can show it blurred. Drawn normally as well. */
fun Modifier.backdropSource(backdrop: Backdrop): Modifier = this
    .onPlaced { backdrop.origin = it.positionInRoot() }
    .drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

/**
 * Draws the part of [backdrop] behind this element, blurred by [radius] and clipped to [shape].
 * Does nothing without a backdrop or blur support; callers then use a denser fill.
 */
@Composable
fun Modifier.backdropBlur(
    backdrop: Backdrop?,
    shape: Shape,
    radius: Dp = 26.dp,
    saturation: Float = 1.6f
): Modifier {
    if (backdrop == null || !backdropBlurSupported) return this
    var position by remember { mutableStateOf(Offset.Zero) }
    return this
        .onPlaced { position = it.positionInRoot() }
        .drawWithCache {
            val blurred = obtainGraphicsLayer()
            val px = radius.toPx()
            // Clamp keeps the edges from fading to transparent.
            blurred.renderEffect = BlurEffect(px, px, TileMode.Clamp)
            blurred.colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) })
            val clip = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
            onDrawBehind {
                val dx = backdrop.origin.x - position.x
                val dy = backdrop.origin.y - position.y
                blurred.record {
                    translate(dx, dy) { drawLayer(backdrop.layer) }
                }
                clipPath(clip) { drawLayer(blurred) }
            }
        }
}
