package com.highwaydash.app

import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TunePart
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.WheelStyle
import com.highwaydash.app.gl.GlMesh
import com.highwaydash.app.gl.VehicleBuilder
import org.junit.Ignore
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 검증용 임시 테스트: 9종 차량 메시를 float32 더미 파일로 떨어뜨려
 * 파이썬 소프트웨어 렌더러(tools/render_vehicles.py)로 3/4 뷰를 확인한다.
 */
class VehicleMeshDumpTest {

    private fun write(file: File, mesh: GlMesh) {
        val v = mesh.vertices
        val buf = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in v) buf.putFloat(f)
        file.writeBytes(buf.array())
    }

    @Ignore("검증용 도구 — 필요할 때만 실행 (python3 tools/render_vehicles.py)")
    @Test
    fun `차량 메시를 파일로 떨어뜨린다`() {
        val dir = File("build/vehicle-dump").apply { mkdirs() }
        val paint = PaintSpec(
            bodyIndex = 7,
            decal = Decal.NONE,
            spoiler = Spoiler.GT_WING,
            wheels = WheelStyle.DEEP_DISH,
            glowIndex = 1,
        )
        val tuned = mapOf(
            TunePart.CHASSIS to 4,
            TunePart.TIRES to 2,
            TunePart.ENGINE to 2,
            TunePart.TURBO to 2,
            TunePart.NITRO to 2,
        )
        for (car in Garage.cars) {
            write(dir.resolve("${car.id}.f32"), VehicleBuilder.buildPlayer(car, paint, Tuning.STOCK))
            write(dir.resolve("${car.id}_tuned.f32"), VehicleBuilder.buildPlayer(car, paint, Tuning(tuned)))
        }
        for (kind in TrafficKind.entries) {
            write(dir.resolve("traffic_${kind.name.lowercase()}.f32"), VehicleBuilder.buildTraffic(kind, 2))
        }
        println("dumped to ${dir.absolutePath}")
    }
}
