package app.grapheneos.pdfviewer.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.grapheneos.pdfviewer.R

/**
 * Monochrome "ink": the glass UI has no accent colour, controls take the colour of the text, like
 * iOS 26 liquid glass in its clear style.
 */
val InkLight = Color(0xFF1C1C1E)
val InkDark = Color(0xFFF5F5F7)

private val LightColors = lightColorScheme(
    primary = InkLight,
    onPrimary = Color.White,
    primaryContainer = Color.White.copy(alpha = 0.8f),
    onPrimaryContainer = InkLight,
    secondary = Color(0xFF6E6E73),
    tertiary = Color(0xFF6E6E73),
    secondaryContainer = Color.White.copy(alpha = 0.7f),
    onSecondaryContainer = Color(0xFF1C1C1E),
    background = Color(0xFFF7F1E3),
    onBackground = Color(0xFF1C1C1E),
    surface = Color(0xFFFBF8F1),
    onSurface = Color(0xFF1C1C1E),
    surfaceVariant = Color(0xFFF0EBDF),
    onSurfaceVariant = Color(0xFF6E6E73),
    surfaceContainer = Color(0xFFFBF8F1),
    surfaceContainerHigh = Color(0xFFF7F3EA),
    outline = Color(0xFFC7C7CC),
    error = Color(0xFFFF3B30)
)

private val DarkColors = darkColorScheme(
    primary = InkDark,
    onPrimary = Color(0xFF1C1C1E),
    primaryContainer = Color.White.copy(alpha = 0.2f),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFAEAEB2),
    tertiary = Color(0xFFAEAEB2),
    secondaryContainer = Color.White.copy(alpha = 0.14f),
    onSecondaryContainer = Color.White,
    background = Color(0xFF0D1018),
    onBackground = Color.White,
    surface = Color(0xFF1C1C1E),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFAEAEB2),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF242426),
    outline = Color(0xFF48484A),
    error = Color(0xFFFF453A)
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
        typography = AppTypography,
        content = content
    )
}

/** Translucent dark glass for the reader's bar, which floats over the page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun darkTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color(0xFF1C1C1E).copy(alpha = 0.82f),
    titleContentColor = Color.White,
    actionIconContentColor = Color.White.copy(alpha = 0.9f),
    navigationIconContentColor = Color.White
)

/** Reader bar colours on top of [readerGlassBar], which draws the glass itself. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassTopAppBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    titleContentColor = Color.White,
    actionIconContentColor = Color.White.copy(alpha = 0.92f),
    navigationIconContentColor = Color.White
)
