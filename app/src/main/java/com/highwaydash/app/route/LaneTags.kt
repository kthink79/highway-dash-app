package com.highwaydash.app.route

import kotlin.math.round

/**
 * v0.9.0: OSM `lanes` 태그 해석.
 *
 * 예전에는 반경 안의 **첫 way 하나**만 읽어, 나들목·측도(2차로)가 먼저 잡히면 실제 넓은
 * 본선(6~8차로)이 2~4차로로 그려졌다. 여기서는 응답의 모든 후보를 같은 기준으로 비교한다.
 *
 *  - `lanes` 가 없으면 `lanes:forward` + `lanes:backward` 를 더한다(편도 표기 도로).
 *  - 점수 = 차로 수 × [LANES_WEIGHT] − 중심선까지 거리/[DISTANCE_DIVISOR]m + 도로 등급 가점
 *    → 간선도로이면서 차로가 많고 가까운 way 를 고른다.
 *  - 상한 8차로(LanePlanner 가 다룰 수 있는 최대치).
 *
 * JSON 파싱과 분리된 순수 함수라 네트워크 없이 단위 테스트할 수 있다.
 */
object LaneTags {

    /** 차로 수 하나가 점수에 기여하는 비중. */
    const val LANES_WEIGHT = 2.2

    /** 중심선에서 26m 멀어질 때마다 차로 1개만큼 불리해진다. */
    const val DISTANCE_DIVISOR = 26.0

    /** 이 게임이 그릴 수 있는 최대 차로 수. */
    const val MAX_LANES = 8

    /** OSM 응답의 way 하나에서 읽은 후보. */
    data class Candidate(
        val lanes: Int,
        val distanceM: Double,
        val highway: String,
    ) {
        val score: Double
            get() = lanes * LANES_WEIGHT - distanceM / DISTANCE_DIVISOR + classBonus(highway)
    }

    /**
     * `lanes` / `lanes:forward` / `lanes:backward` 문자열에서 차로 수를 구한다.
     * 세미콜론·쉼표로 여러 값이 오면 가장 큰 값을 쓴다. 1~[MAX_LANES] 밖이면 null.
     */
    fun lanesFromTags(lanes: String?, forward: String?, backward: String?): Int? {
        var v = maxOfList(lanes)
        if (v == null) {
            val f = maxOfList(forward) ?: 0.0
            val b = maxOfList(backward) ?: 0.0
            if (f + b >= 1.0) v = f + b
        }
        val count = v?.let { round(it).toInt() } ?: return null
        return count.takeIf { it in 1..MAX_LANES }
    }

    /** 후보들 중 가장 그럴듯한 차로 수. 후보가 없으면 null. */
    fun choose(candidates: List<Candidate>): Int? =
        candidates.maxByOrNull { it.score }?.lanes

    /** 간선도로일수록 가점이 크다(같은 위치의 서비스도로·골목을 피한다). */
    fun classBonus(highway: String): Double = when (highway.trim().lowercase()) {
        "motorway", "motorway_link" -> 1.4
        "trunk", "trunk_link" -> 1.2
        "primary", "primary_link" -> 0.9
        "secondary", "secondary_link" -> 0.5
        "tertiary" -> 0.1
        "unclassified", "residential" -> -0.3
        else -> -0.5
    }

    private fun maxOfList(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        return raw.split(';', ',')
            .mapNotNull { it.trim().toDoubleOrNull() }
            .maxOrNull()
    }
}
