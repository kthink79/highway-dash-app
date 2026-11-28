package com.highwaydash.app.route

import kotlin.math.roundToInt

/** 차선 수 하나를 어디서 얻었는지. UI·로그에 그대로 쓴다. */
enum class LaneSource(val label: String) {
    OSM("OSM lanes 태그"),
    OSRM("OSRM 구간 추정"),
    OFFLINE("내장 구간 정보"),
    ESTIMATE("도로 등급 추정"),
}

/** 주행 거리 [s]에서의 차선 수. 실수인 이유는 테이퍼 구간의 중간값을 담기 위해서다. */
data class LaneSample(
    val s: Double,
    val lanes: Double,
    val source: LaneSource = LaneSource.ESTIMATE,
    val label: String = "",
)

/**
 * 차선이 바뀌는 지점. [s]를 중심으로 [taperM] 구간에 걸쳐 부드럽게 넓어지거나 좁아진다.
 */
data class LaneTransition(
    val s: Double,
    val fromLanes: Double,
    val toLanes: Double,
    val taperM: Double,
    val label: String = "",
) {
    val delta: Double get() = toLanes - fromLanes
    val narrows: Boolean get() = delta < -0.01
    val widens: Boolean get() = delta > 0.01

    /** 차선 감소 경고 표지판을 세울 위치(합류 시작 60m 전). */
    val signAtS: Double get() = (s - taperM / 2.0 - 60.0).coerceAtLeast(0.0)
}

/**
 * 코스 한 개의 실제 차선 프로파일.
 *
 * [keys]는 3m 간격으로 미리 계산해 둔 (s, 차선 수) 표다. 값 사이는 선형 보간하므로
 * 어느 지점에서든 연속적인 차선 수·도로 폭을 얻는다. 차선 수가 바뀌는 구간은
 * [LaneTransition] 목록으로도 남겨 경고 표지판·합류 화살표·HUD 안내에 쓴다.
 */
class LaneProfile(
    val length: Double,
    private val keys: List<LaneSample>,
    val laneWidthM: Double,
    val transitions: List<LaneTransition> = emptyList(),
    /** 이 프로파일을 만든 근거(OSM/OSRM/내장/추정). UI 배지에 쓴다. */
    val source: LaneSource = LaneSource.ESTIMATE,
) {
    val minLanes: Double get() = keys.minOfOrNull { it.lanes } ?: 2.0
    val maxLanes: Double get() = keys.maxOfOrNull { it.lanes } ?: 2.0

    /** [s] 위치의 차선 수. 표 범위 밖은 양 끝값으로 고정한다. */
    fun lanesAt(s: Double): Double {
        if (keys.isEmpty()) return 2.0
        val c = s.coerceIn(0.0, length)
        if (c <= keys.first().s) return keys.first().lanes
        if (c >= keys.last().s) return keys.last().lanes
        // 이진 탐색
        var lo = 0
        var hi = keys.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (keys[mid].s <= c) lo = mid else hi = mid
        }
        val a = keys[lo]
        val b = keys[lo + 1]
        val span = b.s - a.s
        if (span <= 1e-9) return b.lanes
        val t = ((c - a.s) / span).coerceIn(0.0, 1.0)
        return a.lanes + (b.lanes - a.lanes) * t
    }

    /** 도로 반폭(m). 차선 폭 × 차선 수 / 2. */
    fun halfWidthAt(s: Double): Double = lanesAt(s) * laneWidthM / 2.0

    /** 반올림한 차선 수(스폰·차선 인덱스용). */
    fun laneCountAt(s: Double): Int = lanesAt(s).roundToInt().coerceAtLeast(1)

    /** 차선 [lane] 중심의 좌우 오프셋(m). 왼쪽이 음수. */
    fun laneCenterAt(lane: Double, s: Double): Double {
        val half = halfWidthAt(s)
        return -half + laneWidthM * (lane + 0.5)
    }

    /** [s] 앞쪽 [ahead]m 안에서 만나는 첫 차선 변화. HUD 경고에 쓴다. */
    fun transitionNear(s: Double, ahead: Double = 120.0): LaneTransition? =
        transitions.firstOrNull { it.s + it.taperM / 2.0 >= s && it.s - it.taperM / 2.0 <= s + ahead }

    fun keySamples(): List<LaneSample> = keys

    companion object {
        /** 차선 변화가 전혀 없는 코스. */
        fun constant(lanes: Int, laneWidthM: Double, length: Double): LaneProfile {
            val v = lanes.coerceAtLeast(1).toDouble()
            return LaneProfile(
                length = length,
                keys = listOf(LaneSample(0.0, v), LaneSample(length.coerceAtLeast(1.0), v)),
                laneWidthM = laneWidthM,
                transitions = emptyList(),
                source = LaneSource.ESTIMATE,
            )
        }
    }
}

/**
 * 실제 차선 수 수집·보간 계획기.
 *
 * 1) OSM `lanes` 태그로 얻은 표본(가장 정확)을 우선한다.
 * 2) 태그가 없는 구간은 OSRM 구간 속도로 만든 추정 표본을 쓴다.
 * 3) 둘 다 없으면 도로 등급 + 지형(교량·IC·도심)으로 현실적인 변화를 합성한다.
 * 4) 모든 변화는 [TAPER_M] 구간 smoothstep으로 이어 붙여 폭이 갑자기 바뀌지 않게 한다.
 */
object LanePlanner {

    /** 차선 변화 테이퍼 길이. 고속도로 합류부의 실제 전이 길이와 비슷한 55m. */
    const val TAPER_M = 55.0

    private const val SAMPLE_STEP = 3.0

    fun smoothstep(t: Double): Double {
        val x = t.coerceIn(0.0, 1.0)
        return x * x * (3.0 - 2.0 * x)
    }

    /**
     * @param samples 차선 표본. s는 이미 게임 트랙 기준 거리(m)여야 한다(순서 무관).
     */
    fun build(
        length: Double,
        baseLanes: Int,
        laneWidthM: Double,
        samples: List<LaneSample>,
        scenery: SceneryProfile? = null,
    ): LaneProfile {
        val len = length.coerceAtLeast(1.0)
        val base = baseLanes.coerceIn(1, 8).toDouble()
        val normalized = normalize(len, base, samples)
        val source = normalized.maxByOrNull { priority(it.source) }?.source ?: LaneSource.ESTIMATE
        val transitions = transitionsOf(normalized)
        val keys = render(len, normalized, transitions)
        return LaneProfile(
            length = len,
            keys = keys,
            laneWidthM = laneWidthM,
            transitions = transitions,
            source = source,
        )
    }

    /** 지형만 보고 차선 변화를 합성한 프로파일(내장 코스·OSM 정보 없음). */
    fun synthesize(
        length: Double,
        baseLanes: Int,
        laneWidthM: Double,
        scenery: SceneryProfile? = null,
    ): LaneProfile = build(length, baseLanes, laneWidthM, synthesizeSamples(length, baseLanes, scenery), scenery)

    fun synthesizeSamples(
        length: Double,
        baseLanes: Int,
        scenery: SceneryProfile? = null,
    ): List<LaneSample> {
        val base = baseLanes.coerceIn(1, 8).toDouble()
        val out = ArrayList<LaneSample>()
        out.add(LaneSample(0.0, base, LaneSource.ESTIMATE, "출발"))
        if (length < 900.0) return out

        // 교량은 차로가 한 개 줄어드는 경우가 많다(갓길·보도 없음).
        scenery?.bridges?.firstOrNull { it.length > 260.0 }?.let { b ->
            if (base > 2.5) {
                out.add(LaneSample((b.fromS - 150.0).coerceAtLeast(60.0), base - 1, LaneSource.ESTIMATE, "교량 진입"))
                out.add(LaneSample((b.toS + 150.0).coerceAtMost(length - 60.0), base, LaneSource.ESTIMATE, "교량 통과"))
            }
        }

        // IC·분기 지명 근처: 합류 차로가 붙었다가 빠진다.
        val ics = scenery?.labels
            ?.filter { it.s > length * 0.10 && it.s < length * 0.90 }
            ?.sortedBy { it.s }
            ?.take(2)
            ?: emptyList()
        for ((i, l) in ics.withIndex()) {
            val up = (base + 1).coerceAtMost(7.0)
            val mergeStart = (l.s - 300.0).coerceAtLeast(90.0)
            val mergeEnd = (l.s + 850.0).coerceAtMost(length - 90.0)
            if (mergeEnd - mergeStart > 500.0) {
                out.add(LaneSample(mergeStart, up, LaneSource.ESTIMATE, "${l.text} 합류"))
                out.add(LaneSample(mergeEnd, base, LaneSource.ESTIMATE, "합류 종료"))
            }
            // 도심/산악 구간 교차로에서 한 차로 줄어드는 구간
            if (i == 0 && base > 2.5) {
                val cut = (l.s + 1400.0).coerceAtMost(length - 200.0)
                val back = (cut + 1200.0).coerceAtMost(length - 80.0)
                if (cut > length * 0.3 && back - cut > 600.0) {
                    out.add(LaneSample(cut, base - 1, LaneSource.ESTIMATE, "차로 축소"))
                    out.add(LaneSample(back, base, LaneSource.ESTIMATE, "차로 회복"))
                }
            }
        }

        // 지형 단서가 전혀 없는 긴 코스: 중반에 한 번 넓어졌다 좁아진다.
        if (out.size == 1 && length > 3000.0) {
            out.add(LaneSample(length * 0.30, (base + 1).coerceAtMost(7.0), LaneSource.ESTIMATE, "차로 추가"))
            out.add(LaneSample(length * 0.62, base, LaneSource.ESTIMATE, "차로 축소"))
        }

        return out.sortedBy { it.s }
    }

    // ------------------------------------------------------------------ 내부

    private fun priority(s: LaneSource): Int = when (s) {
        LaneSource.OSM -> 4
        LaneSource.OFFLINE -> 3
        LaneSource.OSRM -> 2
        LaneSource.ESTIMATE -> 1
    }

    /**
     * 표본을 정리한다. 0과 끝점을 채우고, 중복 s는 우선순위가 높은 쪽을 남기며,
     * 차선 수는 1~8 범위로 자른다. 표본 사이가 너무 벌어져 있으면(>2.5km) 중간을
     * 완만하게 보간해 두어 차선 수가 장거리에서 계단처럼 바뀌지 않게 한다.
     */
    private fun normalize(length: Double, base: Double, raw: List<LaneSample>): List<LaneSample> {
        val cleaned = raw
            .filter { it.s.isFinite() && it.lanes.isFinite() }
            .map { it.copy(s = it.s.coerceIn(0.0, length), lanes = it.lanes.coerceIn(1.0, 8.0)) }
            .sortedWith(compareBy({ it.s }, { -priority(it.source) }))
            .fold(ArrayList<LaneSample>()) { acc, sample ->
                val prev = acc.lastOrNull()
                if (prev != null && kotlin.math.abs(prev.s - sample.s) < 1.0) {
                    if (priority(sample.source) > priority(prev.source)) acc[acc.size - 1] = sample
                } else {
                    acc.add(sample)
                }
                acc
            }

        if (cleaned.isEmpty()) return listOf(LaneSample(0.0, base), LaneSample(length, base))
        val out = ArrayList<LaneSample>(cleaned.size + 2)
        if (cleaned.first().s > 1.0) out.add(LaneSample(0.0, cleaned.first().lanes, cleaned.first().source))
        out.addAll(cleaned)
        if (out.last().s < length - 1.0) out.add(LaneSample(length, out.last().lanes, out.last().source))
        return out
    }

    private fun transitionsOf(samples: List<LaneSample>): List<LaneTransition> {
        val out = ArrayList<LaneTransition>()
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            if (kotlin.math.abs(b.lanes - a.lanes) < 0.25) continue
            // 전이는 새 차선 수가 시작되는 표본 위치(b.s)를 중심으로 잡는다.
            // 두 전이가 가까우면 서로 겹치지 않도록 테이퍼를 줄인다.
            val gap = (b.s - a.s).coerceAtLeast(1.0)
            val prevEnd = out.lastOrNull()?.let { it.s + it.taperM / 2.0 } ?: 0.0
            val room = (b.s - gap / 2.0 - prevEnd).coerceAtLeast(0.0)
            val taper = TAPER_M.coerceAtMost(gap * 0.8).coerceAtMost(room * 2.0 + 1.0)
            out.add(
                LaneTransition(
                    s = b.s,
                    fromLanes = a.lanes,
                    toLanes = b.lanes,
                    taperM = taper.coerceAtLeast(12.0),
                    label = b.label.ifBlank { if (b.lanes > a.lanes) "차로 추가" else "차로 감소" },
                )
            )
        }
        return out
    }

    /** 표본 -> 3m 간격 키. 각 전이 구간은 smoothstep으로 이어 붙인다. */
    private fun render(
        length: Double,
        samples: List<LaneSample>,
        transitions: List<LaneTransition>,
    ): List<LaneSample> {
        val n = (length / SAMPLE_STEP).toInt().coerceAtLeast(1)
        val out = ArrayList<LaneSample>(n + 2)
        out.add(LaneSample(0.0, laneAtWithTransitions(samples, transitions, 0.0)))
        for (i in 1..n) {
            val s = i * SAMPLE_STEP
            out.add(LaneSample(s, laneAtWithTransitions(samples, transitions, s)))
        }
        if (out.last().s < length - 1e-6) {
            out.add(LaneSample(length, laneAtWithTransitions(samples, transitions, length)))
        }
        return out
    }

    /** 전이 목록을 순서대로 적용해 [s]의 차선 수를 구한다. */
    private fun laneAtWithTransitions(
        samples: List<LaneSample>,
        transitions: List<LaneTransition>,
        s: Double,
    ): Double {
        var v = samples.first().lanes
        for (t in transitions) {
            val half = t.taperM / 2.0
            when {
                s >= t.s + half -> v = t.toLanes
                s > t.s - half -> {
                    val u = smoothstep((s - (t.s - half)) / t.taperM)
                    return (t.fromLanes + (t.toLanes - t.fromLanes) * u).coerceIn(1.0, 8.0)
                }
                else -> return v.coerceIn(1.0, 8.0)
            }
        }
        return v.coerceIn(1.0, 8.0)
    }
}
