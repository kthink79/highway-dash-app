package com.highwaydash.app.route

import com.highwaydash.app.core.GeoPoint

/** 경로를 어디서 얻었는지. 화면에 그대로 표시된다. */
enum class RouteSource(val label: String) {
    LIVE("실시간 경로"),
    OFFLINE("내장 경로"),
}

/** 도로 등급. 이동속도 어노테이션(OSRM)으로 추정한다. */
enum class RoadClass(val label: String, val lanes: Int, val laneWidthM: Double) {
    EXPRESSWAY("고속도로", 4, 3.6),
    MOTORWAY("자동차전용도로", 3, 3.5),
    NATIONAL("국도·지방도", 2, 3.4),
    CITY("도심 간선도로", 2, 3.1);

    companion object {
        fun fromSpeed(meanSpeedKmh: Double): RoadClass = when {
            meanSpeedKmh >= 70.0 -> EXPRESSWAY
            meanSpeedKmh >= 56.0 -> MOTORWAY
            meanSpeedKmh >= 40.0 -> NATIONAL
            else -> CITY
        }
    }
}

/** 지명(출발지·도착지). */
data class Place(
    val name: String,
    val lat: Double,
    val lon: Double,
    val detail: String = "",
) {
    val point: GeoPoint get() = GeoPoint(lat, lon)
}

/** OSRM 등에서 받아온 원본 경로. 게임 트랙으로 변환하기 전 상태. */
data class RouteGeometry(
    val id: String,
    val label: String,
    val fromName: String,
    val toName: String,
    val points: List<GeoPoint>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val meanSpeedKmh: Double,
    val source: RouteSource,
    /**
     * v0.3.0: 구간별 실제 차선 수 표본. s는 경로 시작점에서의 거리(m).
     * OSM `lanes` 태그(가장 정확)와 OSRM 구간 속도 추정을 합친 값이며,
     * 비어 있으면 TrackBuilder가 도로 등급·지형으로 합성한다.
     */
    val laneSamples: List<LaneSample> = emptyList(),
)

/** 한 구간의 코스 1·2·3 묶음. */
data class CourseSet(
    val fromName: String,
    val toName: String,
    val courses: List<Track>,
    val source: RouteSource,
    val note: String = "",
)
