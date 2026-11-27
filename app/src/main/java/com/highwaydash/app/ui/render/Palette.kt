package com.highwaydash.app.ui.render

import androidx.compose.ui.graphics.Color
import com.highwaydash.app.game.WeatherType

/**
 * 장면 팔레트. v0.2.0에서 지형(능선·도심·수면)·날씨 반사·가로등 색을 추가했다.
 */
internal class Palette(
    val skyTop: Color,
    val skyBottom: Color,
    val grass: Color,
    val grassDark: Color,
    val asphalt: Color,
    val asphaltEdge: Color,
    val line: Color,
    val median: Color,
    val haze: Color,
    val particle: Color,
    // ---- v0.2.0 지형
    val ridgeFar: Color,
    val ridgeMid: Color,
    val ridgeNear: Color,
    val cityFar: Color,
    val cityNear: Color,
    val window: Color,
    val water: Color,
    val waterShine: Color,
    val snowCap: Color,
    val lampGlow: Color,
    val wetSheen: Color,
    val night: Boolean,
)

internal fun paletteFor(weather: WeatherType): Palette = when (weather) {
    WeatherType.CLEAR -> Palette(
        skyTop = Color(0xFF0B1224), skyBottom = Color(0xFF35507A),
        grass = Color(0xFF23402C), grassDark = Color(0xFF172E20),
        asphalt = Color(0xFF3A3F49), asphaltEdge = Color(0xFF4A505C),
        line = Color(0xFFF4F4F5), median = Color(0xFFB9BEC7),
        haze = Color(0xFF4A5F7A), particle = Color.White,
        ridgeFar = Color(0xFF2B3F58), ridgeMid = Color(0xFF22374B), ridgeNear = Color(0xFF1A2C3C),
        cityFar = Color(0xFF1B2637), cityNear = Color(0xFF121C29), window = Color(0xFFFFD79A),
        water = Color(0xFF17324A), waterShine = Color(0xFF8FC7E8),
        snowCap = Color(0xFFEAF2FA), lampGlow = Color(0xFFFFD08A),
        wetSheen = Color(0xFF9BC4E8), night = true,
    )
    WeatherType.RAIN -> Palette(
        skyTop = Color(0xFF070B14), skyBottom = Color(0xFF22303F),
        grass = Color(0xFF1A2A23), grassDark = Color(0xFF121D18),
        asphalt = Color(0xFF2A2F39), asphaltEdge = Color(0xFF3A414E),
        line = Color(0xFFE8EDF2), median = Color(0xFF8C939D),
        haze = Color(0xFF3C4E63), particle = Color(0xFF9CC7E8),
        ridgeFar = Color(0xFF22313F), ridgeMid = Color(0xFF1B2833), ridgeNear = Color(0xFF15202A),
        cityFar = Color(0xFF141E2B), cityNear = Color(0xFF0D151F), window = Color(0xFFFFD79A),
        water = Color(0xFF122636), waterShine = Color(0xFFA9D4EC),
        snowCap = Color(0xFFDCE6F0), lampGlow = Color(0xFFFFCE86),
        wetSheen = Color(0xFFB4D8F0), night = true,
    )
    WeatherType.SNOW -> Palette(
        skyTop = Color(0xFF1A2434), skyBottom = Color(0xFF5A6A80),
        grass = Color(0xFFB9C6D4), grassDark = Color(0xFF93A2B2),
        asphalt = Color(0xFF5C6675), asphaltEdge = Color(0xFF78838F),
        line = Color(0xFFF8FAFC), median = Color(0xFFD5DBE3),
        haze = Color(0xFFB9C8D8), particle = Color(0xFFF8FAFC),
        ridgeFar = Color(0xFF5D7189), ridgeMid = Color(0xFF49607A), ridgeNear = Color(0xFF3A4F68),
        cityFar = Color(0xFF54647A), cityNear = Color(0xFF3F4F63), window = Color(0xFFFFE2B0),
        water = Color(0xFF6C8598), waterShine = Color(0xFFDCEBF6),
        snowCap = Color(0xFFFFFFFF), lampGlow = Color(0xFFFFE0A8),
        wetSheen = Color(0xFFE8F1FA), night = false,
    )
    WeatherType.WIND -> Palette(
        skyTop = Color(0xFF0A1020), skyBottom = Color(0xFF2B3D56),
        grass = Color(0xFF26382B), grassDark = Color(0xFF192619),
        asphalt = Color(0xFF343A44), asphaltEdge = Color(0xFF454C58),
        line = Color(0xFFF4F4F5), median = Color(0xFFAEB4BD),
        haze = Color(0xFF44607C), particle = Color(0xFFCDE7FF),
        ridgeFar = Color(0xFF2A3E55), ridgeMid = Color(0xFF213347), ridgeNear = Color(0xFF182838),
        cityFar = Color(0xFF182333), cityNear = Color(0xFF101A26), window = Color(0xFFFFD79A),
        water = Color(0xFF16304A), waterShine = Color(0xFF9ACBE8),
        snowCap = Color(0xFFE6EEF8), lampGlow = Color(0xFFFFD08A),
        wetSheen = Color(0xFF9FC7E8), night = true,
    )
}

internal val trafficColors = listOf(
    Color(0xFFE5E7EB), Color(0xFF9CA3AF), Color(0xFF374151), Color(0xFF1D4ED8),
    Color(0xFFB91C1C), Color(0xFF0F766E), Color(0xFF7C3AED), Color(0xFFCA8A04),
)

internal fun Color.darken(f: Float): Color = Color(
    red = (red * (1 - f)).coerceIn(0f, 1f),
    green = (green * (1 - f)).coerceIn(0f, 1f),
    blue = (blue * (1 - f)).coerceIn(0f, 1f),
    alpha = alpha,
)

internal fun Color.lighten(f: Float): Color = Color(
    red = (red + (1f - red) * f).coerceIn(0f, 1f),
    green = (green + (1f - green) * f).coerceIn(0f, 1f),
    blue = (blue + (1f - blue) * f).coerceIn(0f, 1f),
    alpha = alpha,
)

/** 두 색을 [t](0~1)로 섞는다. 지형 경계 페이드에 쓴다. */
internal fun Color.mix(o: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = red + (o.red - red) * f,
        green = green + (o.green - green) * f,
        blue = blue + (o.blue - blue) * f,
        alpha = alpha + (o.alpha - alpha) * f,
    )
}
