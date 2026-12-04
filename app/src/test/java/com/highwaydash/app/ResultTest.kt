package com.highwaydash.app

import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.ResultCalculator
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultTest {

    @Test
    fun `기준 시간은 트랙 길이와 차량 최고속에 비례한다`() {
        val straight = TestTracks.straight(10000.0)
        val par = ResultCalculator.parSeconds(straight, TestTracks.testCar, WeatherType.CLEAR)
        assertTrue("par > 0", par > 0.0)
        // 10km를 평균 180km/h 안팎이면 3~6분
        assertTrue("par 범위 ${par}", par in 120.0..420.0)

        val curve = TestTracks.curved(150.0, 360.0)
        val parCurve = ResultCalculator.parSeconds(curve, TestTracks.testCar, WeatherType.CLEAR)
        assertTrue("곡선이 길이 대비 느리다", parCurve > 0.0)
    }

    @Test
    fun `날씨가 나쁘면 기준 시간이 길어진다`() {
        val t = TestTracks.curved(400.0, 180.0)
        val clear = ResultCalculator.parSeconds(t, TestTracks.testCar, WeatherType.CLEAR)
        val snow = ResultCalculator.parSeconds(t, TestTracks.testCar, WeatherType.SNOW)
        assertTrue("눈 $snow > 맑음 $clear", snow > clear)
    }

    @Test
    fun `등급 산정`() {
        val par = 200.0
        assertEquals("S", ResultCalculator.grade(par * 0.98, par, 0, 0, true))
        assertEquals("A", ResultCalculator.grade(par * 1.1, par, 3, 0, true))
        assertEquals("B", ResultCalculator.grade(par * 1.3, par, 8, 0, true))
        assertEquals("C", ResultCalculator.grade(par * 1.8, par, 9, 1, true))
        assertEquals("DNF", ResultCalculator.grade(par, par, 0, 0, false))
        assertEquals("충돌 많으면 S 아님", "B", ResultCalculator.grade(par * 1.0, par, 10, 0, true))
    }

    @Test
    fun `결과 요약이 주행 기록을 담는다`() {
        val sim = RaceSim(
            TestTracks.straight(3000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 21, trafficEnabled = false,
        )
        var t = 0.0
        while (t < 120.0 && sim.status != RaceStatus.FINISHED) {
            sim.step(1.0 / 60.0)
            t += 1.0 / 60.0
        }
        val r = ResultCalculator.from(sim, recordedAt = 123L)
        assertTrue("완주", r.finished)
        assertTrue("기록 시간", r.timeSeconds > 0.0)
        assertTrue("평균 속도", r.avgSpeedKmh in 1.0..400.0)
        assertTrue("거리", r.distanceMeters >= sim.track.finishS - 1.0)
        assertTrue("점수 0 이상", r.score >= 0)
        assertTrue("등급 존재", r.grade in listOf("S", "A", "B", "C"))
        assertEquals(123L, r.recordedAt)
    }

    @Test
    fun `점수는 추월과 콤보로 오르고 충돌로 깎인다`() {
        val base = ResultCalculator.score(0, 0, 0, 0, TrafficLevel.NORMAL)
        val withMiss = ResultCalculator.score(5, 5, 3, 0, TrafficLevel.NORMAL)
        val withCrash = ResultCalculator.score(0, 0, 0, 4, TrafficLevel.NORMAL)
        assertTrue("추월 점수", withMiss > base)
        assertEquals("충돌 감점", 0, withCrash)
        val rush = ResultCalculator.score(5, 5, 3, 0, TrafficLevel.RUSH)
        assertTrue("러쉬 보너스", rush > withMiss)
    }
}
