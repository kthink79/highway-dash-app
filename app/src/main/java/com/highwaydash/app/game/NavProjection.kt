package com.highwaydash.app.game

import com.highwaydash.app.route.Track
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class CurveDir(val arrow: String, val label: String) {
    LEFT("↰", "좌커브"),
    RIGHT("↱", "우커브"),
    NONE("↑", "직선"),
}

/** 다음 커브 안내. [distanceM] 앞, 방향, 예상 통과 속도. */
data class CurveAhead(
    val distanceM: Double,
    val dir: CurveDir,
    val radiusM: Double,
    val recommendedKmh: Double,
)

/** 미니맵에 그릴 도로 점(맵 좌표, 픽셀). */
data class MapPoint(val x: Float, val y: Float, val s: Double)

/**
 * 우상단 내비게이션 미니맵 투영.
 *
 * 진행 방향이 항상 위로 오는 heading-up 지도다. 플레이어(s, lateral)를 기준으로
 * 앞 [aheadM], 뒤 [behindM] 구간의 도로 중심선을 회전·축척해 픽셀 좌표로 돌려준다.
 * 안드로이드·Compose에 의존하지 않아 JVM 테스트로 형상을 검증한다.
 */
object NavProjection {

    /**
     * @param pxPerMeter 확대율(픽셀/m)
     * @param anchorX 플레이어가 놓일 x
     * @param anchorY 플레이어가 놓일 y(보통 아래쪽)
     */
    fun routePath(
        track: Track,
        s: Double,
        lateral: Double,
        aheadM: Double = 420.0,
        behindM: Double = 90.0,
        pxPerMeter: Float = 0.42f,
        anchorX: Float = 0f,
        anchorY: Float = 0f,
        stepM: Double = 8.0,
        smooth: Boolean = true,
    ): List<MapPoint> {
        val base = track.poseAt(s)
        val fx = sin(base.heading)
        val fy = cos(base.heading)
        val rx = cos(base.heading)
        val ry = -sin(base.heading)
        val out = ArrayList<MapPoint>()
        var ss = (s - behindM).coerceAtLeast(0.0)
        val end = (s + aheadM).coerceAtMost(track.length)
        while (ss < end) {
            val p = track.poseAt(ss)
            val dx = p.x - base.x
            val dy = p.y - base.y
            val ahead = dx * fx + dy * fy
            val latRel = dx * rx + dy * ry - lateral
            out.add(
                MapPoint(
                    x = anchorX + (latRel * pxPerMeter).toFloat(),
                    y = anchorY - (ahead * pxPerMeter).toFloat(),
                    s = ss,
                )
            )
            ss += stepM
        }
        // 종점(도로 끝)은 항상 포함한다.
        val pe = track.poseAt(track.length)
        val dxe = pe.x - base.x
        val dye = pe.y - base.y
        out.add(
            MapPoint(
                x = anchorX + ((dxe * rx + dye * ry - lateral) * pxPerMeter).toFloat(),
                y = anchorY - ((dxe * fx + dye * fy) * pxPerMeter).toFloat(),
                s = track.length,
            )
        )
        return if (smooth) smoothPath(out) else out
    }

    /**
     * 미니맵 폴리라인을 부드럽게 만든다(v0.3.0).
     *
     * 축척을 줄여 넓은 구간을 그리면 3m 간격 점이 성글어져 코너가 각지게 보인다.
     * Chaikin 모서리 깎기로 점을 추가하면서 곡선을 완만하게 잇는다. 양 끝점과
     * 각 점의 s는 유지하므로 커브 안내·차량 위치 계산에는 영향이 없다.
     */
    fun smoothPath(points: List<MapPoint>, iterations: Int = 2): List<MapPoint> {
        if (points.size < 3) return points
        var cur = points
        repeat(iterations.coerceIn(1, 3)) {
            val out = ArrayList<MapPoint>(cur.size * 2)
            out.add(cur.first())
            for (i in 0 until cur.size - 1) {
                val a = cur[i]
                val b = cur[i + 1]
                out.add(MapPoint(a.x * 0.75f + b.x * 0.25f, a.y * 0.75f + b.y * 0.25f, a.s + (b.s - a.s) * 0.25))
                out.add(MapPoint(a.x * 0.25f + b.x * 0.75f, a.y * 0.25f + b.y * 0.75f, a.s + (b.s - a.s) * 0.75))
            }
            out.add(cur.last())
            cur = out
        }
        return cur
    }

    /**
     * 한 점([s], [lat])을 플레이어([baseS], [baseLat]) 기준 미니맵 좌표(x 오른쪽, y 위)로.
     *
     * v0.3.6: [lat] 를 실제로 더한다(예전에는 인자만 받고 무시해 모든 차량이 도로 중심선에
     * 찍혔다). 지도도 진행 방향 오른쪽이 +x 이므로 3D·2D 렌더러와 같은 좌우를 쓴다.
     */
    fun project(
        track: Track,
        baseS: Double,
        baseLat: Double,
        s: Double,
        lat: Double,
        pxPerMeter: Float,
    ): Pair<Float, Float> {
        val base = track.poseAt(baseS)
        val p = track.poseAt(s)
        val fx = sin(base.heading)
        val fy = cos(base.heading)
        val rx = cos(base.heading)
        val ry = -sin(base.heading)
        val dx = p.x - base.x
        val dy = p.y - base.y
        val ahead = dx * fx + dy * fy
        val latRel = dx * rx + dy * ry + lat - baseLat
        return (latRel * pxPerMeter).toFloat() to (ahead * pxPerMeter).toFloat()
    }

    /**
     * [s] 앞쪽에서 처음 만나는 뚜렷한 커브. 반경 [alertRadiusM]보다 급한 곳을 찾는다.
     */
    fun nextCurve(
        track: Track,
        s: Double,
        startLookM: Double = 20.0,
        maxLookM: Double = 500.0,
        alertRadiusM: Double = 420.0,
        stepM: Double = 6.0,
    ): CurveAhead {
        var ss = s + startLookM
        val limit = (s + maxLookM).coerceAtMost(track.length)
        var foundAt = -1.0
        var foundK = 0.0
        while (ss < limit) {
            val k = track.poseAt(ss).curvature
            if (abs(k) > 1.0 / alertRadiusM) {
                foundAt = ss
                foundK = k
                break
            }
            ss += stepM
        }
        if (foundAt < 0.0) return CurveAhead(Double.POSITIVE_INFINITY, CurveDir.NONE, 0.0, 0.0)
        // 그 커브에서 가장 급한 지점의 반경을 대표값으로 쓴다.
        var peak = abs(foundK)
        var p = foundAt
        val peakEnd = (foundAt + 120.0).coerceAtMost(track.length)
        while (p < peakEnd) {
            peak = maxOf(peak, abs(track.poseAt(p).curvature))
            p += stepM
        }
        val radius = if (peak > 1e-6) 1.0 / peak else 5000.0
        val v = sqrt(RaceSim.LAT_GRIP * 0.92 * radius)
        return CurveAhead(
            distanceM = foundAt - s,
            dir = if (foundK >= 0.0) CurveDir.RIGHT else CurveDir.LEFT,
            radiusM = radius,
            recommendedKmh = (v * 3.6).coerceAtMost(200.0),
        )
    }

    /** 후방 [behindM] 이내에서 내 차와 같은·인접 차선으로 가장 가까운 차량과의 거리. */
    fun nearestBehindDistance(sim: RaceSim, behindM: Double = 60.0, laneTolM: Double = 2.6): Double {
        var best = Double.POSITIVE_INFINITY
        for (t in sim.traffic) {
            val d = sim.s - t.s
            if (d <= 0.0 || d > behindM) continue
            val latDiff = abs(sim.lateralOfLane(t.laneF) - sim.lateral)
            if (latDiff > laneTolM) continue
            if (d < best) best = d
        }
        return best
    }

    /** 뒤에서 나보다 빠르게 따라붙는 차량 수(룸미러 경고등용). */
    fun closingChasers(sim: RaceSim, withinM: Double = 70.0): Int =
        sim.traffic.count { t -> (sim.s - t.s) in 0.0..withinM && t.speed > sim.speed - 1.0 }
}
