package com.highwaydash.app

import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.Hazard
import com.highwaydash.app.game.HazardKind
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.SurfaceDynamics
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.gl.ViewRig
import com.highwaydash.app.ui.CameraMode
import com.highwaydash.app.ui.CarArt3D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v0.9.2 검증: 눈길 물리(조향 속도 유지 + 미끄럼 강화) · 1인칭 시점 카메라 · 차고 입체 썸네일.
 *
 * 사용자 요청(2026-12-07):
 *  1. "상단 차량 리스트를 입체감 있게 표현해줘"
 *  2. "눈이 오면 방향 전환 스피드가 현저히 떨어지는데 미끄럼 정도를 올려 주는건 맞을텐데
 *      속도가 줄어드는건 아닌거 같아"
 *  3. "현재는 3인칭 시점인데 1인칭 시점으로 전환도 가능할까?"
 *
 * 세 가지 모두 화면을 띄우지 않고 검증할 수 있는 부분(물리 수치·카메라 좌표·그림 기하)을
 * 여기서 고정한다.
 */
class V092FeaturesTest {

    private fun run(sim: RaceSim, seconds: Double, input: Input = Input(), dt: Double = 1.0 / 60.0) {
        var t = 0.0
        while (t < seconds) {
            sim.step(dt, input)
            t += dt
        }
    }

    private fun straight(weather: WeatherType, seed: Long = 101L, speed: Double = 30.0) =
        RaceSim(
            TestTracks.straight(20000.0), TestTracks.testCar, weather,
            TrafficLevel.NORMAL, seed = seed, startSpeed = speed, trafficEnabled = false,
        )

    // ================================================================== 눈길 물리

    @Test
    fun `눈에서도 조향 속도는 거의 그대로다`() {
        // v0.9.1 은 눈 그립(0.54)을 steerCap 에 그대로 곱해 조향 속도가 절반이 됐다.
        assertTrue("맑음 조향 배율 1.0", abs(SurfaceDynamics.authority(1.0) - 1.0) < 1e-9)
        val snow = SurfaceDynamics.authority(WeatherType.SNOW.grip)
        assertTrue("눈 조향 속도 $snow ≥ 0.92", snow >= 0.92)
        assertTrue("눈에서도 5% 안쪽", snow >= 0.94)
        // 응답(핸들이 먹는 느낌)도 85% 이상 남는다.
        val respond = SurfaceDynamics.response(WeatherType.SNOW.grip)
        assertTrue("눈 조향 응답 $respond ≥ 8.5", respond >= 8.5)
        assertTrue("응답이 맑음의 85% 이상", respond >= 10.0 * 0.85)
    }

    @Test
    fun `미끄럼은 눈이 맑음보다 확실히 크다`() {
        val dry = SurfaceDynamics.slip(1.0)
        val rain = SurfaceDynamics.slip(WeatherType.RAIN.grip)
        val snow = SurfaceDynamics.slip(WeatherType.SNOW.grip)
        assertEquals("맑음은 미끄럼 없음", 0.0, dry, 1e-9)
        assertTrue("비 $rain > 맑음", rain > dry)
        assertTrue("눈 $snow > 비 $rain", snow > rain)
        assertTrue("눈 흘러감이 20% 이상 크다", SurfaceDynamics.slide(WeatherType.SNOW.grip) >= 1.2)
        assertTrue("코너에서 더 밀린다", SurfaceDynamics.driftPush(WeatherType.SNOW.grip) > SurfaceDynamics.driftPush(1.0))
        assertTrue("흘러가는 만큼 속도는 덜 깎인다", SurfaceDynamics.scrubScale(WeatherType.SNOW.grip) < 1.0)
    }

    @Test
    fun `실제 주행에서도 눈 조향 거리가 맑음의 85% 이상이다`() {
        val clear = straight(WeatherType.CLEAR)
        val snow = straight(WeatherType.SNOW)
        repeat(30) { // 0.5초 풀 조향 (가드레일에 닿기 전)
            clear.step(1.0 / 60.0, Input(steer = 1.0))
            snow.step(1.0 / 60.0, Input(steer = 1.0))
        }
        assertTrue("맑음 조향 ${clear.lateral}", clear.lateral > 1.5)
        assertTrue(
            "눈 조향 ${snow.lateral} ≥ 맑음 ${clear.lateral} 의 85%",
            snow.lateral > clear.lateral * 0.85,
        )
        assertTrue("눈 조향 속도 ${snow.lateralVel} ≥ 0.85", snow.lateralVel > 0.85 * clear.lateralVel)
    }

    @Test
    fun `핸들을 놓으면 눈에서는 그 방향으로 더 미끄러진다`() {
        fun afterRelease(weather: WeatherType): Pair<Double, Double> {
            val sim = straight(weather)
            repeat(24) { sim.step(1.0 / 60.0, Input(steer = 1.0)) } // 0.4초 조향
            val atRelease = sim.lateral
            repeat(12) { sim.step(1.0 / 60.0, Input(steer = 0.0)) } // 0.2초 놓음
            return atRelease to sim.lateral
        }
        val (clearAt, clearAfter) = afterRelease(WeatherType.CLEAR)
        val (snowAt, snowAfter) = afterRelease(WeatherType.SNOW)
        val clearSlide = clearAfter - clearAt
        val snowSlide = snowAfter - snowAt
        assertTrue("맑음은 거의 멈춘다: $clearSlide", clearSlide < 0.55)
        assertTrue("눈은 계속 흘러간다: $snowSlide > 맑음 $clearSlide", snowSlide > clearSlide + 0.15)
        assertTrue("핸들을 놓아도 접지가 좋으면 보존비율 1.0", abs(SurfaceDynamics.hold(1.0) - 1.0) < 1e-9)
        assertTrue("눈에서는 0.8 이하", SurfaceDynamics.hold(WeatherType.SNOW.grip) < 0.8)
    }

    @Test
    fun `눈길에서도 가속은 답답하게 깎이지 않는다`() {
        val clear = straight(WeatherType.CLEAR, seed = 5L)
        val snow = straight(WeatherType.SNOW, seed = 5L)
        run(clear, 6.0)
        run(snow, 6.0)
        assertTrue("눈이 더 느리긴 하다 ${snow.speed} < ${clear.speed}", snow.speed < clear.speed)
        assertTrue(
            "그래도 맑음의 90% 이상: 눈 ${snow.speedKmh} / 맑음 ${clear.speedKmh}",
            snow.speed > clear.speed * 0.90,
        )
        assertEquals("맑음 구동 접지 1.0", 1.0, SurfaceDynamics.traction(1.0), 1e-9)
        assertTrue("눈 구동 접지 ≥ 0.88", SurfaceDynamics.traction(WeatherType.SNOW.grip) >= 0.88)
    }

    @Test
    fun `눈보라에서도 시야 때문에 속도가 62%로 묶이지 않는다`() {
        // v0.9.1 은 돌발 눈보라(시야 0.30)에서도 LOW_VIS_SPEED_CAP(62%)을 적용해
        // 눈이 오면 최고속의 2/3 밖에 못 냈다 — 사용자가 느낀 "속도가 줄어드는" 큰 원인.
        val track = TestTracks.straight(20000.0)
        val sim = RaceSim(
            track, TestTracks.testCar, WeatherType.SNOW, TrafficLevel.NORMAL,
            seed = 3, trafficEnabled = false,
            hazardPlan = listOf(Hazard(HazardKind.BLIZZARD, 0.0, track.length)),
        )
        assertEquals("눈보라 상태", HazardKind.BLIZZARD, sim.hazardNow?.kind)
        assertTrue("시야 저하 구간", sim.visibilityNow < 0.5)
        run(sim, 20.0)
        assertTrue(
            "눈보라에서도 ${sim.speedKmh}km/h (> 최고속의 72%)",
            sim.speed > sim.car.topSpeedMps * 0.72,
        )
    }

    @Test
    fun `밤 터널의 헤드라이트 없는 어둠은 여전히 속도를 제한한다`() {
        // v0.9.2 에서 기상 시야 캡은 없앴지만, 어두운 터널 규칙은 그대로 남는다.
        val track = TestTracks.straight(20000.0)
        val sim = RaceSim(
            track, TestTracks.testCar, WeatherType.CLEAR, TrafficLevel.NORMAL,
            seed = 4, trafficEnabled = false,
            hazardPlan = listOf(Hazard(HazardKind.NIGHT_TUNNEL, 0.0, track.length)),
        )
        assertTrue("야간 구간", sim.nightNow)
        // 터널에 들어가면 헤드라이트가 자동으로 켜진다. 일부러 끈 상태를 만든 뒤 달린다.
        sim.step(1.0 / 60.0, Input())
        assertTrue("터널 진입 시 자동 점등", sim.headlightsOn)
        sim.toggleHeadlights() // 헤드라이트 끔
        assertFalse("헤드라이트 끔", sim.headlightsOn)
        run(sim, 20.0)
        val cap = sim.car.topSpeedMps * RaceSim.LOW_VIS_SPEED_CAP
        assertTrue("어두운 터널에서는 ${sim.speedKmh}km/h ≤ 상한", sim.speed <= cap + 0.5)
    }

    // ================================================================== 1인칭 시점

    @Test
    fun `1인칭 눈높이는 운전석이고 3인칭보다 차에 가깝다`() {
        val track = TestTracks.straight(2000.0)
        val pose = track.poseAt(200.0)
        val cockpit = ViewRig.cockpitEye(pose, 0.0)
        assertEquals("운전석 높이", ViewRig.COCKPIT_EYE_Y, cockpit[1], 1e-9)
        assertTrue("눈높이는 1.2~1.4m", cockpit[1] in 1.20..1.40)

        val third = ViewRig.targetEye(pose, 0.0, 120.0)
        val cockpitDist = abs(cockpit[2] - ViewRig.playerZ(pose, 0.0))
        val thirdDist = abs(third[2] - ViewRig.playerZ(pose, 0.0))
        assertTrue("1인칭이 차에 더 가깝다 $cockpitDist < $thirdDist", cockpitDist < thirdDist)
        assertTrue("3인칭은 차 뒤 11m 이상", thirdDist > 10.0)

        // 옆으로 비켜도 같은 차 위에 있다(차선 이동을 따라간다).
        val left = ViewRig.cockpitEye(pose, -3.0)
        assertTrue("횡위치를 따라간다", abs(left[0] - cockpit[0]) > 2.5)
    }

    @Test
    fun `1인칭 카메라는 앞 도로를 살짝 내려다본다`() {
        val track = TestTracks.straight(2000.0)
        val pose = track.poseAt(120.0)
        val eye = ViewRig.cockpitEye(pose, 0.0)
        val look = ViewRig.cockpitLook(eye[0], eye[1], eye[2], pose.heading, false)
        assertTrue("전방을 본다", look[2] > eye[2] + 30.0)
        assertTrue("살짝 아래를 본다", look[1] < eye[1])
        assertTrue("너무 급하게 내려다보지 않는다", eye[1] - look[1] < 3.0)
        val brakeLook = ViewRig.cockpitLook(eye[0], eye[1], eye[2], pose.heading, true)
        assertTrue("브레이크를 밟으면 더 아래", brakeLook[1] < look[1])
    }

    @Test
    fun `1인칭에서도 조향 좌우가 뒤집히지 않는다`() {
        val track = TestTracks.straight(2000.0)
        val pose = track.poseAt(300.0)
        val eye = ViewRig.cockpitEye(pose, 0.0)
        val look = ViewRig.cockpitLook(eye[0], eye[1], eye[2], pose.heading, false)
        val vp = FloatArray(16)
        ViewRig.viewProjection(
            proj = FloatArray(16), view = FloatArray(16), vp = vp,
            eyeX = eye[0], eyeY = eye[1], eyeZ = eye[2],
            lookX = look[0], lookY = look[1], lookZ = look[2],
            aspect = 1080f / 2400f,
        )
        val ahead = track.poseAt(340.0)
        val rightX = ViewRig.worldX(ahead, 3.0)
        val rightZ = ViewRig.worldZ(ahead, 3.0)
        val ndc = ViewRig.project(vp, rightX, 0.0, rightZ)
        assertTrue("앞에 있다 w=${ndc[3]}", ndc[3] > 0f)
        assertTrue("lateral +3m 는 화면 오른쪽: ndcX=${ndc[0]}", ndc[0] > 0.01f)

        val left = ViewRig.project(vp, ViewRig.worldX(ahead, -3.0), 0.0, ViewRig.worldZ(ahead, -3.0))
        assertTrue("왼쪽은 화면 왼쪽: ndcX=${left[0]}", left[0] < -0.01f)
    }

    @Test
    fun `시점 버튼은 3인칭에서 시작해 두 번 누르면 돌아온다`() {
        assertFalse("기본은 3인칭", CameraMode.DEFAULT_FIRST_PERSON)
        assertEquals("3인칭", CameraMode.shortLabel(false))
        assertEquals("1인칭", CameraMode.shortLabel(true))
        assertTrue("3인칭 라벨", CameraMode.label(false).contains("3인칭"))
        assertTrue("1인칭 라벨", CameraMode.label(true).contains("1인칭"))
        val once = CameraMode.next(false)
        assertTrue("한 번 누르면 1인칭", once)
        assertFalse("두 번 누르면 3인칭", CameraMode.next(once))
    }

    // ================================================================== 차고 입체 썸네일

    @Test
    fun `차종마다 입체 실루엣이 다르다`() {
        val hatch = CarArt3D.of(BodyStyle.HATCH)
        val coupe = CarArt3D.of(BodyStyle.COUPE)
        val suv = CarArt3D.of(BodyStyle.SUV)
        val muscle = CarArt3D.of(BodyStyle.MUSCLE)

        assertNotNull("해치백 차체", hatch.part(CarArt3D.Part.SIDE))
        // SUV 는 지붕이 가장 높다(작은 y), 쿠페는 낮다.
        assertTrue("SUV 지붕 ${suv.topY} < 쿠페 ${coupe.topY}", suv.topY < coupe.topY)
        // 머슬카는 가장 길고, 해치백은 가장 짧다.
        assertTrue("머슬카 앞끝 ${muscle.noseX} > 해치백 ${hatch.noseX}", muscle.noseX > hatch.noseX)
        // 네 차종 모두 서로 다른 실루엣
        val tops = listOf(hatch.topY, coupe.topY, suv.topY, muscle.topY)
        assertEquals("지붕 높이가 모두 다르다", 4, tops.distinct().size)
    }

    @Test
    fun `입체 그림의 모든 점이 카드 안에 들어온다`() {
        for (style in BodyStyle.entries) {
            val art = CarArt3D.of(style, Spoiler.GT_WING, Decal.DOUBLE_STRIPE)
            assertTrue("${style}: 조각 7개 이상", art.polys.size >= 7)
            for (poly in art.polys) {
                assertTrue("${style} ${poly.part}: 점 3개 이상", poly.points.size >= 3)
                for (p in poly.points) {
                    assertTrue("${style} ${poly.part} x=${p.x}", p.x in -0.02f..1.02f)
                    assertTrue("${style} ${poly.part} y=${p.y}", p.y in -0.02f..1.02f)
                }
            }
            assertEquals("${style}: 바퀴 2개", 2, art.wheels.size)
            assertTrue(
                "${style}: 앞바퀴가 더 크다",
                art.wheels[1].r > art.wheels[0].r,
            )
            for (wheel in art.wheels) {
                assertTrue("${style} 바퀴 x=${wheel.cx}", wheel.cx in 0f..1f)
                assertTrue("${style} 바퀴 y=${wheel.cy}", wheel.cy in 0f..1f)
            }
        }
    }

    @Test
    fun `스포일러와 데칼은 그림에 덧붙는다`() {
        val plain = CarArt3D.of(BodyStyle.COUPE)
        assertNull("기본은 스포일러 없음", plain.part(CarArt3D.Part.SPOILER))
        assertNull("기본은 데칼 없음", plain.part(CarArt3D.Part.STRIPE))

        val wing = CarArt3D.of(BodyStyle.COUPE, Spoiler.GT_WING)
        assertNotNull("GT 윙", wing.part(CarArt3D.Part.SPOILER))

        val striped = CarArt3D.of(BodyStyle.COUPE, decal = Decal.CHECKER)
        assertNotNull("스트라이프", striped.part(CarArt3D.Part.STRIPE))

        // GT 윙이 덕테일보다 더 높이 솟는다.
        val duck = CarArt3D.of(BodyStyle.COUPE, Spoiler.DUCKTAIL)
        val wingTop = wing.part(CarArt3D.Part.SPOILER)!!.bounds[1]
        val duckTop = duck.part(CarArt3D.Part.SPOILER)!!.bounds[1]
        assertTrue("GT 윙 $wingTop < 덕테일 $duckTop", wingTop < duckTop)
    }

    @Test
    fun `입체 그림에는 위면 유리 앞면 바퀴가 모두 있다`() {
        val art = CarArt3D.of(BodyStyle.SUV)
        for (part in listOf(
            CarArt3D.Part.TOP_BAND,
            CarArt3D.Part.SIDE,
            CarArt3D.Part.GLASS,
            CarArt3D.Part.GLASS_SHINE,
            CarArt3D.Part.FRONT,
            CarArt3D.Part.HEADLIGHT,
            CarArt3D.Part.GRILLE,
            CarArt3D.Part.TAILLIGHT,
        )) {
            assertNotNull("$part 없음", art.part(part))
        }
        // 위면은 차체 위쪽에 있다.
        val top = art.part(CarArt3D.Part.TOP_BAND)!!.bounds
        val side = art.part(CarArt3D.Part.SIDE)!!.bounds
        assertTrue("위면이 차체 위", top[1] < side[1])
        // 앞면은 차체 오른쪽(앞)에 있다.
        val front = art.part(CarArt3D.Part.FRONT)!!.bounds
        assertTrue("앞면이 오른쪽", front[2] > side[2] - 0.2f)
    }
}
