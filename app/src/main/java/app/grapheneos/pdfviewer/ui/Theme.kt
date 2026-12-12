package app.grapheneos.pdfviewer.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** iOS system blue, light and dark variants. */
val IosBlue = Color(0xFF007AFF)
val IosBlueDark = Color(0xFF0A84FF)

private val LightColors = lightColorScheme(
    primary = IosBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E9FF),
    onPrimaryContainer = Color(0xFF002A5C),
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
    primary = IosBlueDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF0B3A73),
    onPrimaryContainer = Color(0xFFD9E9FF),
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

@Composable
fun PdfViewerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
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
