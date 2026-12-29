package com.mynewsagent.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val Light = lightColorScheme(
    primary = Color(0xFF12545E), onPrimary = Color.White, primaryContainer = Color(0xFFD3E8EA), onPrimaryContainer = Color(0xFF07343B),
    secondary = Color(0xFF9C3A1C), onSecondary = Color.White, secondaryContainer = Color(0xFFD9E7E8), onSecondaryContainer = Color(0xFF12343B),
    background = Color(0xFFF8F9F8), onBackground = Color(0xFF16211F), surface = Color(0xFFF8F9F8), onSurface = Color(0xFF16211F),
    surfaceVariant = Color(0xFFE6EBEA), onSurfaceVariant = Color(0xFF48555A), outline = Color(0xFF75838A), outlineVariant = Color(0xFFD2DADA),
    surfaceContainer = Color(0xFFEEF2F1), surfaceContainerLow = Color.White, surfaceContainerHigh = Color(0xFFE8EDEC), surfaceContainerHighest = Color(0xFFE2E8E7),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8FD0D9), onPrimary = Color(0xFF00363D), primaryContainer = Color(0xFF1C4E56), onPrimaryContainer = Color(0xFFCDEBEF),
    secondary = Color(0xFFF2A48B), onSecondary = Color(0xFF54200E), secondaryContainer = Color(0xFF29474C), onSecondaryContainer = Color(0xFFD3E8EA),
    background = Color(0xFF101718), onBackground = Color(0xFFE1E7E6), surface = Color(0xFF101718), onSurface = Color(0xFFE1E7E6),
    surfaceVariant = Color(0xFF364245), onSurfaceVariant = Color(0xFFB7C3C5), outline = Color(0xFF82908F), outlineVariant = Color(0xFF364245),
    surfaceContainer = Color(0xFF1A2324), surfaceContainerLow = Color(0xFF182021), surfaceContainerHigh = Color(0xFF243032), surfaceContainerHighest = Color(0xFF2D393B),
)

private val Type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
        headlineSmall = headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun NewsTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)
