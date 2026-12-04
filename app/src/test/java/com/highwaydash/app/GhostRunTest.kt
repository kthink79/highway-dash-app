package com.highwaydash.app

import com.highwaydash.app.game.GhostCodec
import com.highwaydash.app.game.GhostRecorder
import com.highwaydash.app.game.GhostRun
import com.highwaydash.app.game.GhostSample
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.abs

/**
 * v0.5.0 검증: 타임 어택 베스트 런 고스트의 궤적 보간·비교·저장 문자열 왕복과,
 * 실제 주행 시뮬레이션이 궤적을 모으는지.
 */
class GhostRunTest {

    private fun sampleRun(): GhostRun = GhostRun(
        trackId = "live-강남역-판교#1",
        carId = "coupe",
        carName = "스포츠 쿠페",
        timeSeconds = 60.0,
        samples = listOf(
            GhostSample(0.0, 0.0, 0.0),
            GhostSample(10.0, 200.0, -1.5),
            GhostSample(20.0, 420.0, 1.0),
            GhostSample(35.0, 800.0, 3.5),
            GhostSample(60.0, 1300.0, 0.0),
        ),
        recordedAt = 1_700_000_000_000L,
    )

    @Test
    fun `표본 사이는 선형 보간하고 범위를 벗어나면 끝값으로 고정한다`() {
        val run = sampleRun()
        val mid = run.poseAt(5.0)!!
        assertEquals(5.0, mid.t, 1e-9)
        assertEquals(100.0, mid.s, 1e-6)
        assertEquals(-0.75, mid.lateral, 1e-6)

        assertEquals(0.0, run.sAt(-3.0), 1e-9)
        assertEquals(1300.0, run.sAt(999.0), 1e-9)
        assertEquals("마지막 횡위치", 0.0, run.lateralAt(999.0), 1e-9)

        // t 가 유한하지 않으면 첫 표본(=출발점)
        assertEquals(0.0, run.poseAt(Double.NaN)!!.s, 1e-9)
    }

    @Test
    fun `같은 거리에서의 시간 차이로 앞섬·뒤짐을 판단한다`() {
        val run = sampleRun()
        // 고스트는 200m 를 10초에 지났다.
        assertEquals(10.0, run.timeAtS(200.0)!!, 1e-6)
        assertTrue("12초에 200m → 2초 뒤짐", run.deltaAt(12.0, 200.0)!! > 1.9)
        assertTrue("8초에 200m → 2초 앞섬", run.deltaAt(8.0, 200.0)!! < -1.9)
        assertNull("아직 오지 않은 지점", run.timeAtS(5000.0))

        assertEquals("2.5초 느림", 2.5, run.finishDelta(62.5), 1e-9)
        assertTrue("음수면 더 빠름", run.finishDelta(58.0) < 0.0)
    }

    @Test
    fun `저장 문자열 왕복 — 소수점 쉼표 로케일에서도 그대로 읽힌다`() {
        val original = Locale.getDefault()
        try {
            // 독일식(소수점 ',') 환경에서도 저장 형식은 '.' 이어야 한다.
            Locale.setDefault(Locale.GERMANY)
            val run = sampleRun()
            val raw = GhostCodec.encode(run)
            assertFalse("소수점 쉼표 금지", raw.contains("1300,0") || raw.contains("200,0"))
            assertTrue("점 소수점 사용", raw.contains("1300.0"))
            val back = GhostCodec.decode(raw)
            assertNotNull(back)
            assertTrue("왕복 동일", GhostCodec.approximatelyEqual(run, back))
            assertEquals(run.samples.size, back!!.samples.size)
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `표본이 2개 미만이거나 깨진 문자열이면 고스트를 만들지 않는다`() {
        assertNull(GhostRecorder.of("t", "c", "n", 10.0, emptyList()))
        assertNull(GhostRecorder.of("t", "c", "n", 10.0, listOf(GhostSample(0.0, 0.0, 0.0))))
        assertNull(GhostRecorder.of("t", "c", "n", 0.0, sampleRun().samples))
        assertNull(GhostCodec.decode(null))
        assertNull(GhostCodec.decode(""))
        assertNull(GhostCodec.decode("v1|t|c|n|not-a-number|2\n0,0,0"))
        assertNull(GhostCodec.decode("garbage"))
        // 표본 수는 헤더와 달라도 읽을 수 있는 것만 쓴다.
        assertNotNull(GhostCodec.decode("v1|t|c|n|12.5|2\n0.0,0.0,0.0\n1.0,10.0,0.5"))
    }

    @Test
    fun `주행 시뮬레이션이 궤적을 모아 고스트를 만들 수 있다`() {
        val sim = RaceSim(
            TestTracks.straight(2500.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 7, trafficEnabled = false, collectGhost = true,
        )
        var t = 0.0
        while (t < 120.0 && sim.status != RaceStatus.FINISHED) {
            sim.step(1.0 / 60.0, Input())
            t += 1.0 / 60.0
        }
        assertEquals(RaceStatus.FINISHED, sim.status)
        assertTrue("표본이 쌓였다: ${sim.trajectory.size}", sim.trajectory.size > 5)
        // 시간·거리 모두 증가(단조)해야 보간이 어긋나지 않는다.
        for (i in 1 until sim.trajectory.size) {
            assertTrue("t 증가", sim.trajectory[i].t >= sim.trajectory[i - 1].t)
            assertTrue("s 증가", sim.trajectory[i].s >= sim.trajectory[i - 1].s)
        }
        val run = GhostRecorder.of(
            trackId = sim.track.id,
            carId = sim.car.id,
            carName = sim.car.name,
            timeSeconds = sim.totalTime,
            samples = sim.trajectory,
        )
        assertNotNull(run)
        assertTrue(run!!.valid)
        assertEquals(sim.track.id, run.trackId)
        assertTrue("첫 표본은 출발 직후", abs(run.samples.first().s) < 30.0)
        assertTrue("마지막 표본은 결승 근처", run.samples.last().s > sim.track.finishS - 60.0)
    }

    @Test
    fun `궤적을 모으지 않는 주행은 표본을 남기지 않는다`() {
        val sim = RaceSim(
            TestTracks.straight(1200.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 8, trafficEnabled = false,
        )
        var t = 0.0
        while (t < 30.0 && sim.status != RaceStatus.FINISHED) {
            sim.step(1.0 / 60.0, Input())
            t += 1.0 / 60.0
        }
        assertTrue(sim.trajectory.isEmpty())
    }
}
