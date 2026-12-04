package com.highwaydash.app

import com.highwaydash.app.ui.BackAction
import com.highwaydash.app.ui.BackRules
import com.highwaydash.app.ui.HomeCta
import com.highwaydash.app.ui.HomeCtaAction
import com.highwaydash.app.ui.MainTab
import com.highwaydash.app.ui.RaceHud
import com.highwaydash.app.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.9.1 검증: 메뉴 구조(탭 4개) · 홈 큰 버튼 · 주행 HUD 한 줄 배지.
 *
 * UI 를 그리지 않아도 되는 규칙만 순수 함수로 빼 두었으므로 JVM 테스트로 회귀를 막는다.
 */
class V091UiTest {

    // ---------------------------------------------------------------- 하단 탭

    @Test
    fun `하단 탭은 주행 차고 드라이버 기록 네 개다`() {
        assertEquals(4, MainTab.entries.size)
        assertEquals(
            listOf("주행", "차고", "드라이버", "기록"),
            MainTab.entries.map { it.label },
        )
        for (tab in MainTab.entries) {
            assertTrue("${tab.label}: 아이콘", tab.icon.isNotBlank())
        }
    }

    @Test
    fun `탭과 화면은 서로 왕복한다`() {
        assertEquals(Screen.HOME, MainTab.screenOf(MainTab.DRIVE))
        assertEquals(Screen.GARAGE, MainTab.screenOf(MainTab.GARAGE))
        assertEquals(Screen.DRIVER, MainTab.screenOf(MainTab.DRIVER))
        assertEquals(Screen.RECORDS, MainTab.screenOf(MainTab.RECORDS))
        for (tab in MainTab.entries) {
            assertEquals(tab, MainTab.of(MainTab.screenOf(tab)))
        }
    }

    @Test
    fun `주행과 결과 화면에는 탭을 감춘다`() {
        assertNull(MainTab.of(Screen.RACE))
        assertNull(MainTab.of(Screen.RESULT))
        assertNotNull(MainTab.of(Screen.HOME))
    }

    @Test
    fun `탭 화면에서 뒤로가기는 주행으로 돌아간다`() {
        for (tab in MainTab.entries) {
            val screen = MainTab.screenOf(tab)
            if (screen == Screen.HOME) {
                assertFalse(BackRules.changesScreen(screen, BackAction.GO_HOME))
            } else {
                assertEquals(BackAction.GO_HOME, BackRules.decide(screen, overlayOpen = false))
                assertTrue("$tab → 주행", BackRules.changesScreen(screen, BackAction.GO_HOME))
            }
        }
        // 시트·검색창이 열려 있으면 화면보다 먼저 닫는다.
        assertEquals(
            BackAction.DISMISS_OVERLAY,
            BackRules.decide(Screen.HOME, overlayOpen = true),
        )
    }

    // ---------------------------------------------------------------- 홈 큰 버튼

    @Test
    fun `코스가 없으면 큰 버튼은 코스 찾기다`() {
        assertEquals(HomeCtaAction.LOAD_COURSES, HomeCta.action(loading = false, hasCourses = false))
        assertEquals("코스 찾기", HomeCta.label(loading = false, hasCourses = false))
        assertTrue(HomeCta.enabled(loading = false))
    }

    @Test
    fun `코스가 준비되면 큰 버튼 한 번으로 주행을 시작한다`() {
        assertEquals(HomeCtaAction.START_RACE, HomeCta.action(loading = false, hasCourses = true))
        assertEquals("주행 시작", HomeCta.label(loading = false, hasCourses = true))
    }

    @Test
    fun `경로를 계산하는 동안에는 누를 수 없다`() {
        assertEquals(HomeCtaAction.NONE, HomeCta.action(loading = true, hasCourses = false))
        assertEquals(HomeCtaAction.NONE, HomeCta.action(loading = true, hasCourses = true))
        assertEquals("경로 계산 중…", HomeCta.label(loading = true, hasCourses = true))
        assertFalse(HomeCta.enabled(loading = true))
    }

    @Test
    fun `버튼 아래 한 줄은 고른 코스를 요약한다`() {
        assertEquals(
            "코스 1 · 8.2km · 난이도 상 · 내 최고 1:42.3",
            HomeCta.caption(
                hasCourses = true,
                courseLabel = "코스 1",
                distanceKm = "8.2km",
                gradeLabel = "난이도 상",
                bestTime = "1:42.3",
            ),
        )
        // 기록이 없으면 최고 기록은 빠진다.
        assertEquals(
            "코스 2 · 12.0km",
            HomeCta.caption(hasCourses = true, courseLabel = "코스 2", distanceKm = "12.0km"),
        )
        assertEquals(
            "출발·도착을 정하면 실제 도로로 코스 3개를 만듭니다",
            HomeCta.caption(hasCourses = false),
        )
    }

    // ---------------------------------------------------------------- 주행 HUD

    @Test
    fun `HUD 기본 배지는 날씨와 차선 둘뿐이다`() {
        val chips = RaceHud.chips(
            weatherIcon = "☀",
            weatherLabel = "맑음",
            lanes = 3,
            baseLanes = 3,
            unpaved = false,
        )
        assertEquals(2, chips.size)
        assertEquals("☀ 맑음", chips[0].text)
        assertEquals(RaceHud.Tone.WEATHER, chips[0].tone)
        assertEquals("3차선", chips[1].text)
        assertEquals(RaceHud.Tone.LANES, chips[1].tone)
    }

    @Test
    fun `차선이 늘어난 구간은 별도 색으로 표시한다`() {
        val chips = RaceHud.chips(
            weatherIcon = "🌧",
            weatherLabel = "비",
            lanes = 4,
            baseLanes = 3,
            unpaved = false,
        )
        assertEquals(RaceHud.Tone.LANES_WIDE, chips[1].tone)
    }

    @Test
    fun `필요한 배지만 정해진 순서로 붙는다`() {
        val chips = RaceHud.chips(
            weatherIcon = "☀",
            weatherLabel = "맑음",
            lanes = 2,
            baseLanes = 3,
            unpaved = true,
            surfaceIcon = "🪨",
            surfaceLabel = "비포장",
            night = true,
            headlightsOn = true,
            hazardText = "⛈ 돌발 폭우 120m",
            ghostText = "👻 1.2초 앞섬",
            ghostAhead = true,
            assists = listOf("🛡 반자율 5s", "❄ 스노우 3s"),
        )
        assertEquals(
            listOf(
                RaceHud.Tone.WEATHER,
                RaceHud.Tone.LANES,
                RaceHud.Tone.SURFACE,
                RaceHud.Tone.NIGHT,
                RaceHud.Tone.HAZARD,
                RaceHud.Tone.AHEAD,
                RaceHud.Tone.ASSIST,
                RaceHud.Tone.ASSIST,
            ),
            chips.map { it.tone },
        )
        assertEquals("💡 헤드라이트 ON", chips[3].text)
        assertEquals("👻 1.2초 앞섬", chips[5].text)
        assertEquals("🛡 반자율 5s", chips[6].text)
    }

    @Test
    fun `고스트에게 뒤지면 뒤짐 색으로 표시한다`() {
        val chips = RaceHud.chips(
            weatherIcon = "☀",
            weatherLabel = "맑음",
            lanes = 3,
            baseLanes = 3,
            unpaved = false,
            ghostText = "👻 0.8초 뒤짐",
            ghostAhead = false,
        )
        assertEquals(RaceHud.Tone.BEHIND, chips.last().tone)
    }

    @Test
    fun `밤이 아니면 헤드라이트 배지가 없다`() {
        val chips = RaceHud.chips(
            weatherIcon = "☀",
            weatherLabel = "맑음",
            lanes = 3,
            baseLanes = 3,
            unpaved = false,
            night = false,
            headlightsOn = false,
        )
        assertTrue(chips.none { it.tone == RaceHud.Tone.NIGHT })
    }
}
