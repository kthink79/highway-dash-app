package com.highwaydash.app.ui.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.ItemType
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.RoadClass
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * 원근 투영 카메라. 화면 아래(플레이어)에서 위(지평선)로 갈수록 좁아진다.
 * 종방향 탑다운 시점을 유지하면서도 300m 앞까지 읽을 수 있게 뒤쪽 높은 위치에서 본다.
 */
class RaceCamera(val w: Float, val h: Float, roadWidthM: Double) {
    val horizon: Float = h * 0.215f
    val playerY: Float = h * 0.735f
    val back: Double = 22.0
    val a: Float = (playerY - horizon) * back.toFloat()
    val focal: Float = (w * 0.94f) * back.toFloat() / roadWidthM.toFloat()

    fun sx(lat: Double, z: Double): Float = (w / 2f + (lat * focal / z).toFloat())
    fun gy(z: Double): Float = horizon + a / z.toFloat()
    fun scale(z: Double): Float = focal / z.toFloat()
}

private class Palette(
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
)

private fun paletteFor(weather: WeatherType): Palette = when (weather) {
    WeatherType.CLEAR -> Palette(
        skyTop = Color(0xFF0B1224), skyBottom = Color(0xFF2A3A55),
        grass = Color(0xFF23402C), grassDark = Color(0xFF1A3122),
        asphalt = Color(0xFF3A3F49), asphaltEdge = Color(0xFF4A505C),
        line = Color(0xFFF4F4F5), median = Color(0xFFB9BEC7),
        haze = Color(0xFF4A5F7A), particle = Color.White,
    )
    WeatherType.RAIN -> Palette(
        skyTop = Color(0xFF080C16), skyBottom = Color(0xFF1E2A3B),
        grass = Color(0xFF1B2A24), grassDark = Color(0xFF15211C),
        asphalt = Color(0xFF2B303A), asphaltEdge = Color(0xFF3A414E),
        line = Color(0xFFE8EDF2), median = Color(0xFF8C939D),
        haze = Color(0xFF3C4E63), particle = Color(0xFF9CC7E8),
    )
    WeatherType.SNOW -> Palette(
        skyTop = Color(0xFF151E2C), skyBottom = Color(0xFF44526A),
        grass = Color(0xFF9AA9B7), grassDark = Color(0xFF7C8B99),
        asphalt = Color(0xFF4C5563), asphaltEdge = Color(0xFF5C6675),
        line = Color(0xFFF8FAFC), median = Color(0xFFD5DBE3),
        haze = Color(0xFF8FA2B5), particle = Color(0xFFF8FAFC),
    )
    WeatherType.WIND -> Palette(
        skyTop = Color(0xFF0A1020), skyBottom = Color(0xFF24344A),
        grass = Color(0xFF26382B), grassDark = Color(0xFF1C2A20),
        asphalt = Color(0xFF343A44), asphaltEdge = Color(0xFF454C58),
        line = Color(0xFFF4F4F5), median = Color(0xFFAEB4BD),
        haze = Color(0xFF44607C), particle = Color(0xFFCDE7FF),
    )
}

private val trafficColors = listOf(
    Color(0xFFE5E7EB), Color(0xFF9CA3AF), Color(0xFF374151), Color(0xFF1D4ED8),
    Color(0xFFB91C1C), Color(0xFF0F766E), Color(0xFF7C3AED), Color(0xFFCA8A04),
)

private fun Color.darken(f: Float): Color = Color(
    red = red * (1 - f),
    green = green * (1 - f),
    blue = blue * (1 - f),
    alpha = alpha,
)

private fun addQuad(path: Path, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, x4: Float, y4: Float) {
    path.moveTo(x1, y1)
    path.lineTo(x2, y2)
    path.lineTo(x3, y3)
    path.lineTo(x4, y4)
    path.close()
}

/** 화면 프레임 한 장을 그린다. */
fun DrawScope.drawRaceScene(
    sim: RaceSim,
    t: Double,
    textMeasurer: TextMeasurer,
) {
    val track = sim.track
    val pal = paletteFor(sim.weather)
    val cam = RaceCamera(size.width, size.height, track.width)
    val rand = Random((t * 7).toInt())

    withTransform({
        if (sim.shake > 0.01f) {
            val amp = (sim.shake * 6.0).toFloat()
            translate(rand.nextFloat() * amp - amp / 2, rand.nextFloat() * amp - amp / 2)
        }
    }) {
        // ---- 하늘 / 지면
        drawRect(
            brush = Brush.verticalGradient(
                listOf(pal.skyTop, pal.skyBottom),
                startY = 0f,
                endY = cam.horizon + 30f,
            ),
            topLeft = Offset(0f, 0f),
            size = Size(size.width, cam.horizon + 30f),
        )
        drawRect(
            brush = Brush.verticalGradient(
                listOf(pal.haze, pal.grassDark, pal.grass),
                startY = cam.horizon,
                endY = size.height,
            ),
            topLeft = Offset(0f, cam.horizon),
            size = Size(size.width, size.height - cam.horizon),
        )

        val pp = track.poseAt(sim.s)
        val fx = sin(pp.heading)
        val fy = cos(pp.heading)
        val rx = cos(pp.heading)
        val ry = -sin(pp.heading)

        fun rel(ss: Double): Pair<Double, Double> {
            val p = track.poseAt(ss)
            val dx = p.x - pp.x
            val dy = p.y - pp.y
            val ahead = dx * fx + dy * fy
            val lat = dx * rx + dy * ry
            return (lat - sim.lateral) to (ahead + cam.back)
        }

        // ---- 도로 표본
        val samples = ArrayList<DoubleArray>(240) // [lat, z, s]
        var ss = sim.s - 70.0
        while (ss < sim.s + 700.0) {
            val (lat, z) = rel(ss)
            if (z > 2.5) samples.add(doubleArrayOf(lat, z, ss))
            val d = ss - sim.s
            // 도로가 90도 이상 꺾여 시야를 벗어나면 그 지점에서 끊는다(먼 구간이 화면을 가로지르는 것 방지).
            if (d > 25.0 && cos(track.poseAt(ss).heading - pp.heading) < 0.25) break
            ss += when {
                d < 90.0 -> 2.2
                d < 220.0 -> 5.0
                d < 400.0 -> 9.0
                else -> 16.0
            }
        }

        val half = track.width / 2.0

        // ---- 갓길 + 노면
        val shoulder = Path()
        val road = Path()
        for (i in samples.size - 2 downTo 0) {
            val a = samples[i]
            val b = samples[i + 1]
            addQuad(
                shoulder,
                cam.sx(a[0] - half - 1.3, a[1]), cam.gy(a[1]),
                cam.sx(a[0] + half + 1.3, a[1]), cam.gy(a[1]),
                cam.sx(b[0] + half + 1.3, b[1]), cam.gy(b[1]),
                cam.sx(b[0] - half - 1.3, b[1]), cam.gy(b[1]),
            )
        }
        drawPath(shoulder, pal.asphaltEdge)
        for (i in samples.size - 2 downTo 0) {
            val a = samples[i]
            val b = samples[i + 1]
            addQuad(
                road,
                cam.sx(a[0] - half, a[1]), cam.gy(a[1]),
                cam.sx(a[0] + half, a[1]), cam.gy(a[1]),
                cam.sx(b[0] + half, b[1]), cam.gy(b[1]),
                cam.sx(b[0] - half, b[1]), cam.gy(b[1]),
            )
        }
        drawPath(road, pal.asphalt)

        // ---- 가장자리 실선
        val edgeW = 0.20
        val edgePath = Path()
        for (i in 0 until samples.size - 1) {
            val a = samples[i]
            val b = samples[i + 1]
            addQuad(
                edgePath,
                cam.sx(a[0] - half + edgeW, a[1]), cam.gy(a[1]),
                cam.sx(a[0] - half - edgeW, a[1]), cam.gy(a[1]),
                cam.sx(b[0] - half - edgeW, b[1]), cam.gy(b[1]),
                cam.sx(b[0] - half + edgeW, b[1]), cam.gy(b[1]),
            )
            addQuad(
                edgePath,
                cam.sx(a[0] + half - edgeW, a[1]), cam.gy(a[1]),
                cam.sx(a[0] + half + edgeW, a[1]), cam.gy(a[1]),
                cam.sx(b[0] + half + edgeW, b[1]), cam.gy(b[1]),
                cam.sx(b[0] + half - edgeW, b[1]), cam.gy(b[1]),
            )
        }
        drawPath(edgePath, pal.line.copy(alpha = 0.9f))

        // ---- 차선 점선
        val lanePath = Path()
        for (lane in 1 until track.lanes) {
            val off = -half + track.laneWidthM * lane
            for (i in 0 until samples.size - 1) {
                val a = samples[i]
                val b = samples[i + 1]
                val sm = (a[2] + b[2]) / 2.0
                val phase = ((sm % 12.0) + 12.0) % 12.0
                if (phase > 7.0) continue
                val lw = 0.085
                addQuad(
                    lanePath,
                    cam.sx(a[0] + off - lw, a[1]), cam.gy(a[1]),
                    cam.sx(a[0] + off + lw, a[1]), cam.gy(a[1]),
                    cam.sx(b[0] + off + lw, b[1]), cam.gy(b[1]),
                    cam.sx(b[0] + off - lw, b[1]), cam.gy(b[1]),
                )
            }
        }
        drawPath(lanePath, pal.line.copy(alpha = 0.92f))

        // ---- 중앙분리대(왼쪽 경계)
        if (track.roadClass == RoadClass.EXPRESSWAY || track.roadClass == RoadClass.MOTORWAY) {
            val medianPath = Path()
            val mw = 0.5
            for (i in 0 until samples.size - 1) {
                val a = samples[i]
                val b = samples[i + 1]
                addQuad(
                    medianPath,
                    cam.sx(a[0] - half - mw, a[1]), cam.gy(a[1]),
                    cam.sx(a[0] - half, a[1]), cam.gy(a[1]),
                    cam.sx(b[0] - half, b[1]), cam.gy(b[1]),
                    cam.sx(b[0] - half - mw, b[1]), cam.gy(b[1]),
                )
            }
            drawPath(medianPath, pal.median.copy(alpha = 0.95f))
        }

        drawSigns(sim, cam, textMeasurer)

        // ---- 아이템
        for (item in sim.items) {
            val (lat, z) = rel(item.s)
            if (z < 4.0 || z > 420.0) continue
            val cx = cam.sx(lat, z)
            val cy = cam.gy(z)
            val r = max(2.4f, 1.1f * cam.scale(z))
            when (item.type) {
                ItemType.COIN -> {
                    drawCircle(Color(0xFFFFD54A), r, Offset(cx, cy - r * 1.3f))
                    drawCircle(Color(0xFFB45309), r * 0.55f, Offset(cx, cy - r * 1.3f))
                }
                ItemType.REPAIR -> {
                    drawCircle(Color(0xFF22C55E), r * 1.15f, Offset(cx, cy - r * 1.3f))
                    drawRect(Color.White, Offset(cx - r * 0.16f, cy - r * 1.85f), Size(r * 0.32f, r * 1.1f))
                    drawRect(Color.White, Offset(cx - r * 0.55f, cy - r * 1.46f), Size(r * 1.1f, r * 0.32f))
                }
                ItemType.TURBO -> {
                    drawCircle(Color(0xFF38BDF8).copy(alpha = 0.9f), r * 1.2f, Offset(cx, cy - r * 1.3f))
                    val p = Path().apply {
                        moveTo(cx, cy - r * 2.3f)
                        lineTo(cx + r * 0.7f, cy - r * 1.0f)
                        lineTo(cx + r * 0.22f, cy - r * 1.0f)
                        lineTo(cx + r * 0.3f, cy - r * 0.35f)
                        lineTo(cx - r * 0.62f, cy - r * 1.5f)
                        lineTo(cx - r * 0.15f, cy - r * 1.5f)
                        close()
                    }
                    drawPath(p, Color.White)
                }
            }
        }

        // ---- 교통 차량 (먼 것부터)
        for (car in sim.traffic.sortedByDescending { it.s }) {
            val (lat, z) = rel(car.s)
            if (z < 3.0 || z > 620.0) continue
            val color = trafficColors[car.colorSeed % trafficColors.size]
            drawVehicle(
                cam = cam,
                lat = lat,
                z = z,
                length = car.kind.lengthM,
                width = car.kind.widthM,
                body = color,
                roof = color.darken(0.32f),
                blinker = car.blinkerOn,
                isPlayer = false,
                invuln = 0.0,
            )
        }

        // ---- 플레이어 차량
        drawVehicle(
            cam = cam,
            lat = 0.0,
            z = cam.back,
            length = sim.car.lengthM,
            width = sim.car.widthM,
            body = sim.car.bodyColor,
            roof = sim.car.accentColor,
            blinker = false,
            isPlayer = true,
            invuln = sim.invuln,
            bodyStyle = sim.car.body,
        )

        // ---- 대기 원근(먼 곳 안개)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(pal.haze.copy(alpha = 0.55f), pal.haze.copy(alpha = 0f)),
                startY = cam.horizon,
                endY = cam.horizon + size.height * 0.17f,
            ),
            topLeft = Offset(0f, cam.horizon),
            size = Size(size.width, size.height * 0.17f),
        )

        drawWeatherParticles(sim, t, pal, rand)

        // ---- 속도감
        val spd = (sim.speed / 58.0).coerceIn(0.0, 1.0).toFloat()
        if (spd > 0.35f) {
            val alpha = ((spd - 0.35f) / 0.65f) * 0.22f
            repeat(24) {
                val x = rand.nextFloat() * size.width
                val y0 = cam.horizon + rand.nextFloat() * (size.height - cam.horizon)
                val len = 24f + rand.nextFloat() * 80f * spd
                drawLine(
                    color = Color.White.copy(alpha = alpha),
                    start = Offset(x, y0),
                    end = Offset(x, y0 + len),
                    strokeWidth = 1.4f,
                )
            }
        }
    }
}

private fun DrawScope.drawSigns(sim: RaceSim, cam: RaceCamera, textMeasurer: TextMeasurer) {
    val track = sim.track
    val spacing = 1000.0
    val first = floor(sim.s / spacing).toInt() - 1
    for (k in first..first + 2) {
        val ss = k * spacing + 350.0
        if (ss < 40.0 || ss > track.length - 20.0) continue
        val z = (ss - sim.s) + cam.back
        if (z < 35.0 || z > 560.0) continue
        val pose = track.poseAt(ss)
        val pp = track.poseAt(sim.s)
        val dx = pose.x - pp.x
        val dy = pose.y - pp.y
        val lat = (dx * cos(pp.heading) + dy * -sin(pp.heading)) - sim.lateral + track.width / 2.0 + 2.6
        val x = cam.sx(lat, z)
        val gy = cam.gy(z)
        val s = cam.scale(z)
        val boardW = 5.0f * s
        if (boardW < 30f) continue
        val postH = 5.6f * s
        val boardH = 2.1f * s
        drawRect(Color(0xFF6B7280), Offset(x - boardW / 2f, gy - postH), Size(0.26f * s, postH))
        drawRect(Color(0xFF6B7280), Offset(x + boardW / 2f - 0.26f * s, gy - postH), Size(0.26f * s, postH))
        drawRect(Color(0xFF14532D), Offset(x - boardW / 2f, gy - postH), Size(boardW, boardH))
        drawRect(
            Color(0xFFE5E7EB).copy(alpha = 0.85f),
            Offset(x - boardW / 2f, gy - postH),
            Size(boardW, boardH),
            style = Stroke(width = max(1f, 0.07f * s)),
        )
        val remainKm = ((track.length - ss) / 1000.0).coerceAtLeast(0.0)
        val text = if (remainKm >= 0.1) "${track.toName} ${"%.1f".format(remainKm)}km" else "${track.toName} 진출"
        // 폰트 크기를 0.5sp 단위로 양자화해 매 프레임 재측정 비용을 줄인다.
        val sizeSp = ((max(7f, 0.55f * s) * 2f).toInt() / 2f)
        val layout = textMeasurer.measure(
            AnnotatedString(text),
            style = TextStyle(
                color = Color.White,
                fontSize = sizeSp.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
        if (layout.size.width < boardW) {
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(x - layout.size.width / 2f, gy - postH + boardH * 0.25f),
            )
        }
    }
}

private fun DrawScope.drawVehicle(
    cam: RaceCamera,
    lat: Double,
    z: Double,
    length: Double,
    width: Double,
    body: Color,
    roof: Color,
    blinker: Boolean,
    isPlayer: Boolean,
    invuln: Double,
    bodyStyle: BodyStyle? = null,
) {
    val zf = z + length / 2.0
    val zr = z - length / 2.0
    if (zr < 2.5) return
    val l = lat - width / 2.0
    val r = lat + width / 2.0
    val hCar = if (bodyStyle == BodyStyle.SUV) 1.55 else if (bodyStyle == BodyStyle.MUSCLE) 1.28 else 1.32

    fun topY(zz: Double): Float = cam.gy(zz) - (hCar * cam.focal / zz).toFloat()

    // 그림자
    val shadow = Path().apply {
        moveTo(cam.sx(l - 0.16, zr - 0.3), cam.gy(zr - 0.3))
        lineTo(cam.sx(r + 0.16, zr - 0.3), cam.gy(zr - 0.3))
        lineTo(cam.sx(r + 0.16, zf + 0.3), cam.gy(zf + 0.3))
        lineTo(cam.sx(l - 0.16, zf + 0.3), cam.gy(zf + 0.3))
        close()
    }
    drawPath(shadow, Color.Black.copy(alpha = 0.26f))

    // 옆면
    val leftSide = Path().apply {
        moveTo(cam.sx(l, zr), topY(zr))
        lineTo(cam.sx(l, zr), cam.gy(zr))
        lineTo(cam.sx(l, zf), cam.gy(zf))
        lineTo(cam.sx(l, zf), topY(zf))
        close()
    }
    val rightSide = Path().apply {
        moveTo(cam.sx(r, zr), topY(zr))
        lineTo(cam.sx(r, zr), cam.gy(zr))
        lineTo(cam.sx(r, zf), cam.gy(zf))
        lineTo(cam.sx(r, zf), topY(zf))
        close()
    }
    drawPath(leftSide, body.darken(0.42f))
    drawPath(rightSide, body.darken(0.42f))

    // 상면
    val top = Path().apply {
        moveTo(cam.sx(l, zr), topY(zr))
        lineTo(cam.sx(r, zr), topY(zr))
        lineTo(cam.sx(r, zf), topY(zf))
        lineTo(cam.sx(l, zf), topY(zf))
        close()
    }
    drawPath(top, body)

    // 후면 패널
    val rear = Path().apply {
        moveTo(cam.sx(l, zr), topY(zr))
        lineTo(cam.sx(r, zr), topY(zr))
        lineTo(cam.sx(r, zr), cam.gy(zr))
        lineTo(cam.sx(l, zr), cam.gy(zr))
        close()
    }
    drawPath(rear, body.darken(0.26f))

    // 캐빈(지붕)
    val cabHalf = width * if (bodyStyle == BodyStyle.SUV) 0.36 else 0.32
    val czf = zf - length * if (bodyStyle == BodyStyle.SUV) 0.18 else 0.24
    val czr = zr + length * 0.20
    val cabin = Path().apply {
        moveTo(cam.sx(lat - cabHalf, czr), topY(czr) - 2f)
        lineTo(cam.sx(lat + cabHalf, czr), topY(czr) - 2f)
        lineTo(cam.sx(lat + cabHalf, czf), topY(czf) - 2f)
        lineTo(cam.sx(lat - cabHalf, czf), topY(czf) - 2f)
        close()
    }
    drawPath(cabin, roof)

    // 뒷유리
    val glass = Path().apply {
        moveTo(cam.sx(lat - cabHalf + 0.05, czr + 0.04), topY(czr) - 2f)
        lineTo(cam.sx(lat + cabHalf - 0.05, czr + 0.04), topY(czr) - 2f)
        lineTo(cam.sx(lat + cabHalf - 0.05, czr + length * 0.15), topY(czr) - 2f)
        lineTo(cam.sx(lat - cabHalf + 0.05, czr + length * 0.15), topY(czr) - 2f)
        close()
    }
    drawPath(glass, Color(0xFF111C2E).copy(alpha = 0.92f))

    // 후미등 + 번호판
    val rearTop = topY(zr)
    val rearBottom = cam.gy(zr)
    val lampH = (rearBottom - rearTop) * 0.16f
    val lampY = rearTop + (rearBottom - rearTop) * 0.5f
    val lampW = (cam.sx(l + 0.75, zr) - cam.sx(l, zr)).coerceAtLeast(3f)
    drawRect(Color(0xFFEF4444).copy(alpha = 0.95f), Offset(cam.sx(l + 0.24, zr), lampY), Size(lampW, lampH))
    drawRect(Color(0xFFEF4444).copy(alpha = 0.95f), Offset(cam.sx(r - 0.24, zr) - lampW, lampY), Size(lampW, lampH))
    val plateW = (cam.sx(0.35, zr) - cam.sx(-0.35, zr)).coerceAtLeast(4f)
    drawRect(
        Color(0xFFE2E8F0).copy(alpha = 0.85f),
        Offset(cam.sx(-0.3, zr), rearTop + (rearBottom - rearTop) * 0.68f),
        Size(plateW, ((rearBottom - rearTop) * 0.10f).coerceAtLeast(1.5f)),
    )

    if (blinker) {
        val on = (System.nanoTime() / 200_000_000L) % 2L == 0L
        if (on) {
            val c = Color(0xFFFFB020)
            val rad = (0.22f * cam.scale(z)).coerceAtLeast(1.6f)
            drawCircle(c, rad, Offset(cam.sx(l + 0.2, zr), rearTop + (rearBottom - rearTop) * 0.22f))
            drawCircle(c, rad, Offset(cam.sx(r - 0.2, zr), rearTop + (rearBottom - rearTop) * 0.22f))
        }
    }

    if (isPlayer && invuln > 0.0 && (System.nanoTime() / 90_000_000L) % 2L == 0L) {
        drawPath(top, Color.White.copy(alpha = 0.30f))
    }
}

private fun DrawScope.drawWeatherParticles(sim: RaceSim, t: Double, pal: Palette, rand: Random) {
    when (sim.weather) {
        WeatherType.RAIN -> {
            for (i in 0 until 150) {
                val seedX = ((i * 37) % 1000) / 1000f
                val y = ((t * 900 + i * 53) % (size.height + 200)).toFloat() - 100f
                val x = ((seedX * size.width + y * 0.35f) % size.width + size.width) % size.width
                drawLine(
                    color = pal.particle.copy(alpha = 0.45f),
                    start = Offset(x, y),
                    end = Offset(x - 7f, y + 26f),
                    strokeWidth = 2f,
                )
            }
            drawRect(Color(0xFF5B7FA6).copy(alpha = 0.10f), size = size)
        }
        WeatherType.SNOW -> {
            for (i in 0 until 110) {
                val seedX = ((i * 61) % 1000) / 1000f
                val y = ((t * 190 + i * 71) % (size.height + 120)).toFloat() - 60f
                val x = seedX * size.width + sin(t * 1.2 + i).toFloat() * 26f
                val r = 1.3f + (i % 4) * 0.8f
                drawCircle(pal.particle.copy(alpha = 0.75f), r, Offset(((x % size.width) + size.width) % size.width, y))
            }
            drawRect(Color.White.copy(alpha = 0.05f), size = size)
        }
        WeatherType.WIND -> {
            for (i in 0 until 60) {
                val y = ((i * 97 + t * 120) % size.height).toFloat()
                val x = ((i * 173 + t * 900) % (size.width + 300)).toFloat() - 150f
                val len = 40f + (i % 5) * 22f
                drawLine(
                    color = pal.particle.copy(alpha = 0.22f),
                    start = Offset(x, y),
                    end = Offset(x + len, y + 6f),
                    strokeWidth = 1.4f,
                )
            }
        }
        WeatherType.CLEAR -> Unit
    }
}
