package com.highwaydash.app.ui

/**
 * 화면 상태와 시스템 뒤로가기 규칙.
 *
 * v0.9.1: 메뉴를 "주행 · 차고 · 드라이버 · 기록" 네 탭으로 정리했다. 주행(HOME)은 코스·차량·
 * 드라이버와 조건을 한 화면에서 고르고 곧바로 달리는 허브이고, 흩어져 있던 준비 화면(PREP)은
 * 없앴다. 주행·결과는 탭 없이 전체 화면을 쓰는 몰입 화면이다.
 *
 * 안드로이드 뒤로가기(제스처·버튼)가 앱을 곧바로 끝내 버리지 않도록, 화면마다 돌아갈 곳을 정한다.
 * 특히 주행 중에는 앱을 닫지 않고 일시정지 메뉴로 보낸다. 규칙은 화면·오버레이 여부만 보는
 * 순수 함수라 JVM 단위 테스트로 회귀를 막는다.
 */
internal enum class Screen { HOME, RACE, RESULT, DRIVER, GARAGE, RECORDS }

/** 하단 탭 4개. 주행·결과 화면에서는 탭을 감춘다(몰입). */
internal enum class MainTab(val label: String, val icon: String) {
    DRIVE("주행", "🏁"),
    GARAGE("차고", "🔧"),
    DRIVER("드라이버", "🧑‍✈️"),
    RECORDS("기록", "📋");

    companion object {

        /** 이 화면이 속한 탭. 주행·결과처럼 탭 없이 보는 화면은 null. */
        fun of(screen: Screen): MainTab? = when (screen) {
            Screen.HOME -> DRIVE
            Screen.GARAGE -> GARAGE
            Screen.DRIVER -> DRIVER
            Screen.RECORDS -> RECORDS
            Screen.RACE, Screen.RESULT -> null
        }

        /** 탭을 누르면 여는 화면. */
        fun screenOf(tab: MainTab): Screen = when (tab) {
            DRIVE -> Screen.HOME
            GARAGE -> Screen.GARAGE
            DRIVER -> Screen.DRIVER
            RECORDS -> Screen.RECORDS
        }
    }
}

/** 홈 위에 겹쳐 여는 시트(바텀 시트). 뒤로가기는 이 시트부터 닫는다. */
internal enum class AppSheet { BGM, CONDITIONS, HELP }

internal enum class BackAction {
    /** 열려 있는 검색·시트·확인 창을 먼저 닫는다. */
    DISMISS_OVERLAY,

    /** 주행 중: 앱을 닫지 않고 일시정지 메뉴로 전환한다. */
    PAUSE_RACE,

    /** 그 밖의 화면: 홈(주행)으로 돌아간다. */
    GO_HOME,
}

internal object BackRules {

    fun decide(screen: Screen, overlayOpen: Boolean): BackAction = when {
        overlayOpen -> BackAction.DISMISS_OVERLAY
        screen == Screen.RACE -> BackAction.PAUSE_RACE
        else -> BackAction.GO_HOME
    }

    /** 화면 전환이 실제로 일어나는지(이미 홈이면 false). */
    fun changesScreen(screen: Screen, action: BackAction): Boolean =
        action == BackAction.GO_HOME && screen != Screen.HOME
}
