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

    suspend fun searchPlaces(query: String, countryCode: String? = null): List<Place> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val body = httpGet(nominatimUrl(q, countryCode), userAgent = USER_AGENT) ?: return@withContext emptyList()
        val arr = runCatching { org.json.JSONArray(body) }.getOrNull() ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val display = o.optString("display_name")
            val name = o.optString("name").ifBlank { display.substringBefore(',') }
            val lat = o.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
            val lon = o.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
            val addr = o.optJSONObject("address")
            val country = addr?.optString("country").orEmpty()
            val region = firstOf(addr, "state", "province", "region", "state_district", "county")
            val city = firstOf(addr, "city", "town", "village", "municipality", "hamlet", "suburb")
            val detail = listOf(region, city)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" ")
                .ifBlank { display.substringAfter(',', "").trim().take(40) }
            Place(name = name, lat = lat, lon = lon, detail = detail, country = country)
        }
    }

    private fun firstOf(addr: JSONObject?, vararg keys: String): String {
        if (addr == null) return ""
        for (k in keys) {
            val v = addr.optString(k).trim()
            if (v.isNotEmpty()) return v
        }
        return ""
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
            // v0.9.6: 취소(CancellationException)를 삼키면 취소된 요청이 내장 경로
            // 폴백을 만들어 캐시에 넣어 버려, 다음에 같은 구간을 열어도 실시간
            // 경로를 다시 시도하지 않았다. 취소는 그대로 전파한다.
            val geometries = try {
                fetchLive(from, to)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            currentCoroutineContext().ensureActive()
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
        val osm = try {
            fetchLaneTags(base.first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }

        // ---- v0.7.0: 경로 주변 실제 지형(산·숲·해변·호수)과 노면(surface) 태그
        // Overpass 한 번으로 회랑 주변 태그를 모아 3D 배경·비포장 구간에 쓴다.
        val terrain = try {
            fetchTerrain(base.first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: OsmTerrainData(emptyList(), emptyList())

        return list
            .sortedBy { it.distanceMeters }
            .take(3)
            .mapIndexed { index, g ->
                val merged = mergeLaneSamples(g.laneSamples, osm, g.distanceMeters)
                g.copy(
                    id = "live-${from.name}-${to.name}#${index + 1}",
                    label = "코스 ${index + 1}",
                    laneSamples = merged,
                    terrainSamples = terrain.samples,
                    surfaceSamples = terrain.surfaces,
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
        // v0.9.0: 속도로 보아 8차로급인 고속·자동차전용도로를 6차로로 줄여 그리지 않도록 상한을 8로 넓혔다.
        if (kmh >= 100.0) lanes += 2 else if (kmh >= 88.0) lanes += 1
        if (kmh < 34.0) lanes -= 1
        val text = (name + " " + ref).lowercase()
        if (text.contains("ic") || text.contains("jc") || text.contains("나들목") || text.contains("분기")) {
            lanes += 1
        }
        return lanes.coerceIn(2, 8)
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
     * 조회 지점은 경로를 10등분한 곳이며, 실패한 지점은 건너뛴다.
     * v0.9.0: 반경을 45m → 32m 로 좁혀 옆 블록의 큰 도로를 주워 오지 않게 하고,
     *         응답에 후보 way 를 여러 개(4개) 받아 본선을 골라낸다.
     */
    private suspend fun fetchLaneTags(route: RouteGeometry): List<OsmLane> {
        val pts = route.points
        if (pts.size < 2) return emptyList()
        val deadline = System.currentTimeMillis() + 4000L
        val out = ArrayList<OsmLane>()
        val probes = 10
        for (k in 0 until probes) {
            if (System.currentTimeMillis() > deadline) break
            val idx = (pts.size - 1) * k / (probes - 1)
            val p = pts[idx]
            val query = "[out:json][timeout:3];way(around:32," +
                NumFmt.fixed(p.lat, 5) + "," + NumFmt.fixed(p.lon, 5) +
                ")[\"highway\"];out tags center 4;"
            val url = "https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(query, "UTF-8")
            val body = httpGet(url, USER_AGENT, connectMs = 1200, readMs = 2200) ?: continue
            val lanes = runCatching { parseLanes(body, p.lat, p.lon) }.getOrNull() ?: continue
            val fraction = idx.toDouble() / (pts.size - 1)
            out.add(OsmLane(fraction, lanes, "OSM"))
        }
        // 같은 값이 연속되면 하나만 남긴다.
        return out.fold(ArrayList<OsmLane>()) { acc, v ->
            if (acc.lastOrNull()?.lanes != v.lanes) acc.add(v)
            acc
        }
    }

    /**
     * OSM 응답에서 이 지점의 차로 수를 추린다.
     *
     * v0.9.0: 후보 way 를 모두 읽어 [LaneTags] 에 넘긴다(해석 규칙은 그쪽에 모여 있다).
     * 예전에는 반경 안의 첫 way 하나만 읽어, 나들목·측도가 먼저 잡히면 실제 넓은 본선이
     * 좁게 그려졌다.
     */
    internal fun parseLanes(body: String, probeLat: Double = Double.NaN, probeLon: Double = Double.NaN): Int? {
        val root = JSONObject(body)
        val elements = root.optJSONArray("elements") ?: return null
        val candidates = ArrayList<LaneTags.Candidate>(elements.length())
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val lanes = LaneTags.lanesFromTags(
                tags.optString("lanes").takeIf { it.isNotBlank() },
                tags.optString("lanes:forward").takeIf { it.isNotBlank() },
                tags.optString("lanes:backward").takeIf { it.isNotBlank() },
            ) ?: continue
            val center = el.optJSONObject("center")
            val dist = if (center != null && probeLat.isFinite() && probeLon.isFinite()) {
                groundDistanceM(probeLat, probeLon, center.optDouble("lat"), center.optDouble("lon"))
            } else {
                18.0
            }
            candidates.add(LaneTags.Candidate(lanes, dist, tags.optString("highway")))
        }
        return LaneTags.choose(candidates)
    }

    /** 두 좌표의 지면 거리(m) — 작은 거리(수십 m)만 쓰므로 평면 근사. */
    private fun groundDistanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (!lat2.isFinite() || !lon2.isFinite()) return 18.0
        val dLat = (lat2 - lat1) * 111_320.0
        val dLon = (lon2 - lon1) * 111_320.0 * kotlin.math.cos(Math.toRadians(lat1))
        return kotlin.math.sqrt(dLat * dLat + dLon * dLon)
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
                    roadName = roadNameFrom(route),
                    signposts = signpostsFrom(route),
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

    /**
     * v0.7.0: OSRM step 의 `name`/`ref` 로 실제 노선명을 고른다.
     * 이름은 주행 거리로 가중해 가장 많이 달린 도로를 고른다(잠깐 진입한 램프 이름에 끌리지 않게).
     */
    private fun roadNameFrom(route: JSONObject): String {
        val legs = route.optJSONArray("legs") ?: return ""
        val weight = HashMap<String, Double>()
        val refWeight = HashMap<String, Double>()
        for (l in 0 until legs.length()) {
            val leg = legs.optJSONObject(l) ?: continue
            val steps = leg.optJSONArray("steps") ?: continue
            for (s in 0 until steps.length()) {
                val step = steps.optJSONObject(s) ?: continue
                val dist = step.optDouble("distance", 0.0).coerceAtLeast(0.0)
                val name = step.optString("name").trim()
                val ref = step.optString("ref").trim()
                if (name.length >= 2) weight[name] = (weight[name] ?: 0.0) + dist
                if (ref.length >= 1) refWeight[ref] = (refWeight[ref] ?: 0.0) + dist
            }
        }
        weight.maxByOrNull { it.value }?.takeIf { it.value > 0.0 }?.let { return it.key.take(20) }
        refWeight.maxByOrNull { it.value }?.let { (ref, _) ->
            return if (ref.all { c -> c.isDigit() }) "국도 ${ref}호선" else ref.take(20)
        }
        return ""
    }

    /**
     * v0.7.0: OSRM step 에서 안내판용 표지(IC·JC·요금소·휴게소·주요 도로)를 뽑는다.
     * 같은 표지가 이어지면 건너뛰우고, 800m 이상 떨어진 것만 남긴다.
     */
    private fun signpostsFrom(route: JSONObject): List<Signpost> {
        val legs = route.optJSONArray("legs") ?: return emptyList()
        val out = ArrayList<Signpost>()
        var cum = 0.0
        var prevRef = ""
        for (l in 0 until legs.length()) {
            val leg = legs.optJSONObject(l) ?: continue
            val steps = leg.optJSONArray("steps") ?: continue
            for (s in 0 until steps.length()) {
                val step = steps.optJSONObject(s) ?: continue
                val dist = step.optDouble("distance", 0.0).coerceAtLeast(0.0)
                val name = step.optString("name").trim()
                val ref = step.optString("ref").trim()
                val kind = signKindOf(name, ref)
                val changedRef = ref.isNotBlank() && ref != prevRef
                val farEnough = out.isEmpty() || cum - out.last().s > 800.0
                val hasText = name.isNotBlank() || ref.isNotBlank()
                if (kind != null && hasText && (changedRef || farEnough)) {
                    // 이름이 없으면 노선 번호를 제목으로 쓴다(예: "48번 국도").
                    val title = name.ifBlank {
                        if (ref.all { c -> c.isDigit() }) "${ref}번 국도" else ref
                    }
                    out.add(Signpost(cum, title.take(18), ref.take(12), kind))
                }
                if (ref.isNotBlank()) prevRef = ref
                cum += dist
            }
        }
        // 출발·도착 바로 앞은 표지에서 벗어나므로, 너무 끝에 붙은 것은 뺀다.
        val total = cum
        return out
            .filter { it.s > 200.0 && it.s < total - 200.0 }
            .take(14)
    }

    private fun signKindOf(name: String, ref: String): SignKind? {
        if (name.contains("요금소") || name.contains("TG") || name.contains("톨게이트")) return SignKind.TOLLGATE
        if (name.contains("휴게소") || name.contains("SA")) return SignKind.REST
        if (name.contains("IC") || name.contains("JC") || name.contains("나들목") ||
            name.contains("분기") || name.contains("교차로")
        ) return SignKind.JUNCTION
        return if (name.isNotBlank() || ref.isNotBlank()) SignKind.DESTINATION else null
    }

    // ------------------------------------------------------------------ OSM 지형·노면

    private data class OsmTerrainData(
        val samples: List<TerrainSample>,
        val surfaces: List<SurfaceSample>,
    )

    /**
     * v0.7.0: 경로 회랑 주변의 OSM `natural`·`landuse`·`water`·`surface` 태그를 한 번에 읽는다.
     *
     * 지형은 way 중심점으로 종류만 받고, 표면(surface)은 실제 way 형상이 필요해
     * 따로 `out geom` 으로 받아 경로와 가까운 구간을 비포장으로 표시한다.
     * 실패하면 빈 결과를 돌려 기존 추정이 그대로 쓰이게 한다.
     */
    private suspend fun fetchTerrain(route: RouteGeometry): OsmTerrainData {
        val pts = route.points
        if (pts.size < 2) return OsmTerrainData(emptyList(), emptyList())
        val probes = min(14, pts.size)
        val coords = (0 until probes).joinToString(",") { k ->
            val p = pts[(pts.size - 1) * k / (probes - 1)]
            NumFmt.fixed(p.lat, 4) + "," + NumFmt.fixed(p.lon, 4)
        }
        val around = "way(around:700,$coords)"
        // 지형(natural/landuse/water)은 way 중심점만 있으면 되고,
        // 노면(highway+surface)은 실제 형상이 필요해 두 번에 나눠 받는다.
        val shapeQuery = "[out:json][timeout:10];(" +
            "$around[natural];$around[landuse];$around[water];" +
            ");out center 160;"
        val surfaceQuery = "[out:json][timeout:10];" +
            "$around[highway][surface];out geom 80;"
        val shapeBody = overpass(shapeQuery) ?: return OsmTerrainData(emptyList(), emptyList())
        val surfaceBody = overpass(surfaceQuery)

        val elements = runCatching { JSONObject(shapeBody).optJSONArray("elements") }.getOrNull()
            ?: return OsmTerrainData(emptyList(), emptyList())

        val rawTerrain = ArrayList<TerrainSample>()
        val surfaces = ArrayList<SurfaceSample>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val kind = OsmTerrain.kindOf(
                natural = tags.optString("natural").ifBlank { null },
                landuse = tags.optString("landuse").ifBlank { null },
                water = tags.optString("water").ifBlank { null },
            ) ?: continue
            val center = el.optJSONObject("center") ?: continue
            val lat = center.optDouble("lat", Double.NaN)
            val lon = center.optDouble("lon", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) continue
            val idx = nearestIndex(pts, lat, lon)
            val s = route.distanceMeters * idx / (pts.size - 1).coerceAtLeast(1)
            val waterSide = if (kind == SceneryKind.COAST || kind == SceneryKind.RIVER) {
                sideOf(pts, idx, lat, lon)
            } else 0
            rawTerrain.add(TerrainSample(s, kind, waterSide))
        }

        // ---- 노면: way 형상을 경로에 투영해 구간 [minS, maxS] 를 잡는다.
        val surfElements = surfaceBody?.let {
            runCatching { JSONObject(it).optJSONArray("elements") }.getOrNull()
        }
        if (surfElements != null) {
            for (i in 0 until surfElements.length()) {
                val el = surfElements.optJSONObject(i) ?: continue
                val tags = el.optJSONObject("tags") ?: continue
                val surface = RoadSurface.fromTag(tags.optString("surface")) ?: continue
                if (!surface.unpaved) continue
                val geom = el.optJSONArray("geometry") ?: continue
                var minS = Double.MAX_VALUE
                var maxS = -1.0
                for (g in 0 until geom.length()) {
                    val node = geom.optJSONObject(g) ?: continue
                    val lat = node.optDouble("lat", Double.NaN)
                    val lon = node.optDouble("lon", Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue
                    val idx = nearestIndex(pts, lat, lon)
                    val s = route.distanceMeters * idx / (pts.size - 1).coerceAtLeast(1)
                    if (s < minS) minS = s
                    if (s > maxS) maxS = s
                }
                if (maxS > minS) {
                    surfaces.add(SurfaceSample(minS, surface))
                    // way 가 끝나는 지점에서 다시 포장으로 돌아온다.
                    surfaces.add(SurfaceSample(maxS + 30.0, RoadSurface.PAVED))
                }
            }
        }
        return OsmTerrainData(compressTerrain(rawTerrain), surfaces.sortedBy { it.s })
    }

    private suspend fun overpass(query: String): String? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        // v0.7.0: 공용 Overpass 는 시간대에 따라 한 곳이 몰린다. 가벼운 미러를 먼저 두고
        // 실패하면 본서버로 넘어간다(둘 다 실패하면 지형 추정으로 돌아간다).
        for (base in OVERPASS_ENDPOINTS) {
            val body = httpGet("$base?data=$encoded", USER_AGENT, connectMs = 2500, readMs = 8000)
            if (body != null && body.contains("\"elements\"")) return body
        }
        return null
    }

    /** 경로 점 중 (lat,lon) 과 가장 가까운 인덱스를 찾는다(성긴 격자 탐색). */
    private fun nearestIndex(pts: List<GeoPoint>, lat: Double, lon: Double): Int {
        var bestIdx = 0
        var bestD = Double.MAX_VALUE
        val cosLat = cos(Math.toRadians(lat))
        // 4칸 건너 보며 후보를 찾고 주변을 다시 본다(수천 점에서도 빠르다).
        var i = 0
        while (i < pts.size) {
            val dx = (pts[i].lon - lon) * cosLat
            val dy = pts[i].lat - lat
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                bestIdx = i
            }
            i += 4
        }
        val lo = (bestIdx - 6).coerceAtLeast(0)
        val hi = (bestIdx + 6).coerceAtMost(pts.size - 1)
        for (j in lo..hi) {
            val dx = (pts[j].lon - lon) * cosLat
            val dy = pts[j].lat - lat
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                bestIdx = j
            }
        }
        return bestIdx
    }

    /** 경로 진행 방향 기준으로 대상이 오른쪽(+1)인지 왼쪽(-1)인지. */
    private fun sideOf(pts: List<GeoPoint>, idx: Int, lat: Double, lon: Double): Int {
        val a = pts[(idx - 1).coerceAtLeast(0)]
        val b = pts[(idx + 1).coerceAtMost(pts.size - 1)]
        val cosLat = cos(Math.toRadians(lat))
        val fx = (b.lon - a.lon) * cosLat
        val fy = b.lat - a.lat
        val vx = (lon - pts[idx].lon) * cosLat
        val vy = lat - pts[idx].lat
        // 오른쪽 벡터 = (fy, -fx)
        val dot = vx * fy - vy * fx
        return if (dot >= 0.0) 1 else -1
    }

    /**
     * 같은 지형 표본이 350m 안에서 이어지면 하나로 합치고, 가까운 표지(150m)는 하나만 남긴다.
     * OSM 은 같은 숲을 여러 way 로 나눠 두기도 해서, 그대로 쓰면 3D 배경이 잘게 나뉜다.
     */
    private fun compressTerrain(samples: List<TerrainSample>): List<TerrainSample> {
        if (samples.isEmpty()) return emptyList()
        val sorted = samples.sortedBy { it.s }
        val out = ArrayList<TerrainSample>()
        for (smp in sorted) {
            val last = out.lastOrNull()
            if (last != null && last.kind == smp.kind && last.waterSide == smp.waterSide &&
                smp.s - last.s < 350.0
            ) continue
            out.add(smp)
        }
        return out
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
        const val USER_AGENT = "HighwayDash/0.9.6 (Android; kthink79@gmail.com)"

        /** v0.7.0: OSM 지형·노면 조회용 Overpass 서버(전 세계 데이터를 가진 곳). */
        private val OVERPASS_ENDPOINTS = listOf(
            "https://overpass.openstreetmap.fr/api/interpreter",
            "https://overpass-api.de/api/interpreter",
        )

        /**
         * v0.7.0: Nominatim 검색 URL. [countryCode] 가 2글자 ISO 코드면 그 나라 안에서만 찾는다.
         * null/빈 값이면 전 세계 도시를 함께 검색한다.
         */
        fun nominatimUrl(query: String, countryCode: String?, limit: Int = 10): String {
            val q = URLEncoder.encode(query.trim(), "UTF-8")
            val cc = countryCode?.trim()?.lowercase()?.takeIf { it.length == 2 }
            return "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1" +
                "&limit=$limit&accept-language=ko" +
                (if (cc != null) "&countrycodes=$cc" else "") +
                "&q=$q"
        }
    }
}
