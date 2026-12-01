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

/**
 * v0.7.0: 노면 종류. OSM `surface` 태그에서 온다.
 *
 * 비포장 구간은 접지력([grip])과 낼 수 있는 최고 속도([speedFactor])가 함께 떨어지고,
 * 화면에서는 차선이 사라지고 흙먼지가 날린다.
 */
enum class RoadSurface(val label: String, val icon: String, val grip: Double, val speedFactor: Double) {
    PAVED("포장", "⬛", 1.0, 1.0),
    GRAVEL("자갈길", "🪨", 0.82, 0.70),
    DIRT("비포장 흙길", "🟤", 0.86, 0.76),
    SAND("모래길", "🏖", 0.68, 0.52);

    val unpaved: Boolean get() = this != PAVED

    companion object {
        /**
         * OSM surface 값 -> 노면. 태그가 없거나(null) 포장 값이면 PAVED.
         * 알 수 없는 값도 null 로 돌려 호출 쪽이 판단하게 한다.
         */
        fun fromTag(raw: String?): RoadSurface? {
            val v = raw?.trim()?.lowercase() ?: return null
            return when (v) {
                "asphalt", "concrete", "paved", "paving_stones", "concrete:lanes",
                "concrete:plates", "metal", "wood", "sett", "cobblestone" -> PAVED
                "gravel", "pebblestone", "fine_gravel", "unhewn_cobblestone", "compacted" -> GRAVEL
                "dirt", "earth", "ground", "mud", "grass", "grass_paver", "unpaved",
                "soil", "woodchips" -> DIRT
                "sand" -> SAND
                else -> null
            }
        }
    }
}

/** OSM surface 표본. s 는 경로 시작점에서의 거리(m). */
data class SurfaceSample(val s: Double, val surface: RoadSurface)

/** 코스 안에서 노면이 같은 구간. */
data class SurfaceSpan(val fromS: Double, val toS: Double, val surface: RoadSurface) {
    val length: Double get() = (toS - fromS).coerceAtLeast(0.0)
}

/**
 * v0.7.0: 고속도로 안내판에 그릴 표지 정보(IC/JC/지역명 + 노선).
 * s 는 경로 시작점에서의 거리(m).
 */
data class Signpost(
    val s: Double,
    val title: String,
    val ref: String = "",
    val kind: SignKind = SignKind.DESTINATION,
) {
    /** "경부고속도로" 처럼 노선명이 붙은 한 줄. */
    val subtitle: String get() = listOf(ref, kind.label).filter { it.isNotBlank() }.joinToString(" · ")
}

enum class SignKind(val label: String) {
    DESTINATION("도착지"),
    JUNCTION("분기"),
    TOLLGATE("요금소"),
    REST("휴게소"),
}

/** OSM 지형 표본(경로 주변 natural·landuse 태그). [kind]는 3D 배경 지형으로 매핑된 값. */
data class TerrainSample(
    val s: Double,
    val kind: SceneryKind,
    val waterSide: Int = 0,
)

/** 지명(출발지·도착지). */
data class Place(
    val name: String,
    val lat: Double,
    val lon: Double,
    val detail: String = "",
    /** v0.7.0: Nominatim `addressdetails` 로 받은 국가명(전 세계 검색에서 표시). */
    val country: String = "",
) {
    val point: GeoPoint get() = GeoPoint(lat, lon)

    /** 검색 결과 목록에 보여 줄 한 줄 설명. 국가가 있으면 앞에 붙인다. */
    val displayDetail: String
        get() = when {
            country.isBlank() && detail.isBlank() -> ""
            country.isBlank() -> detail
            detail.isBlank() -> country
            else -> listOf(country, detail).distinct().joinToString(" · ")
        }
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
    /** v0.7.0: OSRM step 에서 뽑은 실제 노선명(예: "경부고속도로"). */
    val roadName: String = "",
    /** v0.7.0: 안내판에 그릴 IC/JC/지역명 표지(경로 거리 순). */
    val signposts: List<Signpost> = emptyList(),
    /** v0.7.0: OSM `surface` 태그 표본(비포장 구간). */
    val surfaceSamples: List<SurfaceSample> = emptyList(),
    /** v0.7.0: OSM `natural`/`landuse` 지형 표본. */
    val terrainSamples: List<TerrainSample> = emptyList(),
)

/** 한 구간의 코스 1·2·3 묶음. */
data class CourseSet(
    val fromName: String,
    val toName: String,
    val courses: List<Track>,
    val source: RouteSource,
    val note: String = "",
)
