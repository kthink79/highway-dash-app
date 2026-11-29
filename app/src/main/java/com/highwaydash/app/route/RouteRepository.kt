package com.highwaydash.app.route

import com.highwaydash.app.core.Geo
import com.highwaydash.app.core.GeoPoint
import com.highwaydash.app.core.NumFmt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.min

/**
 * 실시간 경로 검색.
 *  - 지명 검색: OpenStreetMap Nominatim
 *  - 경로/코스: OSRM driving (alternatives) + 이동속도 어노테이션
 * 실패하면 내장 실도로 DB로 폴백한다.
 */
class RouteRepository {

    /** 코스 캐시. 화면·코루틴이 여러 개 동시에 물어봐도 깨지지 않도록 동시성 맵을 쓴다. */
    private val cache = ConcurrentHashMap<String, CourseSet>()

    /** 같은 구간을 동시에 여러 번 요청해도 네트워크는 한 번만 쓰도록 직렬화한다. */
    private val fetchLock = Mutex()

    /** 캐시되어 있는 구간 수(화면·테스트용). */
    val cacheSize: Int get() = cache.size

    fun clearCache() {
        cache.clear()
    }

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

    /**
     * 구간의 코스 1·2·3. 네트워크(OSRM·Overpass)는 IO 스레드에서만 돌고,
     * 같은 구간을 동시에 물어보면 한 번만 요청해 캐시를 채운다. 화면이 사라지면(코루틴 취소)
     * 열려 있던 연결을 끊어 불필요한 대기·전력을 남기지 않는다.
     */
    suspend fun findCourses(from: Place, to: Place): CourseSet = withContext(Dispatchers.IO) {
        val key = "${from.lat.round5()},${from.lon.round5()}->${to.lat.round5()},${to.lon.round5()}"
        cache[key]?.let { return@withContext it }
        fetchLock.withLock {
            cache[key]?.let { return@withLock it }
            currentCoroutineContext().ensureActive()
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
                    note = if (built.size >= 3) "실시간 도로 경로(OSRM)·실제 차선(OSM)으로 코스 3개를 만들었습니다."
                    else "실시간 경로 ${built.size}개로 구성했습니다.",
                )
            } else {
                FallbackRoutes.courseSetFor(from, to)
            }
            cache[key] = result
            result
        }
    }

    /**
     * v0.4.0: 저장해 둔 구간을 다시 불러온다.
     * 좌표만 저장하고 경로 포인트는 저장하지 않으므로, 여기서 실제 경로를 생성(또는 캐시 사용)한다.
     */
    suspend fun findCourses(route: SavedRoute): CourseSet = findCourses(route.from, route.to)

    // ------------------------------------------------------------------ OSRM

    private suspend fun fetchLive(from: Place, to: Place): List<RouteGeometry> {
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

        // ---- 실제 차선 수 보강 (OpenStreetMap Overpass, 4초 예산) -----------------
        // OSRM steps에는 lanes 태그가 없으므로, 같은 회랑의 OSM 도로 태그를 한 번만 조회해
        // 모든 대안 코스에 비율로 나눠 넣는다. 실패하면 OSRM 속도 추정값을 그대로 쓴다.
        val osm = runCatching { fetchLaneTags(base.first()) }.getOrDefault(emptyList())

        return list
            .sortedBy { it.distanceMeters }
            .take(3)
            .mapIndexed { index, g ->
                val merged = mergeLaneSamples(g.laneSamples, osm, g.distanceMeters)
                g.copy(
                    id = "live-${from.name}-${to.name}#${index + 1}",
                    label = "코스 ${index + 1}",
                    laneSamples = merged,
                )
            }
    }

    private data class OsmLane(val fraction: Double, val lanes: Int, val label: String)

    /**
     * OSRM step(구간)마다 실제 차선 수를 추정한다.
     * steps의 구간 속도(거리/시간)와 도로 등급을 쓰고, 나들목·분기 이름이 있으면
     * 합류 차로가 붙는 것으로 본다. 정확도는 OSM 태그보다 낯지만,
     * 태그가 없는 지방도에서도 차선 변화가 자연스럽게 생긴다.
     */
    private fun laneSamplesFromSteps(route: JSONObject): List<LaneSample> {
        val legs = route.optJSONArray("legs") ?: return emptyList()
        val out = ArrayList<LaneSample>()
        var cumulative = 0.0
        for (l in 0 until legs.length()) {
            val leg = legs.optJSONObject(l) ?: continue
            val legSpeed = meanSpeedOfLeg(leg)
            for (s in 0 until (leg.optJSONArray("steps")?.length() ?: 0)) {
                val step = leg.optJSONArray("steps")?.optJSONObject(s) ?: continue
                val dist = step.optDouble("distance", 0.0)
                if (dist <= 0.0) continue
                val dur = step.optDouble("duration", 0.0)
                val kmh = if (dur > 0.5) dist / dur * 3.6 else legSpeed
                val name = step.optString("name")
                val ref = step.optString("ref")
                val lanes = estimateLanes(kmh, name, ref)
                val label = listOf(ref, name).filter { it.isNotBlank() }.joinToString(" ").take(24)
                out.add(LaneSample(cumulative, lanes.toDouble(), LaneSource.OSRM, label))
                cumulative += dist
            }
        }
        return out
    }

    private fun estimateLanes(kmh: Double, name: String, ref: String): Int {
        var lanes = RoadClass.fromSpeed(kmh).lanes
        if (kmh >= 88.0) lanes += 1
        if (kmh < 34.0) lanes -= 1
        val text = (name + " " + ref).lowercase()
        if (text.contains("ic") || text.contains("jc") || text.contains("나들목") || text.contains("분기")) {
            lanes += 1
        }
        return lanes.coerceIn(2, 6)
    }

    private fun meanSpeedOfLeg(leg: JSONObject): Double {
        val ann = leg.optJSONObject("annotation") ?: return 55.0
        val speed = ann.optJSONArray("speed") ?: return 55.0
        val dist = ann.optJSONArray("distance") ?: return 55.0
        var sumW = 0.0
        var sum = 0.0
        val n = min(speed.length(), dist.length())
        for (i in 0 until n) {
            val v = speed.optDouble(i, 0.0)
            val w = dist.optDouble(i, 0.0)
            if (v <= 0.0 || w <= 0.0) continue
            sumW += w
            sum += v * w
        }
        return if (sumW > 0.0) (sum / sumW) * 3.6 else 55.0
    }

    /**
     * OSM `lanes` 태그를 경로 전체에 걸쳐 몇 지점만 조회한다(최대 4초).
     * 조회 지점은 경로를 8등분한 곳이며, 실패한 지점은 건너뛴다.
     */
    private suspend fun fetchLaneTags(route: RouteGeometry): List<OsmLane> {
        val pts = route.points
        if (pts.size < 2) return emptyList()
        val deadline = System.currentTimeMillis() + 4000L
        val out = ArrayList<OsmLane>()
        val probes = 8
        for (k in 0 until probes) {
            if (System.currentTimeMillis() > deadline) break
            val idx = (pts.size - 1) * k / (probes - 1)
            val p = pts[idx]
            val query = "[out:json][timeout:3];way(around:45," +
                NumFmt.fixed(p.lat, 5) + "," + NumFmt.fixed(p.lon, 5) +
                ")[\"highway\"][\"lanes\"];out tags center 2;"
            val url = "https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(query, "UTF-8")
            val body = httpGet(url, USER_AGENT, connectMs = 1200, readMs = 2200) ?: continue
            val lanes = runCatching { parseLanes(body) }.getOrNull() ?: continue
            val fraction = idx.toDouble() / (pts.size - 1)
            out.add(OsmLane(fraction, lanes, "OSM"))
        }
        // 같은 값이 연속되면 하나만 남긴다.
        return out.fold(ArrayList<OsmLane>()) { acc, v ->
            if (acc.lastOrNull()?.lanes != v.lanes) acc.add(v)
            acc
        }
    }

    private fun parseLanes(body: String): Int? {
        val root = JSONObject(body)
        val elements = root.optJSONArray("elements") ?: return null
        for (i in 0 until elements.length()) {
            val tags = elements.optJSONObject(i)?.optJSONObject("tags") ?: continue
            val raw = tags.optString("lanes")
            val first = raw.split(';').firstOrNull()?.trim() ?: continue
            val v = first.toDoubleOrNull() ?: continue
            if (v in 1.0..10.0) return kotlin.math.round(v).toInt()
        }
        return null
    }

    /**
     * OSRM 추정 표본에 OSM 태그 표본을 얹는다. OSM 값이 있는 위치에서는 OSM을,
     * 그 사이는 OSRM 추정을 유지해 차선 변화가 끊기지 않게 한다.
     */
    private fun mergeLaneSamples(
        estimated: List<LaneSample>,
        osm: List<OsmLane>,
        distanceMeters: Double,
    ): List<LaneSample> {
        if (osm.isEmpty()) return estimated
        val len = distanceMeters.coerceAtLeast(1.0)
        val out = estimated.toMutableList()
        // OSM 표본이 기존 표본의 250m 이내에 있으면 교체, 아니면 삽입한다.
        for (o in osm) {
            val s = o.fraction * len
            val near = out.indexOfFirst { kotlin.math.abs(it.s - s) < 250.0 }
            val sample = LaneSample(s, o.lanes.toDouble(), LaneSource.OSM, "OSM lanes")
            if (near >= 0) out[near] = sample else out.add(sample)
        }
        return out.sortedBy { it.s }
    }

    private suspend fun requestRoutes(points: List<GeoPoint>, alternatives: Boolean): List<RouteGeometry> {
        if (points.size < 2) return emptyList()
        val path = points.joinToString(";") { "${it.lon.round5()},${it.lat.round5()}" }
        val url = "https://router.project-osrm.org/route/v1/driving/$path" +
            "?alternatives=$alternatives&geometries=geojson&overview=full&steps=true&annotations=speed,distance,nodes"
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
                    laneSamples = laneSamplesFromSteps(route),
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

    private suspend fun httpGet(
        url: String,
        userAgent: String,
        connectMs: Int = 7000,
        readMs: Int = 15000,
    ): String? = withContext(Dispatchers.IO) {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        var raw: HttpURLConnection? = null
        // 코루틴이 취소되면(화면 이탈 등) 열린 연결을 즉시 끊는다.
        val handle = ctx[Job]?.invokeOnCompletion { runCatching { raw?.disconnect() } }
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectMs
                readTimeout = readMs
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/json")
            }
            raw = conn
            ctx.ensureActive()
            val code = conn.responseCode
            if (code !in 200..299) return@withContext null
            ctx.ensureActive()
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            handle?.dispose()
            runCatching { raw?.disconnect() }
        }
    }

    private fun Double.round5(): String = NumFmt.fixed(this, 5)

    companion object {
        const val USER_AGENT = "HighwayDash/0.5.0 (Android; kthink79@gmail.com)"
    }
}
