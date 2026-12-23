package com.omniplay.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Obsidian = Color(0xFF0A0C10)
val SurfaceDark = Color(0xFF131720)
val SurfaceElevated = Color(0xFF1C2230)
val OutlineSubtle = Color(0xFF283044)
val ElectricCyan = Color(0xFF38BDF8)
val IndigoAccent = Color(0xFF818CF8)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val ErrorCoral = Color(0xFFFB7185)
val SuccessMint = Color(0xFF34D399)

private val OmniPlayColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF04131E),
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = IndigoAccent,
    onSecondary = Color(0xFF0F1028),
    secondaryContainer = Color(0xFF1E1B4B),
    onSecondaryContainer = Color(0xFFE0E7FF),
    background = Obsidian,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = OutlineSubtle,
    error = ErrorCoral,
    onError = Color(0xFF24060D)
)

private val OmniPlayTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
        color = TextPrimary
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        color = TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        color = TextSecondary
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp
    )
)

@Composable
fun OmniPlayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OmniPlayColorScheme,
        typography = OmniPlayTypography,
        content = content
    )
}
