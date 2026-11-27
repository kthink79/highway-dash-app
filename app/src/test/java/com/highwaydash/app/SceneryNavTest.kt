package com.highwaydash.app

import com.highwaydash.app.game.CurveDir
import com.highwaydash.app.game.NavProjection
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.FallbackRoutes
import com.highwaydash.app.route.SceneryHash
import com.highwaydash.app.route.SceneryKind
import com.highwaydash.app.route.SceneryPlanner
import com.highwaydash.app.route.Track
import com.highwaydash.app.route.TrackBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v0.2.0 신규 기능 검증: 코스별 지형 프로파일(풍경)과 내비 미니맵 투영.
 */
class SceneryNavTest {

    @Test
    fun `내장 12개 구간 모두 지형 스크립트를 갖는다`() {
        val ids = SceneryPlanner.scriptedIds()
        assertEquals("지형 표 구간 수", 12, ids.size)
        for (seg in FallbackRoutes.segments) {
            assertTrue("지형 스크립트 없음: ${seg.id}", ids.contains(seg.id))
        }
    }

    @Test
    fun `지형 구간은 코스 전체를 빈틈없이 덮는다`() {
        for (seg in FallbackRoutes.segments.take(3)) {
            for (t in FallbackRoutes.tracks(seg)) {
                val sc = t.scenery
                assertTrue("구간 존재 (${t.id})", sc.zones.size >= 3)
                assertEquals("시작", 0.0, sc.zones.first().fromS, 1e-6)
                assertEquals("끝", t.length, sc.zones.last().toS, 1e-6)
                for (i in 1 until sc.zones.size) {
                    assertEquals("연속 (${t.id} #$i)", sc.zones[i - 1].toS, sc.zones[i].fromS, 1e-6)
                    assertTrue("구간 길이 > 0", sc.zones[i].length > 0.0)
                }
                // 교량·터널은 코스 안에 있어야 하고, 교량은 물이 양쪽(2)이다
                for (b in sc.bridges) {
                    assertTrue("교량 위치 ${b.fromS}~${b.toS} / ${t.length}", b.fromS >= 0.0 && b.toS <= t.length + 1e-6)
                    assertEquals("교량은 양쪽 수면", 2, sc.zoneAt((b.fromS + b.toS) / 2.0).waterSide)
                }
                for (tn in sc.tunnels) {
                    assertTrue("터널 위치", tn.fromS >= 0.0 && tn.toS <= t.length + 1e-6)
                }
                // 지명: 출발·도착 이름이 포함된다
                assertTrue("출발 지명", sc.labels.any { it.text == t.fromName })
                assertTrue("도착 지명", sc.labels.any { it.text == t.toName })
                assertTrue("지명은 거리순", sc.labels.zipWithNext().all { (a, b) -> a.s <= b.s })
                // 지형 가중치는 0~1이고 안쪽에서 1이 된다
                val mid = sc.zones[sc.zones.size / 2]
                val center = (mid.fromS + mid.toS) / 2.0
                assertTrue("중앙 가중치", sc.weightAt(center, mid.kind) > 0.99)
                assertTrue("범위", sc.weightAt(center, mid.kind) in 0.0..1.0)
            }
        }
    }

    @Test
    fun `강변과 해안 구간에는 물이 한쪽에 있다`() {
        val jamsil = FallbackRoutes.segments.first { it.id == "jamsil-misa" }
        val t = FallbackRoutes.tracks(jamsil).first()
        val water = t.scenery.zones.filter {
            it.kind == SceneryKind.RIVER || it.kind == SceneryKind.COAST
        }
        assertTrue("한강 구간 존재", water.isNotEmpty())
        assertTrue("물 방향 설정", water.all { it.waterSide == 1 || it.waterSide == -1 })
        assertTrue("교량 존재", t.scenery.bridges.isNotEmpty())
    }

    @Test
    fun `표에 없는 실시간 경로도 지형이 생성된다`() {
        val t = TrackBuilder.build(
            id = "live-anywhere#1", label = "코스 1", fromName = "출발", toName = "도착",
            route = TestTracks.wavyRoute(6000.0),
        )
        val sc = t.scenery
        assertEquals(0.0, sc.zones.first().fromS, 1e-6)
        assertEquals(t.length, sc.zones.last().toS, 1e-6)
        assertTrue("지형 종류가 정해진다", sc.zones.all { it.kind in SceneryKind.entries })
        assertEquals("이름 라벨", 2, sc.labels.size)
        // 같은 입력이면 항상 같은 지형(결정적)
        val t2 = TrackBuilder.build(
            id = "live-anywhere#1", label = "코스 1", fromName = "출발", toName = "도착",
            route = TestTracks.wavyRoute(6000.0),
        )
        assertEquals(sc.zones.map { it.kind }, t2.scenery.zones.map { it.kind })
    }

    @Test
    fun `지형 해시는 같은 입력에 같은 값을 준다`() {
        for (i in 0 until 20) {
            assertEquals(SceneryHash.unit(i, 7), SceneryHash.unit(i, 7), 0.0)
            assertTrue("0~1", SceneryHash.unit(i, 7) in 0.0..1.0)
            assertTrue("능선 0~1", SceneryHash.ridge(i * 0.37 - 3.0, 1.3) in 0.0..1.0)
        }
    }

    @Test
    fun `미니맵 경로는 진행 방향이 위로 오고 곡선을 따라 휜다`() {
        val straight = TestTracks.straight(5000.0)
        val pts = NavProjection.routePath(
            track = straight, s = 500.0, lateral = 0.0,
            aheadM = 300.0, behindM = 60.0, pxPerMeter = 0.5f,
            anchorX = 100f, anchorY = 200f, stepM = 10.0,
        )
        assertTrue("점 개수", pts.size > 10)
        val ahead = pts.filter { it.s > 520.0 }
        assertTrue("앞쪽은 위(y 감소)", ahead.all { it.y < 200f })
        assertTrue("직선은 x가 거의 그대로", ahead.all { abs(it.x - 100f) < 0.5f })

        val curved = TestTracks.curved(200.0, 90.0)
        val cp = NavProjection.routePath(
            track = curved, s = 0.0, lateral = 0.0,
            aheadM = 300.0, behindM = 10.0, pxPerMeter = 0.5f,
            anchorX = 100f, anchorY = 200f, stepM = 6.0,
        )
        val maxDev = cp.filter { it.s > 30.0 }.maxOf { abs(it.x - 100f) }
        assertTrue("커브가 지도에 반영된다: $maxDev", maxDev > 20f)
        // 우회전(곡률 +)이면 지도에서도 오른쪽(+x)으로 휜다
        assertTrue("우회전 방향", cp.maxByOrNull { it.s }!!.x > 100f)
    }

    @Test
    fun `다음 커브 안내가 방향과 거리를 알려준다`() {
        val curved = TestTracks.curved(200.0, 90.0)
        val c = NavProjection.nextCurve(curved, 0.0)
        assertEquals("우커브", CurveDir.RIGHT, c.dir)
        assertTrue("거리 ${c.distanceM}", c.distanceM in 10.0..120.0)
        assertTrue("반경 ${c.radiusM}", c.radiusM in 150.0..260.0)
        assertTrue("권장 속도 ${c.recommendedKmh}", c.recommendedKmh in 40.0..200.0)

        val straight = TestTracks.straight(5000.0)
        val none = NavProjection.nextCurve(straight, 100.0)
        assertEquals("직선", CurveDir.NONE, none.dir)
        assertTrue("거리 없음", none.distanceM.isInfinite())

        val right = TestTracks.curved(180.0, 90.0)
        val left = Track(
            id = "left", label = "코스 2", fromName = "A", toName = "B",
            roadClass = right.roadClass, lanes = right.lanes, laneWidthM = right.laneWidthM,
            points = right.points.map {
                it.copy(x = -it.x, heading = -it.heading, curvature = -it.curvature)
            },
            difficulty = right.difficulty, source = right.source,
            realDistanceMeters = right.realDistanceMeters, meanSpeedKmh = right.meanSpeedKmh,
            startPoint = right.startPoint, endPoint = right.endPoint,
        )
        assertEquals("좌커브", CurveDir.LEFT, NavProjection.nextCurve(left, 0.0).dir)
    }

    @Test
    fun `룸미러는 같은 차선 후방 차를 잡고 옆 차선은 무시한다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 55, startSpeed = 30.0, trafficEnabled = false,
        )
        assertEquals("뒤에 차 없음", Double.POSITIVE_INFINITY, NavProjection.nearestBehindDistance(sim), 0.0)
        sim.traffic.add(
            TrafficVehicle(
                id = 8101, s = sim.s - 18.0, laneF = 1.0, targetLane = 1, speed = 34.0,
                kind = TrafficKind.SEDAN, colorSeed = 1,
            )
        )
        assertEquals("같은 차선 후방 거리", 18.0, NavProjection.nearestBehindDistance(sim), 1e-6)
        assertTrue("따라붙는 차", NavProjection.closingChasers(sim, 40.0) >= 1)
        sim.traffic.add(
            TrafficVehicle(
                id = 8102, s = sim.s - 12.0, laneF = 2.0, targetLane = 2, speed = 40.0,
                kind = TrafficKind.SEDAN, colorSeed = 2,
            )
        )
        assertEquals("옆 차선은 제외", 18.0, NavProjection.nearestBehindDistance(sim), 1e-6)
        assertNotNull(sim.track.scenery)
    }
}
