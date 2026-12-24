package app.grapheneos.pdfviewer.ui

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.window.SplashScreen
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The way from the cover of a file in the library into the reader and back. The reader is a task of its own, whose opening
 * only the system can animate: it lets the page grow out of the cover. On the way back the reader itself shrinks into the
 * cover, over a picture of the library as it was left, and then the library takes its place.
 */
internal object FilePortal {
    private const val EXTRA = "app.grapheneos.pdfviewer.PORTAL"
    private var last = 0

    /** The opening that can still go back to its cover; 0 when there is none. */
    private var current by mutableIntStateOf(0)
    private var pictured = false
    private var picture: Bitmap? = null

    /** The cover, on the screen. */
    var cover = Rect.Zero
        private set

    /** The library opens [intent] from [cover]. The options for starting it. */
    fun open(library: Activity, intent: Intent, cover: Rect): Bundle? {
        this.cover = cover
        current = ++last
        pictured = false
        picture = null
        intent.putExtra(EXTRA, current)
        val view = library.window.decorView
        val at = IntArray(2).also(view::getLocationOnScreen)
        val options = ActivityOptions.makeClipRevealAnimation(
            view, cover.left.toInt() - at[0], cover.top.toInt() - at[1], cover.width.toInt(), cover.height.toInt()
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) options.setSplashScreenStyle(SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR)
        return options.toBundle()
    }

    /** The library is being left: remember what it looks like. */
    fun leaving(library: Activity) {
        val id = current
        val view = library.window.decorView
        if (id == 0 || pictured || view.width == 0 || view.height == 0) return
        pictured = true
        val copy = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(library.window, copy, { if (it == PixelCopy.SUCCESS && id == current) picture = copy }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            // The window has nothing to show any more: the reader closes without a portal.
        }
    }

    /** The library is gone, or the memory is needed: files close as usual. */
    fun forget() { current = 0; picture = null }

    /** The opening that started a reader with [intent], 0 for a file from elsewhere. */
    fun of(intent: Intent): Int = intent.getIntExtra(EXTRA, 0)

    fun canReturn(id: Int): Boolean = id != 0 && id == current

    /** The library as it was, if it still fits a window of this size. */
    fun picture(width: Int, height: Int): Bitmap? = picture?.takeIf { it.width == width && it.height == height }
}

/**
 * The reader that [opening] has started. On Back it shrinks into the cover it came from, following the finger of the back
 * gesture; [onBack] then gets whether the library is already in the picture.
 */
@Composable
internal fun FilePortalHost(opening: Int, onBack: (shrunk: Boolean) -> Unit, content: @Composable () -> Unit) {
    if (opening == 0) return content()
    val open = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    var library by remember { mutableStateOf<ImageBitmap?>(null) }
    // Outside of the content: the screen's own steps back come first.
    PredictiveBackHandler(enabled = FilePortal.canReturn(opening)) { gesture ->
        library = FilePortal.picture(view.width, view.height)?.asImageBitmap()
        val shrinks = library != null
        try {
            gesture.collect { if (shrinks) open.snapTo(1f - 0.2f * it.progress) }
            if (shrinks) open.animateTo(0f, spring(dampingRatio = 1f, stiffness = 260f))
            onBack(shrinks)
        } catch (e: CancellationException) {
            // The finger has taken it back.
            scope.launch {
                open.animateTo(1f, spring(dampingRatio = 1f, stiffness = 260f))
                library = null
            }
            throw e
        }
    }
    Box(Modifier.fillMaxSize()) {
        library?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Box(
            Modifier.fillMaxSize().portal(
                from = {
                    val at = IntArray(2).also(view::getLocationOnScreen)
                    FilePortal.cover.translate(-at[0].toFloat(), -at[1].toFloat())
                },
                open = { open.value }
            )
        ) { content() }
    }
}
