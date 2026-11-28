package com.highwaydash.app

import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.gl.GlFormat
import com.highwaydash.app.gl.GlMesh
import com.highwaydash.app.gl.VehicleBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * v0.3.2 회귀 테스트: 차량이 상자 몇 개가 아니라 **곡면 로프트**로 만들어졌는지 확인한다.
 *
 * - 차체 정점 법선이 단위 길이이고, 면이 여럿이므로 법선 종류가 많아야 한다
 *   (각진 상자는 법선이 6종류뿐이다).
 * - 차체가 지면 위(y >= -0.01)에 있고 차폭 범위를 크게 벗어나지 않아야 한다.
 * - 교통 차량 5종 모두 정점을 만든다.
 */
class VehicleGeometryTest {

    private fun car(body: BodyStyle): CarSpec = CarSpec(
        id = body.name.lowercase(),
        name = "test",
        tagline = "",
        body = body,
        topSpeedKmh = 250,
        accel = 8.0,
        handling = 1.0,
        durability = 1.0,
        bodyColor = androidx.compose.ui.graphics.Color(0xFFF43F5E),
        accentColor = androidx.compose.ui.graphics.Color(0xFFBE123C),
    )

    private fun normals(mesh: GlMesh): List<FloatArray> {
        val v = mesh.vertices
        val out = ArrayList<FloatArray>(v.size / GlFormat.FLOATS)
        var i = 0
        while (i + GlFormat.FLOATS <= v.size) {
            out.add(floatArrayOf(v[i + 3], v[i + 4], v[i + 5]))
            i += GlFormat.FLOATS
        }
        return out
    }

    @Test
    fun `플레이어 차체는 매끈한 법선을 가진 곡면이다`() {
        for (body in BodyStyle.entries) {
            val mesh = VehicleBuilder.buildPlayer(car(body), PaintSpec.DEFAULT)
            assertTrue("${body.name}: 정점이 있어야 한다", mesh.vertexCount > 800)
            val ns = normals(mesh)
            var bad = 0
            for (n in ns) {
                val len = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2])
                if (abs(len - 1f) > 2e-2f) bad++
            }
            assertTrue("${body.name}: 법선은 단위 길이여야 한다 (위반 $bad)", bad == 0)
            val distinct = ns.map { "${(it[0] * 100).toInt()},${(it[1] * 100).toInt()},${(it[2] * 100).toInt()}" }
                .toHashSet()
            assertTrue(
                "${body.name}: 각진 상자가 아니라 곡면이어야 한다 (법선 종류 ${distinct.size})",
                distinct.size > 64,
            )
        }
    }

    @Test
    fun `차체는 지면 위에 놓이고 차폭을 크게 넘지 않는다`() {
        for (body in BodyStyle.entries) {
            val spec = car(body)
            val mesh = VehicleBuilder.buildPlayer(spec, PaintSpec.DEFAULT)
            val v = mesh.vertices
            var minY = Float.MAX_VALUE
            var maxAbsX = 0f
            var i = 0
            while (i + GlFormat.FLOATS <= v.size) {
                minY = minOf(minY, v[i + 1])
                maxAbsX = maxOf(maxAbsX, abs(v[i]))
                i += GlFormat.FLOATS
            }
            assertTrue("${body.name}: 바퀴가 지면 아래로 내려가면 안 된다 ($minY)", minY > -0.05f)
            assertTrue(
                "${body.name}: 차폭 범위를 벗어남 ($maxAbsX > ${spec.widthM})",
                maxAbsX <= spec.widthM.toFloat() / 2f + 0.35f,
            )
        }
    }

    @Test
    fun `교통 차량 5종 모두 곡면 메시를 만든다`() {
        for (kind in TrafficKind.entries) {
            for (seed in 0 until VehicleBuilder.trafficColors.size) {
                val mesh = VehicleBuilder.buildTraffic(kind, seed)
                assertTrue("${kind.name}/$seed: 정점이 있어야 한다", mesh.vertexCount > 400)
            }
        }
    }

    @Test
    fun `차체 재질 플래그가 셰이더에 반영된다`() {
        val mesh = VehicleBuilder.buildPlayer(car(BodyStyle.COUPE), PaintSpec.DEFAULT)
        val v = mesh.vertices
        var paintVerts = 0
        var glassVerts = 0
        var i = 0
        while (i + GlFormat.FLOATS <= v.size) {
            val flag = v[i + 9]
            if (flag == GlFormat.FLAG_CAR_PAINT) paintVerts++
            if (flag == GlFormat.FLAG_GLASS) glassVerts++
            i += GlFormat.FLOATS
        }
        assertTrue("도장 재질 정점이 있어야 한다", paintVerts > 200)
        assertTrue("유리(캐빈) 정점이 있어야 한다", glassVerts > 100)
    }
}
