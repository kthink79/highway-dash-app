package com.highwaydash.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.4 회귀 테스트: 크래시 리포터가 사용자에게 보여 주는 요약 문구.
 *
 * 화면 배너·"복사" 버튼이 이 문자열을 그대로 쓰므로, 스레드·예외·메시지가 빠지지 않고
 * 스택트레이스 상단이 함께 담기는지 확인한다(Android Context 없이 검증 가능한 부분).
 */
class CrashInfoTest {

    private val sample = CrashInfo(
        at = "2026-11-28 15:02:11",
        version = "0.3.4",
        thread = "GLThread 421",
        exceptionClass = "java.lang.RuntimeException",
        message = "eglCreateWindowSurface failed",
        stack = """
            java.lang.RuntimeException: eglCreateWindowSurface failed
            at android.opengl.GLSurfaceView${'$'}EglHelper.createSurface(GLSurfaceView.java:1185)
        """.trimIndent(),
    )

    @Test
    fun `요약에 시각·버전·스레드·예외·스택이 모두 담긴다`() {
        val text = sample.summary()
        assertTrue(text.contains("2026-11-28 15:02:11"))
        assertTrue(text.contains("0.3.4"))
        assertTrue(text.contains("GLThread 421"))
        assertTrue(text.contains("java.lang.RuntimeException"))
        assertTrue(text.contains("eglCreateWindowSurface failed"))
        assertTrue(text.contains("at android.opengl.GLSurfaceView"))
    }

    @Test
    fun `메시지가 없으면 예외 클래스만 머리말로 보여 준다`() {
        val noMessage = sample.copy(message = "")
        assertEquals("java.lang.RuntimeException", noMessage.headline())
        // 메시지 줄은 비어 있을 때 넣지 않는다.
        assertTrue(!noMessage.summary().contains("메시지:"))
    }

    @Test
    fun `메시지가 있으면 머리말에 함께 붙는다`() {
        assertEquals(
            "java.lang.RuntimeException: eglCreateWindowSurface failed",
            sample.headline(),
        )
    }
}
