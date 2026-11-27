package com.highwaydash.app.route

import com.highwaydash.app.core.Geo
import com.highwaydash.app.core.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.cos
import kotlin.math.min

/**
 * 실시간 경로 검색.
 *  - 지명 검색: OpenStreetMap Nominatim
 *  - 경로/코스: OSRM driving (alternatives) + 이동속도 어노테이션
 * 실패하면 내장 실도로 DB로 폴백한다.
 */
class RouteRepository {

    private val cache = HashMap<String, CourseSet>()

    suspend fun searchPlaces(query: String): List<Place> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=8&accept-language=ko&q=" +
            URLEncoder.encode(q, "UTF-8")
        val body = httpGet(url, userAgent = USER_AGENT) ?: return@withContext emptyList()
        val arr = runCatching { org.json.JSONArray(body) }.getOrNull() ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").ifBlank { o.optString("display_name").substringBefore(',') }
            val lat = o.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
            val lon = o.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
            val display = o.optString("display_name")
            Place(name = name, lat = lat, lon = lon, detail = display.substringAfter(',', "").trim().take(40))
        }
    }

    suspend fun findCourses(from: Place, to: Place): CourseSet = withContext(Dispatchers.Default) {
        val key = "${from.lat.round5()},${from.lon.round5()}->${to.lat.round5()},${to.lon.round5()}"
        cache[key]?.let { return@withContext it }

        val geometries = runCatching { fetchLive(from, to) }.getOrNull()
        val result = if (!geometries.isNullOrEmpty()) {
            val built = geometries.mapIndexed { idx, g ->
                TrackBuilder.build(
                    id = g.id,
                    label = g.label,
                    fromName = from.name,
                    toName = to.name,
                    route = g,
                )
            }
            CourseSet(
                fromName = from.name,
                toName = to.name,
                courses = built,
                source = RouteSource.LIVE,
                note = if (built.size >= 3) "실시간 도로 경로(OSRM)로 코스 3개를 만들었습니다."
                else "실시간 경로 ${built.size}개로 구성했습니다.",
            )
        } else {
            FallbackRoutes.courseSetFor(from, to)
        }
        cache[key] = result
        result
    }

    // ------------------------------------------------------------------ OSRM

    private fun fetchLive(from: Place, to: Place): List<RouteGeometry> {
        val base = requestRoutes(listOf(from.point, to.point), alternatives = true)
        if (base.isEmpty()) return emptyList()
        val list = base.toMutableList()

        // 대안 경로가 3개 미만이면 우회 지점을 넣어 코스를 더 만든다(실제 도로만 사용).
        var side = 1
        var attempt = 0
        while (list.size < 3 && attempt < 4) {
            val anchor = list.first()
            val mid = anchor.points[anchor.points.size / 2]
            val waypoint = offsetWaypoint(from.point, to.point, mid, 1.5 * side)
            val detour = requestRoutes(listOf(from.point, waypoint, to.point), alternatives = false)
                .firstOrNull()
            if (detour != null && list.none { kotlin.math.abs(it.distanceMeters - detour.distanceMeters) < 60.0 }) {
                list.add(detour)
            }
            side = -side
            attempt++
        }

        return list
            .sortedBy { it.distanceMeters }
            .take(3)
            .mapIndexed { index, g -> g.copy(id = "live-${from.name}-${to.name}#${index + 1}", label = "코스 ${index + 1}") }
    }

    private fun requestRoutes(points: List<GeoPoint>, alternatives: Boolean): List<RouteGeometry> {
        if (points.size < 2) return emptyList()
        val path = points.joinToString(";") { "${it.lon.round5()},${it.lat.round5()}" }
        val url = "https://router.project-osrm.org/route/v1/driving/$path" +
            "?alternatives=$alternatives&geometries=geojson&overview=full&steps=false&annotations=speed,distance"
        val body = httpGet(url, userAgent = USER_AGENT) ?: return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        if (root.optString("code") != "Ok") return emptyList()
        val routes = root.optJSONArray("routes") ?: return emptyList()
        val out = ArrayList<RouteGeometry>()
        for (i in 0 until routes.length()) {
            val route = routes.optJSONObject(i) ?: continue
            val coords = route.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val pts = ArrayList<GeoPoint>(coords.length())
            for (k in 0 until coords.length()) {
                val pair = coords.optJSONArray(k) ?: continue
                pts.add(GeoPoint(pair.optDouble(1), pair.optDouble(0)))
            }
            if (pts.size < 2) continue
            val distance = route.optDouble("distance", 0.0)
            val duration = route.optDouble("duration", 0.0)
            val meanSpeed = meanSpeedKmh(route)
            out.add(
                RouteGeometry(
                    id = "live-$i",
                    label = "코스 ${i + 1}",
                    fromName = "",
                    toName = "",
                    points = pts,
                    distanceMeters = distance,
                    durationSeconds = duration,
                    meanSpeedKmh = meanSpeed,
                    source = RouteSource.LIVE,
                )
            )
        }
        return out
    }

    /** legs[0].annotation 의 speed(m/s)·distance(m)로 거리 가중 평균 속도를 구한다. */
    private fun meanSpeedKmh(route: JSONObject): Double {
        val legs = route.optJSONArray("legs") ?: return 55.0
        if (legs.length() == 0) return 55.0
        val ann = legs.optJSONObject(0)?.optJSONObject("annotation") ?: return 55.0
        val speed = ann.optJSONArray("speed") ?: return 55.0
        val dist = ann.optJSONArray("distance") ?: return 55.0
        val n = min(speed.length(), dist.length())
        if (n == 0) return 55.0
        var sumW = 0.0
        var sum = 0.0
        for (i in 0 until n) {
            val v = speed.optDouble(i, 0.0)
            val w = dist.optDouble(i, 0.0)
            if (v <= 0.0 || w <= 0.0) continue
            sumW += w
            sum += v * w
        }
        if (sumW <= 0.0) return 55.0
        return (sum / sumW) * 3.6
    }

    /** a→b 진행 방향의 왼쪽(또는 오른쪽)으로 km 만큼 떨어진 지점. */
    private fun offsetWaypoint(a: GeoPoint, b: GeoPoint, mid: GeoPoint, km: Double): GeoPoint {
        val latScale = Math.toRadians(mid.lat)
        val dx = (b.lon - a.lon) * cos(latScale)
        val dy = b.lat - a.lat
        val len = kotlin.math.hypot(dx, dy)
        if (len < 1e-9) return mid
        val nx = -dy / len
        val ny = dx / len
        val dLat = km / 111.32
        val dLon = km / (111.32 * cos(latScale))
        return GeoPoint(mid.lat + ny * dLat, mid.lon + nx * dLon)
    }

    private fun httpGet(url: String, userAgent: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 15000
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun Double.round5(): String = "%.5f".format(this)

    companion object {
        private const val USER_AGENT = "HighwayDash/0.1 (Android; kthink79@gmail.com)"
    }
}
