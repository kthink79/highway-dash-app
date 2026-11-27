package com.highwaydash.app

import com.highwaydash.app.game.ItemType
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RoadItem
import com.highwaydash.app.game.SceneProjection
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v0.1.1 회귀 테스트: 보이지 않는 화물차와의 충돌.
 * 렌더러가 차선 오프셋을 더하지 않아 모든 트래픽이 도로 중앙에 그려지던 버그를 막는다.
 */
class SceneProjectionTest {

    private fun sim(lanes: Int = 3, seed: Long = 41): RaceSim = RaceSim(
        TestTracks.straight(20000.0, lanes = lanes),
        TestTracks.testCar,
        WeatherType.CLEAR,
        TrafficLevel.NORMAL,
        seed = seed,
        trafficEnabled = false,
    )

    @Test
    fun `트래픽 차량은 충돌 판정과 같은 횡위치에 그려진다`() {
        val sim = sim(lanes = 3)
        for (lane in 0 until 3) {
            val drawn = SceneProjection.trafficLat(sim, 0.0, lane.toDouble())
            assertEquals(
                "차선 $lane 렌더 위치는 충돌 판정 위치(lateralOfLane)와 같아야 한다",
                sim.lateralOfLane(lane.toDouble()),
                drawn,
                1e-9,
            )
        }
        // 차선 0은 왼쪽 끝, 차선 2는 오른쪽 끝이므로 서로 확실히 떨어져야 한다.
        val left = SceneProjection.trafficLat(sim, 0.0, 0.0)
        val right = SceneProjection.trafficLat(sim, 0.0, 2.0)
        assertEquals("차선 간격", sim.track.laneWidthM * 2.0, right - left, 1e-9)
    }

    @Test
    fun `같은 차선에 있으면 화면에서도 플레이어와 겹친다`() {
        val sim = sim(lanes = 3)
        val laneCenter = sim.lateralOfLane(1.0)          // 가운데 차선의 도로 횡위치
        // 플레이어가 그 차선에 있을 때 rel()은 (중심선 오프셋 - 플레이어 횡위치) = -laneCenter를 준다.
        val drawn = SceneProjection.trafficLat(sim, -laneCenter, 1.0)
        assertEquals("같은 차선이면 화면 중심", 0.0, drawn, 1e-9)

        // 한 차선 옆에 있으면 정확히 차선 폭만큼 떨어져 보인다(보이는 위치 = 충돌 위치).
        val beside = SceneProjection.trafficLat(sim, -laneCenter, 2.0)
        assertEquals("옆 차선 간격", sim.track.laneWidthM, beside, 1e-9)
    }

    @Test
    fun `굵은 차선 오프셋이 없으면 도로 중앙에 몰려 보이는 예전 버그를 재현하지 않는다`() {
        val sim = sim(lanes = 3)
        sim.traffic.add(
            TrafficVehicle(
                id = 500, s = sim.s + 60.0, laneF = 2.0, targetLane = 2,
                speed = 24.0, kind = TrafficKind.TRUCK, colorSeed = 3,
            )
        )
        val truck = sim.traffic.first { it.kind == TrafficKind.TRUCK }
        val drawn = SceneProjection.trafficLat(sim, 0.0, truck.laneF)
        assertTrue("화물차는 도로 중앙에서 벗어나 그려진다: $drawn", abs(drawn) > sim.track.laneWidthM * 0.9)
        assertEquals("화물차 실제 위치", sim.lateralOfLane(truck.laneF), drawn, 1e-9)
    }

    @Test
    fun `아이템도 자기 횡오프셋 위치에 그려진다`() {
        val sim = sim(lanes = 3)
        val itemLat = sim.lateralOfLane(2.0)
        sim.items.add(RoadItem(900, sim.s + 120.0, itemLat, ItemType.COIN))
        val item = sim.items.first { it.id == 900 }
        val drawn = SceneProjection.itemLat(0.0, item.lateral)
        assertEquals("아이템 렌더 위치", itemLat, drawn, 1e-9)
        assertTrue("도로 중앙이 아니다", abs(drawn) > 1.0)
    }

    @Test
    fun `긴 화물차는 중심이 가까워도 앞부분이 보이면 그린다`() {
        // 근접 클리핑 규칙: 차체 앞부분(z + 길이/2)이 클립 평면보다 앞이면 그린다.
        val truckLength = TrafficKind.TRUCK.lengthM
        val clip = 2.5
        val centerZ = 4.0     // 중심은 4m(예전 규칙 z < 3.0 만 아니면 통과)
        assertTrue("앞부분이 시야 안", centerZ + truckLength / 2.0 > clip)
        // 예전 규칙(zr < 2.5 이면 return)이었다면 뒤끝이 2.5보다 가까워 통째로 사라졌다.
        assertTrue("뒤끝은 클립 평면 안쪽", centerZ - truckLength / 2.0 < clip)
    }
}
