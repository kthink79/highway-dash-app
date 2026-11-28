package com.highwaydash.app.game

import androidx.compose.ui.graphics.Color

/**
 * 드라이버 패시브 스킬. 실제 주행 물리·보상 계산에 그대로 반영된다.
 */
enum class DriverPassive(val label: String, val icon: String) {
    NONE("패시브 없음", "–"),
    NITRO_CHARGE("니트로 충전", "⚡"),
    NEAR_MISS("아슬아슬 추월", "✧"),
    WEATHER_GRIP("악천후 그립", "☂"),
    DURABILITY("차체 내구", "🛡"),
}

/** 프로필 프레임(꾸미기). */
enum class ProfileFrame(val label: String, val accent: Color) {
    CARBON("카본", Color(0xFF94A3B8)),
    NEON("네온", Color(0xFF22D3EE)),
    GOLD("골드", Color(0xFFFBBF24)),
    CRIMSON("크림슨", Color(0xFFF43F5E)),
}

/**
 * 드라이버 한 명. 패시브 값은 [RaceSim]이 실제로 읽는다.
 *
 * @param nitroMul 니트로 충전량 배율
 * @param nearMissCoinMul 아슬아슬 추월 코인 배율
 * @param weatherGripBonus 비·눈·강풍에서 접지력 보정(0.4 = +40%)
 * @param durabilityMul 최대 내구도·수리 효율 배율
 */
data class DriverSpec(
    val id: String,
    val name: String,
    val romanized: String,
    val role: String,
    val passive: DriverPassive,
    val passiveText: String,
    /** app/src/main/res/drawable-nodpi/ 에 둔 초상화 파일 이름(확장자 제외). */
    val portrait: String,
    val accent: Color,
    val carHint: String,
    val quoteStart: String,
    val quoteFinish: String,
    val bio: String,
    val nitroMul: Double = 1.0,
    val nearMissCoinMul: Double = 1.0,
    val weatherGripBonus: Double = 0.0,
    val durabilityMul: Double = 1.0,
) {
    val hasPassive: Boolean get() = passive != DriverPassive.NONE

    /** 비·눈·강풍처럼 노면이 나쁠 때의 패시브 접지 보정. */
    fun gripBonusFor(weather: WeatherType): Double =
        if (weatherGripBonus > 0.0 && weather != WeatherType.CLEAR) weatherGripBonus else 0.0
}

/** v0.3.0 확정 드라이버 4명 + 무패시브(테스트·기본값). */
object DriverRoster {

    val NONE = DriverSpec(
        id = "none",
        name = "무명 드라이버",
        romanized = "Nobody",
        role = "테스트",
        passive = DriverPassive.NONE,
        passiveText = "패시브 없음",
        portrait = "",
        accent = Color(0xFF94A3B8),
        carHint = "아무 차량",
        quoteStart = "",
        quoteFinish = "",
        bio = "",
    )

    val KAI = DriverSpec(
        id = "kai",
        name = "카이",
        romanized = "KAI",
        role = "야간 스프린터",
        passive = DriverPassive.NITRO_CHARGE,
        passiveText = "니트로 충전 속도 +25%",
        portrait = "driver_kai",
        accent = Color(0xFFF43F5E),
        carHint = "스포츠 쿠페·머슬카",
        quoteStart = "도시의 불빛이 꺼질 때까지 달린다.",
        quoteFinish = "이 정도면, 오늘 밤은 내 거다.",
        bio = "서울의 야간 도로를 무대로 삼는 스프린터. 붉은 가죽 재킷과 헬멧이 트레이드마크다. " +
            "추월 직후의 니트로 충전을 누구보다 빠르게 끌어올린다.",
        nitroMul = 1.25,
    )

    val SERA = DriverSpec(
        id = "sera",
        name = "세라",
        romanized = "SERA",
        role = "정밀 라인 설계자",
        passive = DriverPassive.NEAR_MISS,
        passiveText = "아슬아슬 추월 점수·코인 ×1.5",
        portrait = "driver_sera",
        accent = Color(0xFF38BDF8),
        carHint = "시티 해치·전동 SUV",
        quoteStart = "틈은 만들어지는 게 아니라, 읽는 거야.",
        quoteFinish = "계산대로. 한 대도 놓치지 않았어.",
        bio = "은발의 포니테일과 블루 슈트. 차량과 차량 사이 간격을 밀리미터 단위로 읽어 " +
            "아슬아슬한 라인을 골라 지나간다. 스치는 순간의 보상이 남다르다.",
        nearMissCoinMul = 1.5,
    )

    val DOYUN = DriverSpec(
        id = "doyun",
        name = "도윤",
        romanized = "DOYUN",
        role = "악천후 스페셜리스트",
        passive = DriverPassive.WEATHER_GRIP,
        passiveText = "비·눈·강풍에서 그립·안정성 +40%",
        portrait = "driver_doyun",
        accent = Color(0xFFF59E0B),
        carHint = "전동 SUV",
        quoteStart = "비가 오면, 내 차례지.",
        quoteFinish = "젖은 노면도 결국은 도로일 뿐.",
        bio = "폭우 속에서도 흔들림 없는 스티어링. 오렌지 패널의 방수 재킷을 입고 " +
            "빗길·눈길·측풍에서 접지력을 되찾는다. 가족을 태우는 드라이버의 안정감.",
        weatherGripBonus = 0.40,
    )

    val RENA = DriverSpec(
        id = "rena",
        name = "레나",
        romanized = "RENA",
        role = "차체 관리 전문가",
        passive = DriverPassive.DURABILITY,
        passiveText = "최대 내구도·수리 효율 +30%",
        portrait = "driver_rena",
        accent = Color(0xFFE11D48),
        carHint = "머슬카·SUV",
        quoteStart = "부딪혀도, 끝까지 간다.",
        quoteFinish = "차는 아직 멀쩡해. 다음 코스 가자.",
        bio = "레드 보브 헤어와 골드 트림. 사장교를 배경으로 차를 관리해 온 정비사 출신. " +
            "차체가 버틸 수 있는 한계를 스스로 끌어올린다.",
        durabilityMul = 1.30,
    )

    val all: List<DriverSpec> = listOf(KAI, SERA, DOYUN, RENA)

    val default: DriverSpec = KAI

    fun byId(id: String?): DriverSpec = all.firstOrNull { it.id == id } ?: default

    fun frameById(id: String?): ProfileFrame = ProfileFrame.entries.firstOrNull { it.name == id } ?: ProfileFrame.NEON

    /** 칭호 목록(꾸미기). */
    val titles: List<String> = listOf(
        "새내기", "야간 주행자", "라인 헌터", "빗길 지배자",
        "코스 마스터", "하이웨이 대시",
    )
}
