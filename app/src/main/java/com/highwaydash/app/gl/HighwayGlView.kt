package com.highwaydash.app.gl

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.Log
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.route.Track

/**
 * Compose 화면 아래에 깔리는 OpenGL ES 2.0 표면.
 *
 * 터치·HUD는 모두 Compose 오버레이가 담당하므로 이 뷰는 터치를 받지 않는다.
 * 렌더 상태는 [pushState]로 매 프레임 전달되며, GL 스레드는 최신 스냅샷만 읽는다.
 *
 * v0.3.4: EGL 구성 선택을 v0.3.1 실기에서 정상 동작이 확인된
 * `setEGLConfigChooser(8, 8, 8, 8, 16, 0)`(RGBA8888 + 깊이 16)으로 되돌렸다.
 * v0.3.2~v0.3.3 의 4x MSAA 구성 선택(MsaaConfigChooser)은 "출발" 을 누르면
 * 앱이 죽는 원인이었다. 구성 선택은 `GLSurfaceView` 기본 경로에 맡기고,
 * 멀티샘플 대신 화면 해상도 렌더링으로 계단 현상을 줄인다.
 * (MSAA 후보 목록 [GlConfigSpec] 과 그 단위 테스트는 참고용 유틸로 남겨 둔다.)
 */
class HighwayGlView(context: Context) : GLSurfaceView(context) {

    private val glRenderer = HighwayGlRenderer()

    /** GL 초기화 실패 시 Compose 쪽에 알린다(구형 기기 폴백 렌더러). */
    var onFailure: (() -> Unit)? = null

    init {
        setEGLContextClientVersion(2)
        // v0.3.1 에서 실기 동작이 검증된 구성. 커스텀 chooseConfig 경로를 쓰지 않는다.
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(glRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
        isClickable = false
        isFocusable = false
        glRenderer.onFailure = { post { notifyFailure() } }
    }

    fun setScene(track: Track, car: CarSpec, paint: PaintSpec, tuning: Tuning = Tuning.STOCK) {
        try {
            glRenderer.setScene(track, car, paint, tuning)
            requestRender()
        } catch (t: Throwable) {
            // 장면 준비 단계에서 무엇이 터져도 앱을 죽이지 않고 2D 폴백으로 넘긴다.
            Log.e(TAG, "setScene 실패", t)
            notifyFailure()
        }
    }

    fun setPaint(paint: PaintSpec) {
        try {
            glRenderer.setPaint(paint)
            requestRender()
        } catch (t: Throwable) {
            Log.e(TAG, "setPaint 실패", t)
            notifyFailure()
        }
    }

    fun pushState(state: GlFrameState) {
        try {
            glRenderer.state = state
        } catch (t: Throwable) {
            Log.e(TAG, "pushState 실패", t)
        }
    }

    private fun notifyFailure() {
        onFailure?.invoke()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        runCatching { onResume() }
    }

    override fun onDetachedFromWindow() {
        runCatching { onPause() }
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TAG = "HighwayGlView"
    }
}
