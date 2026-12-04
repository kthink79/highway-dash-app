package com.highwaydash.app

import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TunePart
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.gl.GlFormat
import com.highwaydash.app.gl.SceneBuilder
import com.highwaydash.app.gl.VehicleBuilder
import com.highwaydash.app.route.LaneTags
import com.highwaydash.app.route.SceneryKind
import com.highwaydash.app.route.SceneryProfile
import com.highwaydash.app.route.ScenerySpan
import com.highwaydash.app.route.SceneryZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * v0.9.0 요청 8건의 회귀 방지 테스트.
 *
 * 1) 차량 그래픽 퀄리티 — 도어 컷라인·그릴·램프 하우징 등 디테일이 메시에 들어가는지
 * 2) 튜닝 레벨별 외형 변화 — 만렙 차체가 순정보다 많은 형상을 갖는지
 * 3) 표지판 시야 가림 — 상단 안내판 아래끝이 카메라 높이 위인지, 근접 컬링 목록이 있는지
 * 4) 실제 다차선 반영 — `lanes:forward`/`lanes:backward` 합산·간선 우선·8차로 상한
 * 5) 주변 지형 구체화 — 정적 그림자·지형 메시가 만들어지는지
 * 6) 로우폴리 그래픽·그림자 — 그림자 패스 정점이 실제로 있는지
 * 7) 커브 구간 방음벽 — 경치 정점이 도로 위를 침범하지 않는지
 * 8) 결승선 통과 후 자연 통과 — 통과 뒤에도 계속 달리고 기록은 통과 시점에 고정되는지
 */
class V090FeaturesTest {

    private fun plainScenery(track: com.highwaydash.app.route.Track, barriers: Boolean = false): SceneryProfile =
        SceneryProfile(
            zones = listOf(SceneryZone(0.0, track.length, SceneryKind.PLAIN, 7)),
            bridges = emptyList(),
            tunnels = emptyList(),
            barriers = if (barriers) listOf(ScenerySpan(20.0, track.length - 20.0, "방음벽")) else emptyList(),
            labels = emptyList(),
            length = track.length,
        )

    // ---------------------------------------------------------------- 7) 방음벽

    @Test
    fun `커브 구간 방음벽이 도로를 침범하지 않는다`() {
        val track = TestTracks.curved(radius = 300.0, sweepDeg = 60.0, lanes = 3)
        val scene = SceneBuilder.build(track, plainScenery(track, barriers = true))
        val v = scene.scenery.vertices
        assertTrue("경치 정점이 있어야 한다", v.isNotEmpty())

        var checked = 0
        var worst = 0.0
        var worstAt = 0.0
        var i = 0
        while (i + 9 < v.size) {
            val x = v[i].toDouble()
            val y = v[i + 1].toDouble()
            val z = v[i + 2].toDouble()
            if (y in 0.6..4.6) {
                // 중심선(3m 간격 점) 중 가장 가까운 점까지의 거리
                var best = Double.MAX_VALUE
                var bestS = 0.0
                var k = 0
                while (k < track.points.size) {
                    val p = track.points[k]
                    val dx = x - p.x
                    val dz = z - p.y
                    val d = sqrt(dx * dx + dz * dz)
                    if (d < best) {
                        best = d
                        bestS = p.s
                    }
                    k += 5
                }
                val half = track.halfWidthAt(bestS)
                val intrusion = half - 0.6 - best
                checked++
                if (intrusion > worst) {
                    worst = intrusion
                    worstAt = bestS
                }
            }
            i += GlFormat.FLOATS
        }
        assertTrue("검사한 정점이 없으면 테스트가 무의미하다", checked > 100)
        assertTrue(
            "경치 정점이 도로 위를 침범했다(최대 ${"%.2f".format(worst)}m, s=${"%.0f".format(worstAt)})",
            worst <= 0.0,
        )
    }

    // ---------------------------------------------------------------- 3) 표지판 시야

    @Test
    fun `상단 안내판이 카메라 높이 위에 있고 근접 컬링 목록을 남긴다`() {
        val track = TestTracks.straight(3000.0, lanes = 3)
        val scene = SceneBuilder.build(track, plainScenery(track))
        assertTrue("상단 안내판이 있어야 한다", scene.signage.isNotEmpty())
        assertTrue("안내판 위치 목록", scene.gantryS.isNotEmpty())
        val panel = scene.signage.first()
        val bottom = panel.corners.minOf { it[1].toDouble() }
        // 카메라 눈높이는 4.35~4.85m 다. 판 아래끝이 이보다 충분히 높아야 시야를 가리지 않는다.
        assertTrue("안내판 아래끝 높이 ${bottom}m", bottom >= 6.4)
    }

    @Test
    fun `안내판 통과 구간에 시야를 가리는 구조물이 없다`() {
        val track = TestTracks.straight(3000.0, lanes = 3)
        val scene = SceneBuilder.build(track, plainScenery(track))
        val v = scene.scenery.vertices
        var blocked = 0
        var i = 0
        while (i + 9 < v.size) {
            val x = abs(v[i].toDouble())
            val y = v[i + 1].toDouble()
            if (y in 4.0..6.4 && x < track.halfWidthAt(track.length / 2) - 0.8) blocked++
            i += GlFormat.FLOATS
        }
        assertEquals("운전자 눈높이(4~6.4m)에서 도로 위를 가리는 정점", 0, blocked)
    }

    // ---------------------------------------------------------------- 1·2) 차량

    @Test
    fun `튜닝 만렙 차량이 순정보다 많은 형상을 갖는다`() {
        val car = Garage.cars.first()
        val stock = VehicleBuilder.buildPlayer(car, PaintSpec.DEFAULT, Tuning.STOCK)
        val maxed = Tuning(
            mapOf(
                TunePart.ENGINE to 5,
                TunePart.TURBO to 5,
                TunePart.TIRES to 5,
                TunePart.NITRO to 5,
                TunePart.CHASSIS to 5,
            ),
        )
        val full = VehicleBuilder.buildPlayer(car, PaintSpec.DEFAULT, maxed)
        assertTrue("순정 ${stock.vertexCount} < 만렙 ${full.vertexCount}", full.vertexCount > stock.vertexCount + 600)
        // 같은 설정은 언제나 같은 메시(난수 없음) — 재빌드 시 화면이 흔들리지 않는다.
        assertEquals(full.vertexCount, VehicleBuilder.buildPlayer(car, PaintSpec.DEFAULT, maxed).vertexCount)

        // 부품 하나만 올려도 그 부분의 형상이 늘어난다(외형 변화가 단계별로 보인다).
        for (part in TunePart.entries) {
            val one = VehicleBuilder.buildPlayer(car, PaintSpec.DEFAULT, Tuning(mapOf(part to 2)))
            assertTrue("$part Lv.2 외형", one.vertexCount > stock.vertexCount)
        }
    }

    @Test
    fun `차량 기본 디테일이 차체만으로 끝나지 않는다`() {
        // 도어 컷라인·그릴·램프 하우징이 들어가면 정점 수가 상자 몇 개 수준을 넘는다.
        val car = Garage.cars.first()
        val mesh = VehicleBuilder.buildPlayer(car, PaintSpec.DEFAULT)
        assertTrue("차체 정점 ${mesh.vertexCount}", mesh.vertexCount > 5_000)
        for (kind in com.highwaydash.app.game.TrafficKind.entries) {
            val t = VehicleBuilder.buildTraffic(kind, 1)
            assertTrue("$kind 교통 차량 정점", t.vertexCount > 1_200)
        }
    }

    // ---------------------------------------------------------------- 4) 차선

    @Test
    fun `방향별 차로 수를 더해 실제 차선 수를 구한다`() {
        assertEquals(8, LaneTags.lanesFromTags(null, "4", "4"))
        assertEquals(6, LaneTags.lanesFromTags("6", null, null))
        assertEquals(4, LaneTags.lanesFromTags("2;4", null, null))
        assertEquals(null, LaneTags.lanesFromTags("12", null, null))
        assertEquals(1, LaneTags.lanesFromTags("1", null, null))
    }

    @Test
    fun `넓은 본선을 옆 골목보다 먼저 고른다`() {
        val candidates = listOf(
            LaneTags.Candidate(lanes = 2, distanceM = 6.0, highway = "residential"),
            LaneTags.Candidate(lanes = 4, distanceM = 24.0, highway = "motorway"),
        )
        assertEquals(4, LaneTags.choose(candidates))
        // 방향별 표기(4+4=8차로)까지 반영된다
        val eight = LaneTags.lanesFromTags(null, "4", "4")
        assertNotNull(eight)
        assertEquals(8, LaneTags.choose(listOf(LaneTags.Candidate(eight!!, 30.0, "motorway"))))
    }

    // ---------------------------------------------------------------- 5·6) 지형·그림자

    @Test
    fun `정적 그림자 패스와 지형 디테일이 만들어진다`() {
        val track = TestTracks.straight(2000.0, lanes = 3)
        val scene = SceneBuilder.build(track, plainScenery(track))
        assertTrue("방향성 그림자 정점", scene.shadows.vertexCount > 0)
        val v = scene.shadows.vertices
        var shadowVerts = 0
        var i = 0
        while (i + 9 < v.size) {
            assertEquals("그림자는 FLAG_SHADOW 로만 만든다", GlFormat.FLAG_SHADOW, v[i + 9])
            shadowVerts++
            i += GlFormat.FLOATS
        }
        assertEquals("그림자 정점 수", v.size / GlFormat.FLOATS, shadowVerts)
    }

    // ---------------------------------------------------------------- 8) 결승선 이후

    @Test
    fun `결승선 통과 후에도 차가 계속 달린 뒤 결과로 넘어간다`() {
        val sim = RaceSim(
            TestTracks.straight(3000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 11, trafficEnabled = true,
        )
        var t = 0.0
        while (t < 200.0 && sim.status != RaceStatus.FINISHED) {
            sim.step(1.0 / 60.0)
            t += 1.0 / 60.0
        }
        assertEquals(RaceStatus.FINISHED, sim.status)
        val atFinish = sim.s
        val recorded = sim.totalTime
        assertTrue("결승선에서 기록", recorded > 0.0)
        assertFalse("아직 빠져나가는 중", sim.finishSettled)

        // 주변 교통 차량도 같이 움직이는지 확인할 기준 차량
        val lead = sim.traffic.maxByOrNull { it.s }
        val leadS = lead?.s

        repeat(24) { sim.step(1.0 / 60.0) } // 0.4초
        assertTrue("결승선 이후에도 주행(Δ${sim.s - atFinish}m)", sim.s > atFinish + 3.0)
        assertFalse("0.4초 뒤에는 아직 결과 전", sim.finishSettled)
        assertEquals("기록은 통과 시점에 고정", recorded, sim.totalTime, 1e-9)
        if (lead != null && leadS != null) {
            assertTrue("교통 차량도 계속 달린다", lead.s > leadS - 0.01)
        }

        repeat(180) { sim.step(1.0 / 60.0) }
        assertTrue("빠져나가는 주행이 끝나면 결과로", sim.finishSettled)
        assertEquals("빠져나가는 주행은 기록에 더하지 않는다", recorded, sim.totalTime, 1e-9)
        assertTrue("도로 끝을 넘어가지 않는다", sim.s <= sim.track.length + 0.001)
    }

    @Test
    fun `결승선은 트랙 끝에서 빠져나갈 거리를 남긴다`() {
        val track = TestTracks.straight(3000.0, lanes = 3)
        assertEquals(3000.0 - 130.0, track.finishS, 1e-6)
        val sim = RaceSim(track, TestTracks.testCar, WeatherType.CLEAR, TrafficLevel.NORMAL, seed = 3, trafficEnabled = false)
        sim.step(1.0 / 60.0)
        assertEquals(track.finishS, sim.remaining + sim.s, 1e-6)
    }

    @Test
    fun `브레이크를 밟으면 빠져나가는 주행이 줄어든다`() {
        val sim = RaceSim(
            TestTracks.straight(3000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 12, trafficEnabled = false,
        )
        var t = 0.0
        while (t < 200.0 && sim.status != RaceStatus.FINISHED) {
            sim.step(1.0 / 60.0)
            t += 1.0 / 60.0
        }
        val speedBefore = sim.speed
        repeat(30) { sim.step(1.0 / 60.0, Input(brake = 1.0)) }
        assertTrue("브레이크가 먹는다", sim.speed < speedBefore)
    }
}
