package com.highwaydash.app.gl

/**
 * EGL 구성 선택용 상수·후보 목록 (v0.3.3 기획, v0.3.4 부터 참고용 유틸).
 *
 * v0.3.4: 이 후보 목록을 쓰는 `MsaaConfigChooser` 가 "출발" 크래시의 원인이라
 * `HighwayGlView` 는 v0.3.1 에서 검증된 기본 구성(`setEGLConfigChooser(8,8,8,8,16,0)`)을
 * 쓴다. 이 파일은 EGL 속성·판정 로직과 그 단위 테스트를 남겨 두기 위한 것이며
 * 런타임 경로에서는 호출되지 않는다.
 *
 * `GLSurfaceView` 의 기본 `setEGLConfigChooser(8,8,8,8,16,0)` 는 멀티샘플링을 요청하지 않아
 * 차선·차량 외곽선에 계단 현상이 남았다. 여기서는 **EGL_SAMPLE_BUFFERS=1, EGL_SAMPLES=4**
 * 구성부터 시도하고, 기기가 4x MSAA 를 지원하지 않으면 깊이 버퍼 구성만 바꿔가며 안전하게
 * 폴백한다(마지막에는 깊이 16비트 일반 구성).
 *
 * v0.3.3: v0.3.2 의 속성 목록에 **EGL_SURFACE_TYPE / EGL_WINDOW_BIT** 가 빠져 있었다.
 * 드라이버에 따라 `eglChooseConfig` 가 창 서피스를 지원하지 않는(pbuffer 전용) 구성을
 * 돌려주고, 그 구성으로 `eglCreateWindowSurface` 를 부르면 실패해 GL 스레드가
 * RuntimeException 으로 죽으면서 앱이 종료됐다(출발 버튼 제보). 모든 후보에 창 서피스 조건을
 * 넣고, 돌려받은 구성도 한 번 더 검사한다([isUsable]).
 *
 * Android 프레임워크에 의존하지 않는 순수 정수 목록·판정 함수라 단위 테스트로 검증한다.
 * 값은 Khronos EGL 1.x 정의와 같다(EGL10 상수의 값).
 */
object GlConfigSpec {

    const val EGL_ALPHA_SIZE = 0x3021
    const val EGL_BLUE_SIZE = 0x3022
    const val EGL_GREEN_SIZE = 0x3023
    const val EGL_RED_SIZE = 0x3024
    const val EGL_DEPTH_SIZE = 0x3025
    const val EGL_STENCIL_SIZE = 0x3026
    const val EGL_CONFIG_CAVEAT = 0x3027
    const val EGL_SAMPLES = 0x3031
    const val EGL_SAMPLE_BUFFERS = 0x3032
    const val EGL_SURFACE_TYPE = 0x3033
    const val EGL_RENDERABLE_TYPE = 0x3040
    const val EGL_NONE = 0x3038

    /** 창(윈도) 서피스 지원 — GLSurfaceView 가 실제로 쓰는 서피스 종류. */
    const val EGL_WINDOW_BIT = 0x0004
    /** OpenGL ES 2.0 렌더러블 비트. [EGL_WINDOW_BIT] 와 값은 같지만 속성 영역이 다르다. */
    const val EGL_OPENGL_ES2_BIT = 0x0004

    /**
     * chooseConfig 에 차례로 넘길 속성 목록. 앞에서부터 처음 성공하는 구성을 쓴다.
     *
     * 1) 4x MSAA + 깊이 16 / 2) 4x MSAA + 깊이 24 / 3) MSAA 없이 깊이 16
     * 4) MSAA 없이 깊이 24 / 5) 최소 구성(깊이 16)
     *
     * 다섯 후보 모두 **EGL_SURFACE_TYPE = EGL_WINDOW_BIT** 을 포함한다(창 서피스를 못 쓰는
     * 구성을 애초에 고르지 않게 한다).
     */
    fun attempts(samples: Int = 4): List<IntArray> = listOf(
        attributes(depth = 16, sampleBuffers = 1, samples = samples),
        attributes(depth = 24, sampleBuffers = 1, samples = samples),
        attributes(depth = 16, sampleBuffers = 0, samples = 0),
        attributes(depth = 24, sampleBuffers = 0, samples = 0),
        attributes(depth = 16, sampleBuffers = 0, samples = 0, minimal = true),
    )

    /**
     * 지정 깊이 (+선택적 멀티샘플) 구성 하나의 속성 배열.
     *
     * [minimal] 이면 조합을 줄인 최소 구성(RGB565)으로 만든다 — 구형 기기 안전망.
     */
    fun attributes(depth: Int, sampleBuffers: Int, samples: Int, minimal: Boolean = false): IntArray {
        val values = ArrayList<Int>(24)
        if (minimal) {
            values += listOf(EGL_RED_SIZE, 5, EGL_GREEN_SIZE, 6, EGL_BLUE_SIZE, 5)
        } else {
            values += listOf(EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8)
        }
        values += listOf(EGL_DEPTH_SIZE, depth, EGL_SURFACE_TYPE, EGL_WINDOW_BIT)
        if (sampleBuffers > 0 && samples > 0) {
            values += listOf(EGL_SAMPLE_BUFFERS, sampleBuffers, EGL_SAMPLES, samples)
        }
        values += listOf(EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE)
        return values.toIntArray()
    }

    /**
     * `eglChooseConfig` 가 돌려준 구성 하나를 실제로 써도 되는지 판정한다.
     *
     * - 창 서피스를 지원해야 한다(EGL_SURFACE_TYPE 에 EGL_WINDOW_BIT).
     * - OpenGL ES 2.0 으로 렌더링할 수 있어야 한다(EGL_RENDERABLE_TYPE 에 EGL_OPENGL_ES2_BIT).
     * - 깊이 버퍼가 [minDepth] 이상이어야 한다(기본 16비트).
     *
     * 이 조건을 만족하지 않는 구성을 고르면 `eglCreateWindowSurface`/`eglCreateContext` 가
     * 실패해 GL 스레드가 앱을 죽인다.
     */
    fun isUsable(
        surfaceType: Int,
        renderableType: Int,
        depthSize: Int,
        minDepth: Int = 16,
    ): Boolean =
        (surfaceType and EGL_WINDOW_BIT) != 0 &&
            (renderableType and EGL_OPENGL_ES2_BIT) != 0 &&
            depthSize >= minDepth

    /** 느린 구성(EGL_SLOW_CONFIG)이 아닌지 — 같은 조건이면 이쪽을 먼저 고른다. */
    fun hasNoCaveat(caveat: Int): Boolean = caveat == EGL_NONE
}
