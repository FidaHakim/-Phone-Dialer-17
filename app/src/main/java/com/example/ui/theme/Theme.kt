package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DialerColorScheme = lightColorScheme(
    primary = DialerGreen,
    onPrimary = Color.White,
    primaryContainer = DialerGreenContainer,
    onPrimaryContainer = DialerGreenDark,
    secondary = DialerGreenDark,
    onSecondary = Color.White,
    background = DialerBackground,
    onBackground = DialerTextPrimary,
    surface = DialerSurface,
    onSurface = DialerTextPrimary,
    surfaceVariant = DialerSurfaceVariant,
    onSurfaceVariant = DialerTextSecondary,
    outline = DialerDivider,
    error = CallMissedRed,
    onError = Color.White
)

@Composable
fun AiDialerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DialerColorScheme,
        typography = AppTypography,
        content = content
    )
}
