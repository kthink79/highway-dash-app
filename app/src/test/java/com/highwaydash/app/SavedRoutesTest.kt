package com.highwaydash.app

import com.highwaydash.app.route.Place
import com.highwaydash.app.route.SavedRoute
import com.highwaydash.app.route.SavedRouteCodec
import com.highwaydash.app.route.SavedRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.4.0 검증: 사용자가 등록한 구간의 저장·목록·중복·삭제와 저장 문자열 왕복.
 * (실제 SharedPreferences 입출력만 [com.highwaydash.app.ui.SavedRouteStore] 가 맡고,
 * 목록을 다루는 규칙은 모두 [SavedRoutes]·[SavedRouteCodec] 의 순수 로직이다.)
 */
class SavedRoutesTest {

    private val gangnam = Place("강남역", 37.4979, 127.0276, "서울 강남")
    private val pangyo = Place("판교", 37.3948, 127.1112, "경기 성남")
    private val suwon = Place("수원역", 37.2657, 127.0002, "경기 수원")

    @Test
    fun `출발·도착이 같으면 저장하지 않는다`() {
        assertFalse(SavedRoutes.canSave(gangnam, gangnam))
        assertFalse("좌표만 같아도 같은 지점", SavedRoutes.canSave(gangnam, Place("다른이름", 37.4979, 127.0276)))
        assertTrue(SavedRoutes.canSave(gangnam, pangyo))
        assertFalse("좌표가 이상하면 저장 불가", SavedRoutes.canSave(gangnam, Place("X", Double.NaN, 127.0)))
        assertFalse("범위 밖", SavedRoutes.canSave(gangnam, Place("X", 91.0, 127.0)))
        assertEquals("같은 지점은 저장되지 않는다", 0, SavedRoutes.upsert(emptyList(), SavedRoutes.of(gangnam, gangnam)).size)
        assertEquals(1, SavedRoutes.upsert(emptyList(), SavedRoutes.of(gangnam, suwon)).size)
    }

    @Test
    fun `저장하면 목록에 쌓이고 최근 것이 위로 온다`() {
        var list = emptyList<SavedRoute>()
        list = SavedRoutes.upsert(list, SavedRoutes.of(gangnam, pangyo, 24_000.0, now = 1000L))
        assertEquals(1, list.size)
        assertEquals("강남역 → 판교", list[0].label)
        assertEquals(gangnam.lat, list[0].from.lat, 1e-9)
        assertEquals(pangyo.lon, list[0].to.lon, 1e-9)

        list = SavedRoutes.upsert(list, SavedRoutes.of(pangyo, suwon, 12_500.0, now = 2000L))
        assertEquals(2, list.size)
        assertEquals("최근 저장이 위", "판교 → 수원역", list[0].label)

        // 목록 조회: 이름으로도 찾을 수 있다
        assertTrue(list.any { it.fromName == "강남역" })
        assertEquals("24.0km", list.first { it.fromName == "강남역" }.distanceLabel)
    }

    @Test
    fun `같은 구간을 다시 저장하면 중복되지 않고 갱신된다`() {
        var list = SavedRoutes.upsert(emptyList(), SavedRoutes.of(gangnam, pangyo, 20_000.0, now = 1000L))
        list = SavedRoutes.upsert(list, SavedRoutes.of(pangyo, suwon, 12_000.0, now = 2000L))
        // 좌표는 같고 이름만 살짝 다른 같은 구간(검색 결과 표기 차이)
        val again = Place("강남역(2호선)", gangnam.lat, gangnam.lon)
        list = SavedRoutes.upsert(list, SavedRoutes.of(again, pangyo, 25_000.0, now = 3000L))
        assertEquals("중복 저장 없음", 2, list.size)
        val saved = list.first { it.fromName.startsWith("강남역") }
        assertEquals("최근 값으로 갱신", 25_000.0, saved.distanceMeters, 1e-9)
        assertEquals("갱신된 시각", 3000L, saved.savedAt)
        assertEquals("맨 위로", "강남역(2호선) → 판교", list[0].label)

        // 같은 구간의 식별자는 좌표로 정해진다
        assertEquals(SavedRoutes.of(gangnam, pangyo).id, SavedRoutes.of(again, pangyo).id)
        assertNotEquals(SavedRoutes.of(gangnam, pangyo).id, SavedRoutes.of(pangyo, gangnam).id)
    }

    @Test
    fun `삭제하면 그 구간만 빠진다`() {
        var list = SavedRoutes.upsert(emptyList(), SavedRoutes.of(gangnam, pangyo, 0.0, now = 1000L))
        list = SavedRoutes.upsert(list, SavedRoutes.of(pangyo, suwon, 0.0, now = 2000L))
        val target = list.first { it.fromName == "강남역" }
        list = SavedRoutes.remove(list, target.id)
        assertEquals(1, list.size)
        assertEquals("판교", list[0].fromName)
        // 없는 id 를 지워도 목록이 망가지지 않는다
        assertEquals(1, SavedRoutes.remove(list, "없는-id").size)
        assertEquals("빈 id 는 무시", 1, SavedRoutes.remove(list, target.id).size)
    }

    @Test
    fun `저장 구간은 최대 개수까지만 남는다`() {
        var list = emptyList<SavedRoute>()
        repeat(SavedRoutes.MAX + 5) { i ->
            val a = Place("출발$i", 37.0 + i * 0.01, 127.0)
            val b = Place("도착$i", 38.0 + i * 0.01, 128.0)
            list = SavedRoutes.upsert(list, SavedRoutes.of(a, b, 0.0, now = 1000L + i))
        }
        assertEquals(SavedRoutes.MAX, list.size)
        assertEquals("가장 최근 것이 남는다", "출발${SavedRoutes.MAX + 4}", list[0].fromName)
    }

    @Test
    fun `저장 문자열로 왕복해도 정보가 그대로다`() {
        val list = listOf(
            SavedRoutes.of(gangnam, pangyo, 24_321.0, now = 1700000000000L),
            SavedRoutes.of(suwon, Place("오산", 37.1498, 127.0696), 9_400.0, now = 1700000001000L),
        )
        val decoded = SavedRouteCodec.decode(SavedRouteCodec.encode(list))
        assertEquals(2, decoded.size)
        assertEquals("수원역 → 오산", decoded[0].label)
        assertEquals(9_400.0, decoded[0].distanceMeters, 1e-6)
        assertTrue(Math.abs(127.0276 - decoded[1].fromLon) < 1e-5)
        assertTrue(Math.abs(37.3948 - decoded[1].toLat) < 1e-5)
        assertEquals(1700000000000L, decoded[1].savedAt)

        // 앱을 껐다 켠 경우처럼 빈 저장값도 안전하다
        assertEquals(0, SavedRouteCodec.decode(null).size)
        assertEquals(0, SavedRouteCodec.decode("").size)
        assertEquals(0, SavedRouteCodec.decode("v|1").size)
        // 망가진 줄은 건너뛴다
        assertEquals(0, SavedRouteCodec.decode("v|1\nroute|이상한|줄").size)
    }

    @Test
    fun `이름에 구분자가 들어가도 줄이 깨지지 않는다`() {
        val odd = Place("강남|역\n이름", 37.4979, 127.0276)
        val route = SavedRoutes.of(odd, pangyo, 1000.0, now = 5L)
        val decoded = SavedRouteCodec.decode(SavedRouteCodec.encode(listOf(route)))
        assertEquals(1, decoded.size)
        assertFalse("구분자 제거", decoded[0].fromName.contains('|'))
        assertFalse(decoded[0].fromName.contains('\n'))
        assertEquals("좌표는 유지", 37.4979, decoded[0].fromLat, 1e-9)
    }
}
