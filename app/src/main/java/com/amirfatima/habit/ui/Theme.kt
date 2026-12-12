package com.amirfatima.habit.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Apple-style grouped palette. */
data class Palette(
    val bg: Color,
    val card: Color,
    val label: Color,
    val secondary: Color,
    val separator: Color,
    val fill: Color,
    val accent: Color,
    val green: Color,
    val red: Color,
    val ring: Color,
    val segment: Color,
)

val LightPalette = Palette(
    bg = Color(0xFFF2F2F7), card = Color.White, label = Color.Black, secondary = Color(0xFF8E8E93),
    separator = Color(0xFFE0E0E5), fill = Color(0xFFE5E5EA), accent = Color(0xFF007AFF),
    green = Color(0xFF34C759), red = Color(0xFFFF3B30), ring = Color(0xFFC7C7CC), segment = Color.White,
)

val DarkPalette = Palette(
    bg = Color.Black, card = Color(0xFF1C1C1E), label = Color.White, secondary = Color(0xFF8E8E93),
    separator = Color(0xFF38383A), fill = Color(0xFF2C2C2E), accent = Color(0xFF0A84FF),
    green = Color(0xFF30D158), red = Color(0xFFFF453A), ring = Color(0xFF545458), segment = Color(0xFF636366),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

@Composable
fun HabitTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val p = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) darkColorScheme(primary = p.accent, background = p.bg, surface = p.card)
    else lightColorScheme(primary = p.accent, background = p.bg, surface = p.card)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPalette provides p, content = content)
    }
}
