package com.highwaydash.app

import com.highwaydash.app.core.GeoPoint
import com.highwaydash.app.route.FallbackRoutes
import com.highwaydash.app.route.LanePlanner
import com.highwaydash.app.route.LaneSample
import com.highwaydash.app.route.LaneSource
import com.highwaydash.app.route.RouteGeometry
import com.highwaydash.app.route.RouteSource
import com.highwaydash.app.route.SceneryKind
import com.highwaydash.app.route.SceneryPlanner
import com.highwaydash.app.route.TrackBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.3.0 검증: 실제 차선 수 프로파일(넓어짐·좁아짐)과 급격한 꺾임 제거.
 */
class LaneAndCurveTest {

    @Test
    fun `차선은 55m smoothstep으로 부드럽게 넓어진다`() {
        val p = LanePlanner.build(
            length = 2000.0,
            baseLanes = 3,
            laneWidthM = 3.5,
            samples = listOf(LaneSample(0.0, 3.0), LaneSample(1000.0, 5.0)),
        )
        assertEquals("시작 차선", 3.0, p.lanesAt(0.0), 1e-6)
        assertEquals("끝 차선", 5.0, p.lanesAt(2000.0), 1e-6)
        // 두 번째 표본(1000m)이 새 차선 수의 시작점이다. 그 전후 55m가 전이 구간
        assertEquals("전이 중심", 4.0, p.lanesAt(1000.0), 0.08)
        // 테이퍼(55m) 밖은 원래 차선 수 그대로
        assertEquals("테이퍼 이전", 3.0, p.lanesAt(960.0), 0.01)
        assertEquals("테이퍼 이후", 5.0, p.lanesAt(1040.0), 0.01)

        // 단조 증가 + 1m당 변화율 제한(2차선/55m)
        var prev = p.lanesAt(0.0)
        var s = 1.0
        while (s <= 2000.0) {
            val v = p.lanesAt(s)
            assertTrue("단조 증가 ($s)", v >= prev - 1e-9)
            assertTrue("급격한 변화 없음 ($s: $prev -> $v)", v - prev <= 2.0 * 1.5 / 55.0 + 0.01)
            prev = v
            s += 1.0
        }
        // 도로 폭도 같이 넓어진다
        assertEquals("3차선 폭", 3 * 3.5, p.halfWidthAt(0.0) * 2, 1e-6)
        assertEquals("5차선 폭", 5 * 3.5, p.halfWidthAt(2000.0) * 2, 1e-6)
        val tr = p.transitions.single()
        assertTrue("전이 확장", tr.widens)
        assertEquals(55.0, tr.taperM, 1e-9)
    }

    @Test
    fun `차선 감소 전이는 좁아짐으로 표시되고 표지판 위치가 앞선다`() {
        val p = LanePlanner.build(
            length = 3000.0,
            baseLanes = 4,
            laneWidthM = 3.6,
            samples = listOf(LaneSample(0.0, 4.0), LaneSample(1500.0, 3.0)),
        )
        val tr = p.transitions.single()
        assertTrue("좁아짐", tr.narrows)
        assertEquals(3.0, tr.toLanes, 1e-9)
        assertTrue("경고 표지판은 합류 시작보다 앞", tr.signAtS < tr.s)
        assertEquals("합류 지점 앞 130m 안내", tr, p.transitionNear(tr.s - tr.taperM / 2.0 - 20.0, 120.0))
    }

    @Test
    fun `지형에서 합성한 차선 변화가 내장 코스에 들어간다`() {
        val scenery = SceneryPlanner.build(
            segmentId = "gangnam-pangyo",
            fromName = "강남역",
            toName = "판교",
            length = 15400.0,
            meanSpeedKmh = 74.0,
            lanes = 4,
            points = TestTracks.straight(15400.0, lanes = 4).points,
        )
        val samples = LanePlanner.synthesizeSamples(15400.0, 4, scenery)
        assertTrue("표본 3개 이상", samples.size >= 3)
        val p = LanePlanner.build(15400.0, 4, 3.6, samples, scenery)
        assertTrue("차선 변화 존재", p.transitions.size >= 2)
        assertTrue("넓어지는 구간", p.transitions.any { it.widens })
        assertTrue("차선 범위", p.maxLanes > p.minLanes)
        // 지명(IC) 없는 경로도 3km 이상이면 변화가 생긴다
        val plain = LanePlanner.synthesizeSamples(6000.0, 3, null)
        assertTrue("단서 없는 경로도 변화", plain.size >= 3)
    }

    @Test
    fun `내장 코스는 실제 차선 범위와 전이를 갖는다`() {
        var checked = 0
        for (seg in FallbackRoutes.segments.take(6)) {
            val track = FallbackRoutes.tracks(seg).first()
            val min = track.laneProfile.minLanes
            val max = track.laneProfile.maxLanes
            assertTrue("차선 범위 ${track.id}: $min~$max", min in 2.0..5.0 && max in 3.0..7.0)
            assertTrue("차선 변화 구간 ${track.id}", track.laneProfile.transitions.isNotEmpty())
            assertTrue("차선 범위 라벨 ${track.laneRangeLabel}", track.laneRangeLabel.contains("차선"))
            // 포인트마다 실제 프로파일 값이 들어 있다
            for (i in 0 until track.points.size step 97) {
                val pt = track.points[i]
                assertEquals("포인트 차선 ${track.id}@${pt.s}", track.lanesAt(pt.s), pt.lanes, 1e-6)
                assertEquals("포인트 반폭", track.halfWidthAt(pt.s), pt.halfWidthM, 1e-6)
            }
            // 차선 중심은 그 지점 도로 폭 안에 있다
            val s = track.length * 0.5
            val half = track.halfWidthAt(s)
            for (lane in 0 until track.laneCountAt(s)) {
                val c = track.laneCenterAt(lane.toDouble(), s)
                assertTrue("차선 $lane 중심 $c / 반폭 $half", c > -half - 0.01 && c < half + 0.01)
            }
            checked++
        }
        assertEquals(6, checked)
    }

    @Test
    fun `고리를 잘라낸 뒤에도 급격한 꺾임이 남지 않는다`() {
        // 북쪽 600m -> 6m 옆에서 남쪽 300m(유턴) -> 다시 북쪽 600m
        val loop = loopRoute()
        val track = TrackBuilder.build("loop", "코스 1", "A", "B", loop)
        assertNoKink(track.points.map { it.heading }, "loop")
        assertTrue("주행 가능 길이", track.length > 900.0)
        for (p in track.points) {
            assertTrue("곡률 상한", abs(p.curvature) <= TrackBuilder.MAX_CURVATURE + 1e-9)
        }
    }

    @Test
    fun `내장 실도로 코스에도 90도 꺾임이 없다`() {
        for (seg in FallbackRoutes.segments.take(4)) {
            for (track in FallbackRoutes.tracks(seg)) {
                assertNoKink(track.points.map { it.heading }, track.id)
            }
        }
    }

    @Test
    fun `시각 투영 곡률은 상한에서 부드럽게 포화한다`() {
        val t = TestTracks.curved(radius = 60.0, sweepDeg = 120.0)
        for (f in listOf(0.0, 0.25, 0.5, 0.75, 1.0)) {
            val s = t.length * f
            val raw = abs(t.poseAt(s).curvature)
            val vis = abs(t.visualCurvatureAt(s))
            assertTrue("시각 곡률은 물리 곡률보다 작거나 같다 ($s)", vis <= raw + 1e-9)
            assertTrue("시각 곡률 상한 ($s: $vis)", vis <= 1.0 / 150.0 * 2.2 + 1e-9)
        }
    }

    @Test
    fun `차선 수가 줄면 주행 가능 폭도 줄어든다`() {
        val samples = listOf(
            LaneSample(0.0, 4.0, LaneSource.OFFLINE),
            LaneSample(1200.0, 2.0, LaneSource.OFFLINE),
        )
        val route = TestTracks.straightRoute(2400.0, 70.0)
        val track = TrackBuilder.build(
            id = "lane-narrow",
            label = "코스 1",
            fromName = "A",
            toName = "B",
            route = route.copy(laneSamples = samples),
        )
        assertTrue("시작 폭", track.halfWidthAt(0.0) > track.halfWidthAt(track.length))
        val sim = com.highwaydash.app.game.RaceSim(
            track, TestTracks.testCar, com.highwaydash.app.game.WeatherType.CLEAR,
            com.highwaydash.app.game.TrafficLevel.NORMAL, seed = 9, trafficEnabled = false,
        )
        assertTrue(
            "위치별 주행 폭",
            sim.playableHalfWidthAt(0.0) > sim.playableHalfWidthAt(track.length) + 2.0,
        )
    }

    // ------------------------------------------------------------------ 도우미

    private fun assertNoKink(headings: List<Double>, label: String) {
        var maxJump = 0.0
        for (i in 1 until headings.size) {
            var d = headings[i] - headings[i - 1]
            while (d > PI) d -= 2 * PI
            while (d < -PI) d += 2 * PI
            maxJump = maxOf(maxJump, abs(d))
        }
        // 3m 간격에서 8도(반경 21m 상당)를 넘는 방향 전환은 화면에서 꺾임으로 보인다.
        assertTrue("$label 최대 방향 전환 ${Math.toDegrees(maxJump)}도", Math.toDegrees(maxJump) < 8.0)
    }

    private fun loopRoute(): RouteGeometry {
        val pts = ArrayList<GeoPoint>()
        fun add(x: Double, y: Double) {
            pts.add(GeoPoint(37.0 + y / 110_540.0, 127.0 + x / (111_320.0 * cos(Math.toRadians(37.0)))))
        }
        var y = 0.0
        while (y <= 600.0) { add(0.0, y); y += 20.0 }
        var back = 600.0
        while (back >= 300.0) { add(6.0, back); back -= 20.0 }
        var fwd = 300.0
        while (fwd <= 900.0) { add(6.0, fwd); fwd += 20.0 }
        // 사인 곡선 한 번(부드러운 커브 구간도 함께 검증)
        var z = 900.0
        while (z <= 1400.0) { add(6.0 + 40.0 * sin((z - 900.0) / 500.0 * PI), z); z += 20.0 }
        return RouteGeometry(
            id = "loop",
            label = "코스 1",
            fromName = "A",
            toName = "B",
            points = pts,
            distanceMeters = 2000.0,
            durationSeconds = 150.0,
            meanSpeedKmh = 60.0,
            source = RouteSource.OFFLINE,
        )
    }
}
