package com.highwaydash.app.ui.render

import androidx.compose.ui.graphics.Color
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.gl.HighwayGlRenderer

/**
 * v0.9.4: 룸미러 창의 조명·색.
 *
 * **문제**: 룸미러는 하늘·노면 색이 상수(밝은 낮 하늘 #7E93AB → #C3D2E0, 회색 도로)로
 * 박혀 있어, 메인 3D 뷰가 눈 내리는 밤(달·어두운 하늘)이어도 거울만 한낮처럼 보였다.
 *
 * **해결**: 메인 3D 뷰와 **같은 조명 원본**(`HighwayGlRenderer.Environment`, 날씨별 하늘·안개·
 * 해/달 색과 위치)에서 색을 끌어온다. 그래서
 *  - 날씨를 바꾸면 거울의 하늘색·안개·노면 톤이 같이 바뀌고,
 *  - 야간/터널 구간([night])에서는 한 단계 더 어두워지며 별이 뜨고,
 *  - 눈이면 눈발과 눈 덮인 갓길, 비면 젖은 노면 반사가 그려진다.
 *
 * 순수 Kotlin(Compose Color 만 사용)이라 JVM 단위 테스트로 값의 관계를 고정한다.
 */
internal data class MirrorPalette(
    val skyTop: Color,
    val skyBottom: Color,
    val haze: Color,
    val groundFar: Color,
    val groundNear: Color,
    val road: Color,
    val roadFar: Color,
    val shoulder: Color,
    val line: Color,
    /** 해/달 원판 색과 화면 위치(0~1). */
    val disc: Color,
    val discX: Float,
    val discY: Float,
    /** 별 밝기(0~1). */
    val starAlpha: Float,
    /** 노면에 쌓인 눈(0~1). */
    val snowCover: Float,
    /** 젖은 노면 반사(0~1). */
    val wetSheen: Float,
    /** 0 = 없음, 1 = 비, 2 = 눈. */
    val precipitation: Int,
)

internal object MirrorLighting {

    /** 거울 유리에 살짝 어둡게 비치는 느낌(메인 뷰보다 8% 어둡다). */
    private const val GLASS_TINT = 0.92f

    /** 아스팔트 기본색(선형 RGB). SceneBuilder.ASPHALT 와 같은 계열. */
    private val ASPHALT = floatArrayOf(0.052f, 0.058f, 0.070f)

    private fun color(c: FloatArray, mul: Float = 1f): Color = Color(
        red = (c[0] * mul).coerceIn(0f, 1f),
        green = (c[1] * mul).coerceIn(0f, 1f),
        blue = (c[2] * mul).coerceIn(0f, 1f),
    )

    private fun mix(a: FloatArray, b: FloatArray, t: Float): Color {
        val f = t.coerceIn(0f, 1f)
        return Color(
            red = (a[0] + (b[0] - a[0]) * f).coerceIn(0f, 1f),
            green = (a[1] + (b[1] - a[1]) * f).coerceIn(0f, 1f),
            blue = (a[2] + (b[2] - a[2]) * f).coerceIn(0f, 1f),
        )
    }

    /**
     * [weather] 의 대기와 [night](야간·터널 구간)로 거울 팔레트를 만든다.
     * [headlightsOn] 이 꺼져 있으면 노면이 더 어둡다(헤드라이트 빛이 없다).
     */
    fun of(
        weather: WeatherType,
        night: Boolean = false,
        headlightsOn: Boolean = true,
    ): MirrorPalette {
        val env = HighwayGlRenderer.Environment.of(weather)
        // 야간/터널은 한 단계 더 어둡게(낮 날씨라도 밤 구간이면 어둡다).
        val nightShade = if (night) 0.62f else 1f
        val lampShade = if (headlightsOn || !night) 1f else 0.82f
        val shade = nightShade * lampShade

        val skyTop = color(env.skyTop, GLASS_TINT * shade)
        val skyBottom = color(env.skyHorizon, GLASS_TINT * shade)
        val haze = color(env.fog, GLASS_TINT * (0.55f + 0.45f * shade))
        // 노면: 아스팔트 + 안개를 섞어 거리에 따른 톤을 만든다.
        val road = mix(ASPHALT, env.fog, 0.22f).darkened(shade)
        val roadFar = mix(ASPHALT, env.fog, 0.55f).darkened(shade)
        val shoulder = mix(ASPHALT, env.fog, 0.34f).darkened(shade)
        // 지면(도로 밖): 눈이면 눈 덮인 설경, 아니면 풀·흙.
        val snowy = weather == WeatherType.SNOW
        val groundNear = if (snowy) color(env.fog, GLASS_TINT * 0.90f * shade)
        else Color(0.10f, 0.16f, 0.11f).darkened(shade)
        val groundFar = if (snowy) color(env.skyHorizon, GLASS_TINT * 0.55f * shade)
        else Color(0.06f, 0.10f, 0.08f).darkened(shade)
        val line = Color(0.93f, 0.94f, 0.95f).darkened(1f - 0.10f * env.night)

        return MirrorPalette(
            skyTop = skyTop,
            skyBottom = skyBottom,
            haze = haze,
            groundFar = groundFar,
            groundNear = groundNear,
            road = road,
            roadFar = roadFar,
            shoulder = shoulder,
            line = line,
            disc = color(env.sun, 1f),
            discX = env.sunScreenX,
            discY = env.sunScreenY,
            starAlpha = env.night * if (night) 1f else 0.75f,
            snowCover = if (snowy) 0.78f else 0f,
            wetSheen = env.wet,
            precipitation = env.precip,
        )
    }

    private fun Color.darkened(f: Float): Color = Color(
        red = (red * f).coerceIn(0f, 1f),
        green = (green * f).coerceIn(0f, 1f),
        blue = (blue * f).coerceIn(0f, 1f),
        alpha = alpha,
    )
}
