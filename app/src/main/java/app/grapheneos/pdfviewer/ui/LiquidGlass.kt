package app.grapheneos.pdfviewer.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The «Liquid glass» switch in the library's menu. Off: the flat glass of before, with the same motion. */
object LiquidGlass {
    private const val PREFS = "glass"
    private const val KEY = "liquid"
    private var loaded = false
    private var wanted by mutableStateOf(true)

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        wanted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)
    }

    fun set(context: Context, on: Boolean) {
        loaded = true
        wanted = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    /** The glass is a shader, which Android has since version 13. */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val on: Boolean get() = supported && wanted
}

/** Android's own switch «Remove animations»: everything jumps to its place. */
internal fun motionAllowed(): Boolean = ValueAnimator.areAnimatorsEnabled()

/** Where a drop without a neighbour goes when it leaves. */
enum class DropExit { Shrink, Up, Down }

/**
 * One drop of glass: a rounded box whose place, size and light run on springs (dp of the [GlassDrops] it lives in). Drops that
 * come close melt into each other. [from]: the neighbour it comes out of and goes back into. [dense]: 0 clear, 1 dense enough
 * for a list of text.
 */
@Stable
class Drop internal constructor(val from: Drop?, val exit: DropExit, internal var dense: Float) {
    val x = GlassSpring()
    val y = GlassSpring()
    val w = GlassSpring()
    val h = GlassSpring()
    val r = GlassSpring()

    /** How far its edge reaches for a neighbour (dp); it starts wide when drops part and calms down. */
    val melt = GlassSpring(REST_MELT, 34f, 1f)

    /** The light of the AI running through it. */
    val glow = GlassSpring(0f, 60f, 1f)

    /** 1: light glass for dark ink, 0: navy glass for white ink. */
    val lite = GlassSpring(0f, 90f, 1f)
    val press = GlassSpring(0f, 420f, 0.45f)
    internal val all = arrayOf(x, y, w, h, r, melt, glow, lite, press)

    /** Its place at rest, read from the layout. */
    internal var home = Rect.Zero
    internal var shown = false
    internal var gone = true
    internal var radius = Float.NaN
    internal var k = 230f
    internal var zeta = GlassSpring.CALM

    /** Its writing is laid out: from the moment it is called until it has disappeared. */
    var present by mutableStateOf(false)
        internal set

    internal fun put(box: Rect, radius: Float) {
        x.set(box.center.x); y.set(box.center.y); w.set(box.width); h.set(box.height); r.set(radius)
    }

    internal fun to(box: Rect, radius: Float) {
        x.t = box.center.x; y.t = box.center.y; w.t = box.width; h.t = box.height; r.t = radius
        for (s in arrayOf(x, y, w, h, r)) { s.k = k; s.zeta = zeta }
    }

    /**
     * What it looks like now, into [o]: centre x, y, half width, half height, radius. A pressed drop swells, a small one
     * stretches along its way.
     */
    internal fun shape(o: FloatArray) {
        val f = 1 + press.v * SWELL
        val small = min(w.v, h.v) < 120f
        val sx = if (small) min(abs(x.s) / 3600f, 0.22f) else 0f
        val sy = if (small) min(abs(y.s) / 3600f, 0.22f) else 0f
        val ww = max(0f, w.v * f * (1 + sx - sy * 0.6f))
        val hh = max(0f, h.v * f * (1 + sy - sx * 0.6f))
        o[0] = x.v; o[1] = y.v; o[2] = ww / 2; o[3] = hh / 2; o[4] = min(r.v * f, min(ww, hh) / 2)
    }

    companion object {
        const val REST_MELT = 7f
        const val OPEN_MELT = 40f

        /** A pressed drop is this much larger. */
        const val SWELL = 0.09f
    }
}

/**
 * The drops of one screen and what moves them. Frames are asked for only while a spring moves or the light of the AI runs;
 * at rest nothing is drawn again.
 */
@Stable
class GlassDrops internal constructor(internal val px: Float, light: Boolean) {
    internal val drops = ArrayList<Drop>()
    internal var coordinates: LayoutCoordinates? = null

    /** Counts the frames; what draws the glass, or follows it, reads this. */
    internal var frame by mutableIntStateOf(0)
    internal var time = 0f
        private set

    /** Light glass with dark ink, or navy glass with white ink. */
    var light by mutableStateOf(light)
        private set

    /** The light leans toward the finger. */
    internal val lightX = GlassSpring(GlassLight.X, 60f)
    internal val lightY = GlassSpring(GlassLight.Y, 60f)

    private val calls = Channel<Unit>(Channel.CONFLATED)
    private val scratch = FloatArray(5)

    fun drop(from: Drop? = null, exit: DropExit = DropExit.Shrink, dense: Float = 0f): Drop =
        Drop(from, exit, dense).also { it.lite.set(if (light) 1f else 0f); drops.add(it) }

    internal fun remove(drop: Drop) { drops.remove(drop); wake() }

    internal fun wake() { calls.trySend(Unit) }

    /** Runs the springs for as long as the screen is there. */
    internal suspend fun run(calm: () -> Boolean = { !motionAllowed() }) {
        for (call in calls) {
            var last = 0L
            do {
                val more = withFrameNanos { now ->
                    val dt = if (last == 0L) 1 / 60f else min((now - last) / 1e9f, 0.05f)
                    last = now
                    step(dt, calm())
                }
            } while (more)
        }
    }

    /** One frame. [calm]: no animations, everything jumps to its end. True while something still moves. */
    internal fun step(dt: Float, calm: Boolean): Boolean {
        time += dt
        var moving = false
        for (d in drops) for (s in d.all) if (calm) s.set(s.t) else if (s.step(dt)) moving = true
        for (s in arrayOf(lightX, lightY)) if (calm) s.set(s.t) else if (s.step(dt)) moving = true
        for (d in drops) if (d.gone && d.present && d.x.still && d.y.still && d.w.still && d.h.still) d.present = false
        frame++
        return moving || (!calm && drops.any { it.glow.v > 0.02f })
    }

    /** Calls [d] or sends it away. Its place comes from the layout ([placed]). */
    internal fun show(d: Drop, shown: Boolean, radius: Float, k: Float, zeta: Float) {
        val changed = d.shown != shown || !(d.radius == radius || d.radius.isNaN() && radius.isNaN())
        d.shown = shown; d.radius = radius; d.k = k; d.zeta = zeta
        if (shown) d.present = true
        if (changed && !d.home.isEmpty) retarget(d)
    }

    /** The layout has put the writing of [d] at [box] (dp). */
    internal fun placed(d: Drop, box: Rect) {
        if (d.home == box) return
        d.home = box
        if (d.shown) retarget(d)
    }

    private fun retarget(d: Drop) {
        val round = min(d.home.width, d.home.height) / 2
        val radius = if (d.radius.isNaN()) round else min(d.radius, round)
        if (d.shown) {
            if (d.gone) {
                d.gone = false
                val f = d.from?.takeIf { !it.gone && it.w.v > 1f }
                if (f != null) { d.put(inner(f), 12f); part(d); part(f) }
                else if (d.w.v < 1f || d.exit == DropExit.Shrink) d.put(Rect(d.home.center, 0f).inflate(min(round, 12f)), 12f)
            }
            d.to(d.home, radius)
        } else if (!d.gone) {
            d.gone = true
            val f = d.from
            when {
                f != null && !f.gone -> { d.to(inner(f), 8f); part(f) }
                d.exit == DropExit.Up -> d.to(d.home.translate(0f, -d.home.bottom - 24f), radius)
                d.exit == DropExit.Down -> d.to(d.home.translate(0f, height() - d.home.top + 24f), radius)
                else -> d.to(Rect(d.home.center, 0f), 0f)
            }
        }
        wake()
    }

    private fun height() = (coordinates?.takeIf { it.isAttached }?.size?.height ?: 0) / px

    /** A small box in the middle of [f]: where a drop waits before it comes out, and disappears into. */
    private fun inner(f: Drop): Rect { val s = min(f.h.t, f.w.t) * 0.2f; return Rect(f.x.t - s, f.y.t - s, f.x.t + s, f.y.t + s) }

    private fun part(d: Drop) { d.melt.v = Drop.OPEN_MELT; d.melt.t = Drop.REST_MELT }

    /** All drops melt together or part: wider edges for a moment, so they flow instead of touching. */
    fun flow() { for (d in drops) part(d); wake() }

    fun press(d: Drop, on: Boolean) {
        d.press.t = if (on) 1f else 0f
        val width = (coordinates?.takeIf { it.isAttached }?.size?.width ?: 0) / px
        lightX.t = if (on && width > 0) (d.x.t / width - 0.5f) * 2 else GlassLight.X
        lightY.t = if (on) -0.6f else GlassLight.Y
        wake()
    }

    /** The light of the AI in [d], while the model writes. */
    fun glow(d: Drop, strength: Float) { if (d.glow.t != strength) { d.glow.t = strength; wake() } }

    internal fun lite(on: Boolean) {
        light = on
        for (d in drops) d.lite.t = if (on) 1f else 0f
        wake()
    }

    /**
     * How the writing of [d] goes with it, into [o]: move x, move y (dp), scale, strength. It fades while the drop is still
     * too small for it, and while it is still much larger: a drop on its way to another size shows neither writing.
     */
    internal fun follow(d: Drop, o: FloatArray) {
        o[0] = 0f; o[1] = 0f; o[2] = 1f; o[3] = 0f
        if (d.home.isEmpty) return
        d.shape(scratch)
        val zw = scratch[2] * 2 / d.home.width
        val zh = scratch[3] * 2 / d.home.height
        val z = min(zw, zh)
        o[0] = scratch[0] - d.home.center.x
        o[1] = scratch[1] - d.home.center.y
        o[2] = z.coerceIn(0.2f, 1.12f).let { if (abs(it - 1f) < 0.004f) 1f else it }
        o[3] = ((z - 0.5f) / 0.38f).coerceIn(0f, 1f) * ((1.38f - max(zw, zh)) / 0.18f).coerceIn(0f, 1f)
    }
}

/** Where the light comes from when nobody touches the glass. */
internal object GlassLight {
    const val X = -0.55f
    const val Y = -0.83f
}

/** The drops of a screen; [lite]: light glass for dark ink. */
@Composable
fun rememberGlassDrops(lite: Boolean): GlassDrops {
    val density = LocalDensity.current.density
    val glass = remember(density) { GlassDrops(density, lite) }
    LaunchedEffect(glass) { glass.run() }
    LaunchedEffect(glass, lite) { if (glass.light != lite) glass.lite(lite) }
    return glass
}

/** Declares one drop for as long as this is on the screen. */
@Composable
fun GlassDrops.rememberDrop(from: Drop? = null, exit: DropExit = DropExit.Shrink, dense: Float = 0f): Drop {
    val drop = remember(this) { drop(from, exit, dense) }
    SideEffect { if (drop.dense != dense) { drop.dense = dense; wake() } }
    DisposableEffect(this) { onDispose { remove(drop) } }
    return drop
}

/**
 * The glass of a screen: one see-through sheet over [backdrop] that draws all drops of [glass] in one picture. [content] holds
 * what is written on them ([GlassDrop]).
 */
@Composable
fun LiquidGlassLayer(
    glass: GlassDrops,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val liquid = LiquidGlass.on
    Box(
        modifier
            // A layer of its own: a moving drop does not draw the page again.
            .graphicsLayer()
            .onGloballyPositioned { glass.coordinates = it }
            .drawWithCache {
                val layers = List(MAX_GROUPS) { obtainGraphicsLayer() }
                val painter = GlassPainter(glass, layers)
                onDrawBehind {
                    glass.frame
                    painter.draw(this, backdrop, liquid)
                }
            }
    ) {
        GlassTheme(glass.light) { content() }
    }
}

/** More groups than this never stand apart on one screen; a further one joins the last. */
private const val MAX_GROUPS = 3

/** dp: enough to calm the page behind the words on the glass. */
private const val BLUR = 7f

private const val REACH = 40f

/** Draws the drops: groups that cannot touch each other get a picture each, so the empty page between them costs nothing. */
private class GlassPainter(private val glass: GlassDrops, private val layers: List<GraphicsLayer>) {
    private var program: Any? = null
    private val paint = Paint()
    private val shape = FloatArray(5)

    fun draw(scope: DrawScope, backdrop: Backdrop?, liquid: Boolean) {
        val groups = groupByReach(glass.drops.filter(::visible).map { it to reach(it) }, MAX_GROUPS)
        val whole = Rect(Offset.Zero, scope.size)
        groups.forEachIndexed { i, group ->
            val area = group.area.intersect(whole)
            if (area.width < 1f || area.height < 1f) return@forEachIndexed
            if (liquid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && scope.drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                liquid(scope, group.items, area, backdrop, layers[i])
            } else {
                plain(scope, group.items, area, backdrop, layers[i])
            }
        }
    }

    private fun visible(d: Drop): Boolean {
        d.shape(shape)
        return shape[2] >= 1.5f && shape[3] >= 1.5f && !(d.gone && !d.present)
    }

    private fun reach(d: Drop): Rect {
        d.shape(shape)
        val p = glass.px
        return Rect(
            (shape[0] - shape[2] - REACH) * p, (shape[1] - shape[3] - REACH) * p,
            (shape[0] + shape[2] + REACH) * p, (shape[1] + shape[3] + REACH) * p
        ).let { Rect(it.left.toInt().toFloat(), it.top.toInt().toFloat(), it.right.toInt().toFloat(), it.bottom.toInt().toFloat()) }
    }

    @androidx.annotation.RequiresApi(33)
    private fun liquid(scope: DrawScope, drops: List<Drop>, area: Rect, backdrop: Backdrop?, layer: GraphicsLayer) {
        val g = program as? GlassShader.Program ?: GlassShader.Program().also { program = it }
        g.n = min(drops.size, GlassShader.MAX)
        for (i in 0 until g.n) {
            val d = drops[i]
            d.shape(shape)
            g.set(i, shape[0], shape[1], shape[2], shape[3], shape[4], d.melt.v, d.glow.v, d.lite.v, d.dense)
        }
        val px = glass.px
        if (backdrop == null) {
            paint.shader = g.ready(px, 0f, 0f, GlassShader.STILL, 0, glass.lightX.v, glass.lightY.v, glass.time)
            scope.drawContext.canvas.nativeCanvas.drawRect(area.left, area.top, area.right, area.bottom, paint)
            return
        }
        behind(scope, layer, backdrop, area)
        val shader = g.ready(px, area.left, area.top, GlassShader.LIVE, 0, glass.lightX.v, glass.lightY.v, glass.time)
        layer.renderEffect = RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(shader, "bg"),
            RenderEffect.createBlurEffect(BLUR * px, BLUR * px, Shader.TileMode.CLAMP)
        ).asComposeRenderEffect()
        scope.drawLayer(layer)
    }

    /** The part of [backdrop] under [area], recorded into [layer]. */
    private fun behind(scope: DrawScope, layer: GraphicsLayer, backdrop: Backdrop, area: Rect) {
        val here = glass.coordinates?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
        val dx = backdrop.origin.x - here.x - area.left
        val dy = backdrop.origin.y - here.y - area.top
        with(scope) {
            layer.record(size = IntSize(area.width.toInt(), area.height.toInt())) {
                translate(dx, dy) { drawLayer(backdrop.layer) }
            }
        }
        layer.topLeft = IntOffset(area.left.toInt(), area.top.toInt())
    }

    /** Before Android 13, or with the switch off: every drop as the flat glass the app had. */
    private fun plain(scope: DrawScope, drops: List<Drop>, area: Rect, backdrop: Backdrop?, layer: GraphicsLayer) {
        val px = glass.px
        val bodies = drops.map { d ->
            d.shape(shape)
            d to RoundRect(
                Rect((shape[0] - shape[2]) * px, (shape[1] - shape[3]) * px, (shape[0] + shape[2]) * px, (shape[1] + shape[3]) * px),
                CornerRadius(shape[4] * px)
            )
        }
        val blurred = backdrop != null && backdropBlurSupported && scope.drawContext.canvas.nativeCanvas.isHardwareAccelerated
        if (blurred) {
            behind(scope, layer, backdrop, area)
            layer.renderEffect = BlurEffect(26 * px, 26 * px, TileMode.Clamp)
        }
        for ((d, body) in bodies) with(scope) {
            val path = Path().apply { addRoundRect(body) }
            if (blurred) clipPath(path) { drawLayer(layer) }
            val fill = if (d.lite.v > 0.5f) Color.White else Color(0xFF1C1C1E)
            val strength = if (!blurred) 0.92f else if (d.dense > 0.5f) 0.86f else 0.72f
            drawPath(path, fill.copy(alpha = strength))
            if (d.glow.v > 0.02f) drawPath(path, Color(0xFF7FA8F8).copy(alpha = 0.22f * d.glow.v))
            drawPath(path, Color.White.copy(alpha = if (d.lite.v > 0.5f) 0.9f else 0.3f), style = Stroke(1.dp.toPx()))
            if (d.lite.v > 0.5f) drawPath(path, Color.Black.copy(alpha = 0.10f), style = Stroke(0.5.dp.toPx()))
        }
    }
}

internal class ReachGroup<T>(val items: MutableList<T>, var area: Rect)

/** Items whose areas overlap, directly or through others, together; at most [most] groups. */
internal fun <T> groupByReach(items: List<Pair<T, Rect>>, most: Int): List<ReachGroup<T>> {
    val groups = ArrayList<ReachGroup<T>>()
    for ((item, area) in items) {
        val touching = groups.filter { it.area.overlaps(area) }
        val into = touching.firstOrNull() ?: ReachGroup(ArrayList<T>(), area).also { groups.add(it) }
        into.items.add(item)
        into.area = into.area.around(area)
        // The new one may have joined groups that stood apart.
        for (other in touching.drop(1)) { into.items.addAll(other.items); into.area = into.area.around(other.area); groups.remove(other) }
        while (true) {
            val next = groups.firstOrNull { it !== into && it.area.overlaps(into.area) } ?: break
            into.items.addAll(next.items); into.area = into.area.around(next.area); groups.remove(next)
        }
    }
    while (groups.size > most) {
        val last = groups.removeAt(groups.lastIndex)
        groups.last().let { it.items.addAll(last.items); it.area = it.area.around(last.area) }
    }
    return groups
}

private fun Rect.around(o: Rect) = Rect(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

/**
 * What is written on [drop]. The layout gives the drop its place ([modifier] sizes and aligns it), the writing follows the
 * drop on its way there. [shown] false: it leaves, and the writing goes when it has left. [radius]: corners at rest,
 * unspecified for a capsule. [speed] and [zeta]: how it moves.
 */
@Composable
fun GlassDrop(
    glass: GlassDrops,
    drop: Drop,
    modifier: Modifier = Modifier,
    shown: Boolean = true,
    radius: Dp = Dp.Unspecified,
    speed: Float = 230f,
    zeta: Float = GlassSpring.CALM,
    content: @Composable BoxScope.() -> Unit
) {
    SideEffect { glass.show(drop, shown, if (radius == Dp.Unspecified) Float.NaN else radius.value, speed, zeta) }
    if (!shown && !drop.present) return
    val follow = remember(drop) { FloatArray(4) }
    Box(
        modifier
            .onGloballyPositioned { c ->
                val layer = glass.coordinates?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                val at = layer.localPositionOf(c, Offset.Zero)
                val px = glass.px
                glass.placed(drop, Rect(at.x / px, at.y / px, (at.x + c.size.width) / px, (at.y + c.size.height) / px))
            }
            .graphicsLayer {
                glass.frame
                glass.follow(drop, follow)
                translationX = follow[0] * glass.px
                translationY = follow[1] * glass.px
                scaleX = follow[2]
                scaleY = follow[2]
                alpha = follow[3]
            }
            // A touch on the glass is not for what lies behind it. On its way out it is no longer there, for TalkBack too.
            .then(if (shown) Modifier.pointerInput(Unit) { } else Modifier.clearAndSetSemantics { }),
        content = content
    )
}

/** Ink on light glass, or on navy glass: near black or near white, never a hue. */
fun glassInk(lite: Boolean): Color = if (lite) InkLight else InkDark

/** The glass of [drop] swells under the finger of [interaction]. */
@Composable
fun PressDrop(glass: GlassDrops, drop: Drop, interaction: InteractionSource) {
    LaunchedEffect(glass, drop, interaction) {
        interaction.interactions.collect {
            when (it) {
                is PressInteraction.Press -> glass.press(drop, true)
                is PressInteraction.Release, is PressInteraction.Cancel -> glass.press(drop, false)
            }
        }
    }
}
