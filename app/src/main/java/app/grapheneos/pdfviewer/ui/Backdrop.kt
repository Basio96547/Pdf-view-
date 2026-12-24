package app.grapheneos.pdfviewer.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot

/**
 * Real frosted glass: content marked with [backdropSource] is recorded once into a GPU layer, and
 * glass surfaces (see [LiquidGlassLayer]) show the part of it that lies behind them, blurred and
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
