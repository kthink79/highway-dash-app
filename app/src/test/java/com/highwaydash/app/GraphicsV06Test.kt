package com.highwaydash.app

import com.highwaydash.app.gl.GlFormat
import com.highwaydash.app.gl.GlowBuilder
import com.highwaydash.app.gl.MeshBuilder
import com.highwaydash.app.gl.SceneBuilder
import com.highwaydash.app.gl.Shaders
import com.highwaydash.app.gl.ViewRig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.6.0 그래픽 업그레이드 회귀 테스트.
 *
 * - GLSL ES 1.00 에서 실제로 컴파일되는 문법만 쓰는지(짝 안 맞는 괄호·없는 함수 없음)
 * - 접지 그림자 재질 플래그가 조명·림라이트를 건너뛰는지(그림자가 회색으로 뜨지 않게)
 * - 하늘 셰이더의 구름·시간 유니폼이 있는지
 * - 매 프레임 메시를 만들 때 쓰는 빌더가 재사용(reset)을 지원하는지
 * - 속도에 따른 시야각이 상식적인 범위인지
 */
class GraphicsV06Test {

    private val shaders: List<Pair<String, String>> = listOf(
        "LIT_VS" to Shaders.LIT_VS,
        "LIT_FS" to Shaders.LIT_FS,
        "GLOW_VS" to Shaders.GLOW_VS,
        "GLOW_FS" to Shaders.GLOW_FS,
        "SKY_VS" to Shaders.SKY_VS,
        "SKY_FS" to Shaders.SKY_FS,
    )

    @Test
    fun `모든 셰이더의 괄호 짝이 맞고 main 이 있다`() {
        for ((name, src) in shaders) {
            // 주석은 GLSL 코드가 아니므로 검사에서 번다.
            val code = src.lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")
            assertEquals("$name 중괄호", code.count { it == '{' }, code.count { it == '}' })
            assertEquals("$name 괄호", code.count { it == '(' }, code.count { it == ')' })
            assertTrue("$name main", code.contains("void main()"))
            assertFalse("$name: GLSL ES 1.00 에 없는 mat3() 사용", code.contains("mat3("))
        }
    }

    @Test
    fun `프래그먼트 셰이더는 정밀도를 선언한다`() {
        for ((name, src) in shaders.filter { it.first.endsWith("FS") }) {
            assertTrue("$name precision", src.contains("precision mediump float;"))
        }
    }

    @Test
    fun `셰이더에 선언되지 않은 varying 을 쓰지 않는다`() {
        for ((name, src) in shaders) {
            val declared = Regex("varying\\s+\\w+\\s+(\\w+);").findAll(src)
                .map { it.groupValues[1] }.toSet()
            val used = Regex("\\b(v[A-Z][A-Za-z0-9]*)\\b").findAll(src)
                .map { it.groupValues[1] }.toSet()
            for (v in used) {
                assertTrue("$name: $v 는 선언되지 않았다", declared.contains(v))
            }
        }
    }

    @Test
    fun `접지 그림자는 조명 계산을 건너뛴다`() {
        val fs = Shaders.LIT_FS
        // 그림자 플래그는 고무(6.5) 분기보다 먼저 검사해야 한다.
        val shadowAt = fs.indexOf("vFlag >= 7.5")
        val rubberAt = fs.indexOf("vFlag >= 6.5")
        assertTrue("그림자 분기가 있어야 한다", shadowAt >= 0)
        assertTrue("고무 분기가 있어야 한다", rubberAt >= 0)
        assertTrue("그림자 분기가 고무 분기보다 먼저 와야 한다", shadowAt < rubberAt)
        assertTrue("그림자 플래그 상수", GlFormat.FLAG_SHADOW >= 7.5f)
        // 그림자는 raw 로 표시해 공통 조명식을 쓰지 않는다.
        val block = fs.substring(shadowAt, rubberAt)
        assertTrue("그림자 분기에서 raw = 1.0", block.contains("raw = 1.0"))
    }

    @Test
    fun `하늘에 흐르는 구름과 시간 유니폼이 있다`() {
        val fs = Shaders.SKY_FS
        assertTrue("uTime 유니폼", fs.contains("uniform float uTime"))
        assertTrue("값 노이즈", fs.contains("float vnoise("))
        assertTrue("구름 합성", fs.contains("cloud"))
        assertTrue("밤에는 구름이 어두워진다", fs.contains("uNight"))
    }

    @Test
    fun `아스팔트는 스침각 하늘 반사를 계산한다`() {
        assertTrue(Shaders.LIT_FS.contains("fresRoad"))
        assertTrue(Shaders.LIT_FS.contains("uSkyHorizon"))
    }

    @Test
    fun `매 프레임 쓰는 빌더는 reset 으로 재사용할 수 있다`() {
        val glow = GlowBuilder()
        glow.triangle(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 1f, 1f)
        assertTrue(glow.build().isNotEmpty())
        glow.reset()
        assertEquals("reset 후 빈 버퍼", 0, glow.build().size)
        // 다시 담아도 정상
        glow.triangle(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 1f, 1f)
        assertEquals(3 * GlowBuilder.FLOATS, glow.build().size)

        val mesh = MeshBuilder()
        mesh.box(0f, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f)
        assertTrue(mesh.build().isNotEmpty())
        mesh.reset()
        assertEquals("reset 후 빈 버퍼", 0, mesh.build().size)
    }

    @Test
    fun `속도에 따른 시야각은 64도에서 69도 사이에 머문다`() {
        assertEquals(ViewRig.FOV_Y_DEG, ViewRig.speedFovDeg(0.0), 0.001f)
        assertEquals(ViewRig.FOV_Y_DEG + 5f, ViewRig.speedFovDeg(400.0), 0.001f)
        val mid = ViewRig.speedFovDeg(150.0)
        assertTrue("중간 속도는 그 사이", mid > ViewRig.FOV_Y_DEG && mid < ViewRig.FOV_Y_DEG + 5f)
    }

    @Test
    fun `노면 디테일과 구조물이 정적 장면에 들어간다`() {
        val short = SceneBuilder.build(TestTracks.straight(600.0), TestTracks.straight(600.0).scenery)
        val long = SceneBuilder.build(TestTracks.straight(4000.0), TestTracks.straight(4000.0).scenery)
        assertTrue("짧은 코스도 노면 정점이 있다", short.road.vertexCount > 0)
        assertTrue(
            "긴 코스가 더 많은 정점을 가진다(${short.road.vertexCount} → ${long.road.vertexCount})",
            long.road.vertexCount > short.road.vertexCount,
        )
        assertTrue("빛무리(가로등)가 있다", long.glows.vertexCount > 0)
    }

    @Test
    fun `좁아지는 코스도 장면을 만들 수 있다`() {
        // 합류 구간이 있는 실제 코스에서 메시 생성이 터지지 않는지(반사판·게이트리 추가 회귀)
        val base = TestTracks.straight(3000.0, lanes = 3)
        val profile = com.highwaydash.app.route.LaneProfile(
            length = 3000.0,
            keys = listOf(
                com.highwaydash.app.route.LaneSample(0.0, 3.0),
                com.highwaydash.app.route.LaneSample(900.0, 3.0),
                com.highwaydash.app.route.LaneSample(960.0, 2.0),
                com.highwaydash.app.route.LaneSample(3000.0, 2.0),
            ),
            laneWidthM = 3.5,
            transitions = listOf(
                com.highwaydash.app.route.LaneTransition(930.0, 3.0, 2.0, taperM = 60.0),
            ),
        )
        val track = com.highwaydash.app.route.Track(
            id = base.id, label = base.label, fromName = base.fromName, toName = base.toName,
            roadClass = base.roadClass, lanes = base.lanes, laneWidthM = base.laneWidthM,
            points = base.points, difficulty = base.difficulty, source = base.source,
            realDistanceMeters = base.realDistanceMeters, meanSpeedKmh = base.meanSpeedKmh,
            startPoint = base.startPoint, endPoint = base.endPoint, laneProfile = profile,
        )
        val scene = SceneBuilder.build(track, track.scenery)
        assertTrue(scene.road.vertexCount > 0)
        assertTrue(scene.scenery.vertexCount > 0)
    }
}
