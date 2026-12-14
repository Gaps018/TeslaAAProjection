package com.tesla.aaprojection.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
object TeslaSemanticColors {
    val navBar = Color(0xFF0D131C)
    val cardBorder = Color(0xFF263447)
    val borderSubtle = Color(0xFF1E293B)
    val warning = Color(0xFFFBBF24)
    val warningContainer = Color(0xFF2E2109)
    val onWarningContainer = Color(0xFFFDE68A)
    val dangerContainer = Color(0xFF3B1219)
    val onDangerContainer = Color(0xFFFCA5A5)
}

private val TeslaDarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF04131D),
    primaryContainer = Color(0xFF0E2A3D),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF032117),
    secondaryContainer = Color(0xFF0B3227),
    onSecondaryContainer = Color(0xFFA7F3D0),
    background = Color(0xFF080C12),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF111722),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF182231),
    onSurfaceVariant = Color(0xFF9BA9BC),
    surfaceContainerLow = Color(0xFF0D131C),
    surfaceContainer = Color(0xFF111722),
    surfaceContainerHigh = Color(0xFF182231),
    outline = Color(0xFF5E728A),
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF87171),
    onError = Color(0xFF2B0707),
    errorContainer = Color(0xFF3B1219),
    onErrorContainer = Color(0xFFFCA5A5)
)

@Composable
fun TeslaProjectionTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TeslaDarkColorScheme,
        content = content
    )
}
