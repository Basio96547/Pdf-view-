package app.grapheneos.pdfviewer.ui

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A value that runs to its target [t] like a weight on a spring: [k] is how hard the spring pulls, [zeta] how soon it calms
 * down (1: no overshoot). The glass moves on these instead of fixed durations, so a target that changes half way (a bar that is
 * called back while it is leaving) turns round smoothly with the speed [s] it has.
 */
class GlassSpring(var v: Float = 0f, var k: Float = 230f, var zeta: Float = CALM) {
    var t = v
    var s = 0f

    fun set(value: Float) { v = value; t = value; s = 0f }
    val still get() = abs(v - t) < 0.03f && abs(s) < 0.3f

    /** [dt] seconds, in steps short enough for the stiffest spring here. True while it still moves. */
    fun step(dt: Float): Boolean {
        if (still) { v = t; s = 0f; return false }
        val n = maxOf(1, (dt / 0.004f).toInt() + 1)
        val h = dt / n
        val c = 2 * zeta * sqrt(k)
        repeat(n) { s += (-k * (v - t) - c * s) * h; v += s * h }
        return true
    }

    companion object {
        /** The calm of the approved design: one small overshoot, then rest. */
        const val CALM = 0.62f
    }
}
