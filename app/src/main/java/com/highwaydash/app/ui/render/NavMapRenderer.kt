package com.highwaydash.app.ui.render

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.highwaydash.app.game.CurveDir
import com.highwaydash.app.game.MapPoint
import com.highwaydash.app.game.NavProjection
import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.route.SceneryKind
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v0.3.5: Compose `Constraints` 는 폭·높이를 비트로 묶어 표현하므로 담을 수 있는 최대 크기가
 * 262,143 미만이다. 그 이상을 넘기면 `IllegalArgumentException: Can't represent a size of N in
 * Constraints` 로 앱이 즉시 죽는다. HUD 텍스트 측정 폭을 이 한계보다 넉넉히 아래로 클램프한다
 * (실제 HUD 폭은 수백 px 이라 잘림 없이 그대로 그려진다).
 */
internal const val TEXT_MAX_WIDTH_PX_LIMIT: Int = 65_535

/** 폭 제한 없음(무제한)을 뜻하는 값. Compose `Constraints.Infinity` 와 같은 `Int.MAX_VALUE` 다. */
internal const val TEXT_WIDTH_UNBOUNDED: Int = Int.MAX_VALUE

/**
 * 텍스트 측정 폭(px)을 Compose `Constraints` 가 예외 없이 받아들이는 정수 폭으로 변환한다.
 *
 * - 무한대·NaN: 무제한([TEXT_WIDTH_UNBOUNDED])
 * - 그 외: 1..[TEXT_MAX_WIDTH_PX_LIMIT] 로 클램프 (0·음수도 1 로 올린다)
 */
internal fun clampTextMaxWidthPx(maxWidth: Float): Int {
    if (!maxWidth.isFinite()) return TEXT_WIDTH_UNBOUNDED
    return maxWidth.toInt().coerceIn(1, TEXT_MAX_WIDTH_PX_LIMIT)
}

/** [drawSmallText] 가 쓰는 측정 제약. 폭 제한이 없으면 `Constraints()`(무제한)를 그대로 쓴다. */
internal fun textMeasureConstraints(maxWidth: Float): Constraints {
    val maxWidthPx = clampTextMaxWidthPx(maxWidth)
    return if (maxWidthPx == TEXT_WIDTH_UNBOUNDED) Constraints() else Constraints(maxWidth = maxWidthPx)
}

/**
 * 우상단 내비게이션 미니맵 (v0.2.0).
 *
 * 단순 미니레이더를 대체한다. 실제 코스 폴리라인(커브 포함)·내 차 화살표·목적지 깃발·
 * 주변 차량·다음 커브 방향/거리/권장 속도·현재 지형 이름을 한 화면에 담는다.
 * 진행 방향이 위로 오는 heading-up 지도다.
 */
internal fun DrawScope.drawNavMap(sim: RaceSim, textMeasurer: TextMeasurer, hudTick: Int) {
    hudTick
    val w = size.width
    val h = size.height
    // v0.3.4: 캔버스 크기가 아직 확정되지 않았거나 NaN·무한대가 들어오면 Path·drawRoundRect 가
    // 예외를 던져 메인 스레드가 죽을 수 있다. 그런 프레임은 그리지 않고 빠진다.
    if (!w.isFinite() || !h.isFinite() || w < 20f || h < 20f) return
    val track = sim.track
    val panelR = CornerRadius(w * 0.10f, w * 0.10f)
    val mapBottom = h * 0.76f
    val ppm = (mapBottom * 0.58f) / 380f
    val anchorX = w * 0.5f
    val anchorY = mapBottom * 0.80f

    // ---- 패널
    drawRoundRect(Color(0xF00A1018), Offset(0f, 0f), Size(w, h), panelR)
    clipRect(1.5f, 1.5f, w - 1.5f, h - 1.5f) {
        // 지도 바탕(살짝 밝은 남색)
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF101A26), Color(0xFF0A121B)),
                startY = 0f,
                endY = mapBottom,
            ),
            topLeft = Offset(0f, 0f),
            size = Size(w, mapBottom),
        )
        // 지형 힌트: 현재 구간 색조
        val zone = track.scenery.zoneAt(sim.s)
        val tone = when (zone.kind) {
            SceneryKind.CITY_CORE, SceneryKind.CITY_EDGE -> Color(0xFF3A4A60)
            SceneryKind.FOREST, SceneryKind.MOUNTAIN -> Color(0xFF2A4636)
            SceneryKind.RIVER, SceneryKind.COAST, SceneryKind.BRIDGE -> Color(0xFF1E3D57)
            SceneryKind.INDUSTRIAL -> Color(0xFF4A4030)
            SceneryKind.PLAIN -> Color(0xFF384A38)
        }
        drawRect(tone.copy(alpha = 0.13f), Offset(0f, 0f), Size(w, mapBottom))

        // ---- 코스 폴리라인
        val pts: List<MapPoint> = NavProjection.routePath(
            track = track,
            s = sim.s,
            lateral = sim.lateral,
            aheadM = 520.0,
            behindM = 90.0,
            pxPerMeter = ppm,
            anchorX = anchorX,
            anchorY = anchorY,
            stepM = 6.0,
        )
        // 투영 결과에 NaN·무한대가 섞이면 Path 가 깨진다. 유한한 점만 골라 그린다.
        val safePts = if (pts.all { it.x.isFinite() && it.y.isFinite() }) pts
        else pts.filter { it.x.isFinite() && it.y.isFinite() }
        if (safePts.size >= 2) {
            fun buildPath(): Path {
                val p = Path()
                p.moveTo(safePts[0].x, safePts[0].y)
                for (i in 1 until safePts.size) p.lineTo(safePts[i].x, safePts[i].y)
                return p
            }
            val line = buildPath()
            drawPath(line, Color(0xFF04080D).copy(alpha = 0.9f), style = Stroke(width = max(7f, w * 0.052f)))
            drawPath(line, Color(0xFF46566B), style = Stroke(width = max(5f, w * 0.036f)))
            drawPath(line, Color(0xFFD7E2EE), style = Stroke(width = max(2.4f, w * 0.018f)))
            // 중앙 점선
            drawPath(
                line,
                Color(0xFF7F93A8).copy(alpha = 0.55f),
                style = Stroke(
                    width = max(1f, w * 0.005f),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.022f, w * 0.026f)),
                ),
            )
            // 교량·터널 구간 표시
            for (span in track.scenery.bridges + track.scenery.tunnels) {
                val ss = ((span.fromS + span.toS) / 2.0).coerceIn(0.0, track.length)
                val (mx, my) = NavProjection.project(track, sim.s, sim.lateral, ss, 0.0, ppm)
                val x = anchorX + mx
                val y = anchorY - my
                if (x.isFinite() && y.isFinite() && y < mapBottom && y > 4f && x > 4f && x < w - 4f) {
                    drawCircle(
                        if (span in track.scenery.tunnels) Color(0xFFA78BFA) else Color(0xFF38BDF8),
                        max(1.6f, w * 0.014f),
                        Offset(x, y),
                    )
                }
            }
        }

        // ---- 주변 차량
        for (car in sim.traffic) {
            val d = car.s - sim.s
            if (d < -70.0 || d > 360.0) continue
            val (mx, my) = NavProjection.project(
                track, sim.s, sim.lateral, car.s, sim.lateralOfLane(car.laneF), ppm,
            )
            val x = anchorX + mx
            val y = anchorY - my
            if (!x.isFinite() || !y.isFinite()) continue
            if (y < 3f || y > mapBottom - 1f || x < 2f || x > w - 2f) continue
            val c = when (car.kind) {
                TrafficKind.TRUCK, TrafficKind.BUS, TrafficKind.DUMP_TRUCK, TrafficKind.MIXER,
                TrafficKind.FIRE_TRUCK -> Color(0xFFFFB020)
                TrafficKind.VAN, TrafficKind.AMBULANCE -> Color(0xFFC084FC)
                TrafficKind.POLICE_CAR -> Color(0xFF60A5FA)
                TrafficKind.COMPACT -> Color(0xFF34D399)
                else -> Color(0xFFE2E8F0)
            }
            val heavy = car.kind.lengthM >= 8.0
            val r = if (heavy) {
                max(2.2f, w * 0.020f)
            } else max(1.6f, w * 0.014f)
            drawCircle(c.copy(alpha = 0.9f), r, Offset(x, y))
        }

        // ---- 목적지 깃발
        val (ex, ey) = NavProjection.project(track, sim.s, sim.lateral, track.length, 0.0, ppm)
        var fx = anchorX + ex
        var fy = anchorY - ey
        val onMap = fx.isFinite() && fy.isFinite() && fy > 6f && fy < mapBottom - 4f
        if (fx.isFinite()) fx = fx.coerceIn(7f, w - 7f)
        if (fy.isFinite()) fy = fy.coerceIn(6f, mapBottom - 5f)
        if (onMap) {
            drawLine(Color(0xFF0B1119), Offset(fx, fy), Offset(fx, fy - w * 0.10f), max(1.4f, w * 0.012f))
            val flag = Path()
            flag.moveTo(fx, fy - w * 0.10f)
            flag.lineTo(fx + w * 0.075f, fy - w * 0.078f)
            flag.lineTo(fx, fy - w * 0.052f)
            flag.close()
            drawPath(flag, Color(0xFF34D399))
        } else {
            // 화면 밖: 위쪽 가장자리에 남은 거리와 함께 방향 표시
            val chevron = Path()
            chevron.moveTo(fx - w * 0.04f, fy + w * 0.05f)
            chevron.lineTo(fx, fy)
            chevron.lineTo(fx + w * 0.04f, fy + w * 0.05f)
            drawPath(chevron, Color(0xFF34D399), style = Stroke(width = max(1.6f, w * 0.014f)))
        }

        // ---- 내 차 화살표
        val arrow = Path()
        arrow.moveTo(anchorX, anchorY - w * 0.055f)
        arrow.lineTo(anchorX - w * 0.040f, anchorY + w * 0.040f)
        arrow.lineTo(anchorX, anchorY + w * 0.018f)
        arrow.lineTo(anchorX + w * 0.040f, anchorY + w * 0.040f)
        arrow.close()
        drawPath(arrow, Color(0xFF0B1119))
        val inner = Path()
        inner.moveTo(anchorX, anchorY - w * 0.044f)
        inner.lineTo(anchorX - w * 0.031f, anchorY + w * 0.030f)
        inner.lineTo(anchorX, anchorY + w * 0.011f)
        inner.lineTo(anchorX + w * 0.031f, anchorY + w * 0.030f)
        inner.close()
        drawPath(inner, Color(0xFF22D3EE))
    }

    // ---- 상단: 다음 커브 안내 배지
    val curve = NavProjection.nextCurve(track, sim.s)
    val badgeW = w * 0.94f
    val badgeH = h * 0.13f
    val bx = w * 0.03f
    val by = h * 0.03f
    val curveColor = when {
        curve.distanceM < 90.0 -> Color(0xFFFF5A6E)
        curve.distanceM < 220.0 -> Color(0xFFFFB020)
        else -> Color(0xFF7DD3FC)
    }
    drawRoundRect(
        Color(0xFF0A0F16).copy(alpha = 0.86f),
        Offset(bx, by),
        Size(badgeW, badgeH),
        CornerRadius(badgeH * 0.30f, badgeH * 0.30f),
    )
    drawRoundRect(
        curveColor.copy(alpha = 0.35f),
        Offset(bx, by),
        Size(badgeW, badgeH),
        CornerRadius(badgeH * 0.30f, badgeH * 0.30f),
        style = Stroke(width = max(1f, w * 0.006f)),
    )
    val distText = if (curve.dir == CurveDir.NONE) {
        "직선 ${(sim.remaining / 1000.0).roundToInt()}km"
    } else {
        "${curve.dir.arrow} ${(curve.distanceM / 10.0).roundToInt() * 10}m"
    }
    drawSmallText(
        textMeasurer, distText,
        x = bx + badgeH * 0.28f,
        y = by + badgeH * 0.20f,
        sizeSp = (h * 0.044f).coerceIn(8.5f, 13f),
        color = curveColor,
        bold = true,
    )
    if (curve.dir != CurveDir.NONE) {
        drawSmallText(
            textMeasurer, "권장 ${curve.recommendedKmh.roundToInt()}",
            x = bx + badgeW * 0.60f,
            y = by + badgeH * 0.28f,
            sizeSp = (h * 0.030f).coerceIn(7f, 9.5f),
            color = Color(0xFF9FB3C8),
            bold = false,
        )
    }

    // ---- 축척 막대 (지도 영역 안쪽, 하단 띠와 분리)
    val scaleM = 100f
    val scalePx = (scaleM * ppm).coerceAtMost(w * 0.34f)
    val sy = mapBottom - max(5f, h * 0.055f)
    drawLine(Color(0xAA6B7C8E), Offset(w * 0.05f, sy), Offset(w * 0.05f + scalePx, sy), max(1f, h * 0.008f))
    drawLine(Color(0xAA6B7C8E), Offset(w * 0.05f, sy - h * 0.014f), Offset(w * 0.05f, sy), max(1f, h * 0.008f))
    drawLine(Color(0xAA6B7C8E), Offset(w * 0.05f + scalePx, sy - h * 0.014f), Offset(w * 0.05f + scalePx, sy), max(1f, h * 0.008f))
    drawSmallText(
        textMeasurer, "100m",
        x = w * 0.05f + scalePx + 3f,
        y = sy - h * 0.048f,
        sizeSp = (h * 0.022f).coerceIn(5.5f, 7.5f),
        color = Color(0xFF7B8B9D),
        bold = false,
    )

    // ---- 하단 정보 띠 — 1행(지형 · 남은 거리) / 2행(다음 안내)로 나눠 겹침을 없앤다.
    val stripTop = mapBottom
    val stripH = (h - stripTop).coerceAtLeast(8f)
    drawRect(
        Color(0xFF0A1018).copy(alpha = 0.96f),
        Offset(0f, stripTop),
        Size(w, stripH),
    )
    drawLine(Color(0xFF243244), Offset(0f, stripTop), Offset(w, stripTop), max(1f, w * 0.005f))

    val zInfo = track.scenery.zoneAt(sim.s)
    val rowTop = stripTop + stripH * 0.10f
    val rowBottom = stripTop + stripH * 0.46f
    val smallSp = (h * 0.026f).coerceIn(6.5f, 9f)
    drawSmallText(
        textMeasurer,
        "${zInfo.kind.icon} ${zInfo.kind.label}",
        x = w * 0.05f,
        y = rowTop,
        sizeSp = smallSp,
        color = Color(0xFFB7C6D6),
        bold = false,
        maxWidth = w * 0.55f,
    )
    drawSmallText(
        textMeasurer,
        NumFmt.fixed(sim.remaining / 1000.0, 1) + "km",
        x = w * 0.95f,
        y = rowTop,
        sizeSp = smallSp,
        color = Color(0xFF9FB3C8),
        bold = false,
        alignEnd = true,
    )
    val nextLabel = track.scenery.nextLabel(sim.s, 1500.0)
    if (nextLabel != null) {
        drawSmallText(
            textMeasurer,
            "▶ ${nextLabel.text}",
            x = w * 0.05f,
            y = rowBottom,
            sizeSp = (h * 0.030f).coerceIn(7f, 10f),
            color = Color(0xFFE7EFF8),
            bold = true,
            maxWidth = w * 0.90f,
        )
    } else {
        drawSmallText(
            textMeasurer,
            "▶ 직선",
            x = w * 0.05f,
            y = rowBottom,
            sizeSp = (h * 0.030f).coerceIn(7f, 10f),
            color = Color(0xFFB7C6D6),
            bold = true,
        )
    }

    // 테두리
    drawRoundRect(
        Color(0xFF2C3A4A),
        Offset(0f, 0f),
        Size(w, h),
        panelR,
        style = Stroke(width = max(1f, w * 0.006f)),
    )
}

private fun DrawScope.drawSmallText(
    textMeasurer: TextMeasurer,
    text: String,
    x: Float,
    y: Float,
    sizeSp: Float,
    color: Color,
    bold: Boolean,
    alignEnd: Boolean = false,
    maxWidth: Float = Float.POSITIVE_INFINITY,
) {
    if (!x.isFinite() || !y.isFinite() || !sizeSp.isFinite()) return
    val layout = textMeasurer.measure(
        text = AnnotatedString(text),
        style = TextStyle(
            color = color,
            fontSize = sizeSp.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        constraints = textMeasureConstraints(maxWidth),
    )
    val dx = if (alignEnd) x - layout.size.width else x
    val dy = min(y, size.height - layout.size.height - 1f).coerceAtLeast(0f)
    if (!dx.isFinite() || !dy.isFinite()) return
    drawText(layout, topLeft = Offset(dx, dy))
}
