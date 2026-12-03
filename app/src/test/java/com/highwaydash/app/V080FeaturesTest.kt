package com.highwaydash.app

import com.highwaydash.app.game.HudCadence
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.Speedometer
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.gl.RainField
import com.highwaydash.app.gl.VehicleBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * v0.8.0 요청 4건의 회귀 방지 테스트.
 *
 * 1) 비 올 때 우측 아래 그래픽 이상 — [RainField] 배치가 화면 가장자리에 거대한
 *    빗줄기를 만들지 않는지, 차종이 늘어난 뒤에도 교통 차량이 겹치지 않는지.
 * 2) 차종 확장 — 11종의 고유 실루엣·속도·스폰 분포.
 * 3) 브레이크 감도 상향 — 제동 감속도와 정지 거리.
 * 4) 속도계 응답 — 표시 지연(스무딩) 없음과 HUD 갱신 주기.
 */
class V080FeaturesTest {

    private fun run(sim: RaceSim, seconds: Double, input: Input = Input(), dt: Double = 1.0 / 60.0) {
        var t = 0.0
        while (t < seconds && sim.status != RaceStatus.FINISHED) {
            sim.step(dt, input)
            t += dt
        }
    }

    // ---------------------------------------------------------------- 2) 차종

    @Test
    fun `차종이 11종이고 요청한 6종이 모두 들어 있다`() {
        val labels = TrafficKind.entries.map { it.label }
        for (want in listOf("버스", "덤프트럭", "경차", "소방차", "경찰차", "레미콘")) {
            assertTrue("$want 차종이 있어야 한다: $labels", labels.contains(want))
        }
        assertEquals("기존 5종 + 신규 6종", 11, TrafficKind.entries.size)
        assertEquals("라벨은 고유해야 한다", labels.size, labels.toHashSet().size)
    }

    @Test
    fun `신규 차종은 고유한 실루엣과 속도를 가진다`() {
        val added = listOf(
            TrafficKind.COMPACT, TrafficKind.POLICE_CAR, TrafficKind.AMBULANCE,
            TrafficKind.FIRE_TRUCK, TrafficKind.DUMP_TRUCK, TrafficKind.MIXER,
        )
        val dims = added.map { "${it.lengthM}x${it.widthM}" }
        assertEquals("신규 차종의 길이·폭 조합이 겹치면 실루엣이 같아 보인다", added.size, dims.toHashSet().size)
        for (k in added) {
            assertTrue("${k.label}: 길이", k.lengthM in 3.0..12.0)
            assertTrue("${k.label}: 폭", k.widthM in 1.5..2.6)
            assertTrue("${k.label}: 속도 범위", k.speedMin < k.speedMax)
            assertTrue("${k.label}: 스폰 비중", k.spawnWeight > 0)
        }
        // 무거운 긴급차·중장비는 승용차보다 느려야 한다.
        assertTrue(
            "덤프트럭은 경찰차보다 느려야 한다",
            TrafficKind.DUMP_TRUCK.speedMax < TrafficKind.POLICE_CAR.speedMax,
        )
        assertTrue(
            "경차는 승용차보다 빨라야 한다",
            TrafficKind.COMPACT.speedMax > TrafficKind.SEDAN.speedMax,
        )
        assertEquals("스폰 가중치 합은 100", 100, TrafficKind.totalWeight)
    }

    @Test
    fun `스폰 주사위가 모든 차종을 고르게 포함한다`() {
        val counts = HashMap<TrafficKind, Int>()
        for (roll in 0 until TrafficKind.totalWeight) {
            val k = TrafficKind.forRoll(roll)
            counts[k] = (counts[k] ?: 0) + 1
        }
        for (k in TrafficKind.entries) {
            assertEquals("${k.label} 스폰 수", k.spawnWeight, counts[k] ?: 0)
        }
        // 경계 밖으로 넘어가도 예외 없이 마지막 차종을 준다.
        assertNotNull(TrafficKind.forRoll(TrafficKind.totalWeight))
    }

    @Test
    fun `신규 차종 메시는 실제 치수 안에 들어간다`() {
        for (kind in TrafficKind.entries) {
            val mesh = VehicleBuilder.buildTraffic(kind, 3)
            assertTrue("${kind.name}: 정점", mesh.vertexCount > 400)
            val v = mesh.vertices
            var maxAbsX = 0f
            var maxY = 0f
            var minY = Float.MAX_VALUE
            var minZ = Float.MAX_VALUE
            var maxZ = -Float.MAX_VALUE
            var i = 0
            while (i + 9 <= v.size) {
                maxAbsX = maxOf(maxAbsX, abs(v[i]))
                maxY = maxOf(maxY, v[i + 1])
                minY = minOf(minY, v[i + 1])
                minZ = minOf(minZ, v[i + 2])
                maxZ = maxOf(maxZ, v[i + 2])
                i += 10
            }
            val h = VehicleBuilder.trafficHeight(kind)
            assertTrue("${kind.name}: 폭 초과 $maxAbsX > ${kind.widthM}", maxAbsX <= kind.widthM / 2.0 + 0.35)
            assertTrue("${kind.name}: 높이 초과 $maxY > $h", maxY <= h + 0.75)
            val len = maxZ - minZ
            assertTrue("${kind.name}: 길이 $len vs ${kind.lengthM}", len in (kind.lengthM * 0.75)..(kind.lengthM * 1.15))
            assertTrue("${kind.name}: 바퀴가 지면 아래($minY)", minY > -0.15f)
        }
    }

    // ---------------------------------------------------------------- 3) 브레이크

    @Test
    fun `브레이크 감도가 v070보다 확실히 세다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 11, trafficEnabled = false,
        )
        run(sim, 8.0)
        val before = sim.speed
        assertTrue("가속이 먼저 되어 있어야 한다: $before", before > 20.0)
        run(sim, 1.0, Input(brake = 1.0))
        val drop = before - sim.speed
        // 18.5 m/s² 짜리 제동이면 1초에 16m/s 이상 줄어야 한다(기존 11.5 였다면 11 남짓).
        assertTrue("1초 제동 감속이 너무 약하다: ${drop}m/s", drop >= 16.0)
        assertTrue("제동으로 차가 뒤로 가지는 않는다", sim.speed >= 0.0)
    }

    @Test
    fun `정지 거리가 제동 감속도와 일치한다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 12, trafficEnabled = false,
        )
        run(sim, 6.0)
        val expected = sim.speed * sim.speed / (2 * RaceSim.BRAKE_DECEL * sim.effectiveGrip)
        assertTrue(
            "정지 거리 ${sim.stoppingDistance()} vs $expected",
            abs(sim.stoppingDistance() - expected) < 0.5,
        )
    }

    @Test
    fun `풀 브레이크로 완전히 멈춘다`() {
        val sim = RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 13, trafficEnabled = false,
        )
        run(sim, 5.0)
        run(sim, 6.0, Input(brake = 1.0))
        assertEquals("완전 정지", 0.0, sim.speed, 0.05)
    }

    // ---------------------------------------------------------------- 4) 속도계

    @Test
    fun `속도계는 표시 지연 없이 즉시 반영된다`() {
        val s = Speedometer(10.0)
        assertEquals("초기 표시", 36, s.shownKmh)
        assertTrue("값이 바뀌면 갱신 신호", s.sample(20.0))
        assertEquals("스무딩 없음", 72, s.shownKmh)
        assertTrue("감속도 바로", s.sample(19.0))
        assertEquals(68, s.shownKmh)
        assertFalse("같은 값이면 다시 그리지 않는다", s.sample(19.0))
        // 실제 시뮬레이션 속도와 항상 같은 값이어야 한다(중간에 붙잡아 두지 않는다).
        val sim = RaceSim(
            TestTracks.straight(5000.0), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 14, trafficEnabled = false,
        )
        run(sim, 3.0)
        s.sample(sim.speed)
        assertEquals(Speedometer.kmhOf(sim.speed), s.shownKmh)
    }

    @Test
    fun `HUD 갱신 주기가 60Hz 속도계와 30Hz 캔버스로 당겨졌다`() {
        assertEquals("속도계는 매 프레임", 1, HudCadence.SPEED_SAMPLE_FRAMES)
        assertEquals("캔버스는 2프레임", 2, HudCadence.CANVAS_TICK_FRAMES)
        var ticks = 0
        for (frame in 0L until 60L) {
            if (HudCadence.shouldTickCanvas(frame)) ticks++
            assertTrue("속도 표본은 매 프레임", HudCadence.shouldSampleSpeed(frame))
        }
        assertEquals("60프레임 동안 30번 갱신", 30, ticks)
    }

    // ---------------------------------------------------------------- 1) 비 입자

    @Test
    fun `비 입자는 카메라 앞쪽 정해진 상자 안에만 놓인다`() {
        val camX = 120.0
        val camZ = -40.0
        val yaw = 0.7
        val drops = RainField.drops(camX, camZ, yaw, 3.5)
        assertTrue("빗줄기 수", drops.size in (RainField.COUNT / 2)..RainField.COUNT)
        val fx = kotlin.math.sin(yaw)
        val fz = kotlin.math.cos(yaw)
        val rx = kotlin.math.cos(yaw)
        val rz = -kotlin.math.sin(yaw)
        for (d in drops) {
            assertFalse("NaN 금지", d.x.isNaN() || d.y.isNaN() || d.z.isNaN())
            val dx = d.x - camX
            val dz = d.z - camZ
            val fwd = dx * fx + dz * fz
            val side = dx * rx + dz * rz
            assertTrue("카메라 뒤로 가지 않는다: $fwd", fwd >= RainField.NEAR_M - 0.05)
            assertTrue("너무 멀리: $fwd", fwd <= RainField.FAR_M + 0.05)
            assertTrue("옆으로 너무 멀리: $side", abs(side) <= RainField.HALF_WIDTH_M + 0.05)
            // v0.8.0 이전에는 반지름 1m 부터 놓여 화면을 덮었다.
            assertTrue("카메라 바로 앞 금지: ${sqrt(fwd * fwd + side * side)}", sqrt(fwd * fwd + side * side) >= RainField.NEAR_M - 0.05)
            assertTrue("높이 범위", d.y in (RainField.BOTTOM_Y - 0.01f)..(RainField.TOP_Y + 0.01f))
            assertTrue("빗줄기 길이", d.length in 0.8f..2.0f)
            assertTrue("빗줄기 두께", d.width in 0.04f..0.10f)
            assertTrue("알파 상한", d.alpha > 0f && d.alpha <= 0.35f)
        }
    }

    @Test
    fun `비 입자는 프레임마다 같은 배치를 다시 만든다`() {
        val a = RainField.drops(0.0, 0.0, 0.0, 1.25)
        val b = RainField.drops(0.0, 0.0, 0.0, 1.25)
        assertEquals(a.size, b.size)
        for (i in a.indices) {
            assertEquals(a[i].x, b[i].x, 1e-6f)
            assertEquals(a[i].y, b[i].y, 1e-6f)
            assertEquals(a[i].z, b[i].z, 1e-6f)
        }
        // 시간이 흐르면 빗줄기가 실제로 떨어져 있어야 한다(정지 화면이 아니다).
        val later = RainField.drops(0.0, 0.0, 0.0, 1.30)
        val moved = a.indices.count { abs(a[it].y - later[it].y) > 0.01f }
        assertTrue("떨어지는 빗줄기", moved > a.size / 2)
    }
}
