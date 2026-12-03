package com.highwaydash.app.gl

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v0.8.0 GL 비 입자 배치.
 *
 * ### 무엇이 잘못됐었나 (비 올 때 우측 아래가 깨져 보이던 원인)
 * v0.7.0 `drawParticles` 는 빗줄기를 **카메라를 중심으로 한 링**에 두었다.
 *   `rad = 1.0 + hash * 26.0`, `x = cam + right * cos(ang) * rad + forward * (4 + fall)`
 * 1. 반지름이 1m 부터 시작해 카메라 바로 옆(1~3m)에도 빗줄기가 생겼다. 길이 1.5m 짜리
 *    삼각형이 1m 앞에 있으면 화면에서 수백 픽셀짜리 반투명 쐐기로 번진다. 이 쐐기들이
 *    화면 가장자리(특히 우측 아래)에서 겹쳐 '그래픽이 깨진' 얼룩으로 보였다.
 * 2. 삼각형이 **세계 X축에 고정**돼 있어서, 카메라 방향이 바뀌면 어떤 빗줄기는 옆으로
 *    눕고 어떤 것은 사라졌다(같은 비인데 모양이 제각각).
 * 3. 빗줄기를 카메라 각도·거리로 자르지 않아 화면 밖/카메라 뒤쪽까지 그렸다.
 * 4. 바닥(y-1.5)이 지면 아래로 내려가 지면에 잘린 삼각형이 남았다.
 *
 * ### 지금
 * 카메라 기준 상자(앞 2.5~40m, 옆 ±22m, 높이 0.5~17m)에 빗줄기를 고르게 두고,
 * 카메라를 향하는 빌보드 사각형으로 그린다(그리는 쪽은 `HighwayGlRenderer.drawParticles`).
 * 6m 안쪽 빗줄기는 거리에 비례해 옅게, 30m 밖은 안개처럼 사라지게 해서 화면을 덮지 않는다.
 */
object RainField {

    const val COUNT = 280

    /** 카메라에서 이보다 가까운 빗줄기는 두지 않는다(화면을 뒤덮는 거대한 쐐기 방지). */
    const val NEAR_M = 2.5
    const val FAR_M = 40.0
    const val HALF_WIDTH_M = 22.0

    /** 빗줄기가 떨어지는 세계 높이 범위(m). */
    const val BOTTOM_Y = 0.5
    const val TOP_Y = 17.0

    /** 가까운 빗줄기 감쇠가 끝나는 거리(m). */
    const val FADE_NEAR_M = 6.0
    /** 먼 빗줄기가 완전히 사라지는 거리(m). */
    const val FADE_FAR_M = 38.0

    class Drop(
        val x: Float,
        val y: Float,
        val z: Float,
        val length: Float,
        val width: Float,
        val alpha: Float,
    )

    /**
     * 이번 프레임 빗줄기를 채운다. 좌표는 월드 좌표(차체 로컬이 아니라 씬과 같은 축)다.
     *
     * @param yaw 카메라 진행 방향(라디안, `ViewRig` 와 같은 규약)
     */
    fun drops(
        camX: Double,
        camZ: Double,
        yaw: Double,
        elapsed: Double,
        out: MutableList<Drop> = ArrayList(COUNT),
    ): MutableList<Drop> {
        out.clear()
        val fx = sin(yaw)
        val fz = cos(yaw)
        val rx = cos(yaw)
        val rz = -sin(yaw)
        val span = TOP_Y - BOTTOM_Y
        for (i in 0 until COUNT) {
            val fwd = NEAR_M + unit(i, 2) * (FAR_M - NEAR_M)
            // 옆으로는 넓게(±22m) 퍼뜨리되, 화면 중앙에 몰리지 않게 균등 분포로 둔다.
            val side = (unit(i, 3) * 2.0 - 1.0) * HALF_WIDTH_M
            // 떨어지는 속도: 먼 빗줄기일수록 빠르게(깊이 차이를 만든다).
            val speed = 17.0 + 11.0 * unit(i, 4) + fwd * 0.25
            val phase = (elapsed * speed + unit(i, 5) * span) % span
            val y = TOP_Y - phase
            val dist = sqrt(fwd * fwd + side * side)
            if (y < BOTTOM_Y || y > TOP_Y) continue
            val nearFade = ((dist - NEAR_M) / (FADE_NEAR_M - NEAR_M)).coerceIn(0.0, 1.0)
            val farFade = ((FADE_FAR_M - dist) / (FADE_FAR_M - FADE_NEAR_M)).coerceIn(0.0, 1.0)
            val alpha = 0.34 * nearFade * farFade
            if (alpha < 0.004) continue
            val len = 0.9 + 0.9 * unit(i, 6)
            val width = 0.05 + 0.035 * unit(i, 7)
            out.add(
                Drop(
                    x = (camX + rx * side + fx * fwd).toFloat(),
                    y = y.toFloat(),
                    z = (camZ + rz * side + fz * fwd).toFloat(),
                    length = len.toFloat(),
                    width = width.toFloat(),
                    alpha = alpha.toFloat(),
                )
            )
        }
        return out
    }

    /** 결정적 해시(0~1). 같은 프레임에서는 항상 같은 빗줄기 배치가 나온다. */
    private fun unit(i: Int, salt: Int): Double {
        var h = (i + 1) * 374761393 + salt * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        val v = (h xor (h ushr 16)) and 0x7fffffff
        return v / 2147483647.0
    }
}
