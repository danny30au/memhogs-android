package dev.collinsthomas.memhogs.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

object Palette {
    val Background = Color(0xFF0B0E11)
    val Surface = Color(0xFF12161B)
    val Cell = Color(0xFF1A212A)
    val Amber = Color(0xFFFFB454)
    val AmberBar = Amber.copy(alpha = 0.07f)
    val AmberBorder = Amber.copy(alpha = 0.6f)
    val Cyan = Color(0xFF56C9DB)
    val CyanMuted = Cyan.copy(alpha = 0.6f)
    val Green = Color(0xFF7EC699)
    val Red = Color(0xFFFF5555)
    val RedBar = Red.copy(alpha = 0.07f)
    val Dim = Color(0xFF6B7280)
    val DimBorder = Dim.copy(alpha = 0.35f)
    val DimHint = Dim.copy(alpha = 0.6f)
    val Text = Color(0xFFD7DEE8)
    val TextSubtle = Text.copy(alpha = 0.85f)
}

val MemhogsColorScheme = darkColorScheme(
    background = Palette.Background,
    surface = Palette.Surface,
    primary = Palette.Amber,
    onPrimary = Palette.Background,
    onBackground = Palette.Text,
    onSurface = Palette.Text,
)

val Mono = FontFamily.Monospace

const val HOT_GROUP_SHARE_OF_RAM = 0.15

const val HOT_DEVICE_USED_FRACTION = 0.85f
