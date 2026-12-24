package dev.nimex.omniplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val OmniColorScheme = darkColorScheme(
    primary = OmniColors.Violet,
    onPrimary = OmniColors.Fog,
    primaryContainer = OmniColors.Plum3,
    onPrimaryContainer = OmniColors.Lilac,
    secondary = OmniColors.Orchid,
    onSecondary = OmniColors.Fog,
    tertiary = OmniColors.Lilac,
    background = OmniColors.Ink,
    onBackground = OmniColors.Fog,
    surface = OmniColors.Plum,
    onSurface = OmniColors.Fog,
    surfaceVariant = OmniColors.Plum2,
    onSurfaceVariant = OmniColors.Haze,
    surfaceContainer = OmniColors.Plum2,
    surfaceContainerHigh = OmniColors.Plum3,
    outline = OmniColors.Line,
    outlineVariant = OmniColors.Line,
)

@Composable
fun OmniTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OmniColorScheme,
        typography = OmniTypography,
        content = content,
    )
}
