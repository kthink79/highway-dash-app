package com.highwaydash.app.ui.render

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import com.highwaydash.app.game.NavProjection
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.SceneryHash
import kotlin.math.max

/**
 * 후방 룸미러 창.
 *
 * 카메라를 내 차 뒤쪽(플레이어 위치)에 두고 뒤쪽 도로를 투영한다. 실제 룸미러처럼
 * 후방 차량의 차체·후미등이 보이고, 가까이 따라붙는 차가 있으면 경고등이 켜진다.
 */
internal fun DrawScope.drawRearView(sim: RaceSim, t: Double, hudTick: Int, paint: PaintSpec? = null) {
    hudTick // 매 틱 다시 그린다
    val w = size.width
    val h = size.height
    if (w < 10f || h < 10f) return
    val roadWidth = sim.track.width
    val cam = RaceCamera(w, h, roadWidth)
    val radius = CornerRadius(h * 0.22f, h * 0.22f)

    // ---- 거울 틀
    drawRoundRect(Color(0xFF0B0F16), Offset(0f, 0f), Size(w, h), radius)
    clipRect(2f, 2f, w - 2f, h - 2f) {
        // 하늘
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF7E93AB), Color(0xFFC3D2E0)),
                startY = 0f,
                endY = cam.horizon + 6f,
            ),
            topLeft = Offset(0f, 0f),
            size = Size(w, cam.horizon + 6f),
        )
        // 지평선 너머 흐림
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFFB9C6D4).copy(alpha = 0.55f), Color(0xFF97A6B6).copy(alpha = 0f)),
                startY = cam.horizon - 4f,
                endY = cam.horizon + h * 0.18f,
            ),
            topLeft = Offset(0f, cam.horizon - 4f),
            size = Size(w, h * 0.18f),
        )
        // 지면
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF3F4C3E), Color(0xFF28332A)),
                startY = cam.horizon,
                endY = h,
            ),
            topLeft = Offset(0f, cam.horizon),
            size = Size(w, h - cam.horizon),
        )

        // ---- 뒤쪽 도로 표본 (플레이어 뒤 -> 카메라 앞)
        val half = roadWidth / 2.0
        val base = sim.track.poseAt(sim.s)
        val fx = kotlin.math.sin(base.heading)
        val fy = kotlin.math.cos(base.heading)
        val rx = kotlin.math.cos(base.heading)
        val ry = -kotlin.math.sin(base.heading)
        fun backRel(ss: Double): Pair<Double, Double> {
            val p = sim.track.poseAt(ss)
            val dx = p.x - base.x
            val dy = p.y - base.y
            val behind = -(dx * fx + dy * fy)
            val lat = dx * rx + dy * ry - sim.lateral
            return lat to (behind + cam.back)
        }
        val samples = ArrayList<DoubleArray>(90)
        var ss = sim.s - 3.0
        while (ss > sim.s - 320.0 && ss > 0.0) {
            val (lat, z) = backRel(ss)
            if (z > 2.0) samples.add(doubleArrayOf(lat, z, ss))
            ss -= if (ss > sim.s - 90.0) 3.0 else 9.0
        }
        val road = Path()
        val shoulder = Path()
        for (i in 0 until samples.size - 1) {
            val a = samples[i]
            val b = samples[i + 1]
            quad(shoulder, cam, a, b, -(half + 1.1), half + 1.1)
            quad(road, cam, a, b, -half, half)
        }
        drawPath(shoulder, Color(0xFF4A5563))
        drawPath(road, Color(0xFF3B414B))
        // 차선 점선
        val lanePath = Path()
        for (lane in 1 until sim.track.lanes) {
            val off = -half + sim.track.laneWidthM * lane
            for (i in 0 until samples.size - 1) {
                val a = samples[i]
                val b = samples[i + 1]
                val sm = (a[2] + b[2]) / 2.0
                val phase = ((sm % 12.0) + 12.0) % 12.0
                if (phase > 7.0) continue
                quad(lanePath, cam, a, b, off - 0.08, off + 0.08)
            }
        }
        drawPath(lanePath, Color(0xFFDDE5EE).copy(alpha = 0.75f))

        // ---- 뒤쪽 차량(먼 것부터)
        val behind = sim.traffic.filter { it.s < sim.s - 1.0 && it.s > sim.s - 320.0 }
            .sortedByDescending { it.s }
        for (car in behind) {
            val (centerLat, z) = backRel(car.s)
            val zc = z
            if (zc < 4.0) continue
            val lat = centerLat + sim.lateralOfLane(car.laneF)
            val col = trafficColors[car.colorSeed % trafficColors.size]
            val ppm = cam.scale(zc)
            val bw = (car.kind.widthM * ppm).toFloat()
            val bh = (1.45 * ppm).toFloat()
            val cx = cam.sx(lat, zc)
            val gy = cam.gy(zc)
            // 그림자
            drawOval(
                Color.Black.copy(alpha = 0.28f),
                Offset(cx - bw * 0.6f, gy - bh * 0.12f),
                Size(bw * 1.2f, bh * 0.30f),
            )
            // 차체
            drawRoundRect(
                col.darken(0.10f),
                Offset(cx - bw / 2f, gy - bh),
                Size(bw, bh),
                CornerRadius(bw * 0.14f, bw * 0.14f),
            )
            // 지붕(창) — 승용 계열만. 화물·사다리·드럼 차량은 위가 트여 있어
            // 지붕 대신 높은 적재부/장비함을 그린다(v0.8.0 차종 확장).
            val boxyRear = car.kind == TrafficKind.TRUCK || car.kind == TrafficKind.DUMP_TRUCK ||
                car.kind == TrafficKind.MIXER || car.kind == TrafficKind.FIRE_TRUCK
            if (!boxyRear) {
                drawRoundRect(
                    Color(0xFF162230),
                    Offset(cx - bw * 0.34f, gy - bh * 1.34f),
                    Size(bw * 0.68f, bh * 0.40f),
                    CornerRadius(bw * 0.10f, bw * 0.06f),
                )
            } else {
                drawRoundRect(
                    col.lighten(0.18f),
                    Offset(cx - bw * 0.46f, gy - bh * 1.75f),
                    Size(bw * 0.92f, bh * 0.80f),
                    CornerRadius(bw * 0.08f, bw * 0.04f),
                )
            }
            // 후미등
            if (bw > 8f) {
                for (side in intArrayOf(-1, 1)) {
                    drawCircle(
                        Color(0xFFFF4D5E),
                        max(1.2f, bw * 0.09f),
                        Offset(cx + side * bw * 0.32f, gy - bh * 0.55f),
                    )
                }
            }
            // 깜빡이
            if (car.blinkerOn && (System.nanoTime() / 220_000_000L) % 2L == 0L) {
                drawCircle(
                    Color(0xFFFFB020),
                    max(1.4f, bw * 0.11f),
                    Offset(cx + (if (car.targetLane > car.laneF) 1 else -1) * bw * 0.42f, gy - bh * 0.60f),
                )
            }
        }

        // ---- 내 차 뒷부분(거울 아래쪽에 살짝 비치는 실루엣)
        val ownTop = h * 0.80f
        drawRoundRect(
            Color(0xFF0E141C),
            Offset(w * 0.16f, ownTop),
            Size(w * 0.68f, h - ownTop + 6f),
            CornerRadius(w * 0.05f, w * 0.05f),
        )
        drawRect(Color(0xFF131B24), Offset(w * 0.16f, ownTop), Size(w * 0.68f, h * 0.02f))
        // 비 오면 유리에 물기, 눈이면 서리
        when (sim.weather) {
            WeatherType.RAIN -> {
                for (i in 0 until 14) {
                    val u = SceneryHash.unit(i, 921)
                    val v = SceneryHash.unit(i, 922)
                    drawCircle(
                        Color(0xFFD6E8F6).copy(alpha = 0.16f),
                        1.5f + 3f * u.toFloat(),
                        Offset((u * w).toFloat(), (v * h * 0.9f + t * 6).toFloat() % h),
                    )
                }
            }
            WeatherType.SNOW -> {
                drawRect(Color(0xFFE9F1FA).copy(alpha = 0.10f), size = size)
                for (i in 0 until 8) {
                    val u = SceneryHash.unit(i, 931)
                    drawCircle(
                        Color.White.copy(alpha = 0.18f),
                        3f + 5f * u.toFloat(),
                        Offset((u * w).toFloat(), (SceneryHash.unit(i, 932) * h).toFloat()),
                    )
                }
            }
            else -> Unit
        }
        // 유리 반사 줄무늬
        drawRect(
            brush = Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.05f)),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
            size = size,
        )
    }

    // ---- 경고: 뒤에서 빠르게 붙는 차
    val gap = NavProjection.nearestBehindDistance(sim, 40.0, 2.8)
    val chasers = NavProjection.closingChasers(sim, 55.0)
    if (gap.isFinite() || chasers > 0) {
        val urgency = when {
            gap < 12.0 -> 1.0f
            gap < 22.0 -> 0.7f
            chasers > 0 -> 0.45f
            else -> 0f
        }
        if (urgency > 0.05f && (System.nanoTime() / 260_000_000L) % 2L == 0L) {
            drawRoundRect(
                Color(0xFFFF3B4E).copy(alpha = 0.30f * urgency),
                Offset(1f, 1f),
                Size(w - 2f, h - 2f),
                radius,
                style = Stroke(width = max(2f, h * 0.05f)),
            )
        }
    }
    // 틀 테두리
    drawRoundRect(
        Color(0xFF39434F),
        Offset(0f, 0f),
        Size(w, h),
        radius,
        style = Stroke(width = max(1f, h * 0.028f)),
    )

    // v0.3.0: 차고에서 고른 바디 컬러가 룸미러 아래 내 차 보닛으로 보인다.
    if (paint != null) {
        clipRect(2f, 2f, w - 2f, h - 2f) {
            val hoodH = h * 0.20f
            val hood = Path().apply {
                moveTo(w * 0.06f, h)
                lineTo(w * 0.20f, h - hoodH)
                lineTo(w * 0.80f, h - hoodH)
                lineTo(w * 0.94f, h)
                close()
            }
            drawPath(hood, paint.bodyColor)
            drawPath(hood, Color(0x66000000), style = Stroke(width = max(1f, h * 0.02f)))
            if (paint.hasGlow) {
                drawRect(
                    paint.glowColor.copy(alpha = 0.45f),
                    Offset(w * 0.3f, h - h * 0.035f),
                    Size(w * 0.4f, h * 0.035f),
                )
            }
        }
    }
}

private fun quad(
    path: Path,
    cam: RaceCamera,
    a: DoubleArray,
    b: DoubleArray,
    o0: Double,
    o1: Double,
) {
    path.moveTo(cam.sx(a[0] + o0, a[1]), cam.gy(a[1]))
    path.lineTo(cam.sx(a[0] + o1, a[1]), cam.gy(a[1]))
    path.lineTo(cam.sx(b[0] + o1, b[1]), cam.gy(b[1]))
    path.lineTo(cam.sx(b[0] + o0, b[1]), cam.gy(b[1]))
    path.close()
}
