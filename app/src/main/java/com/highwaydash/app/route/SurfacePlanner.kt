package com.highwaydash.app.route

/**
 * v0.7.0: OSM `surface` 표본 -> 코스 구간([SurfaceSpan]) 변환기.
 *
 * OSM 태그는 "이 지점의 노면"만 알려 주므로, 표본 사이를 그 표본의 노면으로 채워
 * 구간을 만든다. 포장 구간은 기본값이므로 저장하지 않고 비포장 구간만 남긴다.
 */
object SurfacePlanner {

    /**
     * @param length 코스 길이(m)
     * @param samples 경로 거리 s 기준 노면 표본(정렬돼 있지 않아도 된다)
     * @param minLength 이보다 짧은 비포장 조각은 무시한다(태그 한두 개로 화면이 깜박이지 않게)
     * @param mergeGap 같은 노면 구간 사이의 짧은 포장 틈은 이어 붙인다
     */
    fun spans(
        length: Double,
        samples: List<SurfaceSample>,
        minLength: Double = 80.0,
        mergeGap: Double = 120.0,
    ): List<SurfaceSpan> {
        if (length <= 0.0) return emptyList()
        val sorted = samples
            .filter { it.s.isFinite() }
            .map { it.copy(s = it.s.coerceIn(0.0, length)) }
            .sortedBy { it.s }
        if (sorted.isEmpty()) return emptyList()

        val raw = ArrayList<SurfaceSpan>()
        for (i in sorted.indices) {
            val from = sorted[i].s
            val to = if (i == sorted.size - 1) length else sorted[i + 1].s
            if (to - from < 0.5) continue
            raw.add(SurfaceSpan(from, to, sorted[i].surface))
        }
        // 같은 노면이 이어지면 합친다.
        val merged = ArrayList<SurfaceSpan>()
        for (span in raw) {
            val last = merged.lastOrNull()
            if (last != null && last.surface == span.surface) {
                merged[merged.size - 1] = last.copy(toS = span.toS)
            } else {
                merged.add(span)
            }
        }
        val unpaved = merged.filter { it.surface.unpaved }
        if (unpaved.isEmpty()) return emptyList()

        // 짧은 비포장 조각은 버리고, 짧은 포장 틈으로 갈린 같은 노면은 이어 붙인다.
        val kept = ArrayList<SurfaceSpan>()
        for (span in unpaved) {
            if (span.length < minLength) continue
            val last = kept.lastOrNull()
            if (last != null && last.surface == span.surface && span.fromS - last.toS <= mergeGap) {
                kept[kept.size - 1] = last.copy(toS = span.toS)
            } else {
                kept.add(span)
            }
        }
        return kept
    }
}
