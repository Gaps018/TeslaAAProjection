package com.tesla.aaprojection.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
object TeslaSemanticColors {
    val canvas = Color(0xFF09090B)
    val navBar = Color(0xFF0C0C0F)
    val surfaceCard = Color(0xFF141418)
    val surfaceCardFrosted = Color(0xD9141418)
    val surfaceElevated = Color(0xFF1C1C22)
    val surfaceElevatedFrosted = Color(0xE61C1C22)
    val surfaceTrack = Color(0xFF0E0E12)
    val hairlineBorder = Color(0x14FFFFFF)
    val strongBorder = Color(0x29FFFFFF)
    val textPrimary = Color(0xFFFAFAFA)
    val textSecondary = Color(0xFF94949E)
    val textMuted = Color(0xFF63636E)
    val accentCobalt = Color(0xFF3E6AE1)
    val accentCobaltLight = Color(0xFF6E95FF)
    val accentCobaltContainer = Color(0xFF141E38)
    val signalGreen = Color(0xFF22C55E)
    val signalGreenContainer = Color(0xFF0D2618)
    val onSignalGreen = Color(0xFF86EFAC)
    val warning = Color(0xFFF59E0B)
    val warningContainer = Color(0xFF291D08)
    val onWarningContainer = Color(0xFFFDE68A)
    val crimson = Color(0xFFE31937)
    val dangerContainer = Color(0xFF2D1016)
    val onDangerContainer = Color(0xFFFCA5A5)

    // Aliases for compatibility across existing sheets/dialogs
    val cardBorder = hairlineBorder
    val borderSubtle = Color(0x0FFFFFFF)
}

private val TeslaDarkColorScheme = darkColorScheme(
    primary = TeslaSemanticColors.accentCobaltLight,
    onPrimary = Color(0xFF071126),
    primaryContainer = TeslaSemanticColors.accentCobaltContainer,
    onPrimaryContainer = Color(0xFFDBE6FF),
    secondary = TeslaSemanticColors.signalGreen,
    onSecondary = Color(0xFF042010),
    secondaryContainer = TeslaSemanticColors.signalGreenContainer,
    onSecondaryContainer = TeslaSemanticColors.onSignalGreen,
    background = TeslaSemanticColors.canvas,
    onBackground = TeslaSemanticColors.textPrimary,
    surface = TeslaSemanticColors.surfaceCard,
    onSurface = TeslaSemanticColors.textPrimary,
    surfaceVariant = TeslaSemanticColors.surfaceElevated,
    onSurfaceVariant = TeslaSemanticColors.textSecondary,
    surfaceContainerLow = TeslaSemanticColors.navBar,
    surfaceContainer = TeslaSemanticColors.surfaceCard,
    surfaceContainerHigh = TeslaSemanticColors.surfaceElevated,
    outline = Color(0xFF383842),
    outlineVariant = Color(0xFF202028),
    error = Color(0xFFF43F5E),
    onError = Color(0xFF2B050B),
    errorContainer = TeslaSemanticColors.dangerContainer,
    onErrorContainer = TeslaSemanticColors.onDangerContainer
)

private val TeslaTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.2).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.1).sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.1.sp
    )
)

@Composable
fun TeslaProjectionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TeslaDarkColorScheme,
        typography = TeslaTypography,
        content = content
    )
}
