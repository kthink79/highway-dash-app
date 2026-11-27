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
import com.highwaydash.app.game.SceneProjection
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.RoadClass
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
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

        // ---- 아이템 (item.lateral을 더해야 도로 위 실제 횡위치에 그려진다)
        for (item in sim.items) {
            val (centerLat, z) = rel(item.s)
            if (z < 4.0 || z > 420.0) continue
            val lat = SceneProjection.itemLat(centerLat, item.lateral)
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
            val (centerLat, z) = rel(car.s)
            // 차체 앞부분이 아직 시야 안이면 그린다(중심 거리로 잘라 긴 화물차가 사라지지 않게).
            if (z + car.kind.lengthM / 2.0 < NEAR_CLIP_Z || z > 620.0) continue
            val carLat = SceneProjection.trafficLat(sim, centerLat, car.laneF)
            val color = trafficColors[car.colorSeed % trafficColors.size]
            drawVehicle(
                cam = cam,
                lat = carLat,
                z = z,
                length = car.kind.lengthM,
                width = car.kind.widthM,
                body = color,
                roof = color.darken(0.32f),
                blinker = car.blinkerOn,
                isPlayer = false,
                invuln = 0.0,
                trafficKind = car.kind,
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

// ======================================================================
//  차량 그래픽 — 뒤에서 본 입체 실루엣
// ======================================================================

/** 카메라 앞 최소 거리. 이보다 가까운 부분은 잘라 그린다(투영 발산 방지). */
private const val NEAR_CLIP_Z = 2.5

private fun Color.lighten(f: Float): Color = Color(
    red = red + (1f - red) * f,
    green = green + (1f - green) * f,
    blue = blue + (1f - blue) * f,
    alpha = alpha,
)

/** 꼭짓점을 둥글게 깎은 다각형을 Path에 추가한다(화면 좌표 기준). */
private fun Path.roundedPolygon(pts: List<Offset>, radius: Float) {
    val n = pts.size
    if (n < 3) return
    val inX = FloatArray(n)
    val inY = FloatArray(n)
    val outX = FloatArray(n)
    val outY = FloatArray(n)
    for (i in 0 until n) {
        val cx = pts[i].x
        val cy = pts[i].y
        val p0 = pts[(i - 1 + n) % n]
        val p2 = pts[(i + 1) % n]
        val ix = p0.x - cx
        val iy = p0.y - cy
        val ox = p2.x - cx
        val oy = p2.y - cy
        val il = sqrt(ix * ix + iy * iy)
        val ol = sqrt(ox * ox + oy * oy)
        val rr = min(radius, min(il, ol) * 0.45f)
        if (il > 1e-4f) {
            inX[i] = cx + ix / il * rr
            inY[i] = cy + iy / il * rr
        } else {
            inX[i] = cx
            inY[i] = cy
        }
        if (ol > 1e-4f) {
            outX[i] = cx + ox / ol * rr
            outY[i] = cy + oy / ol * rr
        } else {
            outX[i] = cx
            outY[i] = cy
        }
    }
    moveTo(outX[0], outY[0])
    for (i in 1..n) {
        val j = i % n
        lineTo(inX[j], inY[j])
        quadraticBezierTo(pts[j].x, pts[j].y, outX[j], outY[j])
    }
    close()
}

/** 화면 좌표 사각형(모서리 둥글게). */
private fun DrawScope.faceRect(x0: Float, x1: Float, y0: Float, y1: Float, radius: Float, color: Color) {
    val ax = min(x0, x1)
    val bx = max(x0, x1)
    val ay = min(y0, y1)
    val by = max(y0, y1)
    val p = Path()
    p.roundedPolygon(
        listOf(Offset(ax, ay), Offset(bx, ay), Offset(bx, by), Offset(ax, by)),
        radius,
    )
    drawPath(p, color)
}

/** 화면 좌표 사각형(세로 그라데이션). */
private fun DrawScope.faceRectGradient(
    x0: Float,
    x1: Float,
    y0: Float,
    y1: Float,
    radius: Float,
    top: Color,
    bottom: Color,
) {
    val ax = min(x0, x1)
    val bx = max(x0, x1)
    val ay = min(y0, y1)
    val by = max(y0, y1)
    val p = Path()
    p.roundedPolygon(
        listOf(Offset(ax, ay), Offset(bx, ay), Offset(bx, by), Offset(ax, by)),
        radius,
    )
    drawPath(p, Brush.verticalGradient(listOf(top, bottom), startY = ay, endY = by))
}

/** 승용차 계열 실루엣 파라미터(미터 단위). */
private data class PassengerShape(
    val deckH: Double,      // 벨트라인(차체 상면) 높이
    val roofH: Double,      // 지붕 높이
    val cabinRear: Double,  // 뒤끝에서 캐빈 시작까지 (길이 대비 비율)
    val cabinFront: Double, // 앞끝에서 캐빈 끝까지 (길이 대비 비율)
    val cabinHalf: Double,  // 캐빈 밑폭 / 차체 폭 비율
    val roofTaper: Double,  // 지붕 폭 / 캐빈 밑폭 비율
    val tailBar: Boolean,   // 풀폭 LED 리어램프 바
    val spoiler: Int,       // 0 없음, 1 리핑, 2 덕테일
    val dualExhaust: Boolean,
    val roofRail: Boolean,
)

private fun passengerShape(bodyStyle: BodyStyle?, kind: TrafficKind?): PassengerShape = when {
    kind == TrafficKind.VAN -> PassengerShape(1.24, 2.04, 0.03, 0.12, 0.90, 0.95, false, 0, false, false)
    kind == TrafficKind.SUV -> PassengerShape(1.16, 1.82, 0.02, 0.22, 0.88, 0.93, false, 0, false, true)
    kind == TrafficKind.SEDAN -> PassengerShape(1.00, 1.44, 0.18, 0.30, 0.82, 0.88, false, 0, false, false)
    bodyStyle == BodyStyle.SUV -> PassengerShape(1.16, 1.86, 0.02, 0.20, 0.88, 0.93, false, 0, false, true)
    bodyStyle == BodyStyle.COUPE -> PassengerShape(0.92, 1.24, 0.08, 0.26, 0.80, 0.86, true, 1, true, false)
    bodyStyle == BodyStyle.MUSCLE -> PassengerShape(1.00, 1.30, 0.14, 0.28, 0.78, 0.84, true, 2, true, false)
    bodyStyle == BodyStyle.HATCH -> PassengerShape(1.04, 1.52, 0.04, 0.18, 0.86, 0.88, false, 0, false, false)
    else -> PassengerShape(1.00, 1.44, 0.18, 0.30, 0.82, 0.88, false, 0, false, false)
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
    trafficKind: TrafficKind? = null,
) {
    val zFront = z + length / 2.0
    if (zFront < NEAR_CLIP_Z) return
    val zf = zFront
    // 차체 앞부분이 시야 안이면 뒤쪽만 잘라 계속 그린다(긴 화물차·버스가 갑자기 사라지지 않게).
    val zr = max(z - length / 2.0, NEAR_CLIP_Z)
    if (zf - zr < 0.05) return

    when (trafficKind) {
        TrafficKind.TRUCK -> drawTruck(cam, lat, zr, zf, length, width, body, roof, blinker, isPlayer, invuln)
        TrafficKind.BUS -> drawBus(cam, lat, zr, zf, length, width, body, roof, blinker, isPlayer, invuln)
        else -> drawPassenger(
            cam, lat, zr, zf, length, width, body, roof,
            passengerShape(bodyStyle, trafficKind), blinker, isPlayer, invuln,
        )
    }
}

/** 승용차·쿠페·머슬카·SUV·밴 공통 실루엣. */
private fun DrawScope.drawPassenger(
    cam: RaceCamera,
    lat: Double,
    zr: Double,
    zf: Double,
    length: Double,
    width: Double,
    body: Color,
    roofColor: Color,
    shape: PassengerShape,
    blinker: Boolean,
    isPlayer: Boolean,
    invuln: Double,
) {
    val l = lat - width / 2.0
    val r = lat + width / 2.0
    val deck = shape.deckH
    val roofH = shape.roofH

    fun px(v: Double, zz: Double): Float = cam.sx(v, zz)
    fun py(zz: Double, h: Double): Float = cam.gy(zz) - (h * cam.focal / zz).toFloat()
    fun mpx(zz: Double, m: Double): Float = (m * cam.focal / zz).toFloat()

    val yBot = cam.gy(zr)
    val yDeck = py(zr, deck)
    val detail = px(r, zr) - px(l, zr) > 15f

    // ---- 그림자
    val shNear = max(zr - 0.5, 1.2)
    val shadow = Path()
    shadow.roundedPolygon(
        listOf(
            Offset(px(l - 0.30, shNear), cam.gy(shNear)),
            Offset(px(r + 0.30, shNear), cam.gy(shNear)),
            Offset(px(r + 0.30, zf + 0.2), cam.gy(zf + 0.2)),
            Offset(px(l - 0.30, zf + 0.2), cam.gy(zf + 0.2)),
        ),
        mpx(zr, 0.30),
    )
    drawPath(shadow, Color.Black.copy(alpha = 0.24f))

    // ---- 차체 후면(둥근 모서리 + 세로 음영)
    val rear = Path()
    rear.roundedPolygon(
        listOf(Offset(px(l, zr), yDeck), Offset(px(r, zr), yDeck), Offset(px(r, zr), yBot), Offset(px(l, zr), yBot)),
        mpx(zr, 0.21),
    )
    drawPath(
        rear,
        Brush.verticalGradient(
            colors = listOf(body.lighten(0.16f), body, body.darken(0.36f)),
            startY = yDeck,
            endY = yBot,
        ),
    )

    // ---- 범퍼(하단 어두운 밴드) + 트렁크 리드 라인
    val bumperH = deck * 0.27
    faceRect(
        px(l + 0.03, zr), px(r - 0.03, zr),
        py(zr, bumperH), yBot,
        mpx(zr, 0.15), body.darken(0.50f).copy(alpha = 0.55f),
    )
    if (detail) {
        drawLine(
            body.darken(0.45f).copy(alpha = 0.45f),
            Offset(px(l + 0.05, zr), py(zr, deck * 0.60)),
            Offset(px(r - 0.05, zr), py(zr, deck * 0.60)),
            max(1f, mpx(zr, 0.02)),
        )
    }

    // ---- 뒷바퀴(둥근 타이어 + 휠) + 펜더 아치
    val arch = body.darken(0.55f)
    for (side in intArrayOf(-1, 1)) {
        val cx = lat + side * (width / 2.0 - 0.14)
        val wx = mpx(zr, 0.17)
        val tyreTop = py(zr, 0.70)
        drawOval(
            Color(0xFF0C1015),
            Offset(px(cx, zr) - wx, tyreTop),
            Size(wx * 2f, (yBot - tyreTop).coerceAtLeast(1f)),
        )
        if (detail) {
            val hx = wx * 0.50f
            drawOval(
                Color(0xFF98A3B2).copy(alpha = 0.45f),
                Offset(px(cx, zr) - hx, tyreTop + (yBot - tyreTop) * 0.28f),
                Size(hx * 2f, (yBot - tyreTop) * 0.36f),
            )
        }
        val archPath = Path()
        archPath.moveTo(px(cx - 0.32, zr), py(zr, 0.72))
        archPath.quadraticBezierTo(px(cx, zr), py(zr, 1.02), px(cx + 0.32, zr), py(zr, 0.72))
        drawPath(archPath, arch.copy(alpha = 0.85f), style = Stroke(width = max(1f, mpx(zr, 0.045))))
    }

    // ---- 상면(데크)
    val deckPath = Path()
    deckPath.roundedPolygon(
        listOf(
            Offset(px(l, zr), yDeck),
            Offset(px(r, zr), yDeck),
            Offset(px(r, zf), py(zf, deck)),
            Offset(px(l, zf), py(zf, deck)),
        ),
        mpx(zr, 0.16),
    )
    drawPath(
        deckPath,
        Brush.linearGradient(
            colors = listOf(body.lighten(0.32f), body.lighten(0.08f)),
            start = Offset(px(lat, zr), yDeck),
            end = Offset(px(lat, zf), py(zf, deck)),
        ),
    )
    if (detail) {
        val hl = max(1f, mpx(zr, 0.035))
        drawLine(Color.White.copy(alpha = 0.24f), Offset(px(l, zr), yDeck), Offset(px(l, zf), py(zf, deck)), hl)
        drawLine(Color.White.copy(alpha = 0.16f), Offset(px(r, zr), yDeck), Offset(px(r, zf), py(zf, deck)), hl)
    }

    // ---- 캐빈(기둥) + 뒷유리 + 지붕
    val czr = zr + length * shape.cabinRear
    val czf = zf - length * shape.cabinFront
    val halfCab = width / 2.0 * shape.cabinHalf
    val halfRoof = halfCab * shape.roofTaper
    val roofRear = czr + (czf - czr) * 0.36

    val cab = Path()
    cab.roundedPolygon(
        listOf(
            Offset(px(lat - halfCab, czr), py(czr, deck)),
            Offset(px(lat - halfRoof, roofRear), py(roofRear, roofH)),
            Offset(px(lat + halfRoof, roofRear), py(roofRear, roofH)),
            Offset(px(lat + halfCab, czr), py(czr, deck)),
        ),
        mpx(czr, 0.16),
    )
    drawPath(
        cab,
        Brush.verticalGradient(
            colors = listOf(body.lighten(0.12f), body.darken(0.22f)),
            startY = py(roofRear, roofH),
            endY = py(czr, deck),
        ),
    )

    val gi = 0.095
    val glassLowZ = czr + 0.04
    val glass = Path()
    glass.roundedPolygon(
        listOf(
            Offset(px(lat - halfCab + gi, glassLowZ), py(glassLowZ, deck + 0.03)),
            Offset(px(lat - halfRoof + gi * 0.85, roofRear - 0.02), py(roofRear, roofH - 0.03)),
            Offset(px(lat + halfRoof - gi * 0.85, roofRear - 0.02), py(roofRear, roofH - 0.03)),
            Offset(px(lat + halfCab - gi, glassLowZ), py(glassLowZ, deck + 0.03)),
        ),
        mpx(czr, 0.09),
    )
    drawPath(
        glass,
        Brush.linearGradient(
            colors = listOf(Color(0xFF2A435F), Color(0xFF070D17)),
            start = Offset(px(lat, roofRear), py(roofRear, roofH)),
            end = Offset(px(lat, glassLowZ), py(glassLowZ, deck)),
        ),
    )
    if (detail) {
        val zA = roofRear + (czr - roofRear) * 0.18
        val zB = roofRear + (czr - roofRear) * 0.46
        val streak = Path()
        streak.moveTo(px(lat - halfRoof * 0.62, zA), py(zA, roofH - 0.16))
        streak.lineTo(px(lat + halfRoof * 0.18, zA), py(zA, roofH - 0.16))
        streak.lineTo(px(lat + halfRoof * 0.02, zB), py(zB, deck + 0.34))
        streak.lineTo(px(lat - halfRoof * 0.80, zB), py(zB, deck + 0.34))
        streak.close()
        drawPath(streak, Color.White.copy(alpha = 0.11f))

        // 하이마운트 제동등
        faceRect(
            px(lat - 0.26, roofRear), px(lat + 0.26, roofRear),
            py(roofRear, roofH - 0.02), py(roofRear, roofH - 0.09),
            0f, Color(0xFFFF4D6A).copy(alpha = 0.8f),
        )
    }

    val roofPath = Path()
    roofPath.roundedPolygon(
        listOf(
            Offset(px(lat - halfRoof, roofRear), py(roofRear, roofH)),
            Offset(px(lat + halfRoof, roofRear), py(roofRear, roofH)),
            Offset(px(lat + halfRoof * 0.97, czf), py(czf, roofH)),
            Offset(px(lat - halfRoof * 0.97, czf), py(czf, roofH)),
        ),
        mpx(czf, 0.12),
    )
    drawPath(
        roofPath,
        Brush.linearGradient(
            colors = listOf(roofColor.lighten(0.26f), roofColor.darken(0.12f)),
            start = Offset(px(lat, roofRear), py(roofRear, roofH)),
            end = Offset(px(lat, czf), py(czf, roofH)),
        ),
    )
    if (shape.roofRail && detail) {
        for (side in intArrayOf(-1, 1)) {
            val rz = lat + side * (halfRoof - 0.10)
            faceRect(
                px(rz - 0.035, roofRear), px(rz + 0.035, roofRear),
                py(roofRear, roofH + 0.075), py(roofRear, roofH + 0.005),
                0f, Color(0xFF20242C).copy(alpha = 0.9f),
            )
        }
    }

    // ---- 사이드 미러
    if (detail) {
        for (side in intArrayOf(-1, 1)) {
            val m0 = lat + side * (halfCab - 0.02)
            val m1 = lat + side * (halfCab + 0.26)
            faceRect(
                px(m0, czf), px(m1, czf),
                py(czf, deck + 0.44), py(czf, deck + 0.24),
                mpx(czf, 0.05), body.darken(0.32f),
            )
        }
    }

    // ---- 리어 스포일러
    if (shape.spoiler > 0) {
        val sz0 = zr + 0.03
        val sz1 = zr + 0.03 + if (shape.spoiler == 2) 0.22 else 0.16
        val sh0 = deck + if (shape.spoiler == 2) 0.10 else 0.05
        val sh1 = sh0 + if (shape.spoiler == 2) 0.16 else 0.09
        val sw = width * 0.47
        for (side in intArrayOf(-1, 1)) {
            val sx = lat + side * sw * 0.62
            faceRect(
                px(sx - 0.05, zr + 0.02), px(sx + 0.05, zr + 0.02),
                py(zr, sh0), py(zr, deck), 0f, body.darken(0.45f),
            )
        }
        val spoilerPath = Path()
        spoilerPath.roundedPolygon(
            listOf(
                Offset(px(lat - sw, sz0), py(sz0, sh1)),
                Offset(px(lat + sw, sz0), py(sz0, sh1)),
                Offset(px(lat + sw, sz1), py(sz1, sh0)),
                Offset(px(lat - sw, sz1), py(sz1, sh0)),
            ),
            mpx(sz0, 0.06),
        )
        drawPath(spoilerPath, body.darken(0.20f))
    }

    // ---- 후미등(LED 바 또는 클러스터) + 글로우
    val lampTop = py(zr, deck * 0.84)
    val lampBot = py(zr, deck * 0.63)
    val pad = mpx(zr, 0.05)
    if (shape.tailBar) {
        val bx0 = px(l + 0.14, zr)
        val bx1 = px(r - 0.14, zr)
        faceRect(bx0 - pad, bx1 + pad, lampTop - pad, lampBot + pad, mpx(zr, 0.09), Color(0xFFFF2D55).copy(alpha = 0.14f))
        faceRect(bx0, bx1, lampTop, lampBot, mpx(zr, 0.05), Color(0xFFE11D48))
        if (detail) {
            faceRect(
                bx0, bx1, lampTop, lampTop + (lampBot - lampTop) * 0.34f,
                mpx(zr, 0.04), Color(0xFFFF7A8C).copy(alpha = 0.75f),
            )
        }
    } else {
        for (side in intArrayOf(-1, 1)) {
            val w0 = lat + side * (width / 2.0 - 0.16)
            val w1 = lat + side * (width / 2.0 - 0.80)
            val x0 = px(min(w0, w1), zr)
            val x1 = px(max(w0, w1), zr)
            faceRect(x0 - pad, x1 + pad, lampTop - pad, lampBot + pad, mpx(zr, 0.09), Color(0xFFFF2D55).copy(alpha = 0.12f))
            faceRect(x0, x1, lampTop, lampBot, mpx(zr, 0.05), Color(0xFFD91E3F))
            if (detail) {
                faceRect(
                    x0, x1, lampTop, lampTop + (lampBot - lampTop) * 0.36f,
                    mpx(zr, 0.04), Color(0xFFFF8391).copy(alpha = 0.7f),
                )
            }
        }
    }

    // ---- 번호판(차체 중심 기준)
    val plateW = 0.50
    faceRect(
        px(lat - plateW / 2 - 0.02, zr), px(lat + plateW / 2 + 0.02, zr),
        py(zr, deck * 0.50), py(zr, deck * 0.32),
        mpx(zr, 0.03), Color(0xFF1B222C).copy(alpha = 0.85f),
    )
    faceRect(
        px(lat - plateW / 2, zr), px(lat + plateW / 2, zr),
        py(zr, deck * 0.47), py(zr, deck * 0.35),
        mpx(zr, 0.02), Color(0xFFE7ECF3).copy(alpha = 0.92f),
    )

    // ---- 듀얼 머플러 / 리플렉터
    if (shape.dualExhaust && detail) {
        for (side in intArrayOf(-1, 1)) {
            val ex = lat + side * 0.34
            faceRect(
                px(ex - 0.07, zr), px(ex + 0.07, zr),
                py(zr, 0.30), py(zr, 0.13), mpx(zr, 0.05), Color(0xFF4B5563),
            )
            faceRect(
                px(ex - 0.05, zr), px(ex + 0.05, zr),
                py(zr, 0.27), py(zr, 0.17), mpx(zr, 0.04), Color(0xFF0B0F14),
            )
        }
    }
    if (detail) {
        for (side in intArrayOf(-1, 1)) {
            val rx = lat + side * (width / 2.0 - 0.30)
            faceRect(
                px(rx - 0.10, zr), px(rx + 0.10, zr),
                py(zr, 0.32), py(zr, 0.22), mpx(zr, 0.03), Color(0xFFFF6B6B).copy(alpha = 0.55f),
            )
        }
    }

    drawBlinker(cam, lat, width, zr, deck * 0.50, blinker)
    if (isPlayer && invuln > 0.0 && (System.nanoTime() / 90_000_000L) % 2L == 0L) {
        drawPath(rear, Color.White.copy(alpha = 0.28f))
    }
}

/** 화물차: 캡 + 루프 페어링 + 골조가 있는 컨테이너 적재함. */
private fun DrawScope.drawTruck(
    cam: RaceCamera,
    lat: Double,
    zr: Double,
    zf: Double,
    length: Double,
    width: Double,
    body: Color,
    accent: Color,
    blinker: Boolean,
    isPlayer: Boolean,
    invuln: Double,
) {
    val l = lat - width / 2.0
    val r = lat + width / 2.0

    fun px(v: Double, zz: Double): Float = cam.sx(v, zz)
    fun py(zz: Double, h: Double): Float = cam.gy(zz) - (h * cam.focal / zz).toFloat()
    fun mpx(zz: Double, m: Double): Float = (m * cam.focal / zz).toFloat()

    val yBot = cam.gy(zr)
    val boxTop = 3.12
    val boxBottom = 1.06
    val boxZf = zr + length * 0.70
    val detail = px(r, zr) - px(l, zr) > 22f

    // 그림자
    val shNear = max(zr - 0.8, 1.2)
    val shadow = Path()
    shadow.roundedPolygon(
        listOf(
            Offset(px(l - 0.35, shNear), cam.gy(shNear)),
            Offset(px(r + 0.35, shNear), cam.gy(shNear)),
            Offset(px(r + 0.35, zf + 0.25), cam.gy(zf + 0.25)),
            Offset(px(l - 0.35, zf + 0.25), cam.gy(zf + 0.25)),
        ),
        mpx(zr, 0.30),
    )
    drawPath(shadow, Color.Black.copy(alpha = 0.28f))

    // 앞쪽 캡(적재함에 가려지고 상단만 보인다) + 루프 페어링
    faceRect(
        px(l + 0.05, boxZf), px(r - 0.05, boxZf),
        py(boxZf, 3.00), py(boxZf, 1.10), mpx(boxZf, 0.16),
        body.darken(0.12f),
    )
    val fair = Path()
    fair.roundedPolygon(
        listOf(
            Offset(px(l + 0.16, boxZf), py(boxZf, 3.44)),
            Offset(px(r - 0.16, boxZf), py(boxZf, 3.44)),
            Offset(px(r - 0.16, zf), py(zf, 3.18)),
            Offset(px(l + 0.16, zf), py(zf, 3.18)),
        ),
        mpx(boxZf, 0.16),
    )
    drawPath(fair, body.lighten(0.10f))

    // 컨테이너 상면
    val boxDeck = Path()
    boxDeck.roundedPolygon(
        listOf(
            Offset(px(l, zr), py(zr, boxTop)),
            Offset(px(r, zr), py(zr, boxTop)),
            Offset(px(r, boxZf), py(boxZf, boxTop)),
            Offset(px(l, boxZf), py(boxZf, boxTop)),
        ),
        mpx(zr, 0.10),
    )
    drawPath(
        boxDeck,
        Brush.linearGradient(
            colors = listOf(body.lighten(0.36f), body.lighten(0.12f)),
            start = Offset(px(lat, zr), py(zr, boxTop)),
            end = Offset(px(lat, boxZf), py(boxZf, boxTop)),
        ),
    )

    // 컨테이너 후면
    val boxRear = Path()
    boxRear.roundedPolygon(
        listOf(
            Offset(px(l, zr), py(zr, boxTop)),
            Offset(px(r, zr), py(zr, boxTop)),
            Offset(px(r, zr), py(zr, boxBottom)),
            Offset(px(l, zr), py(zr, boxBottom)),
        ),
        mpx(zr, 0.09),
    )
    drawPath(
        boxRear,
        Brush.verticalGradient(
            colors = listOf(body.lighten(0.18f), body, body.darken(0.32f)),
            startY = py(zr, boxTop),
            endY = py(zr, boxBottom),
        ),
    )

    // 수직 골조 라인 + 도어 이음선 + 잠금봉
    if (detail) {
        val ribs = 7
        for (k in 1 until ribs) {
            val xx = px(l + width * k / ribs, zr)
            drawLine(
                body.darken(0.36f).copy(alpha = 0.55f),
                Offset(xx, py(zr, boxTop - 0.12)),
                Offset(xx, py(zr, boxBottom + 0.08)),
                max(1f, mpx(zr, 0.045)),
            )
        }
        drawLine(
            Color.Black.copy(alpha = 0.32f),
            Offset(px(lat, zr), py(zr, boxTop - 0.08)),
            Offset(px(lat, zr), py(zr, boxBottom + 0.06)),
            max(1f, mpx(zr, 0.05)),
        )
        for (side in intArrayOf(-1, 1)) {
            val bx = lat + side * 0.62
            drawLine(
                Color(0xFFB8C0CC).copy(alpha = 0.75f),
                Offset(px(bx, zr), py(zr, boxTop - 0.16)),
                Offset(px(bx, zr), py(zr, boxBottom + 0.10)),
                max(1.2f, mpx(zr, 0.055)),
            )
            faceRect(
                px(bx - 0.05, zr), px(bx + 0.05, zr),
                py(zr, 1.66), py(zr, 1.54), mpx(zr, 0.03), Color(0xFFE2E8F0).copy(alpha = 0.85f),
            )
        }
    }

    // 후면 반사 안전띠(적·백 교차)
    val bands = listOf(1.32 to 1.44, 1.48 to 1.60)
    for ((h0, h1) in bands) {
        if (detail) {
            val segs = 13
            for (k in 0 until segs) {
                val f0 = k.toDouble() / segs
                val f1 = (k + 1).toDouble() / segs
                val col = if (k % 2 == 0) Color(0xFFE11D48) else Color(0xFFF1F5F9)
                faceRect(
                    px(l + 0.10 + (width - 0.20) * f0, zr), px(l + 0.10 + (width - 0.20) * f1, zr),
                    py(zr, h1), py(zr, h0), 0f, col.copy(alpha = 0.88f),
                )
            }
        } else {
            faceRect(
                px(l + 0.10, zr), px(r - 0.10, zr),
                py(zr, h1), py(zr, h0), 0f, Color(0xFFF1F5F9).copy(alpha = 0.75f),
            )
        }
    }

    // 섀시 · 하부
    faceRect(px(l, zr), px(r, zr), py(zr, boxBottom), yBot, mpx(zr, 0.10), Color(0xFF161B24))
    if (detail) {
        for (side in intArrayOf(-1, 1)) {
            for (zz in listOf(zr + 0.06, zr + 1.25)) {
                if (zz >= boxZf) continue
                val cx = lat + side * (width / 2.0 - 0.20)
                faceRect(
                    px(cx - 0.24, zz), px(cx + 0.24, zz),
                    py(zz, 0.96), cam.gy(zz), mpx(zz, 0.14), Color(0xFF0B0E13),
                )
                faceRect(
                    px(cx - 0.13, zz), px(cx + 0.13, zz),
                    py(zz, 0.62), py(zz, 0.30), mpx(zz, 0.08), Color(0xFF77818F).copy(alpha = 0.45f),
                )
            }
        }
        // 흙받이
        for (side in intArrayOf(-1, 1)) {
            val mx = lat + side * (width / 2.0 - 0.02)
            faceRect(
                px(mx - 0.06, zr), px(mx + 0.06, zr),
                py(zr, 0.62), yBot, 0f, Color(0xFF10141A),
            )
        }
    }

    // 후미등 · 번호판 · 리플렉터
    for (side in intArrayOf(-1, 1)) {
        val cx = lat + side * (width / 2.0 - 0.30)
        faceRect(
            px(cx - 0.16, zr), px(cx + 0.16, zr),
            py(zr, 1.02), py(zr, 0.78), mpx(zr, 0.05), Color(0xFFD91E3F),
        )
        faceRect(
            px(cx - 0.16, zr), px(cx + 0.16, zr),
            py(zr, 1.02), py(zr, 0.94), mpx(zr, 0.03), Color(0xFFFF8A9A).copy(alpha = 0.7f),
        )
        if (detail) {
            faceRect(
                px(lat + side * (width / 2.0 - 0.30) - 0.10, zr), px(lat + side * (width / 2.0 - 0.30) + 0.10, zr),
                py(zr, 0.70), py(zr, 0.58), mpx(zr, 0.03), Color(0xFFFFB020).copy(alpha = 0.5f),
            )
        }
    }
    faceRect(
        px(lat - 0.24, zr), px(lat + 0.24, zr),
        py(zr, 0.96), py(zr, 0.80), mpx(zr, 0.02), Color(0xFFE7ECF3).copy(alpha = 0.9f),
    )

    // 캡 사이드 미러(적재함 폭 밖으로 살짝)
    if (detail) {
        for (side in intArrayOf(-1, 1)) {
            val mx = lat + side * (width / 2.0 + 0.10)
            val mz = zf - 0.30
            faceRect(
                px(mx - 0.05, mz), px(mx + 0.05, mz),
                py(mz, 2.46), py(mz, 2.06), 0f, Color(0xFF2A3038),
            )
        }
    }

    drawBlinker(cam, lat, width, zr, 0.88, blinker)
    if (isPlayer && invuln > 0.0 && (System.nanoTime() / 90_000_000L) % 2L == 0L) {
        drawPath(boxRear, Color.White.copy(alpha = 0.26f))
    }
}

/** 버스: 높은 차체 · 대형 후면 창 · 지붕 에어컨 유닛. */
private fun DrawScope.drawBus(
    cam: RaceCamera,
    lat: Double,
    zr: Double,
    zf: Double,
    length: Double,
    width: Double,
    body: Color,
    accent: Color,
    blinker: Boolean,
    isPlayer: Boolean,
    invuln: Double,
) {
    val l = lat - width / 2.0
    val r = lat + width / 2.0

    fun px(v: Double, zz: Double): Float = cam.sx(v, zz)
    fun py(zz: Double, h: Double): Float = cam.gy(zz) - (h * cam.focal / zz).toFloat()
    fun mpx(zz: Double, m: Double): Float = (m * cam.focal / zz).toFloat()

    val yBot = cam.gy(zr)
    val bodyTop = 3.08
    val detail = px(r, zr) - px(l, zr) > 22f

    // 그림자
    val shNear = max(zr - 0.9, 1.2)
    val shadow = Path()
    shadow.roundedPolygon(
        listOf(
            Offset(px(l - 0.32, shNear), cam.gy(shNear)),
            Offset(px(r + 0.32, shNear), cam.gy(shNear)),
            Offset(px(r + 0.32, zf + 0.25), cam.gy(zf + 0.25)),
            Offset(px(l - 0.32, zf + 0.25), cam.gy(zf + 0.25)),
        ),
        mpx(zr, 0.32),
    )
    drawPath(shadow, Color.Black.copy(alpha = 0.28f))

    // 지붕 에어컨 유닛(먼저 그려 차체 뒤로 일부 가린다)
    val acZ0 = zr + length * 0.22
    val acZ1 = zr + length * 0.62
    if (detail) {
        faceRect(
            px(lat - width * 0.26, acZ0), px(lat + width * 0.26, acZ0),
            py(acZ0, bodyTop + 0.30), py(acZ0, bodyTop - 0.02),
            mpx(acZ0, 0.10), Color(0xFF9AA3AE),
        )
        for (k in 1..3) {
            val yy = py(acZ0, bodyTop + 0.30 - 0.07 * k)
            drawLine(
                Color(0xFF5B6470).copy(alpha = 0.7f),
                Offset(px(lat - width * 0.22, acZ0), yy),
                Offset(px(lat + width * 0.22, acZ0), yy),
                max(1f, mpx(acZ0, 0.02)),
            )
        }
    }

    // 상면 + 후면
    val deckPath = Path()
    deckPath.roundedPolygon(
        listOf(
            Offset(px(l, zr), py(zr, bodyTop)),
            Offset(px(r, zr), py(zr, bodyTop)),
            Offset(px(r, zf), py(zf, bodyTop)),
            Offset(px(l, zf), py(zf, bodyTop)),
        ),
        mpx(zr, 0.14),
    )
    drawPath(
        deckPath,
        Brush.linearGradient(
            colors = listOf(body.lighten(0.30f), body.lighten(0.06f)),
            start = Offset(px(lat, zr), py(zr, bodyTop)),
            end = Offset(px(lat, zf), py(zf, bodyTop)),
        ),
    )

    val rear = Path()
    rear.roundedPolygon(
        listOf(
            Offset(px(l, zr), py(zr, bodyTop)),
            Offset(px(r, zr), py(zr, bodyTop)),
            Offset(px(r, zr), yBot),
            Offset(px(l, zr), yBot),
        ),
        mpx(zr, 0.20),
    )
    drawPath(
        rear,
        Brush.verticalGradient(
            colors = listOf(body.lighten(0.14f), body, body.darken(0.34f)),
            startY = py(zr, bodyTop),
            endY = yBot,
        ),
    )

    // 하부 스커트
    faceRect(
        px(l + 0.03, zr), px(r - 0.03, zr),
        py(zr, 0.52), yBot, mpx(zr, 0.12), body.darken(0.52f).copy(alpha = 0.7f),
    )

    // 대형 후면 창
    val glassTop = py(zr, 2.76)
    val glassBot = py(zr, 1.80)
    drawPath(
        Path().apply {
            roundedPolygon(
                listOf(
                    Offset(px(l + 0.18, zr), glassTop),
                    Offset(px(r - 0.18, zr), glassTop),
                    Offset(px(r - 0.18, zr), glassBot),
                    Offset(px(l + 0.18, zr), glassBot),
                ),
                mpx(zr, 0.12),
            )
        },
        Brush.verticalGradient(
            colors = listOf(Color(0xFF2C4763), Color(0xFF0A1220)),
            startY = glassTop,
            endY = glassBot,
        ),
    )
    if (detail) {
        faceRect(
            px(l + 0.40, zr), px(r - 0.95, zr),
            glassTop + (glassBot - glassTop) * 0.18f, glassTop + (glassBot - glassTop) * 0.30f,
            0f, Color.White.copy(alpha = 0.12f),
        )
    }

    // 하부 리버리 라인
    faceRect(
        px(l + 0.10, zr), px(r - 0.10, zr),
        py(zr, 1.36), py(zr, 1.16), mpx(zr, 0.03), accent.copy(alpha = 0.8f),
    )

    // 엔진 그릴(가로 슬랫)
    for (k in 0 until 4) {
        val y0 = py(zr, 1.02 - 0.09 * k)
        val y1 = py(zr, 0.96 - 0.09 * k)
        faceRect(
            px(l + 0.55, zr), px(r - 0.55, zr),
            y0, y1, mpx(zr, 0.02), Color(0xFF161C25).copy(alpha = 0.85f),
        )
    }

    // 후미등(세로형) · 번호판
    for (side in intArrayOf(-1, 1)) {
        val cx = lat + side * (width / 2.0 - 0.34)
        faceRect(
            px(cx - 0.13, zr), px(cx + 0.13, zr),
            py(zr, 1.10), py(zr, 0.58), mpx(zr, 0.05), Color(0xFFD91E3F),
        )
        faceRect(
            px(cx - 0.13, zr), px(cx + 0.13, zr),
            py(zr, 1.10), py(zr, 0.98), mpx(zr, 0.03), Color(0xFFFF8A9A).copy(alpha = 0.7f),
        )
        if (detail) {
            faceRect(
                px(cx - 0.10, zr), px(cx + 0.10, zr),
                py(zr, 0.94), py(zr, 0.80), mpx(zr, 0.03), Color(0xFFFFB020).copy(alpha = 0.55f),
            )
        }
    }
    faceRect(
        px(lat - 0.26, zr), px(lat + 0.26, zr),
        py(zr, 1.30), py(zr, 1.14), mpx(zr, 0.02), Color(0xFFE7ECF3).copy(alpha = 0.9f),
    )

    // 바퀴
    if (detail) {
        for (side in intArrayOf(-1, 1)) {
            val cx = lat + side * (width / 2.0 - 0.02)
            faceRect(
                px(cx - 0.16, zr), px(cx + 0.16, zr),
                py(zr, 1.02), yBot, mpx(zr, 0.12), Color(0xFF0B0E13),
            )
            faceRect(
                px(cx - 0.09, zr), px(cx + 0.09, zr),
                py(zr, 0.72), py(zr, 0.42), mpx(zr, 0.06), Color(0xFF8A94A3).copy(alpha = 0.45f),
            )
        }
    }

    drawBlinker(cam, lat, width, zr, 1.40, blinker)
    if (isPlayer && invuln > 0.0 && (System.nanoTime() / 90_000_000L) % 2L == 0L) {
        drawPath(rear, Color.White.copy(alpha = 0.26f))
    }
}

/** 깜빡이(후미 양 끝, 주황 점멸). */
private fun DrawScope.drawBlinker(
    cam: RaceCamera,
    lat: Double,
    width: Double,
    zr: Double,
    heightM: Double,
    blinker: Boolean,
) {
    if (!blinker) return
    if ((System.nanoTime() / 200_000_000L) % 2L != 0L) return
    val col = Color(0xFFFFB020)
    val rad = max(1.4f, (0.15 * cam.focal / zr).toFloat())
    for (side in intArrayOf(-1, 1)) {
        val x = cam.sx(lat + side * (width / 2.0 - 0.22), zr)
        val y = cam.gy(zr) - (heightM * cam.focal / zr).toFloat()
        drawCircle(col, rad, Offset(x, y))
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
