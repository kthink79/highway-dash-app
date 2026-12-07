package com.highwaydash.app.game

/**
 * v0.9.2: 눈·비 노면에서 "조향이 느려지는" 대신 "차가 미끄러지는" 것을 표현하는 물리 계수.
 *
 * v0.9.1 까지는 조향 최대 횡이동 속도(`steerCap`)와 조향 응답(1/s)에 노면 그립을 그대로
 * 곱했다. 눈 그립(0.54)이면 조향 속도가 절반으로 줄어 방향을 바꾸는 데 두 배가 걸렸고,
 * 사용자는 이 느낌을 "눈이 오면 방향 전환 스피드가 현저히 떨어진다"로 받아들였다.
 * 미끄러운 노면의 실제 느낌은 핸들이 둔한 것이 아니라 **차가 핸들과 별개로 옆으로
 * 흘러가는 것**이므로 v0.9.2 부터는 그립과 조향 속도를 분리한다.
 *
 *  - 조향 속도([authority]): 그립이 낮아도 5% 안쪽으로만 줄어든다(눈 0.945).
 *  - 조향 응답([response]): 눈에서도 86%를 지킨다. 핸들이 "먹는" 느낌이다.
 *  - 미 끄 럼([slip], [slide], [driftPush]): 그립이 낮을수록 차체가 명령보다 더 옆으로
 *    흘러가고(관성), 핸들을 놓아도 그 방향으로 계속 미끄러진다.
 *  - 구동력([traction]): 가속이 답답하게 깎이지 않도록 눈에서도 89%를 남긴다.
 *
 * 순수 Kotlin 이라 JVM 단위 테스트([com.highwaydash.app.SurfaceDynamicsTest])로 수치를 고정한다.
 */
object SurfaceDynamics {

    /** 조향 최대 횡이동 속도 배율. grip 1.0 → 1.0, 비 0.74 → 0.969, 눈 0.54 → 0.945. */
    fun authority(grip: Double): Double = 0.88 + 0.12 * grip.coerceIn(0.0, 1.2)

    /** 조향 응답(1/s). 맑음 10.0, 비 9.2, 눈 8.6 — 방향 전환이 답답하게 느려지지 않는다. */
    fun response(grip: Double): Double = 10.0 - 3.0 * (1.0 - grip).coerceIn(0.0, 1.0)

    /** 미끄럼 정도 0(건조) ~ 0.6(빙판). 1 − 그립. */
    fun slip(grip: Double): Double = (1.0 - grip).coerceIn(0.0, 0.6)

    /**
     * 핸들을 놓았을 때 옆 속도가 남는 비율. 맑음 1.0(바로 멈춘다) → 눈 0.75(한참 흘러간다).
     * 방향을 바꾸는 쪽(핸들을 더 돌리는 쪽)은 이 값을 쓰지 않는다 — 반대 조향은 바로 먹는다.
     */
    fun hold(grip: Double): Double = 0.45 + 0.55 * grip.coerceIn(0.0, 1.0)

    /** 같은 조향 속도에서도 차체가 흘러가는 거리 배율 — 맑음 1.0, 비 1.14, 눈 1.25. */
    fun slide(grip: Double): Double = 1.0 + 0.55 * slip(grip)

    /** 코너에서 바깥으로 밀려 흘러가는 힘의 배율 — 눈일수록 크게 미끄러진다. */
    fun driftPush(grip: Double): Double = 0.9 + 1.2 * slip(grip)

    /** 코너를 돌 때 깎이는 속도 배율(눈일수록 미끄러져 감속이 적다). */
    fun scrubScale(grip: Double): Double = 1.0 - 0.45 * slip(grip)

    /** 가속 시 구동력 배율. 맑음 1.0, 차고 기본 눈 0.89 — 속도가 답답하게 깎이지 않는다. */
    fun traction(grip: Double): Double = 0.76 + 0.24 * grip.coerceIn(0.0, 1.2)
}
