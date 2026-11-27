package com.highwaydash.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Hd {
    val Bg = Color(0xFF070B14)
    val Bg2 = Color(0xFF0C1322)
    val Surface = Color(0xFF121A2A)
    val Surface2 = Color(0xFF182336)
    val Stroke = Color(0xFF243149)
    val Text = Color(0xFFF1F5F9)
    val Muted = Color(0xFF94A3B8)
    val Cyan = Color(0xFF22D3EE)
    val Amber = Color(0xFFF59E0B)
    val Violet = Color(0xFFA78BFA)
    val Green = Color(0xFF34D399)
    val Red = Color(0xFFF43F5E)
    val Lime = Color(0xFFA3E635)
}

private val scheme = darkColorScheme(
    primary = Hd.Cyan,
    onPrimary = Color(0xFF04202A),
    secondary = Hd.Amber,
    onSecondary = Color(0xFF2A1A00),
    background = Hd.Bg,
    onBackground = Hd.Text,
    surface = Hd.Surface,
    onSurface = Hd.Text,
    surfaceVariant = Hd.Surface2,
    onSurfaceVariant = Hd.Muted,
    outline = Hd.Stroke,
    error = Hd.Red,
)

private val typo = Typography(
    displayLarge = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
)

@Composable
fun HighwayDashTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typo, content = content)
}
