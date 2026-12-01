package com.highwaydash.app.route

import com.highwaydash.app.core.Geo
import com.highwaydash.app.core.GeoPoint

/** 내장 경로 DB(오프라인). 실도로 형상을 그대로 담고 있어 네트워크 없이도 코스가 나온다. */
object FallbackRoutes {

    private val cache = HashMap<String, List<Track>>()

    data class Segment(
        val id: String,
        val fromName: String,
        val toName: String,
        val from: GeoPoint,
        val to: GeoPoint,
    )

    val segments: List<Segment> = FallbackRouteData.segments.map { raw ->
        val first = Geo.parseEncoded(raw.paths.first().encoded)
        Segment(
            id = raw.id,
            fromName = raw.fromName,
            toName = raw.toName,
            from = first.first(),
            to = first.last(),
        )
    }

    fun segmentNameOf(trackId: String): String? = trackId.substringBefore('#').let { id ->
        segments.firstOrNull { it.id == id }?.let { "${it.fromName} → ${it.toName}" }
    }

    /**
     * v0.7.0: 내장 구간이 실제로 달리는 노선명. 안내판 두 번째 줄(현재 노선)에 쓴다.
     * OSRM 응답이 없을 때도 표지판에 실제 도로 이름이 보이게 하는 표다.
     */
    private val roadNames: Map<String, String> = mapOf(
        "gangnam-pangyo" to "경부고속도로",
        "pangyo-suwon" to "경부고속도로",
        "jamsil-misa" to "서울외곽순환고속도로",
        "songdo-siheung" to "서해안고속도로",
        "cheonan-onyang" to "경부고속도로",
        "daejeon-sejong" to "호남고속도로지선",
        "seomyeon-gimhae" to "남해고속도로",
        "dongseongno-gyeongsan" to "경부고속도로",
        "gwangju-damyang" to "고창담양고속도로",
        "seoulstation-gwangmyeong" to "경부고속도로",
        "suwon-osan" to "경부고속도로",
        "bucheon-gimpo" to "서울외곽순환고속도로",
    )

    fun roadNameOf(segmentId: String): String = roadNames[segmentId.substringBefore('#')].orEmpty()

    /** 좌표가 가장 가까운 내장 구간. */
    fun nearestSegment(from: Place, to: Place): Segment {
        return segments.minByOrNull { seg ->
            Geo.distanceMeters(from.point, seg.from) + Geo.distanceMeters(to.point, seg.to)
        } ?: segments.first()
    }

    fun tracks(segment: Segment): List<Track> = cache.getOrPut(segment.id) {
        val raw = FallbackRouteData.segments.first { it.id == segment.id }
        raw.paths.mapIndexed { index, path ->
            val points = Geo.parseEncoded(path.encoded)
            val geometry = RouteGeometry(
                id = "${segment.id}#${index + 1}",
                label = "코스 ${index + 1}",
                fromName = segment.fromName,
                toName = segment.toName,
                points = points,
                distanceMeters = path.distanceMeters,
                durationSeconds = path.durationSeconds,
                meanSpeedKmh = path.meanSpeedKmh,
                source = RouteSource.OFFLINE,
                laneSamples = FallbackLanes.samplesFor(segment.id, path.distanceMeters),
                roadName = roadNameOf(segment.id),
            )
            TrackBuilder.build(
                id = geometry.id,
                label = geometry.label,
                fromName = geometry.fromName,
                toName = geometry.toName,
                route = geometry,
            )
        }
    }

    fun courseSetFor(from: Place, to: Place): CourseSet {
        val seg = nearestSegment(from, to)
        val tracks = tracks(seg)
        val exact = from.name == seg.fromName && to.name == seg.toName
        val note = if (exact) {
            "네트워크 없이 내장 실도로 경로로 생성했습니다."
        } else {
            "네트워크 없이 내장 구간(${seg.fromName} → ${seg.toName})으로 대체했습니다."
        }
        return CourseSet(
            fromName = if (exact) from.name else seg.fromName,
            toName = if (exact) to.name else seg.toName,
            courses = tracks,
            source = RouteSource.OFFLINE,
            note = note,
        )
    }
}
