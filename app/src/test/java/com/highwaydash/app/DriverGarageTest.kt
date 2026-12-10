package com.highwaydash.app

import com.highwaydash.app.game.CarPalette
import com.highwaydash.app.game.CoinRules
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.DriverRoster
import com.highwaydash.app.game.GarageCodec
import com.highwaydash.app.game.GarageState
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.PlateRules
import com.highwaydash.app.game.ProfileFrame
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.ResultCalculator
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.TunePart
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.TuningMath
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v0.3.0 검증: 드라이버 패시브 4종, 차량 성능 튜닝, 코인·차고 저장, 아슬아슬 추월 보상.
 */
class DriverGarageTest {

    private fun straightSim(
        driver: com.highwaydash.app.game.DriverSpec = DriverRoster.NONE,
        weather: WeatherType = WeatherType.CLEAR,
        tuning: Tuning = Tuning.STOCK,
        seed: Long = 5,
    ): RaceSim = RaceSim(
        TestTracks.straight(30000.0, lanes = 3),
        TestTracks.testCar,
        weather,
        TrafficLevel.NORMAL,
        seed = seed,
        trafficEnabled = false,
        driver = driver,
        tuning = tuning,
    )

    /** 플레이어 lateral 0에서 2.0m 옆 차선으로 앞차를 두고 지나가 아슬아슬 추월을 만든다. */
    private fun triggerNearMiss(sim: RaceSim): Boolean {
        sim.traffic.clear()
        val half = sim.track.halfWidthAt(sim.s)
        val laneF = (2.0 + half) / sim.track.laneWidthM - 0.5
        sim.traffic.add(
            TrafficVehicle(
                id = 900 + sim.nearMisses,
                s = sim.s + 1.2,
                laneF = laneF,
                targetLane = laneF.toInt(),
                speed = 5.0,
                kind = TrafficKind.SEDAN,
                colorSeed = 3,
            )
        )
        val before = sim.nearMisses
        sim.step(0.1)
        return sim.nearMisses > before
    }

    @Test
    fun `드라이버 4명의 패시브 수치가 정의되어 있다`() {
        assertEquals(4, DriverRoster.all.size)
        assertEquals(1.25, DriverRoster.KAI.nitroMul, 1e-9)
        assertEquals(1.5, DriverRoster.SERA.nearMissCoinMul, 1e-9)
        assertEquals(0.40, DriverRoster.DOYUN.weatherGripBonus, 1e-9)
        assertEquals(1.30, DriverRoster.RENA.durabilityMul, 1e-9)
        assertEquals("카이", DriverRoster.byId("kai").name)
        assertEquals(DriverRoster.default, DriverRoster.byId("unknown"))
        for (d in DriverRoster.all) {
            assertTrue("초상화 ${d.id}", d.portrait.startsWith("driver_"))
            assertTrue("대사 ${d.id}", d.quoteFinish.isNotBlank())
            assertTrue(d.hasPassive)
        }
    }

    @Test
    fun `카이 패시브로 아슬아슬 추월 니트로 충전이 25% 빠르다`() {
        val base = straightSim()
        val kai = straightSim(DriverRoster.KAI)
        assertTrue(triggerNearMiss(base))
        assertTrue(triggerNearMiss(kai))
        assertEquals(0.45 + 0.17, base.nitro, 1e-6)
        assertEquals(0.45 + 0.17 * 1.25, kai.nitro, 1e-6)
        assertTrue("카이 니트로가 더 많다", kai.nitro > base.nitro + 0.02)
    }

    @Test
    fun `세라 패시브로 추월 코인 보너스가 1_5배다`() {
        val base = straightSim(seed = 7)
        val sera = straightSim(DriverRoster.SERA, seed = 7)
        repeat(4) {
            assertTrue("추월 발생", triggerNearMiss(base))
            assertTrue("추월 발생", triggerNearMiss(sera))
        }
        assertEquals("기본: 2회당 1코인", 2, base.coins)
        assertEquals("세라: 1.5배", 3, sera.coins)
    }

    @Test
    fun `도윤 패시브는 비 눈 강풍에서만 그립을 40% 올린다`() {
        val clear = straightSim(DriverRoster.DOYUN, WeatherType.CLEAR)
        val rain = straightSim(DriverRoster.DOYUN, WeatherType.RAIN)
        val rainBase = straightSim(DriverRoster.NONE, WeatherType.RAIN)
        val snowBase = straightSim(DriverRoster.NONE, WeatherType.SNOW)
        val snow = straightSim(DriverRoster.DOYUN, WeatherType.SNOW)
        assertEquals("맑음은 보정 없음", WeatherType.CLEAR.grip, clear.effectiveGrip, 1e-9)
        assertEquals("비 +40%", WeatherType.RAIN.grip * 1.4, rain.effectiveGrip, 1e-9)
        assertTrue("비에서 기본보다 접지가 좋다", rain.effectiveGrip > rainBase.effectiveGrip)
        assertTrue("눈에서도 보정", snow.effectiveGrip > snowBase.effectiveGrip)
        // 실제 주행: 같은 시간에 눈길 도윤이 더 멀리 간다
        var t = 0.0
        while (t < 20.0) {
            rain.step(1.0 / 60.0)
            rainBase.step(1.0 / 60.0)
            snow.step(1.0 / 60.0)
            snowBase.step(1.0 / 60.0)
            t += 1.0 / 60.0
        }
        assertTrue("눈길 주행 거리 ${snow.s} > ${snowBase.s}", snow.s > snowBase.s + 5.0)
    }

    @Test
    fun `레나 패시브로 최대 내구도가 30% 늘어난다`() {
        val base = straightSim()
        val rena = straightSim(DriverRoster.RENA)
        assertEquals(100.0, base.maxHp, 1e-9)
        assertEquals(130.0, rena.maxHp, 1e-9)
        assertEquals(130.0, rena.hp, 1e-9)
        // 차체 내구도(durability)도 튜닝으로 올라간다
        val tuned = straightSim(tuning = Tuning(mapOf(TunePart.CHASSIS to 5)))
        assertTrue("튜닝된 차체", tuned.car.durability > TestTracks.testCar.durability)
    }

    @Test
    fun `성능 튜닝 5단계가 최고속 가속 조향 그립 내구에 반영된다`() {
        val car = TestTracks.testCar
        val full = Tuning(TunePart.entries.associateWith { 5 })
        val tuned = TuningMath.apply(car, full)
        assertEquals("엔진 +8.8%", (car.topSpeedKmh * 1.088).roundToInt(), tuned.topSpeedKmh)
        assertTrue("가속 상승", tuned.accel > car.accel * 1.1)
        assertTrue("조향 상승", tuned.handling > car.handling)
        assertTrue("그립 상승", tuned.grip > car.grip)
        assertTrue("내구 상승", tuned.durability > car.durability)
        assertTrue("니트로 부스트 상승", tuned.nitroBoost > car.nitroBoost)
        assertTrue("니트로 소모 감소", tuned.nitroDrain < car.nitroDrain)

        // 실제 주행에서도 더 빨라진다
        val stock = straightSim(tuning = Tuning.STOCK)
        val fast = straightSim(tuning = Tuning(mapOf(TunePart.ENGINE to 5, TunePart.TURBO to 5)))
        var t = 0.0
        while (t < 30.0) {
            stock.step(1.0 / 60.0)
            fast.step(1.0 / 60.0)
            t += 1.0 / 60.0
        }
        assertTrue("튜닝 차량이 더 빠르다 ${fast.speedKmh} > ${stock.speedKmh}", fast.speed > stock.speed + 2.0)
        assertTrue("튜닝 차량이 더 멀리", fast.s > stock.s)

        // 레벨업 가격과 최고 레벨 제한
        assertEquals(400, TunePart.ENGINE.upgradePrice(1))
        assertNull("만렙은 더 못 올림", TunePart.ENGINE.upgradePrice(5))
        val lv4 = Tuning(mapOf(TunePart.ENGINE to 4)).upgraded(TunePart.ENGINE)
        assertEquals(5, lv4.level(TunePart.ENGINE))
        assertEquals(5, lv4.upgraded(TunePart.ENGINE).level(TunePart.ENGINE))
        assertTrue("순정", Tuning.STOCK.rating < 0.01)
        assertEquals(1.0, full.rating, 1e-9)
    }

    @Test
    fun `코인으로 튜닝을 사고 모자라면 거절한다`() {
        val state = GarageState(coins = 500)
        val after = state.buyUpgrade("coupe", TunePart.ENGINE)
        assertTrue("구매 성공", after != null)
        assertEquals("코인 차감", 100, after!!.coins)
        assertEquals("레벨 2", 2, after.tuningFor("coupe").level(TunePart.ENGINE))
        assertNull("코인 부족", after.buyUpgrade("coupe", TunePart.ENGINE))
        // 다른 차량은 영향 없음
        assertEquals(1, after.tuningFor("hatch").level(TunePart.ENGINE))
        // 주행 보상 누적
        val awarded = after.award(70)
        assertEquals(170, awarded.coins)
        assertEquals(70, awarded.totalEarned)
        assertEquals(1, awarded.runs)
    }

    @Test
    fun `외관 꾸미기 값이 검증되고 GL 렌더러용 색으로 변환된다`() {
        // v0.9.4: 바디 12색 · 언더글로우/라이트 톤 9종으로 확장
        assertEquals(12, CarPalette.bodies.size)
        assertEquals(9, CarPalette.glows.size)
        val risky = PaintSpec(bodyIndex = 99, glowIndex = -3, plate = "  |AB 1234567890|  ")
        val safe = risky.normalized()
        assertTrue("바디 인덱스 보정", safe.bodyIndex in 0..11)
        assertTrue("글로우 인덱스 보정", safe.glowIndex in 0..8)
        assertTrue("번호판 길이 ${safe.plate}", safe.plate.length <= 8)
        assertFalse("구분자 제거", safe.plate.contains('|'))
        assertEquals("빈 번호판 기본값", PlateRules.DEFAULT, PlateRules.sanitize("   "))
        assertEquals(Decal.CHECKER, PaintSpec(decal = Decal.CHECKER).normalized().decal)
        assertEquals(Spoiler.GT_WING, PaintSpec(spoiler = Spoiler.GT_WING).normalized().spoiler)
        assertTrue(PaintSpec(glowIndex = 0).let { !it.hasGlow })
        assertTrue(PaintSpec(glowIndex = 2).hasGlow)
    }

    @Test
    fun `차고 상태가 문자열로 왕복 저장된다`() {
        val state = GarageState(
            coins = 1234,
            totalEarned = 5000,
            runs = 12,
            tuning = mapOf("coupe" to Tuning(mapOf(TunePart.ENGINE to 3, TunePart.NITRO to 2))),
            paint = mapOf("coupe" to PaintSpec(2, Decal.CHECKER, Spoiler.DUCKTAIL, com.highwaydash.app.game.WheelStyle.MESH, 4, "KAI 07")),
            driverId = "sera",
            frames = mapOf("sera" to ProfileFrame.GOLD.name),
            titles = mapOf("sera" to "라인 헌터"),
            visors = mapOf("sera" to 3),
        )
        val decoded = GarageCodec.decode(GarageCodec.encode(state))
        assertEquals(state.coins, decoded.coins)
        assertEquals(state.totalEarned, decoded.totalEarned)
        assertEquals(state.runs, decoded.runs)
        assertEquals("sera", decoded.driverId)
        assertEquals(3, decoded.tuningFor("coupe").level(TunePart.ENGINE))
        assertEquals(2, decoded.tuningFor("coupe").level(TunePart.NITRO))
        val paint = decoded.paintFor("coupe")
        assertEquals(2, paint.bodyIndex)
        assertEquals(Decal.CHECKER, paint.decal)
        assertEquals(Spoiler.DUCKTAIL, paint.spoiler)
        assertEquals("KAI 07", paint.plate)
        assertEquals(ProfileFrame.GOLD, decoded.frameFor("sera"))
        assertEquals("라인 헌터", decoded.titleFor("sera"))
        assertEquals(3, decoded.visorFor("sera"))
        // 빈 저장값은 기본 상태
        assertEquals(0, GarageCodec.decode(null).coins)
        assertEquals(DriverRoster.default.id, GarageCodec.decode("").driverId)
    }

    @Test
    fun `완주 보상 코인이 결과에서 계산된다`() {
        val sim = straightSim()
        sim.step(1.0 / 60.0)
        val result = ResultCalculator.from(sim)
        // 미완주는 획득 코인만
        assertEquals(result.coins, CoinRules.runReward(result))
        assertTrue("점수 0 이상", result.score >= 0)
        assertTrue("차선 요약", result.laneSummary.contains("차선"))
        assertTrue("튜닝 요약", result.tuningSummary.contains("엔진"))
        // 완주 결과를 직접 만들어 보상 계산
        val finished = result.copy(finished = true, score = 2000, coins = 7)
        val normal = CoinRules.runReward(finished)
        val rush = CoinRules.runReward(finished.copy(traffic = TrafficLevel.RUSH))
        assertTrue("완주 보상 $normal", normal > 100)
        assertTrue("러쉬 보너스", rush > normal)
        assertEquals(7, CoinRules.runReward(finished.copy(finished = false)))
        assertTrue(abs(finished.score - 2000) < 1)
    }
}
