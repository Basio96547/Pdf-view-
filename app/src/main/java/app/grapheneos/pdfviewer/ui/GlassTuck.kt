package app.grapheneos.pdfviewer.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalContext

/** Whether scrolling has swallowed a bar of drops into its small pill. */
@Stable
class GlassTuck {
    var tucked by mutableStateOf(false)
        private set
    private var mark = 0f

    /** The finger has scrolled to [y] dp: down swallows the bar, up lets it out again. */
    fun scrolled(y: Float) {
        val d = y - mark
        when {
            y < 8f || d < -26f -> { mark = y; tucked = false }
            d > 26f -> { mark = y; tucked = true }
            // The way back counts from the furthest point.
            tucked == d > 0 -> mark = y
        }
    }

    /** What is below was moved by something else than a finger (a jump, another zoom): the bar stays as it is. */
    fun moved(y: Float) { mark = y }

    fun untuck() { tucked = false }

    /** Follows a scrolling list. [atTop]: it cannot be pulled down any further, which always lets the bar out. */
    fun follow(density: Float, atTop: () -> Boolean): NestedScrollConnection = object : NestedScrollConnection {
        private var y = 0f

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            y = if (atTop()) 0f else y - consumed.y / density
            if (consumed.y != 0f) scrolled(y)
            return Offset.Zero
        }
    }
}

/** With TalkBack nothing is tucked away: what is not on the screen cannot be found. */
@Composable
internal fun rememberTouchExploration(): Boolean {
    val context = LocalContext.current
    return remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
}
