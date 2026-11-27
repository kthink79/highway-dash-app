package com.highwaydash.app.ui.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.SceneryHash
import com.highwaydash.app.route.SceneryKind
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * 카메라 기준 상대 좌표 계산기. 화면 밖 풍경(지형·가로수·교량)을 주행 위치에 맞춰
 * 놓기 위해 모든 렌더러가 같은 식을 쓴다.
 */
internal class RoadView(val sim: RaceSim, val cam: RaceCamera) {
    val pose = sim.track.poseAt(sim.s)
    val heading = pose.heading
    private val fx = sin(pose.heading)
    private val fy = cos(pose.heading)
    private val rx = cos(pose.heading)
    private val ry = -sin(pose.heading)

    /** (플레이어 기준 횡오프셋, 카메라 앞 거리 z). */
    fun rel(ss: Double): Pair<Double, Double> {
        val p = sim.track.poseAt(ss)
        val dx = p.x - pose.x
        val dy = p.y - pose.y
        val ahead = dx * fx + dy * fy
        val lat = dx * rx + dy * ry
        return (lat - sim.lateral) to (ahead + cam.back)
    }

    fun lat(ss: Double): Double = rel(ss).first
    fun z(ss: Double): Double = rel(ss).second

    /** 먼 배경(무한원) 방위각 -> 화면 x. 원경 스카이라인·능선이 회전에 맞춰 흐르게 한다. */
    fun backdropX(bearingRel: Double): Float =
        (cam.w / 2f + tan(bearingRel.coerceIn(-1.2, 1.2)) * cam.focal).toFloat()
}

// ======================================================================
//  하늘 · 원경(산악 능선 · 도심 스카이라인) · 수면
// ======================================================================

internal fun DrawScope.drawSkyBackdrop(cam: RaceCamera, pal: Palette, t: Double) {
    drawRect(
        brush = Brush.verticalGradient(
            listOf(pal.skyTop, pal.skyBottom),
            startY = 0f,
            endY = cam.horizon + 40f,
        ),
        topLeft = Offset(0f, 0f),
        size = Size(size.width, cam.horizon + 40f),
    )
    // 옅은 구름 띠(멀리 흐르는 층)
    if (pal.night) {
        for (i in 0 until 7) {
            val u = SceneryHash.unit(i, 71)
            val y = cam.horizon * (0.16f + 0.72f * SceneryHash.unit(i, 72).toFloat())
            val wd = size.width * (0.16f + 0.26f * u.toFloat())
            var x = ((u * size.width + t * (2.4 + i * 0.35)) % (size.width + wd)).toFloat() - wd
            if (x < -wd) x += size.width + wd
            drawOval(
                pal.haze.copy(alpha = 0.05f + 0.04f * (1f - y / cam.horizon)),
                Offset(x, y),
                Size(wd, size.width * 0.016f),
            )
        }
    } else {
        // 눈/흐림: 낮은 구름 덩어리
        for (i in 0 until 6) {
            val u = SceneryHash.unit(i, 73)
            val y = cam.horizon * (0.1f + 0.6f * SceneryHash.unit(i, 74).toFloat())
            val wd = size.width * (0.3f + 0.3f * u.toFloat())
            var x = ((u * size.width + t * 3.0) % (size.width + wd)).toFloat() - wd
            if (x < -wd) x += size.width + wd
            drawOval(pal.haze.copy(alpha = 0.10f), Offset(x, y), Size(wd, size.width * 0.05f))
        }
    }
}

/** 원경: 산악 능선 3겹 + 도심 스카이라인 2겹. 현재 구간 지형에 따라 강도가 바뀐다. */
internal fun DrawScope.drawFarTerrain(sim: RaceSim, cam: RaceCamera, view: RoadView, pal: Palette, t: Double) {
    val sc = sim.track.scenery
    val lookS = sim.s + 520.0
    val mountainW = max(
        sc.weightAt(lookS, SceneryKind.MOUNTAIN),
        sc.weightAt(lookS, SceneryKind.FOREST) * 0.55,
    )
    val cityW = max(
        sc.weightAt(lookS, SceneryKind.CITY_CORE),
        max(sc.weightAt(lookS, SceneryKind.CITY_EDGE) * 0.75, sc.weightAt(lookS, SceneryKind.INDUSTRIAL) * 0.6),
    )
    val coastW = max(
        sc.weightAt(lookS, SceneryKind.COAST),
        max(sc.weightAt(lookS, SceneryKind.RIVER) * 0.7, sc.weightAt(lookS, SceneryKind.BRIDGE) * 0.5),
    )
    val horizon = cam.horizon

    // ---- 산악 능선(뒤에서 앞으로)
    if (mountainW > 0.02) {
        for (layer in 0 until 3) {
            val seed = 1.7 + layer * 3.9 + sim.track.id.hashCode().and(15) * 0.13
            val col = when (layer) {
                0 -> pal.ridgeFar
                1 -> pal.ridgeMid
                else -> pal.ridgeNear
            }
            val alpha = (mountainW * (0.75f + 0.1f * layer)).toFloat().coerceIn(0f, 1f)
            val amp = size.height * (0.115f + 0.035f * layer) * (0.55f + 0.45f * mountainW.toFloat())
            val baseY = horizon + 8f + layer * 4f
            val path = Path()
            path.moveTo(-8f, baseY + amp * 1.6f)
            var x = -8f
            val stepPx = max(5f, size.width / 190f)
            while (x <= size.width + 8f) {
                val rel = atan(((x - size.width / 2f) / cam.focal).toDouble())
                val ang = view.heading + rel
                // 눈이면 능선 위쪽에 설백을 얹는다
                val hn = SceneryHash.ridge(ang * (1.0 + layer * 0.35), seed + t * 0.0)
                val y = baseY - (amp * (0.35 + 0.65 * hn)).toFloat()
                path.lineTo(x, y)
                x += stepPx
            }
            path.lineTo(size.width + 8f, baseY + amp * 1.6f)
            path.close()
            drawPath(path, col.copy(alpha = alpha))
            if (sim.weather == WeatherType.SNOW) {
                // 설선: 능선 상단을 조금 밝게 덧칠
                val capPath = Path()
                capPath.moveTo(-8f, baseY)
                var xx = -8f
                while (xx <= size.width + 8f) {
                    val rel = atan(((xx - size.width / 2f) / cam.focal).toDouble())
                    val ang = view.heading + rel
                    val hn = SceneryHash.ridge(ang * (1.0 + layer * 0.35), seed)
                    val y = baseY - (amp * (0.35 + 0.65 * hn)).toFloat()
                    capPath.lineTo(xx, y + amp * 0.10f)
                    xx += stepPx
                }
                capPath.lineTo(size.width + 8f, baseY)
                capPath.close()
                drawPath(capPath, pal.snowCap.copy(alpha = 0.30f * alpha))
            }
        }
    }

    // ---- 도심 스카이라인
    if (cityW > 0.02) {
        val coreW = sc.weightAt(lookS, SceneryKind.CITY_CORE)
        for (layer in 0 until 2) {
            val dTheta = 0.052 - layer * 0.014
            val seedBase = 300 + layer * 811
            val col = if (layer == 0) pal.cityFar else pal.cityNear
            val alpha = (cityW * (if (layer == 0) 0.85 else 1.0)).toFloat().coerceIn(0f, 1f)
            val i0 = floor((view.heading - 0.95) / dTheta).toInt()
            val i1 = (i0 + (1.9 / dTheta).toInt() + 2)
            for (i in i0..i1) {
                val th = i * dTheta
                val rel = shortAngle(th - view.heading)
                if (abs(rel) > 0.95) continue
                val xc = view.backdropX(rel)
                val bw = (dTheta * cam.focal * (0.62f + 0.3f * SceneryHash.unit(i, seedBase + 1).toFloat())).toFloat()
                val u = SceneryHash.unit(i, seedBase)
                val heightM = (16.0 + 96.0 * u * u) * (0.45 + 0.75 * coreW) *
                    (0.35 + 0.65 * (if (layer == 0) 0.7 else 1.0))
                val hp = (heightM * cam.focal / 820.0).toFloat()
                val top = horizon - hp
                if (bw < 1.2f) continue
                drawRect(col.copy(alpha = alpha), Offset(xc - bw / 2f, top), Size(bw, hp + 4f))
                // 옥상 구조물 · 창문 불빛
                if (bw > 8f) {
                    val roofW = bw * (0.18f + 0.22f * SceneryHash.unit(i, seedBase + 2).toFloat())
                    drawRect(
                        col.darken(0.18f).copy(alpha = alpha),
                        Offset(xc - roofW / 2f, top - hp * 0.06f),
                        Size(roofW, hp * 0.07f),
                    )
                    if (layer == 1 && u > 0.2) {
                        val cols = 3
                        val rows = 5
                        for (r in 0 until rows) {
                            for (c in 0 until cols) {
                                if (SceneryHash.unit(i * 29 + r, c + 7) < 0.52) continue
                                val wx = xc - bw / 2f + bw * (0.16f + 0.68f * c / (cols - 1).toFloat())
                                val wy = top + hp * (0.16f + 0.72f * r / (rows - 1).toFloat())
                                drawRect(
                                    pal.window.copy(alpha = 0.45f * alpha),
                                    Offset(wx - bw * 0.055f, wy),
                                    Size(bw * 0.11f, hp * 0.035f),
                                )
                            }
                        }
                    }
                }
            }
        }
        // 산업단지: 낮은 창고 지붕과 저장 탱크
        val indW = sc.weightAt(lookS, SceneryKind.INDUSTRIAL)
        if (indW > 0.15) {
            val dTheta = 0.09
            val i0 = floor((view.heading - 0.8) / dTheta).toInt()
            for (i in i0..(i0 + 18)) {
                val rel = shortAngle(i * dTheta - view.heading)
                if (abs(rel) > 0.85) continue
                val xc = view.backdropX(rel)
                val u = SceneryHash.unit(i, 913)
                val hp = ((10 + 18 * u) * cam.focal / 820f).toFloat()
                val bw = (dTheta * cam.focal * 0.8f).toFloat()
                drawRect(pal.cityNear.copy(alpha = indW.toFloat() * 0.9f), Offset(xc - bw / 2f, horizon - hp), Size(bw, hp + 4f))
                if (u > 0.6) {
                    drawOval(
                        pal.cityNear.lighten(0.10f).copy(alpha = indW.toFloat() * 0.85f),
                        Offset(xc - bw * 0.22f, horizon - hp * 1.5f),
                        Size(bw * 0.44f, hp * 0.75f),
                    )
                }
            }
        }
    }

    // 원경 수면(바다·강어귀): 지평선 아래 얇은 물빛 띠
    if (coastW > 0.05) {
        drawRect(
            brush = Brush.verticalGradient(
                listOf(pal.water.lighten(0.22f).copy(alpha = coastW.toFloat() * 0.85f), pal.water.copy(alpha = 0f)),
                startY = horizon,
                endY = horizon + size.height * 0.06f,
            ),
            topLeft = Offset(0f, horizon),
            size = Size(size.width, size.height * 0.06f),
        )
    }
}

/** 가까운 수면(강·해안·교량): 도로 옆으로 넓게 펼쳐지고 잔물결이 흐른다. */
internal fun DrawScope.drawWaterBody(sim: RaceSim, cam: RaceCamera, pal: Palette, t: Double) {
    val zone = sim.track.scenery.zoneAt(sim.s)
    val rawSide = zone.waterSide
    if (rawSide == 0) return
    val sides = if (rawSide == 2) intArrayOf(-1, 1) else intArrayOf(rawSide)
    val horizon = cam.horizon + 2f
    val bottom = size.height
    val h = bottom - horizon
    if (h <= 0f) return
    for (side in sides) {
        val left = if (side > 0) size.width * 0.5f else 0f
        val wd = size.width * 0.5f
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    pal.water.lighten(0.26f),
                    pal.water.mix(pal.ridgeFar, 0.25f),
                    pal.water.darken(0.18f),
                ),
                startY = horizon,
                endY = bottom,
            ),
            topLeft = Offset(left, horizon),
            size = Size(wd, h),
        )
        // 잔물결 · 반사광
        for (k in 0 until 30) {
            val f = (k + 1) / 30.0
            val y = horizon + h * (f * f).toFloat()
            val len = (12f + 150f * f.toFloat()) * (0.6f + 0.6f * SceneryHash.unit(k + side * 13, 41).toFloat())
            val ph = t * (0.5 + 0.9 * f) + k * 0.61 + side
            val span = wd * 0.8f
            val x = left + wd * 0.5f + (sin(ph) * span * 0.45).toFloat()
            drawLine(
                pal.waterShine.copy(alpha = (0.05f + 0.13f * f).toFloat()),
                Offset(x - len / 2f, y),
                Offset(x + len / 2f, y),
                max(1f, 1.0f + 1.6f * f.toFloat()),
            )
        }
        // 물가 둑(도로 쪽 경계) 어두운 띠
        val bankX = if (side > 0) left + 2f else left + wd - 2f
        drawLine(
            pal.grassDark.copy(alpha = 0.55f),
            Offset(bankX, horizon),
            Offset(bankX, bottom),
            max(2f, size.width * 0.004f),
        )
    }
}

// ======================================================================
//  도로변 시설물 — 방음벽 · 가로등 · 가로수 · 교량 난간 · 눈더미
// ======================================================================

internal fun DrawScope.drawRoadsideProps(
    sim: RaceSim,
    cam: RaceCamera,
    view: RoadView,
    pal: Palette,
    t: Double,
) {
    val track = sim.track
    val sc = track.scenery
    val half = track.width / 2.0
    val s = sim.s
    val zone = sc.zoneAt(s)
    val forestW = max(sc.weightAt(s, SceneryKind.FOREST), sc.weightAt(s, SceneryKind.MOUNTAIN) * 0.9)
    val cityW = max(sc.weightAt(s, SceneryKind.CITY_CORE), sc.weightAt(s, SceneryKind.CITY_EDGE))
    val bridge = sc.bridgeAt(s) != null
    val tunnel = sc.tunnelAt(s) != null
    val snow = sim.weather == WeatherType.SNOW
    val rain = sim.weather == WeatherType.RAIN
    val dark = pal.night

    // ---- 가로등 (도심·교량·고속도로)
    val lampSpacing = 46.0
    val lampStart = floor((s + 12.0) / lampSpacing).toInt()
    for (k in lampStart..(lampStart + 9)) {
        val ss = k * lampSpacing + 8.0
        if (ss < s + 12.0) continue
        val z = view.z(ss)
        if (z < 30.0 || z > 430.0) continue
        val showLamp = cityW > 0.25 || bridge || zone.kind == SceneryKind.PLAIN
        if (!showLamp) continue
        val side = if (k % 2 == 0) 1 else -1
        val lat = view.lat(ss) + side * (half + 2.4)
        val x = cam.sx(lat, z)
        if (x < -80f || x > size.width + 80f) continue
        val gy = cam.gy(z)
        val ppm = cam.scale(z)
        val postH = (9.4 * ppm).toFloat()
        val armW = (2.6 * ppm).toFloat()
        val topX = x - side * armW
        drawLine(
            pal.median.darken(0.55f).copy(alpha = 0.9f),
            Offset(x, gy),
            Offset(x, gy - postH),
            max(1f, 0.18f * ppm),
        )
        drawLine(
            pal.median.darken(0.55f).copy(alpha = 0.9f),
            Offset(x, gy - postH),
            Offset(topX, gy - postH * 0.985f),
            max(1f, 0.14f * ppm),
        )
        val lampR = max(1.6f, 0.42f * ppm)
        drawCircle(pal.lampGlow.copy(alpha = if (dark) 0.85f else 0.5f), lampR, Offset(topX, gy - postH * 0.97f))
        // 불빛 번짐(비·눈에 특히 강하다)
        if (dark || rain) {
            drawCircle(
                pal.lampGlow.copy(alpha = if (rain) 0.16f else 0.10f),
                min(lampR * (if (rain) 5.5f else 4f), size.height * 0.022f),
                Offset(topX, gy - postH * 0.97f),
            )
        }
    }

    // ---- 가로수 (산림·산악·평야)
    if (!bridge && !tunnel && forestW > 0.15) {
        val spacing = 15.0
        val first = floor((s + 6.0) / spacing).toInt() - 1
        var drawn = 0
        for (k in first..(first + 32)) {
            if (drawn >= 24) break
            val ss = k * spacing + SceneryHash.unit(k, 11) * 9.0
            if (ss < s + 5.0) continue
            val z = view.z(ss)
            if (z < 20.0 || z > 300.0) continue
            val side = if (k % 2 == 0) 1 else -1
            val off = half + 5.0 + SceneryHash.unit(k, 12) * (16.0 * (0.4 + 0.6 * forestW))
            val lat = view.lat(ss) + side * off
            val x = cam.sx(lat, z)
            if (x < -120f || x > size.width + 120f) continue
            val gy = cam.gy(z)
            val ppm = cam.scale(z)
            if (ppm < 0.7f) continue
            val treeH = (7.0 + 5.0 * SceneryHash.unit(k, 13)) * (0.8 + 0.4 * forestW)
            val trunkH = treeH * 0.42
            drawLine(
                Color(0xFF3A2A1E).copy(alpha = 0.9f),
                Offset(x, gy),
                Offset(x, gy - (trunkH * ppm).toFloat()),
                max(1f, 0.22f * ppm),
            )
            val crownR = min((treeH * 0.34 * ppm).toFloat(), size.height * 0.10f)
            val cy = gy - (trunkH * ppm).toFloat()
            val green = when (zone.kind) {
                SceneryKind.MOUNTAIN -> Color(0xFF22502F)
                SceneryKind.PLAIN -> Color(0xFF2F6B36)
                else -> Color(0xFF1D4429)
            }
            drawCircle(green.copy(alpha = 0.95f), crownR, Offset(x, cy - crownR * 0.35f))
            drawCircle(green.lighten(0.12f).copy(alpha = 0.9f), crownR * 0.72f, Offset(x - crownR * 0.42f, cy - crownR * 0.15f))
            drawCircle(green.lighten(0.06f).copy(alpha = 0.9f), crownR * 0.66f, Offset(x + crownR * 0.45f, cy - crownR * 0.05f))
            if (snow) {
                drawCircle(pal.snowCap.copy(alpha = 0.55f), crownR * 0.62f, Offset(x, cy - crownR * 0.72f))
            }
            drawn++
        }
    }

    // ---- 방음벽 / 교량 난간: 도로 양옆을 따라 세운다(한 Path로 모아 그린다)
    val barrier = sc.barrierAt(s)
    if (barrier != null || bridge) {
        val stepM = 8.0
        val first = floor((s + 3.0) / stepM).toInt()
        val panels = Path()
        val posts = ArrayList<FloatArray>(40)
        var k = first
        var guard = 0
        while (guard < 46) {
            guard++
            val ss0 = k * stepM
            val ss1 = ss0 + stepM
            k++
            if (ss1 < s + 3.0) continue
            val z0 = view.z(ss0)
            val z1 = view.z(ss1)
            if (z0 < 14.0) continue
            if (z0 > 340.0) break
            for (side in intArrayOf(-1, 1)) {
                val l0 = view.lat(ss0) + side * (half + 1.1)
                val l1 = view.lat(ss1) + side * (half + 1.1)
                val x0 = cam.sx(l0, z0)
                val x1 = cam.sx(l1, z1)
                val y0 = cam.gy(z0)
                val y1 = cam.gy(z1)
                val wallH = if (bridge) 1.15 else 3.3
                val top0 = y0 - (wallH * cam.scale(z0)).toFloat()
                val top1 = y1 - (wallH * cam.scale(z1)).toFloat()
                panels.moveTo(x0, top0)
                panels.lineTo(x1, top1)
                panels.lineTo(x1, y1)
                panels.lineTo(x0, y0)
                panels.close()
                if (posts.size < 26) posts.add(floatArrayOf(x0, y0, top0, cam.scale(z0)))
            }
        }
        drawPath(
            panels,
            if (bridge) Color(0xFF9AA6B4).copy(alpha = 0.55f)
            else pal.median.darken(0.42f).copy(alpha = 0.55f),
        )
        // 기둥(전부 그리면 무거우므로 4칸마다)
        var pi = 0
        while (pi < posts.size) {
            val q = posts[pi]
            drawLine(
                if (bridge) Color(0xFFCBD5E1).copy(alpha = 0.8f) else Color(0xFF39434F).copy(alpha = 0.7f),
                Offset(q[0], q[1]),
                Offset(q[0], q[2]),
                max(1f, (if (bridge) 0.30f else 0.20f) * q[3]),
            )
            pi += 2
        }
    }

    // ---- 눈 쌓인 갓길(도로 가장자리 눈더미)
    if (snow) {
        val stepM = 6.0
        val first = floor((s + 2.0) / stepM).toInt()
        for (k in first..(first + 40)) {
            val ss = k * stepM
            if (ss < s + 2.0) continue
            val z = view.z(ss)
            if (z < 10.0 || z > 260.0) break
            for (side in intArrayOf(-1, 1)) {
                val lat = view.lat(ss) + side * (half + 0.9)
                val x = cam.sx(lat, z)
                if (x < -100f || x > size.width + 100f) continue
                val gy = cam.gy(z)
                val ppm = cam.scale(z)
                val wd = (1.5 * ppm).toFloat() * (0.7f + 0.5f * SceneryHash.unit(k, side + 3).toFloat())
                val ht = (0.55 * ppm).toFloat()
                if (wd < 1f) continue
                drawOval(
                    pal.snowCap.copy(alpha = 0.92f),
                    Offset(x - wd / 2f, gy - ht),
                    Size(wd, ht * 1.8f),
                )
                drawOval(
                    Color(0xFFC8D6E4).copy(alpha = 0.5f),
                    Offset(x - wd / 2f, gy - ht * 0.3f),
                    Size(wd, ht * 0.9f),
                )
            }
        }
    }

    // ---- 터널 내부의 벽 기저부(벽 하단 콘크리트 띠)
    if (tunnel) {
        val stepM = 8.0
        val first = floor((s + 2.0) / stepM).toInt()
        for (k in first..(first + 40)) {
            val ss0 = k * stepM
            val ss1 = ss0 + stepM
            val z0 = view.z(ss0)
            val z1 = view.z(ss1)
            if (z0 < 14.0) continue
            if (z0 > 320.0) break
            for (side in intArrayOf(-1, 1)) {
                val l0 = view.lat(ss0) + side * (half + 0.35)
                val l1 = view.lat(ss1) + side * (half + 0.35)
                val x0 = cam.sx(l0, z0)
                val x1 = cam.sx(l1, z1)
                val y0 = cam.gy(z0)
                val y1 = cam.gy(z1)
                val h0 = 2.2
                val p = Path()
                p.moveTo(x0, y0 - (h0 * cam.scale(z0)).toFloat())
                p.lineTo(x1, y1 - (h0 * cam.scale(z1)).toFloat())
                p.lineTo(x1, y1)
                p.lineTo(x0, y0)
                p.close()
                drawPath(p, Color(0xFF4A5158).copy(alpha = if (side == -1) 0.85f else 0.75f))
            }
        }
    }
}

// ======================================================================
//  터널 — 다가오는 입구와 내부
// ======================================================================

internal fun DrawScope.drawTunnelScene(sim: RaceSim, cam: RaceCamera, view: RoadView, pal: Palette, t: Double) {
    val sc = sim.track.scenery
    val half = sim.track.width / 2.0
    val inside = sc.tunnelAt(sim.s)
    val ahead = sc.tunnels.firstOrNull { it.fromS > sim.s && it.fromS - sim.s < 260.0 }

    // 다가오는 터널 입구
    if (ahead != null && inside == null) {
        val z = view.z(ahead.fromS + 2.0)
        if (z in 20.0..280.0) {
            val l = view.lat(ahead.fromS + 2.0)
            val xL = cam.sx(l - half - 1.5, z)
            val xR = cam.sx(l + half + 1.5, z)
            val gy = cam.gy(z)
            val ppm = cam.scale(z)
            val hgt = (7.4 * ppm).toFloat()
            // 콘크리트 포털
            drawRect(
                Color(0xFF6B7480),
                Offset(xL, gy - hgt),
                Size((xR - xL), hgt),
            )
            // 어두운 입구
            drawRect(
                Color(0xFF090C11),
                Offset(xL + 0.55f * ppm, gy - hgt * 0.90f),
                Size((xR - xL) - 1.1f * ppm, hgt * 0.90f),
            )
            // 상단 안전표지(주황 띠)
            drawRect(
                Color(0xFFE0803A).copy(alpha = 0.9f),
                Offset(xL + 0.3f * ppm, gy - hgt * 0.99f),
                Size((xR - xL) - 0.6f * ppm, hgt * 0.05f + 1f),
            )
        }
    }

    if (inside == null) return

    // ---- 터널 내부: 하늘을 가리고 아치 리브·조명을 그린다
    val exitZ = view.z(inside.toS)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF06080C), Color(0xFF0D1015), Color(0xFF0D1015),
                Color(0x000D1015),
            ),
            startY = 0f,
            endY = cam.horizon + size.height * 0.17f,
        ),
        topLeft = Offset(0f, 0f),
        size = Size(size.width, cam.horizon + size.height * 0.17f),
    )
    // 아치 리브
    val stepM = 11.0
    val first = floor((sim.s + 4.0) / stepM).toInt()
    for (k in first..(first + 22)) {
        val ss = k * stepM
        val z = view.z(ss)
        if (z < 14.0) continue
        if (z > 260.0) break
        val l = view.lat(ss)
        val xL = cam.sx(l - half - 0.6, z)
        val xR = cam.sx(l + half + 0.6, z)
        val gy = cam.gy(z)
        val ppm = cam.scale(z)
        val hgt = (7.2 * ppm).toFloat()
        val p = Path()
        p.moveTo(xL, gy - hgt * 0.02f)
        p.quadraticBezierTo((xL + xR) / 2f, gy - hgt * 1.12f, xR, gy - hgt * 0.02f)
        drawPath(
            p,
            Color(0xFF8A929C).copy(alpha = 0.28f),
            style = Stroke(width = max(1f, 0.34f * ppm)),
        )
    }
    // 천장 조명
    val lampStep = 17.0
    val lampFirst = floor((sim.s + 6.0) / lampStep).toInt()
    for (k in lampFirst..(lampFirst + 14)) {
        val ss = k * lampStep
        val z = view.z(ss)
        if (z < 12.0) continue
        if (z > 240.0) break
        val l = view.lat(ss)
        val ppm = cam.scale(z)
        for (side in intArrayOf(-1, 1)) {
            val x = cam.sx(l + side * half * 0.62, z)
            val y = cam.gy(z) - (6.4 * ppm).toFloat()
            val r = max(1.6f, 0.5f * ppm)
            drawCircle(Color(0xFFFFF0C8).copy(alpha = 0.9f), r, Offset(x, y))
            drawCircle(Color(0xFFFFE6B0).copy(alpha = 0.13f), r * 5f, Offset(x, y))
        }
    }
    // 출구의 빛
    if (exitZ in 10.0..420.0) {
        val l = view.lat(inside.toS)
        val xL = cam.sx(l - half, exitZ)
        val xR = cam.sx(l + half, exitZ)
        val gy = cam.gy(exitZ)
        val ppm = cam.scale(exitZ)
        val hgt = (6.8 * ppm).toFloat()
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFFF2F7FC), Color(0xFFD7E6F2)),
                startY = gy - hgt,
                endY = gy,
            ),
            topLeft = Offset(xL, gy - hgt),
            size = Size(xR - xL, hgt),
        )
        drawCircle(
            Color.White.copy(alpha = 0.10f),
            max(40f, 6f * ppm),
            Offset((xL + xR) / 2f, gy - hgt * 0.4f),
        )
    }
    // 내부 상단을 어둡게(비네팅)
    drawRect(
        brush = Brush.verticalGradient(
            listOf(Color(0xCC04070B), Color(0x0004070B)),
            startY = 0f,
            endY = size.height * 0.30f,
        ),
        topLeft = Offset(0f, 0f),
        size = Size(size.width, size.height * 0.30f),
    )
}

// ======================================================================
//  유틸
// ======================================================================

internal fun shortAngle(a: Double): Double {
    var v = a
    while (v > Math.PI) v -= 2 * Math.PI
    while (v < -Math.PI) v += 2 * Math.PI
    return v
}

/** 차량 뒤쪽에 도로 위 반사광(비 오는 날 후미등·헤드라이트 번짐)을 깐다. */
internal fun DrawScope.drawWetReflection(
    cam: RaceCamera,
    lat: Double,
    z: Double,
    width: Double,
    color: Color,
    strength: Float,
) {
    if (strength <= 0.01f) return
    val zNear = max(z - 0.4, 3.0)
    val zFar = z - 4.2
    val x0 = cam.sx(lat - width * 0.55, zNear)
    val x1 = cam.sx(lat + width * 0.55, zNear)
    val x0f = cam.sx(lat - width * 1.1, zFar)
    val x1f = cam.sx(lat + width * 1.1, zFar)
    val y0 = cam.gy(zNear)
    val y1 = cam.gy(zFar)
    val p = Path()
    p.moveTo(x0, y0)
    p.lineTo(x1, y0)
    p.lineTo(x1f, y1)
    p.lineTo(x0f, y1)
    p.close()
    drawPath(
        p,
        Brush.verticalGradient(
            listOf(color.copy(alpha = 0.34f * strength), color.copy(alpha = 0f)),
            startY = y0,
            endY = y1,
        ),
    )
}

/** 화면 가장자리 비네팅. 비·눈에서 시야가 좁아지는 느낌을 준다. */
internal fun DrawScope.drawVignette(pal: Palette, strength: Float) {
    if (strength <= 0.01f) return
    val w = size.width
    val h = size.height
    val edge = Color.Black.copy(alpha = 0.34f * strength)
    val clear = Color.Black.copy(alpha = 0f)
    drawRect(
        brush = Brush.horizontalGradient(listOf(edge, clear, clear, edge), startX = 0f, endX = w),
        topLeft = Offset(0f, 0f),
        size = Size(w, h),
    )
    drawRect(
        brush = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.22f * strength), clear), startY = h * 0.55f, endY = h),
        topLeft = Offset(0f, h * 0.55f),
        size = Size(w, h * 0.45f),
    )
}

@Suppress("unused")
private fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)
