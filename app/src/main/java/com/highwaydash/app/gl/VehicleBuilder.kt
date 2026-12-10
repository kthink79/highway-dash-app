package com.highwaydash.app.gl

import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TunePart
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.WheelStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 차량 3D 메시 (v0.3.2 — 곡면 차체).
 *
 * 로컬 좌표는 +Z가 앞, +X가 오른쪽, +Y가 위이고 바닥이 y=0이다.
 *
 * 상자 몇 개로 조합하던 v0.3.1 과 달리, 차체는 **단면 프로파일을 이어 붙인 로프트(loft)**로
 * 만든다. 각 단면은 둥근 사각형(초타원)이고, 이웃 단면을 이어 만든 곡면에 매끈한 보간
 * 법선(smooth normal)을 계산해 넣으므로 경사진 후드·부드러운 A/C 필러·둥근 휀더가
 * 각진 면 분할 없이 이어진다. 바퀴는 12각 원통, 가로등 암·머플러는 튜브로 만든다.
 */
object VehicleBuilder {

    private val RUBBER = floatArrayOf(0.055f, 0.055f, 0.062f)
    private val DARK = floatArrayOf(0.085f, 0.092f, 0.105f)
    private val CHROME = floatArrayOf(0.52f, 0.55f, 0.60f)
    private val HEADLIGHT = floatArrayOf(1.0f, 0.96f, 0.82f)
    private val TAILLIGHT = floatArrayOf(1.0f, 0.14f, 0.10f)
    private val GLASS = floatArrayOf(0.10f, 0.14f, 0.19f)
    private val TRIM = floatArrayOf(0.16f, 0.17f, 0.19f)

    /** 교통 차량 색상 팔레트. colorSeed % size 로 고른다. */
    val trafficColors: List<FloatArray> = listOf(
        floatArrayOf(0.62f, 0.64f, 0.68f),
        floatArrayOf(0.18f, 0.20f, 0.24f),
        floatArrayOf(0.55f, 0.12f, 0.14f),
        floatArrayOf(0.16f, 0.26f, 0.42f),
        floatArrayOf(0.72f, 0.70f, 0.62f),
        floatArrayOf(0.14f, 0.30f, 0.24f),
        floatArrayOf(0.45f, 0.36f, 0.20f),
        floatArrayOf(0.80f, 0.80f, 0.82f),
    )

    fun trafficHeight(kind: TrafficKind): Double = when (kind) {
        TrafficKind.SEDAN -> 1.42
        TrafficKind.COMPACT -> 1.52
        TrafficKind.POLICE_CAR -> 1.48
        TrafficKind.SUV -> 1.72
        TrafficKind.VAN -> 2.05
        TrafficKind.AMBULANCE -> 2.42
        TrafficKind.TRUCK -> 2.75
        TrafficKind.DUMP_TRUCK -> 2.95
        TrafficKind.MIXER -> 3.05
        TrafficKind.BUS -> 3.15
        TrafficKind.FIRE_TRUCK -> 3.30
    }

    // ---- v0.8.0 긴급차·중장비 고유 도색(색 시드와 무관하게 같은 차종은 같은 색 계열)
    private val FIRE_RED = floatArrayOf(0.70f, 0.09f, 0.10f)
    private val FIRE_WHITE = floatArrayOf(0.92f, 0.93f, 0.95f)
    private val POLICE_WHITE = floatArrayOf(0.87f, 0.89f, 0.92f)
    private val POLICE_NAVY = floatArrayOf(0.10f, 0.14f, 0.26f)
    private val AMBULANCE_WHITE = floatArrayOf(0.91f, 0.92f, 0.94f)
    private val AMBULANCE_RED = floatArrayOf(0.80f, 0.12f, 0.14f)
    private val MIXER_ORANGE = floatArrayOf(0.76f, 0.38f, 0.11f)
    private val DUMP_YELLOW = floatArrayOf(0.78f, 0.60f, 0.12f)
    private val STEEL = floatArrayOf(0.55f, 0.57f, 0.60f)
    private val STEEL_DARK = floatArrayOf(0.34f, 0.36f, 0.39f)

    /** 차종별 차체 색. 특수 차량은 고유 도색을 쓰고 일반 차는 팔레트에서 고른다. */
    fun trafficColor(kind: TrafficKind, colorSeed: Int): FloatArray = when (kind) {
        TrafficKind.FIRE_TRUCK -> FIRE_RED
        TrafficKind.POLICE_CAR -> if (colorSeed % 2 == 0) POLICE_WHITE else POLICE_NAVY
        TrafficKind.AMBULANCE -> AMBULANCE_WHITE
        TrafficKind.MIXER -> MIXER_ORANGE
        TrafficKind.DUMP_TRUCK -> DUMP_YELLOW
        else -> trafficColors[((colorSeed % trafficColors.size) + trafficColors.size) % trafficColors.size]
    }

    // ================================================================ 교통 차량

    /** 교통 차량 메시 하나. */
    fun buildTraffic(kind: TrafficKind, colorSeed: Int): GlMesh {
        val b = MeshBuilder(12_000)
        val color = trafficColor(kind, colorSeed)
        val l = kind.lengthM.toFloat()
        val w = kind.widthM.toFloat()
        val h = trafficHeight(kind).toFloat()

        when (kind) {
            TrafficKind.SEDAN -> buildCar(b, l, w, h, color, wheelR = 0.32f, beltRatio = 0.60f,
                cabinFront = 0.30f, cabinRear = 0.70f, cabinNarrow = 0.83f)
            TrafficKind.COMPACT -> buildCar(b, l, w, h, color, wheelR = 0.28f, beltRatio = 0.56f,
                cabinFront = 0.24f, cabinRear = 0.78f, cabinNarrow = 0.87f)
            TrafficKind.SUV -> buildCar(b, l, w, h, color, wheelR = 0.38f, beltRatio = 0.56f,
                cabinFront = 0.32f, cabinRear = 0.80f, cabinNarrow = 0.88f)
            TrafficKind.POLICE_CAR -> buildPoliceCar(b, l, w, h, color)
            TrafficKind.VAN -> buildVan(b, l, w, h, color)
            TrafficKind.AMBULANCE -> buildAmbulance(b, l, w, h, color)
            TrafficKind.TRUCK -> buildTruck(b, l, w, h, color)
            TrafficKind.FIRE_TRUCK -> buildFireTruck(b, l, w, h, color)
            TrafficKind.DUMP_TRUCK -> buildDumpTruck(b, l, w, h, color)
            TrafficKind.MIXER -> buildMixer(b, l, w, h, color)
            TrafficKind.BUS -> buildBus(b, l, w, h, color)
        }
        return GlMesh(b.build())
    }

    /** 지붕 경광등(파랑+빨강 두 칸). 긴급차 공통. */
    private fun lightBar(b: MeshBuilder, w: Float, h: Float, z: Float, barW: Float = 0.55f) {
        val bw = w * barW
        b.box(0f, h + 0.09f, z, bw * 0.48f, 0.15f, 0.26f, 0.95f, 0.16f, 0.12f, GlFormat.FLAG_EMISSIVE)
        b.box(bw * 0.26f, h + 0.09f, z, bw * 0.48f, 0.15f, 0.26f, 0.16f, 0.30f, 0.95f, GlFormat.FLAG_EMISSIVE)
        b.box(0f, h + 0.02f, z, bw * 1.05f, 0.07f, 0.34f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
    }

    /** 경찰차: 승용차 차체 + 지붕 경광등 + 도어 띠. */
    private fun buildPoliceCar(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        buildCar(b, l, w, h, color, wheelR = 0.33f, beltRatio = 0.60f,
            cabinFront = 0.30f, cabinRear = 0.72f, cabinNarrow = 0.83f)
        val l2 = l * 0.5f
        val hw = w * 0.5f
        lightBar(b, w, h, -l2 * 0.06f)
        // 도어의 검은 띠(경찰차 특유의 투톤)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 1.004f, h * 0.50f, -l2 * 0.02f, 0.02f, h * 0.15f, l * 0.40f, 0.10f, 0.11f, 0.13f, GlFormat.FLAG_MATTE)
        }
        // 후드 중앙 표시등
        b.box(0f, h * 0.62f, l2 * 0.62f, w * 0.30f, 0.03f, l * 0.20f, 0.95f, 0.95f, 0.98f, GlFormat.FLAG_MATTE)
    }

    /** 구급차: 흰 사각 차체 + 붉은 띠 + 경광등. */
    private fun buildAmbulance(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val body = listOf(
            Sec(-l2, w * 0.47f, h * 0.12f, h * 0.92f, 4.6f),
            Sec(-l2 * 0.95f, hw * 0.99f, h * 0.10f, h * 0.99f, 5.2f),
            Sec(-l2 * 0.60f, hw, h * 0.09f, h, 5.6f),
            Sec(l2 * 0.20f, hw, h * 0.09f, h, 5.6f),
            Sec(l2 * 0.62f, hw, h * 0.10f, h * 0.99f, 5.2f),
            Sec(l2 * 0.88f, hw * 0.98f, h * 0.12f, h * 0.86f, 4.4f),
            Sec(l2, hw * 0.86f, h * 0.20f, h * 0.52f, 3.4f),
        )
        loft(b, body, RING, color, GlFormat.FLAG_CAR_PAINT)
        // 붉은 띠(허리)
        b.box(0f, h * 0.52f, 0f, w * 1.004f, h * 0.09f, l * 0.92f, AMBULANCE_RED[0], AMBULANCE_RED[1], AMBULANCE_RED[2], GlFormat.FLAG_CAR_PAINT)
        // 창밴드 + 앞유리
        b.box(0f, h * 0.76f, -l2 * 0.10f, w * 1.002f, h * 0.18f, l * 0.56f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        windshield(b, l2 * 0.99f, h * 0.42f, l2 * 0.82f, h * 0.90f, hw * 0.82f)
        // 측면 적십자
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 1.006f, h * 0.66f, -l2 * 0.30f, 0.02f, 0.26f, 0.12f, AMBULANCE_RED[0], AMBULANCE_RED[1], AMBULANCE_RED[2], GlFormat.FLAG_CAR_PAINT)
            b.box(sx * hw * 1.006f, h * 0.66f, -l2 * 0.30f, 0.02f, 0.10f, 0.34f, AMBULANCE_RED[0], AMBULANCE_RED[1], AMBULANCE_RED[2], GlFormat.FLAG_CAR_PAINT)
        }
        lightBar(b, w, h, l2 * 0.30f, barW = 0.7f)
        val axle = l2 * 0.62f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, 0.38f, sx)
                wheel(b, sx * (hw - 0.06f), cz, 0.38f, 0.13f, CHROME)
            }
        }
        bumper(b, l, w, h, front = true)
        bumper(b, l, w, h, front = false)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.62f, h * 0.30f, l2 * 0.995f, 0.34f, 0.16f, 0.06f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
            b.box(sx * hw * 0.62f, h * 0.30f, -l2 * 0.999f, 0.30f, 0.22f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
    }

    /** 소방차: 긴 사각 차체 + 지붕 사다리 + 경광등. */
    private fun buildFireTruck(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val body = listOf(
            Sec(-l2, hw * 0.97f, h * 0.11f, h * 0.93f, 6.0f),
            Sec(-l2 * 0.96f, hw, h * 0.09f, h * 0.99f, 6.8f),
            Sec(-l2 * 0.55f, hw, h * 0.08f, h, 7.0f),
            Sec(l2 * 0.10f, hw, h * 0.08f, h, 7.0f),
            Sec(l2 * 0.66f, hw, h * 0.09f, h * 0.99f, 6.6f),
            Sec(l2 * 0.90f, hw * 0.99f, h * 0.11f, h * 0.92f, 5.8f),
            Sec(l2, hw * 0.94f, h * 0.16f, h * 0.72f, 4.6f),
        )
        loft(b, body, RING, color, GlFormat.FLAG_CAR_PAINT)
        // 흰 띠
        b.box(0f, h * 0.44f, 0f, w * 1.004f, h * 0.12f, l * 0.94f, FIRE_WHITE[0], FIRE_WHITE[1], FIRE_WHITE[2], GlFormat.FLAG_CAR_PAINT)
        // 운전석 창 + 사다리칸(뒤쪽 장비함) 창
        b.box(0f, h * 0.74f, l2 * 0.62f, w * 1.002f, h * 0.20f, l * 0.28f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 1.002f, h * 0.72f, -l2 * 0.28f, 0.02f, h * 0.22f, l * 0.30f, STEEL_DARK[0], STEEL_DARK[1], STEEL_DARK[2], GlFormat.FLAG_MATTE)
            for (k in -1..1) {
                b.box(sx * hw * 1.006f, h * 0.40f, -l2 * 0.62f + k * 0.55f, 0.02f, h * 0.30f, 0.06f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
        }
        // 지붕 사다리(두 개의 긴 레일 + 가로 발판)
        for (sx in intArrayOf(-1, 1)) {
            tube(
                b,
                floatArrayOf(sx * hw * 0.52f, h * 1.02f, -l2 * 0.80f),
                floatArrayOf(sx * hw * 0.52f, h * 1.02f, l2 * 0.55f),
                0.055f, 0.055f, 6, STEEL, GlFormat.FLAG_MATTE,
            )
        }
        var rz = -l2 * 0.74f
        while (rz < l2 * 0.52f) {
            b.box(0f, h * 1.02f, rz, w * 0.56f, 0.05f, 0.06f, STEEL[0], STEEL[1], STEEL[2], GlFormat.FLAG_MATTE)
            rz += 0.46f
        }
        lightBar(b, w, h, l2 * 0.55f, barW = 0.72f)
        val axle = l2 * 0.64f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, 0.52f, sx)
                wheel(b, sx * (hw - 0.08f), cz, 0.52f, 0.16f, CHROME)
            }
            b.box(sx * hw * 0.60f, h * 0.28f, l2 * 0.998f, 0.40f, 0.18f, 0.06f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
        bumper(b, l, w, h, front = true)
        bumper(b, l, w, h, front = false)
    }

    /** 덤프트럭: 낮은 운전실 + 경사진 통짜 짐칸(측면이 높다). */
    private fun buildDumpTruck(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val cabFront = l2 * 0.985f
        val cabRear = l2 * 0.42f
        val cab = listOf(
            Sec(cabRear, hw * 0.98f, h * 0.12f, h * 0.80f, 5.6f),
            Sec(cabRear + 0.26f, hw, h * 0.10f, h * 0.86f, 6.2f),
            Sec(cabFront - 0.50f, hw, h * 0.10f, h * 0.88f, 6.4f),
            Sec(cabFront - 0.08f, hw * 0.995f, h * 0.11f, h * 0.84f, 5.6f),
            Sec(cabFront, hw * 0.96f, h * 0.14f, h * 0.80f, 5.0f),
        )
        loft(b, cab, RING, color, GlFormat.FLAG_CAR_PAINT)
        b.box(0f, h * 0.66f, cabFront + 0.012f, w * 0.80f, h * 0.24f, 0.03f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.999f, h * 0.66f, (cabRear + cabFront) * 0.5f + 0.25f, 0.02f, h * 0.18f, (cabFront - cabRear) * 0.42f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        }
        // ---- 짐칸: 바닥 + 좌우 높은 벽 + 앞판(살짝 기운 통짜 덤프 베드)
        val boxBack = -l2 * 0.98f
        val boxFront = cabRear - 0.10f
        val floorY = h * 0.30f
        val wallTop = h * 0.96f
        val len = boxFront - boxBack
        b.box(0f, floorY, (boxBack + boxFront) * 0.5f, w * 0.96f, h * 0.07f, len, STEEL_DARK[0], STEEL_DARK[1], STEEL_DARK[2], GlFormat.FLAG_MATTE)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.90f, (floorY + wallTop) * 0.5f, (boxBack + boxFront) * 0.5f, w * 0.07f, wallTop - floorY, len, color[0], color[1], color[2], GlFormat.FLAG_CAR_PAINT)
            // 벽의 보강 리브
            for (k in 0..3) {
                val rz = boxBack + len * (0.12f + 0.24f * k)
                b.box(sx * hw * 0.935f, (floorY + wallTop) * 0.5f, rz, 0.03f, (wallTop - floorY) * 0.86f, 0.10f, STEEL_DARK[0], STEEL_DARK[1], STEEL_DARK[2], GlFormat.FLAG_MATTE)
            }
        }
        // 앞판은 캡 뒤로 살짝 기울여 덤프 베드 느낌을 낸다.
        b.box(0f, (floorY + wallTop) * 0.5f + 0.06f, boxFront - 0.03f, w * 0.96f, (wallTop - floorY) * 1.02f, 0.08f, color[0] * 0.9f, color[1] * 0.9f, color[2] * 0.9f, GlFormat.FLAG_CAR_PAINT)
        // 뒤 게이트
        b.box(0f, (floorY + wallTop) * 0.5f, boxBack + 0.04f, w * 0.94f, (wallTop - floorY) * 0.94f, 0.07f, color[0] * 0.85f, color[1] * 0.85f, color[2] * 0.85f, GlFormat.FLAG_CAR_PAINT)
        // 섀시 + 바퀴(앞 1축 + 뒤 2축)
        b.box(0f, h * 0.18f, 0f, w * 0.76f, h * 0.10f, l * 0.94f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
        for (sx in intArrayOf(-1, 1)) {
            val frontZ = cabFront - 0.80f
            wheelArch(b, sx * (hw + 0.004f), frontZ, 0.50f, sx)
            wheel(b, sx * (hw - 0.07f), frontZ, 0.50f, 0.15f, CHROME)
            for (rearZ in floatArrayOf(-l2 * 0.34f, -l2 * 0.66f)) {
                wheel(b, sx * (hw - 0.07f), rearZ, 0.50f, 0.15f, CHROME)
            }
            b.box(sx * hw * 0.60f, h * 0.44f, cabFront - 0.10f, hw * 0.52f, 0.16f, 0.06f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
            b.box(sx * hw * 0.60f, h * 0.52f, boxBack + 0.05f, 0.26f, 0.38f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
        bumper(b, l, w, h, front = true)
        exhaust(b, hw, l2, h)
    }

    /** 레미콘: 운전실 + 기울어진 회전 드럼 + 뒤 슈트. */
    private fun buildMixer(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val cabFront = l2 * 0.985f
        val cabRear = l2 * 0.50f
        val cab = listOf(
            Sec(cabRear, hw * 0.98f, h * 0.12f, h * 0.86f, 5.6f),
            Sec(cabRear + 0.26f, hw, h * 0.10f, h * 0.92f, 6.2f),
            Sec(cabFront - 0.50f, hw, h * 0.10f, h * 0.95f, 6.4f),
            Sec(cabFront - 0.08f, hw * 0.995f, h * 0.11f, h * 0.90f, 5.6f),
            Sec(cabFront, hw * 0.96f, h * 0.14f, h * 0.86f, 5.0f),
        )
        loft(b, cab, RING, color, GlFormat.FLAG_CAR_PAINT)
        b.box(0f, h * 0.70f, cabFront + 0.012f, w * 0.80f, h * 0.24f, 0.03f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.999f, h * 0.70f, (cabRear + cabFront) * 0.5f + 0.22f, 0.02f, h * 0.18f, (cabFront - cabRear) * 0.40f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        }
        // ---- 드럼: 뒤로 갈수록 가늘어지며 위로 솟는 원뿔 통(3단 튜브)
        val drumFront = cabRear - 0.20f
        val drumBack = -l2 * 0.92f
        val drumY = h * 0.72f
        tube(b, floatArrayOf(0f, drumY * 0.86f, drumFront), floatArrayOf(0f, drumY * 1.10f, drumFront - (drumFront - drumBack) * 0.45f), 0.78f, 1.02f, 12, STEEL, GlFormat.FLAG_MATTE)
        tube(b, floatArrayOf(0f, drumY * 1.10f, drumFront - (drumFront - drumBack) * 0.45f), floatArrayOf(0f, drumY * 1.22f, drumBack), 1.02f, 0.62f, 12, STEEL, GlFormat.FLAG_MATTE)
        // 드럼 띠(회전 무늬)
        for (k in 0..2) {
            val f = 0.22f + 0.26f * k
            val z = drumFront + (drumBack - drumFront) * f
            val y = drumY * (0.86f + 0.34f * f)
            val r = 0.80f + 0.24f * f
            tube(b, floatArrayOf(0f, y, z), floatArrayOf(0f, y, z - 0.10f), r * 1.02f, r * 1.02f, 12, STEEL_DARK, GlFormat.FLAG_MATTE)
        }
        // 뒤 슈트(원료 배출)
        tube(b, floatArrayOf(0f, drumY * 0.72f, drumBack), floatArrayOf(0f, drumY * 0.42f, drumBack - 0.95f), 0.26f, 0.18f, 8, STEEL_DARK, GlFormat.FLAG_MATTE)
        // 섀시 + 바퀴
        b.box(0f, h * 0.20f, 0f, w * 0.76f, h * 0.10f, l * 0.94f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
        for (sx in intArrayOf(-1, 1)) {
            val frontZ = cabFront - 0.85f
            wheelArch(b, sx * (hw + 0.004f), frontZ, 0.50f, sx)
            wheel(b, sx * (hw - 0.07f), frontZ, 0.50f, 0.15f, CHROME)
            for (rearZ in floatArrayOf(-l2 * 0.30f, -l2 * 0.58f, -l2 * 0.82f)) {
                wheel(b, sx * (hw - 0.07f), rearZ, 0.50f, 0.15f, CHROME)
            }
            b.box(sx * hw * 0.60f, h * 0.44f, cabFront - 0.10f, hw * 0.52f, 0.16f, 0.06f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
            b.box(sx * hw * 0.60f, h * 0.46f, drumBack + 0.02f, 0.24f, 0.36f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
        bumper(b, l, w, h, front = true)
        exhaust(b, hw, l2, h)
    }

    /** 승용차·SUV: 곡면 차체 + 유리 캐빈 + 휀더 아치 + 바퀴. */
    private fun buildCar(
        b: MeshBuilder,
        l: Float,
        w: Float,
        h: Float,
        color: FloatArray,
        wheelR: Float,
        beltRatio: Float,
        cabinFront: Float,
        cabinRear: Float,
        cabinNarrow: Float,
    ) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val belt = h * beltRatio
        val roof = h

        // ---- 하부 차체: 뒤 범퍼 끝 -> 앞 범퍼 끝.
        val body = listOf(
            Sec(-l2, hw * 0.62f, h * 0.30f, belt * 0.72f, 2.2f),
            Sec(-l2 * 0.93f, hw * 0.90f, h * 0.15f, belt * 0.92f, 2.9f),
            Sec(-l2 * 0.80f, hw * 0.98f, h * 0.11f, belt, 3.2f),
            Sec(-l2 * 0.45f, hw, h * 0.10f, belt * 1.02f, 3.4f),
            Sec(0f, hw, h * 0.10f, belt, 3.4f),
            Sec(l2 * 0.45f, hw, h * 0.10f, belt * 0.97f, 3.4f),
            Sec(l2 * 0.80f, hw * 0.98f, h * 0.11f, belt * 0.90f, 3.0f),
            Sec(l2 * 0.93f, hw * 0.90f, h * 0.15f, belt * 0.80f, 2.6f),
            Sec(l2, hw * 0.62f, h * 0.26f, belt * 0.64f, 2.2f),
        )
        loft(b, body, RING, color, GlFormat.FLAG_CAR_PAINT)

        // ---- 캐빈(유리): 뒷유리 밑 -> 루프 -> 앞유리 밑으로 흐르는 곡면.
        val cf = l2 * cabinFront
        val cr = -l2 * cabinRear
        val span = cf - cr
        val cabin = listOf(
            Sec(cr, hw * 0.56f, belt * 0.93f, belt * 1.03f, 2.4f),
            Sec(cr + span * 0.08f, hw * 0.78f, belt * 0.95f, belt * 1.18f, 2.8f),
            Sec(cr + span * 0.24f, hw * cabinNarrow, belt * 0.96f, roof * 0.955f, 3.0f),
            Sec(cr + span * 0.50f, hw * cabinNarrow, belt * 0.96f, roof * 0.985f, 3.2f),
            Sec(cr + span * 0.74f, hw * (cabinNarrow - 0.05f), belt * 0.96f, roof * 0.945f, 3.0f),
            Sec(cr + span * 0.90f, hw * 0.72f, belt * 0.95f, belt * 1.14f, 2.6f),
            Sec(cf, hw * 0.58f, belt * 0.93f, belt * 1.01f, 2.4f),
        )
        greenhouse(b, cabin, RING, color, 2..3)
        pillars(b, cabin, color, span, RING)

        // ---- 휀더 아치(휠 하우스 그림자) + 바퀴
        val axle = l2 * 0.62f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, wheelR, sx)
                wheel(b, sx * (hw - 0.055f), cz, wheelR, 0.115f, CHROME)
            }
            // 실 하단 몰딩
            b.box(sx * (hw - 0.01f), h * 0.13f, 0f, 0.05f, h * 0.07f, l * 0.52f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
        }

        // ---- 범퍼·디퓨저·머플러
        bumper(b, l, w, h, front = true)
        bumper(b, l, w, h, front = false)
        exhaust(b, hw, l2, h)

        // ---- v0.9.0 교통 차량도 도어 컷라인·그릴·램프 하우징을 넣어 사각형 덩어리로 보이지 않게 한다.
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * widthAt(body, l2 * 0.16f), belt * 0.52f, l2 * 0.16f, 0.02f, belt * 0.56f, 0.028f, 0.03f, 0.033f, 0.04f, GlFormat.FLAG_MATTE)
            b.box(sx * widthAt(body, -l2 * 0.18f), belt * 0.52f, -l2 * 0.18f, 0.02f, belt * 0.52f, 0.028f, 0.03f, 0.033f, 0.04f, GlFormat.FLAG_MATTE)
        }
        b.box(0f, belt * 0.54f, l2 * 0.985f, w * 0.42f, belt * 0.18f, 0.04f, 0.03f, 0.033f, 0.04f, GlFormat.FLAG_RUBBER)
        b.box(0f, belt * 0.56f, l2 * 0.995f, w * 0.38f, 0.02f, 0.02f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_CAR_PAINT)
        for (sx in intArrayOf(-1, 1)) {
            headlamp(b, sx, hw, l2, body)
            taillamp(b, sx, hw, l2, body)
            mirror(b, sx, hw, l2, belt, color)
        }
        // 후면 풀폭 라이트 바
        b.box(0f, belt * 0.82f, -l2 * 0.925f, w * 0.50f, 0.035f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
    }

    /** 밴: 높은 지붕의 곡면 원박스 + 앞유리/창밴드. */
    private fun buildVan(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val belt = h * 0.42f
        val body = listOf(
            Sec(-l2, hw * 0.94f, h * 0.13f, h * 0.88f, 4.4f),
            Sec(-l2 * 0.96f, hw * 0.99f, h * 0.10f, h * 0.97f, 5.0f),
            Sec(-l2 * 0.82f, hw, h * 0.09f, h * 0.99f, 5.4f),
            Sec(0f, hw, h * 0.09f, h, 5.6f),
            Sec(l2 * 0.55f, hw, h * 0.09f, h * 0.985f, 5.4f),
            Sec(l2 * 0.86f, hw, h * 0.10f, h * 0.90f, 4.6f),
            Sec(l2 * 0.96f, hw * 0.97f, h * 0.12f, h * 0.70f, 3.6f),
            Sec(l2, hw * 0.88f, h * 0.20f, h * 0.44f, 3.0f),
        )
        loft(b, body, RING, color, GlFormat.FLAG_CAR_PAINT)

        // 창 밴드: 차체 안쪽에 넣은 유리 상자가 곡면 밖으로 살짝 드러나는 방식.
        b.box(0f, h * 0.66f, -l2 * 0.10f, w * 1.004f, h * 0.26f, l * 0.72f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        // 앞유리(비스듬한 판)
        windshield(b, l2 * 0.99f, h * 0.44f, l2 * 0.82f, h * 0.90f, hw * 0.84f)

        val axle = l2 * 0.62f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, 0.37f, sx)
                wheel(b, sx * (hw - 0.06f), cz, 0.37f, 0.13f, CHROME)
            }
        }
        bumper(b, l, w, h, front = true)
        bumper(b, l, w, h, front = false)
        for (sx in intArrayOf(-1, 1)) {
            headlamp(b, sx, hw, l2, body)
            taillamp(b, sx, hw, l2, body)
            mirror(b, sx, hw, l2, belt, color)
        }
        b.box(0f, belt, -l2 * 0.94f, w * 0.6f, 0.03f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
    }

    /** 화물차: 캡(운전석) + 둥근 모서리 적재함 + 6바퀴. */
    private fun buildTruck(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val cabFront = l2 * 0.985f
        val cabRear = l2 * 0.34f
        // ---- 운전실(캡): 뒤가 반듯하고 앞으로 갈수록 둥글게 떨어지는 곡면
        val cab = listOf(
            Sec(cabRear, hw * 0.98f, h * 0.13f, h * 0.95f, 5.6f),
            Sec(cabRear + 0.28f, hw, h * 0.10f, h * 0.995f, 6.2f),
            Sec(cabFront - 0.55f, hw, h * 0.10f, h, 6.4f),
            Sec(cabFront - 0.10f, hw * 0.995f, h * 0.11f, h * 0.985f, 5.8f),
            Sec(cabFront, hw * 0.965f, h * 0.14f, h * 0.95f, 5.0f),
        )
        loft(b, cab, RING, color, GlFormat.FLAG_CAR_PAINT)
        // 앞면의 큰 앞유리와 그릴(수직 판)
        val faceZ = cabFront + 0.012f
        b.box(0f, h * 0.745f, faceZ, w * 0.80f, h * 0.30f, 0.03f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        b.box(0f, h * 0.50f, faceZ, w * 0.72f, h * 0.14f, 0.03f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
        // 운전석 옆창
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.999f, h * 0.75f, (cabRear + cabFront) * 0.5f + 0.30f, 0.02f, h * 0.22f, (cabFront - cabRear) * 0.46f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        }
        // 그릴
        b.box(0f, h * 0.40f, cabFront - 0.03f, w * 0.62f, h * 0.14f, 0.06f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)

        // ---- 적재함: 둥근 모서리의 긴 상자
        val boxBack = -l2 * 0.97f
        val boxFront = cabRear - 0.08f
        val cargo = listOf(
            Sec(boxBack, hw * 0.97f, h * 0.24f, h * 0.985f, 6.5f),
            Sec(boxBack + 0.14f, hw * 0.995f, h * 0.23f, h, 7.5f),
            Sec(boxFront - 0.14f, hw * 0.995f, h * 0.23f, h, 7.5f),
            Sec(boxFront, hw * 0.97f, h * 0.24f, h * 0.985f, 6.5f),
        )
        loft(b, cargo, RING, floatArrayOf(0.66f, 0.68f, 0.71f), GlFormat.FLAG_MATTE)
        // 적재함 하부 프레임
        b.box(0f, h * 0.21f, (boxBack + boxFront) * 0.5f, w * 0.94f, h * 0.09f, boxFront - boxBack, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
        // 섀시
        b.box(0f, h * 0.14f, 0f, w * 0.78f, h * 0.10f, l * 0.94f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)

        // ---- 바퀴: 앞 1축 + 뒤 복륜 2축
        for (sx in intArrayOf(-1, 1)) {
            val frontZ = cabFront - 0.85f
            wheelArch(b, sx * (hw + 0.004f), frontZ, 0.50f, sx)
            wheel(b, sx * (hw - 0.07f), frontZ, 0.50f, 0.15f, CHROME)
            for (rearZ in floatArrayOf(-l2 * 0.42f, -l2 * 0.70f)) {
                wheel(b, sx * (hw - 0.07f), rearZ, 0.50f, 0.15f, CHROME)
            }
        }
        bumper(b, l, w, h, front = true)
        exhaust(b, hw, l2, h)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.60f, h * 0.42f, cabFront - 0.10f, hw * 0.52f, 0.16f, 0.06f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
            b.box(sx * hw * 0.60f, h * 0.55f, boxBack + 0.05f, 0.26f, 0.40f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
    }

    /** 버스: 긴 곡면 차체 + 창밴드 + 앞유리. */
    private fun buildBus(b: MeshBuilder, l: Float, w: Float, h: Float, color: FloatArray) {
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val body = listOf(
            Sec(-l2, hw * 0.965f, h * 0.12f, h * 0.94f, 6.0f),
            Sec(-l2 * 0.97f, hw * 0.995f, h * 0.10f, h * 0.99f, 6.8f),
            Sec(-l2 * 0.82f, hw, h * 0.09f, h, 7.0f),
            Sec(0f, hw, h * 0.09f, h, 7.0f),
            Sec(l2 * 0.82f, hw, h * 0.09f, h, 7.0f),
            Sec(l2 * 0.97f, hw * 0.995f, h * 0.10f, h * 0.985f, 6.8f),
            Sec(l2, hw * 0.965f, h * 0.13f, h * 0.90f, 6.0f),
        )
        loft(b, body, RING, color, GlFormat.FLAG_CAR_PAINT)
        // 창밴드(차체 안쪽 유리 상자가 곡면 밖으로 드러남)
        b.box(0f, h * 0.68f, -l2 * 0.06f, w * 1.004f, h * 0.26f, l * 0.84f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        // 앞유리
        b.box(0f, h * 0.70f, l2 * 0.995f, w * 0.84f, h * 0.30f, 0.04f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)

        val axle = l2 * 0.66f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, 0.52f, sx)
                wheel(b, sx * (hw - 0.08f), cz, 0.52f, 0.16f, CHROME)
            }
        }
        bumper(b, l, w, h, front = true)
        bumper(b, l, w, h, front = false)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.66f, h * 0.30f, l2 * 0.995f, 0.40f, 0.18f, 0.06f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
            b.box(sx * hw * 0.66f, h * 0.32f, -l2 * 0.999f, 0.34f, 0.22f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
        // 지붕 환기구
        b.box(0f, h + 0.03f, -l2 * 0.25f, w * 0.42f, 0.10f, 1.4f, 0.70f, 0.72f, 0.74f, GlFormat.FLAG_MATTE)
    }

    // ================================================================ 플레이어

    /**
     * 플레이어 차량 메시. 차고 외관 설정과 **튜닝 단계**가 반영된다.
     *
     * v0.9.0: 그래픽 퀄리티 상향(도어 컷라인·손잡이·그릴 슬랫·램프 하우징·휠 스포크·캘리퍼·
     * 메탈릭 트림)과 튜닝 레벨별 외형 변화(후드 덕트·인터쿨러·광폭 휠·부스트 탱크·
     * 프론트 스플리터·사이드 스커트·리어 윙)를 한 메시에 담는다.
     */
    fun buildPlayer(car: CarSpec, paint: PaintSpec, tuning: Tuning = Tuning.STOCK): GlMesh {
        val color = floatArrayOf(paint.bodyColor.red, paint.bodyColor.green, paint.bodyColor.blue)
        val accent = floatArrayOf(car.accentColor.red, car.accentColor.green, car.accentColor.blue)
        val s = shapeOf(car, tuning)
        val l = s.length
        val w = s.width
        val h = s.height
        val belt = s.belt
        val drop = s.drop
        val l2 = s.l2
        val hw = s.hw
        val b = MeshBuilder(16_000)

        // ---- v0.9.0 튜닝 단계(1=순정 ~ 5=만렙)
        val engineLv = tuning.level(TunePart.ENGINE)
        val turboLv = tuning.level(TunePart.TURBO)
        val tireLv = tuning.level(TunePart.TIRES)
        val nitroLv = tuning.level(TunePart.NITRO)
        val chassisLv = tuning.level(TunePart.CHASSIS)
        // 타이어 튜닝: 광폭·대구경 휠(로워링은 차체 하단을 내려 표현한다)
        val wheelR = s.wheelR
        val wheelHW = 0.12f * (1f + 0.045f * (tireLv - 1))
        val body = s.body
        loft(b, body, RING, color, GlFormat.FLAG_CAR_PAINT)

        // v0.9.4: 캐빈은 차체 형식별 비율([cabinDims])로 만든다 — 슈퍼카는 뒤로 밀린 낮은 캐빈,
        //         픽업은 앞쪽 절반만 캐빈, F1 은 좁고 낮은 콕핏.
        val cd = cabinDims(car.body)
        val cabinFront = l2 * cd.front
        // v0.9.5: cd.rear 는 **음수**로 정의된 "뒤쪽 끝"이다. 예전에는 `-l2 * cd.rear` 로
        //  부호를 한 번 더 뒤집어 캐빈이 차 앞쪽으로 튀어나가고(단면 z 순서까지 뒤집혀
        //  지붕·필러가 뜨고 뚫려 보였다 — 사용자 제보) 있었다.
        val cabinRear = l2 * cd.rear
        val span = (cabinFront - cabinRear).coerceAtLeast(l2 * 0.12f)
        val narrow = cd.narrow
        val roofTop = h * cd.roof
        val rake = cd.rake
        val cabin = listOf(
            Sec(cabinRear, hw * 0.56f, belt * 0.92f, belt * 1.03f, 2.4f),
            // 뒤 기둥: rake 가 작으면 더 직립(각진 클래식·픽업)
            Sec(cabinRear + span * 0.08f * rake, hw * 0.78f, belt * 0.94f, belt * 1.20f, 2.8f),
            Sec(cabinRear + span * 0.24f, hw * narrow, belt * 0.95f, roofTop * 0.955f, 3.0f),
            Sec(cabinRear + span * 0.50f, hw * narrow, belt * 0.95f, roofTop * 0.985f, 3.2f),
            Sec(cabinRear + span * 0.74f, hw * (narrow - 0.05f), belt * 0.95f, roofTop * 0.94f, 3.0f),
            Sec(cabinRear + span * (1f - 0.10f * rake), hw * 0.72f, belt * 0.94f, belt * 1.15f, 2.6f),
            Sec(cabinFront, hw * 0.58f, belt * 0.92f, belt * 1.01f, 2.4f),
        )
        greenhouse(b, cabin, RING, color, 2..3)
        pillars(b, cabin, color, span, RING)

        // (v0.9.5: 지붕 레일 장식은 지붕 곡면과 미세하게 어긋나 떠 보여 걷어냈다)

        // 바퀴 + 아치
        val hub = when (paint.wheels) {
            WheelStyle.SPORT -> floatArrayOf(0.74f, 0.77f, 0.82f)
            WheelStyle.MESH -> floatArrayOf(0.30f, 0.32f, 0.36f)
            WheelStyle.DEEP_DISH -> floatArrayOf(0.86f, 0.72f, 0.34f)
            // v0.9.4: 터빈 — 밝은 크롬 림에 바람개비 모양 스포크
            WheelStyle.TURBINE -> floatArrayOf(0.62f, 0.66f, 0.72f)
        }
        // v0.9.4: 휠 스타일별 스포크 수(터빈은 촘촘한 바람개비)
        val spokes = when (paint.wheels) {
            WheelStyle.SPORT -> 5
            WheelStyle.MESH -> 9
            WheelStyle.DEEP_DISH -> 5
            WheelStyle.TURBINE -> 11
        }
        val axle = l2 * 0.63f
        // 튜닝 레벨이 높으면 캘리퍼가 보이고 림 스포크가 드러난다(휠/캘리퍼 디테일).
        val caliper = when {
            tireLv >= 3 -> floatArrayOf(0.86f, 0.16f, 0.15f)
            tireLv >= 2 -> floatArrayOf(0.92f, 0.55f, 0.12f)
            else -> floatArrayOf(0.22f, 0.23f, 0.25f)
        }
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, wheelR, sx)
                // 광폭 휠은 차체 밖으로 살짝 나와 휀더를 채운다.
                val cx = sx * (hw - 0.055f + wheelHW * 0.18f * (tireLv - 1))
                wheel(b, cx, cz, wheelR, wheelHW, hub, spokes = spokes, caliper = caliper, face = sx)
                b.box(sx * (hw - 0.008f), h * 0.13f - drop, 0f, 0.05f, h * 0.07f, l * 0.5f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
                // 휀더 플레어(타이어 Lv.2+) — 아치 위를 감싸는 검은 몰딩
                if (tireLv >= 2) {
                    b.box(sx * (hw + 0.012f), wheelR * 1.12f, cz, 0.035f, wheelR * 0.30f, wheelR * 2.30f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
                }
            }
        }

        bumper(b, l, w, h, front = true, drop = drop)
        bumper(b, l, w, h, front = false, drop = drop)
        exhaust(b, hw, l2, h, twin = turboLv >= 4)
        for (sx in intArrayOf(-1, 1)) {
            headlamp(b, sx, hw, l2, body)
            taillamp(b, sx, hw, l2, body)
            mirror(b, sx, hw, l2, belt, color, indicator = true)
        }
        // 얇은 풀폭 테일 라이트 바 (현대차 느낌)
        b.box(0f, belt * 0.84f, -l2 * 0.925f, w * 0.46f, 0.035f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)

        // ---- v0.9.0 차체 디테일(그래픽 퀄리티): 도어 컷라인·손잡이·사이드 몰딩·연료 캡
        bodyDetails(b, body, hw, l2, belt, h, l, color, roofTop)
        // ---- 앞 그릴·인테이크·램프 하우징
        frontEndDetail(b, w, h, l2, belt, hw)
        // ---- 뒤 디퓨저 핀·번호판 하우징
        rearEndDetail(b, w, h, l2, belt, hw, drop)

        // ================================================================ 튜닝 외형
        // 엔진: 후드 덕트(2 → 4단계에서 커진다)
        if (engineLv >= 2) {
            val ventW = if (engineLv >= 4) 0.26f else 0.17f
            for (sx in intArrayOf(-1, 1)) {
                val z = l2 * 0.62f
                val y = topAt(body, z) + 0.012f
                b.box(sx * w * 0.20f, y, z, ventW, 0.035f, l * 0.10f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                b.box(sx * w * 0.20f, y + 0.02f, z, ventW * 0.72f, 0.02f, l * 0.07f, 0.02f, 0.02f, 0.025f, GlFormat.FLAG_MATTE)
            }
        }
        if (engineLv >= 5) {
            // 후드 스쿠프(중앙) + 후드 핀
            val z = l2 * 0.52f
            val y = topAt(body, z) + 0.03f
            b.box(0f, y, z, w * 0.30f, 0.09f, l * 0.16f, color[0] * 0.92f, color[1] * 0.92f, color[2] * 0.92f, GlFormat.FLAG_CAR_PAINT)
            b.box(0f, y + 0.02f, z + l * 0.075f, w * 0.24f, 0.05f, 0.03f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
        }
        // 터보: 인터쿨러(앞 범퍼 아래 은색 그물)
        if (turboLv >= 2) {
            val y = h * 0.20f - drop
            b.box(0f, y, l2 * 0.965f, w * 0.62f, h * 0.075f, 0.05f, STEEL[0], STEEL[1], STEEL[2], GlFormat.FLAG_MATTE)
            for (k in -2..2) {
                b.box(0f, y + k * h * 0.016f, l2 * 0.975f, w * 0.58f, 0.012f, 0.02f, STEEL_DARK[0], STEEL_DARK[1], STEEL_DARK[2], GlFormat.FLAG_MATTE)
            }
        }
        // 니트로: 부스트 탱크(뒤 범퍼 아래 크롬 통 두 개) + 만렙이면 화염 노즐
        if (nitroLv >= 2) {
            for (sx in intArrayOf(-1, 1)) {
                tube(
                    b,
                    floatArrayOf(sx * hw * 0.36f, h * 0.20f - drop, -l2 * 0.72f),
                    floatArrayOf(sx * hw * 0.36f, h * 0.20f - drop, -l2 * 0.98f),
                    0.085f, 0.085f, 10, CHROME, GlFormat.FLAG_CAR_PAINT,
                )
            }
            if (nitroLv >= 4) {
                for (sx in intArrayOf(-1, 1)) {
                    val x = sx * hw * 0.36f
                    val y = h * 0.20f - drop
                    b.box(x, y, -l2 * 1.005f, 0.19f, 0.19f, 0.05f, 0.20f, 0.55f, 1.0f, GlFormat.FLAG_EMISSIVE)
                }
            }
        }
        // 섀시: 프론트 스플리터 → 사이드 스커트 → 리어 윙 순으로 커진다
        if (chassisLv >= 2) {
            b.box(0f, h * 0.045f - drop, l2 * 0.955f, w * 0.92f, 0.045f, l * 0.19f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            for (sx in intArrayOf(-1, 1)) {
                b.box(sx * w * 0.42f, h * 0.05f - drop, l2 * 0.80f, 0.05f, 0.09f, l * 0.10f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
        }
        if (chassisLv >= 3) {
            for (sx in intArrayOf(-1, 1)) {
                b.box(sx * (hw + 0.015f), h * 0.085f - drop, 0f, 0.06f, 0.10f, l * 0.44f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
        }
        if (chassisLv >= 4) {
            // v0.9.5: 윙 지지대를 트렁크 상면(topAt)에서 세운다 — 예전엔 허리선 기준이라 떠 보였다.
            val wingZ = -l2 * 0.90f
            val base = topAt(body, wingZ)
            val wingY = base + 0.30f
            for (sx in intArrayOf(-1, 1)) {
                b.box(sx * hw * 0.62f, (base + wingY) * 0.5f + 0.02f, wingZ, 0.06f, wingY - base + 0.05f, 0.09f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
            roundedSlab(b, 0f, wingY, wingZ, hw * 0.96f, 0.16f, 3.0f, 0.055f, accent, GlFormat.FLAG_CAR_PAINT)
            for (sx in intArrayOf(-1, 1)) {
                b.box(sx * hw * 0.94f, wingY - 0.04f, wingZ, 0.035f, 0.16f, 0.30f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
            }
        }
        // v0.9.5: 루프 안테나 — 차체 높이 h 가 아니라 **실제 지붕 높이**(roofTop) 위에 붙인다.
        if (car.body != BodyStyle.RACER) {
            val antZ = cabinRear + span * 0.70f
            val antY = roofTop * 0.985f + 0.012f
            for (sx in intArrayOf(-1, 1)) {
                b.box(sx * hw * 0.42f, antY, antZ, 0.07f, 0.06f, 0.16f, color[0] * 0.9f, color[1] * 0.9f, color[2] * 0.9f, GlFormat.FLAG_CAR_PAINT)
            }
        }

        // ---- v0.9.4: 차종별 전용 부품(픽업 적재함·F1 윙·클래식 크롬·슈퍼카 디퓨저·전기 GT 루프)
        styleExtras(b, car.body, color, accent, hw, l2, l, h, belt, drop, roofTop, cabinRear, span, body)

        // ---- 데칼
        when (paint.decal) {
            Decal.NONE -> Unit
            Decal.DOUBLE_STRIPE -> {
                // v0.9.5: 지붕 줄은 실제 지붕 위에, 보닛 줄은 보닛 표면 위에 붙인다.
                val roofStripeZ = cabinRear + span * 0.42f
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * 0.17f, roofTop + 0.010f, roofStripeZ, 0.10f, 0.02f, span * 0.48f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                    b.box(sx * 0.17f, topAt(body, l2 * 0.42f) + 0.010f, l2 * 0.42f, 0.10f, 0.02f, l * 0.26f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
            Decal.SIDE_FLAME -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * (hw + 0.006f), belt * 0.72f, l2 * 0.16f, 0.014f, 0.14f, l * 0.46f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                    b.box(sx * (hw + 0.006f), belt * 0.46f, l2 * 0.30f, 0.014f, 0.06f, l * 0.28f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
            Decal.CHECKER -> {
                // v0.9.5: 지붕 폭 안에만 그린다(예전엔 차폭 기준이라 지붕 밖으로 떠 있었다).
                val n = 6
                val roofHalf = hw * narrow * 1.5f
                val cellW = roofHalf * 2f / n
                val cz = cabinRear + span * 0.40f
                for (i in 0 until n) {
                    for (k in 0..1) {
                        if ((i + k) % 2 != 0) continue
                        b.box(
                            -roofHalf + cellW * (i + 0.5f), roofTop + 0.010f,
                            cz + span * 0.11f * k,
                            cellW, 0.02f, span * 0.10f, 0.95f, 0.95f, 0.95f, GlFormat.FLAG_CAR_PAINT,
                        )
                    }
                }
            }
            // v0.9.4: 허리선을 따라 길게 이어지는 얇은 스트라이프(양쪽)
            Decal.SIDE_STRIPE -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * (hw + 0.006f), belt * 0.80f, 0f, 0.012f, 0.055f, l * 0.78f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                    b.box(sx * (hw + 0.006f), belt * 0.66f, 0f, 0.012f, 0.022f, l * 0.78f, 0.95f, 0.95f, 0.95f, GlFormat.FLAG_CAR_PAINT)
                }
            }
            // v0.9.4: 보닛 전체를 탄소섬유 무늬 판으로(상면을 따라간다)
            Decal.CARBON_HOOD -> {
                var z = l2 * 0.18f
                while (z < l2 * 0.96f) {
                    val z2 = (z + l * 0.08f).coerceAtMost(l2 * 0.97f)
                    val y0 = topAt(body, z) + 0.012f
                    val y1 = topAt(body, z2) + 0.012f
                    val localW = widthAt(body, (z + z2) * 0.5f) * 0.86f
                    b.quad(
                        floatArrayOf(-localW, y0, z), floatArrayOf(localW, y0, z),
                        floatArrayOf(localW, y1, z2), floatArrayOf(-localW, y1, z2),
                        0f, 1f, 0f, 0.075f, 0.080f, 0.090f, GlFormat.FLAG_MATTE,
                    )
                    z = z2
                }
            }
            // v0.9.4: 지붕→보닛으로 흐르는 투톤 리버리
            Decal.LIVERY -> {
                b.box(0f, roofTop + 0.010f, cabinRear + span * 0.45f, hw * narrow * 1.55f, 0.02f, span * 0.62f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * (hw + 0.007f), belt * 0.52f, -l2 * 0.06f, 0.012f, 0.12f, l * 0.52f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
        }

        // ---- 스포일러 (v0.9.5: 지지대 밑동을 트렁크 상면(topAt)에 붙여 떠 보이지 않게 한다)
        val trunkZ = -l2 * 0.94f
        val deck = topAt(body, trunkZ)
        when (paint.spoiler) {
            Spoiler.NONE -> Unit
            Spoiler.GT_WING -> {
                val postTop = deck + 0.32f
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.55f, (deck + postTop) * 0.5f + 0.01f, trunkZ, 0.07f, postTop - deck + 0.06f, 0.09f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                }
                roundedSlab(b, 0f, postTop + 0.02f, trunkZ, hw * 0.92f, 0.20f, 3.0f, 0.06f, accent, GlFormat.FLAG_CAR_PAINT)
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.90f, postTop - 0.06f, trunkZ, 0.04f, 0.20f, 0.30f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
            Spoiler.DUCKTAIL -> {
                roundedSlab(b, 0f, deck + 0.05f, trunkZ, hw * 0.90f, 0.16f, 3.2f, 0.05f, accent, GlFormat.FLAG_CAR_PAINT)
            }
            // v0.9.4: 높이 세운 스완넥 윙(곡선 대신 두 갈래 지지대로 표현)
            Spoiler.SWAN_NECK -> {
                val wingY = deck + 0.50f
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.50f, (deck + wingY) * 0.5f, trunkZ - 0.02f, 0.06f, wingY - deck + 0.05f, 0.10f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                }
                roundedSlab(b, 0f, wingY, trunkZ, hw * 1.00f, 0.22f, 3.0f, 0.06f, accent, GlFormat.FLAG_CAR_PAINT)
                b.box(0f, wingY - 0.09f, trunkZ, hw * 1.00f, 0.05f, 0.05f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
            // v0.9.4: 지붕 뒤쪽 에어로 핀 — 지붕 끝에 세운다(예전엔 지붕 위 공중에 떠 있었다)
            Spoiler.AERO_FINS -> {
                val finZ = cabinRear + span * 0.86f
                val finY = roofTop * 0.96f
                for (k in -1..1) {
                    b.box(k * hw * narrow * 0.80f, finY + 0.10f, finZ, 0.035f, 0.26f, span * 0.10f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
        }
        // 번호판
        b.box(0f, h * 0.26f, -l2 * 0.94f, 0.46f, 0.12f, 0.05f, 0.92f, 0.92f, 0.86f, GlFormat.FLAG_EMISSIVE)
        return GlMesh(b.build())
    }

    // ================================================================ v0.9.4 차종별 부품

    /**
     * 차체 형식마다 하나씩 다른 부품을 붙인다(공통 로프트 위에 얹는 상자·판).
     *  - 오프로드: 열린 적재함 + 롤바 + 루프 랙 + 범퍼 가드
     *  - 트랙 레이서: 앞날개·뒤 대형 윙·사이드 포드
     *  - 클래식: 크롬 범퍼·크롬 사이드 몰딩·둥근 헤드램프 링
     *  - 슈퍼카: 앞 스플리터·큰 리어 디퓨저·루프 스쿱
     *  - 전기 GT: 파노라마 글라스 루프·얇은 풀폭 라이트 바
     */
    private fun styleExtras(
        b: MeshBuilder,
        style: BodyStyle,
        color: FloatArray,
        accent: FloatArray,
        hw: Float,
        l2: Float,
        l: Float,
        h: Float,
        belt: Float,
        drop: Float,
        /** v0.9.5: 실제 지붕 높이(차체 높이 h와 다를 수 있다)와 캐빈 범위 */
        roofTop: Float,
        cabinRear: Float,
        span: Float,
        body: List<Sec>,
    ) {
        val deck = topAt(body, -l2 * 0.94f)
        when (style) {
            BodyStyle.OFFROAD -> {
                // 적재함: 바닥 + 좌우 벽 (캐빈 뒤 ~ 범퍼 앞)
                val zFront = -l2 * 0.08f
                val zBack = -l2 * 0.94f
                val bedY = belt * 0.98f
                b.box(0f, bedY, (zFront + zBack) / 2f, hw * 1.72f, 0.06f, (zFront - zBack), color[0] * 0.86f, color[1] * 0.86f, color[2] * 0.86f, GlFormat.FLAG_CAR_PAINT)
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.90f, bedY + 0.16f, (zFront + zBack) / 2f, 0.06f, 0.32f, (zFront - zBack), color[0] * 0.92f, color[1] * 0.92f, color[2] * 0.92f, GlFormat.FLAG_CAR_PAINT)
                }
                // v0.9.5: 롤바를 적재함 바닥(bedY)에서 세운다(예전엔 공중에 떠 있었다)
                val barTop = bedY + 0.50f
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.70f, (bedY + barTop) * 0.5f, -l2 * 0.10f, 0.07f, barTop - bedY, 0.07f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_MATTE)
                }
                b.box(0f, barTop, -l2 * 0.10f, hw * 1.52f, 0.06f, 0.07f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_MATTE)
                // 범퍼 가드(불바)
                b.box(0f, h * 0.30f - drop, l2 * 0.90f, hw * 1.86f, 0.10f, 0.10f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_MATTE)
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.52f, h * 0.26f - drop, l2 * 0.90f, 0.07f, 0.34f, 0.07f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_MATTE)
                }
            }
            BodyStyle.RACER -> {
                // 앞날개 + 뒤 대형 윙 + 사이드 포드
                b.box(0f, h * 0.09f - drop, l2 * 1.02f, hw * 1.98f, 0.045f, l * 0.16f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.96f, h * 0.20f - drop, l2 * 1.00f, 0.05f, 0.24f, l * 0.14f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
                val wingZ = -l2 * 1.00f
                val wingY = deck + 0.52f
                b.box(0f, wingY, wingZ, hw * 1.92f, 0.05f, l * 0.20f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                // v0.9.5: 날개 기둥을 트렁크 상면에서 세우고 앤드플레이트를 날개에 붙인다
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.55f, (deck + wingY) * 0.5f, wingZ + l * 0.05f, 0.05f, wingY - deck + 0.04f, 0.10f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                    b.box(sx * hw * 0.90f, wingY - 0.02f, wingZ, 0.05f, 0.34f, l * 0.20f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.86f, belt * 0.72f, 0f, hw * 0.42f, belt * 0.22f, l * 0.34f, color[0] * 0.94f, color[1] * 0.94f, color[2] * 0.94f, GlFormat.FLAG_CAR_PAINT)
                }
            }
            BodyStyle.CLASSIC -> {
                // 크롬 범퍼(앞·뒤) + 크롬 사이드 몰딩
                b.box(0f, h * 0.24f - drop, l2 * 0.99f, hw * 1.80f, 0.11f, 0.12f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_MATTE)
                b.box(0f, h * 0.24f - drop, -l2 * 0.99f, hw * 1.80f, 0.11f, 0.12f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_MATTE)
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * (hw + 0.006f), belt * 0.74f, 0f, 0.012f, 0.035f, l * 0.62f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_MATTE)
                }
            }
            BodyStyle.SUPER -> {
                // 앞 스플리터 + 큰 리어 디퓨저 + 루프 스쿱
                b.box(0f, h * 0.055f - drop, l2 * 0.98f, hw * 1.90f, 0.04f, l * 0.22f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                b.box(0f, h * 0.10f - drop, -l2 * 0.96f, hw * 1.70f, 0.09f, l * 0.22f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                for (k in -2..2) {
                    b.box(k * hw * 0.30f, h * 0.055f - drop, -l2 * 0.95f, 0.03f, 0.14f, l * 0.24f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_MATTE)
                }
                // v0.9.5: 루프 스쿱은 지붕 상면에 앉힌다
                b.box(0f, roofTop * 0.995f, cabinRear + span * 0.30f, 0.20f, 0.07f, 0.42f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
            BodyStyle.EV_GT -> {
                // v0.9.5: 파노라마 글라스 루프를 지붕 곡면 위에 깔고, 라이트 바는 범퍼 앞면에 붙인다
                b.box(0f, roofTop * 0.995f, cabinRear + span * 0.52f, hw * 0.86f, 0.02f, span * 0.34f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
                b.box(0f, belt * 0.86f, l2 * 0.985f, hw * 1.40f, 0.035f, 0.04f, 0.75f, 0.92f, 1.0f, GlFormat.FLAG_EMISSIVE)
            }
            else -> Unit
        }
    }

    // ================================================================ v0.9.3 보닛(1인칭)

    /**
     * v0.9.3: 1인칭 운전석 화면 아래에 걸리는 **보닛(후드) 메시**.
     *
     * v0.9.2 1인칭은 내 차 메시를 아예 그리지 않아 "차에 앉아 있다"는 느낌이 없었다. 차 전체를
     * 그리면 지붕·A필러·룸미러가 시야를 가리므로, 앞유리 밑(카울)부터 코끝까지만 잘라 낸
     * 앞부분만 따로 만든다. 도색·데칼·후드 덕트·헤드램프가 주행 중인 차와 같은 값으로 들어가
     * 화면 아래에 자연스럽게 깔린다(차체 높이 때문에 화면을 가리지 않게 눈높이는
     * [ViewRig.cockpitEyeHeightM]로 차종마다 맞춘다).
     */
    fun buildHood(car: CarSpec, paint: PaintSpec, tuning: Tuning = Tuning.STOCK): GlMesh {
        val color = floatArrayOf(paint.bodyColor.red, paint.bodyColor.green, paint.bodyColor.blue)
        val accent = floatArrayOf(car.accentColor.red, car.accentColor.green, car.accentColor.blue)
        val s = shapeOf(car, tuning)
        val body = s.body
        val l2 = s.l2
        val hw = s.hw
        val h = s.height
        val belt = s.belt
        val b = MeshBuilder(6_000)

        // 앞유리 밑(카울)부터 코끝까지. 잘린 뒤쪽 끝은 카울 띠로 막는다.
        val hoodRear = s.cabinFront - 0.03f
        val secs = ArrayList<Sec>(body.size + 1)
        secs.add(sectionAt(body, hoodRear))
        for (sec in body) if (sec.z > hoodRear + 1e-4f) secs.add(sec)
        loft(b, secs, RING, color, GlFormat.FLAG_CAR_PAINT)

        val cowlZ = hoodRear + 0.06f
        val cowlTop = topAt(body, cowlZ)
        b.box(0f, cowlTop + 0.006f, cowlZ, hw * 1.34f, 0.018f, 0.11f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)

        // 보닛 컷라인(좌우) — 앞유리 밑에서 코끝까지 얇은 이음매
        val seam = floatArrayOf(0.055f, 0.060f, 0.070f)
        for (sx in intArrayOf(-1, 1)) {
            var z = hoodRear + 0.16f
            while (z < l2 * 0.90f) {
                val y = topAt(body, z)
                val localW = widthAt(body, z)
                b.box(sx * localW * 0.90f, y + 0.004f, z, 0.018f, 0.008f, 0.20f, seam[0], seam[1], seam[2], GlFormat.FLAG_MATTE)
                z += 0.20f
            }
        }

        // ---- 튜닝 외형: 후드 덕트·스쿠프(주행 중인 차와 같은 모양)
        val engineLv = tuning.level(TunePart.ENGINE)
        if (engineLv >= 2) {
            val ventW = if (engineLv >= 4) 0.26f else 0.17f
            for (sx in intArrayOf(-1, 1)) {
                val z = l2 * 0.62f
                val y = topAt(body, z) + 0.012f
                b.box(sx * s.width * 0.20f, y, z, ventW, 0.035f, s.length * 0.10f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                b.box(sx * s.width * 0.20f, y + 0.02f, z, ventW * 0.72f, 0.02f, s.length * 0.07f, 0.02f, 0.02f, 0.025f, GlFormat.FLAG_MATTE)
            }
        }
        if (engineLv >= 5) {
            val z = l2 * 0.52f
            val y = topAt(body, z) + 0.03f
            b.box(0f, y, z, s.width * 0.30f, 0.09f, s.length * 0.16f, color[0] * 0.92f, color[1] * 0.92f, color[2] * 0.92f, GlFormat.FLAG_CAR_PAINT)
            b.box(0f, y + 0.02f, z + s.length * 0.075f, s.width * 0.24f, 0.05f, 0.03f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
        }

        // ---- 데칼: 앞유리에서 코끝까지 두 줄(차체 표면을 따라간다)
        if (paint.decal == Decal.DOUBLE_STRIPE) {
            for (sx in intArrayOf(-1, 1)) {
                var z = hoodRear + 0.10f
                while (z < l2 * 0.94f) {
                    val z2 = (z + 0.22f).coerceAtMost(l2 * 0.94f)
                    val y0 = topAt(body, z) + 0.012f
                    val y1 = topAt(body, z2) + 0.012f
                    val x = sx * 0.17f
                    b.quad(
                        floatArrayOf(x - 0.05f, y0, z), floatArrayOf(x + 0.05f, y0, z),
                        floatArrayOf(x + 0.05f, y1, z2), floatArrayOf(x - 0.05f, y1, z2),
                        0f, 1f, 0f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT,
                    )
                    z = z2
                }
            }
        }
        // v0.9.4: 카본 후드·투톤 리버리도 보닛에 나타난다(3인칭 차체와 같은 도색)
        if (paint.decal == Decal.CARBON_HOOD) {
            var z = hoodRear + 0.04f
            while (z < l2 * 0.96f) {
                val z2 = (z + 0.24f).coerceAtMost(l2 * 0.96f)
                val y0 = topAt(body, z) + 0.012f
                val y1 = topAt(body, z2) + 0.012f
                val localW = widthAt(body, (z + z2) * 0.5f) * 0.86f
                b.quad(
                    floatArrayOf(-localW, y0, z), floatArrayOf(localW, y0, z),
                    floatArrayOf(localW, y1, z2), floatArrayOf(-localW, y1, z2),
                    0f, 1f, 0f, 0.075f, 0.080f, 0.090f, GlFormat.FLAG_MATTE,
                )
                z = z2
            }
        }
        if (paint.decal == Decal.LIVERY) {
            for (sx in intArrayOf(-1, 1)) {
                b.quad(
                    floatArrayOf(sx * 0.02f, topAt(body, hoodRear) + 0.014f, hoodRear),
                    floatArrayOf(sx * (hw * 0.80f), topAt(body, hoodRear) + 0.014f, hoodRear),
                    floatArrayOf(sx * (hw * 0.62f), topAt(body, l2 * 0.94f) + 0.014f, l2 * 0.94f),
                    floatArrayOf(sx * 0.02f, topAt(body, l2 * 0.94f) + 0.014f, l2 * 0.94f),
                    sx * 0.25f, 1f, 0f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT,
                )
            }
        }

        // ---- 앞면: 코끝의 둥근 단면(loft cap)만으로 충분하다. 범퍼·그릴·램프 하우징은
        //      정면에서 보는 부품이라 운전석 시점에서는 보닛 위로 떠 보이기만 한다.
        return GlMesh(b.build())
    }

    /** 보닛 앞끝(노즈)의 높이(m) — 1인칭 눈높이를 차종에 맞추는 기준. */
    fun hoodNoseTopM(car: CarSpec): Double {
        val s = shapeOf(car, Tuning.STOCK)
        return topAt(s.body, s.l2).toDouble()
    }

    /** 두 단면 사이를 선형 보간해 [z] 단면을 만든다(잘라 낸 보닛의 뒤쪽 끝). */
    private fun sectionAt(sections: List<Sec>, z: Float): Sec {
        for (i in 0 until sections.size - 1) {
            val a = sections[i]
            val c = sections[i + 1]
            if (z in a.z..c.z && c.z > a.z) {
                val t = (z - a.z) / (c.z - a.z)
                return Sec(
                    z = z,
                    halfWidth = a.halfWidth + (c.halfWidth - a.halfWidth) * t,
                    bottom = a.bottom + (c.bottom - a.bottom) * t,
                    top = a.top + (c.top - a.top) * t,
                    round = a.round + (c.round - a.round) * t,
                )
            }
        }
        return sections.last()
    }

    /**
     * 차체 치수. 빌더·보닛·쇼룸이 같은 숫자를 쓰도록 한 곳에서 계산한다.
     */
    private data class BodyShape(
        val length: Float,
        val width: Float,
        val height: Float,
        val belt: Float,
        val drop: Float,
        val l2: Float,
        val hw: Float,
        val cabinFront: Float,
        val wheelR: Float,
        val body: List<Sec>,
    )

    private fun shapeOf(car: CarSpec, tuning: Tuning): BodyShape {
        val tireLv = tuning.level(TunePart.TIRES)
        val l = car.lengthM.toFloat()
        val w = car.widthM.toFloat()
        // v0.9.4: 차종 9종. 높이·바퀴·벨트라인을 차체 형식마다 다르게 잡아
        //          같은 로프트(loft) 기법으로도 슈퍼카·픽업·클래식·전기 GT·F1 실루엣이 나온다.
        val h = when (car.body) {
            BodyStyle.HATCH -> 1.46f
            BodyStyle.COUPE -> 1.28f
            BodyStyle.SUV -> 1.74f
            BodyStyle.MUSCLE -> 1.34f
            BodyStyle.SUPER -> 1.18f
            BodyStyle.OFFROAD -> 1.82f
            BodyStyle.CLASSIC -> 1.40f
            BodyStyle.EV_GT -> 1.32f
            BodyStyle.RACER -> 1.20f
        }
        val baseWheel = when (car.body) {
            BodyStyle.SUV -> 0.39f
            BodyStyle.OFFROAD -> 0.42f
            BodyStyle.RACER -> 0.36f
            BodyStyle.SUPER, BodyStyle.EV_GT -> 0.345f
            else -> 0.335f
        }
        val wheelR = baseWheel * (1f + 0.008f * (tireLv - 1))
        val drop = 0.013f * (tireLv - 1)
        val belt = h * when (car.body) {
            BodyStyle.SUV -> 0.56f
            BodyStyle.OFFROAD -> 0.54f
            BodyStyle.COUPE -> 0.62f
            BodyStyle.SUPER -> 0.60f
            BodyStyle.RACER -> 0.58f
            else -> 0.59f
        }
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val body = listOf(
            Sec(-l2, hw * 0.64f, h * 0.30f - drop, belt * 0.76f, 2.2f),
            Sec(-l2 * 0.93f, hw * 0.91f, h * 0.15f - drop, belt * 0.94f, 2.9f),
            Sec(-l2 * 0.80f, hw * 0.99f, h * 0.11f - drop, belt * 1.01f, 3.2f),
            Sec(-l2 * 0.45f, hw, h * 0.10f - drop, belt * 1.03f, 3.4f),
            Sec(0f, hw, h * 0.10f - drop, belt, 3.4f),
            Sec(l2 * 0.45f, hw, h * 0.10f - drop, belt * 0.96f, 3.4f),
            Sec(l2 * 0.80f, hw * 0.99f, h * 0.11f - drop, belt * 0.88f, 3.0f),
            Sec(l2 * 0.93f, hw * 0.91f, h * 0.15f - drop, belt * 0.78f, 2.6f),
            Sec(l2, hw * 0.64f, h * 0.26f - drop, belt * 0.62f, 2.2f),
        )
        return BodyShape(l, w, h, belt, drop, l2, hw, cabinDims(car.body).front * l2, wheelR, body)
    }

    /**
     * v0.9.4: 차체 형식별 캐빈 비율.
     *  - front/rear: 캐빈 앞·뒤 끝(l2 대비, rear 는 음수 = 뒤쪽)
     *  - narrow: 지붕 폭 / 캐빈 밑폭
     *  - roof: 지붕 높이 / 차체 높이
     *  - rake: 앞유리 기울기(1.0 기본, 작을수록 직립)
     */
    private data class CabinDims(
        val front: Float,
        val rear: Float,
        val narrow: Float,
        val roof: Float,
        val rake: Float,
    )

    private fun cabinDims(style: BodyStyle): CabinDims = when (style) {
        BodyStyle.HATCH -> CabinDims(0.30f, -0.68f, 0.82f, 0.985f, 1.0f)
        BodyStyle.COUPE -> CabinDims(0.34f, -0.68f, 0.82f, 0.985f, 1.0f)
        BodyStyle.SUV -> CabinDims(0.34f, -0.80f, 0.87f, 0.985f, 1.0f)
        BodyStyle.MUSCLE -> CabinDims(0.34f, -0.68f, 0.82f, 0.985f, 1.0f)
        // 슈퍼카: 캐빈이 뒤로 밀리고(미드십) 지붕이 낮다
        BodyStyle.SUPER -> CabinDims(0.24f, -0.46f, 0.74f, 0.94f, 1.18f)
        // 픽업: 캐빈은 앞쪽 절반, 뒤는 적재함이 트여 있다
        BodyStyle.OFFROAD -> CabinDims(0.32f, -0.04f, 0.90f, 1.00f, 0.86f)
        // 클래식: 직립한 캐빈과 둥근 지붕
        BodyStyle.CLASSIC -> CabinDims(0.30f, -0.62f, 0.86f, 1.00f, 0.84f)
        // 전기 GT: 완만한 패스트백
        BodyStyle.EV_GT -> CabinDims(0.42f, -0.72f, 0.80f, 0.97f, 1.12f)
        // F1: 아주 낮고 좁은 콕핏, 긴 노즈
        BodyStyle.RACER -> CabinDims(0.46f, 0.06f, 0.50f, 0.90f, 1.22f)
    }

    // ================================================================ 공통 부품

    /** 단면 하나. z 는 앞뒤 위치, round 는 단면 둥글기(2=타원, 4=둥근 사각). */
    private data class Sec(
        val z: Float,
        val halfWidth: Float,
        val bottom: Float,
        val top: Float,
        val round: Float = 2.6f,
    )

    private const val RING = 16

    /** 초타원 단면들을 이어 붙인 매끈한 곡면. 법선은 이웃 정점에서 계산해 보간한다. */
    private fun loft(
        b: MeshBuilder,
        sections: List<Sec>,
        ring: Int,
        color: FloatArray,
        flag: Float,
        capBack: Boolean = true,
        capFront: Boolean = true,
    ) {
        val n = sections.size
        if (n < 2) return
        val grid = Array(n) { i ->
            val s = sections[i]
            val yc = (s.bottom + s.top) * 0.5f
            val hh = (s.top - s.bottom) * 0.5f
            val e = 2f / s.round
            Array(ring) { j ->
                val a = 2.0 * PI * j / ring
                floatArrayOf(
                    s.halfWidth * signedPow(cos(a).toFloat(), e),
                    yc + hh * signedPow(sin(a).toFloat(), e),
                    s.z,
                )
            }
        }
        val normals = Array(n) { i -> Array(ring) { j -> loftNormal(grid, sections, i, j, ring) } }
        for (i in 0 until n - 1) {
            for (j in 0 until ring) {
                val j2 = (j + 1) % ring
                quadN(
                    b,
                    grid[i][j], grid[i][j2], grid[i + 1][j2], grid[i + 1][j],
                    normals[i][j], normals[i][j2], normals[i + 1][j2], normals[i + 1][j],
                    color, flag,
                )
            }
        }
        if (capBack) capFan(b, grid[0], sections[0], -1f, color, flag)
        if (capFront) capFan(b, grid[n - 1], sections[n - 1], 1f, color, flag)
    }

    /**
     * v0.9.5: 유리 캐빈(그린하우스) — 지붕까지 **하나로 닫힌 곡면**.
     *
     * v0.9.4 까지는 유리 로프트를 그리고 그 위에 지붕 판([roofPanel])을 따로 얹었다.
     * 지붕 판의 아랫면이 뒤쪽에서 유리 곡면보다 10cm 넘게 높아 "지붕이 차체 위에 붕 떠"
     * 보였고(사용자 제보), 기둥·창틀 면이 없어 상부가 뚫린 것처럼 보였다. 이제 같은 곡면의
     * 사각형마다 재질만 바꾸다 — 꼭대기 띠(지붕)와 바닥 띠(차체 속)는 도장색, 옆 띠(창문)는
     * 유리. 곡면이 한 덩어리이므로 어느 각도에서도 지붕과 유리 사이에 틈이 생기지 않는다.
     */
    private fun greenhouse(
        b: MeshBuilder,
        sections: List<Sec>,
        ring: Int,
        color: FloatArray,
        roofRows: IntRange,
        roofSin: Float = 0.60f,
    ) {
        val n = sections.size
        if (n < 2) return
        val grid = Array(n) { i ->
            val s = sections[i]
            val yc = (s.bottom + s.top) * 0.5f
            val hh = (s.top - s.bottom) * 0.5f
            val e = 2f / s.round
            Array(ring) { j ->
                val a = 2.0 * PI * j / ring
                floatArrayOf(
                    s.halfWidth * signedPow(cos(a).toFloat(), e),
                    yc + hh * signedPow(sin(a).toFloat(), e),
                    s.z,
                )
            }
        }
        val normals = Array(n) { i -> Array(ring) { j -> loftNormal(grid, sections, i, j, ring) } }
        for (i in 0 until n - 1) {
            for (j in 0 until ring) {
                val j2 = (j + 1) % ring
                val sinMid = sin(2.0 * PI * (j + 0.5) / ring).toFloat()
                // 바닥 띠(차체 속)는 늘 도장색. 꼭대기 띠는 **평평한 지붕 구간(roofRows)**에서만
                // 도장색이고, 앞·뒤 창(앞유리·뒷유리) 구간에서는 유리다.
                val paint = sinMid < -roofSin || (i in roofRows && sinMid > roofSin)
                val col = if (paint) color else GLASS
                val flag = if (paint) GlFormat.FLAG_CAR_PAINT else GlFormat.FLAG_GLASS
                quadN(
                    b,
                    grid[i][j], grid[i][j2], grid[i + 1][j2], grid[i + 1][j],
                    normals[i][j], normals[i][j2], normals[i + 1][j2], normals[i + 1][j],
                    col, flag,
                )
            }
        }
        // 앞뒤 끝단 — 차체 안쪽에 묻히는 면이라 도장색으로 막아 안이 비치지 않게 한다.
        capFan(b, grid[0], sections[0], -1f, color, GlFormat.FLAG_CAR_PAINT)
        capFan(b, grid[n - 1], sections[n - 1], 1f, color, GlFormat.FLAG_CAR_PAINT)
    }

    /**
     * v0.9.5: 창문 기둥(A·B·C 필러). 유리 곡면을 그대로 따라 얇은 도장색 띠를 덧대
     * 옆에서 봐도 지붕과 차체가 기둥으로 이어져 있다.
     */
    private fun pillars(
        b: MeshBuilder,
        sections: List<Sec>,
        color: FloatArray,
        span: Float,
        ring: Int,
    ) {
        val halfZ = (span * 0.020f).coerceIn(0.028f, 0.055f)
        for (f in floatArrayOf(0.24f, 0.55f, 0.90f)) {
            pillarBand(b, sections, sections.first().z + span * f, halfZ, color, ring)
        }
    }

    /** [zc] 둘레 ±[halfZ] 구간의 옆면 띠를 표면에서 살짝 띄워 도장색으로 그린다. */
    private fun pillarBand(
        b: MeshBuilder,
        sections: List<Sec>,
        zc: Float,
        halfZ: Float,
        color: FloatArray,
        ring: Int,
    ) {
        val a = sectionAt(sections, zc - halfZ)
        val c = sectionAt(sections, zc + halfZ)
        // 오른쪽(+X) 창문 띠, 왼쪽(-X) 창문 띠
        val arcs = arrayOf(doubleArrayOf(-26.0, 48.0), doubleArrayOf(132.0, 206.0))
        val steps = 5
        for (arc in arcs) {
            for (k in 0 until steps) {
                val d0 = arc[0] + (arc[1] - arc[0]) * k / steps
                val d1 = arc[0] + (arc[1] - arc[0]) * (k + 1) / steps
                val p0 = ringPoint(a, d0)
                val p1 = ringPoint(a, d1)
                val p2 = ringPoint(c, d1)
                val p3 = ringPoint(c, d0)
                val mx = (p0[0] + p1[0]) * 0.5f
                val yc = (a.bottom + a.top) * 0.5f
                val my = (p0[1] + p1[1]) * 0.5f - yc
                val len = sqrt(mx * mx + my * my).coerceAtLeast(1e-4f)
                val nrm = floatArrayOf(mx / len, my / len, 0f)
                quadN(b, p0, p1, p2, p3, nrm, nrm, nrm, nrm, color, GlFormat.FLAG_CAR_PAINT)
            }
        }
    }

    /** 단면 [s] 의 [deg] 각도 지점 — 표면에서 1cm 정도 바깥으로 띄운 좌표. */
    private fun ringPoint(s: Sec, deg: Double): FloatArray {
        val a = Math.toRadians(deg)
        val yc = (s.bottom + s.top) * 0.5f
        val hh = (s.top - s.bottom) * 0.5f
        val e = 2f / s.round
        val x = s.halfWidth * signedPow(cos(a).toFloat(), e)
        val y = yc + hh * signedPow(sin(a).toFloat(), e)
        val kx = if (s.halfWidth > 1e-3f) 1f + 0.010f / s.halfWidth else 1f
        return floatArrayOf(x * kx, y + if (y > yc) 0.008f else -0.008f, s.z)
    }

    private fun loftNormal(
        grid: Array<Array<FloatArray>>,
        sections: List<Sec>,
        i: Int,
        j: Int,
        ring: Int,
    ): FloatArray {
        val n = grid.size
        val prevJ = (j - 1 + ring) % ring
        val nextJ = (j + 1) % ring
        val along = when {
            i == 0 -> sub(grid[1][j], grid[0][j])
            i == n - 1 -> sub(grid[i][j], grid[i - 1][j])
            else -> sub(grid[i + 1][j], grid[i - 1][j])
        }
        val around = sub(grid[i][nextJ], grid[i][prevJ])
        var nx = along[1] * around[2] - along[2] * around[1]
        var ny = along[2] * around[0] - along[0] * around[2]
        var nz = along[0] * around[1] - along[1] * around[0]
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-6f) return floatArrayOf(0f, 1f, 0f)
        nx /= len
        ny /= len
        nz /= len
        val s = sections[i]
        val cy = (s.bottom + s.top) * 0.5f
        val p = grid[i][j]
        // 단면 중심에서 바깥을 향하도록 부호를 맞춘다.
        if (p[0] * nx + (p[1] - cy) * ny < 0f) return floatArrayOf(-nx, -ny, -nz)
        return floatArrayOf(nx, ny, nz)
    }

    private fun capFan(b: MeshBuilder, pts: Array<FloatArray>, s: Sec, dir: Float, color: FloatArray, flag: Float) {
        val cy = (s.bottom + s.top) * 0.5f
        val center = floatArrayOf(0f, cy, s.z)
        for (j in pts.indices) {
            val j2 = (j + 1) % pts.size
            b.vertex(center[0], center[1], center[2], 0f, 0f, dir, color[0], color[1], color[2], flag)
            b.vertex(pts[j][0], pts[j][1], pts[j][2], 0f, 0f, dir, color[0], color[1], color[2], flag)
            b.vertex(pts[j2][0], pts[j2][1], pts[j2][2], 0f, 0f, dir, color[0], color[1], color[2], flag)
        }
    }

    private fun quadN(
        b: MeshBuilder,
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        n0: FloatArray, n1: FloatArray, n2: FloatArray, n3: FloatArray,
        color: FloatArray, flag: Float,
    ) {
        b.vertex(p0[0], p0[1], p0[2], n0[0], n0[1], n0[2], color[0], color[1], color[2], flag)
        b.vertex(p1[0], p1[1], p1[2], n1[0], n1[1], n1[2], color[0], color[1], color[2], flag)
        b.vertex(p2[0], p2[1], p2[2], n2[0], n2[1], n2[2], color[0], color[1], color[2], flag)
        b.vertex(p0[0], p0[1], p0[2], n0[0], n0[1], n0[2], color[0], color[1], color[2], flag)
        b.vertex(p2[0], p2[1], p2[2], n2[0], n2[1], n2[2], color[0], color[1], color[2], flag)
        b.vertex(p3[0], p3[1], p3[2], n3[0], n3[1], n3[2], color[0], color[1], color[2], flag)
    }

    /** 12각 원통 바퀴 + 림. cx 는 바퀴 중심 x, cz 는 앞뒤 위치. */
    private fun wheel(
        b: MeshBuilder,
        cx: Float,
        cz: Float,
        r: Float,
        halfW: Float,
        hub: FloatArray,
        /** 0 이면 매끈한 림 디스크, 5~6 이면 스포크가 드러난다(플레이어 차량). */
        spokes: Int = 0,
        /** 캘리퍼 색. null 이면 그리지 않는다. */
        caliper: FloatArray? = null,
        /** 바깥면 방향(+1 오른쪽, -1 왼쪽). */
        face: Int = 1,
    ) {
        val segs = 12
        val cy = r
        for (j in 0 until segs) {
            val a0 = 2.0 * PI * j / segs
            val a1 = 2.0 * PI * (j + 1) / segs
            val sy0 = sin(a0).toFloat()
            val cz0 = cos(a0).toFloat()
            val sy1 = sin(a1).toFloat()
            val cz1 = cos(a1).toFloat()
            val y0 = cy + sy0 * r
            val z0 = cz + cz0 * r
            val y1 = cy + sy1 * r
            val z1 = cz + cz1 * r
            // 트레드
            quadN(
                b,
                floatArrayOf(cx - halfW, y0, z0), floatArrayOf(cx - halfW, y1, z1),
                floatArrayOf(cx + halfW, y1, z1), floatArrayOf(cx + halfW, y0, z0),
                floatArrayOf(0f, sy0, cz0), floatArrayOf(0f, sy1, cz1),
                floatArrayOf(0f, sy1, cz1), floatArrayOf(0f, sy0, cz0),
                RUBBER, GlFormat.FLAG_RUBBER,
            )
            // 양쪽 사이드월(트레드 -> 림)
            val inner = r * 0.58f
            for (face in intArrayOf(-1, 1)) {
                val x = cx + face * halfW
                val nx = face.toFloat()
                quadN(
                    b,
                    floatArrayOf(x, cy + sy0 * inner, cz + cz0 * inner),
                    floatArrayOf(x, cy + sy0 * r, cz + cz0 * r),
                    floatArrayOf(x, cy + sy1 * r, cz + cz1 * r),
                    floatArrayOf(x, cy + sy1 * inner, cz + cz1 * inner),
                    floatArrayOf(nx, 0f, 0f), floatArrayOf(nx, 0f, 0f),
                    floatArrayOf(nx, 0f, 0f), floatArrayOf(nx, 0f, 0f),
                    RUBBER, GlFormat.FLAG_RUBBER,
                )
            }
        }
        // 림 디스크(바깥면)
        for (f in intArrayOf(-1, 1)) {
            val x = cx + f * (halfW - 0.005f)
            val nx = f.toFloat()
            val rimR = r * 0.58f
            for (j in 0 until segs) {
                val a0 = 2.0 * PI * j / segs
                val a1 = 2.0 * PI * (j + 1) / segs
                b.vertex(x, cy, cz, nx, 0f, 0f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_MATTE)
                b.vertex(x, cy + sin(a0).toFloat() * rimR, cz + cos(a0).toFloat() * rimR, nx, 0f, 0f, hub[0], hub[1], hub[2], GlFormat.FLAG_MATTE)
                b.vertex(x, cy + sin(a1).toFloat() * rimR, cz + cos(a1).toFloat() * rimR, nx, 0f, 0f, hub[0], hub[1], hub[2], GlFormat.FLAG_MATTE)
            }
            // v0.9.0 스포크(바깥면): 허브에서 림까지 뻗는 가는 살 — 유광 휠처럼 보인다.
            if (spokes > 0 && f == face) {
                val nxv = f.toFloat()
                for (k in 0 until spokes) {
                    val a = 2.0 * PI * k / spokes + 0.35
                    val a0 = a - 0.075
                    val a1 = a + 0.075
                    val r0 = r * 0.16f
                    val r1 = r * 0.55f
                    val p0 = floatArrayOf(x, cy + sin(a0).toFloat() * r0, cz + cos(a0).toFloat() * r0)
                    val p1 = floatArrayOf(x, cy + sin(a1).toFloat() * r0, cz + cos(a1).toFloat() * r0)
                    val p2 = floatArrayOf(x, cy + sin(a1).toFloat() * r1, cz + cos(a1).toFloat() * r1)
                    val p3 = floatArrayOf(x, cy + sin(a0).toFloat() * r1, cz + cos(a0).toFloat() * r1)
                    quadN(b, p0, p1, p2, p3, floatArrayOf(nxv, 0f, 0f), floatArrayOf(nxv, 0f, 0f), floatArrayOf(nxv, 0f, 0f), floatArrayOf(nxv, 0f, 0f), hub, GlFormat.FLAG_CAR_PAINT)
                }
                // 허브 캡
                b.box(x + nxv * 0.01f, cy, cz, 0.02f, r * 0.20f, r * 0.20f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_CAR_PAINT)
            }
        }
        // v0.9.0 브레이크 캘리퍼 — 림 뒤에서 살짝 보이는 색 블록
        if (caliper != null) {
            val x = cx + face * (halfW - 0.075f)
            b.box(x, cy + r * 0.14f, cz + r * 0.58f, 0.055f, r * 0.42f, r * 0.26f, caliper[0], caliper[1], caliper[2], GlFormat.FLAG_CAR_PAINT)
        }
    }

    /** 휠 하우스 그림자(바퀴 위 반원 아치). */
    private fun wheelArch(b: MeshBuilder, x: Float, cz: Float, r: Float, sx: Int = 1) {
        val segs = 8
        val outer = r * 1.26f
        val inner = r * 1.02f
        val cy = r
        for (k in 0 until segs) {
            val a0 = PI * (k.toDouble() / segs) * 0.92
            val a1 = PI * ((k + 1).toDouble() / segs) * 0.92
            val z0o = cz + cos(a0).toFloat() * outer
            val z1o = cz + cos(a1).toFloat() * outer
            val y0o = cy + sin(a0).toFloat() * outer
            val y1o = cy + sin(a1).toFloat() * outer
            val z0i = cz + cos(a0).toFloat() * inner
            val z1i = cz + cos(a1).toFloat() * inner
            val y0i = cy + sin(a0).toFloat() * inner
            val y1i = cy + sin(a1).toFloat() * inner
            quadN(
                b,
                floatArrayOf(x, y0o, z0o), floatArrayOf(x, y1o, z1o),
                floatArrayOf(x, y1i, z1i), floatArrayOf(x, y0i, z0i),
                floatArrayOf(sx.toFloat(), 0f, 0f), floatArrayOf(sx.toFloat(), 0f, 0f),
                floatArrayOf(sx.toFloat(), 0f, 0f), floatArrayOf(sx.toFloat(), 0f, 0f),
                floatArrayOf(0.02f, 0.022f, 0.026f), GlFormat.FLAG_RUBBER,
            )
        }
    }

    /** 범퍼(앞/뒤) + 스플리터/디퓨저. 차체 곡면 안쪽에 붙도록 배치한다. */
    private fun bumper(b: MeshBuilder, l: Float, w: Float, h: Float, front: Boolean, drop: Float = 0f) {
        val l2 = l * 0.5f
        val dir = if (front) 1f else -1f
        val z = dir * l2 * 0.82f
        val bw = w * (if (front) 0.88f else 0.90f)
        // 하단 밸런스(차체 아래로 살짝 나오는 검은 몰딩)
        b.box(0f, h * 0.115f - drop, z, bw, h * 0.11f, l * 0.13f, DARK[0] * 1.1f, DARK[1] * 1.1f, DARK[2] * 1.1f, GlFormat.FLAG_RUBBER)
        if (front) {
            // 스플리터 립
            b.box(0f, h * 0.055f - drop, z + l2 * 0.05f, bw * 0.96f, h * 0.035f, l * 0.16f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
        } else {
            // 리어 디퓨저 핀
            for (k in -1..1) {
                b.box(k * w * 0.22f, h * 0.085f - drop, z - l2 * 0.055f, w * 0.025f, h * 0.08f, l * 0.10f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
        }
    }

    /** 머플러. [twin] 이면 좌우 각 두 개(트윈 머플러)로 늘어난다. */
    private fun exhaust(b: MeshBuilder, hw: Float, l2: Float, h: Float, twin: Boolean = false) {
        val offsets = if (twin) floatArrayOf(0.44f, 0.70f) else floatArrayOf(0.58f)
        for (sx in intArrayOf(-1, 1)) {
            for (o in offsets) {
                val x = sx * hw * o
                val y = h * 0.13f
                tube(b, floatArrayOf(x, y, -l2 * 0.90f), floatArrayOf(x, y, -l2 * 1.03f), 0.055f, 0.062f, 8, CHROME, GlFormat.FLAG_MATTE)
                tube(b, floatArrayOf(x, y, -l2 * 1.00f), floatArrayOf(x, y, -l2 * 1.005f), 0.048f, 0.048f, 8, DARK, GlFormat.FLAG_RUBBER)
            }
        }
    }

    /** 차체 단면 사이의 폭을 선형 보간한다(램프·몰딩을 곡면에 붙이기 위해). */
    private fun widthAt(sections: List<Sec>, z: Float): Float {
        for (i in 0 until sections.size - 1) {
            val a = sections[i]
            val c = sections[i + 1]
            if (z in a.z..c.z && c.z > a.z) {
                val t = (z - a.z) / (c.z - a.z)
                return a.halfWidth + (c.halfWidth - a.halfWidth) * t
            }
        }
        return sections.minByOrNull { kotlin.math.abs(it.z - z) }?.halfWidth ?: 0f
    }

    /** 해당 z 에서 차체 상단(숄더) 높이. */
    private fun topAt(sections: List<Sec>, z: Float): Float {
        for (i in 0 until sections.size - 1) {
            val a = sections[i]
            val c = sections[i + 1]
            if (z in a.z..c.z && c.z > a.z) {
                val t = (z - a.z) / (c.z - a.z)
                return a.top + (c.top - a.top) * t
            }
        }
        return sections.minByOrNull { kotlin.math.abs(it.z - z) }?.top ?: 0f
    }

    /** 곡면에 붙는 헤드램프: 해당 z 의 차체 숄더 바로 아래에 얇은 램프 바를 넣는다. */
    private fun headlamp(b: MeshBuilder, sx: Int, hw: Float, l2: Float, body: List<Sec>) {
        val z = l2 * 0.90f
        val localW = widthAt(body, z)
        val top = topAt(body, z)
        b.box(sx * localW * 0.60f, top - 0.085f, z, localW * 0.56f, 0.075f, 0.09f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
        b.box(sx * localW * 0.58f, top - 0.155f, z + l2 * 0.012f, localW * 0.36f, 0.030f, 0.07f, 1.0f, 0.92f, 0.74f, GlFormat.FLAG_EMISSIVE)
    }

    private fun taillamp(b: MeshBuilder, sx: Int, hw: Float, l2: Float, body: List<Sec>) {
        val z = -l2 * 0.90f
        val localW = widthAt(body, z)
        val top = topAt(body, z)
        b.box(sx * localW * 0.60f, top - 0.090f, z, localW * 0.52f, 0.080f, 0.08f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
    }

    /** 입체 사이드 미러(스토크·하우징·거울면·방향지시등). */
    private fun mirror(b: MeshBuilder, sx: Int, hw: Float, l2: Float, belt: Float, color: FloatArray, indicator: Boolean = false) {
        val z = l2 * 0.40f
        // 도어 숄더에서 창틀 쪽으로 뻗는 짧은 스토크
        tube(
            b,
            floatArrayOf(sx * (hw * 0.90f), belt * 0.95f, z),
            floatArrayOf(sx * (hw + 0.005f), belt * 1.02f, z - 0.02f),
            0.040f, 0.030f, 6, TRIM, GlFormat.FLAG_RUBBER,
        )
        // 미러 하우징 — 창틀 바로 밖, 도어 숄더에 붙어 보이게.
        b.box(sx * (hw + 0.010f), belt * 1.02f, z - 0.01f, 0.10f, 0.09f, 0.19f, color[0], color[1], color[2], GlFormat.FLAG_CAR_PAINT)
        b.box(sx * (hw + 0.048f), belt * 1.02f, z - 0.06f, 0.03f, 0.07f, 0.10f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        // 아래쪽 크롬 몰딩 + 방향지시등 띠(플레이어 차량)
        b.box(sx * (hw + 0.010f), belt * 0.97f, z - 0.01f, 0.09f, 0.014f, 0.16f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
        if (indicator) {
            b.box(sx * (hw + 0.062f), belt * 1.02f, z - 0.075f, 0.012f, 0.035f, 0.045f, 1.0f, 0.72f, 0.18f, GlFormat.FLAG_EMISSIVE)
        }
    }

    // ================================================================ 디테일(부품)

    /**
     * v0.9.0: 도어 컷라인·손잡이·사이드 몰딩·트렁크 컷라인.
     * 곡면 위에 2cm 두께로 얇게 붙여, 멀리서도 차체가 한 덩어리 금속으로만 보이지 않게 한다.
     */
    private fun bodyDetails(
        b: MeshBuilder,
        body: List<Sec>,
        hw: Float,
        l2: Float,
        belt: Float,
        h: Float,
        l: Float,
        color: FloatArray,
        roofTop: Float,
    ) {
        val seam = floatArrayOf(0.035f, 0.038f, 0.045f)
        for (sx in intArrayOf(-1, 1)) {
            // 앞/뒤 도어 컷라인
            for (z in floatArrayOf(l2 * 0.20f, -l2 * 0.14f)) {
                val surf = widthAt(body, z)
                b.box(sx * surf, belt * 0.55f, z, 0.022f, belt * 0.66f, 0.03f, seam[0], seam[1], seam[2], GlFormat.FLAG_MATTE)
            }
            // 도어 손잡이(크롬)
            for (z in floatArrayOf(l2 * 0.04f, -l2 * 0.28f)) {
                val surf = widthAt(body, z)
                b.box(sx * (surf + 0.014f), belt * 0.80f, z, 0.026f, 0.042f, 0.22f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_CAR_PAINT)
            }
            // 사이드 몰딩(허리 아래 크롬 띠)
            b.box(sx * (hw - 0.004f), h * 0.24f, 0f, 0.03f, 0.03f, l * 0.52f, CHROME[0] * 0.7f, CHROME[1] * 0.7f, CHROME[2] * 0.7f, GlFormat.FLAG_CAR_PAINT)
            // 연료 캡
            b.box(sx * (widthAt(body, -l2 * 0.30f) + 0.006f), belt * 0.66f, -l2 * 0.34f, 0.018f, 0.10f, 0.10f, CHROME[0] * 0.8f, CHROME[1] * 0.8f, CHROME[2] * 0.8f, GlFormat.FLAG_CAR_PAINT)
        }
        // 트렁크/후드 컷라인(윗면)
        for (z in floatArrayOf(-l2 * 0.60f, l2 * 0.30f)) {
            val y = topAt(body, z) + 0.006f
            b.box(0f, y, z, widthAt(body, z) * 1.1f, 0.012f, 0.02f, seam[0], seam[1], seam[2], GlFormat.FLAG_MATTE)
        }
        // (v0.9.5: 지붕 레일은 지붕 위치를 아는 buildPlayer 에서 그린다 — 픽업처럼 지붕이
        //  차체 가운데에 없는 차종에서 공중에 떠 보이지 않게)
    }

    /** v0.9.0: 앞 그릴(슬랫)·하단 인테이크·안개등·램프 하우징. */
    private fun frontEndDetail(b: MeshBuilder, w: Float, h: Float, l2: Float, belt: Float, hw: Float) {
        val faceZ = l2 * 0.985f
        // 램프 하우징(검은 베젤) — 발광 램프 바 뒤에 깔려 램프가 떠 보이지 않는다.
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.60f, belt * 0.90f, faceZ - 0.01f, w * 0.34f, 0.11f, 0.05f, 0.03f, 0.035f, 0.045f, GlFormat.FLAG_MATTE)
        }
        // 중앙 그릴(검은 그물 + 크롬 슬랫 4줄)
        b.box(0f, belt * 0.52f, faceZ, w * 0.46f, belt * 0.20f, 0.05f, 0.025f, 0.03f, 0.038f, GlFormat.FLAG_RUBBER)
        for (k in 0..3) {
            b.box(0f, belt * (0.44f + 0.052f * k), faceZ + 0.012f, w * 0.44f, 0.014f, 0.03f, CHROME[0], CHROME[1], CHROME[2], GlFormat.FLAG_CAR_PAINT)
        }
        // 하단 인테이크 + 안개등
        b.box(0f, h * 0.19f, faceZ, w * 0.66f, h * 0.07f, 0.05f, 0.03f, 0.033f, 0.04f, GlFormat.FLAG_RUBBER)
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * w * 0.34f, h * 0.20f, faceZ + 0.01f, 0.16f, 0.06f, 0.035f, HEADLIGHT[0] * 0.8f, HEADLIGHT[1] * 0.8f, HEADLIGHT[2] * 0.8f, GlFormat.FLAG_EMISSIVE)
        }
        // 번호판 자리
        b.box(0f, h * 0.24f, faceZ + 0.02f, 0.46f, 0.12f, 0.03f, 0.86f, 0.86f, 0.80f, GlFormat.FLAG_EMISSIVE)
    }

    /** v0.9.0: 뒤 디퓨저 핀·테일 램프 하우징·번호판 하우징. */
    private fun rearEndDetail(b: MeshBuilder, w: Float, h: Float, l2: Float, belt: Float, hw: Float, drop: Float) {
        val faceZ = -l2 * 0.985f
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * hw * 0.60f, belt * 0.90f, faceZ + 0.01f, w * 0.32f, 0.10f, 0.04f, 0.03f, 0.035f, 0.045f, GlFormat.FLAG_MATTE)
        }
        // 디퓨저(검은 판 + 세로 핀 4개)
        b.box(0f, h * 0.075f - drop, faceZ + 0.06f, w * 0.80f, 0.035f, 0.20f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
        for (k in -2..2) {
            b.box(k * w * 0.14f, h * 0.075f - drop, faceZ + 0.06f, 0.022f, 0.075f, 0.18f, DARK[0] * 0.8f, DARK[1] * 0.8f, DARK[2] * 0.8f, GlFormat.FLAG_RUBBER)
        }
        // 번호판 하우징
        b.box(0f, h * 0.26f, faceZ + 0.01f, 0.52f, 0.16f, 0.03f, 0.06f, 0.065f, 0.075f, GlFormat.FLAG_RUBBER)
    }

    /** 튜브(기둥·암·머플러). p0 -> p1 방향으로 원기둥을 만든다. */
    private fun tube(
        b: MeshBuilder,
        p0: FloatArray, p1: FloatArray,
        r0: Float, r1: Float,
        segs: Int,
        color: FloatArray,
        flag: Float,
    ) {
        val ax = p1[0] - p0[0]
        val ay = p1[1] - p0[1]
        val az = p1[2] - p0[2]
        val len = sqrt(ax * ax + ay * ay + az * az)
        if (len < 1e-5f) return
        val tx = ax / len
        val ty = ay / len
        val tz = az / len
        // 축에 수직인 두 기저 벡터
        val refX: Float
        val refY: Float
        val refZ: Float
        if (abs(ty) < 0.9f) {
            refX = 0f; refY = 1f; refZ = 0f
        } else {
            refX = 1f; refY = 0f; refZ = 0f
        }
        var ux = ty * refZ - tz * refY
        var uy = tz * refX - tx * refZ
        var uz = tx * refY - ty * refX
        val ul = sqrt(ux * ux + uy * uy + uz * uz)
        ux /= ul; uy /= ul; uz /= ul
        val vx = ty * uz - tz * uy
        val vy = tz * ux - tx * uz
        val vz = tx * uy - ty * ux

        for (j in 0 until segs) {
            val a0 = 2.0 * PI * j / segs
            val a1 = 2.0 * PI * (j + 1) / segs
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            val n0 = floatArrayOf(ux * c0 + vx * s0, uy * c0 + vy * s0, uz * c0 + vz * s0)
            val n1 = floatArrayOf(ux * c1 + vx * s1, uy * c1 + vy * s1, uz * c1 + vz * s1)
            val q0 = floatArrayOf(p0[0] + n0[0] * r0, p0[1] + n0[1] * r0, p0[2] + n0[2] * r0)
            val q1 = floatArrayOf(p0[0] + n1[0] * r0, p0[1] + n1[1] * r0, p0[2] + n1[2] * r0)
            val q2 = floatArrayOf(p1[0] + n1[0] * r1, p1[1] + n1[1] * r1, p1[2] + n1[2] * r1)
            val q3 = floatArrayOf(p1[0] + n0[0] * r1, p1[1] + n0[1] * r1, p1[2] + n0[2] * r1)
            quadN(b, q0, q1, q2, q3, n0, n1, n1, n0, color, flag)
        }
    }

    /** 둥근 모서리의 평평한 판(지붕·스포일러). */
    private fun roundedSlab(
        b: MeshBuilder,
        cx: Float, cy: Float, cz: Float,
        halfW: Float, halfL: Float,
        round: Float,
        thickness: Float,
        color: FloatArray,
        flag: Float,
    ) {
        val ring = 16
        val e = 2f / round
        val top = cy + thickness * 0.5f
        val bottom = cy - thickness * 0.5f
        val xz = Array(ring) { j ->
            val a = 2.0 * PI * j / ring
            floatArrayOf(cx + halfW * signedPow(cos(a).toFloat(), e), cz + halfL * signedPow(sin(a).toFloat(), e))
        }
        for (j in 0 until ring) {
            val j2 = (j + 1) % ring
            // 윗면
            b.vertex(cx, top, cz, 0f, 1f, 0f, color[0], color[1], color[2], flag)
            b.vertex(xz[j][0], top, xz[j][1], 0f, 1f, 0f, color[0], color[1], color[2], flag)
            b.vertex(xz[j2][0], top, xz[j2][1], 0f, 1f, 0f, color[0], color[1], color[2], flag)
            // 아랫면
            b.vertex(cx, bottom, cz, 0f, -1f, 0f, color[0], color[1], color[2], flag)
            b.vertex(xz[j2][0], bottom, xz[j2][1], 0f, -1f, 0f, color[0], color[1], color[2], flag)
            b.vertex(xz[j][0], bottom, xz[j][1], 0f, -1f, 0f, color[0], color[1], color[2], flag)
            // 옆면
            val nx = (xz[j][0] - cx)
            val nz = (xz[j][1] - cz)
            val nl = sqrt(nx * nx + nz * nz).coerceAtLeast(1e-4f)
            quadN(
                b,
                floatArrayOf(xz[j][0], bottom, xz[j][1]), floatArrayOf(xz[j2][0], bottom, xz[j2][1]),
                floatArrayOf(xz[j2][0], top, xz[j2][1]), floatArrayOf(xz[j][0], top, xz[j][1]),
                floatArrayOf(nx / nl, 0f, nz / nl), floatArrayOf(nx / nl, 0f, nz / nl),
                floatArrayOf(nx / nl, 0f, nz / nl), floatArrayOf(nx / nl, 0f, nz / nl),
                color, flag,
            )
        }
    }

    /** 앞유리: 아래(y0,z0)에서 위(y1,z1)로 기운 유리 판. */
    private fun windshield(b: MeshBuilder, z0: Float, y0: Float, z1: Float, y1: Float, halfW: Float) {
        val nz = (z1 - z0)
        val ny = (y1 - y0)
        val nl = sqrt(nz * nz + ny * ny).coerceAtLeast(1e-5f)
        val nx = 0f
        // 법선: 판의 앞쪽(위로 기운 만큼)
        val nxv = ny / nl
        val nyv = -nz / nl
        val nzv = 0f
        val p0 = floatArrayOf(-halfW, y0, z0)
        val p1 = floatArrayOf(halfW, y0, z0)
        val p2 = floatArrayOf(halfW, y1, z1)
        val p3 = floatArrayOf(-halfW, y1, z1)
        val n = floatArrayOf(nx + nxv, nyv, nzv)
        quadN(b, p0, p1, p2, p3, n, n, n, n, GLASS, GlFormat.FLAG_GLASS)
    }

    // ================================================================ 수학

    private fun signedPow(v: Float, e: Float): Float =
        if (v < 0f) -((-v).pow(e)) else v.pow(e)

    private fun sub(a: FloatArray, c: FloatArray): FloatArray =
        floatArrayOf(a[0] - c[0], a[1] - c[1], a[2] - c[2])
}
