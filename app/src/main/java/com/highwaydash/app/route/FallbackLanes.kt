package com.highwaydash.app.route

/**
 * 내장(오프라인) 구간의 차선 변화 스크립트.
 *
 * 실제 OSM `lanes` 태그를 받아올 수 없을 때도 고속도로 IC 합류·교량 축소·터널 구간처럼
 * 차선이 넓어지고 좁아지는 구간이 게임에 나오도록, 12개 내장 구간의 성격에 맞춰
 * 차선 수를 미리 적어 둔다. at은 구간 전체 거리 대비 비율(0~1)이다.
 */
object FallbackLanes {

    private data class Raw(val at: Double, val lanes: Int, val label: String)

    private val table: Map<String, List<Raw>> = mapOf(
        "gangnam-pangyo" to listOf(
            Raw(0.00, 4, "강남역 출발"),
            Raw(0.06, 5, "양재 IC 합류"),
            Raw(0.16, 6, "경부고속도로 본선"),
            Raw(0.43, 5, "청계산 구간"),
            Raw(0.66, 4, "차로 축소"),
            Raw(0.86, 5, "판교 IC 진입"),
        ),
        "pangyo-suwon" to listOf(
            Raw(0.00, 3, "판교 출발"),
            Raw(0.22, 4, "광교 IC 합류"),
            Raw(0.55, 3, "국도 구간"),
            Raw(0.80, 4, "수원 진입"),
        ),
        "jamsil-misa" to listOf(
            Raw(0.00, 4, "잠실 출발"),
            Raw(0.18, 5, "잠실대교 진입"),
            Raw(0.30, 3, "교량 차로 축소"),
            Raw(0.52, 4, "강변북로 합류"),
            Raw(0.78, 3, "미사 진입"),
        ),
        "songdo-siheung" to listOf(
            Raw(0.00, 3, "송도 출발"),
            Raw(0.16, 4, "인천대교 진입"),
            Raw(0.28, 2, "교량 차로 축소"),
            Raw(0.52, 3, "시화호 구간"),
            Raw(0.82, 4, "시흥 진입"),
        ),
        "cheonan-onyang" to listOf(
            Raw(0.00, 4, "천안 출발"),
            Raw(0.20, 5, "천안 IC 합류"),
            Raw(0.38, 4, "터널 진입"),
            Raw(0.50, 3, "터널 내 차로 축소"),
            Raw(0.72, 4, "온양 진입"),
        ),
        "daejeon-sejong" to listOf(
            Raw(0.00, 4, "대전 출발"),
            Raw(0.24, 5, "갑천 합류"),
            Raw(0.52, 3, "도심 차로 축소"),
            Raw(0.80, 4, "세종 진입"),
        ),
        "seomyeon-gimhae" to listOf(
            Raw(0.00, 3, "서면 출발"),
            Raw(0.26, 4, "낙동강 진입"),
            Raw(0.34, 2, "교량 차로 축소"),
            Raw(0.62, 3, "김해 방면"),
        ),
        "dongseongno-gyeongsan" to listOf(
            Raw(0.00, 3, "동성로 출발"),
            Raw(0.28, 2, "팔공산 진입"),
            Raw(0.38, 3, "터널 통과"),
            Raw(0.74, 2, "경산 진입"),
        ),
        "gwangju-damyang" to listOf(
            Raw(0.00, 3, "광주 출발"),
            Raw(0.32, 2, "무등산 구간"),
            Raw(0.62, 3, "터널 통과"),
            Raw(0.86, 2, "담양 진입"),
        ),
        "seoulstation-gwangmyeong" to listOf(
            Raw(0.00, 4, "서울역 출발"),
            Raw(0.30, 5, "한강 합류"),
            Raw(0.58, 3, "산업단지 구간"),
            Raw(0.84, 4, "광명역 진입"),
        ),
        "suwon-osan" to listOf(
            Raw(0.00, 3, "수원역 출발"),
            Raw(0.34, 4, "평야 구간"),
            Raw(0.72, 3, "오산 진입"),
        ),
        "bucheon-gimpo" to listOf(
            Raw(0.00, 4, "부천 출발"),
            Raw(0.28, 3, "굴포천 구간"),
            Raw(0.56, 4, "김포공항 진입"),
            Raw(0.84, 3, "공항 배후도로"),
        ),
    )

    /** 구간의 차선 표본. s는 경로 거리(m) 기준이다(TrackBuilder가 트랙 길이에 맞춰 축척). */
    fun samplesFor(segmentId: String, lengthMeters: Double): List<LaneSample> {
        val id = segmentId.substringBefore('#')
        val rows = table[id] ?: return emptyList()
        val len = lengthMeters.coerceAtLeast(1.0)
        return rows.map {
            LaneSample(
                s = (it.at * len).coerceIn(0.0, len),
                lanes = it.lanes.toDouble(),
                source = LaneSource.OFFLINE,
                label = it.label,
            )
        }
    }

    fun hasScript(segmentId: String): Boolean = table.containsKey(segmentId.substringBefore('#'))
}
