package com.highwaydash.app.game

/**
 * v0.4.0: 차고에서 장착하는 타이어.
 *
 * [price]는 처음 살 때 드는 코인(기본 장착품 [ALL_SEASON]은 무료). 한 번 사면 차고에 남고,
 * 다시 장착할 때는 코인이 들지 않는다([GarageState.ownedTires]).
 */
enum class TireType(val label: String, val price: Int, val desc: String) {
    ALL_SEASON("사계절 타이어", 0, "기본 밸런스 · 어떤 날씨든 무난"),
    SNOW("스노우 타이어", 250, "눈·비·강풍 노면 패널티 면제 · 악천후 그립 +15%"),
    SPORT("스포츠 타이어", 350, "맑은 노면 조향 +6% · 가속 +4% (악천후는 기본)");

    val free: Boolean get() = price <= 0

    companion object {
        fun byName(name: String?): TireType = entries.firstOrNull { it.name == name } ?: ALL_SEASON
    }
}

/**
 * 타이어가 노면 그립·조향·가속에 반영되는 배율. 안드로이드에 의존하지 않아 JVM 테스트로 검증한다.
 *
 *  - 사계절: 날씨 그립을 그대로 쓴다(기존과 동일).
 *  - 스노우: 눈·비·강풍의 노면 패널티를 없애고(=그립 1.0) 오히려 +15% 준다.
 *  - 스포츠: 맑음·강풍(건조 노면)에서 조향·가속이 조금 좋아진다.
 */
object TireMath {
    /** 악천후에서 스노우 타이어가 주는 그립(1.0 = 패널티 없음). */
    const val SNOW_WET_GRIP = 1.15

    /** 스포츠 타이어의 건조 노면 조향 배율. */
    const val SPORT_HANDLING = 1.06

    /** 스포츠 타이어의 건조 노면 가속 배율. */
    const val SPORT_ACCEL = 1.04

    /** 비·눈이 아닌 노면(측풍은 노면이 젖지 않는다). */
    fun isDry(weather: WeatherType): Boolean =
        weather == WeatherType.CLEAR || weather == WeatherType.WIND

    /** 날씨별 노면 접지력(타이어 반영). */
    fun weatherGrip(tire: TireType, weather: WeatherType): Double = when (tire) {
        TireType.ALL_SEASON -> weather.grip
        // 눈·비·강풍 패널티 면제 + 보너스. 맑음은 원래 1.0 이라 그대로 둔다.
        TireType.SNOW -> if (weather == WeatherType.CLEAR) weather.grip else SNOW_WET_GRIP
        TireType.SPORT -> weather.grip
    }

    /** 조향(핸들링) 배율. */
    fun handlingMul(tire: TireType, weather: WeatherType): Double = when {
        tire == TireType.SPORT && isDry(weather) -> SPORT_HANDLING
        else -> 1.0
    }

    /** 가속 배율. */
    fun accelMul(tire: TireType, weather: WeatherType): Double = when {
        tire == TireType.SPORT && isDry(weather) -> SPORT_ACCEL
        else -> 1.0
    }

    /** 픽업으로 스노우 타이어가 켜졌을 때의 접지력(맑음은 그대로, 악천후는 면제 + 보너스). */
    fun pickupGrip(weather: WeatherType): Double =
        if (weather == WeatherType.CLEAR) weather.grip else SNOW_WET_GRIP
}

/**
 * 정비소(차고)에서 코인으로 1개씩 사는 주행 보조 아이템.
 * 도로에서 줍는 것과 같은 [ItemType]이며, 주행 중 퀵 슬롯으로 즉시 쓸 수 있다.
 */
object ItemShop {

    /** 아이템 1개 가격(코인). 싼 것부터 보기 좋게 정렬해 둔다. */
    val prices: Map<ItemType, Int> = linkedMapOf(
        ItemType.REPAIR to 40,
        ItemType.MAGNET to 45,
        ItemType.TURBO to 50,
        ItemType.SNOW_TIRE to 60,
        ItemType.ADAS to 70,
        ItemType.FSD to 100,
    )

    /** 상점에서 파는 아이템(코인 자체는 팔지 않는다). */
    val items: List<ItemType> get() = prices.keys.toList()

    fun price(type: ItemType): Int = prices[type] ?: 0

    fun isBuyable(type: ItemType): Boolean = prices.containsKey(type)

    /** 획득(사용) 시 지속 시간(초). 즉시 효과만 있는 아이템은 0. */
    fun effectSeconds(type: ItemType): Double = when (type) {
        ItemType.ADAS -> 15.0
        ItemType.FSD -> 10.0
        ItemType.SNOW_TIRE -> 20.0
        ItemType.MAGNET -> 10.0
        else -> 0.0
    }

    /** 주행 화면 퀵 슬롯처럼 좁은 곳에 쓰는 짧은 이름(3자 이내). */
    fun shortLabel(type: ItemType): String = when (type) {
        ItemType.COIN -> "코인"
        ItemType.REPAIR -> "수리"
        ItemType.TURBO -> "터보"
        ItemType.ADAS -> "반자율"
        ItemType.FSD -> "FSD"
        ItemType.SNOW_TIRE -> "스노우"
        ItemType.MAGNET -> "자석"
    }

    /** 상점 카드에 보여 줄 한 줄 설명. */
    fun effectText(type: ItemType): String = when (type) {        ItemType.ADAS -> "15초 · 전방 차량 감지 자동 감속"
        ItemType.FSD -> "10초 · 빈 차선 추월 + 곡선 감속"
        ItemType.SNOW_TIRE -> "20초 · 악천후 그립 패널티 면제"
        ItemType.MAGNET -> "10초 · 주변 아이템 끌어당김"
        ItemType.REPAIR -> "즉시 · 내구도 +25 회복"
        ItemType.TURBO -> "즉시 · 니트로 +40% 충전"
        ItemType.COIN -> "코인 1개"
    }
}
