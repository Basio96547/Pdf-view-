package app.grapheneos.pdfviewer.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * "Liquid glass" look: clear, colourless surfaces floating over a calm backdrop, that swell under
 * the finger. From Android 13 a surface is a pane of the shared glass shader (GlassShader.kt): a
 * tint of its own and a rim that catches the light. Before, and with the «Liquid glass» switch off,
 * it is a translucent fill with a sheen and a lit rim. Bars that float over scrolling content are
 * drops ([LiquidGlassLayer]) or a [glassChrome]; dialogs blur the screen behind them
 * ([GlassAlertDialog]).
 *
 * There is no accent colour: icons and controls use the text colour ([GlassStyle.ink]).
 */
@Immutable
data class GlassStyle(
    val fillTop: Color,
    val fillBottom: Color,
    val edgeLight: Color,
    val edgeDark: Color,
    val shadow: Color,
    val selectedFill: Color,
    /** Colour of icons, controls and text on glass: near black or near white, never a hue. */
    val ink: Color,
    /** Highlight across the top of a surface, where light would catch curved glass. */
    val sheen: Color,
    /** Fill of bars that blur the content behind them, and the fill used without blur support. */
    val chromeBlurred: Color,
    val chromeSolid: Color,
    val dark: Boolean
) {
    /** Kept for existing callers: the accent of the glass UI is its ink. */
    val accent: Color get() = ink
}

@Composable
fun glassStyle(): GlassStyle {
    // From the colours in use, not from the system: glass over a white page is light in a dark theme too.
    val dark = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    return if (dark) DarkGlass else LightGlass
}

// The fills keep text on them at 4.5:1 or better over every part of the backdrop (GlassContrastTest).
internal val DarkGlass = GlassStyle(
    fillTop = Color(0xFF2A3246).copy(alpha = 0.62f),
    fillBottom = Color(0xFF222A3D).copy(alpha = 0.56f),
    edgeLight = Color.White.copy(alpha = 0.38f),
    edgeDark = Color.White.copy(alpha = 0.06f),
    shadow = Color.Black.copy(alpha = 0.45f),
    selectedFill = Color.White.copy(alpha = 0.24f),
    ink = InkDark,
    sheen = Color.White.copy(alpha = 0.10f),
    chromeBlurred = Color(0xFF1C1C1E).copy(alpha = 0.42f),
    chromeSolid = Color(0xFF1C1C1E).copy(alpha = 0.9f),
    dark = true
)

internal val LightGlass = GlassStyle(
    fillTop = Color.White.copy(alpha = 0.72f),
    fillBottom = Color.White.copy(alpha = 0.52f),
    edgeLight = Color.White.copy(alpha = 0.95f),
    edgeDark = Color.White.copy(alpha = 0.25f),
    shadow = Color(0xFF6B5B3E).copy(alpha = 0.18f),
    selectedFill = Color.White.copy(alpha = 0.95f),
    ink = InkLight,
    sheen = Color.White.copy(alpha = 0.55f),
    chromeBlurred = Color.White.copy(alpha = 0.38f),
    chromeSolid = Color(0xFFFBF8F1).copy(alpha = 0.92f),
    dark = false
)

/**
 * A glass surface with the shape of [shape], its own tint and a soft shadow. While [glow] shines,
 * the light of the AI runs through it.
 */
fun Modifier.glass(style: GlassStyle, shape: Shape, elevation: Dp = 14.dp, glow: GlassGlow? = null): Modifier = this
    .shadow(elevation, shape, ambientColor = style.shadow, spotColor = style.shadow)
    .clip(shape)
    .glassFinish(style, shape, glow)

/** The body of every glass surface: the shader's pane, or the flat fill, sheen and rim without it. */
private fun Modifier.glassFinish(style: GlassStyle, shape: Shape, glow: GlassGlow? = null): Modifier {
    val liquid = LiquidGlass.on
    val tint = lerp(style.fillTop, style.fillBottom, 0.5f).toArgb()
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val round = (outline as? Outline.Rounded)?.roundRect
        val radius = round?.let { maxOf(it.topLeftCornerRadius.x, it.topRightCornerRadius.x, it.bottomLeftCornerRadius.x, it.bottomRightCornerRadius.x) } ?: 0f
        // The shader rounds all four corners: a side with square ones is drawn beyond the edge (and clipped).
        val top = if (round != null && round.topLeftCornerRadius.x + round.topRightCornerRadius.x == 0f) -radius else 0f
        val bottom = if (round != null && round.bottomLeftCornerRadius.x + round.bottomRightCornerRadius.x == 0f) size.height + radius else size.height
        val fill = Brush.verticalGradient(listOf(style.fillTop, style.fillBottom))
        val sheen = Brush.verticalGradient(0f to style.sheen, 0.5f to Color.Transparent)
        // Bright at the top-left and bottom-right corners, like light running around a glass edge.
        val rim = Brush.linearGradient(
            listOf(style.edgeLight, style.edgeDark, style.edgeDark, style.edgeLight.copy(alpha = style.edgeLight.alpha * 0.6f)),
            start = Offset.Zero,
            end = Offset.Infinite
        )
        val edge = Stroke(2.dp.toPx())
        onDrawBehind {
            glow?.frame
            val canvas = drawContext.canvas.nativeCanvas
            val light = glow?.strength ?: 0f
            if (liquid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
                GlassShader.pane(canvas, 0f, top, size.width, bottom, radius, tint, density, light, glow?.time ?: 0f)
            } else {
                drawRect(fill)
                drawRect(sheen)
                // Half of the stroke is clipped away with the shape.
                drawOutline(outline, rim, style = edge)
                if (light > 0f) drawRect(GlowFlat, alpha = light)
            }
        }
    }
}

/** The light of the AI where the shader is missing. */
private val GlowFlat = Brush.linearGradient(listOf(Color(0xFF4FC2F7).copy(alpha = 0.3f), Color(0xFFA16EFA).copy(alpha = 0.3f)))

/** The light that runs through a surface while the model writes; frames only while it shines. */
@Stable
class GlassGlow internal constructor() {
    private val spring = GlassSpring(0f, 60f, 1f)
    internal var frame by mutableIntStateOf(0)
    internal var time = 0f
    internal val strength: Float get() = spring.v

    internal suspend fun run(on: Boolean) {
        spring.t = if (on) 1f else 0f
        var last = 0L
        do {
            val more = withFrameNanos { now ->
                val dt = if (last == 0L) 1 / 60f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                val calm = !motionAllowed()
                val moving = if (calm) { spring.set(spring.t); false } else spring.step(dt)
                time += dt
                frame++
                moving || (on && !calm)
            }
        } while (more)
    }
}

/** [writing]: the model is writing into the surface that draws this glow. */
@Composable
fun rememberGlassGlow(writing: Boolean): GlassGlow {
    val glow = remember { GlassGlow() }
    LaunchedEffect(writing) { if (writing || glow.strength > 0f) glow.run(writing) }
    return glow
}

/**
 * Glass for bars that float over scrolling content: blurs [backdrop] behind it where the phone
 * supports it, otherwise a dense fill keeps the content below from showing through.
 */
@Composable
fun Modifier.glassChrome(backdrop: Backdrop?, shape: Shape, elevation: Dp = 12.dp): Modifier {
    val style = glassStyle()
    val blurred = backdrop != null && backdropBlurSupported
    return this
        .shadow(elevation, shape, ambientColor = style.shadow, spotColor = style.shadow)
        .backdropBlur(backdrop, shape)
        .clip(shape)
        .then(if (blurred) Modifier else Modifier.background(style.chromeSolid))
        .glassFinish(if (blurred) style.copy(fillTop = style.chromeBlurred, fillBottom = style.chromeBlurred) else style, shape)
}

/**
 * Swells while pressed, like a drop under a finger: by [swell], but never by more than a few dp on
 * a wide surface. Remembers where the finger was, so that a screen that opens grows out of it.
 */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, swell: Float = Drop.SWELL): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 420f),
        label = "press"
    )
    return this
        .growsFromHere(interaction)
        .graphicsLayer {
            val scale = 1 + press * minOf(swell, 12.dp.toPx() / size.width.coerceAtLeast(1f))
            scaleX = scale
            scaleY = scale
        }
}

/**
 * Calm colour field the glass floats on. With a [backdrop], the field and [content] are recorded
 * for the [overlay]'s glass bars to blur; the overlay is drawn on top.
 *
 * The field stands still: a drifting one redrew the whole screen and its blur on every frame, even
 * with nothing else moving, which made scrolling stutter and drained the battery.
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isSystemInDarkTheme()
    val base = if (dark) {
        listOf(Color(0xFF0D1018), Color(0xFF151A27))
    } else {
        // Warm paper at the top keeps the eye-friendly feel of the reader.
        listOf(Color(0xFFF7F1E3), Color(0xFFEDEFF7))
    }
    val blobs = if (dark) {
        listOf(Color(0xFF2C55A8), Color(0xFF6A3FA8), Color(0xFF9A6A2E))
    } else {
        listOf(Color(0xFFFFD6A5), Color(0xFFA9C8FF), Color(0xFFE2C9FF))
    }
    val blobAlpha = if (dark) 0.42f else 0.55f
    Box(modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.backdropSource(backdrop) else Modifier)
                .drawBehind {
                    drawRect(Brush.verticalGradient(base))
                    val w = size.width
                    val h = size.height
                    val r = maxOf(w, h) * 0.55f
                    val centers = listOf(
                        Offset(w * 0.25f, h * 0.15f),
                        Offset(w * 0.825f, h * 0.47f),
                        Offset(w * 0.45f, h * 0.89f)
                    )
                    centers.forEachIndexed { i, c ->
                        drawCircle(
                            Brush.radialGradient(
                                listOf(blobs[i].copy(alpha = blobAlpha), Color.Transparent),
                                center = c,
                                radius = r
                            ),
                            radius = r,
                            center = c
                        )
                    }
                },
            content = content
        )
        // What scrolls away fades out under the clock instead of running into it.
        val inset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(inset * 1.4f)
                .background(Brush.verticalGradient(0f to base[0].copy(alpha = 0.92f), 0.6f to base[0].copy(alpha = 0.7f), 1f to Color.Transparent))
        )
        overlay()
    }
}

/** A floating glass card. Clickable cards swell while pressed; [glow] is the light of the AI in it. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    glow: GlassGlow? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    var m = modifier
    if (onClick != null) m = m.pressScale(interaction)
    m = m.glass(style, shape, glow = glow)
    if (onClick != null) {
        m = m.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
    }
    Box(modifier = m.padding(contentPadding), content = content)
}

/** Capsule glass button with an optional icon; the main control of the glass UI. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    prominent: Boolean = false
) {
    GlassAction(onClick, modifier, enabled, prominent) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Box(Modifier.width(8.dp))
        }
        Text(text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Round glass icon button, like the floating buttons of iOS. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 48.dp
) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            // Never smaller than a finger needs.
            .size(maxOf(size, 48.dp))
            .alpha(if (enabled) 1f else 0.45f)
            .pressScale(interaction)
            .glass(style, CircleShape, elevation = 8.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
    ) {
        Icon(icon, contentDescription = contentDescription, tint = style.ink)
    }
}

/**
 * iOS style segmented control: a glass track, and a drop that flows under the chosen word.
 */
@Composable
fun <T> GlassSegmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val style = glassStyle()
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val ink = MaterialTheme.colorScheme.onSurface
    // The drop is light glass in both themes, so the chosen word on it is always dark.
    val glass = rememberGlassDrops(lite = true)
    val drop = glass.rememberDrop(dense = 1f)
    LiquidGlassLayer(glass, backdrop = null, modifier = modifier.height(48.dp).glass(style, CircleShape, elevation = 6.dp)) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(3.dp)) {
            val segment = maxWidth / options.size
            GlassDrop(
                glass, drop,
                modifier = Modifier.offset(x = segment * index).width(segment).fillMaxHeight(),
                speed = 260f
            ) {}
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 3.dp).selectableGroup()) {
            options.forEachIndexed { i, (value, label) ->
                val color by animateColorAsState(
                    if (i == index) InkLight else ink,
                    label = "segmentText"
                )
                val interaction = remember { MutableInteractionSource() }
                PressDrop(glass, drop, interaction)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = i == index,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Tab
                        ) { onSelect(value) }
                ) {
                    Text(
                        label,
                        color = color,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (i == index) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** A row of content laid out on a glass capsule (used for bars). */
@Composable
fun GlassBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val style = glassStyle()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .fillMaxWidth()
                .glass(style, RoundedCornerShape(50), elevation = 10.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            content = content
        )
    }
}

/** Denser glass for things that float over the page itself (selection menu), so text stays readable. */
@Composable
fun floatingGlassStyle(): GlassStyle {
    val style = glassStyle()
    return if (style.dark) {
        style.copy(fillTop = Color(0xFF2A3246).copy(alpha = 0.96f), fillBottom = Color(0xFF232838).copy(alpha = 0.94f))
    } else {
        style.copy(fillTop = Color.White.copy(alpha = 0.95f), fillBottom = Color.White.copy(alpha = 0.91f))
    }
}

/** Shape of glass dialogs. */
val GlassDialogShape = RoundedCornerShape(30.dp)

/**
 * Fill of glass dialogs. Where the screen behind can be blurred it is lighter, so the blurred page
 * glows through; otherwise (also in battery saver, which switches that blur off) nearly opaque so
 * the page does not hurt legibility.
 */
@Composable
fun glassDialogColor(): Color {
    val context = LocalContext.current
    val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        context.getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
    val alpha = if (blurs) 0.78f else 0.96f
    return if (glassStyle().dark) Color(0xFF232838).copy(alpha = alpha) else Color(0xFFFDFBF7).copy(alpha = alpha)
}

/**
 * Blurs everything behind the dialog this is placed in (Android 12 and later, when the phone allows
 * cross-window blur), instead of only dimming it.
 */
@Composable
fun DialogBackgroundBlur(radius: Dp = 36.dp) {
    if (!backdropBlurSupported) return
    val view = LocalView.current
    val px = with(LocalDensity.current) { radius.roundToPx() }
    DisposableEffect(view, px) {
        var parent = view.parent
        while (parent != null && parent !is DialogWindowProvider) parent = parent.parent
        (parent as? DialogWindowProvider)?.window?.let { window ->
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = px }
            window.setDimAmount(0.18f)
        }
        onDispose {}
    }
}

/** Material alert dialog dressed as glass: a pane that swells into place, blurring the screen behind. */
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties()
) {
    val fill = glassDialogColor()
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            DialogBackgroundBlur()
            confirmButton()
        },
        modifier = modifier
            .swellIn()
            .clip(GlassDialogShape)
            .glassFinish(glassStyle().copy(fillTop = fill, fillBottom = fill), GlassDialogShape),
        // Two drops of glass that touch read as one button.
        dismissButton = dismissButton?.let { { Box(Modifier.padding(end = 8.dp)) { it() } } },
        title = title,
        text = text,
        shape = GlassDialogShape,
        // The pane behind it is the surface.
        containerColor = Color.Transparent,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        properties = properties
    )
}

/** A surface that has just appeared swells to its size once, like a drop. */
@Composable
internal fun Modifier.swellIn(): Modifier {
    val size = remember { Animatable(0f) }
    LaunchedEffect(Unit) { size.animateTo(1f, spring(dampingRatio = GlassSpring.CALM, stiffness = 230f)) }
    return graphicsLayer {
        val scale = 0.86f + 0.14f * size.value
        scaleX = scale
        scaleY = scale
        alpha = (size.value * 2.5f).coerceIn(0f, 1f)
    }
}
