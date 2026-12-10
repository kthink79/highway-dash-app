package com.highwaydash.app.ui

/**
 * v0.9.1 UI 규칙 모음 — 화면을 띄우지 않고 JVM 단위 테스트로 검증하는 순수 함수들.
 *
 * 홈의 큰 버튼 문구/동작과, 주행 HUD 에 올릴 배지 목록을 여기서만 결정한다.
 * Compose 를 쓰지 않으므로 `./gradlew testDebugUnitTest` 에서 그대로 돈다.
 */

/** 홈 화면 큰 버튼이 하는 일. */
internal enum class HomeCtaAction {
    /** 아직 코스가 없다 → 실제 도로에서 코스 3개를 찾는다. */
    LOAD_COURSES,

    /** 코스가 준비됐다 → 바로 주행을 시작한다. */
    START_RACE,

    /** 경로를 계산하는 중 → 누를 수 없다. */
    NONE,
}

internal object HomeCta {

    fun action(loading: Boolean, hasCourses: Boolean): HomeCtaAction = when {
        loading -> HomeCtaAction.NONE
        hasCourses -> HomeCtaAction.START_RACE
        else -> HomeCtaAction.LOAD_COURSES
    }

    fun label(loading: Boolean, hasCourses: Boolean): String = when {
        loading -> "경로 계산 중…"
        hasCourses -> "주행 시작"
        else -> "코스 찾기"
    }

    fun enabled(loading: Boolean): Boolean = !loading

    /** 버튼 바로 위 한 줄 — 지금 달릴 코스를 한눈에. */
    fun caption(
        hasCourses: Boolean,
        courseLabel: String? = null,
        distanceKm: String? = null,
        gradeLabel: String? = null,
        bestTime: String? = null,
    ): String {
        if (!hasCourses) return "출발·도착을 정하면 실제 도로로 코스 3개를 만듭니다"
        val parts = listOfNotNull(courseLabel, distanceKm, gradeLabel, bestTime?.let { "내 최고 $it" })
        return parts.joinToString(" · ")
    }
}

/**
 * 주행 HUD 배지 — v0.9.1 에서 여러 줄로 흩어져 있던 날씨·차선·노면·야간·돌발·고스트·보조
 * 배지를 **한 줄**로 합치기 위한 규칙. 화면을 가리지 않도록 필요한 것만, 정해진 순서로 낸다.
 */
internal object RaceHud {

    internal enum class Tone {
        /** v0.9.4: BGM 온/오프 스위치(누르면 켜고 끈다). */
        BGM,
        WEATHER,
        LANES,
        LANES_WIDE,
        SURFACE,
        NIGHT,
        HAZARD,
        AHEAD,
        BEHIND,
        ASSIST,
    }

    internal data class Chip(val text: String, val tone: Tone)

    fun chips(
        weatherIcon: String,
        weatherLabel: String,
        lanes: Int,
        baseLanes: Int,
        unpaved: Boolean,
        surfaceIcon: String = "",
        surfaceLabel: String = "",
        night: Boolean = false,
        headlightsOn: Boolean = false,
        hazardText: String? = null,
        ghostText: String? = null,
        ghostAhead: Boolean = false,
        assists: List<String> = emptyList(),
        /**
         * v0.9.4: BGM 이 켜져 있는지. null 이면 칩을 넣지 않는다(플레이어가 없는 화면).
         * 맨 앞에 두어 날씨·차선 배지가 넘쳐도 항상 화면에 보인다.
         */
        bgmOn: Boolean? = null,
    ): List<Chip> {
        val out = ArrayList<Chip>(9)
        if (bgmOn != null) out.add(Chip(if (bgmOn) "🎵 BGM" else "🔇 BGM", Tone.BGM))
        out.add(Chip("$weatherIcon $weatherLabel", Tone.WEATHER))
        out.add(
            Chip(
                "${lanes}차선",
                if (lanes > baseLanes) Tone.LANES_WIDE else Tone.LANES,
            )
        )
        if (unpaved) out.add(Chip("$surfaceIcon $surfaceLabel", Tone.SURFACE))
        if (night) out.add(Chip(if (headlightsOn) "💡 헤드라이트 ON" else "💡 OFF", Tone.NIGHT))
        if (hazardText != null) out.add(Chip(hazardText, Tone.HAZARD))
        if (ghostText != null) out.add(Chip(ghostText, if (ghostAhead) Tone.AHEAD else Tone.BEHIND))
        for (a in assists) out.add(Chip(a, Tone.ASSIST))
        return out
    }
}

/**
 * v0.9.2: 주행 시점(1인칭 ↔ 3인칭) 규칙.
 *
 * 기본값은 지금까지처럼 3인칭이고, 한 번 바꾸면 앱을 끄기 전까지 그 선택을 기억한다
 * ([lastFirstPerson]). 버튼 문구·다음 상태는 순수 함수라 JVM 테스트로 고정한다.
 */
internal object CameraMode {

    /** 기본 시점은 3인칭(기존과 동일). */
    const val DEFAULT_FIRST_PERSON = false

    /** 마지막으로 고른 시점(앱 실행 중 기억). 주행을 새로 시작해도 유지된다. */
    var lastFirstPerson: Boolean = DEFAULT_FIRST_PERSON

    /** 버튼에 짧게 적는 글자 — 한 손으로 누를 때 바로 읽힌다. */
    fun shortLabel(firstPerson: Boolean): String = if (firstPerson) "1인칭" else "3인칭"

    /** 지금 화면이 어느 시점인지 알려 주는 한 줄(일시정지 메뉴·버튼 보조 문구). */
    fun label(firstPerson: Boolean): String =
        if (firstPerson) "1인칭 · 운전석 시점" else "3인칭 · 추적 시점"

    fun next(firstPerson: Boolean): Boolean = !firstPerson
}
