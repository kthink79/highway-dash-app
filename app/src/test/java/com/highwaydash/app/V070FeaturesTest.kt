package com.highwaydash.app

import com.highwaydash.app.audio.BgmPlaylist
import com.highwaydash.app.audio.BgmTracks
import com.highwaydash.app.core.GeoPoint
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.gl.SceneBuilder
import com.highwaydash.app.gl.SignCopy
import com.highwaydash.app.gl.SignPanelSpec
import com.highwaydash.app.route.DriveWorld
import com.highwaydash.app.route.FallbackRoutes
import com.highwaydash.app.route.OsmTerrain
import com.highwaydash.app.route.RoadSurface
import com.highwaydash.app.route.RouteGeometry
import com.highwaydash.app.route.RouteRepository
import com.highwaydash.app.route.RouteSource
import com.highwaydash.app.route.SceneryKind
import com.highwaydash.app.route.SceneryPlanner
import com.highwaydash.app.route.SignKind
import com.highwaydash.app.route.Signpost
import com.highwaydash.app.route.SurfacePlanner
import com.highwaydash.app.route.SurfaceSample
import com.highwaydash.app.route.TerrainSample
import com.highwaydash.app.route.Track
import com.highwaydash.app.route.TrackBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v0.7.0 신규 기능 회귀 테스트.
 *
 * - 안내판 실제 지역명(표지 텍스트 레이아웃·장면에 배치되는지)
 * - BGM 5곡 목록·순차/셔플 순서 계산
 * - 전 세계 경로 검색(국가 필터 URL·해외 명소 프리셋)
 * - OSM 지형 → 풍경 구간 변환
 * - OSM surface → 비포장 구간과 주행 물리(그립·최고속도)
 */
class V070FeaturesTest {

    // ---------------------------------------------------------------- 공통

    private fun straightRoute(
        lengthM: Double,
        surfaces: List<SurfaceSample> = emptyList(),
        terrain: List<TerrainSample> = emptyList(),
    ): RouteGeometry {
        val n = 20
        val points = (0..n).map { i ->
            GeoPoint(37.0 + (lengthM / 111_320.0) * i / n, 127.0)
        }
        return RouteGeometry(
            id = "v070-test",
            label = "코스 1",
            fromName = "출발지",
            toName = "도착지",
            points = points,
            distanceMeters = lengthM,
            durationSeconds = lengthM / 20.0,
            meanSpeedKmh = 72.0,
            source = RouteSource.LIVE,
            roadName = "테스트고속도로",
            surfaceSamples = surfaces,
            terrainSamples = terrain,
        )
    }

    private fun trackFor(
        lengthM: Double = 5000.0,
        surfaces: List<SurfaceSample> = emptyList(),
        terrain: List<TerrainSample> = emptyList(),
    ): Track {
        val route = straightRoute(lengthM, surfaces, terrain)
        return TrackBuilder.build(route.id, route.label, route.fromName, route.toName, route)
    }

    // ---------------------------------------------------------------- 안내판

    @Test
    fun `거리 표기는 10m 와 0_1km 단위로 끊는다`() {
        assertEquals("0m", SignCopy.distance(0.0))
        assertEquals("950m", SignCopy.distance(947.0))
        assertEquals("1.2km", SignCopy.distance(1234.0))
        assertEquals("10km", SignCopy.distance(9999.0))
        assertEquals("12.3km", SignCopy.distance(12_340.0))
    }

    @Test
    fun `안내판 문구에 다음 목적지와 남은 거리가 들어간다`() {
        val track = FallbackRoutes.tracks(FallbackRoutes.segments.first()).first()
        val spec = SignCopy.panelFor(track, track.length * 0.25)
        assertNotNull(spec)
        val panel = spec!!
        assertTrue("목적지 표시: ${panel.title}", panel.title.startsWith("▲") && panel.title.length > 2)
        assertTrue("남은 거리 표시: ${panel.subtitle}", panel.subtitle.contains("남음"))
        assertTrue("노선명 표시: ${panel.subtitle}", panel.subtitle.contains("경부고속도로"))
        assertTrue(panel.green)
    }

    @Test
    fun `모든 내장 구간의 안내판이 지역명을 갖는다`() {
        for (seg in FallbackRoutes.segments) {
            val track = FallbackRoutes.tracks(seg).first()
            val spec = SignCopy.panelFor(track, track.length * 0.4)
            assertNotNull("안내판 없음: ${seg.id}", spec)
            assertTrue("빈 문구: ${seg.id}", spec!!.title.replace("▲", "").trim().isNotEmpty())
        }
    }

    @Test
    fun `장면에 글자 있는 안내판과 이정표가 배치된다`() {
        val track = FallbackRoutes.tracks(FallbackRoutes.segments.first()).first()
        val scene = SceneBuilder.build(track, track.scenery)
        assertTrue("안내판 없음", scene.signage.isNotEmpty())
        // 게이트러리(초록)와 어깨 이정표(파랑)가 모두 있어야 한다.
        assertTrue("초록 안내판 없음", scene.signage.any { it.spec.green })
        assertTrue("이정표 없음", scene.signage.any { !it.spec.green })
        for (p in scene.signage) {
            assertEquals("네 꼭짓점", 4, p.corners.size)
            assertTrue("문구", p.spec.title.isNotBlank() && p.spec.subtitle.isNotBlank())
            for (c in p.corners) assertEquals("3차원 좌표", 3, c.size)
        }
    }

    @Test
    fun `표지는 거리 순이고 앞쪽 표지를 찾는다`() {
        val track = FallbackRoutes.tracks(FallbackRoutes.segments.first()).first()
        assertTrue(track.signage.zipWithNext().all { (a, b) -> a.s <= b.s })
        val first = track.signage.first()
        val ahead = track.signAhead(first.s - 10.0)
        assertEquals(first.title, ahead?.title)
        assertNull("마지막 표지 뒤에는 없다", track.signAhead(track.length + 10.0))
        assertTrue("표지 종류", track.signage.first().kind in SignKind.entries)
    }

    @Test
    fun `안내판 문구가 같으면 아틀라스 칸을 재사용한다`() {
        val a = SignPanelSpec("▲ 판교", "경부고속도로 · 2.1km 남음")
        val b = SignPanelSpec("▲ 판교", "경부고속도로 · 2.1km 남음")
        assertEquals(a.key, b.key)
        assertEquals(listOf(a.title, a.subtitle), SignCopy.lines(a))
    }

    // ---------------------------------------------------------------- BGM

    @Test
    fun `BGM 은 10곡이고 모두 assets 경로를 갖는다`() {
        // v0.9.4: 5곡 → 10곡(K-POP 걸그룹·하이틴·사이버·시티팝·유로비트 추가)
        assertEquals(10, BgmTracks.list.size)
        assertEquals(BgmTracks.list.size, BgmTracks.list.map { it.asset }.distinct().size)
        for (t in BgmTracks.list) {
            assertTrue("assets 경로: ${t.asset}", t.asset.startsWith("bgm/") && t.asset.endsWith(".mp3"))
            assertTrue("제목", t.title.isNotBlank() && t.mood.isNotBlank())
            assertNotNull("id 조회", BgmTracks.byId(t.id))
        }
    }

    @Test
    fun `순차 재생은 끝에서 처음으로 돌아온다`() {
        assertEquals(1, BgmPlaylist.nextIndex(0, 5, shuffle = false))
        assertEquals(4, BgmPlaylist.nextIndex(3, 5, shuffle = false))
        assertEquals(0, BgmPlaylist.nextIndex(4, 5, shuffle = false))
        assertEquals(0, BgmPlaylist.nextIndex(0, 1, shuffle = false))
    }

    @Test
    fun `셔플은 바로 앞 곡을 다시 틀지 않는다`() {
        for (seed in 0L until 200L) {
            val next = BgmPlaylist.nextIndex(2, 5, shuffle = true, seed = seed)
            assertTrue("범위", next in 0..4)
            assertFalse("같은 곡 연속", next == 2)
        }
        for (seed in 0L until 50L) {
            val order = BgmPlaylist.shuffleOrder(5, 2, seed)
            assertEquals(5, order.size)
            assertEquals(5, order.distinct().size)
            assertEquals(2, order.first())
        }
    }

    // ---------------------------------------------------------------- 전 세계 검색

    @Test
    fun `국가 필터가 Nominatim URL 에 붙는다`() {
        val world = RouteRepository.nominatimUrl("교토", null)
        assertTrue("전 세계", !world.contains("countrycodes"))
        assertTrue("주소 상세", world.contains("addressdetails=1"))

        val japan = RouteRepository.nominatimUrl("교토", "JP")
        assertTrue("국가 코드", japan.contains("countrycodes=jp"))
        assertTrue("검색어 인코딩", japan.contains("q=%EA%B5%90%ED%86%A0"))

        // 대문자·공백이 섞여 들어와도 정리한다.
        assertTrue(RouteRepository.nominatimUrl("니스", " fr ").contains("countrycodes=fr"))
        // 두 글자가 아니면 필터를 붙이지 않는다.
        assertFalse(RouteRepository.nominatimUrl("니스", "FRA").contains("countrycodes"))
    }

    @Test
    fun `해외 드라이브 명소 프리셋이 국가 목록과 맞는다`() {
        assertTrue("명소 12곳 이상", DriveWorld.spots.size >= 12)
        val codes = DriveWorld.countries.mapNotNull { it.code }.toSet()
        for (spot in DriveWorld.spots) {
            assertTrue("국가 코드 ${spot.countryCode}", spot.countryCode in codes)
            assertEquals("국가명", DriveWorld.countryName(spot.countryCode), spot.country)
            assertTrue("좌표 위도 ${spot.name}", spot.from.lat in -90.0..90.0 && spot.to.lat in -90.0..90.0)
            assertTrue("좌표 경도 ${spot.name}", spot.from.lon in -180.0..180.0 && spot.to.lon in -180.0..180.0)
            assertTrue("출발·도착이 다름 ${spot.name}", spot.from.name != spot.to.name)
            assertTrue("국가 표시", spot.from.country.isNotBlank())
        }
        // 이름은 중복되지 않는다(목록에서 헷갈리지 않게).
        assertEquals(DriveWorld.spots.size, DriveWorld.spots.map { it.name }.distinct().size)
    }

    // ---------------------------------------------------------------- 지형

    @Test
    fun `OSM 태그가 지형 종류로 매핑된다`() {
        assertEquals(SceneryKind.COAST, OsmTerrain.kindOf(natural = "beach"))
        assertEquals(SceneryKind.COAST, OsmTerrain.kindOf(water = "sea"))
        assertEquals(SceneryKind.RIVER, OsmTerrain.kindOf(water = "lake"))
        assertEquals(SceneryKind.FOREST, OsmTerrain.kindOf(natural = "wood"))
        assertEquals(SceneryKind.FOREST, OsmTerrain.kindOf(landuse = "forest"))
        assertEquals(SceneryKind.MOUNTAIN, OsmTerrain.kindOf(natural = "peak"))
        assertEquals(SceneryKind.MOUNTAIN, OsmTerrain.kindOf(natural = "cliff"))
        assertEquals(SceneryKind.PLAIN, OsmTerrain.kindOf(landuse = "farmland"))
        assertEquals(SceneryKind.INDUSTRIAL, OsmTerrain.kindOf(landuse = "industrial"))
        assertEquals(SceneryKind.CITY_EDGE, OsmTerrain.kindOf(landuse = "residential"))
        assertNull(OsmTerrain.kindOf(natural = "unknown-tag"))
    }

    @Test
    fun `OSM 지형 표본으로 만든 구간이 코스 전체를 덮는다`() {
        val length = 6000.0
        val profile = SceneryPlanner.fromTerrain(
            length = length,
            fromName = "출발",
            toName = "도착",
            lanes = 4,
            terrain = listOf(
                TerrainSample(200.0, SceneryKind.COAST, 1),
                TerrainSample(2200.0, SceneryKind.FOREST),
                TerrainSample(4300.0, SceneryKind.MOUNTAIN),
                TerrainSample(5600.0, SceneryKind.PLAIN),
            ),
        )
        assertEquals(0.0, profile.zones.first().fromS, 1e-6)
        assertEquals(length, profile.zones.last().toS, 1e-6)
        for (i in 1 until profile.zones.size) {
            assertEquals(profile.zones[i - 1].toS, profile.zones[i].fromS, 1e-6)
            assertTrue(profile.zones[i].length > 0.0)
        }
        assertEquals(SceneryKind.COAST, profile.zoneAt(1100.0).kind)
        assertEquals(1, profile.waterSideAt(1100.0))
        assertEquals(SceneryKind.FOREST, profile.zoneAt(3200.0).kind)
        assertEquals(SceneryKind.MOUNTAIN, profile.zoneAt(4800.0).kind)
        // 짧은 조각은 앞 구간에 흡수되어 지형이 잘게 깜박이지 않는다.
        assertTrue("구간 수", profile.zones.size <= 6)
    }

    @Test
    fun `실시간 경로의 지형이 트랙 풍경에 반영된다`() {
        val track = trackFor(
            5000.0,
            terrain = listOf(
                TerrainSample(100.0, SceneryKind.COAST, -1),
                TerrainSample(2500.0, SceneryKind.FOREST),
            ),
        )
        assertEquals(SceneryKind.COAST, track.scenery.zoneAt(track.length * 0.2).kind)
        assertEquals(SceneryKind.FOREST, track.scenery.zoneAt(track.length * 0.7).kind)
    }

    // ---------------------------------------------------------------- 노면

    @Test
    fun `surface 태그가 노면으로 매핑된다`() {
        assertEquals(RoadSurface.PAVED, RoadSurface.fromTag("asphalt"))
        assertEquals(RoadSurface.GRAVEL, RoadSurface.fromTag("gravel"))
        assertEquals(RoadSurface.DIRT, RoadSurface.fromTag("dirt"))
        assertEquals(RoadSurface.DIRT, RoadSurface.fromTag("unpaved"))
        assertEquals(RoadSurface.SAND, RoadSurface.fromTag("sand"))
        assertNull(RoadSurface.fromTag("unknown"))
        assertNull(RoadSurface.fromTag(null))
        assertTrue(RoadSurface.DIRT.unpaved)
        assertFalse(RoadSurface.PAVED.unpaved)
    }

    @Test
    fun `surface 표본이 비포장 구간으로 이어지고 짧은 조각은 버린다`() {
        val spans = SurfacePlanner.spans(
            length = 4000.0,
            samples = listOf(
                SurfaceSample(500.0, RoadSurface.DIRT),
                SurfaceSample(1800.0, RoadSurface.PAVED),
                SurfaceSample(1900.0, RoadSurface.GRAVEL),
                SurfaceSample(2600.0, RoadSurface.PAVED),
                SurfaceSample(2650.0, RoadSurface.SAND), // 20m 짧은 조각 → 버림
                SurfaceSample(2670.0, RoadSurface.PAVED),
            ),
        )
        assertEquals(2, spans.size)
        assertEquals(RoadSurface.DIRT, spans[0].surface)
        assertEquals(500.0, spans[0].fromS, 1e-6)
        assertEquals(1800.0, spans[0].toS, 1e-6)
        assertEquals(RoadSurface.GRAVEL, spans[1].surface)
        assertTrue("짧은 모래 조각은 무시", spans.none { it.surface == RoadSurface.SAND })
    }

    @Test
    fun `트랙은 비포장 구간을 노면으로 돌려준다`() {
        val track = trackFor(
            5000.0,
            surfaces = listOf(
                SurfaceSample(1000.0, RoadSurface.DIRT),
                SurfaceSample(2000.0, RoadSurface.PAVED),
            ),
        )
        assertEquals(1, track.surfaces.size)
        assertTrue(track.unpavedAt(track.length * 0.3))
        assertFalse(track.unpavedAt(track.length * 0.6))
        assertEquals(RoadSurface.PAVED, track.surfaceAt(0.0))
        assertNotNull(track.surfaceSpanAt(track.length * 0.3))
    }

    @Test
    fun `비포장에서는 그립이 낮고 최고 속도가 제한된다`() {
        val paved = trackFor(6000.0)
        val dirty = trackFor(6000.0, surfaces = listOf(SurfaceSample(0.0, RoadSurface.DIRT)))
        assertTrue("비포장 그립이 낮아야 한다", dirty.surfaceAt(dirty.length / 2).grip < 1.0)

        val simPaved = RaceSim(paved, com.highwaydash.app.game.Garage.cars.first(), WeatherType.CLEAR, TrafficLevel.NORMAL)
        val simDirt = RaceSim(dirty, com.highwaydash.app.game.Garage.cars.first(), WeatherType.CLEAR, TrafficLevel.NORMAL)
        assertTrue("그립", simDirt.effectiveGrip < simPaved.effectiveGrip)
        assertTrue(simDirt.unpavedNow && !simPaved.unpavedNow)

        repeat(60 * 18) {
            simPaved.step(1.0 / 60.0)
            simDirt.step(1.0 / 60.0)
        }
        assertTrue(
            "비포장 최고 속도 제한: ${simDirt.speedKmh} vs ${simPaved.speedKmh}",
            simDirt.speedKmh < simPaved.speedKmh * 0.95,
        )
        // 노면이 거칠어 차체가 흔들린다.
        assertTrue("노면 진동", simDirt.shake > 0.0)
    }
}
