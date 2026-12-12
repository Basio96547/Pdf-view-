package app.grapheneos.pdfviewer.ui

import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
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
 * "Liquid glass" look: clear, colourless surfaces floating over a calm backdrop, with springy press
 * feedback. Each surface has a translucent fill, a specular sheen across its top, a lit rim and a
 * soft shadow. Bars that float over scrolling content ([glassChrome]) also blur what is behind them
 * (see Backdrop.kt); dialogs blur the screen behind them ([GlassAlertDialog]).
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
    val dark = isSystemInDarkTheme()
    return if (dark) {
        GlassStyle(
            fillTop = Color.White.copy(alpha = 0.16f),
            fillBottom = Color.White.copy(alpha = 0.07f),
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
    } else {
        GlassStyle(
            fillTop = Color.White.copy(alpha = 0.72f),
            fillBottom = Color.White.copy(alpha = 0.42f),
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
    }
}

/** A glass surface: translucent fill, sheen, lit rim and soft shadow, clipped to [shape]. */
fun Modifier.glass(style: GlassStyle, shape: Shape, elevation: Dp = 14.dp): Modifier = this
    .shadow(elevation, shape, ambientColor = style.shadow, spotColor = style.shadow)
    .clip(shape)
    .background(Brush.verticalGradient(listOf(style.fillTop, style.fillBottom)))
    .glassFinish(style, shape)

/** Sheen and rim shared by every glass surface. */
private fun Modifier.glassFinish(style: GlassStyle, shape: Shape): Modifier = this
    .drawBehind {
        drawRect(Brush.verticalGradient(0f to style.sheen, 0.5f to Color.Transparent))
    }
    .border(
        width = 1.dp,
        // Bright at the top-left and bottom-right corners, like light running around a glass edge.
        brush = Brush.linearGradient(
            listOf(style.edgeLight, style.edgeDark, style.edgeDark, style.edgeLight.copy(alpha = style.edgeLight.alpha * 0.6f)),
            start = Offset.Zero,
            end = Offset.Infinite
        ),
        shape = shape
    )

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
        .background(if (blurred) style.chromeBlurred else style.chromeSolid)
        .glassFinish(style, shape)
}

/** Springy shrink while pressed, like iOS controls. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, pressedScale: Float = 0.95f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
        label = "pressScale"
    )
    return this.scale(scale)
}

/**
 * Calm, slowly drifting colour field the glass floats on. With a [backdrop], the field and
 * [content] are recorded for the [overlay]'s glass bars to blur; the overlay is drawn on top.
 */
@Composable
fun GlassBackdrop(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isSystemInDarkTheme()
    val drift by rememberInfiniteTransition(label = "backdrop").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift"
    )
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
                        Offset(w * (0.15f + 0.2f * drift), h * (0.12f + 0.06f * drift)),
                        Offset(w * (0.95f - 0.25f * drift), h * (0.42f + 0.1f * drift)),
                        Offset(w * (0.3f + 0.3f * drift), h * (0.95f - 0.12f * drift))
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
        overlay()
    }
}

/** A floating glass card. Clickable cards shrink with a spring while pressed. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    var m = modifier
    if (onClick != null) m = m.pressScale(interaction, 0.97f)
    m = m.glass(style, shape)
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
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val contentColor = style.ink
    val base = modifier
        .alpha(if (enabled) 1f else 0.45f)
        .pressScale(interaction)
    // The main action is clearer glass that catches more light, not a coloured button.
    val surface = if (prominent) {
        base.glass(
            style.copy(
                fillTop = style.selectedFill,
                fillBottom = style.fillTop,
                sheen = style.sheen.copy(alpha = (style.sheen.alpha * 1.6f).coerceAtMost(1f))
            ),
            shape,
            elevation = 12.dp
        )
    } else {
        base.glass(style, shape, elevation = 8.dp)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = surface
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
            Box(Modifier.width(8.dp))
        }
        Text(
            text,
            color = contentColor,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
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
    size: Dp = 44.dp
) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.45f)
            .pressScale(interaction, 0.88f)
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
 * iOS style segmented control: a glass track with a selected pill that slides between options
 * with a spring.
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
    BoxWithConstraints(
        modifier = modifier
            .height(40.dp)
            .glass(style, RoundedCornerShape(50), elevation = 6.dp)
            .padding(3.dp)
    ) {
        val segment = maxWidth / options.size
        val offset by animateDpAsState(
            targetValue = segment * index,
            animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
            label = "segment"
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(segment)
                .fillMaxHeight()
                .shadow(4.dp, RoundedCornerShape(50), ambientColor = style.shadow, spotColor = style.shadow)
                .clip(RoundedCornerShape(50))
                .background(style.selectedFill)
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, (value, label) ->
                val color by animateColorAsState(
                    if (i == index) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "segmentText"
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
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
        style.copy(fillTop = Color(0xFF3A3A3C).copy(alpha = 0.95f), fillBottom = Color(0xFF2C2C2E).copy(alpha = 0.93f))
    } else {
        style.copy(fillTop = Color.White.copy(alpha = 0.94f), fillBottom = Color.White.copy(alpha = 0.82f))
    }
}

/** Shape of glass dialogs. */
val GlassDialogShape = RoundedCornerShape(30.dp)

/**
 * Fill of glass dialogs. Where the screen behind can be blurred it is lighter, so the blurred page
 * glows through; otherwise nearly opaque so the page does not hurt legibility.
 */
@Composable
fun glassDialogColor(): Color {
    val alpha = if (backdropBlurSupported) 0.78f else 0.96f
    return if (isSystemInDarkTheme()) Color(0xFF2C2C2E).copy(alpha = alpha) else Color(0xFFFDFBF7).copy(alpha = alpha)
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

/** Material alert dialog dressed as glass: rounded, translucent, blurring the screen behind. */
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
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            DialogBackgroundBlur()
            confirmButton()
        },
        modifier = modifier.clip(GlassDialogShape).glassFinish(glassStyle(), GlassDialogShape),
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = GlassDialogShape,
        containerColor = glassDialogColor(),
        tonalElevation = 0.dp,
        properties = properties
    )
}

private val ReaderBarShape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)

/** Dark glass for the reader's top bar: rounded lower corners, soft shadow and a lit lower edge. */
fun Modifier.readerGlassBar(): Modifier = this
    .shadow(16.dp, ReaderBarShape, ambientColor = Color.Black.copy(alpha = 0.4f), spotColor = Color.Black.copy(alpha = 0.4f))
    .clip(ReaderBarShape)
    .background(Brush.verticalGradient(listOf(Color(0xFF1C1C1E).copy(alpha = 0.88f), Color(0xFF2C2C2E).copy(alpha = 0.74f))))
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.22f))),
        shape = ReaderBarShape
    )
