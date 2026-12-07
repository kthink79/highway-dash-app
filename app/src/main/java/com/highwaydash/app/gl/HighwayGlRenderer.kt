package com.highwaydash.app.gl

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.ItemType
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.Track
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 교통 차량 한 대의 렌더 스냅샷(시뮬레이션 스레드 -> GL 스레드). */
data class TrafficSnapshot(
    val s: Double,
    val laneF: Double,
    val kind: TrafficKind,
    val colorSeed: Int,
    val braking: Boolean = false,
)

data class ItemSnapshot(val s: Double, val lateral: Double, val type: ItemType)

/** 한 프레임의 렌더 상태. 불변 객체로 넘겨 GL 스레드와 경합하지 않는다. */
data class GhostSnapshot(
    val s: Double,
    val lateral: Double,
    val carId: String,
)

data class GlFrameState(
    val s: Double = 0.0,
    val lateral: Double = 0.0,
    val speedKmh: Double = 0.0,
    val nitro: Double = 0.0,
    val nitroActive: Boolean = false,
    val braking: Boolean = false,
    val elapsed: Double = 0.0,
    val weather: WeatherType = WeatherType.CLEAR,
    val traffic: List<TrafficSnapshot> = emptyList(),
    val items: List<ItemSnapshot> = emptyList(),
    val shake: Double = 0.0,
    val curveLoad: Double = 0.0,
    val status: RaceStatus = RaceStatus.RUNNING,
    /** v0.5.0: 타임 어택 베스트 런 고스트 위치(없으면 null). */
    val ghost: GhostSnapshot? = null,
    /** v0.5.0: 야간 터널 구간인지. */
    val night: Boolean = false,
    /** v0.5.0: 헤드라이트 상태(야간 터널에서 끄면 앞이 보이지 않는다). */
    val headlights: Boolean = true,
    /** v0.9.2: 1인칭 운전석 시점인지(기본 3인칭). */
    val firstPerson: Boolean = false,
)

/**
 * OpenGL ES 2.0 실시간 3D 렌더러.
 *
 * - 정적: 노면/차선/가드레일/표지판/도심·산악·교량·터널 경치 (SceneBuilder)
 * - 동적: 플레이어·교통 차량, 헤드라이트 원뿔광, 브레이크등, 언더글로우 네온,
 *         니트로 화염, 스피드 라인, 비/눈 입자
 */
class HighwayGlRenderer : GLSurfaceView.Renderer {

    @Volatile
    var state: GlFrameState = GlFrameState()

    @Volatile
    private var track: Track? = null

    @Volatile
    private var car: CarSpec? = null

    @Volatile
    private var paint: PaintSpec = PaintSpec.DEFAULT

    /** v0.9.0: 튜닝 단계별 차량 외형(후드 덕트·인터쿨러·광폭 휠·윙). */
    @Volatile
    private var tuning: Tuning = Tuning.STOCK

    @Volatile
    private var sceneDirty = true

    @Volatile
    private var playerDirty = true

    @Volatile
    var failed: Boolean = false
        private set

    var onFailure: (() -> Unit)? = null

    private var litProgram: GlProgram? = null
    private var glowProgram: GlProgram? = null
    private var skyProgram: GlProgram? = null
    /** v0.7.0: 안내판 텍스처(지역명 글자)를 그리는 프로그램. */
    private var textProgram: GlProgram? = null

    private var sky: SkyMesh? = null
    private var scene: SceneBuilder.Scene? = null
    /** v0.7.0: 아틀라스 페이지별 텍스처 + 안내판 메시. */
    private var signBatches: List<SignBatch> = emptyList()
    private var playerMesh: GlMesh? = null
    /** v0.9.3: 1인칭 운전석에서 화면 아래에 깔리는 보닛 메시. */
    private var hoodMesh: GlMesh? = null
    private var ghostMesh: GlMesh? = null
    private var ghostCarId: String? = null
    private var trafficMeshes: Map<TrafficKind, List<GlMesh>> = emptyMap()
    private var groundMesh: GlMesh? = null

    // v0.6.0: 프레임마다 다시 만드는 메시는 VBO 를 돌려 쓴다(버퍼 생성·해제 반복 제거).
    private val shadowBuilder = MeshBuilder(16_384)
    private val shadowMesh = DynamicMesh()
    private val glowBatch = GlowBuilder(24_576)
    private val glowDynamic = DynamicGlowBuffer()

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)

    private var viewW = 1
    private var viewH = 1

    /** v0.9.3: 1인칭 눈높이 캐시(차가 바뀔 때만 다시 계산). */
    private var eyeHeightCarId: String? = null
    private var eyeHeightM = ViewRig.COCKPIT_EYE_Y

    // 부드러운 카메라 추적
    private var camX = Double.NaN
    private var camY = 0.0
    private var camZ = 0.0
    private var camYaw = 0.0
    private var lastNanos = 0L

    fun setScene(track: Track, car: CarSpec, paint: PaintSpec, tuning: Tuning = Tuning.STOCK) {
        try {
            this.track = track
            this.car = car
            this.paint = paint
            this.tuning = tuning
            this.sceneDirty = true
            this.camX = Double.NaN
        } catch (t: Throwable) {
            Log.e(TAG, "장면 설정 실패", t)
            fail()
        }
    }

    fun setPaint(paint: PaintSpec) {
        try {
            this.paint = paint
            this.playerDirty = true
        } catch (t: Throwable) {
            Log.e(TAG, "도장 설정 실패", t)
            fail()
        }
    }

    /** GL 쪽에서 무엇이 터지든 앱을 죽이지 않고 Compose 쪽 2D 렌더러로 넘긴다. */
    private fun fail() {
        failed = true
        try {
            onFailure?.invoke()
        } catch (t: Throwable) {
            Log.e(TAG, "onFailure 콜백 실패", t)
        }
    }

    // ---------------------------------------------------------------- GL 생명주기

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (failed) return
        try {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            // 건물·도로를 양면으로 그린다. 메시 생성 순서에 따라 앞면이 뒤집혀도
            // 화면에서 사라지는 일이 없도록 컬링을 끈다(삼각형 수가 적어 비용은 미미).
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glClearColor(0.02f, 0.03f, 0.06f, 1f)

            litProgram = GlProgram(Shaders.LIT_VS, Shaders.LIT_FS)
            glowProgram = GlProgram(Shaders.GLOW_VS, Shaders.GLOW_FS)
            skyProgram = GlProgram(Shaders.SKY_VS, Shaders.SKY_FS)
            textProgram = GlProgram(Shaders.TEXT_VS, Shaders.TEXT_FS)
            sky = SkyMesh().also { it.upload() }
            groundMesh = GlMesh(groundVertices()).also { it.upload() }
            playerMesh = buildPlayerMesh()
            hoodMesh = buildHoodMesh()
            trafficMeshes = TrafficKind.entries.associateWith { kind ->
                (0 until VehicleBuilder.trafficColors.size).map { i ->
                    VehicleBuilder.buildTraffic(kind, i).also { it.upload() }
                }
            }
            sceneDirty = true
        } catch (t: Throwable) {
            Log.e(TAG, "GL 초기화 실패 — 2D 폴백으로 전환", t)
            fail()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        try {
            viewW = max(1, width)
            viewH = max(1, height)
            GLES20.glViewport(0, 0, viewW, viewH)
        } catch (t: Throwable) {
            Log.e(TAG, "뷰포트 설정 실패", t)
            fail()
        }
    }

    /**
     * GLSurfaceView 의 GL 스레드는 onDrawFrame 에서 던진 예외를 그대로 밖으로 던져
     * 프로세스를 죽인다. 프레임 전체를 감싸 실패하면 2D 폴백([fail])으로 넘긴다.
     */
    override fun onDrawFrame(gl: GL10?) {
        if (failed) return
        try {
            drawFrame()
        } catch (t: Throwable) {
            Log.e(TAG, "프레임 렌더 실패 — 2D 폴백으로 전환", t)
            fail()
        }
    }

    private fun drawFrame() {
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
        lastNanos = now

        val p = litProgram ?: return
        val gp = glowProgram ?: return
        val sp = skyProgram ?: return
        val t = track
        if (t == null) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            return
        }
        if (sceneDirty) rebuildScene(t)
        if (playerDirty) {
            playerDirty = false
            playerMesh?.release()
            playerMesh = buildPlayerMesh()
            hoodMesh?.release()
            hoodMesh = buildHoodMesh()
        }

        val st = state
        val env = environmentFor(st)
        GLES20.glClearColor(env.fog[0], env.fog[1], env.fog[2], 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // ---- 카메라
        // 월드 좌표·오른쪽 벡터·추적 카메라·투영은 ViewRig 한 곳에서 정의한다.
        // (화면 오른쪽 = 진행 방향의 실제 오른쪽 → 조향 +1(우)이 화면에서도 오른쪽)
        val pose = t.poseAt(st.s)
        val h = pose.heading
        val playerX = ViewRig.playerX(pose, st.lateral)
        val playerZ = ViewRig.playerZ(pose, st.lateral)
        // v0.9.2: 1인칭은 운전석 눈높이에서 앞 도로를 본다. 3인칭은 차 뒤 높은 곳.
        // v0.9.3: 1인칭 눈높이는 차종의 보닛 끝 높이에서 계산한다(화면 아래 보닛 양을 일정하게).
        val firstPerson = st.firstPerson
        val target = if (firstPerson) {
            ViewRig.cockpitEye(pose, st.lateral, cockpitEyeHeight())
        } else {
            ViewRig.targetEye(pose, st.lateral, st.speedKmh)
        }
        val targetEyeX = target[0]
        val targetEyeZ = target[2]
        val eyeH = target[1]
        if (camX.isNaN()) {
            camX = targetEyeX
            camZ = targetEyeZ
            camYaw = h
        }
        // 1인칭은 눈이 차 안에 있어 늦게 따라오면 시야가 흔들린다 — 더 빠르게 붙인다.
        val follow = 1.0 - exp(-(if (firstPerson) 16.0 else 6.0) * dt.toDouble())
        camX += (targetEyeX - camX) * follow
        camZ += (targetEyeZ - camZ) * follow
        camY += (eyeH - camY) * follow
        var yawDelta = h - camYaw
        while (yawDelta > Math.PI) yawDelta -= 2 * Math.PI
        while (yawDelta < -Math.PI) yawDelta += 2 * Math.PI
        camYaw += yawDelta * (1.0 - exp(-(if (firstPerson) 15.0 else 9.0) * dt.toDouble()))

        val shake = st.shake
        // 1인칭에서는 눈이 차체 안에 있으므로 흔들림도 차체에 붙은 작은 진폭으로 준다.
        val shakeScale = if (firstPerson) 0.6 else 1.0
        val shakeX = sin(st.elapsed * 71.0) * shake * 0.35 * shakeScale
        val shakeY = cos(st.elapsed * 53.0) * shake * 0.22 * shakeScale
        val eyeX = camX + shakeX
        val eyeY = camY + shakeY
        val eyeZ = camZ

        val look = if (firstPerson) {
            ViewRig.cockpitLook(eyeX, eyeY, eyeZ, camYaw, st.braking)
        } else {
            ViewRig.lookPoint(eyeX, eyeY, eyeZ, camYaw, st.braking)
        }
        ViewRig.viewProjection(
            proj = proj,
            view = view,
            vp = vp,
            eyeX = eyeX, eyeY = eyeY, eyeZ = eyeZ,
            lookX = look[0], lookY = look[1], lookZ = look[2],
            aspect = viewW.toFloat() / viewH.toFloat(),
            // v0.6.0: 속도가 높을수록 시야각을 살짝 넓혀 속도감을 만든다.
            fovYDeg = ViewRig.speedFovDeg(st.speedKmh),
        )

        // ---- 하늘 (깊이 쓰기 끔)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        sp.use()
        GLES20.glUniform3f(sp.uniform("uTop"), env.skyTop[0], env.skyTop[1], env.skyTop[2])
        GLES20.glUniform3f(sp.uniform("uHorizon"), env.skyHorizon[0], env.skyHorizon[1], env.skyHorizon[2])
        GLES20.glUniform3f(sp.uniform("uSunColor"), env.sun[0], env.sun[1], env.sun[2])
        GLES20.glUniform2f(sp.uniform("uSunScreen"), env.sunScreenX, env.sunScreenY)
        GLES20.glUniform1f(sp.uniform("uNight"), env.night)
        // v0.6.0: 구름이 흘러가도록 시간을 넘긴다.
        GLES20.glUniform1f(sp.uniform("uTime"), st.elapsed.toFloat())
        sky?.draw(sp)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        // ---- LIT 프로그램 공통 유니폼
        p.use()
        GLES20.glUniform3f(p.uniform("uCamera"), eyeX.toFloat(), eyeY.toFloat(), eyeZ.toFloat())
        GLES20.glUniform3f(p.uniform("uFogColor"), env.fog[0], env.fog[1], env.fog[2])
        GLES20.glUniform1f(p.uniform("uFogStart"), env.fogStart)
        GLES20.glUniform1f(p.uniform("uFogEnd"), env.fogEnd)
        GLES20.glUniform3f(p.uniform("uLightDir"), env.light[0], env.light[1], env.light[2])
        GLES20.glUniform3f(p.uniform("uSkyTop"), env.skyTop[0], env.skyTop[1], env.skyTop[2])
        GLES20.glUniform3f(p.uniform("uSkyHorizon"), env.skyHorizon[0], env.skyHorizon[1], env.skyHorizon[2])
        GLES20.glUniform1f(p.uniform("uWet"), env.wet)
        GLES20.glUniform1f(p.uniform("uNight"), env.night)
        // v0.5.0: 일반 차체는 불투명, 고스트만 반투명으로 그린다.
        GLES20.glUniform1f(p.uniform("uAlpha"), 1f)

        // ---- 지면 (카메라 따라 이동하는 큰 판)
        identity(model)
        Matrix.translateM(model, 0, eyeX.toFloat(), -0.12f, eyeZ.toFloat())
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
        groundMesh?.draw(p)

        // ---- 정적 장면
        identity(model)
        GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, vp, 0)
        GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
        scene?.road?.draw(p)
        scene?.scenery?.draw(p)

        // ---- v0.9.0 정적 방향성 그림자(가로수·건물·방음벽·가로등)
        //      태양 방향으로 길게 누운 그림자를 알파 혼합으로 노면 위에 깐다.
        scene?.shadows?.let { sh ->
            if (sh.vertexCount > 0) {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                GLES20.glDepthMask(false)
                GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
                GLES20.glPolygonOffset(-1.0f, -12.0f)
                GLES20.glUniform1f(p.uniform("uAlpha"), STATIC_SHADOW_ALPHA)
                sh.draw(p)
                GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
                GLES20.glDepthMask(true)
                GLES20.glDisable(GLES20.GL_BLEND)
                GLES20.glUniform1f(p.uniform("uAlpha"), 1f)
            }
        }

        // ---- v0.7.0 안내판 글자(실제 노선·목적지·남은 거리)
        drawSignText(st)

        // ---- v0.6.0 차량 접지 그림자(아메비언트 오클루전) — 차체가 노면에 붙어 보이게 한다
        drawContactShadows(p, t, st, playerX, playerZ, h)

        // ---- 교통 차량
        for (v in st.traffic) {
            if (v.s < st.s - 160.0 || v.s > st.s + 900.0) continue
            val tp = t.poseAt(v.s)
            val lat = t.laneCenterAt(v.laneF, v.s)
            val vx = ViewRig.worldX(tp, lat)
            val vz = ViewRig.worldZ(tp, lat)
            val meshes = trafficMeshes[v.kind] ?: continue
            val mesh = meshes[((v.colorSeed % meshes.size) + meshes.size) % meshes.size]
            carModel(model, vx, 0.0, vz, tp.heading)
            Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
            GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
            mesh.draw(p)
        }

        // ---- 플레이어 차량
        // v0.9.2: 1인칭에서는 내 차 전체 메시를 그리지 않는다. 운전석에서 차 지붕·뒤통수가
        // 화면을 가리지 않고, 보닛은 시야 아래로 지나가므로 도로만 깨끗하게 보인다.
        // v0.9.3: 대신 앞유리 밑부터 코끝까지만 자른 보닛 메시를 같은 차체 변환으로 그린다.
        //         화면 아래 13~15%에 도색·데칼이 반영된 후드 윗면과 엣지가 걸린다.
        val roll = (pose.curvature * st.speedKmh * st.speedKmh * 0.00055).coerceIn(-0.10, 0.10)
        if (firstPerson) {
            hoodMesh?.let { hood ->
                // 카메라 흔들림은 눈에만 주면 차체와 따로 놀므로 보닛에도 같은 변위를 준다.
                carModel(
                    model, playerX + shakeX, shakeY, playerZ, h,
                    rollDeg = (-roll * 57.2958).toFloat(),
                    pitchDeg = if (st.braking) 1.6f else 0f,
                )
                Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
                GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, mvp, 0)
                GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
                hood.draw(p)
            }
        } else {
            carModel(model, playerX, 0.0, playerZ, h, rollDeg = (-roll * 57.2958).toFloat(), pitchDeg = if (st.braking) 1.6f else 0f)
            Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
            GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
            playerMesh?.draw(p)
        }

        // ---- v0.5.0 타임 어택 고스트 차량(반투명 3D)
        drawGhost(p, t, st)

        // ---- 정적 빛무리(가로등·네온·항공등)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        gp.use()
        GLES20.glUniformMatrix4fv(gp.uniform("uMVP"), 1, false, vp, 0)
        scene?.glows?.draw(gp)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)

        // ---- 동적 빛: 헤드라이트·브레이크·언더글로우·니트로·차량 후미등·아이템
        drawDynamicGlows(gp, t, st, playerX, playerZ, h, pose.curvature)

        // ---- 스피드 라인 / 비
        drawParticles(gp, env, st)
    }

    private companion object {
        const val TAG = "HighwayGlRenderer"

        /** 고스트 차체에 쓰는 바디 컬러 인덱스(시그널 블루 계열) — 알파와 함께 반투명으로 보인다. */
        const val GHOST_BODY_INDEX = 2

        /** 고스트 차량 투명도. */
        const val GHOST_ALPHA = 0.38f

        /** 접지 그림자를 까는 높이(m). 노면 크라운(가운데 0.10m) 위에 살짝 뜨게 둔다. */
        const val SHADOW_Y = 0.13f

        /** 그림자 한 겹의 알파(세 겹을 겹쳐 가운데가 진해진다). */
        const val SHADOW_ALPHA = 0.12f

        /** v0.9.0: 정적 지형 그림자 한 겹의 알파. */
        const val STATIC_SHADOW_ALPHA = 0.20f

        /** v0.9.0: 안내판을 이 거리 안에서 지나갈 때는 글자판을 그리지 않는다(화면을 덮는 순간 방지). */
        const val GANTRY_TEXT_CULL_M = 18.0
    }

    // ---------------------------------------------------------------- 접지 그림자

    /**
     * v0.6.0: 차량 아래에 부드러운 그림자를 깐다(접지 앰비언트 오클루전).
     *
     * 반투명 검정 사각형 세 겹을 겹쳐 가운데가 진하고 가장자리로 갈수록 연해지는
     * 얼룩을 만든다. LIT 셰이더의 FLAG_SHADOW 분기가 조명·림라이트를 건너뛰므로 밝은
     * 노면에서도 회색으로 뜨지 않고 자연스럽게 어두워진다. 한 프레임 메시를
     * [DynamicMesh] 로 올려 그리므로 드로우콜은 1회다.
     */
    private fun drawContactShadows(
        p: GlProgram,
        t: Track,
        st: GlFrameState,
        playerX: Double,
        playerZ: Double,
        heading: Double,
    ) {
        val c = car ?: return
        val b = shadowBuilder
        b.reset()
        fun layer(x: Double, z: Double, hd: Double, halfLen: Double, halfWid: Double) {
            val fx = ViewRig.forwardX(hd)
            val fz = ViewRig.forwardZ(hd)
            val rx = ViewRig.rightX(hd)
            val rz = ViewRig.rightZ(hd)
            fun q(l: Double, w: Double): FloatArray = floatArrayOf(
                (x + fx * l + rx * w).toFloat(), SHADOW_Y, (z + fz * l + rz * w).toFloat(),
            )
            b.quad(
                q(-halfLen, -halfWid), q(-halfLen, halfWid), q(halfLen, halfWid), q(halfLen, -halfWid),
                0f, 1f, 0f, 0.02f, 0.025f, 0.035f, GlFormat.FLAG_SHADOW,
            )
        }
        fun blob(x: Double, z: Double, hd: Double, halfLen: Double, halfWid: Double) {
            layer(x, z, hd, halfLen * 1.20, halfWid * 1.28)
            layer(x, z, hd, halfLen * 0.98, halfWid * 1.02)
            layer(x, z, hd, halfLen * 0.70, halfWid * 0.74)
        }
        blob(playerX, playerZ, heading, c.lengthM / 2, c.widthM / 2)
        // v0.9.0: 태양 방향으로 길게 누운 그림자(방향성 그림자 패스) — 차체 옆으로 비스듬히 뻗는다.
        fun sunShadow(x: Double, z: Double, hd: Double, halfLen: Double, halfWid: Double) {
            val rx = ViewRig.rightX(hd)
            val rz = ViewRig.rightZ(hd)
            val dx = 0.42
            val dz = 0.91
            val reach = halfLen * 1.8 + 1.2
            val w0 = halfWid
            val w1 = halfWid * 0.78
            val p0 = floatArrayOf((x - rx * w0).toFloat(), SHADOW_Y, (z - rz * w0).toFloat())
            val p1 = floatArrayOf((x + rx * w0).toFloat(), SHADOW_Y, (z + rz * w0).toFloat())
            val p2 = floatArrayOf((x + dx * reach + rx * w1).toFloat(), SHADOW_Y, (z + dz * reach + rz * w1).toFloat())
            val p3 = floatArrayOf((x + dx * reach - rx * w1).toFloat(), SHADOW_Y, (z + dz * reach - rz * w1).toFloat())
            b.quad(p0, p1, p2, p3, 0f, 1f, 0f, 0.02f, 0.025f, 0.035f, GlFormat.FLAG_SHADOW)
        }
        sunShadow(playerX, playerZ, heading, c.lengthM / 2, c.widthM / 2)
        for (v in st.traffic) {
            // 그림자는 가까운 차만(면 단위가 커 먼 그림자는 보이지 않는다)
            if (v.s < st.s - 40.0 || v.s > st.s + 220.0) continue
            val tp = t.poseAt(v.s)
            val lat = t.laneCenterAt(v.laneF, v.s)
            blob(
                ViewRig.worldX(tp, lat), ViewRig.worldZ(tp, lat), tp.heading,
                v.kind.lengthM / 2, v.kind.widthM / 2,
            )
            if (v.s < st.s + 120.0) {
                sunShadow(
                    ViewRig.worldX(tp, lat), ViewRig.worldZ(tp, lat), tp.heading,
                    v.kind.lengthM / 2, v.kind.widthM / 2,
                )
            }
        }
        shadowMesh.update(b.build())

        p.use()
        identity(model)
        GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, vp, 0)
        GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
        GLES20.glUniform1f(p.uniform("uAlpha"), SHADOW_ALPHA)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        // 16-bit 깊이 버퍼에서는 9cm 높이차가 먼 거리에서 깊이 단위보다 작아져
        // 그림자가 조각나며 깜박인다. 폴리곤 오프셋으로 항상 노면 앞에 오게 한다.
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(-1.0f, -8.0f)
        shadowMesh.draw(p)
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUniform1f(p.uniform("uAlpha"), 1f)
    }

    // ---------------------------------------------------------------- 장면 재구성
    private fun rebuildScene(t: Track) {
        sceneDirty = false // 실패해도 매 프레임 재시도하지 않는다(2D 폴백으로 넘어간다).
        val old = scene
        // 정적 장면은 build() 만으로는 GPU 버퍼가 없어 아무것도 그려지지 않는다.
        // 반드시 upload() 까지 호출해 도로·경치·정적 빛무리를 VBO 에 올린다.
        scene = SceneBuilder.build(t, t.scenery).also {
            it.upload()
            buildSignText(it.signage)
        }
        old?.release()
        playerMesh?.release()
        playerMesh = buildPlayerMesh()
        hoodMesh?.release()
        hoodMesh = buildHoodMesh()
        ghostMesh?.release()
        ghostMesh = null
        ghostCarId = null
        playerDirty = false
    }

    // ---------------------------------------------------------------- 안내판 글자

    /** 아틀라스 한 페이지의 텍스처와 그 판들의 메시. */
    private class SignBatch(val textureId: Int, val mesh: TextMesh)

    /**
     * v0.7.0: 안내판 문구를 한 장(또는 여러 장)의 아틀라스에 그리고 GPU 텍스처로 올린다.
     * 판이 없거나 그리기에 실패하면 조용히 건너뜤다(안내판 배경은 그대로 보인다).
     */
    private fun buildSignText(placements: List<SignPlacement>) {
        releaseSignText()
        if (placements.isEmpty()) return
        try {
            val pages = SignAtlasBuilder.build(placements.map { it.spec })
            val batches = ArrayList<SignBatch>(pages.size)
            for (page in pages) {
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, page.bitmap, 0)
                page.bitmap.recycle()

                val builder = TextMeshBuilder(256 * TextMeshBuilder.FLOATS)
                for (pl in placements) {
                    val cell = page.cells[pl.spec.key] ?: continue
                    val c = pl.corners
                    builder.panel(c[0], c[1], c[2], c[3], cell[0], cell[2], cell[1], cell[3])
                }
                if (builder.vertexCount > 0) {
                    val mesh = TextMesh(builder.build()).also { it.upload() }
                    batches.add(SignBatch(ids[0], mesh))
                } else {
                    GLES20.glDeleteTextures(1, ids, 0)
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
            signBatches = batches
        } catch (t: Throwable) {
            Log.e(TAG, "안내판 텍스처 생성 실패 — 판 배경만 그립니다", t)
            releaseSignText()
        }
    }

    private fun releaseSignText() {
        for (b in signBatches) {
            b.mesh.release()
            if (b.textureId != 0) GLES20.glDeleteTextures(1, intArrayOf(b.textureId), 0)
        }
        signBatches = emptyList()
    }

    /** 텍스처를 바인딩해 판 판면을 그린다(깊이 테스트는 유지, 깊이 쓰기는 꺼서 겹침 방지). */
    private fun drawSignText(st: GlFrameState) {
        if (signBatches.isEmpty()) return
        val tp = textProgram ?: return
        // v0.9.0: 상단 안내판을 바로 아래에서 지나가는 순간에는 글자판을 건너뛴다.
        //         카메라가 판 바로 밑을 지나면 텍스처가 화면 전체로 늘어나 앞을 가리기 때문이다.
        val gantries = scene?.gantryS ?: emptyList()
        if (gantries.any { abs(it - st.s) < GANTRY_TEXT_CULL_M }) return
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        // 16-bit 깊이 버퍼에서 판면과 글자가 같은 위치일 때 깜박이지 않게 오프셋을 준다.
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(-1.0f, -6.0f)
        tp.use()
        GLES20.glUniformMatrix4fv(tp.uniform("uMVP"), 1, false, vp, 0)
        GLES20.glUniform1i(tp.uniform("uTex"), 0)
        GLES20.glUniform1f(tp.uniform("uAlpha"), 1f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        for (b in signBatches) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, b.textureId)
            b.mesh.draw(tp)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun buildPlayerMesh(): GlMesh? {
        val c = car ?: return null
        return VehicleBuilder.buildPlayer(c, paint, tuning).also { it.upload() }
    }

    /** v0.9.3: 보닛 메시. 1인칭에서만 쓰지만 차를 바꿀 때 같이 만들어 둔다. */
    private fun buildHoodMesh(): GlMesh? {
        val c = car ?: return null
        return try {
            VehicleBuilder.buildHood(c, paint, tuning).also { it.upload() }
        } catch (t: Throwable) {
            Log.e(TAG, "보닛 메시 생성 실패 — 보닛 없이 주행합니다", t)
            null
        }
    }

    /** 1인칭 눈높이 — 보닛 끝 높이에 맞춰 차종마다 다르다(보닛이 화면을 너무 가리지 않게). */
    private fun cockpitEyeHeight(): Double {
        val c = car ?: return ViewRig.COCKPIT_EYE_Y
        if (c.id == eyeHeightCarId) return eyeHeightM
        val h = try {
            ViewRig.cockpitEyeHeightM(VehicleBuilder.hoodNoseTopM(c))
        } catch (t: Throwable) {
            ViewRig.COCKPIT_EYE_Y
        }
        eyeHeightCarId = c.id
        eyeHeightM = h
        return h
    }

    /**
     * v0.5.0: 고스트 차량 메시. 베스트 런의 차량 모델을 반투명 시안으로 만들어 둔다.
     * 셰이더 uAlpha 로 투명도를 주므로 별도 프로그램이 필요 없다.
     */
    private fun ghostMeshFor(carId: String): GlMesh? {
        if (ghostMesh != null && ghostCarId == carId) return ghostMesh
        ghostMesh?.release()
        ghostMesh = null
        ghostCarId = carId
        return try {
            val spec = Garage.byId(carId)
            val ghostPaint = PaintSpec(bodyIndex = GHOST_BODY_INDEX, glowIndex = 0)
            VehicleBuilder.buildPlayer(spec, ghostPaint).also { it.upload() }.also { ghostMesh = it }
        } catch (t: Throwable) {
            Log.e(TAG, "고스트 메시 생성 실패", t)
            null
        }
    }

    private fun drawGhost(p: GlProgram, t: Track, st: GlFrameState) {
        val g = st.ghost ?: return
        if (g.s < st.s - 160.0 || g.s > st.s + 900.0) return
        val mesh = ghostMeshFor(g.carId) ?: return
        val pose = t.poseAt(g.s)
        val x = ViewRig.worldX(pose, g.lateral)
        val z = ViewRig.worldZ(pose, g.lateral)
        carModel(model, x, 0.0, z, pose.heading)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(p.uniform("uMVP"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(p.uniform("uModel"), 1, false, model, 0)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        GLES20.glUniform1f(p.uniform("uAlpha"), GHOST_ALPHA)
        mesh.draw(p)
        GLES20.glUniform1f(p.uniform("uAlpha"), 1f)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    /**
     * v0.5.0: 야간 터널 구간은 하늘·조명을 더 어둡게 하고 시야를 좁힌다.
     * 헤드라이트가 꺼져 있으면 시야가 한층 더 답답해진다.
     */
    private fun environmentFor(st: GlFrameState): Environment {
        val base = Environment.of(st.weather)
        if (!st.night) return base
        val dim = if (st.headlights) 0.55f else 0.28f
        fun mul(a: FloatArray, k: Float): FloatArray = FloatArray(a.size) { a[it] * k }
        return Environment(
            skyTop = mul(base.skyTop, 0.22f),
            skyHorizon = mul(base.skyHorizon, 0.26f),
            fog = mul(base.fog, dim),
            sun = mul(base.sun, 0.04f),
            light = base.light,
            sunScreenX = base.sunScreenX,
            sunScreenY = base.sunScreenY,
            night = 1.0f,
            wet = base.wet,
            fogStart = if (st.headlights) 70f else 26f,
            fogEnd = if (st.headlights) base.fogEnd * 0.55f else base.fogEnd * 0.26f,
            precip = base.precip,
        )
    }

    // ---------------------------------------------------------------- 동적 빛

    private fun drawDynamicGlows(
        gp: GlProgram,
        t: Track,
        st: GlFrameState,
        playerX: Double,
        playerZ: Double,
        heading: Double,
        curvature: Double,
    ) {
        val b = GlowBuilder(4096)
        val c = car ?: return
        val l = c.lengthM
        val w = c.widthM
        val fx = ViewRig.forwardX(heading)
        val fz = ViewRig.forwardZ(heading)
        val rx = ViewRig.rightX(heading)
        val rz = ViewRig.rightZ(heading)
        fun wp(dx: Double, y: Float, dz: Double): FloatArray = floatArrayOf(
            (playerX + rx * dx + fx * dz).toFloat(), y, (playerZ + rz * dx + fz * dz).toFloat(),
        )

        // 헤드라이트 원뿔광(노면에 깔리는 부드러운 빛웅덩이)
        if (st.headlights) {
            for (side in intArrayOf(-1, 1)) {
            val ox = side * (w / 2 - 0.32)
            val nearL = wp(ox - 0.22, 0.10f, l / 2 + 0.1)
            val nearR = wp(ox + 0.22, 0.10f, l / 2 + 0.1)
            val farL = wp(ox - 1.75, 0.10f, l / 2 + 18.0)
            val farR = wp(ox + 1.75, 0.10f, l / 2 + 18.0)
            // uv: 가까운 쪽이 중심(포), 먼 쪽이 |uv|=1 → 거리에 따라 부드럽게 사라진다.
            b.quadUv(
                nearL, farL, farR, nearR,
                floatArrayOf(-0.30f, 0.02f), floatArrayOf(-1.0f, 1.0f),
                floatArrayOf(1.0f, 1.0f), floatArrayOf(0.30f, 0.02f),
                1f, 0.95f, 0.80f, 0.42f,
            )
            // 공기 중 빛줄기(끝으로 사라지는 원뿔)
            val a0 = wp(ox, 0.60f, l / 2 + 0.05)
            val a1 = wp(ox - 1.3, 0.10f, l / 2 + 11.0)
            val a2 = wp(ox + 1.3, 0.10f, l / 2 + 11.0)
            b.triangleUv(
                a0, a1, a2,
                floatArrayOf(0f, 0f), floatArrayOf(-1f, 1f), floatArrayOf(1f, 1f),
                1f, 0.95f, 0.82f, 0.16f,
            )
            }
        }

        // 브레이크등 광
        if (st.braking) {
            for (side in intArrayOf(-1, 1)) {
                val p = wp(side * (w / 2 - 0.32), 0.72f, -l / 2 - 0.1)
                glowBillboard(b, p[0], p[1], p[2], 0.44f, 1f, 0.10f, 0.06f, 0.60f)
            }
        }

        // 언더글로우 네온: 차체 아래 부드러운 원형/타원형 빛
        if (paint.hasGlow) {
            val gc = paint.glowColor
            val p0 = wp(-w / 2 - 0.35, 0.06f, -l / 2 - 0.45)
            val p1 = wp(w / 2 + 0.35, 0.06f, -l / 2 - 0.45)
            val p2 = wp(w / 2 + 0.45, 0.06f, l / 2 + 0.45)
            val p3 = wp(-w / 2 - 0.45, 0.06f, l / 2 + 0.45)
            b.radialQuad(p0, p1, p2, p3, gc.red, gc.green, gc.blue, 0.62f)
            val halo = wp(0.0, 0.10f, 0.0)
            glowBillboard(b, halo[0], halo[1], halo[2], 1.9f, gc.red, gc.green, gc.blue, 0.24f)
        }

        // v0.7.0: 비포장 구간 흙먼지 — 바뀌 뒤에서 올라와 퍼지는 무딘 색 입자.
        // 노면 종류에 따라 색이 다르고(모래는 밝고 자갈은 회색), 속도가 높을수록 짙다.
        val surface = t.surfaceAt(st.s)
        if (surface.unpaved && st.speedKmh > 6.0) {
            val strength = (st.speedKmh / 130.0).coerceIn(0.0, 1.0).toFloat()
            val dust = when (surface) {
                com.highwaydash.app.route.RoadSurface.SAND -> floatArrayOf(0.78f, 0.68f, 0.46f)
                com.highwaydash.app.route.RoadSurface.GRAVEL -> floatArrayOf(0.58f, 0.55f, 0.50f)
                else -> floatArrayOf(0.64f, 0.48f, 0.28f)
            }
            for (side in intArrayOf(-1, 1)) {
                for (k in 0..2) {
                    val phase = ((st.elapsed * 2.6 + k * 0.37 + if (side > 0) 0.19 else 0.0) % 1.0)
                    val back = l / 2 + 0.6 + phase * 3.4
                    val spread = 0.25 + phase * 1.5
                    val p = wp(side * (w / 2 - 0.2) + side * spread * 0.5, 0.18f + (phase * 0.9).toFloat(), -back)
                    val alpha = (0.26f * strength * (1.0 - phase * 0.7)).toFloat()
                    if (alpha > 0.01f) {
                        glowBillboard(b, p[0], p[1], p[2], 0.45f + (phase * 1.2).toFloat(), dust[0], dust[1], dust[2], alpha)
                    }
                }
            }
        }

        // 니트로 화염(끝으로 사라지는 원뿔형 불꽃)
        if (st.nitroActive) {
            val flicker = 0.75f + 0.25f * sin(st.elapsed * 42.0).toFloat()
            for (side in intArrayOf(-1, 1)) {
                val px = side * (w / 2 - 0.34)
                val base = wp(px, 0.42f, -l / 2 - 0.05)
                val t1 = wp(px * 0.7, 0.40f, -l / 2 - (1.9 * flicker).toDouble())
                val t2 = wp(px * 1.05, 0.55f, -l / 2 - (1.3 * flicker).toDouble())
                b.triangleUv(
                    base, t1, t2,
                    floatArrayOf(0f, 0f), floatArrayOf(-0.9f, 1f), floatArrayOf(0.9f, 1f),
                    0.40f, 0.72f, 1.0f, 0.85f,
                )
                val t3 = wp(px * 0.9, 0.44f, -l / 2 - (1.0 * flicker).toDouble())
                b.triangleUv(
                    base, t3, t2,
                    floatArrayOf(0f, 0f), floatArrayOf(-0.7f, 1f), floatArrayOf(0.7f, 1f),
                    1.0f, 0.68f, 0.22f, 0.75f,
                )
            }
        }

        // 교통 차량 후미등 / 전조등
        for (v in st.traffic) {
            if (v.s < st.s - 160.0 || v.s > st.s + 500.0) continue
            val tp = t.poseAt(v.s)
            val lat = t.laneCenterAt(v.laneF, v.s)
            val cx = ViewRig.worldX(tp, lat)
            val cz = ViewRig.worldZ(tp, lat)
            val ch = tp.heading
            val cfx = ViewRig.forwardX(ch)
            val cfz = ViewRig.forwardZ(ch)
            val crx = ViewRig.rightX(ch)
            val crz = ViewRig.rightZ(ch)
            val halfL = v.kind.lengthM / 2
            val halfW = v.kind.widthM / 2
            for (side in intArrayOf(-1, 1)) {
                val bx = cx + crx * side * (halfW - 0.3) - cfx * halfL
                val bz = cz + crz * side * (halfW - 0.3) - cfz * halfL
                glowBillboard(b, bx.toFloat(), 0.72f, bz.toFloat(), 0.30f, 1f, 0.13f, 0.10f, if (v.braking) 0.75f else 0.32f)
            }
        }

        // 아이템(코인·수리·터보·반자율·FSD·스노우타이어·자석)
        for (item in st.items) {
            if (abs(item.s - st.s) > 420.0) continue
            val ip = t.poseAt(item.s)
            val ix = ViewRig.worldX(ip, item.lateral)
            val iz = ViewRig.worldZ(ip, item.lateral)
            val (r, g, bl) = when (item.type) {
                ItemType.COIN -> Triple(1f, 0.78f, 0.15f)
                ItemType.REPAIR -> Triple(0.3f, 1f, 0.5f)
                ItemType.TURBO -> Triple(0.4f, 0.85f, 1f)
                ItemType.ADAS -> Triple(0.35f, 0.92f, 1f)
                ItemType.FSD -> Triple(0.62f, 0.55f, 1f)
                ItemType.SNOW_TIRE -> Triple(0.82f, 0.95f, 1f)
                ItemType.MAGNET -> Triple(1f, 0.42f, 0.55f)
            }
            glowBillboard(b, ix.toFloat(), 0.75f, iz.toFloat(), 0.62f, r, g, bl, 0.45f)
        }

        glowDynamic.update(b.build())
        gp.use()
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        GLES20.glUniformMatrix4fv(gp.uniform("uMVP"), 1, false, vp, 0)
        glowDynamic.draw(gp)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    /**
     * 카메라를 정면으로 향하는 빌보드 빛무리. UV 를 (-1,-1)~(1,1) 로 줘서
     * 프래그먼트 셰이더가 완전한 원형 빛으로 감쇠시킨다(사각형 경계 없음).
     */
    private fun glowBillboard(
        b: GlowBuilder,
        x: Float, y: Float, z: Float,
        size: Float,
        r: Float, g: Float, bl: Float,
        a: Float,
    ) {
        val rx = ViewRig.rightX(camYaw).toFloat()
        val rz = ViewRig.rightZ(camYaw).toFloat()
        fun quad(sz: Float, alpha: Float) {
            b.radialQuad(
                floatArrayOf(x - rx * sz, y - sz, z - rz * sz),
                floatArrayOf(x + rx * sz, y - sz, z + rz * sz),
                floatArrayOf(x + rx * sz, y + sz, z + rz * sz),
                floatArrayOf(x - rx * sz, y + sz, z - rz * sz),
                r, g, bl, alpha,
            )
        }
        // 심지 + 넓게 번지는 후광(bloom 느낌)
        quad(size, a)
        quad(size * 2.1f, a * 0.30f)
    }

    // ---------------------------------------------------------------- 파티클

    private fun drawParticles(gp: GlProgram, env: Environment, st: GlFrameState) {
        val speedT = (st.speedKmh / 240.0).coerceIn(0.0, 1.0)
        val b = GlowBuilder(8192)
        var any = false

        // 스피드 라인: 카메라 앞쪽에 길게 늘어선 선
        if (speedT > 0.42 || st.nitroActive) {
            val count = 46
            val strength = ((speedT - 0.42) / 0.58).coerceIn(0.0, 1.0).toFloat() +
                (if (st.nitroActive) 0.4f else 0f)
            for (i in 0 until count) {
                val seed = i * 7919
                val ang = SceneryHashUnit(seed, 3) * Math.PI * 2
                val rad = 1.2 + SceneryHashUnit(seed, 5) * 3.6
                val zOff = 6.0 + ((st.elapsed * (28.0 + speedT * 70.0) + i * 7.3) % 90.0)
                val dx = cos(ang) * rad
                val dy = sin(ang) * rad * 0.55
                val len = 5.0 + speedT * 16.0
                val x0 = camX + ViewRig.forwardX(camYaw) * zOff + ViewRig.rightX(camYaw) * dx
                val z0 = camZ + ViewRig.forwardZ(camYaw) * zOff + ViewRig.rightZ(camYaw) * dx
                val x1 = camX + ViewRig.forwardX(camYaw) * (zOff + len) + ViewRig.rightX(camYaw) * dx
                val z1 = camZ + ViewRig.forwardZ(camYaw) * (zOff + len) + ViewRig.rightZ(camYaw) * dx
                val y0 = (camY + dy).toFloat()
                b.triangle(
                    x0.toFloat(), y0, z0.toFloat(),
                    x1.toFloat(), y0, z1.toFloat(),
                    x1.toFloat(), y0 + 0.10f, z1.toFloat(),
                    0.75f, 0.90f, 1f, 0.05f * strength,
                )
                any = true
            }
        }

        // 비 / 눈
        when (env.precip) {
            1 -> {
                // v0.8.0: 빗줄기 배치는 RainField 가 만든다(카메라 기준 상자 + 빌보드).
                // 예전처럼 카메라 1m 앞의 거대한 삼각형이 화면 가장자리를 덮지 않는다.
                val rx = ViewRig.rightX(camYaw).toFloat()
                val rz = ViewRig.rightZ(camYaw).toFloat()
                for (d in RainField.drops(camX, camZ, camYaw, st.elapsed)) {
                    val hw = d.width * 0.5f
                    val ax = d.x - rx * hw
                    val az = d.z - rz * hw
                    val bx = d.x + rx * hw
                    val bz = d.z + rz * hw
                    val top = d.y
                    val bottom = d.y - d.length
                    b.quad(
                        floatArrayOf(ax, top, az), floatArrayOf(bx, top, bz),
                        floatArrayOf(bx, bottom, bz), floatArrayOf(ax, bottom, az),
                        0.60f, 0.72f, 0.92f, d.alpha,
                    )
                    any = true
                }
            }
            2 -> {
                val count = 220
                for (i in 0 until count) {
                    val seed = i * 3571
                    val ang = SceneryHashUnit(seed, 1) * Math.PI * 2
                    // v0.8.0: 1m 앞 눈송이는 화면 모서리에서 거대한 흰 얼룩이 되므로
                    // 최소 3m 밖에만 둔다(비와 같은 원인).
                    val rad = 3.0 + SceneryHashUnit(seed, 2) * 22.0
                    val fall = (st.elapsed * 5.0 + i * 1.3) % 30.0
                    val x = camX + ViewRig.rightX(camYaw) * cos(ang) * rad + ViewRig.forwardX(camYaw) * (5.0 + fall)
                    val z = camZ + ViewRig.rightZ(camYaw) * cos(ang) * rad + ViewRig.forwardZ(camYaw) * (5.0 + fall)
                    val y = (camY + 12.0 - fall * 0.55).toFloat()
                    b.radialQuad(
                        floatArrayOf(x.toFloat() - 0.15f, y - 0.15f, z.toFloat()),
                        floatArrayOf(x.toFloat() + 0.15f, y - 0.15f, z.toFloat()),
                        floatArrayOf(x.toFloat() + 0.15f, y + 0.15f, z.toFloat()),
                        floatArrayOf(x.toFloat() - 0.15f, y + 0.15f, z.toFloat()),
                        0.92f, 0.96f, 1f, 0.85f,
                    )
                    any = true
                }
            }
        }
        if (!any) return
        glowDynamic.update(b.build())
        gp.use()
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        GLES20.glUniformMatrix4fv(gp.uniform("uMVP"), 1, false, vp, 0)
        glowDynamic.draw(gp)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    // ---------------------------------------------------------------- 도우미

    private fun groundVertices(): FloatArray {
        val b = MeshBuilder(64)
        val s = 2400f
        b.quad(
            floatArrayOf(-s, 0f, -s), floatArrayOf(s, 0f, -s),
            floatArrayOf(s, 0f, s), floatArrayOf(-s, 0f, s),
            0f, 1f, 0f, 0.045f, 0.065f, 0.055f, GlFormat.FLAG_MATTE,
        )
        return b.build()
    }

    private fun carModel(
        out: FloatArray,
        x: Double,
        y: Double,
        z: Double,
        heading: Double,
        rollDeg: Float = 0f,
        pitchDeg: Float = 0f,
    ) {
        identity(out)
        Matrix.translateM(out, 0, x.toFloat(), y.toFloat(), z.toFloat())
        Matrix.rotateM(out, 0, (heading * 180.0 / Math.PI).toFloat(), 0f, 1f, 0f)
        if (rollDeg != 0f) Matrix.rotateM(out, 0, rollDeg, 0f, 0f, 1f)
        if (pitchDeg != 0f) Matrix.rotateM(out, 0, pitchDeg, 1f, 0f, 0f)
    }

    private fun identity(m: FloatArray) {
        Matrix.setIdentityM(m, 0)
    }

    private fun SceneryHashUnit(a: Int, b: Int): Double {
        var h = a * 374761393 + b * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        val v = (h xor (h ushr 16)) and 0x7fffffff
        return v / 2147483647.0
    }

    /** 날씨별 하늘·안개·조명. */
    class Environment(
        val skyTop: FloatArray,
        val skyHorizon: FloatArray,
        val fog: FloatArray,
        val sun: FloatArray,
        val light: FloatArray,
        val sunScreenX: Float,
        val sunScreenY: Float,
        val night: Float,
        val wet: Float,
        val fogStart: Float,
        val fogEnd: Float,
        val precip: Int,
    ) {
        companion object {
            fun of(w: WeatherType): Environment = when (w) {
                WeatherType.CLEAR -> Environment(
                    skyTop = floatArrayOf(0.015f, 0.03f, 0.085f),
                    skyHorizon = floatArrayOf(0.22f, 0.18f, 0.24f),
                    fog = floatArrayOf(0.10f, 0.12f, 0.18f),
                    sun = floatArrayOf(1.0f, 0.72f, 0.42f),
                    light = floatArrayOf(-0.35f, 0.55f, -0.75f),
                    sunScreenX = 0.55f, sunScreenY = 0.06f,
                    night = 0.75f, wet = 0.18f, fogStart = 220f, fogEnd = 1900f, precip = 0,
                )
                WeatherType.RAIN -> Environment(
                    skyTop = floatArrayOf(0.03f, 0.045f, 0.08f),
                    skyHorizon = floatArrayOf(0.16f, 0.19f, 0.25f),
                    fog = floatArrayOf(0.11f, 0.13f, 0.17f),
                    sun = floatArrayOf(0.55f, 0.62f, 0.75f),
                    light = floatArrayOf(-0.2f, 0.65f, -0.7f),
                    sunScreenX = 0.35f, sunScreenY = 0.18f,
                    night = 0.85f, wet = 1.0f, fogStart = 80f, fogEnd = 950f, precip = 1,
                )
                WeatherType.SNOW -> Environment(
                    skyTop = floatArrayOf(0.09f, 0.12f, 0.18f),
                    skyHorizon = floatArrayOf(0.42f, 0.46f, 0.55f),
                    fog = floatArrayOf(0.40f, 0.44f, 0.52f),
                    sun = floatArrayOf(0.85f, 0.90f, 1.0f),
                    light = floatArrayOf(-0.1f, 0.8f, -0.6f),
                    sunScreenX = 0.3f, sunScreenY = 0.25f,
                    night = 0.35f, wet = 0.55f, fogStart = 45f, fogEnd = 620f, precip = 2,
                )
                WeatherType.WIND -> Environment(
                    skyTop = floatArrayOf(0.02f, 0.035f, 0.075f),
                    skyHorizon = floatArrayOf(0.20f, 0.19f, 0.22f),
                    fog = floatArrayOf(0.12f, 0.13f, 0.17f),
                    sun = floatArrayOf(1.0f, 0.80f, 0.55f),
                    light = floatArrayOf(-0.6f, 0.45f, -0.65f),
                    sunScreenX = 0.7f, sunScreenY = 0.08f,
                    night = 0.7f, wet = 0.25f, fogStart = 180f, fogEnd = 1500f, precip = 0,
                )
            }
        }
    }
}
