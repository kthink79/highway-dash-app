package com.highwaydash.app

import com.highwaydash.app.game.CurveDir
import com.highwaydash.app.game.NavProjection
import com.highwaydash.app.gl.SceneBuilder
import com.highwaydash.app.gl.ViewRig
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.render.RaceCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v0.3.6 회귀 테스트: 3D 화면의 좌우 방향.
 *
 * 실기기 피드백 "핸들과 손으로 이동하는 방향과 차량이 반대로 이동해" 의 원인은 카메라였다.
 * 월드 좌표(지도 그대로)는 `lateral +` = 진행 방향 오른쪽인데, 표준 `lookAt`
 * (`오른쪽 = forward × up`)을 +Z 정면 카메라에 쓰면 화면의 +x 가 진행 방향의 왼쪽이 되어
 * 조향이 거울처럼 뒤집혔다.
 *
 * 이 테스트는 **실제 렌더러가 쓰는 행렬·좌표 함수**([ViewRig], [SceneBuilder])로
 * `mvp * worldPos` 의 NDC x 부호를 고정한다. 즉 "직선에서 lateral +3m 는 화면 오른쪽",
 * "우커브는 화면에서도 오른쪽", "미니맵·2D 렌더러와 같은 좌우" 를 함께 잠근다.
 */
class WorldDirectionTest {

    /** 세로 화면(1080x2400)의 가로세로비. 렌더러와 같은 값을 쓴다. */
    private val aspect = 1080f / 2400f

    private fun cameraVp(track: Track, s: Double, lateral: Double, speedKmh: Double = 120.0): FloatArray {
        val pose = track.poseAt(s)
        val eye = ViewRig.targetEye(pose, lateral, speedKmh)
        val look = ViewRig.lookPoint(eye[0], eye[1], eye[2], pose.heading, false)
        val vp = FloatArray(16)
        ViewRig.viewProjection(
            proj = FloatArray(16),
            view = FloatArray(16),
            vp = vp,
            eyeX = eye[0], eyeY = eye[1], eyeZ = eye[2],
            lookX = look[0], lookY = look[1], lookZ = look[2],
            aspect = aspect,
        )
        return vp
    }

    // ------------------------------------------------------------------ 기본 규약

    @Test
    fun `직선 트랙에서 lateral +3m 는 화면 오른쪽(NDC x 양수)에 투영된다`() {
        val track = TestTracks.straight(2000.0, lanes = 3)
        val vp = cameraVp(track, s = 100.0, lateral = 0.0)
        val pose = track.poseAt(100.0 + 30.0)
        val p = SceneBuilder.world(track, 130.0, 3.0)

        val ndc = ViewRig.project(vp, p[0].toDouble(), 0.0, p[2].toDouble())
        assertTrue("카메라 앞에 있어야 한다(w > 0): ${ndc[3]}", ndc[3] > 0f)
        assertTrue("lateral +3m 는 화면 오른쪽: ndcX=${ndc[0]}", ndc[0] > 0.01f)
        // 화면 오른쪽 = 진행 방향의 오른쪽 벡터(+x) 방향이다.
        assertTrue("월드 x 가 진행 방향 오른쪽", ViewRig.rightX(pose.heading) > 0.0)
    }

    @Test
    fun `직선 트랙에서 lateral -3m 는 화면 왼쪽이고 좌우가 대칭이다`() {
        val track = TestTracks.straight(2000.0, lanes = 3)
        val vp = cameraVp(track, s = 100.0, lateral = 0.0)
        val right = SceneBuilder.world(track, 130.0, 3.0)
        val left = SceneBuilder.world(track, 130.0, -3.0)

        val ndcR = ViewRig.project(vp, right[0].toDouble(), 0.0, right[2].toDouble())
        val ndcL = ViewRig.project(vp, left[0].toDouble(), 0.0, left[2].toDouble())
        assertTrue("왼쪽은 NDC x < 0: ${ndcL[0]}", ndcL[0] < -0.01f)
        assertEquals("좌우 대칭", -ndcR[0], ndcL[0], 1e-4f)
    }

    @Test
    fun `플레이어 차량은 차선을 옮겨도 화면 중앙에 있다`() {
        val track = TestTracks.straight(2000.0, lanes = 3)
        // 카메라가 플레이어를 따라가므로, 오른쪽 차선(lateral +4)에 있어도 내 차는 화면 중심.
        val vp = cameraVp(track, s = 100.0, lateral = 4.0)
        val pose = track.poseAt(100.0)
        val px = ViewRig.playerX(pose, 4.0)
        val pz = ViewRig.playerZ(pose, 4.0)
        val ndc = ViewRig.project(vp, px, 0.0, pz)
        assertTrue("내 차는 카메라 앞(w > 0)", ndc[3] > 0f)
        assertEquals("내 차는 화면 중앙", 0.0f, ndc[0], 1e-4f)
    }

    @Test
    fun `플레이어 좌표와 3D 장면 좌표가 같은 함수에서 나온다`() {
        for (s in doubleArrayOf(0.0, 57.0, 900.0)) {
            for (lat in doubleArrayOf(-3.5, 0.0, 5.25)) {
                val pose = TestTracks.curved(300.0, 60.0).poseAt(s.coerceAtMost(200.0))
                val w = SceneBuilder.world(TestTracks.curved(300.0, 60.0), s.coerceAtMost(200.0), lat)
                assertEquals("월드 x", ViewRig.playerX(pose, lat), w[0].toDouble(), 1e-4)
                assertEquals("월드 z", ViewRig.playerZ(pose, lat), w[2].toDouble(), 1e-4)
            }
        }
    }

    // ------------------------------------------------------------------ 차선·커브

    @Test
    fun `오른쪽 차선 차량은 왼쪽 차선 차량보다 화면 오른쪽에 그려진다`() {
        val track = TestTracks.straight(2000.0, lanes = 3)
        val vp = cameraVp(track, s = 100.0, lateral = 0.0)
        val lane0 = SceneBuilder.world(track, 140.0, track.laneCenterAt(0.0, 140.0))
        val lane2 = SceneBuilder.world(track, 140.0, track.laneCenterAt(2.0, 140.0))
        val ndc0 = ViewRig.project(vp, lane0[0].toDouble(), 0.0, lane0[2].toDouble())
        val ndc2 = ViewRig.project(vp, lane2[0].toDouble(), 0.0, lane2[2].toDouble())
        assertTrue("차선 0(왼쪽) NDC x < 0: ${ndc0[0]}", ndc0[0] < 0f)
        assertTrue("차선 2(오른쪽) NDC x > 0: ${ndc2[0]}", ndc2[0] > 0f)
        assertTrue("오른쪽 차선이 더 오른쪽", ndc2[0] > ndc0[0])
    }

    @Test
    fun `우커브(곡률 양수)는 화면에서도 오른쪽으로 휜다 — 미니맵 커브 안내와 같은 방향`() {
        val track = TestTracks.curved(radius = 300.0, sweepDeg = 45.0, lanes = 3)
        assertEquals("곡률 부호(우회전 = +)", 1.0 / 300.0, track.poseAt(30.0).curvature, 1e-9)
        val vp = cameraVp(track, s = 0.0, lateral = 0.0)
        val ahead = SceneBuilder.world(track, 60.0, 0.0)
        val ndc = ViewRig.project(vp, ahead[0].toDouble(), 0.0, ahead[2].toDouble())
        assertTrue("앞쪽 도로가 화면 오른쪽: ndcX=${ndc[0]}", ndc[0] > 0.01f)

        // 미니맵의 커브 안내도 같은 방향(우커브)이어야 한다.
        val curve = NavProjection.nextCurve(track, s = 0.0)
        assertEquals("미니맵 커브 방향", CurveDir.RIGHT, curve.dir)
    }

    @Test
    fun `왼커브(곡률 음수)는 화면에서도 왼쪽으로 휜다`() {
        val right = TestTracks.curved(radius = 300.0, sweepDeg = 45.0, lanes = 3)
        // 곡률 부호만 뒤집은 왼커브 트랙을 만든다(점 좌표도 함께 뒤집는다).
        val leftPts = right.points.map { p ->
            p.copy(x = -p.x, heading = -p.heading, curvature = -p.curvature)
        }
        val left = Track(
            id = "left-curve",
            label = right.label,
            fromName = right.fromName,
            toName = right.toName,
            roadClass = right.roadClass,
            lanes = right.lanes,
            laneWidthM = right.laneWidthM,
            points = leftPts,
            difficulty = right.difficulty,
            source = right.source,
            realDistanceMeters = right.realDistanceMeters,
            meanSpeedKmh = right.meanSpeedKmh,
            startPoint = right.startPoint,
            endPoint = right.endPoint,
        )
        val vp = cameraVp(left, s = 0.0, lateral = 0.0)
        val ahead = SceneBuilder.world(left, 60.0, 0.0)
        val ndc = ViewRig.project(vp, ahead[0].toDouble(), 0.0, ahead[2].toDouble())
        assertTrue("왼커브는 화면 왼쪽: ndcX=${ndc[0]}", ndc[0] < -0.01f)
        assertEquals("미니맵 커브 방향", CurveDir.LEFT, NavProjection.nextCurve(left, s = 0.0).dir)
    }

    // ------------------------------------------------------------------ 다른 렌더러와의 일치

    @Test
    fun `2D 폴백 렌더러와 미니맵도 lateral + 를 화면 오른쪽으로 그린다`() {
        // 2D 캔버스 렌더러: sx = w/2 + lat * focal / z
        val cam = RaceCamera(1080f, 2400f, 3 * 3.5)
        val rightX = cam.sx(3.0, 20.0)
        val leftX = cam.sx(-3.0, 20.0)
        assertTrue("2D: lateral +3 은 오른쪽", rightX > cam.w / 2f)
        assertTrue("2D: lateral -3 은 왼쪽", leftX < cam.w / 2f)

        // 미니맵: project() 의 x 는 진행 방향 기준 오른쪽이 +x
        val track = TestTracks.straight(2000.0, lanes = 3)
        val (mx, _) = NavProjection.project(track, baseS = 100.0, baseLat = 0.0, s = 130.0, lat = 3.0, pxPerMeter = 1f)
        assertTrue("미니맵: lateral +3 은 +x", mx > 0f)
    }

    // ------------------------------------------------------------------ 예전 규약 재현

    @Test
    fun `예전 표준 lookAt(forward x up)이면 같은 점이 화면 왼쪽으로 갔다 — 버그 재현`() {
        val track = TestTracks.straight(2000.0, lanes = 3)
        val pose = track.poseAt(100.0)
        val eye = ViewRig.targetEye(pose, 0.0, 120.0)
        val look = ViewRig.lookPoint(eye[0], eye[1], eye[2], pose.heading, false)
        val view = FloatArray(16)
        legacyLookAt(view, eye[0], eye[1], eye[2], look[0], look[1], look[2])
        val proj = FloatArray(16)
        ViewRig.perspective(proj, aspect)
        val vp = FloatArray(16)
        ViewRig.multiply(vp, proj, view)

        val p = SceneBuilder.world(track, 130.0, 3.0)
        val ndc = ViewRig.project(vp, p[0].toDouble(), 0.0, p[2].toDouble())
        assertTrue(
            "v0.3.5 의 표준 lookAt 은 lateral +3 을 화면 왼쪽(ndcX=${ndc[0]})에 그렸다",
            ndc[0] < -0.01f,
        )
        // 같은 점이 v0.3.6 카메라에서는 오른쪽 → 부호가 실제로 뒤집혔음을 함께 고정한다.
        val fixed = ViewRig.project(cameraVp(track, 100.0, 0.0), p[0].toDouble(), 0.0, p[2].toDouble())
        assertTrue("v0.3.6 카메라는 오른쪽", fixed[0] > 0.01f)
    }

    /** v0.3.5 까지 쓰던 표준 gluLookAt(오른쪽 = forward × up). */
    private fun legacyLookAt(out: FloatArray, ex: Double, ey: Double, ez: Double, cx: Double, cy: Double, cz: Double) {
        var fx = cx - ex
        var fy = cy - ey
        var fz = cz - ez
        val fl = sqrt(fx * fx + fy * fy + fz * fz)
        fx /= fl; fy /= fl; fz /= fl
        // s = f × up, up = (0,1,0)
        var sx = -fz
        var sy = 0.0
        var sz = fx
        val sl = sqrt(sx * sx + sz * sz)
        sx /= sl; sz /= sl
        // u = s × f
        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx
        out[0] = sx.toFloat(); out[1] = ux.toFloat(); out[2] = (-fx).toFloat(); out[3] = 0f
        out[4] = sy.toFloat(); out[5] = uy.toFloat(); out[6] = (-fy).toFloat(); out[7] = 0f
        out[8] = sz.toFloat(); out[9] = uz.toFloat(); out[10] = (-fz).toFloat(); out[11] = 0f
        out[12] = (-(sx * ex + sy * ey + sz * ez)).toFloat()
        out[13] = (-(ux * ex + uy * ey + uz * ez)).toFloat()
        out[14] = (fx * ex + fy * ey + fz * ez).toFloat()
        out[15] = 1f
    }

    // ------------------------------------------------------------------ 행렬 자체 검증

    @Test
    fun `투영 행렬은 near 를 NDC -1, far 를 NDC +1 로 보낸다`() {
        val vp = FloatArray(16)
        ViewRig.perspective(vp, aspect = 1f)
        val near = ViewRig.project(vp, 0.0, 0.0, -ViewRig.NEAR_M.toDouble())
        val far = ViewRig.project(vp, 0.0, 0.0, -ViewRig.FAR_M.toDouble())
        assertEquals("near 평면", -1f, near[2], 1e-3f)
        assertEquals("far 평면", 1f, far[2], 1e-2f)
    }

    @Test
    fun `운전석 lookAt 은 북쪽 진행에서 정면을 -z(카메라 앞) · 오른쪽을 +x 로 둔다`() {
        val view = FloatArray(16)
        ViewRig.lookAtCockpit(
            view,
            eyeX = 0.0, eyeY = 4.0, eyeZ = -10.0,
            centerX = 0.0, centerY = 2.0, centerZ = 24.0,
        )
        // 뷰 행렬만 곱하면 w = 1 이므로 project() 의 결과는 눈 좌표계(x 오른쪽, y 위, z 뒤)다.
        val front = ViewRig.project(view, 0.0, 2.0, 24.0)
        assertTrue("정면 점은 카메라 앞(z < 0): ${front[2]}", front[2] < 0f)
        assertEquals("정면 점은 화면 중앙", 0f, front[0], 1e-4f)

        val right = ViewRig.project(view, 5.0, 2.0, 24.0)
        assertTrue("월드 +x 는 눈 좌표 +x(화면 오른쪽): ${right[0]}", right[0] > 0f)

        val up = ViewRig.project(view, 0.0, 9.0, 24.0)
        assertTrue("위쪽 점은 눈 좌표 +y", up[1] > 0f)
    }
}
