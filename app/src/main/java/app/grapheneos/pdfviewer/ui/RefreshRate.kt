package app.grapheneos.pdfviewer.ui

import android.app.Activity
import android.os.Build
import android.view.Display

/**
 * Asks for the screen's fastest refresh rate (120 Hz and the like) at its current resolution.
 * Without asking, some phones keep apps at 60 Hz, and scrolling and zooming look choppy. The
 * system can still lower the rate, for example in battery saver.
 */
fun Activity.preferHighRefreshRate() {
    val display = currentDisplay() ?: return
    val current = display.mode
    val fastest = display.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .maxByOrNull { it.refreshRate }
        ?: return
    val attributes = window.attributes
    if (attributes.preferredDisplayModeId != fastest.modeId) {
        attributes.preferredDisplayModeId = fastest.modeId
        window.attributes = attributes
    }
}

private fun Activity.currentDisplay(): Display? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display
    } else {
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay
    }
} catch (_: UnsupportedOperationException) {
    null
}
