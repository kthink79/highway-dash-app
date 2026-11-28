package com.highwaydash.app

import com.highwaydash.app.gl.GlConfigSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.3 회귀 테스트: 출발 버튼을 누르면 앱이 종료되던 크래시를 막는다.
 *
 * 원인: v0.3.2 의 EGL 후보 목록에 EGL_SURFACE_TYPE(EGL_WINDOW_BIT) 이 없어,
 * 드라이버가 창 서피스를 지원하지 않는 구성을 돌려줄 수 있었고 그 구성으로
 * `eglCreateWindowSurface` 가 실패하면 GL 스레드가 예외로 죽었다.
 *
 * - 모든 후보(최소 구성 포함)가 창 서피스를 요구해야 한다.
 * - 돌려받은 구성은 창 서피스 + ES2 + 깊이 16 이상을 다시 만족해야 한다.
 * - 값은 Khronos EGL 1.x 정의와 같아야 한다.
 */
class GlConfigSpecTest {

    @Test
    fun `EGL 상수 값이 Khronos 정의와 같다`() {
        assertEquals(0x3033, GlConfigSpec.EGL_SURFACE_TYPE)
        assertEquals(0x0004, GlConfigSpec.EGL_WINDOW_BIT)
        assertEquals(0x3027, GlConfigSpec.EGL_CONFIG_CAVEAT)
        assertEquals(0x3040, GlConfigSpec.EGL_RENDERABLE_TYPE)
        assertEquals(0x0004, GlConfigSpec.EGL_OPENGL_ES2_BIT)
        assertEquals(0x3038, GlConfigSpec.EGL_NONE)
    }

    @Test
    fun `모든 후보가 창 서피스를 요구한다`() {
        val attempts = GlConfigSpec.attempts(4)
        assertTrue("후보가 여러 개여야 한다", attempts.size >= 3)
        for ((index, attribs) in attempts.withIndex()) {
            assertTrue(
                "${index + 1}번 후보에 EGL_SURFACE_TYPE = EGL_WINDOW_BIT 이 있어야 한다",
                indexOfPair(attribs, GlConfigSpec.EGL_SURFACE_TYPE, GlConfigSpec.EGL_WINDOW_BIT) >= 0,
            )
            assertTrue(
                "${index + 1}번 후보는 ES2 렌더러블 타입을 요청해야 한다",
                indexOfPair(attribs, GlConfigSpec.EGL_RENDERABLE_TYPE, GlConfigSpec.EGL_OPENGL_ES2_BIT) >= 0,
            )
            assertEquals("속성은 EGL_NONE 으로 끝난다", GlConfigSpec.EGL_NONE, attribs.last())
            assertEquals("속성은 key/value 쌍 + EGL_NONE 이다", 1, attribs.size % 2)
        }
    }

    @Test
    fun `최소 구성 후보도 창 서피스를 유지한다`() {
        val last = GlConfigSpec.attempts(4).last()
        assertTrue(
            "마지막 안전망 후보에서도 EGL_SURFACE_TYPE 이 빠지면 안 된다",
            indexOfPair(last, GlConfigSpec.EGL_SURFACE_TYPE, GlConfigSpec.EGL_WINDOW_BIT) >= 0,
        )
        assertTrue("최소 구성은 깊이 16", indexOfPair(last, GlConfigSpec.EGL_DEPTH_SIZE, 16) >= 0)
        // 최소 구성에는 알파 채널을 요구하지 않는다(구형 기기 매칭률).
        assertEquals(-1, indexOfPair(last, GlConfigSpec.EGL_ALPHA_SIZE, 8))
    }

    @Test
    fun `창 서피스를 못 만드는 구성은 쓸 수 없다`() {
        val pbufferOnly = 0x0001
        assertFalse(
            "pbuffer 전용 구성은 eglCreateWindowSurface 에서 실패한다",
            GlConfigSpec.isUsable(pbufferOnly, GlConfigSpec.EGL_OPENGL_ES2_BIT, 24),
        )
        assertFalse(
            "ES2 로 렌더링할 수 없는 구성은 쓸 수 없다",
            GlConfigSpec.isUsable(GlConfigSpec.EGL_WINDOW_BIT, 0x0001, 24),
        )
        assertFalse(
            "깊이 버퍼가 16 미만이면 쓸 수 없다",
            GlConfigSpec.isUsable(GlConfigSpec.EGL_WINDOW_BIT, GlConfigSpec.EGL_OPENGL_ES2_BIT, 0),
        )
        assertTrue(
            "창 + ES2 + 깊이 16 이면 쓸 수 있다",
            GlConfigSpec.isUsable(GlConfigSpec.EGL_WINDOW_BIT, GlConfigSpec.EGL_OPENGL_ES2_BIT, 16),
        )
        assertTrue(
            "창 + pbuffer 를 함께 지원하는 구성도 쓸 수 있다",
            GlConfigSpec.isUsable(0x0001 or GlConfigSpec.EGL_WINDOW_BIT, GlConfigSpec.EGL_OPENGL_ES2_BIT, 24),
        )
    }

    @Test
    fun `느린 구성은 같은 조건이면 뒤로 미룬다`() {
        assertEquals(GlConfigSpec.EGL_NONE, 0x3038)
        assertTrue("caveat 없음", GlConfigSpec.hasNoCaveat(GlConfigSpec.EGL_NONE))
        assertFalse("SLOW_CONFIG 는 선호하지 않는다", GlConfigSpec.hasNoCaveat(0x3039))
        assertFalse("NON_CONFORMANT_CONFIG 도 선호하지 않는다", GlConfigSpec.hasNoCaveat(0x3051))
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
