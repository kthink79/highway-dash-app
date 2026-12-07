package com.highwaydash.app

import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.gl.GlFormat
import com.highwaydash.app.gl.ShowroomRig
import com.highwaydash.app.gl.VehicleBuilder
import com.highwaydash.app.gl.ViewRig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * v0.9.3 검증 — 사용자가 v0.9.2 를 직접 플레이하고 보낸 세 가지 피드백.
 *
 *  1. "대시 게임 1인칭 화면에 보닛이 조금 보였으면 좋겠고"
 *  2. "차고에서 차량 모습이 측면이 아니라 대각, 측면이 같이 보이면 더 좋을 거 같은데
 *     아니면 느리게 회전을 하는 것도 좋겠어"
 *  3. "여전히 종점에서는 다른 차들이 다 멈춰 있어"
 *
 * 화면을 띄우지 않고 좌표·메시·시뮬레이션으로 확인할 수 있는 부분을 여기에 고정한다.
 */
class V093FeaturesTest {

    // ================================================================== 1인칭 보닛

    @Test
    fun `1인칭 눈높이는 차종의 보닛 끝에서 같은 높이 위다`() {
        for (body in BodyStyle.entries) {
            val car = TestTracks.testCar.copy(id = body.name, body = body)
            val nose = VehicleBuilder.hoodNoseTopM(car)
            assertTrue("$body 보닛 끝 높이 $nose", nose in 0.40..0.70)
            assertEquals(
                "$body 눈높이 = 보닛 끝 + ${ViewRig.COCKPIT_EYE_ABOVE_HOOD_M}m",
                ViewRig.COCKPIT_EYE_ABOVE_HOOD_M,
                ViewRig.cockpitEyeHeightM(nose) - nose,
                1e-9,
            )
            val eyeY = ViewRig.cockpitEyeHeightM(nose)
            assertTrue("$body 눈높이 ${"%.2f".format(eyeY)}m", eyeY in 1.20..1.55)
        }
        // SUV 운전자는 쿠페보다 높이 앉는다(차체가 높으니 보닛도 높다).
        val suv = ViewRig.cockpitEyeHeightM(
            VehicleBuilder.hoodNoseTopM(TestTracks.testCar.copy(body = BodyStyle.SUV)),
        )
        val coupe = ViewRig.cockpitEyeHeightM(
            VehicleBuilder.hoodNoseTopM(TestTracks.testCar.copy(body = BodyStyle.COUPE)),
        )
        assertTrue("SUV 눈높이 $suv > 쿠페 $coupe", suv > coupe + 0.05)
    }

    @Test
    fun `보닛 메시는 코끝까지 있고 운전석 뒤쪽은 잘려 있다`() {
        val car = TestTracks.testCar.copy(body = BodyStyle.COUPE)
        val hood = VehicleBuilder.buildHood(car, PaintSpec.DEFAULT)
        assertTrue("보닛 정점 ${hood.vertexCount}", hood.vertexCount > 200)

        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxAbsX = 0f
        var i = 0
        val v = hood.vertices
        while (i < v.size) {
            minZ = minOf(minZ, v[i + 2])
            maxZ = maxOf(maxZ, v[i + 2])
            maxY = maxOf(maxY, v[i + 1])
            minY = minOf(minY, v[i + 1])
            maxAbsX = maxOf(maxAbsX, abs(v[i]))
            i += GlFormat.FLOATS
        }
        val half = car.lengthM.toFloat() / 2f
        assertTrue("코끝까지 닿는다 maxZ=$maxZ (차 앞끝 $half)", maxZ > half - 0.02f)
        assertTrue("앞유리 밑에서 잘린다 minZ=$minZ", minZ > 0.60f)
        assertTrue("지면 아래로 내려가지 않는다 minY=$minY", minY >= -0.01f)
        assertTrue("후드 윗면이 눈높이 아래다 maxY=$maxY", maxY < ViewRig.cockpitEyeHeightM(0.5).toFloat())
        assertTrue("차 폭 안쪽 maxAbsX=$maxAbsX", maxAbsX <= car.widthM.toFloat() / 2f + 0.1f)
    }

    @Test
    fun `보닛은 화면 아래 12에서 18퍼센트에 걸린다`() {
        // 이 범위를 벗어나면 도로를 가리거나(많을 때) 차에 앉은 느낌이 사라진다(적을 때).
        for (body in BodyStyle.entries) {
            val c = hoodCoveragePercent(body)
            assertTrue("$body 보닛이 화면 아래 ${"%.1f".format(c)}%", c in 12.0..18.0)
        }
    }

    @Test
    fun `보닛은 데칼과 튜닝 외형을 그대로 쓴다`() {
        val car = TestTracks.testCar
        val plain = VehicleBuilder.buildHood(car, PaintSpec.DEFAULT)
        val striped = VehicleBuilder.buildHood(
            car,
            PaintSpec.DEFAULT.copy(decal = Decal.DOUBLE_STRIPE),
        )
        assertTrue(
            "데칼 두 줄이 더해진다 ${plain.vertexCount} → ${striped.vertexCount}",
            striped.vertexCount > plain.vertexCount,
        )
        // 도색이 다르면 정점 색이 달라진다.
        val red = VehicleBuilder.buildHood(car, PaintSpec.DEFAULT)
        val other = VehicleBuilder.buildHood(car, PaintSpec.DEFAULT.copy(bodyIndex = 4))
        var differs = false
        var i = 6
        while (i < red.vertices.size) {
            if (abs(red.vertices[i] - other.vertices[i]) > 1e-4f) {
                differs = true
                break
            }
            i += GlFormat.FLOATS
        }
        assertTrue("도색이 반영된다", differs)
    }

    /** 보닛 정점을 1인칭 카메라로 투영했을 때 화면 아래에서 차지하는 비율(%). */
    private fun hoodCoveragePercent(body: BodyStyle, gap: Double = ViewRig.COCKPIT_EYE_ABOVE_HOOD_M): Double {
        val car = TestTracks.testCar.copy(id = body.name, body = body)
        val hood = VehicleBuilder.buildHood(car, PaintSpec.DEFAULT)
        val pose = TestTracks.straight(2000.0).poseAt(120.0)
        val eye = ViewRig.cockpitEye(pose, 0.0, VehicleBuilder.hoodNoseTopM(car) + gap)
        val look = ViewRig.cockpitLook(eye[0], eye[1], eye[2], pose.heading, false)
        val vp = FloatArray(16)
        ViewRig.viewProjection(
            proj = FloatArray(16), view = FloatArray(16), vp = vp,
            eyeX = eye[0], eyeY = eye[1], eyeZ = eye[2],
            lookX = look[0], lookY = look[1], lookZ = look[2],
            aspect = 1080f / 2340f,
        )
        var top = -1.0
        var i = 0
        val v = hood.vertices
        val px = ViewRig.playerX(pose, 0.0)
        val pz = ViewRig.playerZ(pose, 0.0)
        while (i < v.size) {
            // 보닛 메시는 차 로컬 좌표(z 앞·x 오른쪽·y 위) — 월드로 옮겨 투영한다.
            val wx = px + ViewRig.rightX(pose.heading) * v[i] + ViewRig.forwardX(pose.heading) * v[i + 2]
            val wz = pz + ViewRig.rightZ(pose.heading) * v[i] + ViewRig.forwardZ(pose.heading) * v[i + 2]
            val ndc = ViewRig.project(vp, wx, v[i + 1].toDouble(), wz)
            if (ndc[3] > 0f) top = maxOf(top, ndc[1].toDouble())
            i += GlFormat.FLOATS
        }
        return (top + 1.0) / 2.0 * 100.0
    }

    // ================================================================== 종점 교통 차량

    @Test
    fun `도로 끝을 지난 교통 차량은 남지 않는다`() {
        // v0.9.2: s 만 계속 커지고 화면에는 트랙 마지막 지점에 붙어 그려져 결승선 부근에서
        //         여러 대가 한 점에 겹친 채 멈춰 선 것처럼 보였다.
        val track = TestTracks.straight(300.0)
        val sim = RaceSim(
            track, TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 3, trafficEnabled = false,
        )
        val a = TrafficVehicle(
            id = 9001, s = track.length - 40.0, laneF = 0.0, targetLane = 0,
            speed = 30.0, kind = TrafficKind.SEDAN, colorSeed = 1,
        )
        val b = TrafficVehicle(
            id = 9002, s = track.length - 34.0, laneF = 2.0, targetLane = 2,
            speed = 30.0, kind = TrafficKind.SEDAN, colorSeed = 2,
        )
        sim.traffic.add(a)
        sim.traffic.add(b)
        repeat(120) { sim.step(1.0 / 60.0, Input()) } // 2초 — 30m/s 로 60m 달린다
        assertTrue("끝을 지난 차가 남아 있다: ${sim.traffic.map { it.s }}", sim.traffic.isEmpty())
        assertTrue("도로 끝을 넘은 차 없음", sim.traffic.none { it.s > track.length })
    }

    @Test
    fun `결승선 부근에서도 교통 차량은 달린다`() {
        val track = TestTracks.straight(5000.0)
        val sim = RaceSim(track, TestTracks.testCar, WeatherType.CLEAR, TrafficLevel.NORMAL, seed = 7)
        var steps = 0
        while (!sim.finishSettled && steps < 60 * 400) {
            sim.step(1.0 / 60.0, Input())
            steps++
        }
        assertEquals("결승선 통과", RaceStatus.FINISHED, sim.status)
        assertTrue("도로 끝을 넘은 차 없음", sim.traffic.none { it.s > track.length })

        val lastStretch = sim.traffic.filter { it.s > track.finishS - 80.0 }
        assertTrue("결승선 부근 차량 ${lastStretch.size}대", lastStretch.isNotEmpty())
        val stopped = lastStretch.filter { it.speed < 3.0 }
        assertTrue("멈춘 차 ${stopped.size}대 / ${lastStretch.size}대", stopped.isEmpty())

        // 한 점에 겹친 차(정지해 쌓인 교통)가 없다 — 같은 차로에서 3m 안에 붙은 차 없음
        val piled = sim.traffic.filter { a ->
            sim.traffic.any { b ->
                b.id != a.id && abs(b.s - a.s) < 3.0 &&
                    abs(track.laneCenterAt(b.laneF, b.s) - track.laneCenterAt(a.laneF, a.s)) < 1.0
            }
        }
        assertTrue("겹쳐 멈춘 차 ${piled.size}대", piled.isEmpty())
    }

    // ================================================================== 차고 쇼룸

    @Test
    fun `쇼룸 카메라는 차를 26초에 한 바퀴 천천히 돈다`() {
        assertEquals("한 바퀴 26초", 26.0, ShowroomRig.TURN_SECONDS, 1e-9)
        val yaw0 = ShowroomRig.yawRad(0.0)
        assertEquals(
            "4분의 1바퀴 = -90도",
            yaw0 - Math.PI / 2.0,
            ShowroomRig.yawRad(ShowroomRig.TURN_SECONDS / 4.0),
            1e-9,
        )
        // 카메라는 같은 높이로 차 주위를 돈다.
        for (t in listOf(0.0, 3.0, 9.0, 17.0, 26.0)) {
            val e = ShowroomRig.eye(ShowroomRig.yawRad(t))
            assertEquals("높이 고정", ShowroomRig.EYE_HEIGHT_M, e[1], 1e-9)
            assertEquals(
                "반지름 고정",
                ShowroomRig.ORBIT_RADIUS_M,
                sqrt(e[0] * e[0] + e[2] * e[2]),
                1e-6,
            )
        }
        assertEquals("차체 가운데를 본다", ShowroomRig.LOOK_AT_Y_M, ShowroomRig.target()[1], 1e-9)
        // 26초 뒤에는 처음과 같은 자리로 돌아온다.
        val a = ShowroomRig.eye(ShowroomRig.yawRad(0.0))
        val b = ShowroomRig.eye(ShowroomRig.yawRad(ShowroomRig.TURN_SECONDS))
        assertEquals("한 바퀴", a[0], b[0], 1e-6)
        assertEquals("한 바퀴", a[2], b[2], 1e-6)
    }

    @Test
    fun `처음 각도는 앞면과 옆면이 함께 보이는 대각이다`() {
        val yaw = ShowroomRig.yawRad(0.0)
        val e = ShowroomRig.eye(yaw)
        assertTrue("차 앞쪽에 있다 z=${e[2]}", e[2] > 1.0)
        assertTrue("옆으로도 벗어나 있다 x=${e[0]}", abs(e[0]) > 2.0)
        val deg = Math.toDegrees(yaw)
        assertTrue("3/4 각도 $deg", deg in -60.0..-15.0)
    }

    @Test
    fun `쇼룸은 카드 비가 달라도 가로 화각을 지킨다`() {
        val wide = ShowroomRig.fovYDeg(2.0f)
        val tall = ShowroomRig.fovYDeg(0.5f)
        assertTrue("와이드 카드가 세로 화각이 작다 $wide < $tall", wide < tall)
        for (aspect in listOf(0.5f, 1.0f, 1.78f, 1.94f, 2.22f)) {
            val fovy = Math.toRadians(ShowroomRig.fovYDeg(aspect).toDouble())
            val fovx = 2.0 * atan(tan(fovy / 2.0) * aspect)
            assertEquals(
                "aspect=$aspect 가로 화각",
                Math.toRadians(ShowroomRig.FOV_X_DEG),
                fovx,
                1e-6,
            )
        }
    }

    @Test
    fun `쇼룸 화면에는 차가 프레임 안에 들어온다`() {
        // 차체 상자(폭 1.9 · 높이 1.6 · 길이 4.5)의 8개 모서리를 모든 각도에서 투영한다.
        val aspect = 330f / 172f
        for (deg in 0 until 360 step 5) {
            val yaw = Math.toRadians(deg.toDouble())
            val eye = ShowroomRig.eye(yaw)
            val look = ShowroomRig.target()
            val vp = FloatArray(16)
            ViewRig.viewProjection(
                proj = FloatArray(16), view = FloatArray(16), vp = vp,
                eyeX = eye[0], eyeY = eye[1], eyeZ = eye[2],
                lookX = look[0], lookY = look[1], lookZ = look[2],
                aspect = aspect,
                fovYDeg = ShowroomRig.fovYDeg(aspect),
            )
            for (x in listOf(-0.95, 0.95)) {
                for (y in listOf(0.02, 1.60)) {
                    for (z in listOf(-2.25, 2.25)) {
                        val ndc = ViewRig.project(vp, x, y, z)
                        assertTrue("$deg° 앞쪽 w=${ndc[3]}", ndc[3] > 0f)
                        assertTrue("$deg° x=${ndc[0]}", abs(ndc[0]) <= 0.98f)
                        assertTrue("$deg° y=${ndc[1]}", abs(ndc[1]) <= 0.98f)
                    }
                }
            }
        }
    }
}
