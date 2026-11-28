package com.highwaydash.app.gl

/**
 * EGL 구성 선택용 상수·후보 목록 (v0.3.2).
 *
 * `GLSurfaceView` 의 기본 `setEGLConfigChooser(8,8,8,8,16,0)` 는 멀티샘플링을 요청하지 않아
 * 차선·차량 외곽선에 계단 현상이 남았다. 여기서는 **EGL_SAMPLE_BUFFERS=1, EGL_SAMPLES=4**
 * 구성부터 시도하고, 기기가 4x MSAA 를 지원하지 않으면 깊이 버퍼 구성만 바꿔가며 안전하게
 * 폴백한다(마지막에는 깊이 16비트 일반 구성).
 *
 * Android 프레임워크에 의존하지 않는 순수 정수 목록이라 단위 테스트로 검증한다.
 * 값은 Khronos EGL 1.x 정의와 같다(EGL10 상수의 값).
 */
object GlConfigSpec {

    const val EGL_ALPHA_SIZE = 0x3021
    const val EGL_BLUE_SIZE = 0x3022
    const val EGL_GREEN_SIZE = 0x3023
    const val EGL_RED_SIZE = 0x3024
    const val EGL_DEPTH_SIZE = 0x3025
    const val EGL_STENCIL_SIZE = 0x3026
    const val EGL_SAMPLES = 0x3031
    const val EGL_SAMPLE_BUFFERS = 0x3032
    const val EGL_RENDERABLE_TYPE = 0x3040
    const val EGL_OPENGL_ES2_BIT = 0x0004
    const val EGL_NONE = 0x3038

    /**
     * chooseConfig 에 차례로 넘길 속성 목록. 앞에서부터 처음 성공하는 구성을 쓴다.
     *
     * 1) 4x MSAA + 깊이 16 / 2) 4x MSAA + 깊이 24 / 3) MSAA 없이 깊이 16
     * 4) MSAA 없이 깊이 24 / 5) 최소 구성(깊이 16)
     */
    fun attempts(samples: Int = 4): List<IntArray> = listOf(
        attributes(depth = 16, sampleBuffers = 1, samples = samples),
        attributes(depth = 24, sampleBuffers = 1, samples = samples),
        attributes(depth = 16, sampleBuffers = 0, samples = 0),
        attributes(depth = 24, sampleBuffers = 0, samples = 0),
        intArrayOf(
            EGL_RED_SIZE, 5, EGL_GREEN_SIZE, 6, EGL_BLUE_SIZE, 5,
            EGL_DEPTH_SIZE, 16, EGL_NONE,
        ),
    )

    /** RGBA8888 + 지정 깊이 + 멀티샘플 구성 하나의 속성 배열. */
    fun attributes(depth: Int, sampleBuffers: Int, samples: Int): IntArray {
        val values = ArrayList<Int>(24)
        values += listOf(EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8)
        values += listOf(EGL_DEPTH_SIZE, depth)
        if (sampleBuffers > 0 && samples > 0) {
            values += listOf(EGL_SAMPLE_BUFFERS, sampleBuffers, EGL_SAMPLES, samples)
        }
        values += listOf(EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE)
        return values.toIntArray()
    }
}
