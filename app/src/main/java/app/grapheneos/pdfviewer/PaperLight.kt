package app.grapheneos.pdfviewer

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Room light in lux and the luminance in cd/m² the page should then have: about that of a real sheet
 * lying in the same light, but never too dark to read. Between two rows it is interpolated.
 */
private val PAGE_LUMINANCE = listOf(
    5f to 10f, 50f to 40f, 100f to 60f, 300f to 105f, 500f to 160f, 1000f to 260f
)

/** In the evening and at night the page stays under this, whatever the lamps in the room. */
private const val EVENING_LUMINANCE = 50f

/**
 * Android does not say how bright a screen is at full brightness, so a usual value is assumed; the
 * person corrects it for their phone, and to taste, with the slider in the reading dialog.
 */
private const val ASSUMED_PANEL_LUMINANCE = 600f

/** Luminance of the paper sheet of `viewer/js/paper.js` as a part of pure white. */
private const val SHEET_LUMINANCE = 0.84f

/** Lowest brightness ever asked for. The darkest the panel can do is too dark for soft ink. */
private const val MIN_BRIGHTNESS = 0.01f

/** Range of the darker/lighter slider in photographic stops: each one halves or doubles the light. */
internal val LIGHT_SHIFT_RANGE = -1.5f..1.5f

/** Local hours counted as evening. The real sunset is unknown without the phone's location. */
internal fun isEvening(hour: Int): Boolean = hour >= 20 || hour < 6

/** Luminance of the page in cd/m² for a room light of [lux]. */
internal fun pageLuminance(lux: Float, evening: Boolean): Float {
    val upper = PAGE_LUMINANCE.indexOfFirst { lux <= it.first }
    val luminance = when {
        upper == 0 -> PAGE_LUMINANCE.first().second
        upper < 0 -> PAGE_LUMINANCE.last().second
        else -> {
            val (fromLux, from) = PAGE_LUMINANCE[upper - 1]
            val (toLux, to) = PAGE_LUMINANCE[upper]
            from + (to - from) * (lux - fromLux) / (toLux - fromLux)
        }
    }
    return if (evening) luminance.coerceAtMost(EVENING_LUMINANCE) else luminance
}

/** The window brightness (0-1) that gives the page [luminance], moved by the person's [shift]. */
internal fun windowBrightness(luminance: Float, shift: Float): Float =
    (luminance / (ASSUMED_PANEL_LUMINANCE * SHEET_LUMINANCE) * 2f.pow(shift)).coerceIn(MIN_BRIGHTNESS, 1f)

/**
 * Follows the room's light calmly. The page stays as it is until the light has clearly changed for a
 * few seconds, so a passing shadow or a flickering lamp does nothing; then it glides to the
 * luminance for the average light of that time. That also keeps sensors under the screen, which see
 * a little of the page's own light, from chasing it.
 */
internal class LightFollower {
    /** Luminance of the page now, in cd/m²; 0 before the first reading. */
    var luminance = 0f
        private set

    /** Nothing changes until the light does. */
    var settled = true
        private set

    private var averageLog = 0f
    private var gliding = false

    /** Seconds the light has called for a clearly lighter page, or as a negative number a darker one. */
    private var waited = 0f

    /** One step of [seconds] in a room light of [lux]. */
    fun step(lux: Float, evening: Boolean, seconds: Float) {
        val nowLog = ln(1f + lux.coerceAtLeast(0f))
        if (luminance == 0f) {
            averageLog = nowLog
            luminance = pageLuminance(lux, evening)
            return
        }
        averageLog += (nowLog - averageLog) * part(seconds, AVERAGE_SECONDS)
        val change = ln(pageLuminance(lux, evening) / luminance)
        waited = when {
            change > CLEAR_CHANGE -> waited.coerceAtLeast(0f) + seconds
            change < -CLEAR_CHANGE -> waited.coerceAtMost(0f) - seconds
            else -> 0f
        }
        if (abs(waited) >= PATIENCE_SECONDS) gliding = true
        if (gliding) {
            val distance = ln(pageLuminance(exp(averageLog) - 1f, evening) / luminance)
            luminance *= exp(distance * part(seconds, GLIDE_SECONDS))
            if (abs(distance) < ARRIVED) {
                gliding = false
                waited = 0f
            }
        }
        settled = !gliding && waited == 0f && abs(nowLog - averageLog) < SAME_LIGHT
    }

    /** The part of a remaining distance covered in [seconds] when it shrinks evenly with [constant]. */
    private fun part(seconds: Float, constant: Float): Float = 1f - exp(-seconds / constant)

    private companion object {
        const val AVERAGE_SECONDS = 2.5f
        const val PATIENCE_SECONDS = 3f
        const val GLIDE_SECONDS = 3f

        // Natural logarithms: 0.2 is a change of about a fifth, 0.02 of 2 %.
        const val CLEAR_CHANGE = 0.2f
        const val ARRIVED = 0.02f
        const val SAME_LIGHT = 0.05f
    }
}

/**
 * Lets the page follow the room's light: reads the light sensor and sets the brightness of the
 * activity's window, which needs no permission and leaves the phone's own setting alone.
 */
private class PaperLight(private val activity: Activity) : SensorEventListener {
    private val sensors = activity.getSystemService(SensorManager::class.java)
    private val sensor = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { step() }
    private var follower = LightFollower()
    private var lux = 0f

    var shift = 0f
        set(value) {
            field = value
            show()
        }

    fun start() {
        if (sensor != null) sensors?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    /** Gives the brightness back to the phone. */
    fun stop() {
        sensors?.unregisterListener(this)
        handler.removeCallbacks(tick)
        follower = LightFollower()
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
    }

    override fun onSensorChanged(event: SensorEvent) {
        lux = event.values[0]
        // While the page glides, the ticks take the new value along.
        if (follower.settled) step()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun step() {
        follower.step(lux, isEvening(LocalTime.now().hour), TICK_MS / 1000f)
        show()
        handler.removeCallbacks(tick)
        // The sensor is silent while the light stays the same; a slow tick still notices the evening.
        handler.postDelayed(tick, if (follower.settled) IDLE_TICK_MS else TICK_MS)
    }

    private fun show() {
        if (follower.luminance > 0f) setBrightness(windowBrightness(follower.luminance, shift))
    }

    private fun setBrightness(value: Float) {
        val attributes = activity.window.attributes
        val now = attributes.screenBrightness
        // Steps too small to see are not worth laying out the window for.
        if (value == now || (value > 0f && now > 0f && abs(value / now - 1f) < 0.005f)) return
        attributes.screenBrightness = value
        activity.window.attributes = attributes
    }

    private companion object {
        const val TICK_MS = 100L
        const val IDLE_TICK_MS = 60_000L
    }
}

/** Whether the phone can measure the room's light at all. */
fun hasLightSensor(context: Context): Boolean =
    context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_LIGHT) != null

/**
 * While [active] and the screen is in use, the brightness of [activity] follows the room's light,
 * [shift] stops darker or lighter than usual. Otherwise the phone decides, as without this.
 */
@Composable
fun FollowRoomLight(activity: Activity, active: Boolean, shift: Float) {
    val light = remember(activity) { PaperLight(activity) }
    SideEffect { light.shift = shift }
    LifecycleResumeEffect(light, active) {
        if (active) light.start()
        onPauseOrDispose { light.stop() }
    }
}
