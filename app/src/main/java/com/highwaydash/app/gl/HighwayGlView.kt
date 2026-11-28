package com.highwaydash.app.gl

import android.content.Context
import android.opengl.GLSurfaceView
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.route.Track

/**
 * Compose 화면 아래에 깔리는 OpenGL ES 2.0 표면.
 *
 * 터치·HUD는 모두 Compose 오버레이가 담당하므로 이 뷰는 터치를 받지 않는다.
 * 렌더 상태는 [pushState]로 매 프레임 전달되며, GL 스레드는 최신 스냅샷만 읽는다.
 */
class HighwayGlView(context: Context) : GLSurfaceView(context) {

    private val glRenderer = HighwayGlRenderer()

    /** GL 초기화 실패 시 Compose 쪽에 알린다(구형 기기 폴백 렌더러). */
    var onFailure: (() -> Unit)? = null

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(glRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
        isClickable = false
        isFocusable = false
        glRenderer.onFailure = { post { onFailure?.invoke() } }
    }

    fun setScene(track: Track, car: CarSpec, paint: PaintSpec) {
        glRenderer.setScene(track, car, paint)
        requestRender()
    }

    fun setPaint(paint: PaintSpec) {
        glRenderer.setPaint(paint)
        requestRender()
    }

    fun pushState(state: GlFrameState) {
        glRenderer.state = state
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        runCatching { onResume() }
    }

    override fun onDetachedFromWindow() {
        runCatching { onPause() }
        super.onDetachedFromWindow()
    }
}
