package com.ganesh.livetv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0B0F16)
val SurfaceCard = Color(0xFF141B26)
val SurfaceHover = Color(0xFF1C2635)
val Accent = Color(0xFFE8B34B)
val AccentRed = Color(0xFFE84A3C)
val TextPrimary = Color(0xFFF2F5F9)
val TextMuted = Color(0xFF93A2B5)
val OutlineSoft = Color(0xFF283446)

private val DarkScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF1A1405),
    secondary = AccentRed,
    background = Bg,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceHover,
    onSurfaceVariant = TextMuted,
    outline = OutlineSoft,
    error = AccentRed,
)

@Composable
fun GaneshLiveTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}
