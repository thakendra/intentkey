package ai.intentkey.ime.ui

import ai.intentkey.ime.KeyboardPalette
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalPalette = staticCompositionLocalOf { KeyboardPalette.light(false) }

/** Material theme for keyboard panels, derived from the keyboard palette so both match. */
@Composable
fun ImeTheme(palette: KeyboardPalette, content: @Composable () -> Unit) {
    val accent = Color(palette.accent)
    val onAccent = Color(palette.onAccent)
    val surface = Color(palette.surface)
    val onSurface = Color(palette.onSurface)
    val scheme = if (palette.isDark) {
        darkColorScheme(
            primary = accent, onPrimary = onAccent, background = Color(palette.background),
            surface = surface, onSurface = onSurface, onSurfaceVariant = Color(palette.onSurfaceMuted),
            surfaceVariant = Color(palette.key), secondaryContainer = Color(palette.key), onSecondaryContainer = onSurface,
            outline = Color(palette.hint), error = Color(palette.removed),
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = onAccent, background = Color(palette.background),
            surface = surface, onSurface = onSurface, onSurfaceVariant = Color(palette.onSurfaceMuted),
            surfaceVariant = Color(palette.key), secondaryContainer = Color(palette.functionKey), onSecondaryContainer = onSurface,
            outline = Color(palette.hint), error = Color(palette.removed),
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
