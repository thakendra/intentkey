package ai.intentkey.ui.theme

import ai.intentkey.data.ThemeMode
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Brand: gold (#D4AF37) on near-black. Dark is the signature look; light keeps a deeper gold for
// text and buttons so every text pair still meets WCAG AA (bright gold on white is only 2:1).
val BrandGold = Color(0xFFD4AF37)
val BrandBlack = Color(0xFF0A0A0A)

private val Light = lightColorScheme(
    primary = Color(0xFF8B6B00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF6E7B0),
    onPrimaryContainer = Color(0xFF2B2100),
    secondary = Color(0xFF5E5646),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEFE6CF),
    onSecondaryContainer = Color(0xFF221B0A),
    tertiary = Color(0xFF0B6B3A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF052E16),
    background = Color(0xFFFAF8F2),
    onBackground = Color(0xFF16140F),
    surface = Color(0xFFFAF8F2),
    onSurface = Color(0xFF16140F),
    surfaceVariant = Color(0xFFEEEADF),
    onSurfaceVariant = Color(0xFF4A4537),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F3EA),
    surfaceContainer = Color(0xFFF2EEE3),
    surfaceContainerHigh = Color(0xFFECE7DA),
    surfaceContainerHighest = Color(0xFFE6E0D1),
    inverseSurface = BrandBlack,
    inverseOnSurface = Color(0xFFF5EFDC),
    inversePrimary = BrandGold,
    outline = Color(0xFF7A7362),
    outlineVariant = Color(0xFFD6CFBD),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFDE2E1),
    onErrorContainer = Color(0xFF410E0B),
)

private val Dark = darkColorScheme(
    primary = BrandGold,
    onPrimary = BrandBlack,
    primaryContainer = Color(0xFF3A3012),
    onPrimaryContainer = Color(0xFFF3E3A8),
    secondary = Color(0xFFD9CFB4),
    onSecondary = Color(0xFF221B0A),
    secondaryContainer = Color(0xFF2E2A20),
    onSecondaryContainer = Color(0xFFEDE6D3),
    tertiary = Color(0xFF7EE2A8),
    onTertiary = Color(0xFF052E16),
    tertiaryContainer = Color(0xFF14532D),
    onTertiaryContainer = Color(0xFFD1FAE5),
    background = BrandBlack,
    onBackground = Color(0xFFF2F0EA),
    surface = BrandBlack,
    onSurface = Color(0xFFF2F0EA),
    surfaceVariant = Color(0xFF2A2822),
    onSurfaceVariant = Color(0xFFCAC4B4),
    surfaceContainerLowest = Color(0xFF151513),
    surfaceContainerLow = Color(0xFF181816),
    surfaceContainer = Color(0xFF1C1B18),
    surfaceContainerHigh = Color(0xFF24231F),
    surfaceContainerHighest = Color(0xFF2E2C27),
    inverseSurface = BrandGold,
    inverseOnSurface = BrandBlack,
    inversePrimary = Color(0xFF8B6B00),
    outline = Color(0xFF948E7E),
    outlineVariant = Color(0xFF3E3B33),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun IntentKeyTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, content = content)
}
