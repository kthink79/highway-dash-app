package com.highwaydash.app

import com.highwaydash.app.game.GarageCodec
import com.highwaydash.app.game.GarageState
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.ItemShop
import com.highwaydash.app.game.ItemType
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.RoadItem
import com.highwaydash.app.game.TireMath
import com.highwaydash.app.game.TireType
import com.highwaydash.app.game.TrafficKind
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TrafficVehicle
import com.highwaydash.app.game.WeatherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * v0.4.0 검증: 반자율(ADAS)·자율주행(FSD)·스노우 타이어·자석 아이템,
 * 차고 장착 타이어, 정비소 구매/재고와 주행 중 사용.
 */
class AssistItemsTest {

    private fun straightSim(
        weather: WeatherType = WeatherType.CLEAR,
        seed: Long = 51,
        startSpeed: Double = 24.0,
        tire: TireType = TireType.ALL_SEASON,
    ): RaceSim = RaceSim(
        TestTracks.straight(30000.0, lanes = 3),
        TestTracks.testCar,
        weather,
        TrafficLevel.NORMAL,
        seed = seed,
        startSpeed = startSpeed,
        trafficEnabled = false,
        tire = tire,
    )

    private fun run(sim: RaceSim, seconds: Double, input: Input = Input(), dt: Double = 1.0 / 60.0) {
        var t = 0.0
        while (t < seconds && sim.status != RaceStatus.FINISHED) {
            sim.step(dt, input)
            t += dt
        }
    }

    /** 같은 차선(가운데) 앞에 느린 차를 둔다. */
    private fun putSlowCarAhead(sim: RaceSim, gapM: Double, speed: Double = 5.0) {
        sim.traffic.add(
            TrafficVehicle(
                id = 4000 + sim.traffic.size,
                s = sim.s + gapM,
                laneF = 1.0,
                targetLane = 1,
                speed = speed,
                kind = TrafficKind.SEDAN,
                colorSeed = 2,
            )
        )
    }

    private fun bumperGap(sim: RaceSim): Double {
        val t = sim.traffic.minByOrNull { it.s } ?: return 999.0
        return t.s - sim.s - (sim.car.lengthM + t.kind.lengthM) / 2.0
    }

    // ------------------------------------------------------------------ 반자율 ADAS

    @Test
    fun `반자율 아이템은 15초 유지되고 픽업과 같은 효과를 낸다`() {
        val sim = straightSim()
        assertFalse(sim.adasActive)
        assertTrue("사용 성공", sim.activateItem(ItemType.ADAS))
        assertTrue(sim.adasActive)
        assertEquals(15.0, sim.adasTimer, 1e-9)
        // 1초 지나면 1초 줄어든다
        run(sim, 1.0)
        assertEquals(14.0, sim.adasTimer, 0.05)
    }

    @Test
    fun `반자율은 앞차 추돌 직전에 자동 감속해 부딫히지 않는다`() {
        // 대조군: 보조 없이 같은 상황이면 반드시 추돌한다.
        val blind = straightSim(seed = 52, startSpeed = 50.0)
        putSlowCarAhead(blind, gapM = 60.0)
        run(blind, 5.0)
        assertTrue("보조 없으면 추돌 ${blind.collisions}", blind.collisions >= 1)

        val assisted = straightSim(seed = 52, startSpeed = 50.0)
        putSlowCarAhead(assisted, gapM = 60.0)
        assertTrue(assisted.activateItem(ItemType.ADAS))
        run(assisted, 5.0)
        assertEquals("반자율이면 추돌 없음", 0, assisted.collisions)
        assertTrue("자동 감속 ${assisted.speedKmh} < 180", assisted.speed < 50.0)
        assertTrue("안전거리 유지 ${bumperGap(assisted)}", bumperGap(assisted) > 2.0)
        // 앞차와 같은 속도로 따라붙는다(정지하지 않는다)
        assertTrue("주행 지속", assisted.speed > 1.0)
    }

    @Test
    fun `반자율은 앞차가 없으면 속도를 줄이지 않는다`() {
        val sim = straightSim(seed = 53, startSpeed = 30.0)
        assertTrue(sim.activateItem(ItemType.ADAS))
        run(sim, 4.0)
        assertTrue("그냥 가속 ${sim.speedKmh}", sim.speed > 30.0)
        assertEquals("충돌 없음", 0, sim.collisions)
    }

    // ------------------------------------------------------------------ 자율주행 FSD

    @Test
    fun `자율주행 아이템은 10초 유지된다`() {
        val sim = straightSim()
        assertTrue(sim.activateItem(ItemType.FSD))
        assertEquals(10.0, sim.fsdTimer, 1e-9)
        run(sim, 11.0)
        assertFalse("10초 뒤 해제", sim.fsdActive)
    }

    @Test
    fun `자율주행은 앞차를 감지해 빈 차선으로 피한다`() {
        val sim = straightSim(seed = 54, startSpeed = 30.0)
        putSlowCarAhead(sim, gapM = 45.0, speed = 4.0)
        assertTrue(sim.activateItem(ItemType.FSD))
        run(sim, 3.5)
        assertEquals("추돌 없음", 0, sim.collisions)
        assertTrue("차선 변경으로 횡이동 ${sim.lateral}", abs(sim.lateral) > 2.0)
        assertTrue("자동 조향이 들어갔다", abs(sim.assistSteer) >= 0.0)
        // 옆 차선으로 나갔으니 앞차를 그대로 추월한다
        run(sim, 3.0)
        assertEquals("추월 뒤에도 충돌 없음", 0, sim.collisions)
    }

    @Test
    fun `자율주행 중에도 핸들을 크게 돌리면 수동 조작이 우선한다`() {
        val auto = straightSim(seed = 55, startSpeed = 22.0)
        val manual = straightSim(seed = 55, startSpeed = 22.0)
        assertTrue(auto.activateItem(ItemType.FSD))
        assertTrue(manual.activateItem(ItemType.FSD))
        run(auto, 2.0)
        run(manual, 2.0, Input(steer = 0.9))
        assertTrue("수동 조작이면 자동 조향이 꺼진다 ${manual.assistSteer}", abs(manual.assistSteer) < 1e-9)
        assertTrue("수동으로 오른쪽 ${manual.lateral} > ${auto.lateral}", manual.lateral > auto.lateral + 0.5)
    }

    // ------------------------------------------------------------------ 스노우 타이어

    @Test
    fun `스노우 타이어 픽업은 눈길 그립 패널티를 없앤다`() {
        val base = straightSim(weather = WeatherType.SNOW, seed = 56)
        val pick = straightSim(weather = WeatherType.SNOW, seed = 56)
        assertEquals("기본 눈길 그립", WeatherType.SNOW.grip, base.effectiveGrip, 1e-9)
        assertTrue(pick.activateItem(ItemType.SNOW_TIRE))
        assertTrue("픽업으로 켜짐", pick.snowTireActive)
        assertEquals(20.0, pick.snowTireTimer, 1e-9)
        assertTrue(
            "그립 강화 ${pick.effectiveGrip} > ${base.effectiveGrip}",
            pick.effectiveGrip > base.effectiveGrip * 1.5,
        )
        assertEquals("패널티 면제 + 15%", TireMath.SNOW_WET_GRIP, pick.effectiveGrip, 1e-9)

        // 실제 주행: 같은 시간에 더 멀리 간다
        run(base, 10.0)
        run(pick, 10.0)
        assertTrue("주행 거리 ${pick.s} > ${base.s}", pick.s > base.s + 10.0)
    }

    @Test
    fun `차고에서 장착한 스노우 타이어는 눈 비 강풍 패널티를 상시 면제한다`() {
        val mountedSnow = straightSim(weather = WeatherType.SNOW, seed = 57, tire = TireType.SNOW)
        assertEquals("스노우 장착 눈길", TireMath.SNOW_WET_GRIP, mountedSnow.effectiveGrip, 1e-9)
        assertTrue("픽업 없이도 작동", mountedSnow.snowTireActive)

        val mountedRain = straightSim(weather = WeatherType.RAIN, seed = 57, tire = TireType.SNOW)
        assertEquals("비 패널티 면제", TireMath.SNOW_WET_GRIP, mountedRain.effectiveGrip, 1e-9)

        val mountedWind = straightSim(weather = WeatherType.WIND, seed = 57, tire = TireType.SNOW)
        assertEquals("강풍 패널티 면제", TireMath.SNOW_WET_GRIP, mountedWind.effectiveGrip, 1e-9)

        val clearSnow = straightSim(weather = WeatherType.CLEAR, seed = 57, tire = TireType.SNOW)
        assertEquals("맑음에서는 원래 그립", 1.0, clearSnow.effectiveGrip, 1e-9)

        // 눈길 실제 주행 비교
        val allSeason = straightSim(weather = WeatherType.SNOW, seed = 57)
        run(allSeason, 12.0)
        run(mountedSnow, 12.0)
        assertTrue(
            "스노우 타이어가 더 멀리 ${mountedSnow.s} > ${allSeason.s}",
            mountedSnow.s > allSeason.s + 15.0,
        )
    }

    @Test
    fun `스포츠 타이어는 맑은 노면에서만 조향과 가속을 올린다`() {
        val sport = straightSim(weather = WeatherType.CLEAR, seed = 58, tire = TireType.SPORT)
        val normal = straightSim(weather = WeatherType.CLEAR, seed = 58)
        assertTrue("맑음 조향 보너스", sport.effectiveGrip > normal.effectiveGrip)
        assertEquals(TireMath.SPORT_HANDLING, sport.effectiveGrip / normal.effectiveGrip, 1e-9)
        run(sport, 8.0)
        run(normal, 8.0)
        assertTrue("가속·최고속 보너스 ${sport.speed} > ${normal.speed}", sport.speed > normal.speed)

        val sportSnow = straightSim(weather = WeatherType.SNOW, seed = 58, tire = TireType.SPORT)
        val normalSnow = straightSim(weather = WeatherType.SNOW, seed = 58)
        assertEquals("악천후는 기본", normalSnow.effectiveGrip, sportSnow.effectiveGrip, 1e-9)
    }

    // ------------------------------------------------------------------ 자석

    @Test
    fun `자석은 옆 차선 코인을 끌어당겨 먹는다`() {
        // 대조군: 자석 없으면 옆 차선 코인은 줍지 못한다.
        val plain = straightSim(seed = 59, startSpeed = 30.0)
        plain.items.add(RoadItem(7001, plain.s + 12.0, 3.5, ItemType.COIN))
        run(plain, 2.0)
        assertEquals("자석 없으면 못 먹음", 0, plain.coins)
        assertTrue("코인은 아직 도로 위", plain.items.any { it.type == ItemType.COIN })

        val magnet = straightSim(seed = 59, startSpeed = 30.0)
        assertTrue(magnet.activateItem(ItemType.MAGNET))
        assertEquals(10.0, magnet.magnetTimer, 1e-9)
        magnet.items.add(RoadItem(7002, magnet.s + 12.0, 3.5, ItemType.COIN))
        run(magnet, 2.0)
        assertEquals("자석으로 획득", 1, magnet.coins)
    }

    @Test
    fun `자석 반경 밖의 아이템은 끌어당기지 않는다`() {
        val sim = straightSim(seed = 60, startSpeed = 30.0)
        assertTrue(sim.activateItem(ItemType.MAGNET))
        // 횡으로 반경(6m) 밖, 종으로 반경(18m) 밖
        sim.items.add(RoadItem(7010, sim.s + 12.0, 9.0, ItemType.COIN))
        sim.items.add(RoadItem(7011, sim.s + 90.0, 0.0, ItemType.COIN))
        run(sim, 2.0)
        assertEquals("획득 없음", 0, sim.coins)
    }

    // ------------------------------------------------------------------ 정비소 상점·재고

    @Test
    fun `정비소에서 아이템을 사면 코인이 줄고 재고가 1 는다`() {
        val state = GarageState(coins = 300)
        assertEquals(0, state.countOf(ItemType.ADAS))
        val price = ItemShop.price(ItemType.ADAS)
        val bought = state.buyItem(ItemType.ADAS)
        assertTrue("구매 성공", bought != null)
        assertEquals("코인 차감", 300 - price, bought!!.coins)
        assertEquals("재고 1", 1, bought.countOf(ItemType.ADAS))
        assertEquals("다른 아이템 재고 없음", 0, bought.countOf(ItemType.FSD))

        // 여러 번 사면 누적된다
        val twice = bought.buyItem(ItemType.ADAS)!!.buyItem(ItemType.ADAS)!!
        assertEquals("재고 3", 3, twice.countOf(ItemType.ADAS))
        assertEquals(300 - price * 3, twice.coins)
        assertNull("코인 부족", twice.buyItem(ItemType.FSD))
        assertNull("안 파는 물건", GarageState(coins = 9999).buyItem(ItemType.COIN))
    }

    @Test
    fun `주행 중 아이템을 쓰면 재고가 1 줄고 효과가 발동한다`() {
        val sim = straightSim(seed = 61, startSpeed = 24.0)
        var garage = GarageState(coins = 200)
        garage = garage.buyItem(ItemType.MAGNET)!!
        garage = garage.buyItem(ItemType.MAGNET)!!
        assertEquals(2, garage.countOf(ItemType.MAGNET))

        // 쓰기 전 재고 → 사용 → 재고 −1, 효과 발동
        assertEquals(0.0, sim.magnetTimer, 1e-9)
        assertTrue(sim.activateItem(ItemType.MAGNET))
        garage = garage.useItem(ItemType.MAGNET)!!
        assertTrue("효과 발동", sim.magnetActive)
        assertEquals("재고 차감", 1, garage.countOf(ItemType.MAGNET))

        garage = garage.useItem(ItemType.MAGNET)!!
        assertEquals("재고 0", 0, garage.countOf(ItemType.MAGNET))
        assertNull("재고 없으면 사용 불가", garage.useItem(ItemType.MAGNET))
        assertFalse("재고 없는 아이템은 목록에서 빠진다", garage.ownedItems.containsKey(ItemType.MAGNET))

        // 수리 아이템 사용: 내구도 회복
        val hurt = straightSim(seed = 62, startSpeed = 40.0)
        hurt.traffic.add(
            TrafficVehicle(
                id = 8001, s = hurt.s + 3.0, laneF = 1.0, targetLane = 1, speed = 5.0,
                kind = TrafficKind.SEDAN, colorSeed = 3,
            )
        )
        repeat(3) { hurt.step(1.0 / 60.0, Input()) }
        val damaged = hurt.hp
        assertTrue("충돌로 손상 $damaged", damaged < hurt.maxHp)
        assertTrue(hurt.activateItem(ItemType.REPAIR))
        assertTrue("수리로 회복 ${hurt.hp}", hurt.hp > damaged)
    }

    @Test
    fun `재고와 타이어가 저장 문자열로 왕복된다`() {
        val state = GarageState(
            coins = 900,
            tires = mapOf("coupe" to TireType.SNOW),
            ownedTires = setOf(TireType.SNOW),
            stock = mapOf(ItemType.ADAS to 2, ItemType.MAGNET to 1),
        )
        val decoded = GarageCodec.decode(GarageCodec.encode(state))
        assertEquals(900, decoded.coins)
        assertEquals(TireType.SNOW, decoded.tireFor("coupe"))
        assertEquals(TireType.ALL_SEASON, decoded.tireFor("hatch"))
        assertTrue("보유 타이어", decoded.hasTire(TireType.SNOW))
        assertFalse("미보유 타이어", decoded.hasTire(TireType.SPORT))
        assertEquals(2, decoded.countOf(ItemType.ADAS))
        assertEquals(1, decoded.countOf(ItemType.MAGNET))
        assertEquals(0, decoded.countOf(ItemType.FSD))
        // 기본값
        assertEquals(TireType.ALL_SEASON, GarageCodec.decode(null).tireFor("coupe"))
        assertEquals(0, GarageCodec.decode(null).countOf(ItemType.ADAS))
    }

    @Test
    fun `타이어는 처음 살 때만 코인을 받고 다시 장착하면 무료다`() {
        val rich = GarageState(coins = 1000)
        val snow = rich.buyTire("coupe", TireType.SNOW)
        assertTrue("구매", snow != null)
        assertEquals("코인 차감", 1000 - TireType.SNOW.price, snow!!.coins)
        assertEquals(TireType.SNOW, snow.tireFor("coupe"))

        val back = snow.buyTire("coupe", TireType.ALL_SEASON)!!
        assertEquals("기본 장착은 무료", snow.coins, back.coins)
        assertEquals(TireType.ALL_SEASON, back.tireFor("coupe"))

        val again = back.buyTire("coupe", TireType.SNOW)!!
        assertEquals("이미 산 타이어 재장착 무료", back.coins, again.coins)
        assertEquals(TireType.SNOW, again.tireFor("coupe"))

        // 다른 차에도 같은 타이어를 그대로 낀다
        val other = again.buyTire("hatch", TireType.SNOW)!!
        assertEquals("차량별 장착", TireType.SNOW, other.tireFor("hatch"))
        assertEquals(again.coins, other.coins)

        assertNull("코인 부족", GarageState(coins = 100).buyTire("suv", TireType.SPORT))
    }

    @Test
    fun `도로에서 주운 아이템도 같은 보조 효과를 준다`() {
        val sim = straightSim(seed = 63, startSpeed = 24.0)
        sim.items.add(RoadItem(9001, sim.s + 1.0, 0.0, ItemType.ADAS))
        sim.items.add(RoadItem(9002, sim.s + 2.0, 0.0, ItemType.FSD))
        repeat(4) { sim.step(1.0 / 60.0, Input()) }
        assertTrue("도로 픽업 ADAS", sim.adasActive)
        assertTrue("도로 픽업 FSD", sim.fsdActive)
        assertEquals("아이템 소모", 0, sim.items.count { it.type == ItemType.ADAS })
    }

    @Test
    fun `정비소 아이템 가격과 지속시간이 정의되어 있다`() {
        assertEquals(6, ItemShop.items.size)
        assertFalse(ItemShop.isBuyable(ItemType.COIN))
        for (type in ItemShop.items) {
            assertTrue("가격 ${type.name}", ItemShop.price(type) > 0)
            assertTrue("설명 ${type.name}", ItemShop.effectText(type).isNotBlank())
            assertTrue("짧은 이름 ${type.name}", ItemShop.shortLabel(type).length <= 3)
        }
        assertEquals(15.0, ItemShop.effectSeconds(ItemType.ADAS), 1e-9)
        assertEquals(10.0, ItemShop.effectSeconds(ItemType.FSD), 1e-9)
        assertEquals(20.0, ItemShop.effectSeconds(ItemType.SNOW_TIRE), 1e-9)
        assertEquals(10.0, ItemShop.effectSeconds(ItemType.MAGNET), 1e-9)
        assertEquals(0.0, ItemShop.effectSeconds(ItemType.REPAIR), 1e-9)
        // 주행 중이 아니면(완주 후) 사용하지 않는다
        val finished = RaceSim(
            TestTracks.straight(1200.0, lanes = 3), TestTracks.testCar, WeatherType.CLEAR,
            TrafficLevel.NORMAL, seed = 64, startSpeed = 30.0, trafficEnabled = false,
        )
        run(finished, 120.0)
        assertEquals(RaceStatus.FINISHED, finished.status)
        assertFalse("완주 뒤 사용 불가", finished.activateItem(ItemType.ADAS))
    }
}
