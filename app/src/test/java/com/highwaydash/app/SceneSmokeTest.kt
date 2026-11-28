package com.highwaydash.app

import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.gl.SceneBuilder
import com.highwaydash.app.gl.VehicleBuilder
import com.highwaydash.app.route.FallbackRoutes
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.3 회귀 테스트: "출발" 을 누른 뒤 GL 스레드가 앱을 죽이지 않도록, 실제 코스로
 * 3D 장면·차량 메시를 만드는 경로가 예외 없이 끝나는지 확인한다.
 *
 * 여기서 만드는 것은 정점 배열까지이고 GPU 업로드(upload)는 하지 않는다(단위 테스트에는 GL 이 없다).
 * 장면 생성이 던지면 GL 스레드가 그대로 죽으므로, 내장 코스 전부를 한 번씩 만들어 본다.
 */
class SceneSmokeTest {

    @Test
    fun `내장 코스 전부 3D 장면 메시가 만들어진다`() {
        assertTrue("내장 경로 구간이 있어야 한다", FallbackRoutes.segments.isNotEmpty())
        var built = 0
        for (segment in FallbackRoutes.segments) {
            for (track in FallbackRoutes.tracks(segment)) {
                val scene = SceneBuilder.build(track, track.scenery)
                assertTrue("${track.id} 노면 정점", scene.road.vertexCount > 0)
                assertTrue("${track.id} 경치 정점", scene.scenery.vertexCount > 0)
                built++
            }
        }
        assertTrue("코스가 하나 이상 만들어져야 한다", built > 0)
    }

    @Test
    fun `모든 차량과 교통 차종의 메시가 만들어진다`() {
        for (car in Garage.cars) {
            val mesh = VehicleBuilder.buildPlayer(car, PaintSpec.DEFAULT)
            assertTrue("${car.name} 차체 정점", mesh.vertexCount > 0)
        }
        for (kind in TrafficKind.entries) {
            for (seed in 0 until VehicleBuilder.trafficColors.size) {
                val mesh = VehicleBuilder.buildTraffic(kind, seed)
                assertTrue("$kind/$seed 교통 차량 정점", mesh.vertexCount > 0)
            }
        }
    }
}
