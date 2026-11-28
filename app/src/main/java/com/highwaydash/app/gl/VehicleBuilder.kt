package com.highwaydash.app.gl

import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TrafficKind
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
        TrafficKind.SUV -> 1.72
        TrafficKind.VAN -> 2.05
        TrafficKind.TRUCK -> 2.75
        TrafficKind.BUS -> 3.15
    }

    // ================================================================ 교통 차량

    /** 교통 차량 메시 하나. */
    fun buildTraffic(kind: TrafficKind, colorSeed: Int): GlMesh {
        val b = MeshBuilder(12_000)
        val color = trafficColors[((colorSeed % trafficColors.size) + trafficColors.size) % trafficColors.size]
        val l = kind.lengthM.toFloat()
        val w = kind.widthM.toFloat()
        val h = trafficHeight(kind).toFloat()

        when (kind) {
            TrafficKind.SEDAN -> buildCar(b, l, w, h, color, wheelR = 0.32f, beltRatio = 0.60f,
                cabinFront = 0.30f, cabinRear = 0.70f, cabinNarrow = 0.83f)
            TrafficKind.SUV -> buildCar(b, l, w, h, color, wheelR = 0.38f, beltRatio = 0.56f,
                cabinFront = 0.32f, cabinRear = 0.80f, cabinNarrow = 0.88f)
            TrafficKind.VAN -> buildVan(b, l, w, h, color)
            TrafficKind.TRUCK -> buildTruck(b, l, w, h, color)
            TrafficKind.BUS -> buildBus(b, l, w, h, color)
        }
        return GlMesh(b.build())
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
        loft(b, cabin, RING, GLASS, GlFormat.FLAG_GLASS)

        // ---- 지붕 판(도장색) — 유리 캐빈 위를 덮어 실제 차처럼 보이게 한다.
        roofPanel(b, cr, cf, span, hw * cabinNarrow, roof, color)

        // ---- 휀더 아치(휠 하우스 그림자) + 바퀴
        val axle = l2 * 0.62f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, wheelR)
                wheel(b, sx * (hw - 0.055f), cz, wheelR, 0.115f, CHROME)
            }
            // 실 하단 몰딩
            b.box(sx * (hw - 0.01f), h * 0.13f, 0f, 0.05f, h * 0.07f, l * 0.52f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
        }

        // ---- 범퍼·디퓨저·머플러
        bumper(b, l, w, h, front = true)
        bumper(b, l, w, h, front = false)
        exhaust(b, hw, l2, h)

        // ---- 램프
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
                wheelArch(b, sx * (hw + 0.004f), cz, 0.37f)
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
            wheelArch(b, sx * (hw + 0.004f), frontZ, 0.50f)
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
                wheelArch(b, sx * (hw + 0.004f), cz, 0.52f)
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

    /** 플레이어 차량 메시. 차고 외관 설정이 반영된다. */
    fun buildPlayer(car: CarSpec, paint: PaintSpec): GlMesh {
        val color = floatArrayOf(paint.bodyColor.red, paint.bodyColor.green, paint.bodyColor.blue)
        val accent = floatArrayOf(car.accentColor.red, car.accentColor.green, car.accentColor.blue)
        val l = car.lengthM.toFloat()
        val w = car.widthM.toFloat()
        val h = when (car.body) {
            BodyStyle.HATCH -> 1.46f
            BodyStyle.COUPE -> 1.28f
            BodyStyle.SUV -> 1.74f
            BodyStyle.MUSCLE -> 1.34f
        }
        val wheelR = if (car.body == BodyStyle.SUV) 0.39f else 0.335f
        val belt = h * when (car.body) {
            BodyStyle.SUV -> 0.56f
            BodyStyle.COUPE -> 0.62f
            else -> 0.59f
        }
        val l2 = l * 0.5f
        val hw = w * 0.5f
        val b = MeshBuilder(16_000)

        val body = listOf(
            Sec(-l2, hw * 0.64f, h * 0.30f, belt * 0.76f, 2.2f),
            Sec(-l2 * 0.93f, hw * 0.91f, h * 0.15f, belt * 0.94f, 2.9f),
            Sec(-l2 * 0.80f, hw * 0.99f, h * 0.11f, belt * 1.01f, 3.2f),
            Sec(-l2 * 0.45f, hw, h * 0.10f, belt * 1.03f, 3.4f),
            Sec(0f, hw, h * 0.10f, belt, 3.4f),
            Sec(l2 * 0.45f, hw, h * 0.10f, belt * 0.96f, 3.4f),
            Sec(l2 * 0.80f, hw * 0.99f, h * 0.11f, belt * 0.88f, 3.0f),
            Sec(l2 * 0.93f, hw * 0.91f, h * 0.15f, belt * 0.78f, 2.6f),
            Sec(l2, hw * 0.64f, h * 0.26f, belt * 0.62f, 2.2f),
        )
        loft(b, body, RING, color, GlFormat.FLAG_CAR_PAINT)

        val cabinFront = l2 * if (car.body == BodyStyle.HATCH) 0.30f else 0.34f
        val cabinRear = -l2 * if (car.body == BodyStyle.SUV) 0.80f else 0.68f
        val span = cabinFront - cabinRear
        val narrow = if (car.body == BodyStyle.SUV) 0.87f else 0.82f
        val cabin = listOf(
            Sec(cabinRear, hw * 0.56f, belt * 0.92f, belt * 1.03f, 2.4f),
            Sec(cabinRear + span * 0.08f, hw * 0.78f, belt * 0.94f, belt * 1.20f, 2.8f),
            Sec(cabinRear + span * 0.24f, hw * narrow, belt * 0.95f, h * 0.955f, 3.0f),
            Sec(cabinRear + span * 0.50f, hw * narrow, belt * 0.95f, h * 0.985f, 3.2f),
            Sec(cabinRear + span * 0.74f, hw * (narrow - 0.05f), belt * 0.95f, h * 0.94f, 3.0f),
            Sec(cabinRear + span * 0.90f, hw * 0.72f, belt * 0.94f, belt * 1.15f, 2.6f),
            Sec(cabinFront, hw * 0.58f, belt * 0.92f, belt * 1.01f, 2.4f),
        )
        loft(b, cabin, RING, GLASS, GlFormat.FLAG_GLASS)
        roofPanel(b, cabinRear, cabinFront, span, hw * narrow, h, color)

        // 바퀴 + 아치
        val hub = when (paint.wheels) {
            WheelStyle.SPORT -> floatArrayOf(0.74f, 0.77f, 0.82f)
            WheelStyle.MESH -> floatArrayOf(0.30f, 0.32f, 0.36f)
            WheelStyle.DEEP_DISH -> floatArrayOf(0.86f, 0.72f, 0.34f)
        }
        val axle = l2 * 0.63f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                val cz = sz * axle
                wheelArch(b, sx * (hw + 0.004f), cz, wheelR)
                wheel(b, sx * (hw - 0.055f), cz, wheelR, 0.12f, hub)
                b.box(sx * (hw - 0.008f), h * 0.13f, 0f, 0.05f, h * 0.07f, l * 0.5f, TRIM[0], TRIM[1], TRIM[2], GlFormat.FLAG_RUBBER)
            }
        }

        bumper(b, l, w, h, front = true)
        bumper(b, l, w, h, front = false)
        exhaust(b, hw, l2, h)
        for (sx in intArrayOf(-1, 1)) {
            headlamp(b, sx, hw, l2, body)
            taillamp(b, sx, hw, l2, body)
            mirror(b, sx, hw, l2, belt, color)
        }
        // 얇은 풀폭 테일 라이트 바 (현대차 느낌)
        b.box(0f, belt * 0.84f, -l2 * 0.925f, w * 0.46f, 0.035f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)

        // ---- 데칼
        when (paint.decal) {
            Decal.NONE -> Unit
            Decal.DOUBLE_STRIPE -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * 0.17f, h * 0.998f, -l2 * 0.12f, 0.10f, 0.02f, l * 0.24f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                    b.box(sx * 0.17f, belt * 1.02f, l2 * 0.42f, 0.10f, 0.02f, l * 0.26f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
            Decal.SIDE_FLAME -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * (hw + 0.006f), belt * 0.72f, l2 * 0.16f, 0.014f, 0.14f, l * 0.46f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                    b.box(sx * (hw + 0.006f), belt * 0.46f, l2 * 0.30f, 0.014f, 0.06f, l * 0.28f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
            Decal.CHECKER -> {
                val n = 6
                val cellW = ((w * 0.8f) / n)
                for (i in 0 until n) {
                    for (k in 0..1) {
                        if ((i + k) % 2 != 0) continue
                        b.box(
                            -w * 0.4f + cellW * (i + 0.5f), h * 1.0f,
                            -l2 * 0.16f + l * 0.12f * k,
                            cellW, 0.02f, l * 0.11f, 0.95f, 0.95f, 0.95f, GlFormat.FLAG_CAR_PAINT,
                        )
                    }
                }
            }
        }

        // ---- 스포일러
        val trunkZ = -l2 * 0.94f
        when (paint.spoiler) {
            Spoiler.NONE -> Unit
            Spoiler.GT_WING -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.55f, belt * 1.02f + 0.18f, trunkZ, 0.07f, 0.36f, 0.09f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
                }
                roundedSlab(b, 0f, belt * 1.02f + 0.38f, trunkZ, hw * 0.92f, 0.20f, 3.0f, 0.06f, accent, GlFormat.FLAG_CAR_PAINT)
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * hw * 0.90f, belt * 1.02f + 0.30f, trunkZ, 0.04f, 0.20f, 0.30f, accent[0], accent[1], accent[2], GlFormat.FLAG_CAR_PAINT)
                }
            }
            Spoiler.DUCKTAIL -> {
                roundedSlab(b, 0f, belt * 1.06f, trunkZ, hw * 0.90f, 0.16f, 3.2f, 0.05f, accent, GlFormat.FLAG_CAR_PAINT)
            }
        }
        // 번호판
        b.box(0f, h * 0.26f, -l2 * 0.94f, 0.46f, 0.12f, 0.05f, 0.92f, 0.92f, 0.86f, GlFormat.FLAG_EMISSIVE)
        return GlMesh(b.build())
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
     * 지붕 판(도장색). 캐빈 유리 곡면의 위쪽을 덮는 얕은 돔이라
     * 가장자리가 유리 속으로 묻혀 따로 떠 보이지 않는다.
     */
    private fun roofPanel(
        b: MeshBuilder,
        cabinRear: Float,
        cabinFront: Float,
        span: Float,
        halfW: Float,
        roof: Float,
        color: FloatArray,
    ) {
        val sections = listOf(
            Sec(cabinRear + span * 0.14f, halfW * 0.62f, roof * 0.84f, roof * 0.94f, 2.6f),
            Sec(cabinRear + span * 0.30f, halfW * 0.90f, roof * 0.84f, roof * 0.995f, 3.0f),
            Sec(cabinRear + span * 0.52f, halfW * 0.92f, roof * 0.84f, roof * 1.005f, 3.2f),
            Sec(cabinFront - span * 0.26f, halfW * 0.86f, roof * 0.84f, roof * 0.975f, 3.0f),
        )
        loft(b, sections, 14, color, GlFormat.FLAG_CAR_PAINT)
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
    private fun wheel(b: MeshBuilder, cx: Float, cz: Float, r: Float, halfW: Float, hub: FloatArray) {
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
        for (face in intArrayOf(-1, 1)) {
            val x = cx + face * (halfW - 0.005f)
            val nx = face.toFloat()
            val rimR = r * 0.58f
            for (j in 0 until segs) {
                val a0 = 2.0 * PI * j / segs
                val a1 = 2.0 * PI * (j + 1) / segs
                b.vertex(x, cy, cz, nx, 0f, 0f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_MATTE)
                b.vertex(x, cy + sin(a0).toFloat() * rimR, cz + cos(a0).toFloat() * rimR, nx, 0f, 0f, hub[0], hub[1], hub[2], GlFormat.FLAG_MATTE)
                b.vertex(x, cy + sin(a1).toFloat() * rimR, cz + cos(a1).toFloat() * rimR, nx, 0f, 0f, hub[0], hub[1], hub[2], GlFormat.FLAG_MATTE)
            }
        }
    }

    /** 휠 하우스 그림자(바퀴 위 반원 아치). */
    private fun wheelArch(b: MeshBuilder, x: Float, cz: Float, r: Float) {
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
                floatArrayOf(1f, 0f, 0f), floatArrayOf(1f, 0f, 0f),
                floatArrayOf(1f, 0f, 0f), floatArrayOf(1f, 0f, 0f),
                floatArrayOf(0.02f, 0.022f, 0.026f), GlFormat.FLAG_RUBBER,
            )
        }
    }

    /** 범퍼(앞/뒤) + 스플리터/디퓨저. 차체 곡면 안쪽에 붙도록 배치한다. */
    private fun bumper(b: MeshBuilder, l: Float, w: Float, h: Float, front: Boolean) {
        val l2 = l * 0.5f
        val dir = if (front) 1f else -1f
        val z = dir * l2 * 0.82f
        val bw = w * (if (front) 0.88f else 0.90f)
        // 하단 밸런스(차체 아래로 살짝 나오는 검은 몰딩)
        b.box(0f, h * 0.115f, z, bw, h * 0.11f, l * 0.13f, DARK[0] * 1.1f, DARK[1] * 1.1f, DARK[2] * 1.1f, GlFormat.FLAG_RUBBER)
        if (front) {
            // 스플리터 립
            b.box(0f, h * 0.055f, z + l2 * 0.05f, bw * 0.96f, h * 0.035f, l * 0.16f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
        } else {
            // 리어 디퓨저 핀
            for (k in -1..1) {
                b.box(k * w * 0.22f, h * 0.085f, z - l2 * 0.055f, w * 0.025f, h * 0.08f, l * 0.10f, DARK[0], DARK[1], DARK[2], GlFormat.FLAG_RUBBER)
            }
        }
    }

    /** 듀얼 머플러(좌우 한 쌍). */
    private fun exhaust(b: MeshBuilder, hw: Float, l2: Float, h: Float) {
        for (sx in intArrayOf(-1, 1)) {
            val x = sx * hw * 0.58f
            val y = h * 0.13f
            tube(b, floatArrayOf(x, y, -l2 * 0.90f), floatArrayOf(x, y, -l2 * 1.03f), 0.055f, 0.062f, 8, CHROME, GlFormat.FLAG_MATTE)
            tube(b, floatArrayOf(x, y, -l2 * 1.00f), floatArrayOf(x, y, -l2 * 1.005f), 0.048f, 0.048f, 8, DARK, GlFormat.FLAG_RUBBER)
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

    /** 입체 사이드 미러. */
    private fun mirror(b: MeshBuilder, sx: Int, hw: Float, l2: Float, belt: Float, color: FloatArray) {
        val z = l2 * 0.40f
        // 도어 숄더에서 창틀 쪽으로 뻗는 짧은 스토크
        tube(
            b,
            floatArrayOf(sx * (hw * 0.94f), belt * 1.00f, z),
            floatArrayOf(sx * (hw + 0.07f), belt * 1.06f, z - 0.02f),
            0.032f, 0.025f, 6, TRIM, GlFormat.FLAG_RUBBER,
        )
        // 미러 하우징.
        b.box(sx * (hw + 0.08f), belt * 1.06f, z - 0.01f, 0.11f, 0.09f, 0.19f, color[0], color[1], color[2], GlFormat.FLAG_CAR_PAINT)
        b.box(sx * (hw + 0.115f), belt * 1.06f, z - 0.06f, 0.03f, 0.07f, 0.10f, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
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
