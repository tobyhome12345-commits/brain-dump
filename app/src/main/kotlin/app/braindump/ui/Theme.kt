package app.braindump.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val colors = darkColorScheme(
    primary = Color(0xFF86E0B8),
    onPrimary = Color(0xFF06281A),
    background = Color(0xFF101216),
    onBackground = Color(0xFFF2F3F5),
    surface = Color(0xFF101216),
    onSurface = Color(0xFFF2F3F5),
    surfaceVariant = Color(0xFF1C2027),
    onSurfaceVariant = Color(0xFFA9B0BC),
    surfaceContainer = Color(0xFF1C2027),
    surfaceContainerHigh = Color(0xFF242932),
    surfaceContainerHighest = Color(0xFF39414E),
    // The time picker uses these two pairs.
    primaryContainer = Color(0xFF2A3B36),
    onPrimaryContainer = Color(0xFF86E0B8),
    tertiaryContainer = Color(0xFF2A3B36),
    onTertiaryContainer = Color(0xFF86E0B8),
    secondary = Color(0xFFF2F3F5),
    secondaryContainer = Color(0xFF2A3B36),
    onSecondaryContainer = Color(0xFFF2F3F5),
    outline = Color(0xFF6B7380),
    outlineVariant = Color(0xFF2E343E),
    error = Color(0xFFFFB4A8),
    errorContainer = Color(0xFF3A2221),
    onErrorContainer = Color(0xFFFFDAD4),
)

/** One dot colour per list, going round again after the last one. */
val listColors = listOf(
    Color(0xFF86E0B8), Color(0xFFFFD479), Color(0xFFA9BEFF), Color(0xFFFF9E8A), Color(0xFF7FD6EE), Color(0xFFE6A8F0), Color(0xFFC9E265),
)

val whenColor = Color(0xFFA9BEFF)

@Composable
fun BrainDumpTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)

/** For things that should already be done. */
val lateColor = Color(0xFFFFB4A8)
