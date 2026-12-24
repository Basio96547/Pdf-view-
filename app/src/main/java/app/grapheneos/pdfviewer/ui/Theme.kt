package app.grapheneos.pdfviewer.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R

/**
 * Monochrome "ink": the glass UI has no accent colour, controls take the colour of the text, like
 * iOS 26 liquid glass in its clear style.
 */
val InkLight = Color(0xFF1C1C1E)
val InkDark = Color(0xFFF5F5F7)

/** Second-rank text: as quiet as 4.5:1 allows on the backdrop and on its glass (GlassContrastTest). */
internal val QuietLight = Color(0xFF5C5C61)
internal val QuietDark = Color(0xFFBEBEC3)

/** The same on live glass, which takes up the colours of any page: 4.5:1 there asks for more (GlassContrastTest). */
internal val LiveQuietLight = Color(0xFF4F4F54)
internal val LiveQuietDark = Color(0xFFDEDEE2)

/** A right answer. The wrong one is the error colour. */
internal fun correctInk(dark: Boolean): Color = if (dark) Color(0xFF9BE8BE) else Color(0xFF125C39)

private val LightColors = lightColorScheme(
    primary = InkLight,
    onPrimary = Color.White,
    primaryContainer = Color.White.copy(alpha = 0.8f),
    onPrimaryContainer = InkLight,
    secondary = QuietLight,
    tertiary = QuietLight,
    secondaryContainer = Color.White.copy(alpha = 0.7f),
    onSecondaryContainer = Color(0xFF1C1C1E),
    background = Color(0xFFF7F1E3),
    onBackground = Color(0xFF1C1C1E),
    surface = Color(0xFFFBF8F1),
    onSurface = Color(0xFF1C1C1E),
    surfaceVariant = Color(0xFFF0EBDF),
    onSurfaceVariant = QuietLight,
    surfaceContainer = Color(0xFFFBF8F1),
    surfaceContainerHigh = Color(0xFFF7F3EA),
    outline = Color(0xFFC7C7CC),
    // Red that is still readable as text on light glass.
    error = Color(0xFF8C1D18)
)

private val DarkColors = darkColorScheme(
    primary = InkDark,
    onPrimary = Color(0xFF1C1C1E),
    primaryContainer = Color.White.copy(alpha = 0.2f),
    onPrimaryContainer = Color.White,
    secondary = QuietDark,
    tertiary = QuietDark,
    secondaryContainer = Color.White.copy(alpha = 0.14f),
    onSecondaryContainer = Color.White,
    background = Color(0xFF0D1018),
    onBackground = Color.White,
    surface = Color(0xFF1C1C1E),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = QuietDark,
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF242426),
    outline = Color(0xFF48484A),
    error = Color(0xFFFFDAD6)
)

/**
 * MiSans Arabic UI, the app's one typeface for Arabic and Latin text. It has a single weight; bold
 * and semibold text is drawn from it by the system. The few symbols it lacks (such as $ % @) come
 * from the system font.
 */
val AppFontFamily = FontFamily(Font(R.font.misans_arabic_ui, FontWeight.Normal))

private val AppTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = AppFontFamily),
        displayMedium = base.displayMedium.copy(fontFamily = AppFontFamily),
        displaySmall = base.displaySmall.copy(fontFamily = AppFontFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = AppFontFamily),
        headlineMedium = base.headlineMedium.copy(fontFamily = AppFontFamily),
        headlineSmall = base.headlineSmall.copy(fontFamily = AppFontFamily),
        titleLarge = base.titleLarge.copy(fontFamily = AppFontFamily),
        titleMedium = base.titleMedium.copy(fontFamily = AppFontFamily),
        titleSmall = base.titleSmall.copy(fontFamily = AppFontFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = AppFontFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = AppFontFamily),
        bodySmall = base.bodySmall.copy(fontFamily = AppFontFamily),
        labelLarge = base.labelLarge.copy(fontFamily = AppFontFamily),
        labelMedium = base.labelMedium.copy(fontFamily = AppFontFamily),
        labelSmall = base.labelSmall.copy(fontFamily = AppFontFamily)
    )
}

@Composable
fun PdfViewerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        typography = AppTypography
    ) {
        // Without this, writing that names no colour is black, also in the dark theme.
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
    }
}

/**
 * The style for [text] the user wrote or reads: where all of it is in the other script than the app's language, it runs in its
 * own direction (its question mark stands at its end), and keeps to the side the rest of the screen starts from.
 */
@Composable
internal fun TextStyle.writtenAs(text: String): TextStyle {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val letters = text.filter { it.isLetter() }
    val other = letters.isNotEmpty() && letters.none { (it in ARABIC_LETTERS) == rtl }
    return if (other) copy(textDirection = if (rtl) TextDirection.Ltr else TextDirection.Rtl, textAlign = TextAlign.End) else this
}

private val ARABIC_LETTERS = '\u0600'..'\u06FF'

/** Fields, menus and snackbars take their corners from here: round like the glass around them. */
private val AppShapes = Shapes(extraSmall = RoundedCornerShape(20.dp), small = RoundedCornerShape(20.dp))

private val LiveLightColors = LightColors.copy(onSurfaceVariant = LiveQuietLight)
private val LiveDarkColors = DarkColors.copy(onSurfaceVariant = LiveQuietDark)

/** The colours for what is written on [light] or dark glass, whatever the theme: the glass over a page goes by the page. */
@Composable
fun GlassTheme(light: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (light) LiveLightColors else LiveDarkColors, shapes = AppShapes, typography = AppTypography) {
        CompositionLocalProvider(LocalContentColor provides glassInk(light), content = content)
    }
}
