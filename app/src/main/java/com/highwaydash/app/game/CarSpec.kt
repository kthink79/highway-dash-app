package com.highwaydash.app.game

import androidx.compose.ui.graphics.Color

/**
 * 차체 형식. 3D 메시([VehicleBuilder])·차고 썸네일([CarArt3D])·2D 폴백 렌더러가 모두
 * 이 값으로 실루엣을 고른다.
 *
 * v0.9.4: 슈퍼카 · 오프로드 4x4/픽업 · 빈티지 쿠페 · 전기 GT · 트랙 레이서를 더해 9종.
 */
enum class BodyStyle { HATCH, COUPE, SUV, MUSCLE, SUPER, OFFROAD, CLASSIC, EV_GT, RACER }

/** 차량 한 대의 성능·외형. */
data class CarSpec(
    val id: String,
    val name: String,
    val tagline: String,
    val body: BodyStyle,
    val topSpeedKmh: Int,
    val accel: Double,       // m/s^2 (정지 출발 기준)
    val handling: Double,    // 0.8 ~ 1.15
    val durability: Double,  // 높을수록 충돌 피해가 적다
    val bodyColor: Color,
    val accentColor: Color,
    val lengthM: Double = 4.5,
    val widthM: Double = 1.9,
    /** v0.3.0: 타이어·서스펜션 튜닝이 올리는 노면 그립 배율(기본 1.0). */
    val grip: Double = 1.0,
    /** v0.3.0: 니트로 부스트 배율(기본 1.0). */
    val nitroBoost: Double = 1.0,
    /** v0.3.0: 니트로 소모 배율. 낮을수록 오래 간다(기본 1.0). */
    val nitroDrain: Double = 1.0,
) {
    val topSpeedMps: Double get() = topSpeedKmh / 3.6
}

object Garage {
    val cars: List<CarSpec> = listOf(
        CarSpec(
            id = "hatch",
            name = "시티 해치",
            tagline = "가볍고 민첩 · 좁은 틈 회피에 강함",
            body = BodyStyle.HATCH,
            topSpeedKmh = 250,
            accel = 8.6,
            handling = 1.12,
            durability = 0.86,
            bodyColor = Color(0xFF38BDF8),
            accentColor = Color(0xFF0EA5E9),
        ),
        CarSpec(
            id = "coupe",
            name = "스포츠 쿠페",
            tagline = "고속 안정 · 니트로 효율 최고",
            body = BodyStyle.COUPE,
            topSpeedKmh = 305,
            accel = 8.1,
            handling = 1.00,
            durability = 0.92,
            bodyColor = Color(0xFFF43F5E),
            accentColor = Color(0xFFBE123C),
        ),
        CarSpec(
            id = "suv",
            name = "전동 SUV",
            tagline = "무거운 차체 · 충돌에 가장 강함",
            body = BodyStyle.SUV,
            topSpeedKmh = 265,
            accel = 7.2,
            handling = 0.94,
            durability = 1.22,
            bodyColor = Color(0xFF34D399),
            accentColor = Color(0xFF059669),
        ),
        CarSpec(
            id = "muscle",
            name = "머슬카",
            tagline = "최고속·가속 · 조향은 둔함",
            body = BodyStyle.MUSCLE,
            topSpeedKmh = 332,
            accel = 9.3,
            handling = 0.86,
            durability = 1.02,
            bodyColor = Color(0xFFF59E0B),
            accentColor = Color(0xFFB45309),
        ),

        // ================================================================
        // v0.9.4: 차종 5종 추가 — 슈퍼카 · 오프로드 픽업 · 빈티지 쿠페 · 전기 GT · 트랙 레이서
        // (차고에서 바로 고를 수 있다. 성능·무게·조향이 서로 다른 결을 낸다)
        // ================================================================
        CarSpec(
            id = "hyper",
            name = "하이퍼 GT",
            tagline = "미드십 슈퍼카 · 폭발적 가속, 낮은 차체",
            body = BodyStyle.SUPER,
            topSpeedKmh = 356,
            accel = 10.4,
            handling = 0.94,
            durability = 0.74,
            bodyColor = Color(0xFF7C3AED),
            accentColor = Color(0xFFA78BFA),
            lengthM = 4.7,
            widthM = 2.02,
            nitroBoost = 1.08,
        ),
        CarSpec(
            id = "offroad",
            name = "오프로드 4x4",
            tagline = "픽업 트럭 · 큰 바퀴, 눈·비에 강함",
            body = BodyStyle.OFFROAD,
            topSpeedKmh = 238,
            accel = 7.6,
            handling = 0.90,
            durability = 1.38,
            bodyColor = Color(0xFFB45309),
            accentColor = Color(0xFFFBBF24),
            lengthM = 5.4,
            widthM = 2.06,
            grip = 1.12,
        ),
        CarSpec(
            id = "classic",
            name = "빈티지 쿠페",
            tagline = "클래식 머슬 · 묵직한 직선, 부드러운 조향",
            body = BodyStyle.CLASSIC,
            topSpeedKmh = 292,
            accel = 8.4,
            handling = 0.96,
            durability = 0.98,
            bodyColor = Color(0xFF0E7490),
            accentColor = Color(0xFFE2E8F0),
            lengthM = 4.9,
            widthM = 1.94,
            grip = 0.98,
        ),
        CarSpec(
            id = "evgt",
            name = "일렉트릭 GT",
            tagline = "전기 세단 GT · 조용하고 정밀한 코너링",
            body = BodyStyle.EV_GT,
            topSpeedKmh = 328,
            accel = 9.8,
            handling = 1.06,
            durability = 0.96,
            bodyColor = Color(0xFF0EA5E9),
            accentColor = Color(0xFFA5F3FC),
            lengthM = 5.0,
            widthM = 1.96,
            nitroDrain = 0.88,
        ),
        CarSpec(
            id = "racer",
            name = "트랙 레이서",
            tagline = "F1 스타일 · 최고속·조향, 내구도는 종이",
            body = BodyStyle.RACER,
            topSpeedKmh = 372,
            accel = 11.6,
            handling = 1.14,
            durability = 0.60,
            bodyColor = Color(0xFFDC2626),
            accentColor = Color(0xFFFDE047),
            lengthM = 5.2,
            widthM = 1.98,
            grip = 1.10,
        ),
    )

    fun byId(id: String?): CarSpec = cars.firstOrNull { it.id == id } ?: cars.first()
}

/** 날씨. 접지력·시야·측풍이 실제 주행에 반영된다. */
enum class WeatherType(
    val label: String,
    val icon: String,
    val grip: Double,
    val visibility: Double,
    val windAccel: Double,
    val desc: String,
) {
    CLEAR("맑음", "☀", 1.00, 1.00, 0.0, "건조한 노면 · 최상의 접지력"),
    RAIN("비", "🌧", 0.74, 0.76, 0.0, "젖은 노면 · 조향이 미끄럽고 시야가 흐림"),
    SNOW("눈", "❄", 0.54, 0.62, 0.0, "적설 노면 · 제동과 조향 반응이 늦어짐"),
    WIND("강풍", "🌬", 0.90, 0.94, 2.4, "측풍 · 주기적으로 차가 옆으로 밀림"),
}

/** 교통량. 러쉬 아워에는 차량이 크게 늘고 차선 변경이 잦아진다. */
enum class TrafficLevel(val label: String, val density: Double, val desc: String) {
    NORMAL("한산", 1.0, "기본 교통량 · 추월 보상 ×1.0"),
    RUSH("러쉬 아워", 2.05, "출퇴근 정체 · 차량 2배, 점수 ×1.6"),
}
