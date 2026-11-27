package com.highwaydash.app.route

import com.highwaydash.app.core.Geo
import com.highwaydash.app.core.GeoPoint
import com.highwaydash.app.core.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** 트랙 위 한 점. s = 출발점에서의 주행 거리(m). */
data class TrackPoint(
    val s: Double,
    val x: Double,
    val y: Double,
    val heading: Double,
    val curvature: Double,
)

data class TrackPose(
    val x: Double,
    val y: Double,
    val heading: Double,
    val curvature: Double,
)

enum class DifficultyGrade(val label: String, val stars: Int) {
    EASY("하", 1),
    NORMAL("중", 2),
    HARD("상", 3),
}

data class Difficulty(
    val score: Double,
    val grade: DifficultyGrade,
    val minRadiusM: Double,
    val turnPerKmDeg: Double,
)

/**
 * 게임 트랙. 실도로 좌표를 3m 간격으로 다시 세우고, 실제 주행이 가능하도록
 * 레이싱 라인 형태로 완만하게 다듬은 중심선(그리고 그 곡률)을 담는다.
 */
class Track(
    val id: String,
    val label: String,
    val fromName: String,
    val toName: String,
    val roadClass: RoadClass,
    val lanes: Int,
    val laneWidthM: Double,
    val points: List<TrackPoint>,
    val difficulty: Difficulty,
    val source: RouteSource,
    val realDistanceMeters: Double,
    val meanSpeedKmh: Double,
    val startPoint: GeoPoint,
    val endPoint: GeoPoint,
    /** v0.2.0: 주행 구간의 실제 지형(도심·산악·수면·교량·터널) 프로파일. */
    val scenery: SceneryProfile = SceneryPlanner.build(
        segmentId = id,
        fromName = fromName,
        toName = toName,
        length = points.last().s,
        meanSpeedKmh = meanSpeedKmh,
        lanes = lanes,
        points = points,
    ),
) {
    val length: Double get() = points.last().s
    val width: Double get() = lanes * laneWidthM

    fun poseAt(s: Double): TrackPose {
        val n = points.size
        if (n == 0) return TrackPose(0.0, 0.0, 0.0, 0.0)
        val i = indexAt(s)
        val j = min(i + 1, n - 1)
        val span = points[j].s - points[i].s
        val t = if (span <= 1e-9) 0.0 else ((s - points[i].s) / span).coerceIn(0.0, 1.0)
        val a = points[i]
        val b = points[j]
        return TrackPose(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            heading = a.heading + shortAngle(b.heading - a.heading) * t,
            curvature = a.curvature + (b.curvature - a.curvature) * t,
        )
    }

    fun pointAt(s: Double): TrackPoint = points[indexAt(s)]

    /** s가 속한 구간의 시작 인덱스(이진 탐색). */
    fun indexAt(s: Double): Int {
        var lo = 0
        var hi = points.size - 1
        if (s <= points[0].s) return 0
        if (s >= points[hi].s) return max(0, hi - 1)
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (points[mid].s <= s) lo = mid else hi = mid
        }
        return lo
    }

    /** 차선 중앙의 좌우 오프셋(m). 왼쪽이 음수. */
    fun laneCenterM(lane: Int): Double {
        val total = lanes * laneWidthM
        return -total / 2.0 + laneWidthM * (lane + 0.5)
    }

    private fun shortAngle(a: Double): Double {
        var v = a
        while (v > PI) v -= 2 * PI
        while (v < -PI) v += 2 * PI
        return v
    }
}

/**
 * 실도로 경로 -> 게임 트랙 변환기.
 *
 * 1) 3m 간격 재표본화
 * 2) 되돌아가는 고리(유턴·클로버잎) 잘라내기 — 경로가 스스로와 겹치며 방향이 반대가 되면 지름길로 잇는다
 * 3) 박스 평활로 곡률 완화
 * 4) 최소 회전반경(90m) 제약을 만족할 때까지 국소 완화
 * 5) 곡률·난이도 산정
 */
object TrackBuilder {
    const val STEP = 3.0

    /** 물리 계산에서 쓰는 곡률 상한(반경 55m). 시각 형상과 별개로 안전장치. */
    const val MAX_CURVATURE = 1.0 / 55.0

    private const val SMOOTH_PASSES = 10
    private const val SMOOTH_RADIUS = 30 // ±90m
    private const val MIN_RADIUS_M = 90.0
    private const val RELAX_ITERS = 140

    fun build(
        id: String,
        label: String,
        fromName: String,
        toName: String,
        route: RouteGeometry,
    ): Track {
        require(route.points.size >= 2) { "경로 점이 2개 미만입니다: ${route.id}" }
        val origin = route.points.first()
        val flat = Geo.project(origin, route.points)

        var path = resample(flat, STEP)
        path = cutLoops(path)
        path = resample(path, STEP)
        repeat(SMOOTH_PASSES) { path = boxSmooth(path, SMOOTH_RADIUS) }
        path = relaxCurvature(path, MIN_RADIUS_M, RELAX_ITERS)

        val points = buildPoints(path)
        val length = points.last().s
        val roadClass = RoadClass.fromSpeed(route.meanSpeedKmh)
        val difficulty = gradeDifficulty(points, length, roadClass)

        return Track(
            id = id,
            label = label,
            fromName = fromName,
            toName = toName,
            roadClass = roadClass,
            lanes = roadClass.lanes,
            laneWidthM = roadClass.laneWidthM,
            points = points,
            difficulty = difficulty,
            source = route.source,
            realDistanceMeters = route.distanceMeters,
            meanSpeedKmh = route.meanSpeedKmh,
            startPoint = route.points.first(),
            endPoint = route.points.last(),
            scenery = SceneryPlanner.build(
                segmentId = route.id,
                fromName = route.fromName,
                toName = route.toName,
                length = length,
                meanSpeedKmh = route.meanSpeedKmh,
                lanes = roadClass.lanes,
                points = points,
            ),
        )
    }

    // ---------------------------------------------------------------- 재표본화

    private fun resample(pts: List<Vec2>, step: Double): List<Vec2> {
        if (pts.size < 2) return pts
        val cum = DoubleArray(pts.size)
        for (i in 1 until pts.size) cum[i] = cum[i - 1] + pts[i].distanceTo(pts[i - 1])
        val total = cum.last()
        if (total < step * 2) return pts
        val n = (total / step).toInt() + 1
        val out = ArrayList<Vec2>(n + 1)
        var j = 0
        for (k in 0 until n) {
            val s = k * step
            while (j + 2 < pts.size && cum[j + 1] < s) j++
            val seg = cum[j + 1] - cum[j]
            val t = if (seg <= 1e-9) 0.0 else ((s - cum[j]) / seg).coerceIn(0.0, 1.0)
            out.add(
                Vec2(
                    pts[j].x + (pts[j + 1].x - pts[j].x) * t,
                    pts[j].y + (pts[j + 1].y - pts[j].y) * t,
                )
            )
        }
        out.add(pts.last())
        return out
    }

    // ---------------------------------------------------------------- 고리 잘라내기

    private fun cutLoops(input: List<Vec2>): List<Vec2> {
        val path = ArrayList(input)
        if (path.size < 80) return path
        val cells = HashMap<Long, MutableList<Int>>()
        rebuildCells(path, cells)
        var i = 1
        var cuts = 0
        while (i < path.size && cuts < 40) {
            if (i < 45) {
                i++
                continue
            }
            val p = path[i]
            val cands = neighborIndices(cells, p)
            var cutAt = -1
            for (j in cands) {
                if (j >= i - 45) continue
                if (path[j].distanceTo(p) > 12.0) continue
                val hNow = Geo.headingOf(path[i - 2], path[i])
                val hThen = Geo.headingOf(path[max(0, j - 1)], path[min(path.size - 1, j + 1)])
                if (angleDiff(hNow, hThen) > Math.toRadians(130.0)) {
                    cutAt = j
                    break
                }
            }
            if (cutAt >= 0) {
                path.subList(cutAt + 1, i).clear()
                cuts++
                rebuildCells(path, cells)
                i = cutAt + 1
                continue
            }
            i++
        }
        return path
    }

    private fun cellKey(p: Vec2): Long {
        val gx = (p.x / 15.0).toLong()
        val gy = (p.y / 15.0).toLong()
        return (gx shl 32) xor (gy and 0xffffffffL)
    }

    private fun rebuildCells(path: List<Vec2>, cells: HashMap<Long, MutableList<Int>>) {
        cells.clear()
        for (idx in path.indices) {
            cells.getOrPut(cellKey(path[idx])) { ArrayList() }.add(idx)
        }
    }

    private fun neighborIndices(cells: HashMap<Long, MutableList<Int>>, p: Vec2): List<Int> {
        val gx = (p.x / 15.0).toLong()
        val gy = (p.y / 15.0).toLong()
        val out = ArrayList<Int>(8)
        for (dx in -1L..1L) {
            for (dy in -1L..1L) {
                val k = ((gx + dx) shl 32) xor ((gy + dy) and 0xffffffffL)
                cells[k]?.let { out.addAll(it) }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- 평활

    private fun boxSmooth(pts: List<Vec2>, radius: Int): List<Vec2> {
        val n = pts.size
        if (n < radius * 2 + 2) return pts
        val cx = DoubleArray(n + 1)
        val cy = DoubleArray(n + 1)
        for (i in 0 until n) {
            cx[i + 1] = cx[i] + pts[i].x
            cy[i + 1] = cy[i] + pts[i].y
        }
        val out = ArrayList<Vec2>(n)
        for (i in 0 until n) {
            val a = max(0, i - radius)
            val b = min(n, i + radius + 1)
            out.add(Vec2((cx[b] - cx[a]) / (b - a), (cy[b] - cy[a]) / (b - a)))
        }
        return out
    }

    /** 곡률이 1/최소반경을 넘는 구간만 이웃 평균 쪽으로 조금씩 밀어 완화한다. */
    private fun relaxCurvature(pts: List<Vec2>, minRadius: Double, iters: Int): List<Vec2> {
        val n = pts.size
        if (n < 40) return pts
        val limit = 1.0 / minRadius
        val p = ArrayList(pts)
        val w = 5
        repeat(iters) {
            val k = curvatureOf(p, w)
            var moved = 0
            for (i in 8 until n - 8) {
                if (abs(k[i]) > limit) {
                    // 이웃 평균 쪽으로 조금씩(라플라시안 완화). 2칸 건너 평균을 쓰면
                    // 홀짝 점이 따로 움직여 지그재그가 생기므로 반드시 1칸 이웃을 쓴다.
                    p[i] = Vec2(
                        p[i].x + 0.35 * ((p[i - 1].x + p[i + 1].x) / 2.0 - p[i].x),
                        p[i].y + 0.35 * ((p[i - 1].y + p[i + 1].y) / 2.0 - p[i].y),
                    )
                    moved++
                }
            }
            if (moved == 0) return p
        }
        return p
    }

    private fun curvatureOf(pts: List<Vec2>, w: Int): DoubleArray {
        val n = pts.size
        val h = DoubleArray(n)
        for (i in 1 until n) h[i] = atan2(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        if (n > 1) h[0] = h[1]
        for (i in 1 until n) h[i] = h[i - 1] + shortAngle(h[i] - h[i - 1])
        val k = DoubleArray(n)
        for (i in 0 until n) {
            val a = max(0, i - w)
            val b = min(n - 1, i + w)
            if (b - a >= 2) k[i] = (h[b] - h[a]) / ((b - a) * STEP)
        }
        return k
    }

    // ---------------------------------------------------------------- 최종 점 생성

    private fun buildPoints(path: List<Vec2>): List<TrackPoint> {
        val n = path.size
        val h = DoubleArray(n)
        for (i in 1 until n) h[i] = atan2(path[i].x - path[i - 1].x, path[i].y - path[i - 1].y)
        if (n > 1) h[0] = h[1]
        for (i in 1 until n) {
            val d = shortAngle(h[i] - h[i - 1])
            h[i] = h[i - 1] + d
        }
        var k = curvatureOf(path, 6)
        k = boxSmoothDouble(k, 4)

        val out = ArrayList<TrackPoint>(n)
        var s = 0.0
        for (i in 0 until n) {
            if (i > 0) s += path[i].distanceTo(path[i - 1])
            val kk = k[i].coerceIn(-MAX_CURVATURE, MAX_CURVATURE)
            out.add(TrackPoint(s = s, x = path[i].x, y = path[i].y, heading = h[i], curvature = kk))
        }
        return out
    }

    private fun boxSmoothDouble(v: DoubleArray, radius: Int): DoubleArray {
        val n = v.size
        if (n < radius * 2 + 2) return v
        val c = DoubleArray(n + 1)
        for (i in 0 until n) c[i + 1] = c[i] + v[i]
        val out = DoubleArray(n)
        for (i in 0 until n) {
            val a = max(0, i - radius)
            val b = min(n, i + radius + 1)
            out[i] = (c[b] - c[a]) / (b - a)
        }
        return out
    }

    // ---------------------------------------------------------------- 난이도

    private fun gradeDifficulty(points: List<TrackPoint>, length: Double, road: RoadClass): Difficulty {
        val km = (length / 1000.0).coerceAtLeast(0.1)
        var turn = 0.0
        for (i in 1 until points.size) turn += abs(shortAngle(points[i].heading - points[i - 1].heading))
        val turnPerKm = Math.toDegrees(turn) / km
        val maxK = points.fold(0.0) { acc, p -> max(acc, abs(p.curvature)) }
        val minRadius = if (maxK > 1e-6) 1.0 / maxK else 5000.0

        val turnScore = ((turnPerKm - 12.0) / 70.0).coerceIn(0.0, 1.0)
        val sharpScore = ((260.0 - minRadius) / 260.0).coerceIn(0.0, 1.0)
        val laneScore = ((4 - road.lanes) / 2.0).coerceIn(0.0, 1.0)
        val score = 0.42 * turnScore + 0.30 * sharpScore + 0.14 * laneScore + 0.14 * 0.0
        val grade = when {
            score >= 0.55 -> DifficultyGrade.HARD
            score >= 0.35 -> DifficultyGrade.NORMAL
            else -> DifficultyGrade.EASY
        }
        return Difficulty(score = score, grade = grade, minRadiusM = minRadius, turnPerKmDeg = turnPerKm)
    }

    // ---------------------------------------------------------------- 유틸

    fun angleDiff(a: Double, b: Double): Double = abs(shortAngle(a - b))

    fun shortAngle(a: Double): Double {
        var v = a
        while (v > PI) v -= 2 * PI
        while (v < -PI) v += 2 * PI
        return v
    }

    fun lengthOf(pts: List<Vec2>): Double {
        var s = 0.0
        for (i in 1 until pts.size) s += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        return s
    }
}
