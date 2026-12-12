package app.grapheneos.pdfviewer.ui

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.MotionEvent

/**
 * Automatic refresh rate: while the user touches the screen, and for a moment after so a fling can
 * glide out, the screen runs at its fastest rate (120 Hz and the like). Once everything has been
 * still for a while the app stops asking, and the phone goes back to its own choice, which is
 * usually slower and saves battery. Without asking, some phones keep apps at 60 Hz all the time.
 *
 * Feed it every touch from [Activity.dispatchTouchEvent] and call [stop] in onDestroy.
 */
class AutoRefreshRate(private val activity: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    private val release = Runnable { setFast(false) }
    private var fast = false

    /** The display mode with the fastest rate at the current resolution; 0 if there is no faster one. */
    private val fastestModeId: Int by lazy { fastestModeId(activity) }

    fun onTouch(event: MotionEvent) {
        if (fastestModeId == 0) return
        setFast(true)
        handler.removeCallbacks(release)
        val lifted = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        // After the finger lifts, a fling keeps the page moving for a second or two. While a finger
        // stays down, a long timeout only guards against a lost ACTION_UP.
        handler.postDelayed(release, if (lifted) IDLE_AFTER_LIFT_MS else IDLE_WHILE_DOWN_MS)
    }

    /** Drops the pending timer; the window that asked is going away, so its request goes too. */
    fun stop() {
        handler.removeCallbacks(release)
    }

    private fun setFast(value: Boolean) {
        if (fast == value) return
        fast = value
        val attributes = activity.window.attributes
        attributes.preferredDisplayModeId = if (value) fastestModeId else 0
        activity.window.attributes = attributes
    }

    private companion object {
        const val IDLE_AFTER_LIFT_MS = 3_000L
        const val IDLE_WHILE_DOWN_MS = 15_000L

        fun fastestModeId(activity: Activity): Int {
            val display = currentDisplay(activity) ?: return 0
            val current = display.mode
            val sameSize = display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            val fastest = sameSize.maxByOrNull { it.refreshRate } ?: return 0
            val slowest = sameSize.minOf { it.refreshRate }
            return if (fastest.refreshRate > slowest + 1f) fastest.modeId else 0
        }

        fun currentDisplay(activity: Activity): Display? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display
            } else {
                @Suppress("DEPRECATION")
                activity.windowManager.defaultDisplay
            }
        } catch (_: UnsupportedOperationException) {
            null
        }
    }
}
