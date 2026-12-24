package app.grapheneos.pdfviewer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/** Capsule button of glass with free [content]. [prominent]: the main action, clearer glass that catches more light. */
@Composable
fun GlassAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    prominent: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    val surface = if (prominent) {
        style.copy(fillTop = style.selectedFill, fillBottom = if (style.dark) style.selectedFill else style.fillTop)
    } else {
        style
    }
    CompositionLocalProvider(LocalContentColor provides style.ink) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = modifier
                    .alpha(if (enabled) 1f else 0.45f)
                    .pressScale(interaction)
                    .glass(surface, CircleShape, elevation = if (prominent) 12.dp else 8.dp)
                    .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                content = content
            )
        }
    }
}

/** A menu of glass, dense enough for its list of words. */
@Composable
fun GlassMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = Color.Transparent,
        // The window of a menu keeps room for a shadow of 8 dp; a deeper one is cut off square.
        shadowElevation = 8.dp,
        modifier = Modifier.glass(floatingGlassStyle(), shape, elevation = 0.dp),
        content = content
    )
}

/** An icon button that is a drop of its own. */
@Composable
fun GlassDropButton(
    glass: GlassDrops,
    drop: Drop,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shown: Boolean = true,
    enabled: Boolean = true,
    size: Dp = 56.dp
) {
    GlassDrop(glass, drop, modifier.size(size), shown) {
        DropIcon(glass, drop, rememberVectorPainter(icon), label, onClick, Modifier.fillMaxSize(), enabled && shown)
    }
}

/** An icon button written on [drop], which swells under the finger. */
@Composable
fun DropIcon(
    glass: GlassDrops,
    drop: Drop,
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.size(48.dp),
    enabled: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    PressDrop(glass, drop, interaction)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .growsFromHere(interaction)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    ) {
        Icon(
            icon,
            contentDescription = label,
            // A button that is off keeps its shape on the glass but steps back.
            tint = LocalContentColor.current.copy(alpha = if (enabled) 1f else 0.35f)
        )
    }
}

/** Short messages at the bottom, on a pane of glass. */
@Composable
fun GlassSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { data ->
        val shape = RoundedCornerShape(26.dp)
        Text(
            data.visuals.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(12.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .glass(floatingGlassStyle(), shape, elevation = 14.dp)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        )
    }
}

/** An on/off switch: a glass track, and a drop that runs to the end it is on and fills with ink there. */
@Composable
fun GlassSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val style = glassStyle()
    val interaction = remember { MutableInteractionSource() }
    val on by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = GlassSpring.CALM, stiffness = 260f), label = "switch")
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width = 58.dp, height = 48.dp)
            .toggleable(checked, interaction, indication = null, role = Role.Switch, onValueChange = onCheckedChange)
    ) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.size(width = 54.dp, height = 32.dp).glass(style, CircleShape, elevation = 3.dp)
                // The track shows on white glass too, and darker when it is on.
                .background(style.ink.copy(alpha = 0.08f + 0.14f * on.coerceIn(0f, 1f)), CircleShape)
                .border(1.dp, style.ink.copy(alpha = 0.5f), CircleShape)
        ) {
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .offset { IntOffset((22.dp.toPx() * on).toInt(), 0) }
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(style.ink.copy(alpha = 0.45f + 0.55f * on.coerceIn(0f, 1f)))
            )
        }
    }
}

/** A line of settings: what it is, what it does, and its switch. The whole line can be touched. */
@Composable
fun SwitchRow(title: String, hint: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .toggleable(checked, remember { MutableInteractionSource() }, indication = null, role = Role.Switch, onValueChange = onCheckedChange)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        GlassSwitch(checked, onCheckedChange, Modifier.clearAndSetSemantics { })
    }
}

/** The pane of a text field. */
val GlassFieldShape = RoundedCornerShape(26.dp)

/** A text field written into a pane of glass. */
@Composable
fun GlassField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    icon: ImageVector? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = LocalTextStyle.current.writtenAs(value),
        // A label, not a placeholder: it still says what the field is once something is written in it.
        label = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = icon?.let { { Icon(it, contentDescription = null) } },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        keyboardOptions = keyboardOptions,
        shape = GlassFieldShape,
        colors = glassFieldColors(),
        modifier = modifier.glass(glassStyle(), GlassFieldShape, elevation = 6.dp)
    )
}

/** A text field that lies on glass brings no surface and no line of its own. */
@Composable
fun glassFieldColors(): TextFieldColors {
    val ink = LocalContentColor.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    return TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        disabledContainerColor = Color.Transparent,
        errorContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
        // Without a line to turn red, what is written does.
        errorTextColor = MaterialTheme.colorScheme.error,
        focusedTextColor = ink,
        unfocusedTextColor = ink,
        cursorColor = ink,
        focusedLabelColor = quiet,
        unfocusedLabelColor = quiet,
        focusedPlaceholderColor = quiet,
        unfocusedPlaceholderColor = quiet
    )
}

/** Thin rounded progress bar in the ink colour; null: nobody knows how far it is. */
@Composable
fun GlassProgress(progress: Float? = null) {
    val ink = LocalContentColor.current
    val modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
    if (progress == null) {
        LinearProgressIndicator(modifier, color = ink, trackColor = ink.copy(alpha = 0.15f), strokeCap = StrokeCap.Round)
    } else {
        LinearProgressIndicator({ progress }, modifier, color = ink, trackColor = ink.copy(alpha = 0.15f), strokeCap = StrokeCap.Round)
    }
}

/** What a screen says when it has nothing to show, or when something went wrong. */
@Composable
fun GlassMessage(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    GlassCard(modifier.fillMaxWidth()) { Text(text, style = MaterialTheme.typography.bodyMedium, color = color) }
}

/** The scrolling part of a screen: cards of glass one below the other, down past the bottom edge. */
@Composable
fun GlassList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxSize(),
        content = content
    )
}

/** A line inside a card that opens something. */
@Composable
fun GlassLine(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .wrapContentHeight()
            .padding(vertical = 6.dp)
    )
}
