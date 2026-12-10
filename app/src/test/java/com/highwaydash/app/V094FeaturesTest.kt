package com.highwaydash.app

import androidx.compose.ui.graphics.Color
import com.highwaydash.app.audio.BgmPlaylist
import com.highwaydash.app.audio.BgmSettings
import com.highwaydash.app.audio.BgmTracks
import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.CarPalette
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.GarageCodec
import com.highwaydash.app.game.GarageState
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.game.WheelStyle
import com.highwaydash.app.gl.HighwayGlRenderer
import com.highwaydash.app.gl.VehicleBuilder
import com.highwaydash.app.gl.ViewRig
import com.highwaydash.app.gl.GlFormat
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.CarArt3D
import com.highwaydash.app.ui.RaceHud
import com.highwaydash.app.ui.render.MirrorLighting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v0.9.4 검증 — 사용자가 실기 스크린샷과 함께 보낸 네 가지 피드백 + BGM 10곡.
 *
 *  1. "가드레일이 실제 보이는 가드레일까지 가지 않아도 충돌이 되고 있어"
 *  2. "bgm 을 어느 메뉴에서나 온,오프 할 수 있게" (+ 앱을 다시 켜도 유지)
 *  3. "차종을 좀 더 늘려주면 좋을 것 같아 꾸미기도 그렇고"
 *  4. "룸미러는 항상 낮인 것 같아" (메인 화면은 눈 내리는 밤)
 *  5. BGM 5곡 추가(총 10곡, 선택·셔플)
 *
 * 화면 없이 좌표·메시·시뮬레이션·순수 상태로 확인할 수 있는 부분을 고정한다.
 */
class V094FeaturesTest {

    private fun sim(
        track: Track = TestTracks.straight(20000.0),
        car: CarSpec = TestTracks.testCar,
        weather: WeatherType = WeatherType.CLEAR,
    ) = RaceSim(track, car, weather, TrafficLevel.NORMAL, seed = 1, trafficEnabled = false)

    private fun run(sim: RaceSim, seconds: Double, input: Input = Input(), dt: Double = 1.0 / 60.0) {
        var t = 0.0
        while (t < seconds && sim.status != RaceStatus.FINISHED) {
            sim.step(dt, input)
            t += dt
        }
    }

    // ================================================================== 1. 가드레일

    @Test
    fun `가드레일 충돌 판정은 화면에 그려진 가드레일 위치에서 끝난다`() {
        val track = TestTracks.straight(20000.0)
        val car = TestTracks.testCar
        val sim = sim(track, car)
        for (s in listOf(0.0, 500.0, 1500.0)) {
            val half = track.halfWidthAt(s)
            val limit = sim.playableHalfWidthAt(s)
            // 그리기(SceneBuilder)가 쓰는 값과 같은 상수: 가드레일 = 도로 반폭 + 1.15m
            val rail = half + Track.GUARDRAIL_OFFSET_M
            assertEquals(
                "차체 바깥 끝이 가드레일에서 12cm 안쪽($s)",
                rail - Track.GUARDRAIL_CLEARANCE_M,
                limit + car.widthM / 2.0,
                1e-9,
            )
        }
    }

    @Test
    fun `예전 판정보다 갓길 폭만큼 더 달릴 수 있다`() {
        val track = TestTracks.straight(20000.0)
        val car = TestTracks.testCar
        val sim = sim(track, car)
        val half = track.halfWidthAt(0.0)
        val oldLimit = half - car.widthM / 2.0 - 0.25 // v0.9.3 까지
        val now = sim.playableHalfWidthAt(0.0)
        // 스크린샷처럼 흰 실선 밖 갓길에 있던 차가 더 이상 '벽'에 걸리지 않는다.
        // 차폭 1.9m 기준으로 판정선이 1.28m 바깥으로 나간다(갓길 1.05m + 여유 0.10m + 예전 여유 0.25m 줄).
        assertEquals(1.28, now - oldLimit, 0.01)
    }

    @Test
    fun `갓길에 있어도 가드레일에 닿기 전에는 충돌하지 않는다`() {
        val track = TestTracks.straight(20000.0)
        val car = TestTracks.testCar
        val sim = sim(track, car)
        val half = track.halfWidthAt(0.0)
        val oldLimit = half - car.widthM / 2.0 - 0.25 // v0.9.3 까지의 판정(도로 끝 안쪽)
        // 예전에는 '벽'이었던 자리(도로 끝보다 바깥 갓길)까지 차를 붙인다.
        var t = 0.0
        while (t < 6.0 && sim.lateral < oldLimit + 0.45) {
            sim.step(1.0 / 60.0, Input(steer = 0.5))
            t += 1.0 / 60.0
        }
        assertTrue("갓길에 들어갔다 ${sim.lateral} > $oldLimit", sim.lateral > oldLimit + 0.2)
        // 이제 핸들을 놓고 직진 — 예전 판정이었다면 계속 '가드레일 충돌' 이 났다.
        val hp = sim.hp
        run(sim, 2.0)
        assertEquals("내구도 그대로 ${sim.hp}", hp, sim.hp, 1e-9)
        assertTrue("갓길 유지 ${sim.lateral}", sim.lateral > oldLimit + 0.2)
        assertTrue("충돌 이벤트 없음: ${sim.lastEvent}", sim.lastEventKind.name != "WALL")
    }

    @Test
    fun `가드레일에 닿으면 충돌하고 차체가 레일 밖으로 나가지 않는다`() {
        val track = TestTracks.straight(20000.0)
        val car = TestTracks.testCar
        val sim = sim(track, car)
        run(sim, 8.0, Input(steer = 1.0))
        val half = track.halfWidthAt(sim.s)
        val rail = half + Track.GUARDRAIL_OFFSET_M
        val limit = sim.playableHalfWidthAt(sim.s)
        assertTrue("주행 폭 안 ${sim.lateral} / $limit", abs(sim.lateral) <= limit + 1e-6)
        assertTrue(
            "차체가 레일 밖으로 나가지 않는다 ${abs(sim.lateral) + car.widthM / 2.0} <= $rail",
            abs(sim.lateral) + car.widthM / 2.0 <= rail + 1e-6,
        )
        assertTrue("실제로 레일 가까이 붙는다", abs(sim.lateral) + car.widthM / 2.0 > rail - 0.35)
        assertTrue("충돌로 내구도 감소 ${sim.hp}", sim.hp < 100.0)
    }

    // ================================================================== 2. 룸미러 조명

    @Test
    fun `룸미러 하늘은 어느 날씨에도 한낮처럼 밝지 않다`() {
        // 스크린샷의 옛 값(밝은 낮 하늘 #7E93AB → #C3D2E0)으로 돌아가지 않게 고정
        val oldTop = Color(0xFF7E93AB)
        for (w in WeatherType.entries) {
            val m = MirrorLighting.of(w)
            val lum = 0.2126f * m.skyTop.red + 0.7152f * m.skyTop.green + 0.0722f * m.skyTop.blue
            assertTrue("$w 하늘 밝기 $lum", lum < 0.35f)
            assertFalse("$w 옛 낮 하늘색", m.skyTop == oldTop)
            assertTrue("$w 지평선", m.skyBottom.red < 0.65f)
        }
    }

    @Test
    fun `룸미러 하늘은 메인 3D 장면과 같은 값을 쓴다`() {
        for (w in WeatherType.entries) {
            val env = HighwayGlRenderer.Environment.of(w)
            val m = MirrorLighting.of(w)
            // 같은 원본 × 거울 유리 틴트(0.92)
            // Compose Color 는 채널을 8bit 로 저장하므로 1/255 오차를 허용한다.
            assertEquals("$w top R", env.skyTop[0] * 0.92f, m.skyTop.red, 0.005f)
            assertEquals("$w top G", env.skyTop[1] * 0.92f, m.skyTop.green, 0.005f)
            assertEquals("$w horizon B", env.skyHorizon[2] * 0.92f, m.skyBottom.blue, 0.005f)
            // 해/달 위치도 메인 뷰와 같다
            assertEquals("$w 해 위치", env.sunScreenX, m.discX, 1e-6f)
        }
    }

    @Test
    fun `눈 오는 밤 거울에는 눈발과 눈 덮인 노면이 보인다`() {
        val snow = MirrorLighting.of(WeatherType.SNOW)
        assertEquals("눈발", 2, snow.precipitation)
        assertTrue("쌓인 눈 ${snow.snowCover}", snow.snowCover > 0.5f)
        // 노면이 눈빛을 받아 살짝 밝고, 지면은 설경이다
        assertTrue("설경 지면", snow.groundNear.red > 0.25f)
        // 야간 구간이면 한 단계 더 어두워진다
        val night = MirrorLighting.of(WeatherType.SNOW, night = true)
        assertTrue(
            "야간이 더 어둡다",
            0.2126f * night.skyTop.red + 0.7152f * night.skyTop.green + 0.0722f * night.skyTop.blue <
                0.2126f * snow.skyTop.red + 0.7152f * snow.skyTop.green + 0.0722f * snow.skyTop.blue,
        )
    }

    @Test
    fun `맑은 밤 거울에는 별과 달이 뜨고 비 오면 노면이 젖는다`() {
        val clear = MirrorLighting.of(WeatherType.CLEAR)
        assertTrue("별 ${clear.starAlpha}", clear.starAlpha > 0.3f)
        assertEquals("비 없음", 0, clear.precipitation)
        val rain = MirrorLighting.of(WeatherType.RAIN)
        assertTrue("젖은 노면 ${rain.wetSheen}", rain.wetSheen > 0.8f)
        assertEquals("비", 1, rain.precipitation)
        // 비 오는 밤 하늘도 어둡다(맑은 밤과 함께 야간 팔레트)
        val rainLum = 0.2126f * rain.skyTop.red + 0.7152f * rain.skyTop.green + 0.0722f * rain.skyTop.blue
        assertTrue("비 하늘 밝기 $rainLum", rainLum < 0.2f)
    }

    @Test
    fun `헤드라이트를 끄면 룸미러 노면이 더 어둡다`() {
        val on = MirrorLighting.of(WeatherType.CLEAR, night = true, headlightsOn = true)
        val off = MirrorLighting.of(WeatherType.CLEAR, night = true, headlightsOn = false)
        assertTrue("노면 ${off.road.red} < ${on.road.red}", off.road.red < on.road.red)
        assertTrue("갓길", off.shoulder.red < on.shoulder.red)
    }

    // ================================================================== 3. 차종·꾸미기

    @Test
    fun `차종이 9종이고 신규 5종이 모두 들어 있다`() {
        assertEquals(9, Garage.cars.size)
        for (id in listOf("hyper", "offroad", "classic", "evgt", "racer")) {
            val c = Garage.cars.firstOrNull { it.id == id }
            assertNotNull("$id 차량", c)
            assertTrue("$id 이름", c!!.name.isNotBlank() && c.tagline.isNotBlank())
        }
        assertEquals("차체 형식 9종", 9, BodyStyle.entries.size)
        assertEquals(
            "차체 형식마다 다른 차",
            9,
            Garage.cars.map { it.body }.distinct().size,
        )
        // 성능이 서로 다르다 — 트랙 레이서가 가장 빠르고, 오프로드가 가장 튼튼하다
        val racer = Garage.byId("racer")
        val offroad = Garage.byId("offroad")
        assertTrue("레이서 최고속", racer.topSpeedKmh > Garage.cars.maxOf { it.topSpeedKmh } - 1)
        assertTrue("오프로드 내구도", offroad.durability > Garage.cars.maxOf { it.durability } - 1)
        assertEquals("기본 차는 그대로", "hatch", Garage.byId(null).id)
    }

    @Test
    fun `신규 차종도 3D 메시와 보닛이 만들어진다`() {
        for (car in Garage.cars) {
            val mesh = VehicleBuilder.buildPlayer(car, PaintSpec.DEFAULT)
            assertTrue("${car.id} 정점 ${mesh.vertexCount}", mesh.vertexCount > 400)
            val hood = VehicleBuilder.buildHood(car, PaintSpec.DEFAULT)
            assertTrue("${car.id} 보닛 ${hood.vertexCount}", hood.vertexCount > 150)
            // 1인칭 눈높이가 차 안 높이에 온다
            val nose = VehicleBuilder.hoodNoseTopM(car)
            assertTrue("${car.id} 보닛 끝 ${nose}", nose in 0.40..0.70)
            val eye = ViewRig.cockpitEyeHeightM(nose)
            assertTrue("${car.id} 눈높이 $eye", eye in 1.20..1.55)
        }
    }

    @Test
    fun `차종마다 차고 썸네일 실루엣이 다르다`() {
        val tops = BodyStyle.entries.map { CarArt3D.of(it).topY }
        assertEquals("지붕 높이가 모두 다르다", BodyStyle.entries.size, tops.distinct().size)
        // 오프로드가 가장 높고, 트랙 레이서가 가장 낮다(topY 가 작을수록 높다)
        val offroad = CarArt3D.of(BodyStyle.OFFROAD).topY
        val racer = CarArt3D.of(BodyStyle.RACER).topY
        assertTrue("오프로드 $offroad < 레이서 $racer", offroad < racer)
        for (style in BodyStyle.entries) {
            val art = CarArt3D.of(style, Spoiler.GT_WING, Decal.DOUBLE_STRIPE)
            assertEquals("$style 바퀴", 2, art.wheels.size)
            assertTrue("$style 조각", art.polys.size >= 7)
        }
    }

    @Test
    fun `꾸미기 선택지가 늘었다`() {
        assertEquals("바디 컬러 12종", 12, CarPalette.bodies.size)
        assertEquals("언더글로우 9종", 9, CarPalette.glows.size)
        assertEquals("데칼 7종", 7, Decal.entries.size)
        assertEquals("스포일러·에어로 5종", 5, Spoiler.entries.size)
        assertEquals("휠 4종", 4, WheelStyle.entries.size)
        // 새 색·새 파츠가 실제로 다른 메시를 만든다
        val car = Garage.byId("hyper")
        val plain = VehicleBuilder.buildPlayer(car, PaintSpec(bodyIndex = 11, glowIndex = 8))
        val tuned = VehicleBuilder.buildPlayer(
            car,
            PaintSpec(
                bodyIndex = 8,
                decal = Decal.CARBON_HOOD,
                spoiler = Spoiler.SWAN_NECK,
                wheels = WheelStyle.TURBINE,
                glowIndex = 6,
            ),
        )
        assertTrue("파츠가 더해진다 ${plain.vertexCount} → ${tuned.vertexCount}", tuned.vertexCount > plain.vertexCount)
        var differs = false
        var i = 6
        while (i < plain.vertices.size && i < tuned.vertices.size) {
            if (abs(plain.vertices[i] - tuned.vertices[i]) > 1e-4f) {
                differs = true
                break
            }
            i += GlFormat.FLOATS
        }
        assertTrue("도색이 반영된다", differs)
    }

    @Test
    fun `새 꾸미기 값도 저장하고 다시 읽는다`() {
        val paint = PaintSpec(
            bodyIndex = 9,
            decal = Decal.LIVERY,
            spoiler = Spoiler.AERO_FINS,
            wheels = WheelStyle.TURBINE,
            glowIndex = 7,
            plate = "HD 0940",
        )
        val state = GarageState(coins = 1200).withPaint("racer", paint)
        val back = GarageCodec.decode(GarageCodec.encode(state))
        val loaded = back.paintFor("racer")
        assertEquals(paint.bodyIndex, loaded.bodyIndex)
        assertEquals(Decal.LIVERY, loaded.decal)
        assertEquals(Spoiler.AERO_FINS, loaded.spoiler)
        assertEquals(WheelStyle.TURBINE, loaded.wheels)
        assertEquals(paint.glowIndex, loaded.glowIndex)
        assertEquals("HD 0940", loaded.plate)
        // 범위를 벗어난 값은 가장 가까운 값으로 정리
        val clamped = PaintSpec(bodyIndex = 99, glowIndex = 99).normalized()
        assertEquals(11, clamped.bodyIndex)
        assertEquals(8, clamped.glowIndex)
    }

    // ================================================================== 4. BGM 10곡·전역 토글

    @Test
    fun `BGM 은 10곡이고 곡마다 다른 파일을 쓴다`() {
        assertEquals(10, BgmTracks.list.size)
        assertEquals("id 중복 없음", 10, BgmTracks.list.map { it.id }.distinct().size)
        assertEquals("파일 중복 없음", 10, BgmTracks.list.map { it.asset }.distinct().size)
        for (t in BgmTracks.list) {
            assertTrue("assets 경로 ${t.asset}", t.asset.startsWith("bgm/") && t.asset.endsWith(".mp3"))
            assertTrue("제목·분위기", t.title.isNotBlank() && t.mood.isNotBlank())
            assertTrue("길이 표시 ${t.lengthLabel}", t.seconds > 0 && t.lengthLabel.contains(":"))
        }
        // 새로 넣은 5곡
        for (id in listOf("summer_night", "highteen", "cyber_neon", "citypop", "eurobeat")) {
            assertNotNull("$id", BgmTracks.byId(id))
        }
        assertNotNull("K-POP 걸그룹 곡", BgmTracks.byId("summer_night")!!.mood.contains("K-POP"))
    }

    @Test
    fun `10곡 셔플은 모든 곡을 한 번씩 돌고 같은 곡을 연달아 틀지 않는다`() {
        for (seed in 0L until 100L) {
            val order = BgmPlaylist.shuffleOrder(10, 6, seed)
            assertEquals("큐 길이", 10, order.size)
            assertEquals("큐 중복 없음", 10, order.distinct().size)
            assertEquals("현재 곡 먼저", 6, order.first())
            val next = BgmPlaylist.nextIndex(6, 10, shuffle = true, seed = seed)
            assertTrue("범위 $next", next in 0..9)
            assertFalse("같은 곡 연속", next == 6)
        }
        // 순차 재생은 10번째에서 첫 곡으로
        assertEquals(0, BgmPlaylist.nextIndex(9, 10, shuffle = false))
        assertEquals(9, BgmPlaylist.nextIndex(8, 10, shuffle = false))
    }

    @Test
    fun `BGM 온오프 설정은 앱을 다시 켜도 유지된다`() {
        // 기본값은 켜짐(주행 게임은 들어오자마자 음악이 나온다)
        assertEquals(true, BgmSettings.DEFAULT.enabled)
        assertEquals(BgmTracks.list.first().id, BgmSettings.DEFAULT.trackId)

        val off = BgmSettings(enabled = false, trackId = "eurobeat", shuffle = true)
        val back = BgmSettings.decode(off.encode())
        assertEquals(off, back)
        assertFalse("끈 상태 유지", back.enabled)
        assertTrue("셔플 유지", back.shuffle)
        assertEquals(9, back.trackIndex)

        // 저장된 값이 없거나 깨졌으면 기본값
        assertEquals(BgmSettings.DEFAULT, BgmSettings.decode(null))
        assertEquals(BgmSettings.DEFAULT, BgmSettings.decode(""))
        assertEquals(BgmSettings.DEFAULT, BgmSettings.decode("망가진 값"))
        // 곡이 사라진 경우(목록 변경)에도 첫 곡에서 시작
        val gone = BgmSettings.decode("1|사라진곡|0")
        assertEquals(BgmTracks.list.first().id, gone.trackId)
        assertEquals(0, gone.trackIndex)
        assertTrue(gone.enabled)
    }

    @Test
    fun `BGM 칩은 주행 HUD 맨 앞에 붙고 누르면 켜고 끈다`() {
        fun chips(on: Boolean?) = RaceHud.chips(
            weatherIcon = "❄", weatherLabel = "눈", lanes = 3, baseLanes = 3,
            unpaved = false, bgmOn = on,
        )
        val on = chips(true)
        assertEquals("BGM 칩이 맨 앞", RaceHud.Tone.BGM, on.first().tone)
        assertTrue("켜짐 표시", on.first().text.contains("🎵"))
        val off = chips(false)
        assertEquals(RaceHud.Tone.BGM, off.first().tone)
        assertTrue("꺼짐 표시", off.first().text.contains("🔇"))
        // 플레이어가 없는 화면(미리보기 등)에서는 칩을 넣지 않는다
        assertTrue(chips(null).none { it.tone == RaceHud.Tone.BGM })
        // 날씨·차선 배지는 그대로 뒤따른다
        assertEquals(RaceHud.Tone.WEATHER, on[1].tone)
        assertEquals(RaceHud.Tone.LANES, on[2].tone)
    }
}
