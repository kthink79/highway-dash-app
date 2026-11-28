package com.highwaydash.app.gl

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.Log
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
        glRenderer.onFailure = { post { notifyFailure() } }
    }

    fun setScene(track: Track, car: CarSpec, paint: PaintSpec) {
        try {
            glRenderer.setScene(track, car, paint)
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

    /**
     * EGL 구성 선택기: [GlConfigSpec.attempts] 목록을 순서대로 시도해
     * 멀티샘플(4x MSAA) 구성을 먼저 고르고, 실패하면 일반 구성으로 내려간다.
     *
     * v0.3.3: `eglChooseConfig` 가 돌려준 후보를 그대로 쓰지 않고,
     * `eglGetConfigAttrib` 으로 **창 서피스 + ES2 + 깊이 버퍼** 조건을 다시 확인한다.
     * (창 서피스를 못 만드는 구성을 고르면 `eglCreateWindowSurface` 실패로 앱이 죽었다.)
     */
    class MsaaConfigChooser(private val samples: Int = 4) : EGLConfigChooser {

        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig? {
            for (attribs in GlConfigSpec.attempts(samples)) {
                val config = pick(egl, display, attribs)
                if (config != null) return config
            }
            // 마지막 안전망: 속성 조건 없이 기기가 가진 구성 중 쓸 수 있는 하나.
            return pickAny(egl, display)
        }

        private fun pick(egl: EGL10, display: EGLDisplay, attribs: IntArray): EGLConfig? {
            val count = IntArray(1)
            if (!egl.eglChooseConfig(display, attribs, null, 0, count) || count[0] <= 0) return null
            val configs = arrayOfNulls<EGLConfig>(count[0])
            if (!egl.eglChooseConfig(display, attribs, configs, count[0], count) || count[0] <= 0) return null
            return firstUsable(egl, display, configs.take(count[0]).filterNotNull(), minDepth = 16)
        }

        private fun pickAny(egl: EGL10, display: EGLDisplay): EGLConfig? {
            val count = IntArray(1)
            if (!egl.eglGetConfigs(display, null, 0, count) || count[0] <= 0) return null
            val configs = arrayOfNulls<EGLConfig>(count[0])
            if (!egl.eglGetConfigs(display, configs, count[0], count) || count[0] <= 0) return null
            val list = configs.take(count[0]).filterNotNull()
            // 깊이 16 이상을 먼저, 없으면 깊이 조건 없이(창 서피스·ES2 는 계속 필수).
            return firstUsable(egl, display, list, minDepth = 16)
                ?: firstUsable(egl, display, list, minDepth = 0)
        }

        /** 느린 구성(EGL_SLOW_CONFIG)을 피해 먼저 훑고, 그래도 없으면 caveat 을 허용한다. */
        private fun firstUsable(
            egl: EGL10,
            display: EGLDisplay,
            configs: List<EGLConfig>,
            minDepth: Int,
        ): EGLConfig? {
            for (requireNoCaveat in booleanArrayOf(true, false)) {
                for (config in configs) {
                    val surface = attrib(egl, display, config, GlConfigSpec.EGL_SURFACE_TYPE)
                    val renderable = attrib(egl, display, config, GlConfigSpec.EGL_RENDERABLE_TYPE)
                    val depth = attrib(egl, display, config, GlConfigSpec.EGL_DEPTH_SIZE)
                    val caveat = attrib(egl, display, config, GlConfigSpec.EGL_CONFIG_CAVEAT)
                    if (surface < 0 || renderable < 0 || depth < 0 || caveat < 0) continue
                    if (!GlConfigSpec.isUsable(surface, renderable, depth, minDepth)) continue
                    if (requireNoCaveat && !GlConfigSpec.hasNoCaveat(caveat)) continue
                    return config
                }
            }
            return null
        }

        /** 속성 하나를 읽는다. 읽지 못하면 -1(쓸 수 없는 구성으로 취급). */
        private fun attrib(egl: EGL10, display: EGLDisplay, config: EGLConfig, what: Int): Int {
            val value = IntArray(1)
            return if (egl.eglGetConfigAttrib(display, config, what, value)) value[0] else -1
        }
    }

    private companion object {
        const val TAG = "HighwayGlView"
    }
}
