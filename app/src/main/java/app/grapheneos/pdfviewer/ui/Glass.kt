package app.grapheneos.pdfviewer.ui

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
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * "Liquid glass" look: translucent, softly lit surfaces floating over a calm colour backdrop,
 * with springy press feedback. Real background blur is not available for Compose content, so the
 * glass is made of a translucent fill, a light edge and a soft shadow.
 */
@Immutable
data class GlassStyle(
    val fillTop: Color,
    val fillBottom: Color,
    val edgeLight: Color,
    val edgeDark: Color,
    val shadow: Color,
    val selectedFill: Color,
    val accent: Color,
    val dark: Boolean
)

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
            accent = IosBlueDark,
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
            accent = IosBlue,
            dark = false
        )
    }
}

/** A glass surface: translucent fill, lit edge and soft shadow, clipped to [shape]. */
fun Modifier.glass(style: GlassStyle, shape: Shape, elevation: Dp = 14.dp): Modifier = this
    .shadow(elevation, shape, ambientColor = style.shadow, spotColor = style.shadow)
    .clip(shape)
    .background(Brush.verticalGradient(listOf(style.fillTop, style.fillBottom)))
    .border(
        width = 1.dp,
        brush = Brush.linearGradient(
            listOf(style.edgeLight, style.edgeDark, style.edgeLight.copy(alpha = style.edgeLight.alpha * 0.5f)),
            start = Offset.Zero,
            end = Offset.Infinite
        ),
        shape = shape
    )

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

/** Calm, slowly drifting colour field the glass floats on. */
@Composable
fun GlassBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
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
    Box(
        modifier = modifier
            .fillMaxSize()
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
    val contentColor = when {
        prominent -> Color.White
        else -> style.accent
    }
    val base = modifier
        .alpha(if (enabled) 1f else 0.45f)
        .pressScale(interaction)
    val surface = if (prominent) {
        base
            .shadow(12.dp, shape, ambientColor = style.accent.copy(alpha = 0.4f), spotColor = style.accent.copy(alpha = 0.4f))
            .clip(shape)
            .background(Brush.verticalGradient(listOf(style.accent.copy(alpha = 0.95f), style.accent)))
            .border(1.dp, Color.White.copy(alpha = 0.35f), shape)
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
        Icon(icon, contentDescription = contentDescription, tint = MaterialTheme.colorScheme.onSurface)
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
