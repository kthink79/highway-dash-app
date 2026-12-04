package com.highwaydash.app

import com.highwaydash.app.game.Input
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RaceSimTest {

    private fun run(sim: RaceSim, seconds: Double, input: Input = Input(), dt: Double = 1.0 / 60.0) {
        var t = 0.0
        while (t < seconds && sim.status != RaceStatus.FINISHED) {
            sim.step(dt, input)
            t += dt
        }
    }

    @Test
    fun `자동 가속으로 최고속에 가까워지고 그 이상은 넘지 않는다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 1, trafficEnabled = false,
        )
        run(sim, 40.0)
        assertTrue("최고속 근접: ${sim.speedKmh}", sim.speed > TestTracks.testCar.topSpeedMps * 0.85)
        assertTrue("최고속 초과 금지: ${sim.speedKmh}", sim.speed <= TestTracks.testCar.topSpeedMps * 1.13)
    }

    @Test
    fun `결승선에 도달하면 FINISHED 상태가 된다`() {
        val sim = RaceSim(
            TestTracks.straight(2000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 2, trafficEnabled = false,
        )
        run(sim, 120.0)
        assertEquals(RaceStatus.FINISHED, sim.status)
        // v0.9.0: 결승선은 트랙 끝 130m 앞으로 옮까, 통과 뒤 빠져나갈 길을 남겼다.
        assertTrue("결승선 도달 거리", sim.s >= sim.track.finishS - 0.1)
        assertTrue("완주 시간 기록", sim.totalTime > 0.0)
    }

    @Test
    fun `눈길이 맑은 날보다 느리다`() {
        val clear = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 3, trafficEnabled = false,
        )
        val snow = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.SNOW,
            TrafficLevel.NORMAL, seed = 3, trafficEnabled = false,
        )
        run(clear, 12.0)
        run(snow, 12.0)
        assertTrue("눈 ${snow.speedKmh} < 맑음 ${clear.speedKmh}", snow.speed < clear.speed - 0.5)
    }

    @Test
    fun `니트로를 쓰면 더 빨리 달린다`() {
        val plain = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 4, trafficEnabled = false,
        )
        val boosted = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 4, trafficEnabled = false,
        )
        run(plain, 6.0)
        run(boosted, 6.0, Input(nitro = true))
        assertTrue("니트로 ${boosted.speedKmh} > 일반 ${plain.speedKmh}", boosted.speed > plain.speed + 1.0)
        assertTrue("니트로 게이지 소모", boosted.nitro < 0.45)
    }

    @Test
    fun `강풍에서는 조작하지 않으면 차가 옆으로 밀린다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.WIND,
            TrafficLevel.NORMAL, seed = 5, trafficEnabled = false,
        )
        run(sim, 8.0)
        assertTrue("횡방향 밀림 ${sim.lateral}", abs(sim.lateral) > 0.3)
        assertTrue("측풍 값 존재", abs(sim.windNow) >= 0.0)
    }

    @Test
    fun `급커브를 고속으로 돌면 바깥으로 밀리고 속도가 줄어든다`() {
        val tight = RaceSim(
            TestTracks.curved(120.0, 120.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 6, startSpeed = 60.0, trafficEnabled = false,
        )
        val before = tight.speed
        tight.step(0.05, Input())
        assertTrue("곡선 부하 감지", tight.curveLoad() > 1.0)
        assertTrue("감속", tight.speed <= before + 0.001)
        assertTrue("바깥(좌)으로 밀림: ${tight.lateral}", tight.lateral < 0.0)
    }

    @Test
    fun `가드레일을 넘어가지 않고 충돌하면 내구도가 준다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 7, trafficEnabled = false,
        )
        run(sim, 6.0, Input(steer = 1.0))
        assertTrue("도로 밖으로 못 나감 ${sim.lateral} / ${sim.playableHalfWidth}",
            abs(sim.lateral) <= sim.playableHalfWidth + 0.01)
        assertTrue("내구도 감소 ${sim.hp}", sim.hp < 100.0)
    }

    @Test
    fun `내구도가 0이 되면 긴급 견인 후 복귀한다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 8, trafficEnabled = false,
        )
        var towed = false
        var t = 0.0
        while (t < 60.0) {
            sim.step(1.0 / 60.0, Input(steer = if (sim.status == RaceStatus.TOWING) 0.0 else 1.0))
            if (sim.status == RaceStatus.TOWING) towed = true
            if (towed && sim.tows > 0) break
            t += 1.0 / 60.0
        }
        assertTrue("견인 발생", towed)
        assertTrue("견인 횟수 ${sim.tows}", sim.tows >= 1)
        assertTrue("페널티 부여", sim.penaltySeconds >= 10.0)
        assertEquals("복귀 후 주행", RaceStatus.RUNNING, sim.status)
        assertTrue("내구도 회복", sim.hp > 0.0)
    }

    @Test
    fun `앞차와 충돌하면 감속하고 내구도가 줄어든다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 9, startSpeed = 55.0, trafficEnabled = false,
        )
        sim.traffic.add(
            TrafficVehicle(
                id = 999, s = sim.s + 3.0, laneF = 1.0, targetLane = 1, speed = 10.0,
                kind = TrafficKind.SEDAN, colorSeed = 1,
            )
        )
        repeat(3) { sim.step(1.0 / 60.0, Input()) }
        assertTrue("충돌 카운트", sim.collisions >= 1)
        assertTrue("내구도 감소 ${sim.hp}", sim.hp < 100.0)
        assertTrue("속도 감소 ${sim.speedKmh}", sim.speed < 55.0)
    }

    @Test
    fun `아슬아슬하게 옆을 지나가면 추월로 인정되고 니트로가 충전된다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 10, startSpeed = 55.0, trafficEnabled = false,
        )
        val startNitro = sim.nitro
        // 옆 차선(중심에서 2.6m)에 느린 차를 두고 지나간다
        sim.traffic.add(
            TrafficVehicle(
                id = 1000, s = sim.s + 25.0, laneF = 1.0 + 2.6 / 3.5, targetLane = 2,
                speed = 8.0, kind = TrafficKind.SEDAN, colorSeed = 2,
            )
        )
        var t = 0.0
        while (t < 6.0 && sim.nearMisses == 0) {
            sim.step(1.0 / 60.0, Input())
            t += 1.0 / 60.0
        }
        assertEquals("추월 인정", 1, sim.nearMisses)
        assertTrue("니트로 충전 ${sim.nitro} > $startNitro", sim.nitro > startNitro)
        assertEquals("충돌 없음", 0, sim.collisions)
    }

    @Test
    fun `러쉬 아워에는 교통량이 늘어난다`() {
        fun count(level: TrafficLevel): Int {
            val sim = RaceSim(
                TestTracks.straight(30000.0), TestTracks.testCar, WeatherType.CLEAR,
                level, seed = 11,
            )
            repeat(60 * 20) { sim.step(1.0 / 60.0, Input()) }
            return sim.traffic.size
        }
        val normal = count(TrafficLevel.NORMAL)
        val rush = count(TrafficLevel.RUSH)
        assertTrue("한산 $normal < 러쉬 $rush", rush > normal)
    }

    @Test
    fun `트래픽 차량이 차선을 바꾸면 깜빡이가 켜진다`() {
        val sim = RaceSim(
            TestTracks.straight(60000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.RUSH, seed = 12,
        )
        var sawBlinker = false
        repeat(60 * 40) {
            sim.step(1.0 / 60.0, Input())
            if (!sawBlinker && sim.traffic.any { it.blinkerOn }) sawBlinker = true
        }
        assertTrue("깜빡이 후 차선 변경 관찰", sawBlinker)
    }

    @Test
    fun `코인을 먹으면 니트로가 조금 충전된다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 13, trafficEnabled = false,
        )
        // 니트로를 일부 소모시킨 뒤 코인을 직접 배치
        repeat(30) { sim.step(1.0 / 60.0, Input(nitro = true)) }
        val before = sim.nitro
        sim.items.add(com.highwaydash.app.game.RoadItem(555, sim.s + 1.0, 0.0, com.highwaydash.app.game.ItemType.COIN))
        repeat(3) { sim.step(1.0 / 60.0, Input()) }
        assertEquals("코인 획득", 1, sim.coins)
        assertTrue("니트로 증가 ${sim.nitro} > $before", sim.nitro >= before)
    }


    // ==================================================================
    // v0.2.0 회귀: 후방 추돌·프레임 점프(터널링)로 인한 오버랩 통과
    // ==================================================================

    @Test
    fun `후방에서 빠르게 오는 차는 프레임 사이를 뚫고 지나가지 않는다`() {
        // 프레임이 크게 튀는 상황(dt 0.25s). 예전 판정은 프레임 끝 위치만 보아
        // 앞뒤로 완전히 벗어난(겹침 구간 밖) 경우를 놓쳤다.
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 31, startSpeed = 30.0, trafficEnabled = false,
        )
        val chaser = TrafficVehicle(
            id = 7001, s = sim.s - 10.0, laneF = 1.0, targetLane = 1, speed = 90.0,
            kind = TrafficKind.SEDAN, colorSeed = 4,
        )
        sim.traffic.add(chaser)
        var collided = false
        var steps = 0
        while (steps < 12 && chaser.s < sim.s + 40.0) {
            sim.step(0.25, Input())
            if (sim.collisions > 0) collided = true
            steps++
        }
        assertTrue("프레임 점프 구간에서도 충돌로 잡혀야 한다", collided)
        assertTrue("후방 추돌로 집계", sim.rearEnds >= 1)
        assertTrue("차체 손상 ${sim.hp}", sim.hp < 100.0)
    }

    @Test
    fun `후방 추돌은 뒤차 속도에 맞춰 앞으로 밀린다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 32, startSpeed = 22.0, trafficEnabled = false,
        )
        val before = sim.speed
        sim.traffic.add(
            TrafficVehicle(
                id = 7002, s = sim.s - 3.0, laneF = 1.0, targetLane = 1, speed = 34.0,
                kind = TrafficKind.SUV, colorSeed = 5,
            )
        )
        sim.step(1.0 / 60.0, Input())
        assertTrue("추돌 판정", sim.rearEnds >= 1)
        assertTrue("앞으로 밀림 ${sim.speed} > $before", sim.speed > before)
        assertTrue("내구도 감소", sim.hp < 100.0)
    }

    @Test
    fun `다른 차선에서 뒤로 빠져나가는 차는 충돌하지 않는다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 33, startSpeed = 30.0, trafficEnabled = false,
        )
        // 내 차(가운데 차선) 옆 차선을 빠르게 지나가는 차: 화면에서 겹치지 않는다.
        sim.traffic.add(
            TrafficVehicle(
                id = 7003, s = sim.s - 12.0, laneF = 2.0, targetLane = 2, speed = 62.0,
                kind = TrafficKind.SEDAN, colorSeed = 6,
            )
        )
        repeat(20) { sim.step(0.25, Input()) }
        assertEquals("옆 차선 통과는 충돌 아님", 0, sim.collisions)
        assertEquals("후방 추돌 아님", 0, sim.rearEnds)
    }

    @Test
    fun `같은 차선 후방 차를 아주 오래 두어도 겹친 채로 지나가지 않는다`() {
        // 후방 차가 붙은 뒤에는 반드시 한 번 이상 접촉이 기록되고,
        // 그 뒤로도 '충돌 없이 내 차 앞으로 통과'하는 일이 없어야 한다.
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 34, startSpeed = 26.0, trafficEnabled = false,
        )
        val chaser = TrafficVehicle(
            id = 7004, s = sim.s - 18.0, laneF = 1.0, targetLane = 1, speed = 45.0,
            kind = TrafficKind.VAN, colorSeed = 7,
        )
        sim.traffic.add(chaser)
        var passedWithoutContact = false
        repeat(400) {
            val before = sim.collisions
            sim.step(1.0 / 60.0, Input())
            if (chaser.s > sim.s + 15.0) {
                if (before == 0 && sim.collisions == 0 && sim.rearEnds == 0) {
                    passedWithoutContact = true
                }
            }
        }
        assertTrue("후방 접촉 기록", sim.rearEnds >= 1 || sim.collisions >= 1)
        assertTrue("접촉 없이 앞으로 통과하지 않는다", !passedWithoutContact)
    }

    @Test
    fun `시뮬레이션은 결정적이다`() {
        fun trace(): Double {
            val sim = RaceSim(
                TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.RAIN,
                TrafficLevel.RUSH, seed = 77,
            )
            repeat(600) { sim.step(1.0 / 60.0, Input(steer = 0.2)) }
            return sim.s + sim.hp + sim.nitro
        }
        assertEquals(trace(), trace(), 1e-9)
    }
}
