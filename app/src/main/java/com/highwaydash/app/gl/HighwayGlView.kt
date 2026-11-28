package com.highwaydash.app.gl

import android.content.Context
import android.opengl.GLSurfaceView
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.route.Track
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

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
        // 4x MSAA 우선, 미지원 기기는 깊이 버퍼 구성만 바꿔 안전하게 폴백한다.
        setEGLConfigChooser(MsaaConfigChooser(4))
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

    /**
     * EGL 구성 선택기: [GlConfigSpec.attempts] 목록을 순서대로 시도해
     * 멀티샘플(4x MSAA) 구성을 먼저 고르고, 실패하면 일반 구성으로 내려간다.
     */
    class MsaaConfigChooser(private val samples: Int = 4) : EGLConfigChooser {

        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig? {
            for (attribs in GlConfigSpec.attempts(samples)) {
                val config = pick(egl, display, attribs)
                if (config != null) return config
            }
            // 마지막 안전망: 기기가 알려주는 아무 구성이나 하나 고른다.
            return pickAny(egl, display)
        }

        private fun pick(egl: EGL10, display: EGLDisplay, attribs: IntArray): EGLConfig? {
            val count = IntArray(1)
            if (!egl.eglChooseConfig(display, attribs, null, 0, count) || count[0] <= 0) return null
            val configs = arrayOfNulls<EGLConfig>(count[0])
            if (!egl.eglChooseConfig(display, attribs, configs, count[0], count)) return null
            return configs.firstOrNull { it != null }
        }

        private fun pickAny(egl: EGL10, display: EGLDisplay): EGLConfig? {
            val count = IntArray(1)
            if (!egl.eglGetConfigs(display, null, 0, count) || count[0] <= 0) return null
            val configs = arrayOfNulls<EGLConfig>(count[0])
            if (!egl.eglGetConfigs(display, configs, count[0], count)) return null
            return configs.firstOrNull { it != null }
        }
    }
}
