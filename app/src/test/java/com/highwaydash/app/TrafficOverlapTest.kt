package com.highwaydash.app

import com.highwaydash.app.game.Input
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.LaneProfile
import com.highwaydash.app.route.LaneSample
import com.highwaydash.app.route.LaneTransition
import com.highwaydash.app.route.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

/**
 * v0.6.0 회귀 테스트: "게임 중에 여전히 차량끼리 겹친다"는 제보를 막는다.
 *
 * 사용자에게 보이는 조건은 하나다 — **어떤 두 차의 차체 상자도 화면에서 겹치지 않는다.**
 * 그래서 여기서는 내부 상태가 아니라 매 프레임의 (s, 횡위치, 길이, 폭)만 보고 상자 침투량을
 * 재서 확인한다. 교통차끼리, 그리고 내 차와 교통차 사이를 모두 본다.
 */
class TrafficOverlapTest {

    /** 두 차체 상자의 침투 깊이(m). 겹치지 않으면 0. */
    private fun penetration(
        aS: Double, aLat: Double, aLen: Double, aWid: Double,
        bS: Double, bLat: Double, bLen: Double, bWid: Double,
    ): Double {
        val ds = abs(aS - bS) - (aLen + bLen) / 2.0
        val dl = abs(aLat - bLat) - (aWid + bWid) / 2.0
        return if (ds < 0.0 && dl < 0.0) min(-ds, -dl) else 0.0
    }

    private fun latOf(sim: RaceSim, t: TrafficVehicle): Double =
        sim.track.laneCenterAt(t.laneF, t.s)

    /** 프레임 한 번을 돌린 뒤 교통차 사이의 최대 침투량을 돌려준다. */
    private fun worstTrafficOverlap(sim: RaceSim): Double {
        var worst = 0.0
        val list = sim.traffic
        for (i in 0 until list.size) {
            for (j in i + 1 until list.size) {
                val a = list[i]
                val b = list[j]
                val p = penetration(
                    a.s, latOf(sim, a), a.kind.lengthM, a.kind.widthM,
                    b.s, latOf(sim, b), b.kind.lengthM, b.kind.widthM,
                )
                if (p > worst) worst = p
            }
        }
        return worst
    }

    /** 프레임 한 번을 돌린 뒤 내 차와 교통차 사이의 최대 침투량. */
    private fun worstPlayerOverlap(sim: RaceSim): Double {
        var worst = 0.0
        for (t in sim.traffic) {
            val p = penetration(
                sim.s, sim.lateral, sim.car.lengthM, sim.car.widthM,
                t.s, latOf(sim, t), t.kind.lengthM, t.kind.widthM,
            )
            if (p > worst) worst = p
        }
        return worst
    }

    @Test
    fun `같은 차선에서 빠른 교통차가 느린 앞차를 뚫고 지나가지 않는다`() {
        val sim = RaceSim(
            TestTracks.straight(6000.0, lanes = 3), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 501, startSpeed = 26.0, trafficEnabled = false,
        )
        // 2차선(플레이어는 1차선)에 느린 화물차를 두고, 160m 뒤에서 빠른 승용차가 따라붙는다.
        val slow = TrafficVehicle(
            id = 9001, s = sim.s + 60.0, laneF = 2.0, targetLane = 2, speed = 24.0,
            kind = TrafficKind.TRUCK, colorSeed = 3,
        )
        val fast = TrafficVehicle(
            id = 9002, s = sim.s - 100.0, laneF = 2.0, targetLane = 2, speed = 44.0,
            kind = TrafficKind.SEDAN, colorSeed = 4,
        )
        sim.traffic.add(slow)
        sim.traffic.add(fast)

        var worst = 0.0
        repeat(60 * 30) {
            sim.step(1.0 / 60.0, Input())
            worst = maxOf(worst, worstTrafficOverlap(sim))
        }
        assertTrue("교통차끼리 겹치면 안 된다(최대 침투 ${"%.3f".format(worst)}m)", worst <= 0.001)
        assertTrue(
            "빠른 차는 느린 차 뒤에 머문다: 빠른 차 ${fast.s}, 느린 차 ${slow.s}",
            fast.s < slow.s,
        )
    }

    @Test
    fun `달리는 동안 어떤 교통차 두 대도 겹치지 않는다`() {
        val sim = RaceSim(
            TestTracks.straight(24000.0, lanes = 4), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.RUSH, seed = 502,
        )
        var worst = 0.0
        var carCount = 0
        repeat(60 * 60) {
            sim.step(1.0 / 60.0, Input(steer = if (it % 240 < 120) 0.25 else -0.25))
            worst = maxOf(worst, worstTrafficOverlap(sim))
            carCount = maxOf(carCount, sim.traffic.size)
        }
        assertTrue("교통량이 유지되어야 한다($carCount 대)", carCount >= 8)
        assertTrue("교통차 겹침 없음(최대 침투 ${"%.3f".format(worst)}m)", worst <= 0.001)
    }

    @Test
    fun `내 차를 포함해 어떤 차도 서로 겹치지 않는다`() {
        val sim = RaceSim(
            TestTracks.straight(24000.0, lanes = 4), TestTracks.testCar, WeatherType.RAIN,
            TrafficLevel.RUSH, seed = 503, startSpeed = 30.0,
        )
        var worst = 0.0
        var touched = 0
        repeat(60 * 60) {
            // 좌우로 계속 파고들며 교통 속을 달린다.
            val steer = when {
                it % 300 < 100 -> 0.8
                it % 300 < 200 -> -0.8
                else -> 0.0
            }
            sim.step(1.0 / 60.0, Input(steer = steer, nitro = it % 600 > 420))
            worst = maxOf(worst, worstPlayerOverlap(sim))
            touched = maxOf(touched, sim.collisions)
        }
        assertTrue("실제로 교통과 부딪히는 주행이어야 검증이 의미 있다($touched 회)", touched >= 1)
        assertTrue("내 차-교통차 겹침 없음(최대 침투 ${"%.3f".format(worst)}m)", worst <= 0.05)
    }

    @Test
    fun `후방에서 빠른 차가 따라붙어도 내 차를 뚫고 앞으로 나오지 않는다`() {
        val sim = RaceSim(
            TestTracks.straight(12000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 504, startSpeed = 20.0, trafficEnabled = false,
        )
        val chaser = TrafficVehicle(
            id = 9101, s = sim.s - 60.0, laneF = 1.0, targetLane = 1, speed = 46.0,
            kind = TrafficKind.SUV, colorSeed = 9,
        )
        sim.traffic.add(chaser)
        var worst = 0.0
        var observed = 0
        var endedAhead = 0
        repeat(60 * 40) {
            if (sim.status != RaceStatus.RUNNING) return@repeat
            sim.step(1.0 / 60.0, Input())
            if (sim.status != RaceStatus.RUNNING) return@repeat
            if (!sim.traffic.contains(chaser)) return@repeat
            observed++
            worst = maxOf(worst, worstPlayerOverlap(sim))
            // 같은 차로 띠에서 내 차 앞으로 나와 있으면 뚫고 지나간 것이다.
            val sameBand = abs(sim.track.laneCenterAt(chaser.laneF, chaser.s) - sim.lateral) <
                (chaser.kind.widthM + sim.car.widthM) / 2.0
            if (sameBand && chaser.s > sim.s) endedAhead++
        }
        assertTrue("뒤차를 관찰할 수 있어야 한다($observed 프레임)", observed > 120)
        assertTrue("겹침 없음(최대 침투 ${"%.3f".format(worst)}m)", worst <= 0.02)
        assertEquals("같은 차로에서 내 차 앞으로 뚫고 나오지 않는다", 0, endedAhead)
    }

    @Test
    fun `차선이 줄어드는 합류 구간에서도 겹치지 않는다`() {
        val narrow = narrowingTrack()
        val sim = RaceSim(
            narrow, TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.RUSH, seed = 505, startSpeed = 30.0,
        )
        var worst = 0.0
        repeat(60 * 45) {
            if (sim.status == RaceStatus.FINISHED) return@repeat
            sim.step(1.0 / 60.0, Input(steer = if (it % 400 < 200) 0.3 else -0.3))
            worst = maxOf(worst, worstTrafficOverlap(sim))
        }
        assertTrue("합류 구간에서도 교통차가 겹치지 않는다(최대 침투 ${"%.3f".format(worst)}m)", worst <= 0.001)
    }

    @Test
    fun `차선이 줄어드는 합류 구간에서도 차량이 도로 밖으로 나가지 않는다`() {
        // 갓길 밖으로 그려지면 앞차와 겹쳐 보이는 것처럼 보인다.
        val narrow = narrowingTrack()
        val sim = RaceSim(
            narrow, TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.RUSH, seed = 509, startSpeed = 30.0,
        )
        var worst = 0.0
        repeat(60 * 45) {
            if (sim.status != RaceStatus.RUNNING) return@repeat
            sim.step(1.0 / 60.0, Input())
            for (t in sim.traffic) {
                val edge = abs(latOf(sim, t)) + t.kind.widthM / 2.0 - sim.track.halfWidthAt(t.s)
                if (edge > worst) worst = edge
            }
        }
        assertTrue("도로 폭을 넘는 차체가 없다(최대 ${ "%.2f".format(worst) }m)", worst <= 0.2)
    }

    @Test
    fun `차선 변경은 여전히 일어난다`() {
        // 안전 검사를 넣으면서 차선 변경이 아예 없어지면 교통이 지루해진다.
        val sim = RaceSim(
            TestTracks.straight(9000.0, lanes = 3), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 506, trafficEnabled = false,
        )
        val t = TrafficVehicle(
            id = 9201, s = sim.s + 40.0, laneF = 1.0, targetLane = 1, speed = 30.0,
            kind = TrafficKind.SEDAN, colorSeed = 1,
        )
        t.cooldown = 0.0
        sim.traffic.add(t)
        var changed = false
        repeat(60 * 40) {
            sim.step(1.0 / 60.0, Input())
            if (abs(t.laneF - 1.0) > 0.5) changed = true
        }
        assertTrue("빈 옆 차선으로는 차선 변경을 한다", changed)
    }

    @Test
    fun `교통차는 앞차를 만나면 속도를 줄이고 다시 앞이 트이면 가속한다`() {
        // 1차선 도로라 차선 변경으로 피할 수 없다 — 반드시 앞차를 따라야 한다.
        val sim = RaceSim(
            TestTracks.straight(9000.0, lanes = 1), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 507, startSpeed = 24.0, trafficEnabled = false,
        )
        val slow = TrafficVehicle(
            id = 9301, s = sim.s + 140.0, laneF = 0.0, targetLane = 0, speed = 22.0,
            kind = TrafficKind.BUS, colorSeed = 2,
        )
        val follower = TrafficVehicle(
            id = 9302, s = sim.s + 40.0, laneF = 0.0, targetLane = 0, speed = 40.0,
            kind = TrafficKind.SEDAN, colorSeed = 5,
        )
        sim.traffic.add(slow)
        sim.traffic.add(follower)
        val cruise = follower.cruiseSpeed
        var minGap = 1e9
        repeat(60 * 12) {
            sim.step(1.0 / 60.0, Input())
            minGap = minOf(minGap, slow.s - follower.s - (slow.kind.lengthM + follower.kind.lengthM) / 2.0)
        }
        assertTrue(
            "앞차를 따라 속도를 줄인다(${follower.speed} < $cruise)",
            follower.speed < cruise - 2.0,
        )
        assertTrue("안전거리 유지(가장 좁을 때 ${"%.1f".format(minGap)}m)", minGap > 2.0)
    }

    /** 3차선 → 1차선으로 400~460m에서 좁아지는 트랙. */
    private fun narrowingTrack(): Track {
        val base = TestTracks.straight(4000.0, lanes = 3)
        val profile = LaneProfile(
            length = 4000.0,
            keys = listOf(
                LaneSample(0.0, 3.0),
                LaneSample(400.0, 3.0),
                LaneSample(460.0, 1.0),
                LaneSample(4000.0, 1.0),
            ),
            laneWidthM = 3.5,
            transitions = listOf(LaneTransition(430.0, 3.0, 1.0, taperM = 60.0)),
        )
        return Track(
            id = base.id,
            label = base.label,
            fromName = base.fromName,
            toName = base.toName,
            roadClass = base.roadClass,
            lanes = base.lanes,
            laneWidthM = base.laneWidthM,
            points = base.points,
            difficulty = base.difficulty,
            source = base.source,
            realDistanceMeters = base.realDistanceMeters,
            meanSpeedKmh = base.meanSpeedKmh,
            startPoint = base.startPoint,
            endPoint = base.endPoint,
            laneProfile = profile,
        )
    }

    @Test
    fun `청크 하드 분리는 겹친 두 차를 실제로 벌린다`() {
        // 시뮬레이션을 거치지 않고 완전히 겹친 상태를 만들어도 다음 프레임에 풀려야 한다.
        val sim = RaceSim(
            TestTracks.straight(4000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 508, trafficEnabled = false,
        )
        val a = TrafficVehicle(
            id = 9401, s = 500.0, laneF = 1.0, targetLane = 1, speed = 30.0,
            kind = TrafficKind.BUS, colorSeed = 1,
        )
        val b = TrafficVehicle(
            id = 9402, s = 501.0, laneF = 1.0, targetLane = 1, speed = 30.0,
            kind = TrafficKind.TRUCK, colorSeed = 2,
        )
        sim.traffic.add(a)
        sim.traffic.add(b)
        sim.step(1.0 / 60.0, Input())
        assertEquals("두 차가 겹치지 않게 분리된다", 0.0, worstTrafficOverlap(sim), 0.001)
    }
}
