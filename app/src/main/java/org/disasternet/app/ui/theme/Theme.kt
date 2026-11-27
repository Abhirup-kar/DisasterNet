package org.disasternet.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val SlateNavy = Color(0xFF0D2C3A)
val EmergencyTeal = Color(0xFF0E7C7B)
val SosCrimson = Color(0xFFC81E1E)
val SafeGreen = Color(0xFF15803D)
val WarningAmber = Color(0xFFB45309)

val HighContrastAmber = Color(0xFFFFB300)
val HighContrastSos = Color(0xFFFF3B30)
val HighContrastSafe = Color(0xFF00E676)

val LocalEmergencyMode = staticCompositionLocalOf { false }

private val StandardLightColors = lightColorScheme(
    primary = EmergencyTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F1F0),
    onPrimaryContainer = SlateNavy,
    secondary = SlateNavy,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2ECF0),
    onSecondaryContainer = SlateNavy,
    tertiary = WarningAmber,
    onTertiary = Color.White,
    error = SosCrimson,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF334155),
    outline = Color(0xFF94A3B8)
)

private val EmergencyHighContrastColors = darkColorScheme(
    primary = HighContrastAmber,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF332400),
    onPrimaryContainer = Color.White,
    secondary = Color.White,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF1F1F1F),
    onSecondaryContainer = Color.White,
    tertiary = HighContrastSafe,
    onTertiary = Color.Black,
    error = HighContrastSos,
    onError = Color.Black,
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color(0xFF121212),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1E1E1E),
    onSurfaceVariant = Color(0xFFF8FAFC),
    outline = Color.White
)

private fun buildTypography(emergencyMode: Boolean): Typography {
    val bump = if (emergencyMode) 2f else 0f
    return Typography(
        headlineMedium = TextStyle(
            fontSize = (24f + bump).sp,
            fontWeight = FontWeight.Bold,
            lineHeight = (30f + bump).sp
        ),
        titleLarge = TextStyle(
            fontSize = (20f + bump).sp,
            fontWeight = FontWeight.Bold,
            lineHeight = (26f + bump).sp
        ),
        titleMedium = TextStyle(
            fontSize = (16f + bump).sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = (22f + bump).sp
        ),
        bodyLarge = TextStyle(
            fontSize = (16f + bump).sp,
            fontWeight = FontWeight.Normal,
            lineHeight = (22f + bump).sp
        ),
        bodyMedium = TextStyle(
            fontSize = (14f + bump).sp,
            fontWeight = FontWeight.Normal,
            lineHeight = (20f + bump).sp
        ),
        labelLarge = TextStyle(
            fontSize = (14f + bump).sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = (20f + bump).sp
        ),
        labelMedium = TextStyle(
            fontSize = (12f + bump).sp,
            fontWeight = FontWeight.Medium,
            lineHeight = (16f + bump).sp
        )
    )
}

@Composable
fun DisasterNetTheme(
    emergencyMode: Boolean,
    content: @Composable () -> Unit
) {
    val colors = if (emergencyMode) EmergencyHighContrastColors else StandardLightColors
    CompositionLocalProvider(LocalEmergencyMode provides emergencyMode) {
        MaterialTheme(
            colorScheme = colors,
            typography = buildTypography(emergencyMode),
            content = content
        )
    }
}
