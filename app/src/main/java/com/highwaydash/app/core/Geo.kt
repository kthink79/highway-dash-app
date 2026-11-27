package com.highwaydash.app.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** 위경도 한 점. */
data class GeoPoint(val lat: Double, val lon: Double)

/** 평면(미터) 좌표. x = 동쪽, y = 북쪽. */
data class Vec2(val x: Double, val y: Double) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(k: Double) = Vec2(x * k, y * k)
    fun length() = hypot(x, y)
    fun distanceTo(o: Vec2) = hypot(x - o.x, y - o.y)
}

object Geo {
    private const val EARTH_R = 6_371_000.0

    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_R * kotlin.math.asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /**
     * 로컬 평면으로 투영한다(등장방형 근사). 30km 이내 구간에서 오차는 무시할 수준이다.
     * x = 동쪽(미터), y = 북쪽(미터), 원점은 첫 점.
     */
    fun project(origin: GeoPoint, points: List<GeoPoint>): List<Vec2> {
        val mPerDegLat = 110_540.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(origin.lat))
        return points.map { p ->
            Vec2((p.lon - origin.lon) * mPerDegLon, (p.lat - origin.lat) * mPerDegLat)
        }
    }

    /** "lon,lat;lon,lat;..." 형태의 압축 문자열을 점 목록으로 되돌린다. */
    fun parseEncoded(encoded: String): List<GeoPoint> = encoded.split(';').mapNotNull { part ->
        val comma = part.indexOf(',')
        if (comma <= 0) return@mapNotNull null
        val lon = part.substring(0, comma).toDoubleOrNull() ?: return@mapNotNull null
        val lat = part.substring(comma + 1).toDoubleOrNull() ?: return@mapNotNull null
        GeoPoint(lat, lon)
    }

    /** 진행 방위(라디안, 북쪽 0, 시계 방향). */
    fun headingOf(a: Vec2, b: Vec2): Double = atan2(b.x - a.x, b.y - a.y)
}
