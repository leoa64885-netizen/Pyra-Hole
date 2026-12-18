package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.example.data.preferences.AppThemeAccent

@Composable
fun BlackHoleTheme(
    accent: AppThemeAccent = AppThemeAccent.ORANGE,
    content: @Composable () -> Unit
) {
    val palette = paletteForAccent(accent)
    val colorScheme = darkColorScheme(
        primary = palette.primary,
        onPrimary = PureBlack,
        primaryContainer = palette.tintSurface,
        onPrimaryContainer = palette.light,
        secondary = palette.secondary,
        onSecondary = PureBlack,
        secondaryContainer = SecondarySurface,
        onSecondaryContainer = PrimaryText,
        tertiary = palette.light,
        onTertiary = PureBlack,
        background = DeepBlack,
        onBackground = PrimaryText,
        surface = CardBackground,
        onSurface = PrimaryText,
        surfaceVariant = SecondarySurface,
        onSurfaceVariant = SecondaryText,
        outline = DividerColor,
        outlineVariant = DividerColor,
        error = ErrorColor,
        onError = PureBlack
    )

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(22.dp),
        extraLarge = RoundedCornerShape(28.dp)
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = BlackHoleTypography,
        shapes = shapes,
        content = content
    )
}
