package com.komuta.merkezi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Cyberdeck renk paleti. */
object Cd {
    val Obsidian = Color(0xFF06090E)
    val Panel = Color(0xFF0D1117)
    val Panel2 = Color(0xFF131A23)
    val Amber = Color(0xFFFFB000)
    val Amber2 = Color(0xFFFF9500)
    val Cyan = Color(0xFF00E5FF)
    val Red = Color(0xFFFF2A4B)
    val Green = Color(0xFF39FF88)
    val Text = Color(0xFFD7E4EE)
    val TextDim = Color(0xFF7C8B99)
    val Brass = Color(0xFFB08D57)
    val BrassLight = Color(0xFFE3C48A)
    val BrassDark = Color(0xFF6B5330)
    val Copper = Color(0xFFB8733B)
    val CopperLight = Color(0xFFE9A06A)
    val CopperDark = Color(0xFF6E3B1C)
    val Titanium1 = Color(0xFFB9BFC5)
    val Titanium2 = Color(0xFF7D848B)
    val Titanium3 = Color(0xFF4B5056)
    val Titanium4 = Color(0xFF2E3237)
}

val Mono = FontFamily.Monospace
val Sans = FontFamily.SansSerif

fun hudText(size: Int, color: Color = Cd.Text, weight: FontWeight = FontWeight.Normal, glow: Float = 0f, mono: Boolean = false) =
    TextStyle(
        color = color,
        fontSize = size.sp,
        fontWeight = weight,
        fontFamily = if (mono) Mono else Sans,
        shadow = if (glow > 0f) Shadow(color.copy(alpha = 0.9f * glow), blurRadius = 10f) else null,
    )

private val scheme = darkColorScheme(
    primary = Cd.Amber,
    secondary = Cd.Cyan,
    tertiary = Cd.Red,
    background = Cd.Obsidian,
    surface = Cd.Panel,
    onPrimary = Cd.Obsidian,
    onSecondary = Cd.Obsidian,
    onBackground = Cd.Text,
    onSurface = Cd.Text,
)

@Composable
fun KomutaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}
