package com.highwaydash.app

import com.highwaydash.app.game.DriverRoster
import com.highwaydash.app.game.GhostRun
import com.highwaydash.app.game.GhostSample
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.ItemType
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.ResultCalculator
import com.highwaydash.app.game.RoadItem
import com.highwaydash.app.game.TireType
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.9.6 패치 회귀 테스트 — 검토에서 찾은 수치·판정 버그를 고정한다. */
class V096PatchTest {

    private fun sim(
        startSpeed: Double = 30.0,
        driver: com.highwaydash.app.game.DriverSpec = DriverRoster.NONE,
    ): RaceSim = RaceSim(
        TestTracks.straight(30000.0, lanes = 3),
        TestTracks.testCar,
        WeatherType.CLEAR,
        TrafficLevel.NORMAL,
        seed = 96,
        startSpeed = startSpeed,
        trafficEnabled = false,
        driver = driver,
    )

    @Test
    fun `ADAS 속도 상한은 앞차 속도 제곱 기준으로 계산한다`() {
        // 앞차 30m/s, 범퍼 간격 14m(여유 10m) → 올바른 상한 sqrt(30^2+2*26*10)=37.7m/s.
        // 예전 식(30+sqrt(520)=52.8)에서는 50m/s 로 달려도 감속하지 않았다.
        val s = sim(startSpeed = 50.0)
        s.traffic.add(
            TrafficVehicle(
                id = 9601, s = s.s + 18.5, laneF = 1.0, targetLane = 1,
                speed = 30.0, kind = TrafficKind.SEDAN, colorSeed = 1,
            )
        )
        assertTrue(s.activateItem(ItemType.ADAS))
        s.step(1.0 / 60.0, Input())
        assertTrue("상한 초과라 감속해야 한다: ${s.speed}", s.speed < 50.0)
    }

    @Test
    fun `사이에 다른 차선 차가 있어도 같은 차로 겹침을 분리한다`() {
        val s = sim()
        fun car(id: Int, atS: Double, lane: Int) = TrafficVehicle(
            id = id, s = atS, laneF = lane.toDouble(), targetLane = lane,
            speed = 30.0, kind = TrafficKind.SEDAN, colorSeed = id,
        )
        val a = car(9611, 100.0, 1)
        val b = car(9612, 102.0, 0) // 다른 차선 — 정렬 이웃 검사만으로는 A·C 를 놓친다
        val c = car(9613, 103.0, 1)
        s.traffic.addAll(listOf(a, b, c))
        s.step(1.0 / 60.0, Input())
        assertTrue("A·C 간격 ${c.s - a.s}", c.s - a.s >= 4.7)
    }

    @Test
    fun `견인으로 거리가 뒤로 점프한 고스트도 시간 비교가 맞는다`() {
        val run = GhostRun(
            trackId = "t", carId = "coupe", carName = "쿠페", timeSeconds = 30.0,
            samples = listOf(
                GhostSample(0.0, 0.0, 0.0),
                GhostSample(10.0, 500.0, 0.0),
                GhostSample(12.0, 340.0, 0.0), // 견인 -160m
                GhostSample(22.0, 500.0, 0.0),
                GhostSample(30.0, 900.0, 0.0),
            ),
        )
        // 500m 지점은 마지막으로 지난 22초가 기준이다.
        assertEquals(22.0, run.timeAtS(500.0)!!, 1e-6)
        assertEquals(17.0, run.timeAtS(420.0)!!, 1e-6)
    }

    @Test
    fun `저프레임에서도 아이템을 뛰어넘지 않고 줍는다`() {
        val s = sim(startSpeed = 30.0)
        s.items.add(RoadItem(9621, s.s + 2.0, 0.0, ItemType.COIN))
        s.step(0.25, Input()) // 한 프레임에 약 7.6m 이동 — 끝 위치만 보면 판정 밖
        assertTrue("코인 획득 ${s.coins}", s.coins >= 1)
    }

    @Test
    fun `최고속도를 넘는 속도는 순간적으로 잘리지 않고 서서히 줄어든다`() {
        // 니트로 종료·비포장 진입으로 vMax 가 낮아진 상황과 같은 조건.
        val s = sim(startSpeed = 90.0) // 테스트카 최고속 70m/s
        s.step(1.0 / 60.0, Input())
        assertTrue("한 프레임에 70으로 잘리면 안 된다: ${s.speed}", s.speed > 85.0)
        repeat(60 * 10) { s.step(1.0 / 60.0, Input()) }
        assertTrue("결국 최고속 근처로 수렴: ${s.speed}", s.speed in 65.0..71.0)
    }

    @Test
    fun `견인 후 내구도는 최대 내구도의 45퍼센트로 회복한다`() {
        val s = sim(driver = DriverRoster.RENA) // 최대 내구도 130
        var steps = 0
        while (s.tows == 0 && steps < 60 * 240) {
            s.step(1.0 / 60.0, Input(steer = 1.0))
            steps++
        }
        assertEquals("견인 발생", 1, s.tows)
        assertEquals(RaceStatus.RUNNING, s.status)
        assertEquals(130.0 * 0.45, s.hp, 0.01)
    }

    @Test
    fun `기준 시간은 결승선까지만 재고 타이어를 반영한다`() {
        val straight = TestTracks.straight(5000.0)
        val par = ResultCalculator.parSeconds(straight, TestTracks.testCar, WeatherType.CLEAR)
        // 결승선(4868m) / (70*0.95) = 73.2초. runout 130m 를 포함하면 75.2초가 된다.
        assertTrue("par=$par", par in 72.0..74.0)

        val curve = TestTracks.curved(200.0, sweepDeg = 720.0)
        val snowBase = ResultCalculator.parSeconds(
            curve, TestTracks.testCar, WeatherType.SNOW, TireType.ALL_SEASON,
        )
        val snowTire = ResultCalculator.parSeconds(
            curve, TestTracks.testCar, WeatherType.SNOW, TireType.SNOW,
        )
        assertTrue("스노우 타이어면 기준 시간도 빨라진다", snowTire < snowBase)
    }
}
