package com.highwaydash.app.ui.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.SceneryHash
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * v0.2.0 대기 효과.
 *
 * 예전에는 화면 전체에 같은 크기의 입자를 뿌려 "인위적"으로 보였다.
 * 지금은 원경/중경/근경 3개 레이어로 나눠 크기·속도·투명도·기울기를 다르게 주고,
 * 비에는 노면 반사·물웅덩이·헤드라이트 번짐·앞유리 빗방울/와이퍼를,
 * 눈에는 노면 설경·갓길 눈더미·회전하는 눈송이를 더한다.
 */
internal fun DrawScope.drawWeatherFx(sim: RaceSim, cam: RaceCamera, view: RoadView, pal: Palette, t: Double) {
    when (sim.weather) {
        WeatherType.RAIN -> {
            drawRainLayers(cam, pal, t)
            drawWindshield(sim, pal, t)
            drawVignette(pal, 0.55f)
        }
        WeatherType.SNOW -> {
            drawSnowLayers(cam, pal, t)
            // 눈보라: 지평선 근처가 뿌옇게
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(pal.haze.copy(alpha = 0f), pal.haze.copy(alpha = 0.16f), pal.haze.copy(alpha = 0.05f)),
                    startY = cam.horizon - size.height * 0.05f,
                    endY = size.height * 0.55f,
                ),
                topLeft = Offset(0f, cam.horizon - size.height * 0.05f),
                size = Size(size.width, size.height * 0.60f),
            )
            drawVignette(pal, 0.35f)
        }
        WeatherType.WIND -> {
            drawWindStreaks(pal, t)
            drawVignette(pal, 0.2f)
        }
        WeatherType.CLEAR -> Unit
    }
}

// ======================================================================
//  비 — 3 레이어 빗줄기
// ======================================================================

private class DropLayer(
    val count: Int,
    val lenPx: Float,
    val widthPx: Float,
    val speedPx: Float,
    val alpha: Float,
    val slant: Float,
    val seed: Int,
)

private val rainLayers = listOf(
    DropLayer(count = 130, lenPx = 9f, widthPx = 0.9f, speedPx = 620f, alpha = 0.20f, slant = -0.10f, seed = 101),
    DropLayer(count = 86, lenPx = 20f, widthPx = 1.5f, speedPx = 1050f, alpha = 0.34f, slant = -0.14f, seed = 211),
    DropLayer(count = 40, lenPx = 44f, widthPx = 2.6f, speedPx = 1750f, alpha = 0.46f, slant = -0.18f, seed = 307),
)

private fun DrawScope.drawRainLayers(cam: RaceCamera, pal: Palette, t: Double) {
    val w = size.width
    val h = size.height
    for (layer in rainLayers) {
        for (i in 0 until layer.count) {
            val u = SceneryHash.unit(i, layer.seed)
            val v = SceneryHash.unit(i, layer.seed + 1)
            val len = layer.lenPx
            val y = ((t * layer.speedPx + v * (h + len * 3)) % (h + len * 2)).toFloat() - len * 2f
            // 화면 밖으로 나간 x도 감아 돌린다.
            var x = (u * (w + 260.0) + t * 60.0 * -layer.slant * 6.0) % (w + 260.0) - 130.0
            x = (x % w + w) % w
            drawLine(
                color = pal.particle.copy(alpha = layer.alpha),
                start = Offset(x.toFloat(), y),
                end = Offset((x + len * layer.slant).toFloat(), y + len),
                strokeWidth = layer.widthPx,
            )
        }
    }
    // 화면 하단 노면에 튀는 물방울(빗방울 부딪힘)
    val groundTop = h * 0.66f
    val count = 34
    for (i in 0 until count) {
        val phase = (t * 6.5 + i * 0.37) % 1.0
        val u = SceneryHash.unit(i, 401)
        val x = (u * w).toFloat()
        val y = groundTop + ((h - groundTop) * (0.12f + 0.88f * u.toFloat()))
        val r = (2.5f + 7f * (1f - phase).toFloat())
        drawOval(
            pal.particle.copy(alpha = 0.16f * (1f - phase).toFloat()),
            Offset(x - r, y - r * 0.28f),
            Size(r * 2f, r * 0.55f),
        )
    }
}

// ======================================================================
//  눈 — 3 레이어 눈송이(회전·깊이)
// ======================================================================

private class FlakeLayer(
    val count: Int,
    val radius: Float,
    val speedPx: Float,
    val drift: Float,
    val alpha: Float,
    val seed: Int,
)

private val snowLayers = listOf(
    FlakeLayer(count = 95, radius = 0.9f, speedPx = 54f, drift = 7f, alpha = 0.48f, seed = 601),
    FlakeLayer(count = 62, radius = 1.8f, speedPx = 104f, drift = 12f, alpha = 0.66f, seed = 701),
    FlakeLayer(count = 26, radius = 3.5f, speedPx = 176f, drift = 18f, alpha = 0.80f, seed = 809),
)

private fun DrawScope.drawSnowLayers(cam: RaceCamera, pal: Palette, t: Double) {
    val w = size.width
    val h = size.height
    for (layer in snowLayers) {
        for (i in 0 until layer.count) {
            val u = SceneryHash.unit(i, layer.seed)
            val v = SceneryHash.unit(i, layer.seed + 1)
            val r = (layer.radius * (0.7f + 0.6f * SceneryHash.unit(i, layer.seed + 2).toFloat())).toFloat()
            val y = ((t * layer.speedPx + v * (h + 80)) % (h + 60)).toFloat() - 30f
            val sway = (sin(t * (0.9 + 0.5 * u) + i * 0.7) * layer.drift).toFloat()
            var x = (u * (w + 60) + sway) % (w + 60) - 30
            x = (x % w + w) % w
            // 회전: 가로/세로 비를 시간에 따라 바꿔 눈송이가 구르는 느낌
            val spin = 0.42f + 0.58f * abs(cos(t * (1.4 + u * 1.1) + i * 0.9).toFloat())
            drawOval(
                pal.particle.copy(alpha = layer.alpha),
                Offset(x.toFloat() - r * spin, y - r),
                Size(r * 2f * spin, r * 2f),
            )
            // 근경 큰 송이는 살짝 번지게
            if (layer.radius > 3f) {
                drawCircle(
                    pal.particle.copy(alpha = 0.10f),
                    r * 2.6f,
                    Offset(x.toFloat(), y),
                )
            }
        }
    }
}

// ======================================================================
//  비 오는 앞유리 — 빗방울 · 와이퍼
// ======================================================================

private fun wiperAngle(t: Double): Float =
    (-1.92 + 0.62 * sin(2 * PI * t * 0.42)).toFloat()

/**
 * v0.8.0 비 오는 앞유리.
 *
 * 이전에는 와이퍼 축이 화면 왼쪽 20%·56% 두 곳뿐이라 **오른쪽 35%는 와이퍼가
 * 한 번도 지나가지 않았다.** 그 구간에는 빗방울이 계속 쌓여 화면 아래쪽(특히 오른쪽
 * 아래)에 까만 얼룩이 생겼고, 닦인 범위도 각도 0.07rad 의 얇은 선 하나라 지나간 자리가
 * 끊긴 줄처럼 보였다.
 *
 * 지금은 축을 3개(16%·50%·84%)로 두어 화면 폭 전체를 닦고, 블레이드가 지나간
 * 각도 띠를 빗방울 거리와 무관하게 일정 폭으로 지운다. 유리 아래 끝에는 빗방울을
 * 옅게 깔아 가장자리에 몰리는 얼룩을 없앴다.
 */
private fun DrawScope.drawWindshield(sim: RaceSim, pal: Palette, t: Double) {
    val w = size.width
    val h = size.height
    val bladeLen = h * 0.74f
    val pivots = listOf(
        Offset(w * 0.16f, h * 1.06f),
        Offset(w * 0.50f, h * 1.06f),
        Offset(w * 0.84f, h * 1.06f),
    )
    val angle = wiperAngle(t)

    // 빗방울(와이퍼가 지나간 자리는 지운다)
    for (i in 0 until 96) {
        val u = SceneryHash.unit(i, 111)
        val v = SceneryHash.unit(i, 112)
        val r = 1.0f + 2.6f * (u * u).toFloat()
        val x = (u * w).toFloat()
        // 아래로 천천히 흘러내린다(유리 아래 끝 2% 안쪽에는 두지 않는다).
        val y = (((v * h * 0.98 + t * (8.0 + 22.0 * u)) % (h * 0.98))).toFloat()
        var wiped = false
        for (p in pivots) {
            val dx = x - p.x
            val dy = y - p.y
            val dist = kotlin.math.sqrt(dx * dx + dy * dy)
            if (dist > bladeLen) continue
            val a = atan2(dy, dx)
            var d = a - angle
            while (d > PI.toFloat()) d -= (2 * PI).toFloat()
            while (d < -PI.toFloat()) d += (2 * PI).toFloat()
            // 닦인 띠: 블레이드가 지나간 각도 ±0.085rad(유리 끝까지 같은 폭)
            if (abs(d) < 0.085) {
                wiped = true
                break
            }
        }
        if (wiped) continue
        // 유리 아래 끝으로 갈수록 옅게(가장자리에 검은 알갱이가 몰리지 않게)
        val edgeFade = (1f - ((y / h - 0.80f) / 0.20f).coerceIn(0f, 1f) * 0.65f)
        drawCircle(
            Color(0xFFCFE6F6).copy(alpha = 0.30f * edgeFade),
            r,
            Offset(x, y),
        )
        drawCircle(
            Color.White.copy(alpha = 0.30f * edgeFade),
            r * 0.42f,
            Offset(x - r * 0.28f, y - r * 0.34f),
        )
        // 흘러내린 자국
        if (u > 0.7) {
            drawLine(
                Color(0xFFCFE6F6).copy(alpha = 0.12f * edgeFade),
                Offset(x, y),
                Offset(x, y + r * (3f + 4f * u.toFloat())),
                max(1f, r * 0.5f),
            )
        }
    }

    // 와이퍼 블레이드
    for (p in pivots) {
        val tipX = p.x + bladeLen * cos(angle)
        val tipY = p.y + bladeLen * sin(angle)
        drawLine(
            Color(0xFF0F141B).copy(alpha = 0.85f),
            p,
            Offset(tipX, tipY),
            max(2.5f, h * 0.006f),
        )
        drawLine(
            Color(0xFFE7EDF5).copy(alpha = 0.30f),
            p,
            Offset(tipX, tipY),
            max(1f, h * 0.0018f),
        )
        // 블레이드가 지나간 물기 자국
        drawLine(
            Color(0xFFDCEBF8).copy(alpha = 0.06f),
            Offset(p.x, p.y),
            Offset(tipX, tipY - h * 0.004f),
            max(6f, h * 0.016f),
        )
    }
}

// ======================================================================
//  강풍 — 먼지·물보라 띠
// ======================================================================

private fun DrawScope.drawWindStreaks(pal: Palette, t: Double) {
    val w = size.width
    val h = size.height
    for (i in 0 until 54) {
        val seed = 901 + (i % 7)
        val y = (SceneryHash.unit(i, seed) * h).toFloat()
        val len = (36f + 120f * SceneryHash.unit(i, seed + 1).toFloat())
        val x = ((SceneryHash.unit(i, seed + 2) * (w + 400) + t * 320) % (w + 400)).toFloat() - 200f
        drawLine(
            pal.particle.copy(alpha = 0.10f + 0.12f * SceneryHash.unit(i, seed + 3).toFloat()),
            Offset(x, y),
            Offset(x + len, y + len * 0.10f),
            max(1f, 1.4f),
        )
    }
}

// ======================================================================
//  노면 날씨 — 젖은 노면 반사/물웅덩이, 설경/바퀴 자국
// ======================================================================

private fun appendBand(
    p: Path,
    samples: List<DoubleArray>,
    cam: RaceCamera,
    o0: Double,
    o1: Double,
) {
    for (i in samples.size - 2 downTo 0) {
        val a = samples[i]
        val b = samples[i + 1]
        p.moveTo(cam.sx(a[0] + o0, a[1]), cam.gy(a[1]))
        p.lineTo(cam.sx(a[0] + o1, a[1]), cam.gy(a[1]))
        p.lineTo(cam.sx(b[0] + o1, b[1]), cam.gy(b[1]))
        p.lineTo(cam.sx(b[0] + o0, b[1]), cam.gy(b[1]))
        p.close()
    }
}

private fun bandPath(samples: List<DoubleArray>, cam: RaceCamera, o0: Double, o1: Double): Path =
    Path().also { appendBand(it, samples, cam, o0, o1) }

internal fun DrawScope.drawWeatherSurface(
    sim: RaceSim,
    cam: RaceCamera,
    view: RoadView,
    pal: Palette,
    samples: List<DoubleArray>,
    half: Double,
    t: Double,
) {
    if (samples.size < 3) return
    when (sim.weather) {
        WeatherType.RAIN -> {
            // ---- 젖은 노면: 지평선 쪽이 하늘을 비추어 밝고, 가까울수록 어둡다
            drawPath(
                bandPath(samples, cam, -half, half),
                Brush.verticalGradient(
                    listOf(
                        pal.wetSheen.copy(alpha = 0.26f),
                        pal.wetSheen.copy(alpha = 0.10f),
                        pal.wetSheen.copy(alpha = 0.03f),
                    ),
                    startY = cam.horizon,
                    endY = size.height * 0.92f,
                ),
            )
            // ---- 물웅덩이: 차선 안쪽에 고인 물 + 하늘 반사
            val s = sim.s
            var k = 0
            var ss = s + 14.0
            while (ss < s + 260.0 && k < 18) {
                val u = SceneryHash.unit(k, 501)
                val z = view.z(ss)
                if (z > 8.0) {
                    val laneOffset = sim.lateralOfLane((u * sim.track.lanes).toInt().coerceIn(0, sim.track.lanes - 1).toDouble())
                    val lat = view.lat(ss) + laneOffset + (SceneryHash.signed(k, 502) * 0.7)
                    val x = cam.sx(lat, z)
                    val ppm = cam.scale(z)
                    val pw = (1.6 + 1.8 * u) * ppm
                    val ph = (0.35 + 0.3 * u) * ppm
                    if (pw > 1.5f) {
                        drawOval(
                            pal.water.copy(alpha = 0.42f),
                            Offset(x - (pw / 2f).toFloat(), cam.gy(z) - (ph / 2f).toFloat()),
                            Size(pw.toFloat(), ph.toFloat()),
                        )
                        drawOval(
                            pal.waterShine.copy(alpha = 0.20f),
                            Offset(x - (pw * 0.36f).toFloat(), cam.gy(z) - (ph * 0.38f).toFloat()),
                            Size((pw * 0.72f).toFloat(), (ph * 0.30f).toFloat()),
                        )
                    }
                }
                ss += 14.0 + 9.0 * u
                k++
            }
            // ---- 지평선 쪽 하늘 반사 띠
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(pal.wetSheen.copy(alpha = 0.18f), pal.wetSheen.copy(alpha = 0f)),
                    startY = cam.horizon - 4f,
                    endY = cam.horizon + size.height * 0.06f,
                ),
                topLeft = Offset(0f, cam.horizon - 4f),
                size = Size(size.width, size.height * 0.06f),
            )
        }
        WeatherType.SNOW -> {
            // ---- 설경: 노면 전체가 눈에 덮이고, 차선마다 바퀴 자국이 파인다
            drawPath(bandPath(samples, cam, -half, half), Color(0xFFEDF3FA).copy(alpha = 0.62f))
            val tracks = Path()
            for (lane in 0 until sim.track.lanes) {
                val c = sim.lateralOfLane(lane.toDouble())
                for (side in intArrayOf(-1, 1)) {
                    val o = c + side * (sim.track.laneWidthM * 0.24)
                    appendBand(tracks, samples, cam, o - 0.28, o + 0.28)
                }
            }
            drawPath(tracks, Color(0xFF8C9BAB).copy(alpha = 0.30f))
            // 갓길 눈 쌓임 경계
            drawPath(bandPath(samples, cam, -half - 0.5, -half + 0.25), Color(0xFFF7FBFF).copy(alpha = 0.55f))
            drawPath(bandPath(samples, cam, half - 0.25, half + 0.5), Color(0xFFF7FBFF).copy(alpha = 0.55f))
        }
        else -> Unit
    }
}

/** 플레이어 헤드라이트가 도로 위로 만드는 빛 웅덩이(비·눈·밤). */
internal fun DrawScope.drawHeadlightCone(sim: RaceSim, cam: RaceCamera, pal: Palette) {
    val strength = when (sim.weather) {
        WeatherType.RAIN -> 0.11f
        WeatherType.SNOW -> 0.14f
        else -> if (pal.night) 0.10f else 0.06f
    }
    val zNear = cam.back + sim.car.lengthM / 2.0 + 0.4
    val zFar = zNear + 20.0
    val halfNear = sim.car.widthM * 0.32
    val halfFar = 4.4
    val yNear = cam.gy(zNear)
    val yFar = cam.gy(zFar)
    val p = Path()
    p.moveTo(cam.sx(-halfNear, zNear), yNear)
    p.lineTo(cam.sx(halfNear, zNear), yNear)
    p.lineTo(cam.sx(halfFar, zFar), yFar)
    p.lineTo(cam.sx(-halfFar, zFar), yFar)
    p.close()
    drawPath(
        p,
        Brush.verticalGradient(
            colors = listOf(
                pal.lampGlow.copy(alpha = strength),
                pal.lampGlow.copy(alpha = strength * 0.12f),
            ),
            startY = yNear,
            endY = yFar,
        ),
    )
}
