package com.lo.flashlab.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** FLASH LAB 2.0 — premium minimal black / white / gray. No gradients, no tinted cards. */
object Lab {
    val Bg = Color(0xFF000000)
    val BgSoft = Color(0xFF0A0A0A)
    val Surface = Color(0xFF141414)
    val SurfaceHi = Color(0xFF1E1E1E)
    val Line = Color(0xFF262626)
    val LineHi = Color(0xFF3A3A3A)
    val Text = Color(0xFFF5F5F5)
    val Muted = Color(0xFF9A9A9A)
    val Faint = Color(0xFF5C5C5C)
    val Accent = Color(0xFFFFFFFF)
    val OnAccent = Color(0xFF000000)
    val Danger = Color(0xFFFF6B5E)
}

private val scheme = darkColorScheme(
    primary = Lab.Accent,
    onPrimary = Lab.OnAccent,
    background = Lab.Bg,
    onBackground = Lab.Text,
    surface = Lab.Surface,
    onSurface = Lab.Text,
    surfaceVariant = Lab.SurfaceHi,
    onSurfaceVariant = Lab.Muted,
    outline = Lab.LineHi,
    outlineVariant = Lab.Line,
    error = Lab.Danger
)

private val type = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
        fontSize = 40.sp, letterSpacing = 6.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp, letterSpacing = 2.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp, letterSpacing = 1.sp
    ),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = 10.sp, letterSpacing = 2.sp
    )
)

@Composable
fun FlashLabTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
