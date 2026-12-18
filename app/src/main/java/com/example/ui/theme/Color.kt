package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.data.preferences.AppThemeAccent

val PrimaryOrange = Color(0xFFFF6A00)
val SecondaryOrange = Color(0xFFFF8C32)
val LightOrange = Color(0xFFFFB36B)

val DeepBlack = Color(0xFF090909)
val PureBlack = Color(0xFF000000)
val CardBackground = Color(0xFF1C1C1C)
val SecondarySurface = Color(0xFF242424)

val PrimaryText = Color(0xFFFFFFFF)
val SecondaryText = Color(0xFFA0A0A0)
val DividerColor = Color(0xFF303030)

val ErrorColor = Color(0xFFCF6679)
val SuccessColor = Color(0xFF65C98A)

val OrangeTintSurface = Color(0xFF29160A)
val DimmedOrange = Color(0xFF8C4212)

data class ThemePalette(
    val primary: Color,
    val secondary: Color,
    val light: Color,
    val tintSurface: Color,
    val dimmed: Color
)

val OrangePalette = ThemePalette(
    primary = Color(0xFFFF6A00),
    secondary = Color(0xFFFF8C32),
    light = Color(0xFFFFB36B),
    tintSurface = Color(0xFF29160A),
    dimmed = Color(0xFF8C4212)
)

val BluePalette = ThemePalette(
    primary = Color(0xFF00B4D8),
    secondary = Color(0xFF48CAE4),
    light = Color(0xFF90E0EF),
    tintSurface = Color(0xFF0A232C),
    dimmed = Color(0xFF0077B6)
)

val PurplePalette = ThemePalette(
    primary = Color(0xFF9D4EDD),
    secondary = Color(0xFFC77DFF),
    light = Color(0xFFE0AAFF),
    tintSurface = Color(0xFF240A2E),
    dimmed = Color(0xFF5A189A)
)

val RedPalette = ThemePalette(
    primary = Color(0xFFFF4D4D),
    secondary = Color(0xFFFF7676),
    light = Color(0xFFFFA6A6),
    tintSurface = Color(0xFF2E0A0A),
    dimmed = Color(0xFFB30000)
)

fun paletteForAccent(accent: AppThemeAccent): ThemePalette {
    return when (accent) {
        AppThemeAccent.ORANGE -> OrangePalette
        AppThemeAccent.BLUE -> BluePalette
        AppThemeAccent.PURPLE -> PurplePalette
        AppThemeAccent.RED -> RedPalette
    }
}
