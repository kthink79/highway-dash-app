package com.highwaydash.app.route

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 도로 주변 풍경(지형) 종류. 코스 경로가 지나는 지역 특성을 그대로 배경에 반영한다.
 * v0.2.0: 도심 스카이라인·산악 능선·강/해안 수면·교량·터널·산림·평야를 구간별로 나눈다.
 */
enum class SceneryKind(val label: String, val icon: String) {
    CITY_CORE("도심 스카이라인", "🏙"),
    CITY_EDGE("도시 외곽", "🏘"),
    INDUSTRIAL("산업단지", "🏭"),
    FOREST("산림", "🌲"),
    MOUNTAIN("산악 능선", "⛰"),
    RIVER("강변", "🏞"),
    COAST("해안", "🌊"),
    BRIDGE("교량", "🌉"),
    PLAIN("평야", "🌾"),
}

/** 주행 거리 [fromS, toS] 구간의 지형. waterSide: 0 없음, +1 오른쪽 물, -1 왼쪽 물. */
data class SceneryZone(
    val fromS: Double,
    val toS: Double,
    val kind: SceneryKind,
    val seed: Int,
    val waterSide: Int = 0,
) {
    val length: Double get() = (toS - fromS).coerceAtLeast(0.0)
}

/** 교량·터널·방음벽처럼 도로 자체가 달라지는 구간. */
data class ScenerySpan(val fromS: Double, val toS: Double, val label: String = "") {
    val length: Double get() = (toS - fromS).coerceAtLeast(0.0)
}

/** 내비 미니맵에 표시할 지명·시설. */
data class SceneryLabel(val s: Double, val text: String, val icon: String = "")

/**
 * 코스 하나의 지형 프로파일. [zones]는 0~length를 빈틈없이 덮는다.
 * 렌더러는 이 값으로 원경 스카이라인·능선·수면·터널·교량·가로수·가로등을 고른다.
 */
class SceneryProfile(
    val zones: List<SceneryZone>,
    val bridges: List<ScenerySpan>,
    val tunnels: List<ScenerySpan>,
    val barriers: List<ScenerySpan>,
    val labels: List<SceneryLabel>,
    val length: Double,
) {
    fun zoneAt(s: Double): SceneryZone {
        if (zones.isEmpty()) return SceneryZone(0.0, length, SceneryKind.PLAIN, 1)
        val c = s.coerceIn(0.0, length)
        var cur = zones.first()
        for (z in zones) {
            if (c >= z.fromS) cur = z else break
        }
        return cur
    }

    /**
     * [kind] 지형이 [s]에서 얼마나 강하게 보이는지 0~1. 경계에서 부드럽게 섞이도록
     * 양 끝 [ramp]m 구간을 선형으로 깎는다.
     */
    fun weightAt(s: Double, kind: SceneryKind, ramp: Double = 90.0): Double {
        var best = 0.0
        for (z in zones) {
            if (z.kind != kind) continue
            val d = min(s - z.fromS, z.toS - s)
            if (d <= 0.0) continue
            val w = (d / ramp).coerceIn(0.0, 1.0)
            if (w > best) best = w
        }
        return best
    }

    /** 여러 종류를 합친 가중치(도심·외곽처럼 함께 그리는 계열용). */
    fun weightAny(s: Double, vararg kinds: SceneryKind, ramp: Double = 90.0): Double =
        kinds.maxOf { weightAt(s, it, ramp) }

    fun waterSideAt(s: Double): Int = zoneAt(s).waterSide

    private fun spanAt(s: Double, spans: List<ScenerySpan>): ScenerySpan? =
        spans.firstOrNull { s >= it.fromS && s <= it.toS }

    fun bridgeAt(s: Double): ScenerySpan? = spanAt(s, bridges)
    fun tunnelAt(s: Double): ScenerySpan? = spanAt(s, tunnels)
    fun barrierAt(s: Double): ScenerySpan? = spanAt(s, barriers)

    /** [s] 앞쪽(최대 [maxAhead]m)에서 가장 가까운 지명. */
    fun nextLabel(s: Double, maxAhead: Double = 3000.0): SceneryLabel? =
        labels.filter { it.s > s + 1.0 && it.s - s <= maxAhead }.minByOrNull { it.s }

    /** [s]의 지명(없으면 출발·도착 이름). */
    fun labelTextAt(s: Double): String = zoneAt(s).kind.label
}

/**
 * 지형 결정용 결정론적 해시. 같은 (a,b)는 언제나 같은 0~1 값을 준다.
 * 건물 높이·나무 위치·눈송이 위상처럼 매 프레임 다시 계산하는 값에 쓴다(난수 객체 없이).
 */
object SceneryHash {
    fun unit(a: Int, b: Int = 0): Double {
        var h = a * 374761393 + b * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        val v = (h xor (h ushr 16)) and 0x7fffffff
        return v / 2147483647.0
    }

    /** -1~1. */
    fun signed(a: Int, b: Int = 0): Double = unit(a, b) * 2.0 - 1.0

    /** 능선 높이(0~1). 방위각(라디안)에 대해 매끄럽게 이어지는 여러 사인 합. */
    fun ridge(angle: Double, seed: Double): Double {
        val v = 0.52 +
            0.26 * sin(angle * 3.1 + seed) +
            0.14 * sin(angle * 7.3 + seed * 1.7) +
            0.08 * sin(angle * 15.7 + seed * 2.9)
        return v.coerceIn(0.0, 1.0)
    }
}

/**
 * 코스별 지형 스크립트 -> [SceneryProfile] 생성기.
 *
 * 내장 12개 구간은 실제 지역 성격(도심·한강·산악·해안 등)을 반영한 표를 쓰고,
 * 그 밖의 경로(실시간 OSRM 등)는 곡률·평균속도로 지형을 추정한다.
 */
object SceneryPlanner {

    private class Script(
        val zones: List<Pair<SceneryKind, Double>>,
        val tunnels: List<Pair<Double, Double>> = emptyList(),
        val labels: List<Pair<Double, String>> = emptyList(),
        val waterSide: Int = 1,
    )

    private fun script(
        vararg zones: Pair<SceneryKind, Double>,
        tunnels: List<Pair<Double, Double>> = emptyList(),
        labels: List<Pair<Double, String>> = emptyList(),
        waterSide: Int = 1,
    ) = Script(zones.toList(), tunnels, labels, waterSide)

    private val table: Map<String, Script> = mapOf(
        "gangnam-pangyo" to script(
            SceneryKind.CITY_CORE to 0.17,
            SceneryKind.RIVER to 0.05,
            SceneryKind.CITY_CORE to 0.10,
            SceneryKind.FOREST to 0.18,
            SceneryKind.MOUNTAIN to 0.06,
            SceneryKind.CITY_EDGE to 0.14,
            SceneryKind.FOREST to 0.12,
            SceneryKind.PLAIN to 0.08,
            SceneryKind.CITY_CORE to 0.10,
            labels = listOf(0.16 to "양재 IC", 0.56 to "청계산", 0.93 to "판교 IC"),
        ),
        "pangyo-suwon" to script(
            SceneryKind.CITY_CORE to 0.12,
            SceneryKind.CITY_EDGE to 0.20,
            SceneryKind.FOREST to 0.22,
            SceneryKind.MOUNTAIN to 0.10,
            SceneryKind.PLAIN to 0.20,
            SceneryKind.CITY_EDGE to 0.16,
            labels = listOf(0.08 to "판교 IC", 0.52 to "광교산", 0.95 to "수원역"),
            waterSide = -1,
        ),
        "jamsil-misa" to script(
            SceneryKind.CITY_CORE to 0.22,
            SceneryKind.BRIDGE to 0.10,
            SceneryKind.RIVER to 0.10,
            SceneryKind.CITY_EDGE to 0.22,
            SceneryKind.PLAIN to 0.20,
            SceneryKind.CITY_EDGE to 0.16,
            labels = listOf(0.05 to "잠실", 0.28 to "한강", 0.96 to "하남 미사"),
        ),
        "songdo-siheung" to script(
            SceneryKind.COAST to 0.18,
            SceneryKind.BRIDGE to 0.16,
            SceneryKind.COAST to 0.10,
            SceneryKind.INDUSTRIAL to 0.20,
            SceneryKind.PLAIN to 0.20,
            SceneryKind.CITY_EDGE to 0.16,
            labels = listOf(0.06 to "송도", 0.28 to "인천대교", 0.56 to "시화호", 0.94 to "시흥"),
        ),
        "cheonan-onyang" to script(
            SceneryKind.PLAIN to 0.22,
            SceneryKind.FOREST to 0.20,
            SceneryKind.MOUNTAIN to 0.14,
            SceneryKind.PLAIN to 0.18,
            SceneryKind.CITY_EDGE to 0.14,
            SceneryKind.PLAIN to 0.12,
            tunnels = listOf(0.40 to 0.47),
            labels = listOf(0.06 to "천안역", 0.44 to "천안터널", 0.93 to "온양온천"),
            waterSide = 1,
        ),
        "daejeon-sejong" to script(
            SceneryKind.CITY_CORE to 0.22,
            SceneryKind.BRIDGE to 0.08,
            SceneryKind.PLAIN to 0.22,
            SceneryKind.FOREST to 0.18,
            SceneryKind.PLAIN to 0.14,
            SceneryKind.CITY_CORE to 0.16,
            labels = listOf(0.06 to "대전시청", 0.27 to "갑천", 0.93 to "세종청사"),
            waterSide = -1,
        ),
        "seomyeon-gimhae" to script(
            SceneryKind.CITY_CORE to 0.24,
            SceneryKind.BRIDGE to 0.10,
            SceneryKind.PLAIN to 0.24,
            SceneryKind.INDUSTRIAL to 0.16,
            SceneryKind.CITY_EDGE to 0.26,
            labels = listOf(0.05 to "서면", 0.30 to "낙동강", 0.93 to "김해공항"),
        ),
        "dongseongno-gyeongsan" to script(
            SceneryKind.CITY_CORE to 0.22,
            SceneryKind.CITY_EDGE to 0.20,
            SceneryKind.MOUNTAIN to 0.16,
            SceneryKind.FOREST to 0.18,
            SceneryKind.PLAIN to 0.24,
            tunnels = listOf(0.30 to 0.36),
            labels = listOf(0.05 to "동성로", 0.34 to "팔공산터널", 0.94 to "경산"),
            waterSide = -1,
        ),
        "gwangju-damyang" to script(
            SceneryKind.CITY_EDGE to 0.20,
            SceneryKind.PLAIN to 0.24,
            SceneryKind.FOREST to 0.22,
            SceneryKind.MOUNTAIN to 0.18,
            SceneryKind.PLAIN to 0.16,
            tunnels = listOf(0.58 to 0.64),
            labels = listOf(0.05 to "광주시청", 0.50 to "무등산", 0.61 to "담양터널", 0.93 to "담양"),
        ),
        "seoulstation-gwangmyeong" to script(
            SceneryKind.CITY_CORE to 0.30,
            SceneryKind.BRIDGE to 0.10,
            SceneryKind.INDUSTRIAL to 0.18,
            SceneryKind.CITY_EDGE to 0.22,
            SceneryKind.CITY_CORE to 0.20,
            labels = listOf(0.05 to "서울역", 0.35 to "한강", 0.93 to "광명역"),
        ),
        "suwon-osan" to script(
            SceneryKind.CITY_EDGE to 0.22,
            SceneryKind.PLAIN to 0.30,
            SceneryKind.FOREST to 0.18,
            SceneryKind.PLAIN to 0.16,
            SceneryKind.CITY_EDGE to 0.14,
            labels = listOf(0.06 to "수원역", 0.93 to "오산"),
            waterSide = 1,
        ),
        "bucheon-gimpo" to script(
            SceneryKind.CITY_CORE to 0.24,
            SceneryKind.INDUSTRIAL to 0.22,
            SceneryKind.PLAIN to 0.20,
            SceneryKind.BRIDGE to 0.08,
            SceneryKind.CITY_EDGE to 0.26,
            labels = listOf(0.06 to "부천", 0.50 to "굴포천", 0.93 to "김포공항"),
            waterSide = -1,
        ),
    )

    /**
     * 코스 하나의 지형을 만든다. [segmentId]는 "gangnam-pangyo#2"처럼 코스 번호가 붙어 있어도 된다.
     */
    fun build(
        segmentId: String,
        fromName: String,
        toName: String,
        length: Double,
        meanSpeedKmh: Double,
        lanes: Int,
        points: List<TrackPoint>,
    ): SceneryProfile {
        val id = segmentId.substringBefore('#')
        val sc = table[id]
        return if (sc != null && length > 200.0) fromScript(sc, length, fromName, toName, lanes)
        else generic(id, fromName, toName, length, meanSpeedKmh, lanes, points)
    }

    private fun fromScript(
        sc: Script,
        length: Double,
        fromName: String,
        toName: String,
        lanes: Int,
    ): SceneryProfile {
        val zones = ArrayList<SceneryZone>(sc.zones.size)
        var cursor = 0.0
        sc.zones.forEachIndexed { i, (kind, frac) ->
            val span = length * frac
            val to = if (i == sc.zones.size - 1) length else cursor + span
            val waterSide = when (kind) {
                SceneryKind.RIVER, SceneryKind.COAST -> sc.waterSide
                SceneryKind.BRIDGE -> 2 // 양쪽
                else -> 0
            }
            zones.add(
                SceneryZone(
                    fromS = cursor,
                    toS = to,
                    kind = kind,
                    seed = 11 + i * 37 + (kind.ordinal * 5),
                    waterSide = waterSide,
                )
            )
            cursor = to
        }
        val bridges = zones.filter { it.kind == SceneryKind.BRIDGE }
            .map { ScenerySpan(it.fromS, it.toS, "교량") }
        val tunnels = sc.tunnels.map { (a, b) ->
            ScenerySpan(length * a, length * b, "터널")
        }
        val labels = ArrayList<SceneryLabel>()
        labels.add(SceneryLabel(0.0, fromName))
        sc.labels.forEach { (f, text) ->
            labels.add(SceneryLabel(length * f, text))
        }
        labels.add(SceneryLabel(length, toName))
        val barriers = autoBarriers(zones, lanes)
        return SceneryProfile(
            zones = zones,
            bridges = bridges,
            tunnels = tunnels,
            barriers = barriers,
            labels = labels.sortedBy { it.s },
            length = length,
        )
    }

    /** 고속도로·자동차전용도로의 도심 구간에는 방음벽이 늘어선 것으로 본다. */
    private fun autoBarriers(zones: List<SceneryZone>, lanes: Int): List<ScenerySpan> {
        if (lanes < 3) return emptyList()
        val out = ArrayList<ScenerySpan>()
        for (z in zones) {
            if (z.kind != SceneryKind.CITY_CORE && z.kind != SceneryKind.CITY_EDGE) continue
            if (z.length < 400.0) continue
            out.add(ScenerySpan(z.fromS + z.length * 0.18, z.toS - z.length * 0.18, "방음벽"))
        }
        return out
    }

    /** 실시간 경로 등 표에 없는 코스: 곡률·속도로 지형을 추정한다. */
    private fun generic(
        id: String,
        fromName: String,
        toName: String,
        length: Double,
        meanSpeedKmh: Double,
        lanes: Int,
        points: List<TrackPoint>,
    ): SceneryProfile {
        val n = points.size.coerceAtLeast(2)
        val chunks = 6
        val zones = ArrayList<SceneryZone>(chunks)
        // 구간별 평균 곡률로 산악/도심/평야를 나눈다.
        for (c in 0 until chunks) {
            val i0 = n * c / chunks
            val i1 = min(n - 1, n * (c + 1) / chunks)
            var turn = 0.0
            var cnt = 0
            for (i in max(1, i0 + 1)..i1) {
                turn += abs(points[i].curvature)
                cnt++
            }
            val k = if (cnt > 0) turn / cnt else 0.0
            val a = length * c / chunks
            val b = if (c == chunks - 1) length else length * (c + 1) / chunks
            val kind = when {
                turnPerChunk(points, i0, i1) > 160.0 && k > 0.004 -> SceneryKind.MOUNTAIN
                k > 0.0025 -> SceneryKind.FOREST
                meanSpeedKmh >= 70.0 && c % 3 == 0 -> SceneryKind.CITY_CORE
                meanSpeedKmh >= 55.0 -> SceneryKind.PLAIN
                else -> SceneryKind.CITY_EDGE
            }
            zones.add(
                SceneryZone(
                    fromS = a,
                    toS = b,
                    kind = kind,
                    seed = 5 + c * 29 + abs(id.hashCode() % 97),
                    waterSide = if (kind == SceneryKind.FOREST && c % 2 == 0) -1 else 0,
                )
            )
        }
        val labels = listOf(
            SceneryLabel(0.0, fromName),
            SceneryLabel(length, toName),
        )
        return SceneryProfile(
            zones = zones,
            bridges = emptyList(),
            tunnels = emptyList(),
            barriers = autoBarriers(zones, lanes),
            labels = labels,
            length = length,
        )
    }

    private fun turnPerChunk(points: List<TrackPoint>, i0: Int, i1: Int): Double {
        if (i1 <= i0) return 0.0
        var deg = 0.0
        for (i in (i0 + 1)..i1) {
            var d = points[i].heading - points[i - 1].heading
            while (d > PI) d -= 2 * PI
            while (d < -PI) d += 2 * PI
            deg += abs(d) * 180.0 / PI
        }
        val meters = (points[i1].s - points[i0].s).coerceAtLeast(1.0)
        return deg / (meters / 1000.0)
    }

    /** 테스트·미리보기용: 구간 표에 있는 id 목록. */
    fun scriptedIds(): List<String> = table.keys.sorted()
}
