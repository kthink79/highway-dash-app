package com.highwaydash.app

import com.highwaydash.app.gl.SceneBuilder
import com.highwaydash.app.gl.Shaders
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.1 회귀 테스트: OpenGL 3D 장면이 아예 그려지지 않던 두 치명 버그를 막는다.
 *
 * 1) SceneBuilder.Scene 이 upload() 를 제공하고, 만들어진 정적 메시에 실제 정점이 있어야 한다.
 *    (upload 를 빠뜨리면 vbo == 0 이라 draw() 가 첫 줄에서 리턴해 도로·경치가 사라졌다.)
 * 2) LIT 정점 셰이더가 uMVP(= vp * model) 에 정점을 한 번만 곱해야 한다.
 *    (uModel 을 한 번 더 곱해 차량·노면이 화면 밖으로 날아갔다.)
 *    또 GLSL ES 1.00 에 없는 mat3(mat4) 변환을 쓰지 않아야 한다.
 */
class GlSceneTest {

    @Test
    fun `정적 장면 메시가 노면과 경치 정점을 만든다`() {
        val track = TestTracks.straight(1200.0, lanes = 3)
        val scene = SceneBuilder.build(track, track.scenery)
        assertTrue("노면 메시에 정점이 있어야 한다", scene.road.vertexCount > 0)
        assertTrue("경치 메시에 정점이 있어야 한다", scene.scenery.vertexCount > 0)
    }

    @Test
    fun `LIT 셰이더는 정점 위치에 uModel 을 두 번 곱하지 않는다`() {
        val vs = Shaders.LIT_VS
        // 주석은 제외한 실제 GLSL 문장만 검사한다.
        val code = vs.lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")
        assertTrue(
            "gl_Position 은 uMVP * vec4(aPos, 1.0) 여야 한다",
            code.contains("gl_Position = uMVP * vec4(aPos, 1.0);"),
        )
        assertFalse("모델 행렬이 두 번 곱해지면 안 된다", code.contains("uMVP * wp"))
        assertFalse("GLSL ES 1.00 에는 mat3(mat4) 변환이 없다", code.contains("mat3("))
        assertTrue(
            "법선은 모델 회전을 직접 적용해 구해야 한다",
            code.contains("(uModel * vec4(aNormal, 0.0)).xyz"),
        )
    }
}
