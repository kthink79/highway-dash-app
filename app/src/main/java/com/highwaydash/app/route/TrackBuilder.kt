package com.highwaydash.app.route

import com.highwaydash.app.core.Geo
import com.highwaydash.app.core.GeoPoint
import com.highwaydash.app.core.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 트랙 위 한 점. s = 출발점에서의 주행 거리(m). */
data class TrackPoint(
    val s: Double,
    val x: Double,
    val y: Double,
    val heading: Double,
    val curvature: Double,
    /** v0.3.0: 이 지점의 실제 차선 수(전이 구간에서는 소수). */
    val lanes: Double = 0.0,
    /** v0.3.0: 이 지점의 도로 반폭(m) = lanes × 차선폭 / 2. */
    val halfWidthM: Double = 0.0,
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
    /** v0.3.0: 구간별 실제 차선 수 프로파일(넓어짐·좁아짐 포함). */
    val laneProfile: LaneProfile = LaneProfile.constant(lanes, laneWidthM, points.last().s),
    /** v0.7.0: 실제 노선명(OSRM step/내장 표). 안내판 두 번째 줄에 쓴다. */
    val roadName: String = "",
    /** v0.7.0: 안내판에 그릴 다음 목적지 표지(거리 순). */
    signposts: List<Signpost> = emptyList(),
    /** v0.7.0: 비포장 구간(OSM surface). 비어 있으면 전 구간 포장. */
    val surfaces: List<SurfaceSpan> = emptyList(),
) {
    /**
     * 결승선을 지나서도 차가 빠져나갈 수 있도록 트랙 끝에 남겨 두는 거리(m).
     * 200km/h(55m/s)로 달려도 2초 남짓 달릴 수 있는 길이다.
     */
    companion object {
        const val FINISH_RUNOUT_M = 130.0

        /**
         * v0.9.4: 도로 끝(반폭)에서 가드레일 빔까지 바깥으로 떨어진 거리(m).
         *
         * 가드레일은 [SceneBuilder]가 이 거리만큼 바깥에 그린다(갓길 1.05m + 여유 0.10m).
         * 예전에는 충돌 판정이 도로 끝 안쪽(반폭 − 0.25m)에서 끝나, 화면에서는 아직
         * 가드레일까지 1m 넘게 남았는데 `가드레일 충돌` 이 떴다. 이제 그리기와 판정이
         * 같은 이 값을 쓰므로 **보이는 가드레일에 차체가 닿을 때만** 충돌한다.
         */
        const val GUARDRAIL_OFFSET_M = 1.15

        /** v0.9.4: 가드레일에 닿기 직전에 남기는 차체 여유(m) — 빔 두께·기둥 폭. */
        const val GUARDRAIL_CLEARANCE_M = 0.12
    }

    /**
     * 안내판 표지. OSRM 표지가 없으면(내장·오프라인 경로) 지형 지명(IC·산·다리)을
     * 그대로 쓴다. 출발·도착 지점 자체는 표지에서 뺀다.
     */
    val signage: List<Signpost> = (if (signposts.isNotEmpty()) signposts else {
        scenery.labels
            .filter { it.s > 1.0 && it.s < points.last().s - 1.0 }
            .map { Signpost(it.s, it.text) }
    }).sortedBy { it.s }

    val length: Double get() = points.last().s

    /**
     * v0.9.0: 결승선 위치(m).
     *
     * 트랙 끝에서 [FINISH_RUNOUT_M]m 앞에 둔다 — 결승선을 통과한 차가 도로가 끝나기 전에
     * 빠져나갈 길을 남겨, 결과 화면 전환 동안 차가 결승선에 박힌 채 멈추지 않는다.
     */
    val finishS: Double get() = (length - FINISH_RUNOUT_M).coerceAtLeast(length * 0.80)

    /** 기준 폭(프로파일 생성에 쓴 대표 차선 수). 런타임 폭은 [widthAt]을 쓴다. */
    val width: Double get() = lanes * laneWidthM

    /** [s] 위치의 실제 차선 수(테이퍼 구간에서는 소수). */
    fun lanesAt(s: Double): Double = laneProfile.lanesAt(s)
    /** [s] 위치의 도로 반폭(m). 가드레일·차선 배치는 모두 이 값을 쓴다. */
    fun halfWidthAt(s: Double): Double = laneProfile.halfWidthAt(s)

    fun widthAt(s: Double): Double = halfWidthAt(s) * 2.0

    fun laneCountAt(s: Double): Int = laneProfile.laneCountAt(s)

    /** [s]에서 차선 [lane] 중심의 좌우 오프셋(m). 왼쪽이 음수. */
    fun laneCenterAt(lane: Double, s: Double): Double = laneProfile.laneCenterAt(lane, s)

    /** [s] 앞쪽 [ahead]m 안의 첫 차선 변화(합류·축소 안내용). */
    fun laneTransitionNear(s: Double, ahead: Double = 120.0): LaneTransition? =
        laneProfile.transitionNear(s, ahead)

    /** v0.7.0: [s] 지점의 노면. 비포장 구간이 아니면 포장이다. */
    fun surfaceAt(s: Double): RoadSurface {
        val c = s.coerceIn(0.0, length)
        for (span in surfaces) {
            if (c >= span.fromS && c <= span.toS) return span.surface
        }
        return RoadSurface.PAVED
    }

    /** v0.7.0: 지금 구간이 비포장인지. */
    fun unpavedAt(s: Double): Boolean = surfaceAt(s).unpaved

    /** v0.7.0: [s] 앞쪽에서 가장 가까운 표지(남은 거리 안내). */
    fun signAhead(s: Double, maxAhead: Double = 6000.0): Signpost? =
        signage.firstOrNull { it.s > s + 1.0 && it.s - s <= maxAhead }

    /** v0.7.0: [s] 지점 또는 그 직전의 표지(지나온 마지막 목적지). */
    fun signBefore(s: Double): Signpost? = signage.lastOrNull { it.s <= s }

    /** v0.7.0: [s] 지점이 속한 비포장 구간(없으면 null). */
    fun surfaceSpanAt(s: Double): SurfaceSpan? =
        surfaces.firstOrNull { s >= it.fromS && s <= it.toS }

    /** "4~6차선" 처럼 코스 전체의 차선 범위를 한 줄로. */
    val laneRangeLabel: String
        get() {
            val a = laneProfile.minLanes.toInt()
            val b = laneProfile.maxLanes.toInt()
            return if (a == b) "${b}차선" else "${a}~${b}차선"
        }

    /**
     * 시각 투영용 곡률. 물리 곡률을 부드럽게 포화시켜, 화면 먼 쪽 도로가
     * 90도 이상 꺾여 보이지 않게 한다(상한 초과분은 25%만 반영).
     */
    fun visualCurvatureAt(s: Double, capK: Double = 1.0 / 150.0): Double {
        val k = poseAt(s).curvature
        val a = abs(k)
        if (a <= capK) return k
        val soft = capK + (a - capK) * 0.25
        val limited = min(soft, capK * 2.2)
        return if (k >= 0.0) limited else -limited
    }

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

    /** 차선 중앙의 좌우 오프셋(m). 왼쪽이 음수. (코스 전체 기준) */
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

    /**
     * 최소 회전반경. v0.3.0에서 90m -> 110m로 올렸다. 실제 도로보다 완만한 곡선이 되지만
     * 고리를 잘라낸 연결점에서 급격한 꺾임이 남지 않도록, 아케이드 주행감과 형상 안정성의
     * 균형을 잡은 값이다.
     */
    const val MIN_RADIUS_M = 110.0
    private const val RELAX_ITERS = 320

    /** 3m 간격에서 이 각도(도)를 넘는 방향 전환은 스파이크로 보고 국소 평활한다. */
    private const val SPIKE_TURN_DEG = 3.2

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
        // 고리를 잘라낸 위치를 기억해 두고, 그 주변을 넓게 다시 이어 붙인다.
        val junctions = ArrayList<Int>()
        path = cutLoops(path, junctions)
        path = blendJunctions(path, junctions)
        path = resample(path, STEP)
        repeat(SMOOTH_PASSES) { path = boxSmooth(path, SMOOTH_RADIUS) }
        path = relaxCurvature(path, MIN_RADIUS_M, RELAX_ITERS)
        // 1차로 걸러지지 않은 넓은 고리(왕복 20m 안쪽의 유턴)를 한 번 더 잘라낸다.
        // 이 단계를 건너뛰면 유턴이 작은 원점으로 뭉개져 화면에서 급꺾임으로 보인다.
        val lateJunctions = ArrayList<Int>()
        path = cutLoops(path, lateJunctions, maxGapM = 26.0, minTurnDeg = 115.0)
        path = cutClosedLoops(path, lateJunctions)
        path = blendJunctions(path, lateJunctions)
        // 평활 과정에서 유턴이 한 점으로 뭉개지면 점 간격이 1m 아래로 줄면서
        // 방향이 요동친다. 간격을 균일하게 다시 세우고 스파이크를 지운 뒤,
        // 마지막으로 방향(헤딩)을 저역 통과 + 곡률 제한해 도로를 다시 세운다.
        // 이 단계 덕분에 곡률이 구조적으로 1/130m를 넘을 수 없어 급꺾임이 남지 않는다.
        path = rebuildSmooth(stabilize(path))

        var points = buildPoints(path)
        val length = points.last().s
        val roadClass = RoadClass.fromSpeed(route.meanSpeedKmh)
        // v0.7.0: OSM 지형 표본의 s 는 원본 경로 거리 기준이므로, 평활·절단으로 달라진
        // 트랙 길이에 비례해 옮긴다(차선 표본과 같은 방식).
        val rawScale = if (route.distanceMeters > 1.0) length / route.distanceMeters else 1.0
        val terrain = route.terrainSamples
            .map { it.copy(s = (it.s * rawScale).coerceIn(0.0, length)) }
            .sortedBy { it.s }
        val scenery = SceneryPlanner.build(
            segmentId = route.id,
            fromName = route.fromName,
            toName = route.toName,
            length = length,
            meanSpeedKmh = route.meanSpeedKmh,
            lanes = roadClass.lanes,
            points = points,
            terrain = terrain,
        )
        // 실제 차선 정보가 있으면 쓰고, 없으면 도로 등급·지형으로 현실적인 변화를 합성한다.
        // 표본의 s는 경로 거리 기준이므로, 평활·절단으로 달라진 트랙 길이에 비례해 옮긴다.
        val laneScale = if (route.distanceMeters > 1.0) length / route.distanceMeters else 1.0
        val laneSamples = route.laneSamples
            .map { it.copy(s = (it.s * laneScale).coerceIn(0.0, length)) }
            .ifEmpty { LanePlanner.synthesizeSamples(length, roadClass.lanes, scenery) }
        val laneProfile = LanePlanner.build(
            length = length,
            baseLanes = roadClass.lanes,
            laneWidthM = roadClass.laneWidthM,
            samples = laneSamples,
            scenery = scenery,
        )
        points = points.map {
            it.copy(lanes = laneProfile.lanesAt(it.s), halfWidthM = laneProfile.halfWidthAt(it.s))
        }
        val difficulty = gradeDifficulty(points, length, roadClass)

        // v0.7.0: 표지·노면도 같은 비율로 옮긴다.
        val rawSigns = route.signposts
            .map { it.copy(s = (it.s * rawScale).coerceIn(0.0, length)) }
        val signposts = (rawSigns +
            // v0.7.0: 실시간 경로에서는 도착 지명도 표지로 세운다
            // (마지막 게이트러리가 "▲ 판교 · 0.6km 남음"을 보여 준다).
            // 내장 경로는 지형 지명(IC·산·다리)을 그대로 쓰므로 덧붙이지 않는다.
            if (rawSigns.isNotEmpty()) {
                listOf(Signpost((length - 600.0).coerceAtLeast(length * 0.5), toName))
            } else {
                emptyList()
            })
            .filter { it.s > 1.0 && it.s < length - 1.0 }
            .sortedBy { it.s }
        val surfaces = SurfacePlanner.spans(
            length = length,
            samples = route.surfaceSamples.map {
                it.copy(s = (it.s * rawScale).coerceIn(0.0, length))
            },
        )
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
            scenery = scenery,
            laneProfile = laneProfile,
            roadName = route.roadName,
            signposts = signposts,
            surfaces = surfaces,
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

    private fun cutLoops(
        input: List<Vec2>,
        junctions: MutableList<Int> = ArrayList(),
        maxGapM: Double = 12.0,
        minTurnDeg: Double = 130.0,
    ): List<Vec2> {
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
                if (path[j].distanceTo(p) > maxGapM) continue
                val hNow = Geo.headingOf(path[i - 2], path[i])
                val hThen = Geo.headingOf(path[max(0, j - 1)], path[min(path.size - 1, j + 1)])
                if (angleDiff(hNow, hThen) > Math.toRadians(minTurnDeg)) {
                    cutAt = j
                    break
                }
            }
            if (cutAt >= 0) {
                path.subList(cutAt + 1, i).clear()
                junctions.add(cutAt)
                cuts++
                rebuildCells(path, cells)
                i = cutAt + 1
                continue
            }
            i++
        }
        return path
    }

    /**
     * 고리를 잘라낸 연결점 주변을 넓게(±[radius]점) 다시 이어 붙인다.
     *
     * 잘라내기만 하면 두 구간이 직선 현(chord)으로 이어져 방향이 갑자기 꺾인다.
     * 연결점에서 멀어질수록 약해지는 코사인 창으로 라플라시안 평활을 반복해,
     * 현이 완만한 곡선으로 바뀌게 한다. 이 처리가 없으면 미니맵에 90도 꺾인 선과
     * 원근 화면의 기형적인 도로가 생긴다.
     */
    private fun blendJunctions(pts: List<Vec2>, junctions: List<Int>, radius: Int = 46): List<Vec2> {
        if (junctions.isEmpty() || pts.size < radius * 2 + 4) return pts
        val p = ArrayList(pts)
        for (j0 in junctions) {
            val center = j0.coerceIn(4, p.size - 5)
            repeat(4) {
                val src = ArrayList(p)
                val lo = (center - radius).coerceAtLeast(1)
                val hi = (center + radius).coerceAtMost(p.size - 2)
                for (i in lo..hi) {
                    val d = abs(i - center).toDouble() / radius
                    // 중심에서 1.0, 가장자리에서 0.0. 코사인 창으로 부드럽게.
                    val w = 0.62 * (0.5 * (1.0 + kotlin.math.cos(PI * d)))
                    if (w <= 1e-4) continue
                    p[i] = Vec2(
                        src[i].x + w * ((src[i - 1].x + src[i + 1].x) / 2.0 - src[i].x),
                        src[i].y + w * ((src[i - 1].y + src[i + 1].y) / 2.0 - src[i].y),
                    )
                }
            }
        }
        return p
    }

    /**
     * 3m 간격에서 [SPIKE_TURN_DEG]도 넘게 꺾이는 지점을 찾아 국소 평활한다.
     * 고리 절단·평활 과정에서 남은 마지막 스파이크를 지우는 안전장치다.
     */
    /**
     * 반지름이 작은 클로버잎·램프처럼 **한 바퀴 돌아 제자리로 돌아오는** 구간을 잘라낸다.
     *
     * 기존 [cutLoops]는 비교 창을 45점(135m)으로 제한해, 반지름 35m 안팎의 작은 루프는
     * 걸러내지 못했다. 그런 루프는 평활 과정에서 점들이 서로 밀어내며 초당 수십 도씩
     * 방향이 튀는 지그재그로 바뀌어 화면에 급꺾임으로 보인다. 여기서는
     *  - 75~420m 전의 점과 22m 안쪽으로 다시 만나고,
     *  - 그 사이 누적 회전이 160도를 넘으면
     * 한 바퀴 돈 것으로 보고 그 구간을 지우고 양 끝을 붙인다.
     */
    private fun cutClosedLoops(pts: List<Vec2>, junctions: MutableList<Int>): List<Vec2> {
        val path = ArrayList(pts)
        if (path.size < 120) return path
        val h = DoubleArray(path.size)
        for (i in 1 until path.size) h[i] = atan2(path[i].x - path[i - 1].x, path[i].y - path[i - 1].y)
        if (path.size > 1) h[0] = h[1]
        var i = 30
        var cuts = 0
        while (i < path.size && cuts < 20) {
            val from = max(20, i - 140)
            var bestD = 22.0
            var bestJ = -1
            for (j in from until i - 19) {
                val d = path[j].distanceTo(path[i])
                if (d < bestD) {
                    bestD = d
                    bestJ = j
                }
            }
            if (bestJ >= 0) {
                var turn = 0.0
                for (k in bestJ + 1..i) turn += abs(shortAngle(h[k] - h[k - 1]))
                if (turn > Math.toRadians(160.0)) {
                    path.subList(bestJ + 1, i).clear()
                    junctions.add(bestJ)
                    cuts++
                    i = (bestJ + 1).coerceAtLeast(1)
                    continue
                }
            }
            i++
        }
        return path
    }

    /**
     * 헤딩을 넓게 저역 통과시킨 뒤 곡률을 [minRadius] 이하로 제한하면서
     * 3m 간격으로 도로를 다시 그린다.
     *
     * 위치를 직접 평활하면 급한 루프에서 점들이 서로 밀려 지그재그가 생기지만,
     * 방향을 평활하고 그 방향으로 다시 걸어가면 형상이 구조적으로 매끄럽다.
     * 각 점의 방향 전환은 STEP/minRadius(기본 1.32도)를 넘지 않는다.
     */
    private fun rebuildSmooth(pts: List<Vec2>, minRadius: Double = 130.0): List<Vec2> {
        val n = pts.size
        if (n < 12) return pts
        val h = DoubleArray(n)
        for (i in 1 until n) h[i] = atan2(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        h[0] = h[1]
        for (i in 1 until n) h[i] = h[i - 1] + shortAngle(h[i] - h[i - 1])
        var hs = h
        repeat(3) { hs = boxSmoothDouble(hs, 18) }
        val limit = STEP / minRadius
        val out = ArrayList<Vec2>(n)
        out.add(pts.first())
        var heading = hs[0]
        for (i in 1 until n) {
            heading += (hs[i] - hs[i - 1]).coerceIn(-limit, limit)
            val prev = out[out.size - 1]
            out.add(Vec2(prev.x + STEP * sin(heading), prev.y + STEP * cos(heading)))
        }
        return out
    }

    /**
     * 점 간격을 3m로 다시 세우고 스파이크를 지우는 것을, 방향 전환이 안정될 때까지 반복한다.
     * 유턴·클로버잎처럼 평활로 바뀌어 버린 구간도 여기서 매끄러운 곡선으로 정리된다.
     */
    private fun stabilize(input: List<Vec2>): List<Vec2> {
        var p = collapseShort(input)
        p = resample(p, STEP)
        return despike(p)
    }

    /** 점 사이 거리가 너무 짧으면(평활로 한 점에 몰린 경우) 버린다. */
    private fun collapseShort(pts: List<Vec2>, minGap: Double = 1.2): List<Vec2> {
        if (pts.size < 3) return pts
        val out = ArrayList<Vec2>(pts.size)
        out.add(pts.first())
        for (i in 1 until pts.size - 1) {
            if (pts[i].distanceTo(out.last()) >= minGap) out.add(pts[i])
        }
        val last = pts.last()
        if (last.distanceTo(out.last()) > 1e-6) out.add(last)
        return out
    }

    private fun maxTurnDeg(pts: List<Vec2>): Double {
        var maxDeg = 0.0
        for (i in 2 until pts.size - 1) {
            val hPrev = atan2(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
            val hNext = atan2(pts[i + 1].x - pts[i].x, pts[i + 1].y - pts[i].y)
            maxDeg = max(maxDeg, Math.toDegrees(abs(shortAngle(hNext - hPrev))))
        }
        return maxDeg
    }

    private fun despike(pts: List<Vec2>): List<Vec2> {
        val n = pts.size
        if (n < 40) return pts
        var p = ArrayList(pts)
        val limit = Math.toRadians(SPIKE_TURN_DEG)
        repeat(24) {
            var fixed = 0
            val src = ArrayList(p)
            for (i in 2 until n - 2) {
                val hPrev = atan2(src[i].x - src[i - 1].x, src[i].y - src[i - 1].y)
                val hNext = atan2(src[i + 1].x - src[i].x, src[i + 1].y - src[i].y)
                if (abs(shortAngle(hNext - hPrev)) <= limit) continue
                fixed++
                // ±5점 가중 평균으로 스파이크만 눌러준다.
                var sx = 0.0
                var sy = 0.0
                var wsum = 0.0
                for (k in -5..5) {
                    val j = (i + k).coerceIn(1, n - 2)
                    val w = 1.0 - abs(k) * 0.12
                    sx += src[j].x * w
                    sy += src[j].y * w
                    wsum += w
                }
                p[i] = Vec2(sx / wsum, sy / wsum)
            }
            if (fixed == 0) return p
        }
        return p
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
