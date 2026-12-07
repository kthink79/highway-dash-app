package com.highwaydash.app.gl

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * v0.9.3: 차고 **쇼룸 턴테이블** 카메라.
 *
 * 사용자 요청(2026-12-07): "차고에서 차량 모습이 측면이 아니라 대각, 측면이 같이 보이면 더
 * 좋을 거 같은데 아니면 느리게 회전을 하는 것도 좋겠어". 차고 위쪽 카드에서 고른 차가
 * **앞면(헤드라이트·그릴)과 옆면(도어·휠·스포일러)이 함께 보이는 3/4 각도**로 천천히
 * 한 바퀴 도는 화면을 보여 준다.
 *
 * 카메라는 차를 중심으로 수평으로만 돈다(높이는 고정). 화면에 맞추는 방식은 세로 화각이
 * 아니라 **가로 화각**을 고정하는 것이다 — 카드의 세로/가로 비가 기기마다 달라도 차가
 * 화면 폭의 같은 비율로 보이고, 세로 각도는 그 비율에서 계산한다.
 */
object ShowroomRig {

    /** 카메라가 도는 반지름(m). 망원 쪽이라 가까운 끝과 먼 쪽의 크기 차가 크지 않다. */
    const val ORBIT_RADIUS_M = 10.5

    /** 카메라 높이(m) — 살짝 위에서 내려다본다(앞유리·보닛 윗면이 보인다). */
    const val EYE_HEIGHT_M = 2.2

    /** 바라보는 높이(m) — 차체 가운데. */
    const val LOOK_AT_Y_M = 0.6

    /** 가로 화각(도). 망원 쪽이라 차가 찌그러지지 않는다. */
    const val FOV_X_DEG = 30.0

    /** 근평면·원평면(m). */
    const val NEAR_M = 0.2f
    const val FAR_M = 80f

    /** 한 바퀴 도는 시간(초). 느리게 — 26초에 한 바퀴. */
    const val TURN_SECONDS = 26.0

    /** 처음 보이는 각도(도). 앞면과 옆면이 함께 보이는 3/4. */
    const val START_YAW_DEG = -34.0

    /** [elapsedSec] 초 뒤의 카메라 방위(라디안). 0 이면 차 정면. */
    fun yawRad(elapsedSec: Double): Double =
        Math.toRadians(START_YAW_DEG) - elapsedSec / TURN_SECONDS * 2.0 * PI

    /** 방위 [yawRad] 에서의 카메라 위치 [x, y, z]. */
    fun eye(yawRad: Double): DoubleArray = doubleArrayOf(
        sin(yawRad) * ORBIT_RADIUS_M,
        EYE_HEIGHT_M,
        cos(yawRad) * ORBIT_RADIUS_M,
    )

    /** 카메라가 바라보는 점 [x, y, z]. */
    fun target(): DoubleArray = doubleArrayOf(0.0, LOOK_AT_Y_M, 0.0)

    /** 화면 비 [aspect] 에서 가로 화각을 지키는 세로 화각(도). */
    fun fovYDeg(aspect: Float): Float {
        val a = aspect.toDouble().coerceIn(0.2, 6.0)
        return (2.0 * Math.toDegrees(atan(tan(Math.toRadians(FOV_X_DEG / 2.0)) / a))).toFloat()
    }
}
