package com.example.musicplayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF08774E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4F6E6),
    onPrimaryContainer = Color(0xFF004B33),
    secondary = Color(0xFF466455),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDAE9E0),
    onSecondaryContainer = Color(0xFF18372A),
    background = Color(0xFFF7F9F7),
    surface = Color.White,
    surfaceContainer = Color(0xFFF0F4F1),
    surfaceContainerHigh = Color(0xFFE7EFEA),
    onBackground = Color(0xFF14241D),
    onSurface = Color(0xFF14241D),
    onSurfaceVariant = Color(0xFF53675D),
    outline = Color(0xFF768D80),
    outlineVariant = Color(0xFFDCE6DF)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF69DFA7),
    onPrimary = Color(0xFF003823),
    primaryContainer = Color(0xFF143E2D),
    onPrimaryContainer = Color(0xFFB8F1D5),
    secondary = Color(0xFFACCCB9),
    onSecondary = Color(0xFF18372A),
    secondaryContainer = Color(0xFF294137),
    onSecondaryContainer = Color(0xFFCFEADC),
    background = Color(0xFF101713),
    surface = Color(0xFF18221C),
    surfaceContainer = Color(0xFF1F2C24),
    surfaceContainerHigh = Color(0xFF27382E),
    onBackground = Color(0xFFECF6EF),
    onSurface = Color(0xFFECF6EF),
    onSurfaceVariant = Color(0xFFB5C9BD),
    outline = Color(0xFF879D90),
    outlineVariant = Color(0xFF35483D)
)

@Composable
fun MusicPlayerTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        content = content
    )
}
