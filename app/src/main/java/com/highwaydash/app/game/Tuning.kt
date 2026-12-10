package com.highwaydash.app.game

import androidx.compose.ui.graphics.Color

/**
 * 성능 튜닝 부품. Lv.1(기본) ~ Lv.5. 가격은 다음 레벨로 올릴 때 드는 코인(CR)이다.
 */
enum class TunePart(
    val label: String,
    val effect: String,
    val prices: List<Int>,
) {
    ENGINE("엔진", "최고속도", listOf(400, 900, 1600, 2600)),
    TURBO("터보", "가속력", listOf(350, 800, 1400, 2300)),
    TIRES("타이어·서스펜션", "조향·날씨 그립", listOf(300, 700, 1200, 2000)),
    NITRO("니트로", "지속시간·부스트", listOf(300, 650, 1100, 1800)),
    CHASSIS("섀시", "내구도", listOf(350, 750, 1300, 2100));

    val maxLevel: Int get() = 5

    /** [level] -> [level]+1 로 올릴 때의 가격. 최고 레벨이면 null. */
    fun upgradePrice(level: Int): Int? = prices.getOrNull(level - 1)
}

/** 차량 한 대의 튜닝 상태. 지정하지 않은 부품은 Lv.1. */
data class Tuning(val levels: Map<TunePart, Int> = emptyMap()) {

    fun level(part: TunePart): Int = (levels[part] ?: 1).coerceIn(1, part.maxLevel)

    fun upgraded(part: TunePart): Tuning {
        val now = level(part)
        if (now >= part.maxLevel) return this
        return Tuning(levels + (part to now + 1))
    }

    fun upgradePrice(part: TunePart): Int? = part.upgradePrice(level(part))

    /** 0(순정) ~ 1(전 부품 만렙). 차고 카드의 성능 게이지에 쓴다. */
    val rating: Double
        get() {
            val total = TunePart.entries.sumOf { level(it) - 1 }
            val max = TunePart.entries.size * (TunePart.entries.first().maxLevel - 1)
            return total.toDouble() / max
        }

    val summary: String
        get() = TunePart.entries.joinToString(" ") { "${it.label} Lv.${level(it)}" }

    companion object {
        val STOCK = Tuning()
    }
}

/**
 * 튜닝을 차량 성능에 실제로 반영한다.
 *  - 엔진: 최고속도 +2.2%/Lv
 *  - 터보: 가속 +3.5%/Lv
 *  - 타이어: 조향 +2%/Lv, 날씨 그립 +3%/Lv
 *  - 니트로: 부스트 +4%/Lv, 소모 -3%/Lv(지속시간 증가)
 *  - 섀시: 내구도 +4%/Lv
 */
object TuningMath {

    fun apply(car: CarSpec, tuning: Tuning): CarSpec {
        val e = tuning.level(TunePart.ENGINE) - 1
        val t = tuning.level(TunePart.TURBO) - 1
        val ti = tuning.level(TunePart.TIRES) - 1
        val n = tuning.level(TunePart.NITRO) - 1
        val c = tuning.level(TunePart.CHASSIS) - 1
        return car.copy(
            topSpeedKmh = (car.topSpeedKmh * (1.0 + 0.022 * e)).toInt(),
            accel = car.accel * (1.0 + 0.035 * t),
            handling = car.handling * (1.0 + 0.020 * ti),
            grip = car.grip * (1.0 + 0.030 * ti),
            durability = car.durability * (1.0 + 0.040 * c),
            nitroBoost = car.nitroBoost * (1.0 + 0.040 * n),
            nitroDrain = car.nitroDrain * (1.0 - 0.030 * n),
        )
    }
}

// --------------------------------------------------------------------- 외관

enum class Decal(val label: String) {
    NONE("없음"),
    DOUBLE_STRIPE("더블 스트라이프"),
    SIDE_FLAME("사이드 플레임"),
    CHECKER("체커"),

    // ---- v0.9.4 추가
    SIDE_STRIPE("사이드 스트라이프"),
    CARBON_HOOD("카본 후드"),
    LIVERY("투톤 리버리"),
}

enum class Spoiler(val label: String) {
    NONE("없음"),
    GT_WING("GT 윙"),
    DUCKTAIL("덕테일"),

    // ---- v0.9.4 추가
    SWAN_NECK("스완넥 윙"),
    AERO_FINS("에어로 핀"),
}

enum class WheelStyle(val label: String) {
    SPORT("스포크"),
    MESH("메쉬"),
    DEEP_DISH("딥디시"),

    // ---- v0.9.4 추가
    TURBINE("터빈"),
}

/** 바디 컬러 12종. GL 렌더러와 차고·룸미러가 같은 색을 쓴다. */
object CarPalette {
    val bodies: List<Pair<String, Color>> = listOf(
        "미드나이트 블랙" to Color(0xFF14161C),
        "레이싱 레드" to Color(0xFFE11D48),
        "시그널 블루" to Color(0xFF2563EB),
        "선라이즈 오렌지" to Color(0xFFF97316),
        "아이스 화이트" to Color(0xFFF1F5F9),
        "그래파이트" to Color(0xFF475569),
        "네온 라임" to Color(0xFF84CC16),
        "바이올렛 미스트" to Color(0xFF8B5CF6),
        // v0.9.4: 펄·메탈 계열 4색 추가
        "샴패인 골드" to Color(0xFFD4AF37),
        "딥 포레스트" to Color(0xFF14532D),
        "선셋 핑크" to Color(0xFFF472B6),
        "스틸 실버" to Color(0xFF94A3B8),
    )

    /** 언더글로우 네온 컬러 9종(0 = 없음). */
    val glows: List<Pair<String, Color>> = listOf(
        "없음" to Color(0x00000000),
        "시안" to Color(0xFF22D3EE),
        "마젠타" to Color(0xFFE879F9),
        "라임" to Color(0xFFA3E635),
        "앰버" to Color(0xFFFBBF24),
        "레드" to Color(0xFFFF3B5C),
        // v0.9.4: 라이트 톤 3색 추가
        "아이스 블루" to Color(0xFF60A5FA),
        "선셋 오렌지" to Color(0xFFFB923C),
        "퍼플 헤이즈" to Color(0xFFA78BFA),
    )

    fun body(index: Int): Color = bodies[index.coerceIn(0, bodies.size - 1)].second
    fun glow(index: Int): Color = glows[index.coerceIn(0, glows.size - 1)].second
    fun bodyName(index: Int): String = bodies[index.coerceIn(0, bodies.size - 1)].first
    fun glowName(index: Int): String = glows[index.coerceIn(0, glows.size - 1)].first
}

/** 번호판 규칙: 영문·숫자·한글·공백만, 최대 8자. */
object PlateRules {
    const val MAX_LEN = 8
    const val DEFAULT = "HD 0300"

    fun sanitize(raw: String): String {
        val cleaned = raw.filter { it.isLetterOrDigit() || it == ' ' }.trim()
        val cut = cleaned.take(MAX_LEN).trim()
        return cut.ifBlank { DEFAULT }
    }
}

/** 차량 외관 꾸미기. GL 주행 차량·차고·룸미러에 즉시 반영된다. */
data class PaintSpec(
    val bodyIndex: Int = 0,
    val decal: Decal = Decal.NONE,
    val spoiler: Spoiler = Spoiler.NONE,
    val wheels: WheelStyle = WheelStyle.SPORT,
    val glowIndex: Int = 1,
    val plate: String = PlateRules.DEFAULT,
) {
    val bodyColor: Color get() = CarPalette.body(bodyIndex)
    val glowColor: Color get() = CarPalette.glow(glowIndex)
    val hasGlow: Boolean get() = glowIndex != 0

    fun normalized(): PaintSpec = copy(
        bodyIndex = bodyIndex.coerceIn(0, CarPalette.bodies.size - 1),
        glowIndex = glowIndex.coerceIn(0, CarPalette.glows.size - 1),
        plate = PlateRules.sanitize(plate),
    )

    companion object {
        val DEFAULT = PaintSpec(bodyIndex = 1, glowIndex = 1)
    }
}

// --------------------------------------------------------------------- 코인

object CoinRules {
    /** 완주 보상 = 기본 + 코인 + 점수 환산. 러쉬 아워는 1.4배. */
    fun runReward(result: RaceResult): Int {
        if (!result.finished) return result.coins
        val base = 120
        val scorePart = result.score / 25
        val rush = if (result.traffic == TrafficLevel.RUSH) 1.4 else 1.0
        return (((base + scorePart) * rush).toInt() + result.coins).coerceAtLeast(0)
    }
}

/**
 * 차고·드라이버 영구 저장 상태. SharedPreferences에는 [GarageCodec]으로 직렬화한다.
 * 안드로이드에 의존하지 않는 순수 데이터라 JVM 테스트로 왕복을 검증한다.
 */
data class GarageState(
    val coins: Int = 0,
    val totalEarned: Int = 0,
    val runs: Int = 0,
    val tuning: Map<String, Tuning> = emptyMap(),
    val paint: Map<String, PaintSpec> = emptyMap(),
    val driverId: String = DriverRoster.default.id,
    val frames: Map<String, String> = emptyMap(),
    val titles: Map<String, String> = emptyMap(),
    val visors: Map<String, Int> = emptyMap(),
    /** v0.4.0: 차량별 장착 타이어. */
    val tires: Map<String, TireType> = emptyMap(),
    /** v0.4.0: 한 번이라도 산 타이어(다시 장착할 때는 무료). */
    val ownedTires: Set<TireType> = emptySet(),
    /** v0.4.0: 정비소에서 사 둔 주행 보조 아이템 재고. */
    val stock: Map<ItemType, Int> = emptyMap(),
) {
    fun tuningFor(carId: String): Tuning = tuning[carId] ?: Tuning.STOCK
    fun paintFor(carId: String): PaintSpec = (paint[carId] ?: PaintSpec.DEFAULT).normalized()
    fun tireFor(carId: String): TireType = tires[carId] ?: TireType.ALL_SEASON
    fun hasTire(tire: TireType): Boolean = tire.free || ownedTires.contains(tire)
    fun countOf(type: ItemType): Int = (stock[type] ?: 0).coerceAtLeast(0)
    /** 재고가 있는 아이템만(퀵 슬롯 표시용). */
    val ownedItems: Map<ItemType, Int>
        get() = stock.filterValues { it > 0 }
    fun frameFor(driverId: String): ProfileFrame =
        DriverRoster.frameById(frames[driverId])
    fun titleFor(driverId: String): String = titles[driverId] ?: "새내기"
    fun visorFor(driverId: String): Int = (visors[driverId] ?: 0).coerceIn(0, visorColors.size - 1)

    fun equippedDriver(): DriverSpec = DriverRoster.byId(driverId)

    /** 코인을 써서 부품을 한 단계 올린다. 코인이 모자라면 null. */
    fun buyUpgrade(carId: String, part: TunePart): GarageState? {
        val current = tuningFor(carId)
        val price = current.upgradePrice(part) ?: return null
        if (coins < price) return null
        return copy(
            coins = coins - price,
            tuning = tuning + (carId to current.upgraded(part)),
        )
    }

    fun withPaint(carId: String, spec: PaintSpec): GarageState =
        copy(paint = paint + (carId to spec.normalized()))

    fun withDriver(driverId: String): GarageState = copy(driverId = DriverRoster.byId(driverId).id)

    fun withFrame(driverId: String, frame: ProfileFrame): GarageState =
        copy(frames = frames + (driverId to frame.name))

    fun withTitle(driverId: String, title: String): GarageState =
        copy(titles = titles + (driverId to title))

    fun withVisor(driverId: String, index: Int): GarageState =
        copy(visors = visors + (driverId to index.coerceIn(0, visorColors.size - 1)))

    /**
     * v0.4.0 타이어 구매 + 장착. 아직 없는 타이어만 코인을 받는다.
     * 코인이 모자라면 null.
     */
    fun buyTire(carId: String, tire: TireType): GarageState? {
        val owned = hasTire(tire)
        if (!owned && coins < tire.price) return null
        return copy(
            coins = if (owned) coins else coins - tire.price,
            tires = tires + (carId to tire),
            ownedTires = ownedTires + tire,
        )
    }

    /** v0.4.0 정비소에서 주행 보조 아이템 1개 구매. 코인이 모자라거나 안 파는 물건이면 null. */
    fun buyItem(type: ItemType): GarageState? {
        if (!ItemShop.isBuyable(type)) return null
        val price = ItemShop.price(type)
        if (coins < price) return null
        return copy(
            coins = coins - price,
            stock = stock + (type to countOf(type) + 1),
        )
    }

    /** v0.4.0 주행 중 아이템 1개 사용(재고 −1). 재고가 없으면 null. */
    fun useItem(type: ItemType): GarageState? {
        val have = countOf(type)
        if (have <= 0) return null
        return copy(stock = (stock + (type to have - 1)).filterValues { it > 0 })
    }

    fun award(amount: Int): GarageState {
        val gain = amount.coerceAtLeast(0)
        return copy(coins = coins + gain, totalEarned = totalEarned + gain, runs = runs + 1)
    }

    companion object {
        /** 헬멧 바이저 컬러 6종(꾸미기). */
        val visorColors: List<Pair<String, Color>> = listOf(
            "클리어" to Color(0xFFE2E8F0),
            "스모크" to Color(0xFF334155),
            "골드" to Color(0xFFFBBF24),
            "미러 블루" to Color(0xFF38BDF8),
            "로즈" to Color(0xFFFB7185),
            "라임" to Color(0xFFA3E635),
        )
    }
}

/**
 * [GarageState] <-> 문자열. SharedPreferences 한 칸에 담는다.
 * 형식: "키|값" 줄바꿈 목록. 맵은 "tuning|carId|ENGINE:3;TURBO:2".
 */
object GarageCodec {

    fun encode(state: GarageState): String {
        val lines = ArrayList<String>()
        lines.add("v|2")
        lines.add("coins|${state.coins}")
        lines.add("earned|${state.totalEarned}")
        lines.add("runs|${state.runs}")
        lines.add("driver|${state.driverId}")
        for ((carId, t) in state.tuning) {
            val v = TunePart.entries.joinToString(";") { "${it.name}:${t.level(it)}" }
            lines.add("tuning|$carId|$v")
        }
        for ((carId, p) in state.paint) {
            val s = p.normalized()
            lines.add(
                "paint|$carId|${s.bodyIndex}|${s.decal.name}|${s.spoiler.name}|" +
                    "${s.wheels.name}|${s.glowIndex}|${s.plate.replace('|', ' ')}"
            )
        }
        for ((id, v) in state.frames) lines.add("frame|$id|$v")
        for ((id, v) in state.titles) lines.add("title|$id|${v.replace('|', ' ')}")
        for ((id, v) in state.visors) lines.add("visor|$id|$v")
        for ((carId, t) in state.tires) lines.add("tire|$carId|${t.name}")
        if (state.ownedTires.isNotEmpty()) {
            lines.add("tireown|${state.ownedTires.joinToString(",") { it.name }}")
        }
        for ((type, n) in state.stock) lines.add("stock|${type.name}|$n")
        return lines.joinToString("\n")
    }

    fun decode(raw: String?): GarageState {
        if (raw.isNullOrBlank()) return GarageState()
        var coins = 0
        var earned = 0
        var runs = 0
        var driverId = DriverRoster.default.id
        val tuning = HashMap<String, Tuning>()
        val paint = HashMap<String, PaintSpec>()
        val frames = HashMap<String, String>()
        val titles = HashMap<String, String>()
        val visors = HashMap<String, Int>()
        val tires = HashMap<String, TireType>()
        val ownedTires = HashSet<TireType>()
        val stock = HashMap<ItemType, Int>()
        for (line in raw.split('\n')) {
            val p = line.split('|')
            if (p.isEmpty()) continue
            when (p[0]) {
                "coins" -> coins = p.getOrNull(1)?.toIntOrNull() ?: 0
                "earned" -> earned = p.getOrNull(1)?.toIntOrNull() ?: 0
                "runs" -> runs = p.getOrNull(1)?.toIntOrNull() ?: 0
                "driver" -> driverId = DriverRoster.byId(p.getOrNull(1)).id
                "tuning" -> {
                    val carId = p.getOrNull(1) ?: continue
                    val levels = HashMap<TunePart, Int>()
                    p.getOrNull(2)?.split(';')?.forEach { pair ->
                        val kv = pair.split(':')
                        val part = TunePart.entries.firstOrNull { it.name == kv.getOrNull(0) } ?: return@forEach
                        val v = kv.getOrNull(1)?.toIntOrNull() ?: return@forEach
                        levels[part] = v.coerceIn(1, part.maxLevel)
                    }
                    tuning[carId] = Tuning(levels)
                }
                "paint" -> {
                    val carId = p.getOrNull(1) ?: continue
                    paint[carId] = PaintSpec(
                        bodyIndex = p.getOrNull(2)?.toIntOrNull() ?: 0,
                        decal = Decal.entries.firstOrNull { it.name == p.getOrNull(3) } ?: Decal.NONE,
                        spoiler = Spoiler.entries.firstOrNull { it.name == p.getOrNull(4) } ?: Spoiler.NONE,
                        wheels = WheelStyle.entries.firstOrNull { it.name == p.getOrNull(5) } ?: WheelStyle.SPORT,
                        glowIndex = p.getOrNull(6)?.toIntOrNull() ?: 0,
                        plate = p.getOrNull(7) ?: PlateRules.DEFAULT,
                    ).normalized()
                }
                "frame" -> {
                    val id = p.getOrNull(1) ?: continue
                    frames[id] = p.getOrNull(2) ?: continue
                }
                "title" -> {
                    val id = p.getOrNull(1) ?: continue
                    titles[id] = p.getOrNull(2) ?: continue
                }
                "visor" -> {
                    val id = p.getOrNull(1) ?: continue
                    visors[id] = p.getOrNull(2)?.toIntOrNull() ?: 0
                }
                "tire" -> {
                    val carId = p.getOrNull(1) ?: continue
                    tires[carId] = TireType.byName(p.getOrNull(2))
                }
                "tireown" -> {
                    p.getOrNull(1)?.split(',')?.forEach { name ->
                        TireType.entries.firstOrNull { it.name == name }?.let { ownedTires.add(it) }
                    }
                }
                "stock" -> {
                    val type = ItemType.entries.firstOrNull { it.name == p.getOrNull(1) } ?: continue
                    val n = p.getOrNull(2)?.toIntOrNull() ?: 0
                    if (n > 0) stock[type] = n
                }
            }
        }
        return GarageState(
            coins = coins.coerceAtLeast(0),
            totalEarned = earned.coerceAtLeast(0),
            runs = runs.coerceAtLeast(0),
            tuning = tuning,
            paint = paint,
            driverId = driverId,
            frames = frames,
            titles = titles,
            visors = visors,
            tires = tires,
            ownedTires = ownedTires,
            stock = stock,
        )
    }
}
