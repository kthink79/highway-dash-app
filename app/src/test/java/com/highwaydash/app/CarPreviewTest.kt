package com.highwaydash.app

import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.gl.GlFormat
import com.highwaydash.app.gl.VehicleBuilder
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 실기 확인용 소프트웨어 렌더 미리보기 (v0.3.2).
 *
 * 실제 앱과 같은 [VehicleBuilder] 메시를 작은 소프트웨어 래스터라이저로 그려
 * `build/preview` 폴더에 png 로 저장한다. 차체 곡면·바퀴·램프가 의도한 모양인지
 * 테스트 실행만으로 눈으로 확인하기 위한 도구다(렌더러는 테스트 전용).
 */
class CarPreviewTest {

    private val outDir = File("build/preview").apply { mkdirs() }

    private fun car(body: BodyStyle, color: Int): CarSpec = CarSpec(
        id = body.name.lowercase(),
        name = body.name,
        tagline = "",
        body = body,
        topSpeedKmh = 300,
        accel = 8.0,
        handling = 1.0,
        durability = 1.0,
        bodyColor = androidx.compose.ui.graphics.Color(color),
        accentColor = androidx.compose.ui.graphics.Color(0xFF20242B),
        lengthM = 4.5,
        widthM = 1.9,
    )

    @Test
    fun `플레이어 차량 3-4 뷰를 그린다`() {
        val shots = listOf(
            Triple("car-coupe-front", BodyStyle.COUPE to 0xFFF43F5E.toInt(), floatArrayOf(4.6f, 2.1f, 6.2f)),
            Triple("car-coupe-rear", BodyStyle.COUPE to 0xFFF43F5E.toInt(), floatArrayOf(-4.4f, 2.0f, -6.0f)),
            Triple("car-suv-front", BodyStyle.SUV to 0xFF34D399.toInt(), floatArrayOf(4.6f, 2.4f, 6.4f)),
            Triple("car-muscle-side", BodyStyle.MUSCLE to 0xFFF59E0B.toInt(), floatArrayOf(7.8f, 1.6f, 0.6f)),
        )
        for ((name, spec, eye) in shots) {
            val body = spec.first
            val mesh = VehicleBuilder.buildPlayer(car(body, spec.second), PaintSpec.DEFAULT)
            val img = render(mesh.vertices, eye, floatArrayOf(0f, 0.75f, 0f), 760, 460)
            img.writePng(File(outDir, "$name.png"))
        }
    }

    @Test
    fun `v094 신규 5차종을 3-4 뷰로 그린다`() {
        // v0.9.4: 슈퍼카 · 오프로드 픽업 · 빈티지 쿠페 · 전기 GT · 트랙 레이서
        val shots = listOf(
            Triple("v094-hyper", BodyStyle.SUPER to 0xFF7C3AED.toInt(), floatArrayOf(4.9f, 1.8f, 6.4f)),
            Triple("v094-offroad", BodyStyle.OFFROAD to 0xFFB45309.toInt(), floatArrayOf(5.1f, 2.5f, 6.8f)),
            Triple("v094-classic", BodyStyle.CLASSIC to 0xFF0E7490.toInt(), floatArrayOf(4.9f, 2.0f, 6.4f)),
            Triple("v094-evgt", BodyStyle.EV_GT to 0xFF0EA5E9.toInt(), floatArrayOf(5.0f, 1.9f, 6.5f)),
            Triple("v094-racer", BodyStyle.RACER to 0xFFDC2626.toInt(), floatArrayOf(5.4f, 1.7f, 6.6f)),
        )
        for ((name, spec, eye) in shots) {
            val body = spec.first
            val paint = PaintSpec(
                bodyIndex = 1,
                decal = com.highwaydash.app.game.Decal.DOUBLE_STRIPE,
                spoiler = com.highwaydash.app.game.Spoiler.GT_WING,
                wheels = com.highwaydash.app.game.WheelStyle.TURBINE,
                glowIndex = 1,
            )
            val mesh = VehicleBuilder.buildPlayer(car(body, spec.second), paint)
            val img = render(mesh.vertices, eye, floatArrayOf(0f, 0.75f, 0f), 760, 460)
            img.writePng(File(outDir, "$name.png"))
        }
    }

    @Test
    fun `게임 시점과 위에서 본 모습을 그린다`() {
        val coupe = VehicleBuilder.buildPlayer(car(BodyStyle.COUPE, 0xFFF43F5E.toInt()), PaintSpec.DEFAULT)
        render(coupe.vertices, floatArrayOf(1.4f, 4.35f, -11.5f), floatArrayOf(0f, 1.1f, 4.0f), 760, 460)
            .writePng(File(outDir, "car-gameview.png"))
        render(coupe.vertices, floatArrayOf(0.02f, 8.5f, -1.6f), floatArrayOf(0f, 0.9f, 0f), 640, 520)
            .writePng(File(outDir, "car-top.png"))
        val suv = VehicleBuilder.buildPlayer(car(BodyStyle.SUV, 0xFF34D399.toInt()), PaintSpec.DEFAULT)
        render(suv.vertices, floatArrayOf(-0.8f, 4.6f, -12.0f), floatArrayOf(0f, 1.2f, 4.0f), 760, 460)
            .writePng(File(outDir, "car-suv-gameview.png"))
    }

    @Test
    fun `교통 차량 11종을 나란히 그린다`() {
        // v0.8.0: 차종이 11종으로 늘어 한 줄이 길어졌다. 전체 폭을 계산해 가운데 정렬한다.
        val gap = 2.0f
        var span = 0f
        for (k in TrafficKind.entries) span += k.lengthM.toFloat()
        span += gap * (TrafficKind.entries.size - 1)
        var x = -span / 2f + TrafficKind.entries.first().lengthM.toFloat() / 2f
        val all = ArrayList<FloatArray>()
        for ((i, kind) in TrafficKind.entries.withIndex()) {
            val mesh = VehicleBuilder.buildTraffic(kind, i % VehicleBuilder.trafficColors.size)
            all.add(offset(mesh.vertices, x, 0f, 0f))
            x += kind.lengthM.toFloat() / 2f + gap + kind.lengthM.toFloat() / 2f
        }
        val width = 2000
        val img = Raster(width, 560)
        val eye = floatArrayOf(0f, span * 0.30f, span * 0.58f)
        val mvp = Mat.mul(
            Mat.perspective(38f, width.toFloat() / 560f, 0.5f, span * 3f),
            Mat.lookAt(eye, floatArrayOf(0f, 1.0f, 0f)),
        )
        for (verts in all) drawMesh(img, mvp, verts, eye)
        img.writePng(File(outDir, "traffic-lineup.png"))
    }

    @Test
    fun `교통 차량을 가까이에서 그린다`() {
        for ((i, kind) in TrafficKind.entries.withIndex()) {
            val mesh = VehicleBuilder.buildTraffic(kind, i + 3)
            val len = kind.lengthM.toFloat()
            val hgt = kind.heightM()
            val eye = floatArrayOf(len * 0.95f, hgt * 1.55f, len * 1.55f)
            render(mesh.vertices, eye, floatArrayOf(0f, hgt * 0.45f, 0f), 760, 420)
                .writePng(File(outDir, "traffic-${kind.name.lowercase()}.png"))
        }
    }

    private fun TrafficKind.heightM(): Float = com.highwaydash.app.gl.VehicleBuilder.trafficHeight(this).toFloat()

    @Test
    fun `원형 빛무리 감쇠를 그린다`() {
        // GLOW_FS 와 같은 식으로 감쇠했을 때 실제로 둥글게 보이는지 확인하는 이미지.
        val img = Raster(480, 240)
        val spots = listOf(
            Triple(120f, 90f, floatArrayOf(1f, 0.85f, 0.55f)),
            Triple(280f, 60f, floatArrayOf(0.4f, 0.9f, 1f)),
            Triple(390f, 45f, floatArrayOf(1f, 0.2f, 0.15f)),
        )
        for (y in 0 until img.h) {
            for (xx in 0 until img.w) {
                var r = 0.02f
                var g = 0.03f
                var b = 0.06f
                for ((cx, size, col) in spots) {
                    val u = (xx - cx) / size
                    val v = (y - img.h / 2f) / size
                    val r2 = u * u + v * v
                    val fade = exp(-r2 * 3.6f) * smoothstep(1.0f, 0.25f, r2)
                    val a = 0.8f * fade
                    val core = 0.72f + 0.55f * exp(-r2 * 6.0f)
                    r += col[0] * core * a
                    g += col[1] * core * a
                    b += col[2] * core * a
                }
                img.set(xx, y, rgb(r, g, b))
            }
        }
        img.writePng(File(outDir, "glow-uv.png"))
    }

    // ---------------------------------------------------------------- 렌더러

    private fun render(verts: FloatArray, eye: FloatArray, target: FloatArray, w: Int, h: Int): Raster {
        val img = Raster(w, h)
        val mvp = Mat.mul(Mat.perspective(32f, w.toFloat() / h, 0.3f, 200f), Mat.lookAt(eye, target))
        drawMesh(img, mvp, verts, eye)
        return img
    }

    /** 화각을 지정하는 렌더(1인칭·쇼룸 미리보기용). */
    private fun renderFov(
        verts: FloatArray, eye: FloatArray, target: FloatArray, w: Int, h: Int, fovYDeg: Float,
    ): Raster {
        val img = Raster(w, h)
        val mvp = Mat.mul(Mat.perspective(fovYDeg, w.toFloat() / h, 0.1f, 200f), Mat.lookAt(eye, target))
        drawMesh(img, mvp, verts, eye)
        return img
    }

    /**
     * v0.9.3 눈으로 확인하는 미리보기 — 1인칭 보닛 시야와 차고 쇼룸 턴테이블.
     *
     * 1인칭은 주행과 같은 눈높이·시선(앞 62m, 1.7m 아래)으로 그린다. 화면 아래 13~15%에
     * 보닛 윗면과 엣지가 걸리고 도로가 가려지지 않는지 본다.
     */
    @Test
    fun `v093 1인칭 보닛과 차고 쇼룸을 그린다`() {
        for ((style, color) in listOf(
            BodyStyle.COUPE to 0xFFF43F5E.toInt(),
            BodyStyle.SUV to 0xFF34D399.toInt(),
        )) {
            val spec = car(style, color)
            val paint = PaintSpec(bodyIndex = 0, decal = com.highwaydash.app.game.Decal.DOUBLE_STRIPE)
            val hood = VehicleBuilder.buildHood(spec, paint)
            val eyeY = com.highwaydash.app.gl.ViewRig
                .cockpitEyeHeightM(VehicleBuilder.hoodNoseTopM(spec)).toFloat()
            renderFov(
                hood.vertices,
                floatArrayOf(0f, eyeY, 0.45f),
                floatArrayOf(0f, eyeY - 1.7f, 62f),
                420, 910, 64f,
            ).writePng(File(outDir, "v093-cockpit-${style.name.lowercase()}.png"))
        }

        // 쇼룸: 가로 화각(30°)을 지키는 세로 화각, 카드와 같은 640x360.
        val coupe = VehicleBuilder.buildPlayer(car(BodyStyle.COUPE, 0xFFF43F5E.toInt()), PaintSpec.DEFAULT)
        val fovY = com.highwaydash.app.gl.ShowroomRig.fovYDeg(640f / 360f)
        for (deg in listOf(-34.0, 56.0, 146.0, 236.0)) {
            val yaw = Math.toRadians(deg)
            val eye = com.highwaydash.app.gl.ShowroomRig.eye(yaw)
            renderFov(
                coupe.vertices,
                floatArrayOf(eye[0].toFloat(), eye[1].toFloat(), eye[2].toFloat()),
                floatArrayOf(0f, 0.6f, 0f),
                640, 360, fovY,
            ).writePng(File(outDir, "v093-showroom-${deg.toInt()}.png"))
        }
    }

    private fun drawMesh(img: Raster, mvp: FloatArray, verts: FloatArray, eye: FloatArray) {
        val w = img.w
        val h = img.h
        val zbuf = FloatArray(w * h) { Float.MAX_VALUE }
        val stride = GlFormat.FLOATS
        val n = verts.size / stride
        val world = Array(n) { FloatArray(3) }
        val normal = Array(n) { FloatArray(3) }
        val screen = Array(n) { FloatArray(4) }
        val color = Array(n) { FloatArray(3) }
        for (i in 0 until n) {
            val o = i * stride
            world[i][0] = verts[o]
            world[i][1] = verts[o + 1]
            world[i][2] = verts[o + 2]
            normal[i][0] = verts[o + 3]
            normal[i][1] = verts[o + 4]
            normal[i][2] = verts[o + 5]
            val flag = verts[o + 9]
            val base = floatArrayOf(verts[o + 6], verts[o + 7], verts[o + 8])
            color[i] = shade(base, normal[i], world[i], eye, flag)
            val c = Mat.transform(mvp, world[i])
            screen[i][3] = c[3]
            if (c[3] <= 0.05f) {
                screen[i][0] = -1e9f
                continue
            }
            val ndcX = c[0] / c[3]
            val ndcY = c[1] / c[3]
            screen[i][0] = (ndcX * 0.5f + 0.5f) * w
            screen[i][1] = (1f - (ndcY * 0.5f + 0.5f)) * h
            screen[i][2] = c[2] / c[3]
        }
        for (t in 0 until n / 3) {
            val a = t * 3
            val b = a + 1
            val c = a + 2
            if (screen[a][0] < -1e8f || screen[b][0] < -1e8f || screen[c][0] < -1e8f) continue
            raster(img, zbuf, screen[a], screen[b], screen[c], color[a], color[b], color[c])
        }
    }

    private fun raster(
        img: Raster, zb: FloatArray,
        p0: FloatArray, p1: FloatArray, p2: FloatArray,
        c0: FloatArray, c1: FloatArray, c2: FloatArray,
    ) {
        val w = img.w
        val h = img.h
        val minX = maxOf(0, floor(minOf(p0[0], p1[0], p2[0])).toInt())
        val maxX = minOf(w - 1, kotlin.math.ceil(maxOf(p0[0], p1[0], p2[0])).toInt())
        val minY = maxOf(0, floor(minOf(p0[1], p1[1], p2[1])).toInt())
        val maxY = minOf(h - 1, kotlin.math.ceil(maxOf(p0[1], p1[1], p2[1])).toInt())
        if (minX > maxX || minY > maxY) return
        val area = (p1[0] - p0[0]) * (p2[1] - p0[1]) - (p2[0] - p0[0]) * (p1[1] - p0[1])
        if (abs(area) < 1e-6f) return
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val px = x + 0.5f
                val py = y + 0.5f
                val w0 = ((p1[0] - px) * (p2[1] - py) - (p2[0] - px) * (p1[1] - py)) / area
                val w1 = ((p2[0] - px) * (p0[1] - py) - (p0[0] - px) * (p2[1] - py)) / area
                val w2 = 1f - w0 - w1
                if (w0 < 0f || w1 < 0f || w2 < 0f) continue
                val z = w0 * p0[2] + w1 * p1[2] + w2 * p2[2]
                val idx = y * w + x
                if (z >= zb[idx]) continue
                zb[idx] = z
                img.px[idx] = rgb(
                    w0 * c0[0] + w1 * c1[0] + w2 * c2[0],
                    w0 * c0[1] + w1 * c1[1] + w2 * c2[1],
                    w0 * c0[2] + w1 * c1[2] + w2 * c2[2],
                )
            }
        }
    }

    private fun shade(base: FloatArray, n: FloatArray, p: FloatArray, eye: FloatArray, flag: Float): FloatArray {
        val len = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]).coerceAtLeast(1e-5f)
        val nx = n[0] / len
        val ny = n[1] / len
        val nz = n[2] / len
        val vx0 = eye[0] - p[0]
        val vy0 = eye[1] - p[1]
        val vz0 = eye[2] - p[2]
        val vl = sqrt(vx0 * vx0 + vy0 * vy0 + vz0 * vz0).coerceAtLeast(1e-5f)
        val vx = vx0 / vl
        val vy = vy0 / vl
        val vz = vz0 / vl
        val lx = -0.35f
        val ly = 0.55f
        val lz = -0.75f
        val ll = sqrt(lx * lx + ly * ly + lz * lz)
        val diff = maxOf(0f, nx * (lx / ll) + ny * (ly / ll) + nz * (lz / ll))
        if (flag == GlFormat.FLAG_EMISSIVE) return floatArrayOf(
            minOf(1f, base[0] * 1.2f), minOf(1f, base[1] * 1.2f), minOf(1f, base[2] * 1.2f),
        )
        if (flag == GlFormat.FLAG_CAR_PAINT) {
            val ndv = maxOf(0f, nx * vx + ny * vy + nz * vz)
            val fres = Math.pow(1.0 - ndv.toDouble(), 4.0).toFloat()
            val hx = vx + lx / ll
            val hy = vy + ly / ll
            val hz = vz + lz / ll
            val hl = sqrt(hx * hx + hy * hy + hz * hz)
            val coat = Math.pow(maxOf(0f, (nx * hx + ny * hy + nz * hz) / hl).toDouble(), 60.0).toFloat()
            val sky = floatArrayOf(0.16f, 0.19f, 0.28f)
            return FloatArray(3) { i ->
                val body = base[i] * (0.26f + 0.62f * diff + 0.10f * ndv)
                body + (sky[i] - body) * (0.16f + 0.55f * fres) + sky[i] * fres * 0.55f + coat * 0.9f
            }
        }
        val out = FloatArray(3) { i -> base[i] * (0.36f + 0.64f * diff) }
        if (flag == GlFormat.FLAG_GLASS) {
            out[0] = out[0] * 0.4f + 0.05f
            out[1] = out[1] * 0.4f + 0.07f
            out[2] = out[2] * 0.4f + 0.10f
        }
        return out
    }

    private fun offset(v: FloatArray, dx: Float, dy: Float, dz: Float): FloatArray {
        val out = v.copyOf()
        var i = 0
        while (i < out.size) {
            out[i] += dx
            out[i + 1] += dy
            out[i + 2] += dz
            i += GlFormat.FLOATS
        }
        return out
    }

    private fun rgb(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 255).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255).toInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** AWT 없이 쓰는 단순 RGB 이미지 + PNG 인코더. */
    private class Raster(val w: Int, val h: Int) {
        val px = IntArray(w * h) { 0x0A0F16 }

        fun set(x: Int, y: Int, v: Int) {
            if (x in 0 until w && y in 0 until h) px[y * w + x] = v
        }

        fun writePng(file: File) {
            val raw = ByteArray((w * 3 + 1) * h)
            var o = 0
            for (y in 0 until h) {
                raw[o++] = 0
                for (x in 0 until w) {
                    val c = px[y * w + x]
                    raw[o++] = ((c shr 16) and 0xFF).toByte()
                    raw[o++] = ((c shr 8) and 0xFF).toByte()
                    raw[o++] = (c and 0xFF).toByte()
                }
            }
            val bos = ByteArrayOutputStream()
            val deflater = Deflater(Deflater.BEST_SPEED)
            deflater.setInput(raw)
            deflater.finish()
            val buf = ByteArray(1 shl 16)
            while (!deflater.finished()) {
                val nRead = deflater.deflate(buf)
                bos.write(buf, 0, nRead)
            }
            deflater.end()

            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            writeChunk(out, "IHDR", ihdr())
            writeChunk(out, "IDAT", bos.toByteArray())
            writeChunk(out, "IEND", ByteArray(0))
            file.writeBytes(out.toByteArray())
        }

        private fun ihdr(): ByteArray {
            val b = ByteArray(13)
            b[0] = (w ushr 24).toByte(); b[1] = (w ushr 16).toByte(); b[2] = (w ushr 8).toByte(); b[3] = w.toByte()
            b[4] = (h ushr 24).toByte(); b[5] = (h ushr 16).toByte(); b[6] = (h ushr 8).toByte(); b[7] = h.toByte()
            b[8] = 8     // bit depth
            b[9] = 2     // color type: RGB
            b[10] = 0    // compression
            b[11] = 0    // filter
            b[12] = 0    // interlace
            return b
        }

        private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
            val len = data.size
            out.write(byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte()))
            val t = type.toByteArray(Charsets.US_ASCII)
            out.write(t)
            out.write(data)
            val crc = CRC32()
            crc.update(t)
            crc.update(data)
            val v = crc.value.toInt()
            out.write(byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte()))
        }
    }

    /** 최소 4x4 행렬 유틸(android.opengl.Matrix 는 단위 테스트에서 쓸 수 없다). */
    private object Mat {
        fun perspective(fovyDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
            val f = 1f / tan(Math.toRadians(fovyDeg.toDouble() / 2).toFloat())
            val m = FloatArray(16)
            m[0] = f / aspect
            m[5] = f
            m[10] = (far + near) / (near - far)
            m[11] = -1f
            m[14] = 2f * far * near / (near - far)
            return m
        }

        fun lookAt(eye: FloatArray, target: FloatArray): FloatArray {
            var fx = target[0] - eye[0]
            var fy = target[1] - eye[1]
            var fz = target[2] - eye[2]
            val fl = sqrt(fx * fx + fy * fy + fz * fz)
            fx /= fl; fy /= fl; fz /= fl
            var rx = -fz
            var ry = 0f
            var rz = fx
            val rl = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-5f)
            rx /= rl; ry /= rl; rz /= rl
            val ux = ry * fz - rz * fy
            val uy = rz * fx - rx * fz
            val uz = rx * fy - ry * fx
            return floatArrayOf(
                rx, ux, -fx, 0f,
                ry, uy, -fy, 0f,
                rz, uz, -fz, 0f,
                -(rx * eye[0] + ry * eye[1] + rz * eye[2]),
                -(ux * eye[0] + uy * eye[1] + uz * eye[2]),
                (fx * eye[0] + fy * eye[1] + fz * eye[2]),
                1f,
            )
        }

        fun mul(a: FloatArray, b: FloatArray): FloatArray {
            val m = FloatArray(16)
            for (c in 0 until 4) {
                for (r in 0 until 4) {
                    var s = 0f
                    for (k in 0 until 4) s += a[k * 4 + r] * b[c * 4 + k]
                    m[c * 4 + r] = s
                }
            }
            return m
        }

        fun transform(m: FloatArray, v: FloatArray): FloatArray {
            val x = v[0]
            val y = v[1]
            val z = v[2]
            return floatArrayOf(
                m[0] * x + m[4] * y + m[8] * z + m[12],
                m[1] * x + m[5] * y + m[9] * z + m[13],
                m[2] * x + m[6] * y + m[10] * z + m[14],
                m[3] * x + m[7] * y + m[11] * z + m[15],
            )
        }
    }
}
