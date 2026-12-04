package com.highwaydash.app

import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.route.Place
import com.highwaydash.app.route.SavedRouteCodec
import com.highwaydash.app.route.SavedRoutes
import com.highwaydash.app.ui.BackAction
import com.highwaydash.app.ui.BackRules
import com.highwaydash.app.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * v0.5.0 검증 1: 시스템 뒤로가기 규칙 — 주행 중에는 앱을 닫지 않고 일시정지, 그 밖에는 홈으로,
 * 열린 창이 있으면 그 창부터 닫는다.
 * 검증 2: 기계용 숫자 포맷이 기기 언어(소수점 쉼표)에 흔들리지 않아 저장 기록이 살아남는다.
 */
class BackAndLocaleTest {

    @Test
    fun `주행 중 뒤로가기는 일시정지 메뉴로 보낸다`() {
        assertEquals(BackAction.PAUSE_RACE, BackRules.decide(Screen.RACE, overlayOpen = false))
        assertFalse("일시정지는 화면을 바꾸지 않는다", BackRules.changesScreen(Screen.RACE, BackAction.PAUSE_RACE))
    }

    @Test
    fun `그 밖의 화면 뒤로가기는 홈으로 돌아간다`() {
        for (s in listOf(Screen.RESULT, Screen.DRIVER, Screen.GARAGE, Screen.RECORDS)) {
            assertEquals(BackAction.GO_HOME, BackRules.decide(s, overlayOpen = false))
            assertTrue("$s → 홈", BackRules.changesScreen(s, BackAction.GO_HOME))
        }
        // 이미 홈이면 갈 곳이 없다(앱 종료 동작으로 넘긴다).
        assertEquals(BackAction.GO_HOME, BackRules.decide(Screen.HOME, overlayOpen = false))
        assertFalse(BackRules.changesScreen(Screen.HOME, BackAction.GO_HOME))
    }

    @Test
    fun `열린 창은 화면보다 먼저 닫는다`() {
        for (s in Screen.entries) {
            assertEquals(
                "오버레이 우선: $s",
                BackAction.DISMISS_OVERLAY,
                BackRules.decide(s, overlayOpen = true),
            )
        }
    }

    @Test
    fun `기계용 숫자는 소수점 쉼표 로케일에서도 점을 쓴다`() {
        val original = Locale.getDefault()
        try {
            for (locale in listOf(Locale.FRANCE, Locale.GERMANY, Locale.KOREA)) {
                Locale.setDefault(locale)
                assertEquals("${locale}: 소수점", "1234.50", NumFmt.fixed(1234.5, 2))
                assertEquals("${locale}: 좌표 키", "37.49790", NumFmt.fixed(37.4979, 5))
                assertEquals("${locale}: 정수", "1235", NumFmt.int(1234.5))
                assertEquals("${locale}: 시간", "1:05.2", NumFmt.clock(65.2))
                assertEquals("${locale}: NaN", "0", NumFmt.fixed(Double.NaN, 2))
                assertEquals("${locale}: 무한대", "0", NumFmt.int(Double.POSITIVE_INFINITY))
            }
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `저장 구간은 소수점 쉼표 기기에서도 다시 읽힌다`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            val from = Place("강남역", 37.4979, 127.0276)
            val to = Place("판교", 37.3948, 127.1112)
            val saved = SavedRoutes.of(from, to, distanceMeters = 24_315.7, now = 1_700_000_000_000L)
            val raw = SavedRouteCodec.encode(listOf(saved))
            assertFalse("쉼표 소수점 금지", raw.contains("37,49790"))
            val back = SavedRouteCodec.decode(raw)
            assertEquals(1, back.size)
            assertEquals(saved.key, back[0].key)
            assertEquals(24_315.7, back[0].distanceMeters, 1e-6)
            assertEquals("24.3km", back[0].distanceLabel)
        } finally {
            Locale.setDefault(original)
        }
    }
}
