package com.ganesh.livetv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0B0F16)
val SurfaceCard = Color(0xFF141B26)
val SurfaceHover = Color(0xFF1C2635)

/** Accent color, switchable via theme packs (persisted in Store). */
var Accent by mutableStateOf(Color(0xFFE8B34B))

val AccentPacks: List<Pair<String, Color>> = listOf(
    "Gold" to Color(0xFFE8B34B),
    "Rose" to Color(0xFFF06595),
    "Emerald" to Color(0xFF3ECF8E),
    "Violet" to Color(0xFF9775FA),
    "Ocean" to Color(0xFF4DABF7),
)
val AccentRed = Color(0xFFE84A3C)
val TextPrimary = Color(0xFFF2F5F9)
val TextMuted = Color(0xFF93A2B5)
val OutlineSoft = Color(0xFF283446)

@Composable
fun GaneshLiveTvTheme(content: @Composable () -> Unit) {
    // Built inside composition (reads the Accent snapshot state) so switching
    // the accent theme recolors Material components too — previously the
    // scheme was built once with the initial gold and never updated, leaving
    // default buttons/text fields gold while the custom UI changed color.
    val scheme = darkColorScheme(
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
    MaterialTheme(colorScheme = scheme, content = content)
}
