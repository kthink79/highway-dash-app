package com.highwaydash.app.gl

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.Log
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.Tuning

/**
 * v0.9.3: 차고 쇼룸 표면(GL). Compose 카드 안에 들어가 차를 천천히 돌려 보여 준다.
 *
 * 터치를 받지 않고(카드 스크롤을 막지 않도록), 화면이 붙어 있는 동안만 그린다.
 * GL 을 쓸 수 없는 기기에서는 [onFailure] 로 알리고 차고는 기존 2D 그림으로 넘어간다.
 */
class GarageGlView(context: Context) : GLSurfaceView(context) {

    private val glRenderer = GarageGlRenderer()

    var onFailure: (() -> Unit)? = null

    init {
        setEGLContextClientVersion(2)
        // 주행 화면과 같은 구성(RGBA8888 + 깊이 16). 실기에서 검증된 값이다.
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(glRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
        isClickable = false
        isFocusable = false
        glRenderer.onFailure = { post { onFailure?.invoke() } }
    }

    fun setCar(car: CarSpec, paint: PaintSpec, tuning: Tuning = Tuning.STOCK) {
        try {
            glRenderer.setCar(car, paint, tuning)
            requestRender()
        } catch (t: Throwable) {
            Log.e(TAG, "쇼룸 차량 설정 실패", t)
            onFailure?.invoke()
        }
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
        const val TAG = "GarageGlView"
    }
}
