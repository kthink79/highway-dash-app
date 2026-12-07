package com.highwaydash.app.gl

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.Tuning
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v0.9.3: 차고 쇼룸 렌더러 — 고른 차를 **천천히 돌려 보여 준다**.
 *
 * 주행용 [HighwayGlRenderer] 는 도로·경치·교통까지 그리지만, 여기서는 차 한 대와 바닥만
 * 그린다. 차체 메시는 주행과 같은 [VehicleBuilder.buildPlayer] 라서 도색·데칼·스포일러·
 * 튜닝 외형이 그대로 보이고, 조명은 주행과 같은 LIT 셰이더를 써서 같은 재질감이 난다.
 *
 * 화면 구성: 어두운 배경(지평선은 안개로 이어짐) → 바닥 → 턴테이블 판 → 접지 그림자 → 차.
 */
class GarageGlRenderer : GLSurfaceView.Renderer {

    /** Compose 에서 넘기는 최신 차량. GL 스레드가 프레임 시작에 반영한다. */
    @Volatile
    private var wantedCar: CarSpec? = null

    @Volatile
    private var wantedPaint: PaintSpec = PaintSpec.DEFAULT

    @Volatile
    private var wantedTuning: Tuning = Tuning.STOCK

    @Volatile
    private var failed = false

    var onFailure: (() -> Unit)? = null

    private var lit: GlProgram? = null
    private var floor: GlMesh? = null
    private var turntable: GlMesh? = null
    private var shadow: GlMesh? = null
    private var carMesh: GlMesh? = null
    private var carId: String? = null
    private var carPaint: PaintSpec? = null
    private var carTuning: Tuning? = null

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)

    private var viewW = 1
    private var viewH = 1
    private var startNanos = 0L

    fun setCar(car: CarSpec, paint: PaintSpec, tuning: Tuning = Tuning.STOCK) {
        wantedCar = car
        wantedPaint = paint
        wantedTuning = tuning
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (failed) return
        try {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glClearColor(BG[0], BG[1], BG[2], 1f)
            lit = GlProgram(Shaders.LIT_VS, Shaders.LIT_FS)
            floor = GlMesh(floorMesh()).also { it.upload() }
            turntable = GlMesh(discMesh(3.55f, 0.006f, floatArrayOf(0.085f, 0.092f, 0.115f))).also { it.upload() }
            shadow = GlMesh(shadowMesh()).also { it.upload() }
            startNanos = 0L
            carMesh?.release()
            carMesh = null
            carId = null
        } catch (t: Throwable) {
            Log.e(TAG, "쇼룸 초기화 실패", t)
            fail()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width.coerceAtLeast(1)
        viewH = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, viewW, viewH)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (failed) return
        try {
            draw()
        } catch (t: Throwable) {
            Log.e(TAG, "쇼룸 렌더 실패", t)
            fail()
        }
    }

    private fun draw() {
        val p = lit ?: return
        val now = System.nanoTime()
        if (startNanos == 0L) startNanos = now
        val elapsed = (now - startNanos) / 1_000_000_000.0

        // ---- 차 메시(바뀌었을 때만 새로 만든다)
        val car = wantedCar
        val paint = wantedPaint
        val tuning = wantedTuning
        if (car != null && (carMesh == null || car.id != carId || paint != carPaint || tuning != carTuning)) {
            carMesh?.release()
            carMesh = try {
                VehicleBuilder.buildPlayer(car, paint, tuning).also { it.upload() }
            } catch (t: Throwable) {
                Log.e(TAG, "쇼룸 차 메시 생성 실패", t)
                fail()
                null
            }
            carId = car.id
            carPaint = paint
            carTuning = tuning
        }

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val yaw = ShowroomRig.yawRad(elapsed)
        val eye = ShowroomRig.eye(yaw)
        val target = ShowroomRig.target()
        val aspect = viewW.toFloat() / viewH.toFloat()
        val fovY = ShowroomRig.fovYDeg(aspect)
        val f = (1.0 / kotlin.math.tan(Math.toRadians(fovY / 2.0))).toFloat()
        for (i in proj.indices) proj[i] = 0f
        proj[0] = f / aspect
        proj[5] = f
        proj[10] = (ShowroomRig.FAR_M + ShowroomRig.NEAR_M) / (ShowroomRig.NEAR_M - ShowroomRig.FAR_M)
        proj[11] = -1f
        proj[14] = 2f * ShowroomRig.FAR_M.toFloat() * ShowroomRig.NEAR_M / (ShowroomRig.NEAR_M - ShowroomRig.FAR_M)
        Matrix.setLookAtM(
            view, 0,
            eye[0].toFloat(), eye[1].toFloat(), eye[2].toFloat(),
            target[0].toFloat(), target[1].toFloat(), target[2].toFloat(),
            0f, 1f, 0f,
        )
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        Matrix.setIdentityM(model, 0)

        p.use()
        GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, vp, 0)
        GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
        GLES20.glUniform3f(p.uniform("uCamera"), eye[0].toFloat(), eye[1].toFloat(), eye[2].toFloat())
        GLES20.glUniform3f(p.uniform("uFogColor"), BG[0], BG[1], BG[2])
        GLES20.glUniform1f(p.uniform("uFogStart"), 7.5f)
        GLES20.glUniform1f(p.uniform("uFogEnd"), 26f)
        GLES20.glUniform3f(p.uniform("uLightDir"), LIGHT[0], LIGHT[1], LIGHT[2])
        GLES20.glUniform3f(p.uniform("uSkyTop"), SKY_TOP[0], SKY_TOP[1], SKY_TOP[2])
        GLES20.glUniform3f(p.uniform("uSkyHorizon"), SKY_HORIZON[0], SKY_HORIZON[1], SKY_HORIZON[2])
        GLES20.glUniform1f(p.uniform("uWet"), 0f)
        GLES20.glUniform1f(p.uniform("uNight"), 1f)
        GLES20.glUniform1f(p.uniform("uAlpha"), 1f)

        floor?.draw(p)
        turntable?.draw(p)

        // ---- 접지 그림자(차 밑을 부드럽게 어둡게)
        shadow?.let { sh ->
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
            GLES20.glPolygonOffset(-1.0f, -8.0f)
            GLES20.glUniform1f(p.uniform("uAlpha"), 0.18f)
            sh.draw(p)
            GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
            GLES20.glUniform1f(p.uniform("uAlpha"), 1f)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        carMesh?.draw(p)
    }

    private fun fail() {
        if (failed) return
        failed = true
        try {
            onFailure?.invoke()
        } catch (t: Throwable) {
            Log.e(TAG, "onFailure 콜백 실패", t)
        }
    }

    // ---------------------------------------------------------------- 바닥 메시

    /** 바닥 — 카메라가 어디를 봐도 화면을 채우도록 넉넉한 판. 안개로 배경에 녹아든다. */
    private fun floorMesh(): FloatArray {
        val b = MeshBuilder(64)
        val s = 90f
        val c = floatArrayOf(0.055f, 0.062f, 0.080f)
        b.quad(
            floatArrayOf(-s, 0f, -s), floatArrayOf(s, 0f, -s),
            floatArrayOf(s, 0f, s), floatArrayOf(-s, 0f, s),
            0f, 1f, 0f, c[0], c[1], c[2], GlFormat.FLAG_MATTE,
        )
        return b.build()
    }

    /** 턴테이블 판 — 차 밑의 밝은 원판. */
    private fun discMesh(radius: Float, y: Float, color: FloatArray): FloatArray {
        val b = MeshBuilder(9 * 46 * 3)
        val seg = 44
        for (i in 0 until seg) {
            val a0 = 2.0 * PI * i / seg
            val a1 = 2.0 * PI * (i + 1) / seg
            b.vertex(0f, y, 0f, 0f, 1f, 0f, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex((radius * cos(a0)).toFloat(), y, (radius * sin(a0)).toFloat(), 0f, 1f, 0f, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex((radius * cos(a1)).toFloat(), y, (radius * sin(a1)).toFloat(), 0f, 1f, 0f, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
        }
        return b.build()
    }

    /** 접지 그림자 — 차체 아래 타원 세 겹(가운데가 진하다). FLAG_SHADOW 로 알파만 준다. */
    private fun shadowMesh(): FloatArray {
        val b = MeshBuilder(3 * 40 * 3 * 9)
        val rx = 2.35f
        val rz = 1.15f
        val seg = 28
        for (layer in 0 until 3) {
            val k = 1f - layer * 0.22f
            for (i in 0 until seg) {
                val a0 = 2.0 * PI * i / seg
                val a1 = 2.0 * PI * (i + 1) / seg
                b.vertex(0f, 0.012f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, GlFormat.FLAG_SHADOW)
                b.vertex((rx * k * cos(a0)).toFloat(), 0.012f, (rz * k * sin(a0)).toFloat(), 0f, 1f, 0f, 0f, 0f, 0f, GlFormat.FLAG_SHADOW)
                b.vertex((rx * k * cos(a1)).toFloat(), 0.012f, (rz * k * sin(a1)).toFloat(), 0f, 1f, 0f, 0f, 0f, 0f, GlFormat.FLAG_SHADOW)
            }
        }
        return b.build()
    }

    private companion object {
        const val TAG = "GarageGlRenderer"

        /** 배경(지평선 너머) — 바닥이 안개로 이 색에 녹아든다. */
        val BG = floatArrayOf(0.030f, 0.038f, 0.058f)

        /** 차체 반사에 쓰는 스튜디오 하늘. */
        val SKY_TOP = floatArrayOf(0.10f, 0.14f, 0.26f)
        val SKY_HORIZON = floatArrayOf(0.34f, 0.38f, 0.52f)

        /** 키 라이트 방향(정규화). */
        val LIGHT: FloatArray = run {
            val v = floatArrayOf(-0.42f, 0.78f, -0.46f)
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }
    }
}
