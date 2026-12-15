package com.heyiq.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val HeyIqDarkColorScheme = darkColorScheme(
    primary = IqooYellow,
    onPrimary = CarbonBlack,
    secondary = IqooYellowMuted,
    onSecondary = CarbonBlack,
    background = CarbonBlack,
    onBackground = CrispWhite,
    surface = ObsidianSurface,
    onSurface = CrispWhite,
    surfaceVariant = DarkCard,
    onSurfaceVariant = MutedGray,
    outline = DividerHairline,
    error = AlertRed,
    onError = CrispWhite
)

@Composable
fun HeyIqTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HeyIqDarkColorScheme,
        typography = HeyIqTypography,
        content = content
    )
}
