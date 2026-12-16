package com.sealion.retrohub.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val SealionDarkColorScheme = darkColorScheme(
    primary = PrimaryCyan,
    onPrimary = BackgroundDark,
    primaryContainer = SurfaceHighlight,
    onPrimaryContainer = TextPrimary,
    secondary = SecondaryBlue,
    onSecondary = BackgroundDark,
    background = BackgroundDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = SurfaceBorder,
    error = ErrorCoral,
    onError = TextPrimary,
)

@Composable
fun SealionRetroHubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SealionDarkColorScheme,
        typography = RetroHubTypography,
        content = content,
    )
}
