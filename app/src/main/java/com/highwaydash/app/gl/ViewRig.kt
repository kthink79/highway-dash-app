package com.highwaydash.app.gl

import com.highwaydash.app.route.TrackPose
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 3D 월드 좌표와 카메라(추적 시점)·투영 행렬을 한 곳에서 정의한다.
 *
 * ### 월드 좌표(지도 그대로)
 * `x = 트랙 x`, `z = 트랙 y`, `y = 높이`. 진행 방향은 `(sin h, 0, cos h)`,
 * 플레이어 기준 **오른쪽**은 `(cos h, 0, -sin h)`(=`lateral` + 방향)다.
 * 노면·가드레일·가로등·교통 차량·아이템·아이템 빛무리·2D 폴백 렌더러
 * ([com.highwaydash.app.ui.render.RaceCamera])·미니맵([com.highwaydash.app.game.NavProjection])
 * 이 모두 이 규약을 쓴다. 위치 계산은 반드시 [worldX]/[worldZ]를 거쳐 한 곳에서만 한다.
 *
 * ### 카메라: 왜 x 축을 뒤집는가 (v0.3.6)
 * 실기기에서 "핸들·손으로 미는 방향과 차가 반대로 간다"는 피드백의 원인은 카메라였다.
 * 위 월드 좌표는 지도(x=동, z=북) 그대로인데, OpenGL 카메라는 **-Z 를 바라보는**
 * 오른손 좌표계다. 그래서 `(sin h, 0, cos h)`(북)를 바라보게 두고 표준 `lookAt`
 * (`오른쪽 = forward × up`)을 쓰면 화면의 +x 가 `(-cos h, 0, sin h)`, 즉 진행 방향의
 * **왼쪽**이 된다. 결과적으로 `lateral` + (오른쪽)이 화면 왼쪽으로 그려져 조향이
 * 거울처럼 뒤집혔고, 우커브도 화면에서는 좌커브로 보였다.
 *
 * 그래서 운전석 시점에서는 화면 오른쪽 축을 `up × forward = (cos h, 0, -sin h)`
 * (= 진행 방향의 실제 오른쪽)로 잡는다([lookAtCockpit]). 이 한 곳만 고치면
 * 도로·차선·가드레일·가로등·표지판·터널·교량·교통 차량·아이템·플레이어 차량·빛무리·
 * 스피드 라인·비/눈 입자가 **모두 같은 월드**를 쓰므로 함께 맞는다(좌우 반전된 화면이
 * 아니라, 지도를 운전석에서 본 정상 시점이 된다).
 */
object ViewRig {

    /** 원근 투영 시야각(세로). v0.3.0 부터 쓰던 값. */
    const val FOV_Y_DEG = 64f
    const val NEAR_M = 0.25f
    const val FAR_M = 3000f

    /** 카메라가 바라보는 거리(m). */
    const val LOOK_AHEAD_M = 34.0

    // ------------------------------------------------------------------ 월드 좌표

    /** [lateral] +3m 지점의 월드 x. lateral + = 진행 방향 오른쪽. */
    fun worldX(pose: TrackPose, lateral: Double): Double = pose.x + cos(pose.heading) * lateral

    /** [lateral] +3m 지점의 월드 z. */
    fun worldZ(pose: TrackPose, lateral: Double): Double = pose.y - sin(pose.heading) * lateral

    /** 플레이어 차량의 월드 x(= [worldX]). */
    fun playerX(pose: TrackPose, lateral: Double): Double = worldX(pose, lateral)

    /** 플레이어 차량의 월드 z(= [worldZ]). */
    fun playerZ(pose: TrackPose, lateral: Double): Double = worldZ(pose, lateral)

    /** 진행 방향 단위 벡터의 x. */
    fun forwardX(heading: Double): Double = sin(heading)

    /** 진행 방향 단위 벡터의 z. */
    fun forwardZ(heading: Double): Double = cos(heading)

    /** 화면 오른쪽(진행 방향의 실제 오른쪽) 단위 벡터의 x. */
    fun rightX(heading: Double): Double = cos(heading)

    /** 화면 오른쪽 단위 벡터의 z. */
    fun rightZ(heading: Double): Double = -sin(heading)

    // ------------------------------------------------------------------ 추적 카메라

    /** 속도에 따른 카메라 후방 거리(m). */
    fun backDistance(speedKmh: Double): Double = 11.0 + (speedKmh / 220.0).coerceIn(0.0, 1.0) * 2.2

    /** 속도에 따른 카메라 높이(m). */
    fun eyeHeight(speedKmh: Double): Double = 4.35 + (speedKmh / 220.0).coerceIn(0.0, 1.0) * 0.5

    /**
     * 추적 카메라의 **목표** 위치(플레이어 뒤 [backDistance]m, 높이 [eyeHeight]).
     * @return [x, y, z]
     */
    fun targetEye(pose: TrackPose, lateral: Double, speedKmh: Double): DoubleArray {
        val back = backDistance(speedKmh)
        return doubleArrayOf(
            playerX(pose, lateral) - forwardX(pose.heading) * back,
            eyeHeight(speedKmh),
            playerZ(pose, lateral) - forwardZ(pose.heading) * back,
        )
    }

    /**
     * 현재 카메라 위치·요(yaw)에서 바라보는 점.
     * @return [x, y, z]
     */
    fun lookPoint(eyeX: Double, eyeY: Double, eyeZ: Double, yaw: Double, braking: Boolean): DoubleArray {
        val dip = if (braking) -0.2 else 0.0
        return doubleArrayOf(
            eyeX + forwardX(yaw) * LOOK_AHEAD_M,
            eyeY - 1.9 + dip,
            eyeZ + forwardZ(yaw) * LOOK_AHEAD_M,
        )
    }

    // ------------------------------------------------------------------ 1인칭 운전석(v0.9.2)

    /**
     * 운전석 눈높이(m)의 기본값. 지면 기준 — 3인칭 카메라 높이(4.35m)와 달리 차 안에 앉은 높이다.
     *
     * v0.9.3: 실제 주행에서는 차종마다 보닛 끝 높이가 달라([COCKPIT_EYE_ABOVE_HOOD_M]) 눈높이를
     * 차체에서 계산해 넘긴다. 이 상수는 그 계산을 쓰지 않는 호출(테스트·옛 경로)의 기본값이다.
     */
    const val COCKPIT_EYE_Y = 1.28

    /**
     * v0.9.3: 1인칭에서 눈이 **보닛 앞끝(노즈) 위로** 얼마나 높은지(m).
     *
     * 눈높이를 고정하면 차종(쿠페 1.28m ~ SUV 1.74m)마다 화면 아래에 깔리는 보닛 양이
     * 달라진다 — SUV 는 보닛이 높아 화면을 22% 넘게 가렸다. 보닛 끝에서 같은 높이만큼
     * 눈을 두면 어느 차든 화면 아래 14~17%에 보닛 윗면과 엣지가 자연스럽게 걸린다.
     */
    const val COCKPIT_EYE_ABOVE_HOOD_M = 0.92

    /** 보닛 앞끝 높이(m)에서 1인칭 눈높이(m)를 구한다. */
    fun cockpitEyeHeightM(hoodNoseTopM: Double): Double = hoodNoseTopM + COCKPIT_EYE_ABOVE_HOOD_M

    /** 차 중심에서 앞유리 쪽으로 띄우는 거리(m). 보닛이 시야 아래로 지나갈 만큼만 앞에 둔다. */
    const val COCKPIT_FORWARD_M = 0.45

    /** 운전석 좌우 위치(m). 왼쪽 핸들(한국 기준) — 진행 방향의 왼쪽이라 음수. */
    const val COCKPIT_OFFSET_M = -0.33

    /** 1인칭에서 바라보는 거리(m). 3인칭(34m)보다 멀리 두어 지평선이 화면 가운데에 온다. */
    const val COCKPIT_LOOK_AHEAD_M = 62.0

    /** 1인칭에서 시선이 내려다보는 양(m). 62m 앞에서 1.7m 아래를 본다(≈1.6°). */
    const val COCKPIT_LOOK_DROP_M = 1.7

    /**
     * v0.9.2: 1인칭 운전석 카메라 위치(플레이어 차량 기준).
     * 3인칭처럼 뒤로 빼지 않고, 차의 진행 방향 축 위에서 운전석 자리에 눈을 둔다.
     * @return [x, y, z]
     */
    fun cockpitEye(
        pose: TrackPose,
        lateral: Double,
        eyeY: Double = COCKPIT_EYE_Y,
    ): DoubleArray {
        val px = playerX(pose, lateral)
        val pz = playerZ(pose, lateral)
        return doubleArrayOf(
            px + forwardX(pose.heading) * COCKPIT_FORWARD_M + rightX(pose.heading) * COCKPIT_OFFSET_M,
            eyeY,
            pz + forwardZ(pose.heading) * COCKPIT_FORWARD_M + rightZ(pose.heading) * COCKPIT_OFFSET_M,
        )
    }

    /** 1인칭에서 바라보는 점 — 앞 도로 위. 브레이크를 밟으면 살짝 더 내려다본다. */
    fun cockpitLook(eyeX: Double, eyeY: Double, eyeZ: Double, yaw: Double, braking: Boolean): DoubleArray {
        val drop = COCKPIT_LOOK_DROP_M + if (braking) 0.35 else 0.0
        return doubleArrayOf(
            eyeX + forwardX(yaw) * COCKPIT_LOOK_AHEAD_M,
            eyeY - drop,
            eyeZ + forwardZ(yaw) * COCKPIT_LOOK_AHEAD_M,
        )
    }

    // ------------------------------------------------------------------ 행렬

    /** 원근 투영 행렬(열 우선 4x4)을 [out]에 채운다. */
    fun perspective(out: FloatArray, aspect: Float, fovYDeg: Float = FOV_Y_DEG) {
        val f = (1.0 / tan(Math.toRadians(fovYDeg / 2.0))).toFloat()
        for (i in 0 until 16) out[i] = 0f
        out[0] = f / aspect
        out[5] = f
        out[10] = (FAR_M + NEAR_M) / (NEAR_M - FAR_M)
        out[11] = -1f
        out[14] = 2f * FAR_M * NEAR_M / (NEAR_M - FAR_M)
    }

    /**
     * 운전석 시점 lookAt(열 우선 4x4).
     *
     * 표준 `gluLookAt` 은 화면 오른쪽 축을 `forward × up` 으로 잡지만, 이 월드에서는
     * 그 값이 진행 방향의 **왼쪽**이 되어 좌우가 뒤집힌다([ViewRig] 문서 참고).
     * 여기서는 `up × forward` 를 써서 화면 오른쪽이 진행 방향의 실제 오른쪽이 되게 한다.
     */
    fun lookAtCockpit(
        out: FloatArray,
        eyeX: Double, eyeY: Double, eyeZ: Double,
        centerX: Double, centerY: Double, centerZ: Double,
    ) {
        // f = 정면(eye -> center)
        var fx = centerX - eyeX
        var fy = centerY - eyeY
        var fz = centerZ - eyeZ
        var len = kotlin.math.sqrt(fx * fx + fy * fy + fz * fz)
        if (len < 1e-9) {
            fx = 0.0; fy = 0.0; fz = 1.0; len = 1.0
        }
        fx /= len; fy /= len; fz /= len
        // s = up × f  (up = (0, 1, 0))  → 진행 방향의 실제 오른쪽
        var sx = 1.0 * fz - 0.0 * fy
        var sy = 0.0 * fx - 0.0 * fz
        var sz = 0.0 * fy - 1.0 * fx
        len = kotlin.math.sqrt(sx * sx + sy * sy + sz * sz)
        if (len < 1e-9) {
            // 정면이 수직(하늘·땅을 똑바로 봄)인 경우: 임의의 수평축으로 대체
            sx = 1.0; sy = 0.0; sz = 0.0
        } else {
            sx /= len; sy /= len; sz /= len
        }
        // u = f × s
        val ux = fy * sz - fz * sy
        val uy = fz * sx - fx * sz
        val uz = fx * sy - fy * sx

        out[0] = sx.toFloat(); out[1] = ux.toFloat(); out[2] = (-fx).toFloat(); out[3] = 0f
        out[4] = sy.toFloat(); out[5] = uy.toFloat(); out[6] = (-fy).toFloat(); out[7] = 0f
        out[8] = sz.toFloat(); out[9] = uz.toFloat(); out[10] = (-fz).toFloat(); out[11] = 0f
        out[12] = (-(sx * eyeX + sy * eyeY + sz * eyeZ)).toFloat()
        out[13] = (-(ux * eyeX + uy * eyeY + uz * eyeZ)).toFloat()
        out[14] = (fx * eyeX + fy * eyeY + fz * eyeZ).toFloat()
        out[15] = 1f
    }

    /** 열 우선 4x4 곱셈: out = a × b. (android.opengl.Matrix.multiplyMM 과 같은 규약) */
    fun multiply(out: FloatArray, a: FloatArray, b: FloatArray) {
        val tmp = FloatArray(16)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) sum += a[k * 4 + row] * b[col * 4 + k]
                tmp[col * 4 + row] = sum
            }
        }
        System.arraycopy(tmp, 0, out, 0, 16)
    }

    /** 뷰·투영 행렬을 한 번에 만든다: proj × view. */
    fun viewProjection(
        proj: FloatArray,
        view: FloatArray,
        vp: FloatArray,
        eyeX: Double, eyeY: Double, eyeZ: Double,
        lookX: Double, lookY: Double, lookZ: Double,
        aspect: Float,
        fovYDeg: Float = FOV_Y_DEG,
    ) {
        perspective(proj, aspect, fovYDeg)
        lookAtCockpit(view, eyeX, eyeY, eyeZ, lookX, lookY, lookZ)
        multiply(vp, proj, view)
    }

    /**
     * v0.6.0: 속도에 따른 시야각. 빠를수록 시야가 살짝 넓어져 속도감이 생긴다
     * (64° → 약 69°, 원근 왜곡이 눈에 띄지 않는 범위).
     */
    fun speedFovDeg(speedKmh: Double): Float =
        FOV_Y_DEG + 5f * (speedKmh / 220.0).coerceIn(0.0, 1.0).toFloat()

    /**
     * 월드 점을 화면 좌표로 투영한다.
     * @return [ndcX, ndcY, ndcZ, w] — w > 0 이면 카메라 앞, ndcX > 0 이면 화면 오른쪽.
     */
    fun project(vp: FloatArray, x: Double, y: Double, z: Double): FloatArray {
        val cx = vp[0] * x + vp[4] * y + vp[8] * z + vp[12]
        val cy = vp[1] * x + vp[5] * y + vp[9] * z + vp[13]
        val cz = vp[2] * x + vp[6] * y + vp[10] * z + vp[14]
        val cw = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
        if (cw == 0.0) return floatArrayOf(0f, 0f, 0f, 0f)
        return floatArrayOf(
            (cx / cw).toFloat(),
            (cy / cw).toFloat(),
            (cz / cw).toFloat(),
            cw.toFloat(),
        )
    }
}
