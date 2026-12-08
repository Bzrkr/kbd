package dev.kbd.ime.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Палитра клавиатуры. Тема следует системной (светлая/тёмная). */
data class KbColors(val bg: Color, val key: Color, val special: Color, val text: Color, val hint: Color, val accent: Color, val bar: Color)

val DarkColors = KbColors(Color(0xFF1C1C1E), Color(0xFF262628), Color(0xFF3A3A3C), Color.White, Color(0xFF8E8E93), Color(0xFF0A84FF), Color(0xFF262626))
val LightColors = KbColors(Color(0xFFE4E5EA), Color(0xFFD3D5DB), Color(0xFFBEC1C9), Color.Black, Color(0xFF6B6B70), Color(0xFF007AFF), Color(0xFFD6D8DE))
val LocalKbColors = staticCompositionLocalOf { DarkColors }

@Composable fun kbColors(): KbColors = if (isSystemInDarkTheme()) DarkColors else LightColors

/** Масштаб шрифтов/значков относительно эталонной ширины 390dp (ограничен 0.9…1.25). */
val LocalKbScale = staticCompositionLocalOf { 1f }
