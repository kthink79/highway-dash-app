package com.highwaydash.app

import com.highwaydash.app.core.Geo
import com.highwaydash.app.core.GeoPoint
import com.highwaydash.app.route.DifficultyGrade
import com.highwaydash.app.route.FallbackRouteData
import com.highwaydash.app.route.FallbackRoutes
import com.highwaydash.app.route.TrackBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrackBuilderTest {

    @Test
    fun `내장 경로 DB는 12개 구간에 코스 3개씩 갖는다`() {
        assertEquals(12, FallbackRouteData.segments.size)
        for (seg in FallbackRouteData.segments) {
            assertEquals("구간 ${seg.id}의 코스 수", 3, seg.paths.size)
            for (p in seg.paths) {
                assertTrue("거리 > 5km (${seg.id})", p.distanceMeters > 5000.0)
                assertTrue("이동속도 어노테이션 존재 (${seg.id})", p.meanSpeedKmh > 20.0)
                val pts = Geo.parseEncoded(p.encoded)
                assertTrue("점 10개 이상 (${seg.id})", pts.size >= 10)
                assertTrue("위경도 범위", pts.all { it.lat in 33.0..39.0 && it.lon in 125.0..130.0 })
            }
        }
    }

    @Test
    fun `실도로 경로가 게임 트랙으로 변환된다`() {
        // 대표 구간 4개만 실제 변환(나머지는 위 테스트에서 데이터 무결성만 확인)
        val segments = FallbackRoutes.segments.take(4)
        for (seg in segments) {
            val tracks = FallbackRoutes.tracks(seg)
            assertEquals("코스 3개", 3, tracks.size)
            for (t in tracks) {
                assertTrue("길이 > 5km (${t.id})", t.length > 5000.0)
                assertTrue("실제 거리 대비 55% 이상 (${t.id}: ${t.length}/${t.realDistanceMeters})",
                    t.length > t.realDistanceMeters * 0.55)
                assertTrue("실제 거리 대비 110% 이하", t.length < t.realDistanceMeters * 1.10)
                assertTrue("차선 2~4", t.lanes in 2..4)
                // s는 단조 증가해야 한다
                for (i in 1 until t.points.size) {
                    assertTrue("s 단조 증가 (${t.id} @$i)", t.points[i].s > t.points[i - 1].s)
                }
                assertTrue("난이도 점수 0~1", t.difficulty.score in 0.0..1.0)
                assertTrue("최소 회전반경이 주행 가능(>30m): ${t.difficulty.minRadiusM}",
                    t.difficulty.minRadiusM > 30.0)
                // 곡률 상한
                for (p in t.points) {
                    assertTrue("곡률 상한", abs(p.curvature) <= TrackBuilder.MAX_CURVATURE + 1e-9)
                }
                // 시작/끝 좌표가 실제 경로와 일치
                assertTrue(Geo.distanceMeters(t.startPoint, t.endPoint) > 1000.0)
            }
        }
    }

    @Test
    fun `직선 경로는 난이도 하, 굽은 경로는 더 어렵다`() {
        val straight = TrackBuilder.build(
            id = "s", label = "코스 1", fromName = "A", toName = "B",
            route = TestTracks.straightRoute(4000.0, meanSpeedKmh = 70.0),
        )
        val wavy = TrackBuilder.build(
            id = "w", label = "코스 2", fromName = "A", toName = "B",
            route = TestTracks.wavyRoute(4000.0),
        )
        assertEquals(DifficultyGrade.EASY, straight.difficulty.grade)
        assertTrue("굽은 경로가 더 높은 난이도", wavy.difficulty.score > straight.difficulty.score)
        assertNotEquals(DifficultyGrade.EASY, wavy.difficulty.grade)
        assertTrue("굽은 경로의 회전량", wavy.difficulty.turnPerKmDeg > 20.0)
    }

    @Test
    fun `직선 경로의 곡률은 거의 0이다`() {
        val t = TrackBuilder.build("s", "코스 1", "A", "B", TestTracks.straightRoute(3000.0))
        val maxK = t.points.maxOf { abs(it.curvature) }
        assertTrue("최대 곡률 $maxK", maxK < 0.002)
        // 좌표도 거의 직선
        for (p in t.points) {
            assertTrue("좌우 흔들림 ${p.x}", abs(p.x) < 5.0)
        }
    }

    @Test
    fun `트랙 위 임의 지점 조회가 정상 동작한다`() {
        val t = TrackBuilder.build("s", "코스 1", "A", "B", TestTracks.wavyRoute(3000.0))
        for (f in listOf(0.0, 0.13, 0.5, 0.87, 1.0)) {
            val s = t.length * f
            val pose = t.poseAt(s)
            assertTrue("유한 좌표", pose.x.isFinite() && pose.y.isFinite() && pose.heading.isFinite())
            assertTrue("곡률 상한", abs(pose.curvature) <= TrackBuilder.MAX_CURVATURE + 1e-9)
        }
        // 차선 중앙값은 도로 폭 안에 있어야 한다
        val half = t.width / 2
        for (lane in 0 until t.lanes) {
            val c = t.laneCenterM(lane)
            assertTrue("차선 $lane 중심 $c", c > -half && c < half)
        }
    }

    @Test
    fun `경로 거리 계산이 실제 스케일과 맞는다`() {
        val a = GeoPoint(37.4979, 127.0276) // 강남역
        val b = GeoPoint(37.2636, 127.0286) // 수원
        val d = Geo.distanceMeters(a, b)
        assertTrue("직선거리 ${d}m", d in 25_000.0..27_000.0)
    }
}
