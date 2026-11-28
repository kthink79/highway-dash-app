package com.highwaydash.app.gl

import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.WheelStyle

/**
 * 차량 3D 메시. 로컬 좌표는 +Z가 앞, +X가 오른쪽, +Y가 위이고 바닥이 y=0이다.
 *
 * 차체·루프·유리·바퀴·헤드라이트·브레이크등을 상자와 사각형으로 조합한다.
 * 플레이어 차량은 차고에서 고른 바디 컬러·데칼·스포일러·휠·번호판이 그대로 반영된다.
 */
object VehicleBuilder {

    private val GLASS = floatArrayOf(0.10f, 0.14f, 0.19f)
    private val RUBBER = floatArrayOf(0.045f, 0.045f, 0.05f)
    private val DARK = floatArrayOf(0.09f, 0.10f, 0.12f)
    private val HEADLIGHT = floatArrayOf(1.0f, 0.95f, 0.78f)
    private val TAILLIGHT = floatArrayOf(1.0f, 0.16f, 0.12f)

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

    /** 교통 차량 메시 하나. */
    fun buildTraffic(kind: TrafficKind, colorSeed: Int): GlMesh {
        val b = MeshBuilder(4096)
        val color = trafficColors[((colorSeed % trafficColors.size) + trafficColors.size) % trafficColors.size]
        val l = kind.lengthM
        val w = kind.widthM
        val h = trafficHeight(kind)

        when (kind) {
            TrafficKind.TRUCK -> {
                // 캡 + 적재함
                b.box(0f, 1.05f, (l / 2 - 1.25).toFloat(), w.toFloat(), 2.1f, 2.5f, color[0], color[1], color[2])
                b.box(0f, 0.75f, (l / 2 - 1.2).toFloat(), (w - 0.1).toFloat(), 0.55f, 2.3f, DARK[0], DARK[1], DARK[2])
                b.box(0f, 1.4f, (-l / 2 + l * 0.28).toFloat(), w.toFloat(), 2.8f, (l * 0.62).toFloat(), 0.62f, 0.63f, 0.66f)
                b.box(0f, 0.32f, 0f, w.toFloat(), 0.62f, l.toFloat(), DARK[0], DARK[1], DARK[2])
                // 유리
                glassBand(b, 0f, 1.75f, (l / 2 - 1.25).toFloat(), (w + 0.02).toFloat(), 0.55f, 2.2f)
            }
            TrafficKind.BUS -> {
                b.box(0f, h.toFloat() / 2f + 0.25f, 0f, w.toFloat(), (h - 0.5).toFloat(), l.toFloat(), color[0], color[1], color[2])
                b.box(0f, 0.3f, 0f, (w + 0.04).toFloat(), 0.6f, l.toFloat(), DARK[0], DARK[1], DARK[2])
                glassBand(b, 0f, h.toFloat() * 0.68f, 0f, (w + 0.03).toFloat(), 0.75f, (l * 0.92).toFloat())
            }
            else -> {
                // 승용·SUV·밴: 차체 + 캐빈
                val bodyTop = (h * 0.52).toFloat()
                b.box(0f, bodyTop * 0.6f, 0f, w.toFloat(), (bodyTop * 1.1f), l.toFloat(), color[0], color[1], color[2])
                val cabinL = (l * if (kind == TrafficKind.VAN) 0.72 else 0.52).toFloat()
                val cabinH = (h - bodyTop * 1.15f).coerceAtLeast(0.35).toFloat()
                b.box(0f, bodyTop * 1.1f + cabinH / 2f, (if (kind == TrafficKind.SEDAN) -0.15f else 0f), (w * 0.9).toFloat(), cabinH, cabinL, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
                b.box(0f, bodyTop * 1.1f + cabinH - 0.04f, (if (kind == TrafficKind.SEDAN) -0.15f else 0f), (w * 0.86).toFloat(), 0.08f, cabinL * 0.92f, color[0], color[1], color[2])
                b.box(0f, 0.28f, 0f, (w - 0.06).toFloat(), 0.56f, l.toFloat(), DARK[0], DARK[1], DARK[2])
            }
        }
        // 바퀴 4개
        val wheelR = if (kind == TrafficKind.BUS || kind == TrafficKind.TRUCK) 0.5f else 0.34f
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                b.box(
                    sx * (w / 2 - 0.10).toFloat(), wheelR, sz * (l * 0.32).toFloat(),
                    0.24f, wheelR * 2f, wheelR * 2f, RUBBER[0], RUBBER[1], RUBBER[2],
                )
            }
        }
        // 헤드라이트 / 브레이크등
        val front = (l / 2 + 0.01).toFloat()
        val rear = (-l / 2 - 0.01).toFloat()
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * (w / 2 - 0.32).toFloat(), 0.72f, front, 0.34f, 0.16f, 0.06f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
            b.box(sx * (w / 2 - 0.30).toFloat(), 0.75f, rear, 0.30f, 0.14f, 0.06f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
        return GlMesh(b.build())
    }

    /** 플레이어 차량 메시. 차고 외관 설정이 반영된다. */
    fun buildPlayer(car: CarSpec, paint: PaintSpec): GlMesh {
        val body = floatArrayOf(paint.bodyColor.red, paint.bodyColor.green, paint.bodyColor.blue)
        val accent = floatArrayOf(car.accentColor.red, car.accentColor.green, car.accentColor.blue)
        val l = car.lengthM
        val w = car.widthM
        val h = when (car.body) {
            com.highwaydash.app.game.BodyStyle.HATCH -> 1.48
            com.highwaydash.app.game.BodyStyle.COUPE -> 1.30
            com.highwaydash.app.game.BodyStyle.SUV -> 1.76
            com.highwaydash.app.game.BodyStyle.MUSCLE -> 1.36
        }
        val b = MeshBuilder(8192)
        val bodyTop = (h * 0.50).toFloat()
        // 하부 차체
        b.box(0f, bodyTop * 0.62f, 0f, w.toFloat(), bodyTop * 1.16f, l.toFloat(), body[0], body[1], body[2])
        // 앞/뒤 범퍼
        b.box(0f, 0.34f, (l / 2 - 0.12).toFloat(), (w - 0.04).toFloat(), 0.34f, 0.3f, DARK[0], DARK[1], DARK[2])
        b.box(0f, 0.34f, (-l / 2 + 0.12).toFloat(), (w - 0.04).toFloat(), 0.34f, 0.3f, DARK[0], DARK[1], DARK[2])
        // 캐빈(유리)
        val cabinL = (l * 0.50).toFloat()
        val cabinH = (h - bodyTop * 1.2).coerceAtLeast(0.32).toFloat()
        b.box(0f, bodyTop * 1.16f + cabinH / 2f, -0.12f, (w * 0.88).toFloat(), cabinH, cabinL, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
        // 루프
        b.box(0f, bodyTop * 1.16f + cabinH - 0.03f, -0.12f, (w * 0.84).toFloat(), 0.09f, cabinL * 0.86f, body[0], body[1], body[2])
        // A필러/도어 라인 느낌의 액센트
        b.box(0f, bodyTop * 0.95f, (l * 0.10).toFloat(), (w + 0.015).toFloat(), 0.05f, 0.06f, accent[0], accent[1], accent[2])
        // 바퀴
        val wheelR = if (car.body == com.highwaydash.app.game.BodyStyle.SUV) 0.40f else 0.34f
        val hub = when (paint.wheels) {
            WheelStyle.SPORT -> floatArrayOf(0.72f, 0.75f, 0.80f)
            WheelStyle.MESH -> floatArrayOf(0.30f, 0.32f, 0.36f)
            WheelStyle.DEEP_DISH -> floatArrayOf(0.85f, 0.72f, 0.35f)
        }
        for (sx in intArrayOf(-1, 1)) {
            for (sz in intArrayOf(-1, 1)) {
                b.box(sx * (w / 2 - 0.08).toFloat(), wheelR, sz * (l * 0.33).toFloat(), 0.26f, wheelR * 2f, wheelR * 2f, RUBBER[0], RUBBER[1], RUBBER[2])
                b.box(sx * (w / 2 - 0.02).toFloat(), wheelR, sz * (l * 0.33).toFloat(), 0.05f, wheelR * 1.1f, wheelR * 1.1f, hub[0], hub[1], hub[2])
            }
        }
        // 헤드라이트 / 브레이크등
        val front = (l / 2 + 0.005).toFloat()
        val rear = (-l / 2 - 0.005).toFloat()
        for (sx in intArrayOf(-1, 1)) {
            b.box(sx * (w / 2 - 0.34).toFloat(), 0.68f, front, 0.38f, 0.15f, 0.05f, HEADLIGHT[0], HEADLIGHT[1], HEADLIGHT[2], GlFormat.FLAG_EMISSIVE)
            b.box(sx * (w / 2 - 0.32).toFloat(), 0.70f, rear, 0.34f, 0.13f, 0.05f, TAILLIGHT[0], TAILLIGHT[1], TAILLIGHT[2], GlFormat.FLAG_EMISSIVE)
        }
        // 데칼
        when (paint.decal) {
            Decal.NONE -> Unit
            Decal.DOUBLE_STRIPE -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * 0.18f, bodyTop * 1.17f + cabinH + 0.01f, -0.12f, 0.11f, 0.02f, cabinL * 0.8f, accent[0], accent[1], accent[2])
                    b.box(sx * 0.18f, bodyTop * 1.18f, (l * 0.33).toFloat(), 0.11f, 0.02f, (l * 0.3).toFloat(), accent[0], accent[1], accent[2])
                }
            }
            Decal.SIDE_FLAME -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * (w / 2 + 0.004).toFloat(), bodyTop * 0.72f, (l * 0.14).toFloat(), 0.012f, 0.16f, (l * 0.52).toFloat(), accent[0], accent[1], accent[2])
                    b.box(sx * (w / 2 + 0.004).toFloat(), bodyTop * 0.48f, (l * 0.30).toFloat(), 0.012f, 0.07f, (l * 0.30).toFloat(), accent[0], accent[1], accent[2])
                }
            }
            Decal.CHECKER -> {
                val n = 6
                val cellW = ((w * 0.8) / n).toFloat()
                for (i in 0 until n) {
                    for (k in 0..1) {
                        if ((i + k) % 2 != 0) continue
                        b.box(
                            -w.toFloat() * 0.4f + cellW * (i + 0.5f), bodyTop * 1.17f + cabinH + 0.012f,
                            -0.12f - cabinL * 0.25f + cabinL * 0.5f * k.toFloat(),
                            cellW, 0.02f, cabinL * 0.2f, 0.95f, 0.95f, 0.95f,
                        )
                    }
                }
            }
        }
        // 스포일러
        val trunkZ = (-l / 2 + 0.24).toFloat()
        when (paint.spoiler) {
            Spoiler.NONE -> Unit
            Spoiler.GT_WING -> {
                for (sx in intArrayOf(-1, 1)) {
                    b.box(sx * 0.5f, bodyTop * 1.15f + 0.20f, trunkZ, 0.07f, 0.40f, 0.10f, DARK[0], DARK[1], DARK[2])
                }
                b.box(0f, bodyTop * 1.15f + 0.42f, trunkZ, (w * 0.92).toFloat(), 0.06f, 0.34f, accent[0], accent[1], accent[2])
            }
            Spoiler.DUCKTAIL -> {
                b.box(0f, bodyTop * 1.20f, trunkZ, (w * 0.9).toFloat(), 0.07f, 0.24f, accent[0], accent[1], accent[2])
            }
        }
        // 번호판
        b.box(0f, 0.42f, rear - 0.02f, 0.52f, 0.14f, 0.03f, 0.92f, 0.92f, 0.86f, GlFormat.FLAG_EMISSIVE)
        return GlMesh(b.build())
    }

    private fun glassBand(b: MeshBuilder, cx: Float, cy: Float, cz: Float, width: Float, height: Float, length: Float) {
        b.box(cx, cy, cz, width, height, length, GLASS[0], GLASS[1], GLASS[2], GlFormat.FLAG_GLASS)
    }
}
