package com.highwaydash.app.ui

/**
 * v0.5.0: 화면 상태와 시스템 뒤로가기 규칙.
 *
 * 안드로이드 뒤로가기(제스처·버튼)가 앱을 곧바로 끝내 버리지 않도록, 화면마다 돌아갈 곳을 정한다.
 * 특히 주행 중에는 앱을 닫지 않고 일시정지 메뉴로 보낸다. 규칙은 화면·오버레이 여부만 보는
 * 순수 함수라 JVM 단위 테스트로 회귀를 막는다.
 */
internal enum class Screen { HOME, PREP, RACE, RESULT, DRIVER, GARAGE }

internal enum class BackAction {
    /** 열려 있는 검색·기록·확인 창을 먼저 닫는다. */
    DISMISS_OVERLAY,

    /** 주행 중: 앱을 닫지 않고 일시정지 메뉴로 전환한다. */
    PAUSE_RACE,

    /** 그 밖의 화면: 홈(구간 선택)으로 돌아간다. */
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
