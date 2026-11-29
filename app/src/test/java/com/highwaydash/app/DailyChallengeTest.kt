package com.highwaydash.app

import com.highwaydash.app.game.DailyChallenge
import com.highwaydash.app.game.DailyChallenges
import com.highwaydash.app.game.DailyRecord
import com.highwaydash.app.game.DailyRecordCodec
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.route.PresetPlaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/**
 * v0.5.0 검증: 날짜로 고정되는 일일 챌린지 코스(구간·코스 번호·차량·날씨·교통)와
 * 날짜별 기록 저장 형식.
 */
class DailyChallengeTest {

    @Test
    fun `같은 날짜는 항상 같은 도전 조건을 만든다`() {
        val day = LocalDate.of(2026, 11, 29)
        val a = DailyChallenges.forDate(day)
        val b = DailyChallenges.forDate(day)
        assertEquals(a, b)
        assertEquals("2026-11-29", a.dateKey)
        assertEquals(a.routeLabel, b.routeLabel)
        assertEquals(a.courseIndex, b.courseIndex)
        assertEquals(a.carId, b.carId)
        assertEquals(a.weather, b.weather)
        assertEquals(a.traffic, b.traffic)

        // 날짜 키로 다시 계산해도 같은 조건
        assertEquals(a, DailyChallenges.forEpochDay(day.toEpochDay()))
    }

    @Test
    fun `조건은 늘 유효한 범위 안에서 고른다`() {
        for (d in 0 until 120) {
            val c = DailyChallenges.forEpochDay(20_600L + d)
            assertTrue("코스 번호: ${c.courseIndex}", c.courseIndex in 0 until DailyChallenges.COURSE_COUNT)
            assertTrue("차량: ${c.carId}", Garage.cars.any { it.id == c.carId })
            assertEquals(Garage.byId(c.carId).name, c.carName)
            assertTrue("날씨: ${c.weather}", c.weather in WeatherType.entries)
            assertTrue("교통: ${c.traffic}", c.traffic in TrafficLevel.entries)
            assertTrue("구간: ${c.routeLabel}", PresetPlaces.routes.any { it.first.name == c.from.name && it.second.name == c.to.name })
            assertEquals(c.dateKey, LocalDate.ofEpochDay(20_600L + d).toString())
            assertTrue(c.routeLabel.contains("→"))
            assertTrue(c.courseLabel.startsWith("코스 "))
        }
    }

    @Test
    fun `날이 바뀌면 조건이 바뀌고 한 달이면 여러 코스가 나온다`() {
        val days = (0 until 30).map { DailyChallenges.forEpochDay(20_700L + it) }
        for (i in 1 until days.size) {
            val a = days[i - 1]
            val b = days[i]
            assertFalse(
                "연속된 날이 완전히 같은 조건이면 안 된다: ${a.dateKey} / ${b.dateKey}",
                a.routeLabel == b.routeLabel && a.carId == b.carId &&
                    a.weather == b.weather && a.courseIndex == b.courseIndex,
            )
        }
        assertTrue("구간 종류가 여러 개", days.map { it.routeLabel }.toSet().size >= 3)
        assertTrue("차량 종류가 여러 개", days.map { it.carId }.toSet().size >= 2)
        assertTrue("날씨가 여러 개", days.map { it.weather }.toSet().size >= 2)
        assertTrue("코스 번호가 여러 개", days.map { it.courseIndex }.toSet().size >= 2)
    }

    @Test
    fun `일일 기록은 날짜별 최고 기록만 남기고 시도 횟수를 센다`() {
        var list = emptyList<DailyRecord>()
        val day1 = record("2026-11-29", 75.0)
        var (next, improved) = DailyRecordCodec.record(list, day1)
        assertTrue(improved)
        list = next
        assertEquals(1, list.size)
        assertEquals(1, list[0].attempts)

        // 더 느린 기록: 시간은 그대로, 시도 횟수만 증가
        val slower = Day2Slower()
        var (next2, improved2) = DailyRecordCodec.record(list, slower)
        assertFalse(improved2)
        list = next2
        assertEquals(75.0, list.first { it.dateKey == "2026-11-29" }.timeSeconds, 1e-6)
        assertEquals(2, list.first { it.dateKey == "2026-11-29" }.attempts)

        // 더 빠른 기록: 갈아치우고 시도 횟수 유지
        val (next3, improved3) = DailyRecordCodec.record(list, record("2026-11-29", 71.5))
        assertTrue(improved3)
        list = next3
        assertEquals(71.5, list.first { it.dateKey == "2026-11-29" }.timeSeconds, 1e-6)
        assertEquals(3, list.first { it.dateKey == "2026-11-29" }.attempts)

        // 다른 날짜 추가 → 최근 날짜가 위
        list = DailyRecordCodec.record(list, record("2026-11-30", 80.0)).first
        assertEquals(2, list.size)
        assertEquals("2026-11-30", list[0].dateKey)
        assertEquals(71.5, DailyRecordCodec.bestOf(list, "2026-11-29")!!.timeSeconds, 1e-6)
    }

    private fun Day2Slower(): DailyRecord = record("2026-11-29", 92.0)

    private fun record(dateKey: String, time: Double): DailyRecord = DailyRecord(
        dateKey = dateKey,
        timeSeconds = time,
        grade = "A",
        carName = "스포츠 쿠페",
        routeLabel = "강남역 → 판교",
        recordedAt = 1_700_000_000_000L,
    )

    @Test
    fun `저장 문자열 왕복 — 로케일이 달라도 날짜와 시간이 유지된다`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            val list = listOf(
                record("2026-11-29", 71.5),
                record("2026-11-28", 88.25),
            )
            val raw = DailyRecordCodec.encode(list)
            assertFalse("소수점 쉼표 금지", raw.contains("71,5"))
            val back = DailyRecordCodec.decode(raw)
            assertEquals(2, back.size)
            assertEquals("2026-11-29", back[0].dateKey)
            assertEquals(71.5, back[0].timeSeconds, 1e-6)
            assertEquals(88.25, back[1].timeSeconds, 1e-6)
            assertEquals("강남역 → 판교", back[0].routeLabel)
            assertEquals(0, DailyRecordCodec.decode("garbage").size)
            assertEquals(0, DailyRecordCodec.decode(null).size)
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `연속 도전 일수를 센다`() {
        val list = listOf(
            record("2026-11-29", 70.0),
            record("2026-11-28", 72.0),
            record("2026-11-27", 74.0),
            record("2026-11-24", 80.0),
        )
        val today = LocalDate.of(2026, 11, 29).toEpochDay()
        assertEquals(3, DailyRecordCodec.streak(list, today))
        // 오늘 아직 안 달렸으면 어제까지의 연속을 센다.
        val yesterday = LocalDate.of(2026, 11, 30).toEpochDay()
        assertEquals(3, DailyRecordCodec.streak(list, yesterday))
        assertNotNull(DailyRecordCodec.bestOf(list, "2026-11-27"))
    }

    @Test
    fun `혼합 라벨이 비어 있지 않다`() {
        val c: DailyChallenge = DailyChallenges.forEpochDay(20_800L)
        assertTrue(c.conditionLabel.contains("·"))
        assertNotNull(c.weather.icon)
    }
}
