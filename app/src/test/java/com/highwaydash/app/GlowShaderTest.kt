package com.highwaydash.app

import com.highwaydash.app.gl.GlConfigSpec
import com.highwaydash.app.gl.GlowBuilder
import com.highwaydash.app.gl.Shaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.2 회귀 테스트: 네모나게 보이던 빛무리(가로등·헤드라이트·언더글로우)를 고친 부분을 막는다.
 *
 * - GlowBuilder 정점은 x,y,z,u,v,r,g,b,a 9 float(36 bytes) 이어야 한다.
 * - GLOW 셰이더는 UV 를 받아 dot(vUv,vUv) 기반 원형 감쇠를 계산해야 한다.
 * - 4x MSAA EGL 구성이 첫 후보여야 한다.
 * - 차체 도장 셰이더 분기(플래그 6)가 프레넬·환경 반사를 계산해야 한다.
 */
class GlowShaderTest {

    @Test
    fun `빛무리 정점은 UV 를 포함한 9 float 이다`() {
        assertEquals("stride 는 36 bytes", 36, GlowBuilder.STRIDE)
        assertEquals(9, GlowBuilder.FLOATS)
        val b = GlowBuilder()
        b.radialQuad(
            floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 0f, 0f),
            floatArrayOf(1f, 1f, 0f), floatArrayOf(0f, 1f, 0f),
            1f, 0.5f, 0.25f, 0.8f,
        )
        val v = b.build()
        // 사각형 하나 = 삼각형 2개 = 정점 6개
        assertEquals(6 * 9, v.size)
        // 첫 정점: 위치(0,0,0), UV(-1,-1)
        assertEquals(0f, v[0], 0f)
        assertEquals(-1f, v[3], 0f)
        assertEquals(-1f, v[4], 0f)
        // 두 번째 정점(오른쪽 아래): UV(1,-1)
        assertEquals(1f, v[9 + 3], 0f)
        assertEquals(-1f, v[9 + 4], 0f)
        // 색·알파는 5~8 번
        assertEquals(1f, v[5], 0f)
        assertEquals(0.8f, v[8], 0f)
    }

    @Test
    fun `UV 없는 빛은 균일하게 그려진다`() {
        val b = GlowBuilder()
        b.triangle(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 1f, 1f)
        val v = b.build()
        assertEquals(3 * 9, v.size)
        for (i in 0 until 3) {
            assertEquals("uv 는 0", 0f, v[i * 9 + 3], 0f)
            assertEquals("uv 는 0", 0f, v[i * 9 + 4], 0f)
        }
    }

    @Test
    fun `GLOW 셰이더가 UV 기반 원형 감쇠를 계산한다`() {
        val vs = Shaders.GLOW_VS
        val fs = Shaders.GLOW_FS
        assertTrue("정점 셰이더가 aUv 를 받아야 한다", vs.contains("attribute vec2 aUv"))
        assertTrue("vUv 를 넘겨야 한다", vs.contains("varying vec2 vUv"))
        assertTrue("프래그먼트가 vUv 를 써야 한다", fs.contains("dot(vUv, vUv)"))
        // GLSL ES 1.00 은 edge0 >= edge1 인 smoothstep 을 정의하지 않는다 — 뒤집어 쓴다.
        assertTrue(
            "가장자리에서 사라져야 한다(엣지를 뒤집은 smoothstep 금지)",
            fs.contains("1.0 - smoothstep(0.25, 1.0, r2)"),
        )
        assertFalse("엣지가 뒤집힌 smoothstep 은 미정의 동작이다", fs.contains("smoothstep(1.0, 0.25"))
        // 사각형 경계가 남지 않도록 알파가 0 에 가까우면 버린다.
        assertTrue("아주 흐린 조각은 버린다", fs.contains("discard"))
    }

    @Test
    fun `차체 도장 셰이더가 프레넬과 환경 반사를 계산한다`() {
        val fs = Shaders.LIT_FS
        assertTrue("차체 플래그 분기", fs.contains("vFlag > 5.5 && vFlag < 6.5"))
        assertTrue("프레넬", fs.contains("fres"))
        assertTrue("환경 반사", fs.contains("uSkyTop"))
        assertTrue("클리어코트 하이라이트", fs.contains("coat"))
        assertTrue("GLSL ES 1.00 에는 mat3(mat4) 가 없다", !fs.contains("mat3("))
    }

    @Test
    fun `채도 셰이더가 재질 플래그를 흘리지 않는다`() {
        // 플래그 7(고무)은 물(5) 분기에 빨려들면 안 된다.
        assertTrue(Shaders.LIT_FS.contains("vFlag > 4.5 && vFlag < 5.5"))
        assertTrue(Shaders.LIT_FS.contains("vFlag >= 6.5"))
    }

    @Test
    fun `EGL 구성은 4x MSAA 를 먼저 시도하고 안전하게 폴백한다`() {
        val attempts = GlConfigSpec.attempts(4)
        assertTrue("후보가 여러 개여야 한다", attempts.size >= 3)

        val first = attempts[0]
        assertTrue("첫 후보는 MSAA", indexOfPair(first, GlConfigSpec.EGL_SAMPLE_BUFFERS, 1) >= 0)
        assertTrue("첫 후보는 4x", indexOfPair(first, GlConfigSpec.EGL_SAMPLES, 4) >= 0)
        assertEquals("속성은 EGL_NONE 으로 끝난다", GlConfigSpec.EGL_NONE, first.last())

        // 두 번째 MSAA 후보는 깊이만 다르다.
        assertTrue(indexOfPair(attempts[1], GlConfigSpec.EGL_SAMPLES, 4) >= 0)
        assertTrue(indexOfPair(attempts[1], GlConfigSpec.EGL_DEPTH_SIZE, 24) >= 0)

        // 마지막 후보는 MSAA 없이도 동작해야 한다(구형 기기).
        assertFalse(
            "마지막 후보는 MSAA 를 요구하지 않는다",
            indexOfPair(attempts.last(), GlConfigSpec.EGL_SAMPLE_BUFFERS, 1) >= 0,
        )
        for (a in attempts) assertEquals("모든 속성 목록은 EGL_NONE 으로 끝난다", GlConfigSpec.EGL_NONE, a.last())
    }

    private fun indexOfPair(attribs: IntArray, key: Int, value: Int): Int {
        var i = 0
        while (i + 1 < attribs.size) {
            if (attribs[i] == key && attribs[i + 1] == value) return i
            i += 2
        }
        return -1
    }
}
