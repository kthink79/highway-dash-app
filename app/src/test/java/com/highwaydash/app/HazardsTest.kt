package com.highwaydash.app

import com.highwaydash.app.game.Hazard
import com.highwaydash.app.game.HazardKind
import com.highwaydash.app.game.Hazards
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.TireType
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.5.0 검증: 돌발 기상·야간 터널 계획이 코스 안에 규칙적으로 놓이는지,
 * 그 구간에서 스노우 타이어·헤드라이트·보조 주행이 실제로 체감 차이를 만드는지.
 */
class HazardsTest {

    private fun run(sim: RaceSim, seconds: Double, untilS: Double = Double.MAX_VALUE) {
        var t = 0.0
        val dt = 1.0 / 60.0
        while (t < seconds && sim.status != RaceStatus.FINISHED && sim.s < untilS) {
            sim.step(dt, Input())
            t += dt
        }
    }

    @Test
    fun `계획은 코스 길이에 맞는 개수로 코스 안에 들어온다`() {
        assertTrue("아주 짧은 코스는 이벤트 없음", Hazards.plan(700.0, 1L, WeatherType.CLEAR).isEmpty())
        val short = Hazards.plan(1800.0, 3L, WeatherType.CLEAR)
        assertEquals(1, short.size)
        val long = Hazards.plan(6000.0, 5L, WeatherType.CLEAR)
        assertEquals(2, long.size)

        for ((len, plan) in listOf(1800.0 to short, 6000.0 to long)) {
            var prevEnd = -1.0
            for (h in plan) {
                assertTrue("시작이 코스 안", h.startS >= Hazards.HEAD_MARGIN_M - 1e-6)
                assertTrue("끝이 코스 안", h.endS <= len + 1e-6)
                assertTrue("구간 길이", h.lengthM >= 260.0)
                if (prevEnd >= 0.0) {
                    assertTrue("구간 사이 간격", h.startS >= prevEnd + Hazards.MIN_GAP_M - 1e-6)
                }
                prevEnd = h.endS
            }
        }
    }

    @Test
    fun `같은 코스는 늘 같은 계획이고 코스가 다르면 달라진다`() {
        val a1 = Hazards.forTrack("live-강남역-판교#1", 5000.0, WeatherType.CLEAR)
        val a2 = Hazards.forTrack("live-강남역-판교#1", 5000.0, WeatherType.CLEAR)
        assertEquals(a1, a2)
        assertTrue(a1.isNotEmpty())
        val variants = (0 until 12).map { i ->
            Hazards.forTrack("course-$i", 5000.0, WeatherType.CLEAR).map { it.kind }
        }.toSet()
        assertTrue("코스마다 조합이 갈린다: $variants", variants.size >= 2)
    }

    @Test
    fun `기본 날씨가 비나 눈이면 같은 성격의 이벤트가 먼저 나온다`() {
        assertEquals(HazardKind.STORM, Hazards.kindOrder(0L, WeatherType.RAIN, 2).first())
        assertEquals(HazardKind.BLIZZARD, Hazards.kindOrder(0L, WeatherType.SNOW, 2).first())
        val storm = Hazards.plan(4000.0, 0L, WeatherType.RAIN).first()
        assertEquals(HazardKind.STORM, storm.kind)
        assertNotNull("폭우는 비 화면 효과를 쓴다", storm.kind.weather)
        assertEquals(WeatherType.RAIN, storm.kind.weather)
        assertNull("야간 터널은 기존 날씨를 유지한다", HazardKind.NIGHT_TUNNEL.weather)
        assertTrue(HazardKind.NIGHT_TUNNEL.night)
        assertFalse(HazardKind.BLIZZARD.night)
    }

    @Test
    fun `폭우 구간에서는 그립이 떨어지고 스노우 타이어가 그 패널티를 없앤다`() {
        val plan = listOf(Hazard(HazardKind.STORM, 300.0, 1600.0))
        val allSeason = RaceSim(
            TestTracks.straight(3000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 11, trafficEnabled = false, hazardPlan = plan,
        )
        val snow = RaceSim(
            TestTracks.straight(3000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 11, trafficEnabled = false,
            tire = TireType.SNOW, hazardPlan = plan,
        )
        // 구간 밖에서는 두 차의 그립이 같다(사계절 = 맑은 노면 1.0, 스노우는 맑은 노면 1.0).
        assertEquals(allSeason.effectiveGrip, snow.effectiveGrip, 1e-6)

        run(allSeason, 30.0, untilS = 700.0)
        run(snow, 30.0, untilS = 700.0)
        assertNotNull("폭우 구간에 들어왔다", allSeason.hazardNow)
        assertEquals(HazardKind.STORM, allSeason.hazardNow!!.kind)
        assertEquals("화면 날씨도 비로 바뀐다", WeatherType.RAIN, allSeason.weatherNow)

        assertTrue(
            "사계절 타이어는 폭우에서 그립이 떨어진다: ${allSeason.effectiveGrip}",
            allSeason.effectiveGrip < 0.95,
        )
        assertTrue(
            "스노우 타이어가 그립을 지킨다: ${snow.effectiveGrip}",
            snow.effectiveGrip > allSeason.effectiveGrip + 0.2,
        )
        assertTrue("같은 구간을 지났다", allSeason.s > 300.0)
    }

    @Test
    fun `야간 터널은 자동으로 헤드라이트를 켜고 끄면 시야와 속도가 떨어진다`() {
        val plan = listOf(Hazard(HazardKind.NIGHT_TUNNEL, 0.0, 3000.0))
        val sim = RaceSim(
            TestTracks.straight(3000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 13, trafficEnabled = false, hazardPlan = plan,
        )
        sim.step(1.0 / 60.0, Input())
        assertTrue(sim.nightNow)
        assertTrue("진입 시 자동 점등", sim.headlightsOn)
        assertTrue("진입 안내", sim.lastEvent.contains(HazardKind.NIGHT_TUNNEL.label))
        val lit = sim.visibilityNow
        assertTrue("헤드라이트를 켜면 시야 유지: $lit", lit > 0.8)

        sim.toggleHeadlights()
        assertFalse(sim.headlightsOn)
        assertTrue("끄면 시야 급감: ${sim.visibilityNow}", sim.visibilityNow < 0.4)

        // 어두운 채로 달리면 속도 상한이 걸린다.
        run(sim, 20.0)
        val capped = TestTracks.testCar.topSpeedMps * RaceSim.LOW_VIS_SPEED_CAP
        assertTrue("속도 제한: ${sim.speedKmh}km/h", sim.speed <= capped + 1.0)

        // 다시 켜면 시야가 돌아오고 더 빠르게 달릴 수 있다.
        sim.toggleHeadlights()
        assertTrue(sim.headlightsOn)
        assertTrue(sim.visibilityNow > 0.8)
        run(sim, 12.0)
        assertTrue("헤드라이트를 켜면 더 빠르다: ${sim.speedKmh}km/h", sim.speed > capped + 2.0)
    }

    @Test
    fun `구간을 벗어나면 헤드라이트는 자동으로 돌아온다`() {
        val plan = listOf(Hazard(HazardKind.NIGHT_TUNNEL, 0.0, 400.0))
        val sim = RaceSim(
            TestTracks.straight(3000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 17, trafficEnabled = false, hazardPlan = plan,
        )
        sim.step(1.0 / 60.0, Input())
        sim.toggleHeadlights()
        assertFalse(sim.headlightsOn)
        run(sim, 40.0, untilS = 900.0)
        assertNull("구간을 지났다", sim.hazardNow)
        assertTrue("구간을 벗어나면 자동 점등", sim.headlightsOn)
        assertFalse(sim.nightNow)
        assertTrue("날씨는 원래대로", sim.weatherNow == WeatherType.CLEAR)
    }

    @Test
    fun `헤드라이트가 필요한 구간을 계획에서 찾아낸다`() {
        // 시드에 따라 야간 터널이 포함된 계획을 찾아 검증한다.
        val plan = (0L..20L)
            .map { Hazards.plan(6000.0, it, WeatherType.CLEAR) }
            .first { p -> p.any { h -> h.kind == HazardKind.NIGHT_TUNNEL } }
        val night = plan.first { it.kind == HazardKind.NIGHT_TUNNEL }
        assertTrue(Hazards.needsHeadlights(plan, night.startS + 10.0))
        assertFalse(Hazards.needsHeadlights(plan, night.startS - 10.0))
        assertFalse(Hazards.needsHeadlights(plan, night.endS + 10.0))
    }
}
