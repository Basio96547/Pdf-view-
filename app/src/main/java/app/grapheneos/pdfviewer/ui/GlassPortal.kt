package app.grapheneos.pdfviewer.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.min

/** The glass the finger touched last, on the screen: what opens next grows out of it. */
internal object GlassTouch {
    private var rect: Rect? = null
    private var at = 0L

    fun touched(c: LayoutCoordinates) {
        rect = c.boundsOnScreen()
        at = SystemClock.uptimeMillis()
    }

    /** Only a touch of a moment ago: a screen that opens by itself has no place to grow from. */
    fun recent(): Rect? = rect?.takeIf { SystemClock.uptimeMillis() - at < 1_500 }
}

internal fun LayoutCoordinates.boundsOnScreen(): Rect = Rect(positionOnScreen(), size.toSize())

/** Marks this as the place a screen grows out of, when [interaction] is pressed. */
@Composable
internal fun Modifier.growsFromHere(interaction: InteractionSource): Modifier {
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(interaction) {
        interaction.interactions.collect {
            if (it is PressInteraction.Press) place[0]?.takeIf { c -> c.isAttached }?.let(GlassTouch::touched)
        }
    }
    return onGloballyPositioned { place[0] = it }
}

/** The outline of a portal at [open] (0: the place it grows from, 1: the whole screen). Corners in px. */
internal fun portalOutline(from: Rect, whole: Rect, open: Float, corner: Float): RoundRect {
    val box = lerp(from, whole, open)
    val radius = min(corner, min(from.width, from.height) / 2) * (1 - open).coerceIn(0f, 1f) + corner * 2 * (open * (1 - open)).coerceAtLeast(0f)
    return RoundRect(box, CornerRadius(min(radius, min(box.width, box.height) / 2)))
}

private class PortalShape(private val outline: RoundRect) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(outline)
}

/**
 * Shows its content through a pane of glass that has grown to [open] from [from] (px of this element, null: from its middle).
 */
internal fun Modifier.portal(from: () -> Rect?, open: () -> Float): Modifier = this
    .graphicsLayer {
        val v = open()
        if (v < 0.999f) {
            val whole = Rect(Offset.Zero, size)
            shape = PortalShape(portalOutline(from() ?: whole.deflate(min(size.width, size.height) * 0.16f), whole, v, 44.dp.toPx()))
            clip = true
            alpha = (v * 6f).coerceIn(0f, 1f)
        }
    }
    .drawWithContent {
        drawContent()
        val v = open()
        val canvas = drawContext.canvas.nativeCanvas
        if (v < 0.999f && LiquidGlass.on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
            val whole = Rect(Offset.Zero, size)
            val o = portalOutline(from() ?: whole.deflate(size.minDimension * 0.16f), whole, v, 44.dp.toPx())
            // Only the lit edge of the glass: it has no tint of its own.
            GlassShader.pane(canvas, o.left, o.top, o.right, o.bottom, o.topLeftCornerRadius.x, 0, density)
        }
    }

/**
 * A screen over the current one that grows out of the glass that was touched and goes back into it. [content] gets the
 * function that closes it that way.
 */
@Composable
fun GlassDialog(onDismiss: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    val open = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val dismissed by rememberUpdatedState(onDismiss)
    var closing by remember { mutableStateOf<Job?>(null) }
    val close: () -> Unit = {
        if (closing == null) closing = scope.launch {
            open.animateTo(0f, spring(dampingRatio = 1f, stiffness = 420f), initialVelocity = 0f)
            dismissed()
        }
    }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.onSurface.luminance() < 0.5f
        LaunchedEffect(view, light) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            window.setDimAmount(0.2f)
            // This window covers the status bar, so the clock takes the ink of what is written here.
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
        LaunchedEffect(Unit) { open.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 190f)) }
        val touched = remember { GlassTouch.recent() }
        var here by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { here = it.positionOnScreen() }
                .portal(from = { touched?.translate(-here) }, open = { open.value })
        ) { content(close) }
    }
}
