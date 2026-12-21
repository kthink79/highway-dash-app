package com.highwaydash.app.game

import com.highwaydash.app.route.RoadSurface
import com.highwaydash.app.route.Track
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 한 프레임의 조작 입력. steer -1(좌) ~ +1(우). */
data class Input(
    val steer: Double = 0.0,
    val brake: Double = 0.0,
    val nitro: Boolean = false,
)

enum class RaceStatus { RUNNING, TOWING, FINISHED }

enum class EventKind { NONE, NEAR_MISS, COLLISION, COIN, REPAIR, TURBO, WALL, TOW, LANE, ASSIST, HAZARD }

enum class TrafficKind(
    val label: String,
    val lengthM: Double,
    val widthM: Double,
    val speedMin: Double,
    val speedMax: Double,
    /** 스폰 비중(100 기준). 합이 정확히 100 이 되도록 맞춘다. */
    val spawnWeight: Int,
) {
    SEDAN("승용차", 4.5, 1.85, 30.0, 44.0, 24),
    SUV("SUV", 4.9, 1.95, 28.0, 41.0, 16),
    VAN("밴", 5.5, 2.00, 26.0, 37.0, 11),
    TRUCK("화물차", 9.0, 2.40, 24.0, 33.0, 9),
    BUS("버스", 11.5, 2.50, 23.0, 31.0, 7),

    // ---- v0.8.0: 도로에 나타나는 차종을 늘린다(고유 실루엣·색·속도).
    /** 경차: 짧고 폭이 좁으며 가볍게 달린다. */
    COMPACT("경차", 3.55, 1.62, 34.0, 50.0, 12),
    /** 경찰차: 차체는 승용차지만 지붕 경광등과 빠른 속도가 구분점. */
    POLICE_CAR("경찰차", 4.75, 1.88, 42.0, 58.0, 4),
    /** 구급차: 흰 차체 + 붉은 띠 + 지붕 경광등, 승합차보다 조금 크다. */
    AMBULANCE("구급차", 6.20, 2.10, 34.0, 46.0, 3),
    /** 소방차: 긴 사각 차체 + 사다리, 가장 느린 축. */
    FIRE_TRUCK("소방차", 9.60, 2.50, 26.0, 36.0, 2),
    /** 덤프트럭: 낮은 운전실 + 경사진 짐칸, 무겁고 느리다. */
    DUMP_TRUCK("덤프트럭", 8.80, 2.45, 21.0, 30.0, 7),
    /** 레미콘: 운전실 + 기울어진 회전 드럼. */
    MIXER("레미콘", 9.40, 2.50, 22.0, 31.0, 5),
    ;

    companion object {
        /** 스폰 가중치 합(주사위 눈금). */
        val totalWeight: Int = entries.sumOf { it.spawnWeight }

        /** 0 이상 [totalWeight] 미만의 주사위 눈금으로 차종을 고른다(테스트로 분포를 검증한다). */
        fun forRoll(roll: Int): TrafficKind {
            var acc = 0
            for (k in entries) {
                acc += k.spawnWeight
                if (roll < acc) return k
            }
            return entries.last()
        }
    }
}

class TrafficVehicle(
    val id: Int,
    var s: Double,
    var laneF: Double,
    var targetLane: Int,
    var speed: Double,
    val kind: TrafficKind,
    val colorSeed: Int,
    /**
     * v0.6.0: 이 차가 스스로 내려는 순항 속도. 앞차를 만나면 [speed] 가 이보다 낮아진다.
     * (예전에는 [speed] 하나뿐이라 앞차를 만나도 그대로 달려 차를 뚫고 지나갔다)
     */
    val cruiseSpeed: Double = speed,
) {
    var changing = false
    var changePrep = 0.0
    var cooldown: Double = 2.0 + (colorSeed % 5)
    val blinkerOn: Boolean get() = changing && changePrep <= 0.45

    /** v0.6.0: 이번 차선 변경을 시작한 원래 차선(중단하면 여기로 돌아간다). */
    var originLane: Int = targetLane

    /** v0.6.0: 다른 차가 같은 차선으로 들어오지 못하도록 잡아 둔 차선(-1 이면 없음). */
    var reservedLane: Int = -1

    /** v0.6.0: 도로가 좁아져 강제로 합류 중인지(안전 검사를 건너뛴다). */
    var forcedMerge = false

    /** v0.6.0: 차선 변경 중 옆 차선이 막혀 멈춰 있는 시간(초). 길어지면 변경을 포기한다. */
    var holdTime = 0.0

    /** v0.6.0: 이번 프레임에 속도가 줄었는지(후미등 제동등 표시용). */
    var braking = false

    /** 직전 프레임의 주행 거리. 프레임 사이를 뛰어넘는 충돌(터널링)을 막는 연속 판정에 쓴다. */
    var prevS: Double = s
}

enum class ItemType(val label: String, val icon: String, val color: Long) {
    COIN("코인", "🪙", 0xFFFFC233),
    REPAIR("수리", "🔧", 0xFF22C55E),
    TURBO("터보", "⚡", 0xFF38BDF8),

    // ---- v0.4.0 주행 보조 아이템(도로 픽업 + 정비소 구매 + 퀵 슬롯)
    ADAS("반자율", "🛡", 0xFF22D3EE),
    FSD("자율주행", "🤖", 0xFFA78BFA),
    SNOW_TIRE("스노우타이어", "❄", 0xFFE0F2FE),
    MAGNET("자석", "🧲", 0xFFFB7185),
}

class RoadItem(
    val id: Int,
    var s: Double,
    var lateral: Double,
    val type: ItemType,
)

/**
 * 주행 시뮬레이션. 화면·안드로이드에 의존하지 않는 순수 Kotlin이라 JVM 단위 테스트로 검증한다.
 *
 * 좌표계: s(출발점에서의 거리) + lateral(중심선 기준 좌우 오프셋, 우측 +).
 * 곡률이 큰 구간에서는 원심력만큼 차가 바깥으로 밀리므로, 코너 전에 미리 감속해야 한다.
 */
class RaceSim(
    val track: Track,
    baseCar: CarSpec,
    val weather: WeatherType,
    val trafficLevel: TrafficLevel,
    seed: Long = 20261127L,
    startSpeed: Double = 24.0,
    private val trafficEnabled: Boolean = true,
    /** v0.3.0: 선택한 드라이버. 패시브가 물리·보상에 반영된다. */
    val driver: DriverSpec = DriverRoster.NONE,
    /** v0.3.0: 차량 성능 튜닝. */
    tuning: Tuning = Tuning.STOCK,
    /** v0.4.0: 차고에서 장착한 타이어. 그립·조향·가속에 반영된다. */
    val tire: TireType = TireType.ALL_SEASON,
    /** v0.5.0: 주행 궤적을 표본으로 모을지(타임 어택 고스트 저장용). */
    private val collectGhost: Boolean = false,
    /**
     * v0.5.0: 돌발 기상·야간 구간 계획. null 이면 코스 ID 로 자동 생성한다.
     * 테스트에서 특정 구간을 고정해 검증할 때 직접 넣는다.
     */
    hazardPlan: List<Hazard>? = null,
) {
    companion object {
        /** 곡선에서 버틸 수 있는 횡가속(아케이드 값). v = sqrt(GRIP*R). */
        const val LAT_GRIP = 22.0
        const val STEER_BASE = 6.8
        const val DENSITY_BASE = 14

        /** v0.9.0: 결승선 통과 후 빠져나가는 주행 시간(초). 이 시간 동안 결과 화면을 미룬다. */
        const val FINISH_ROLLOUT_S = 1.8

        // ---- v0.4.0 보조 주행(반자율·FSD) 상수
        /** 반자율이 충돌 위험 시 쓰는 비상 제동 감속도(m/s²). 아케이드 값이라 일반 제동보다 세다. */
        const val ADAS_BRAKE = 26.0
        /** 반자율이 유지하려는 최소 범퍼 간격(m). */
        const val ADAS_MIN_GAP = 4.0
        /** 반자율이 "같은 차선"으로 보는 횡 오차(m). */
        const val ADAS_LANE_TOL = 1.9
        /** 이보다 크게 핸들을 돌리면 FSD 가 물러나고 수동 조작이 우선한다. */
        const val FSD_MANUAL_STEER = 0.2
        /** FSD 가 "막힌 차선"으로 판단하는 앞차 간격(m). */
        const val FSD_LANE_BLOCK_M = 70.0
        /** FSD 가 앞차와 유지하려는 간격(m). */
        const val FSD_MIN_GAP = 12.0

        // ---- v0.5.0 돌발 기상·야간 터널
        /** 어두운 구간에서 헤드라이트를 켜지 않았을 때의 시야 배율. */
        const val DARK_VISIBILITY = 0.35
        /** 시야가 나쁠 때(헤드라이트 없음) 낼 수 있는 최고 속도의 비율. */
        const val LOW_VIS_SPEED_CAP = 0.62

        // ---- v0.8.0 브레이크 감도
        /**
         * 풀 브레이크 감속도(m/s²). v0.7.0 까지는 11.5 였는데, 100km/h 에서 멈추는 데
         * 2.4초가 걸려 "브레이크가 둔하다"는 느낌이 났다. 18.5 로 올려 1.5초 안에 서고,
         * 살짝만 밟아도 바로 줄어들게 했다(입력에 비례).
         */
        const val BRAKE_DECEL = 18.5
        /**
         * 브레이크를 밟았을 때 남는 엔진 가속 비율. 예전에는 8%(1 - 0.92)가 남아
         * 제동과 가속이 서로 싸웠다. 2%만 남겨 제동이 이기게 한다.
         */
        const val BRAKE_RESIDUAL = 0.02

        // ---- v0.4.0 자석
        const val MAGNET_RANGE_S = 18.0
        const val MAGNET_RANGE_LAT = 6.0
        const val MAGNET_PULL_S = 26.0
        const val MAGNET_PULL_LAT = 26.0

        // ---- v0.6.0 교통 차량 겹침 방지 -------------------------------------------------
        /** 앞차와 멈춰 있을 때의 최소 범퍼 간격(m). */
        const val CAR_FOLLOW_STOP_GAP = 7.0
        /** 속도에 비례해 더 벌리는 앞차 간격(초). 사람이 0.55초 거리를 두는 것과 같다. */
        const val CAR_FOLLOW_HEADWAY = 0.55
        /** 교통 차량이 낼 수 있는 가속도(m/s²). */
        const val TRAFFIC_ACCEL = 2.2
        /** 교통 차량이 쓰는 제동 감속도(m/s²). 앞차와의 거리 계산(v² = 2as)에도 쓴다. */
        const val TRAFFIC_BRAKE = 6.0
        /** 하드 분리 시 차체 사이에 남기는 종방향 여백(m). */
        const val SEPARATION_MARGIN = 0.25
        /** 두 차를 같은 차로 띠로 볼 때 차폭에 더하는 여유(m). */
        const val SEPARATION_LATERAL_M = 0.30
        /** 차선 변경 깜빡이 시간(초). */
        const val LANE_CHANGE_PREP = 0.9
        /** 차선 변경 횡이동 속도(차선/초). */
        const val LANE_CHANGE_RATE = 0.75
        /** 차선 변경을 시작하려면 옆 차선 차량과 필요한 최소 종방향 간격(m). */
        const val LANE_CHANGE_MIN_GAP = 14.0
        /** 속도에 비례해 더 요구하는 옆 차선 간격(초). */
        const val LANE_CHANGE_HEADWAY = 1.0
        /** 뒤에서 빠르게 따라오는 차가 있으면 이 시간 안에 닿는다면 변경하지 않는다(초). */
        const val LANE_CHANGE_TIME_GAP = 1.6
        /** 차선 변경 중 옆 차선이 막혀 기다릴 수 있는 최대 시간(초). 넘으면 원래 차선으로 돌아간다. */
        const val LANE_CHANGE_HOLD_MAX = 1.8
        /** 하드 분리 반복 횟수(차가 여러 대 줄지어 있어도 겹침이 풀리게 한다). */
        const val SEPARATION_PASSES = 6
        /** 스폰 때의 최소 간격(m)과 속도 비례 여유(초). */
        const val SPAWN_MIN_GAP = 12.0
        const val SPAWN_HEADWAY = 1.1

        /**
         * v0.9.3: 교통 차량을 지우는 도로 끝 여유(m). 트랙은 결승선 너머 [TrackBuilder.FINISH_RUNOUT_M]
         * (130m)만큼 빠져나가는 길을 남기는데, 그 끝을 넘어간 차는 화면상 트랙 마지막 지점에
         * 겹쳐 그려져 멈춘 것처럼 보였다. 끝 6m 전에서 지우고, 스폰도 그보다 앞에서만 한다.
         */
        const val TRAFFIC_END_KEEP_M = 6.0
        /** 도로 끝에서 새 차를 세우지 않는 여유(m) — 차체 절반 + 앞쪽 공간. */
        const val SPAWN_END_MARGIN_M = 30.0

        /** v0.9.6: 교통 차량 두 대가 닿을 수 있는 최대 종방향 거리(가장 긴 버스 11.5m 기준). */
        const val MAX_TRAFFIC_HALF_SUM = 11.5 + SEPARATION_MARGIN
    }

    private val rnd = Random(seed)
    private var windPhase = rnd.nextDouble() * 2 * PI

    /**
     * v0.5.0: 코스에 미리 계획된 돌발 기상·야간 터널. 코스 ID 로 결정되므로 같은 코스는 늘 같은 자리다.
     */
    val hazards: List<Hazard> = hazardPlan ?: Hazards.forTrack(track.id, track.length, weather)

    /** 지금 달리는 구간에 걸린 돌발 이벤트(없으면 null). */
    val hazardNow: Hazard? get() = Hazards.at(hazards, s)

    /** 지금 이벤트를 반영한 실제 날씨(대기 효과·노면에 쓴다). */
    val weatherNow: WeatherType get() = hazardNow?.kind?.weather ?: weather

    /** 지금이 밤/터널처럼 어두운 구간인지. */
    val nightNow: Boolean get() = hazardNow?.kind?.night == true

    /** 헤드라이트 상태. 어두운 구간에 들어가면 자동으로 켜지고 HUD 버튼으로 끌 수 있다. */
    var headlightsOn: Boolean = true
        private set

    /** 지금 유효 시야(1.0 = 맑음). 어두운 구간에서 헤드라이트를 끄면 크게 떨어진다. */
    val visibilityNow: Double
        get() {
            val base = weatherNow.visibility
            if (!nightNow) return base * (hazardNow?.kind?.visibilityMul ?: 1.0)
            return if (headlightsOn) base * 0.92 else DARK_VISIBILITY
        }

    /** 어두운 구간에서 헤드라이트를 켜고 끈다. */
    fun toggleHeadlights() {
        headlightsOn = !headlightsOn
        event(
            EventKind.HAZARD,
            if (headlightsOn) "💡 헤드라이트 켬 · 시야 회복" else "💡 헤드라이트 끔 · 시야 급감",
        )
    }

    // ---- v0.5.0 타임 어택 고스트용 주행 궤적
    val trajectory = ArrayList<GhostSample>()
    private var lastGhostT = -1.0
    private var hazardAnnounced = -1
    private var darkWarnCooldown = 0.0

    /** 튜닝이 적용된 실제 차량 성능. UI·결과도 이 값을 쓴다. */
    val tuning: Tuning = tuning
    val car: CarSpec = TuningMath.apply(baseCar, tuning)

    /** 레나 패시브를 반영한 최대 내구도(기본 100, +30%면 130). */
    val maxHp: Double = 100.0 * driver.durabilityMul

    /** v0.4.0: 지금 스노우 타이어가 작동 중인지(차고 장착 또는 픽업 지속시간). */
    val snowTireActive: Boolean
        get() = snowTireTimer > 0.0 || tire == TireType.SNOW

    /** v0.7.0: 지금 달리는 노면(OSM surface). */
    val surfaceNow: RoadSurface
        get() = track.surfaceAt(s)

    /** v0.7.0: 지금 비포장 구간인지(HUD 배지·흔들림에 쓴다). */
    val unpavedNow: Boolean get() = surfaceNow.unpaved

    /**
     * 드라이버 패시브·타이어까지 반영한 현재 노면 접지력. 테스트·HUD 검증용.
     * 스노우 타이어는 눈·비·강풍의 노면 패널티를 없앤다.
     */
    val effectiveGrip: Double
        get() {
            val w = weatherNow
            // v0.5.0: 돌발 폭우·눈보라는 노면을 더 나쁘게 만든다. 스노우 타이어가 작동 중이면 패널티가 없다.
            val hazardPenalty = if (snowTireActive) 1.0 else (hazardNow?.kind?.gripMul ?: 1.0)
            val surface = if (snowTireActive) {
                TireMath.pickupGrip(w)
            } else {
                TireMath.weatherGrip(tire, w) * hazardPenalty
            }
            return surface * car.handling * car.grip *
                (1.0 + driver.gripBonusFor(w)) *
                TireMath.handlingMul(tire, w) * surfaceNow.grip
        }

    var status: RaceStatus = RaceStatus.RUNNING
        private set

    /** v0.9.0: 결승선을 지난 뒤 빠져나가는 주행 시간(초). */
    var finishRollout = 0.0
        private set

    /** v0.9.0: 결승선을 통과한 순간의 기록(초). 빠져나가는 주행 시간은 기록에 넣지 않는다. */
    var finishTime = Double.NaN
        private set

    /** v0.9.0: 결승선 통과 뒤 빠져나가는 주행이 끝나 결과 화면으로 넘어가도 되는 상태. */
    val finishSettled: Boolean
        get() = status == RaceStatus.FINISHED && finishRollout >= FINISH_ROLLOUT_S

    var s = 0.0
        private set
    var lateral = 0.0
        private set
    var lateralVel = 0.0
        private set
    var speed = startSpeed.coerceAtLeast(26.0)
        private set
    var hp = maxHp
        private set
    var nitro = 0.45
        private set
    var elapsed = 0.0
        private set
    var penaltySeconds = 0.0
        private set
    var collisions = 0
        private set
    var rearEnds = 0
        private set
    var nearMisses = 0
        private set
    var combo = 0
        private set
    var bestCombo = 0
        private set

    private var coinItems = 0
    private var coinCredit = 0.0

    /** 획득 코인(아이템 + 아슬아슬 추월 보너스). 세라는 추월 코인이 1.5배다. */
    val coins: Int get() = coinItems + coinCredit.toInt()
    var tows = 0
        private set
    var topSpeed = 0.0
        private set
    var invuln = 0.0
        private set
    var towTimer = 0.0
        private set
    var lastEvent = ""
        private set
    var lastEventKind = EventKind.NONE
        private set
    var lastEventAt = -99.0
        private set
    var shake = 0.0
        private set
    var nitroActive = false
        private set
    var drifting = false
        private set
    var windNow = 0.0
        private set

    // ---- v0.4.0 주행 보조 아이템 지속시간(초)
    var adasTimer = 0.0
        private set
    var fsdTimer = 0.0
        private set
    var snowTireTimer = 0.0
        private set
    var magnetTimer = 0.0
        private set

    /** FSD 가 넣은 자동 조향 입력(-1~+1). 0 이면 자동 조향 중이 아니다. */
    var assistSteer = 0.0
        private set

    /** FSD 가 고른 목표 차선(laneF). 자율주행이 아니면 NaN. */
    var fsdLaneTarget = Double.NaN
        private set

    val adasActive: Boolean get() = adasTimer > 0.0
    val fsdActive: Boolean get() = fsdTimer > 0.0
    val magnetActive: Boolean get() = magnetTimer > 0.0

    private var adasWarnCooldown = 0.0
    private var fsdLaneCooldown = 0.0

    private var comboTimeout = 0.0
    private var wallCooldown = 0.0
    private var nextId = 1
    private var spawnCursor = 120.0
    private var itemCursor = 260.0

    /** v0.6.0: 이번 프레임에 교통 차량끼리 겹침이 발견되어 밀어낸 횟수(테스트·디버그용). */
    var separationPushes = 0
        private set

    val traffic = ArrayList<TrafficVehicle>()
    val items = ArrayList<RoadItem>()

    init {
        if (trafficEnabled) {
            repeat(targetTraffic()) { spawnOne(80.0 + it * 70.0) }
        }
    }

    val progress: Double get() = (s / track.finishS.coerceAtLeast(1.0)).coerceIn(0.0, 1.0)
    val remaining: Double get() = (track.finishS - s).coerceAtLeast(0.0)
    val speedKmh: Double get() = speed * 3.6

    /** 현재 위치의 실제 차선 수(테이퍼 구간에서는 소수). */
    val lanesNow: Double get() = track.lanesAt(s)

    /** 현재 위치의 주행 가능 반폭(m). 차선이 넓어지면 같이 넓어진다. */
    val playableHalfWidth: Double get() = playableHalfWidthAt(s)

    /**
     * v0.9.4: 주행 가능 반폭 = **화면에 그려진 가드레일** 위치 − 차체 반폭 − 여유.
     *
     * 예전에는 도로 끝(반폭) 안쪽 0.25m 에서 멈춰, 스크린샷처럼 차가 왼쪽 흰 실선 부근에
     * 있는데도 `가드레일 충돌` 이 떴다(갓길 1.05m + 여유가 통째로 버려져 있었다).
     * 이제 갓길까지 주행 폭에 넣고, 그리기([SceneBuilder.buildGuardrails])와 같은
     * [Track.GUARDRAIL_OFFSET_M] 을 쓴다.
     */
    fun playableHalfWidthAt(atS: Double): Double =
        track.halfWidthAt(atS) + Track.GUARDRAIL_OFFSET_M -
            car.widthM / 2.0 - Track.GUARDRAIL_CLEARANCE_M

    val totalTime: Double get() = (if (finishTime.isNaN()) elapsed else finishTime) + penaltySeconds

    fun lateralOfLane(laneF: Double, atS: Double = s): Double =
        track.laneCenterAt(laneF, atS)

    private fun targetTraffic(): Int = (DENSITY_BASE * trafficLevel.density).toInt()

    // ------------------------------------------------------------------ 진행

    private var surfaceSpanIndex = -1

    fun step(dt: Double, input: Input = Input()) {
        if (dt <= 0.0) return
        shake = max(0.0, shake - dt * 4.0)

        // ---- v0.9.0: 결승선을 지난 뒤에는 결과 화면 전까지 계속 달린다.
        if (status == RaceStatus.FINISHED) {
            stepFinishRollout(dt, input)
            return
        }

        if (status == RaceStatus.TOWING) {
            towTimer -= dt
            speed = max(0.0, speed - 26.0 * dt)
            if (towTimer <= 0.0) {
                tows++
                penaltySeconds += 10.0
                s = max(0.0, s - 160.0)
                lateral = 0.0
                lateralVel = 0.0
                speed = 14.0
                hp = maxHp * 0.45
                invuln = 2.0
                status = RaceStatus.RUNNING
                event(EventKind.TOW, "긴급 견인 완료 · 페널티 +10초")
            }
            return
        }
        if (status != RaceStatus.RUNNING) return

        elapsed += dt
        invuln = max(0.0, invuln - dt)
        wallCooldown = max(0.0, wallCooldown - dt)
        adasWarnCooldown = max(0.0, adasWarnCooldown - dt)
        adasTimer = max(0.0, adasTimer - dt)
        fsdTimer = max(0.0, fsdTimer - dt)
        snowTireTimer = max(0.0, snowTireTimer - dt)
        magnetTimer = max(0.0, magnetTimer - dt)
        if (fsdTimer <= 0.0) {
            fsdLaneTarget = Double.NaN
            fsdLaneCooldown = 0.0
        }
        val grip = effectiveGrip
        updateHazardAwareness(dt)

        // ---- v0.4.0 자율주행(FSD): 수동 핸들이 아니면 목표 차선을 다시 고른다.
        val fsdAuto = fsdTimer > 0.0 && abs(input.steer) <= FSD_MANUAL_STEER
        if (fsdAuto) updateFsdPlan(dt)

        // ---- 종방향 (자동 가속 + 브레이크/니트로)
        var vMax = car.topSpeedMps
        // v0.7.0: 비포장 구간은 낼 수 있는 최고 속도가 낮고 차체가 계속 흔들린다.
        val surf = surfaceNow
        if (surf.unpaved) {
            vMax *= surf.speedFactor
            shake = max(shake, (0.06 + (speed / 90.0) * 0.16).coerceAtMost(0.30))
        }
        val span = track.surfaceSpanAt(s)
        val spanIdx = if (span == null) -1 else track.surfaces.indexOf(span)
        if (spanIdx != surfaceSpanIndex) {
            surfaceSpanIndex = spanIdx
            if (span != null) {
                event(
                    EventKind.HAZARD,
                    "${span.surface.icon} ${span.surface.label} 구간 · ${(span.length / 1000.0 * 10).roundToInt() / 10.0}km · 감속하세요",
                )
            }
        }
        val brakeVal = input.brake.coerceIn(0.0, 1.0)
        nitroActive = input.nitro && nitro > 0.001 && speed > 4.0
        if (nitroActive) {
            nitro = max(0.0, nitro - dt * 0.34 * car.nitroDrain)
            vMax *= 1.0 + 0.12 * car.nitroBoost
        }
        // v0.4.0 보조 주행: 반자율(안전거리)·자율주행(곡선 권장속도·목표 차선 앞차)이
        // 이번 프레임의 속도 상한을 낮춘다. 상한에 닿으면 더 밟지 않고, 넘으면 비상 제동한다.
        // v0.9.6: 보조 상한이 없을 때는 무한대로 둔다. 예전에는 vMax 로 시작해
        // 니트로 종료·비포장 진입으로 vMax 가 낮아진 순간 아래 비상 제동(26m/s^2)이
        // 걸려 속도가 뚝 떨어졌다.
        var assistCap = Double.POSITIVE_INFINITY
        if (adasTimer > 0.0) assistCap = min(assistCap, adasSpeedLimit(grip))
        if (fsdAuto) {
            assistCap = min(assistCap, min(recommendedSpeedForAhead(200.0), fsdSpeedLimit(grip)))
        }
        // v0.5.0: 헤드라이트 없이 어두운 구간을 달리면 앞이 보이지 않아 속도를 낼 수 없다.
        // v0.9.2: 눈·비 같은 기상 시야 저하는 속도 상한이 아니라 미끄럼으로 느끼게 한다.
        //         (예전에는 눈보라 구간에서 최고속의 62%로 묶여 "눈이 오면 차가 답답하게 느려진다"는
        //          느낌의 큰 원인이었다. 이제 밤/터널의 어둠만 속도를 제한한다.)
        if (nightNow && visibilityNow < 0.5) assistCap = min(assistCap, car.topSpeedMps * LOW_VIS_SPEED_CAP)
        // v0.9.2: 구동 접지도 그립과 분리 — 눈에서도 가속이 89% 남는다.
        val tractionFactor = SurfaceDynamics.traction(grip)
        var accel = car.accel * TireMath.accelMul(tire, weatherNow) * tractionFactor *
            (1.0 - (speed / vMax) * (speed / vMax)) *
            (1.0 - (1.0 - BRAKE_RESIDUAL) * brakeVal)
        if (nitroActive) accel += 7.8 * car.nitroBoost
        if (brakeVal > 0.0) accel -= BRAKE_DECEL * grip * brakeVal
        accel -= 0.22
        // 보조 상한에 닿아 있으면 가속하지 않는다(밟아서 다시 넘지 않게).
        if (speed >= assistCap && accel > 0.0) accel = 0.0
        // v0.9.6: 니트로가 끝나거나 비포장에 들어서 vMax 가 갑자기 낮아져도 속도를
        // 그 자리에서 vMax 로 잘라내지 않는다(순간 감속으로 느껴짐). 위 accel 식의
        // (1-(v/vMax)^2) 항이 음수가 되어 서서히 끌어내린다.
        val nextSpeed = speed + accel * dt
        speed = if (speed <= vMax) nextSpeed.coerceIn(0.0, vMax)
        else max(vMax, nextSpeed).coerceAtLeast(0.0)

        // ---- v0.4.0 반자율·자율주행: 상한을 넘으면 비상 제동으로 끌어내린다
        // (감속도 ADAS_BRAKE 로 v² = 2as 를 만족하므로 앞차와 부딫히지 않는다)
        if (speed > assistCap) {
            speed = max(assistCap, speed - ADAS_BRAKE * grip * dt)
            if (adasTimer > 0.0 && adasWarnCooldown <= 0.0) {
                adasWarnCooldown = 3.0
                event(EventKind.ASSIST, "🛡 반자율 · 안전거리 유지")
            }
        }

        // ---- 곡선 원심력
        val pose = track.poseAt(s)
        val k = pose.curvature
        val required = speed * speed * abs(k)
        val available = LAT_GRIP * grip
        val excess = required - available
        drifting = excess > 0.0
        if (excess > 0.0) {
            // v0.9.2: 미끄러운 노면은 바깥으로 더 크게 흘러가고, 미끄러지는 만큼 속도는 덜 깎인다.
            lateralVel -= sign(k) * excess * dt * SurfaceDynamics.driftPush(grip)
            speed = max(0.0, speed - excess * 0.35 * SurfaceDynamics.scrubScale(grip) * dt)
        }

        // ---- 측풍
        windNow = if (weatherNow.windAccel > 0.0) {
            weatherNow.windAccel * sin(2 * PI * (elapsed / 4.6 + windPhase))
        } else 0.0
        lateralVel += windNow * dt

        // ---- 조향
        // v0.9.2: 조향 최대 속도(authority)와 응답(response)을 노면 그립에서 분리했다.
        //  눈이 와도 방향 전환 속도는 그대로에 가깝고, 대신 차체가 명령보다 더 흘러간다(slide).
        val steerCap = STEER_BASE * car.handling * SurfaceDynamics.authority(grip) *
            (0.45 + 0.55 * (speed / 45.0).coerceIn(0.0, 1.0))
        val steerCmd = if (fsdAuto) fsdSteerInput(steerCap) else input.steer.coerceIn(-1.0, 1.0)
        assistSteer = if (fsdAuto) steerCmd else 0.0
        val target = steerCmd * steerCap
        // 핸들을 놓거나 줄이는 쪽이면 미끄러운 노면에서 옆 속도가 더 오래 살아남는다(관성).
        // 반대로 핸들을 꺾는 쪽(부호가 바뀌거나 더 키우는 쪽)은 늘 바로 먹는다.
        val releasing = target * lateralVel >= 0.0 && abs(target) < abs(lateralVel)
        val hold = if (releasing) SurfaceDynamics.hold(grip) else 1.0
        lateralVel += (target - lateralVel) * min(1.0, dt * SurfaceDynamics.response(grip) * hold)
        lateral += lateralVel * dt * SurfaceDynamics.slide(grip)
        // 측풍은 조향과 별개로 차체를 직접 옆으로 민다(카운터 스티어 필요).
        lateral += windNow * 0.55 * dt

        // ---- 가드레일 (그 지점의 실제 도로 반폭을 쓴다: 차선이 늘면 주행 폭도 는다)
        val limit = playableHalfWidthAt(s)
        if (abs(lateral) > limit) {
            lateral = sign(lateral) * limit
            val impact = abs(lateralVel)
            lateralVel = -lateralVel * 0.2
            if (wallCooldown <= 0.0) {
                damage((3.0 + impact * 1.4) / car.durability)
                speed *= 0.90
                shake = max(shake, 0.32)
                wallCooldown = 0.4
                event(EventKind.WALL, "가드레일 충돌")
            }
        }

        val oldS = s
        s += speed * dt

        // ---- 차선 변화 안내(합류·축소)
        updateLaneAwareness()

        // ---- 교통/아이템
        updateTraffic(dt, oldS)
        updateItems(dt, oldS)
        checkInteractions(oldS)

        topSpeed = max(topSpeed, speed)
        if (comboTimeout > 0.0) {
            comboTimeout -= dt
            if (comboTimeout <= 0.0) combo = 0
        }

        // ---- v0.5.0 타임 어택 고스트: 일정 간격으로 궤적을 남긴다.
        // v0.9.6: 표본 시간은 페널티를 포함한 totalTime 축으로 남긴다. 예전에는
        // elapsed 축이라 견인 페널티(+10초)가 있는 베스트 런은 고스트가 결승선에
        // 기록 시간보다 10초 일찍 도착해 HUD 앞섬/뒤짐과 결승 차이가 어긋났다.
        val ghostT = elapsed + penaltySeconds
        if (collectGhost && GhostRecorder.shouldSample(lastGhostT, ghostT)) {
            lastGhostT = ghostT
            trajectory.add(GhostSample(ghostT, s, lateral))
        }

        if (s >= track.finishS) {
            // 결승선을 통과해도 속도를 줄이지 않는다 — 도로가 이어지는 만큼 더 달려 빠져나간 뒤
            // 결과 화면으로 넘어간다([stepFinishRollout]).
            finishTime = elapsed
            status = RaceStatus.FINISHED
            event(EventKind.NONE, "결승선 통과")
        }
    }

    /**
     * v0.9.0: 결승선 통과 후 빠져나가는 주행.
     *
     * 예전에는 `status == FINISHED` 가 되는 순간 시뮬레이션이 멈춰, 플레이어 차와 교통 차량이
     * 결승선 위에서 얼어붙었다(차가 정차한 채 결과 화면이 떠 버림). 이제 결과 화면 전까지
     * [FINISH_ROLLOUT_S] 초 동안 속도를 유지한 채 계속 달리고, 그동안에는 충돌·코인·페널티를
     * 새로 계산하지 않는다(이미 끝난 주행이 억울하게 깎이지 않게).
     */
    private fun stepFinishRollout(dt: Double, input: Input) {
        finishRollout += dt
        elapsed += dt
        nitroActive = false
        drifting = false
        // 브레이크를 밟으면 그때만 감속한다(자동 감속으로 멈춰 서지 않는다).
        if (input.brake > 0.0) {
            speed = max(0.0, speed - BRAKE_DECEL * effectiveGrip * input.brake * dt)
        }
        val rolloutGrip = effectiveGrip
        val steerCap = STEER_BASE * car.handling * SurfaceDynamics.authority(rolloutGrip)
        lateralVel += ((input.steer.coerceIn(-1.0, 1.0) * steerCap) - lateralVel) *
            min(1.0, dt * SurfaceDynamics.response(rolloutGrip))
        lateral += lateralVel * dt * SurfaceDynamics.slide(rolloutGrip)
        val limit = playableHalfWidthAt(s)
        if (abs(lateral) > limit) {
            lateral = sign(lateral) * limit
            lateralVel = -lateralVel * 0.2
        }
        val oldS = s
        s += speed * dt
        // 도로 끝을 넘어가면 마지막 지점에 붙인다(장면 밖으로 나가지 않게).
        val endLimit = track.length - 1.5
        if (s > endLimit) s = endLimit

        // 주변 교통 차량도 같이 계속 달린다.
        updateTraffic(dt, oldS)
        topSpeed = max(topSpeed, speed)
    }

    // ------------------------------------------------------------------ 돌발 기상

    /** 돌발 구간 진입을 알리고, 어두운 구간에서 헤드라이트를 켜며, 시야 경고를 낸다. */
    private fun updateHazardAwareness(dt: Double) {
        darkWarnCooldown = max(0.0, darkWarnCooldown - dt)
        val h = hazardNow
        if (h == null) {
            hazardAnnounced = -1
            // 구간을 벗어나면 헤드라이트는 자동으로 돌아온다.
            if (!headlightsOn) headlightsOn = true
            return
        }
        val key = (h.startS * 10).toInt()
        if (hazardAnnounced != key) {
            hazardAnnounced = key
            if (h.kind.night) headlightsOn = true
            val extra = when (h.kind) {
                HazardKind.STORM -> if (snowTireActive) " · ❄ 스노우 타이어가 버텨 줍니다" else ""
                HazardKind.BLIZZARD -> if (snowTireActive) " · ❄ 스노우 타이어 접지 유지" else " · ❄ 스노우 타이어를 챙기세요"
                HazardKind.NIGHT_TUNNEL -> " · 💡 헤드라이트 자동 점등"
            }
            event(EventKind.HAZARD, "${h.kind.icon} ${h.kind.label} ${(h.lengthM / 1000.0).coerceAtLeast(0.1).let { "%.1f".format(java.util.Locale.US, it) }}km$extra")
        }
        if (visibilityNow < 0.5 && darkWarnCooldown <= 0.0) {
            darkWarnCooldown = 3.5
            event(EventKind.HAZARD, "💡 헤드라이트를 켜세요 · 앞이 보이지 않습니다")
        }
    }

    // ------------------------------------------------------------------ 차선 변화

    private val announcedLaneChanges = HashSet<Long>()

    /** 다가오는 차선 감소·합류를 한 번만 알린다. 표지판·노면 화살표와 같은 지점이다. */
    private fun updateLaneAwareness() {
        val tr = track.laneTransitionNear(s, 130.0) ?: return
        val key = (tr.s * 10).toLong()
        if (!announcedLaneChanges.add(key)) return
        if (tr.narrows) {
            event(
                EventKind.LANE,
                "차선 감소 · ${tr.fromLanes.toInt()}→${tr.toLanes.toInt()}차선 합류",
            )
        } else if (tr.widens) {
            event(EventKind.LANE, "차선 증가 · ${tr.toLanes.toInt()}차선 구간")
        }
    }

    // ------------------------------------------------------------------ 교통

    /**
     * v0.6.0: 교통 차량 한 프레임 진행.
     *
     * 예전에는 차마다 정해진 속도로 그냥 앞으로 밀어 버려서, 빠른 차가 느린 차를 그대로
     * 뚫고 지나가 두 차가 겹쳐 보였다. 이제는
     * 1) 차선 계획(합류·차선 변경) → 2) 차선 이동 → 3) 앞차 간격 추종 → 4) 하드 분리
     * 순서로 움직여, 같은 차로 띠에 있는 차 두 대가 겹치는 일이 남지 않는다.
     */
    private fun updateTraffic(dt: Double, oldS: Double) {
        val target = targetTraffic()
        separationPushes = 0
        for (t in traffic) {
            t.cooldown -= dt
            planLane(t)
        }
        for (t in traffic) animateLane(t, dt)
        advanceTraffic(dt)
        enforceTrafficSeparation()
        // v0.9.3: 도로 끝(결승선 너머 빠져나가는 구간의 끝)을 지난 차는 지운다.
        // 예전에는 s만 계속 커지고 화면에는 트랙 마지막 지점에 붙어 그려져, 결승선 부근에서
        // 교통 차량들이 한 점에 겹친 채 멈춰 선 것처럼 보였다(사용자: "여전히 종점에서는 다른
        // 차들이 다 멈춰 있어"). 도로가 끝나면 차는 빠져나간 것으로 본다.
        traffic.removeAll {
            it.s < oldS - 120.0 || it.s > oldS + 1600.0 || it.s > roadEndS()
        }

        // 앞쪽에 차량을 계속 채워 넣는다.
        if (trafficEnabled) {
            var guard = 0
            while (traffic.size < target && guard < 80) {
                guard++
                spawnCursor = max(spawnCursor, oldS + 200.0)
                if (spawnCursor > oldS + 1200.0) break
                // 도로 끝을 넘어선 자리에는 세우지 않는다(보이지 않는 곳에 멈춘 차가 남는다).
                if (spawnCursor > roadEndS() - SPAWN_END_MARGIN_M) break
                // 자리가 없으면 그 지점은 건너뛰고 더 앞에서 다시 시도한다(예전에는 곧바로 멈춰
                // 교통량이 목표치에 못 미치는 일이 있었다).
                spawnOne(spawnCursor)
                spawnCursor += 26.0 + rnd.nextDouble() * 34.0
            }
        }
    }

    /** 교통 차량이 달릴 수 있는 마지막 지점(트랙 끝). 도로 끝을 넘어가면 지운다. */
    private fun roadEndS(): Double = track.length - TRAFFIC_END_KEEP_M

    /** 차로 띠 판정에 쓰는 횡 오프셋. 차선 변경 중이면 실제 횡위치가 그대로 나온다. */
    private fun latOf(t: TrafficVehicle, atS: Double = t.s): Double =
        track.laneCenterAt(t.laneF, atS)

    /** 두 차가 차체 상자 기준으로 같은 차로 띠에 있는지(차폭 절반의 합 + 여유). */
    private fun sameBand(latA: Double, widthA: Double, latB: Double, widthB: Double): Boolean =
        abs(latA - latB) < (widthA + widthB) / 2.0 + SEPARATION_LATERAL_M

    /**
     * 차선 계획. 도로가 좁아져 지금 차선이 사라지면 남은 차로로 반드시 합류하고,
     * 그렇지 않으면 가끔 안전한 차선으로 옮긴다.
     */
    private fun planLane(t: TrafficVehicle) {
        val lanes = track.laneCountAt(t.s).coerceAtLeast(1)
        val maxLane = (lanes - 1).coerceAtLeast(0)
        // 도로 폭(테이퍼 포함) 안에 차체가 들어가는 최대 차선 위치.
        val usable = usableLaneF(t.s, t.kind.widthM)
        if (t.laneF > usable + 1e-6) {
            // 사라지는 차로에 남아 있다: 도로 폭에 맞춰 안쪽으로 밀어 넣고 합류를 시작한다.
            // (그대로 두면 차가 갓길·가드레일 바깥으로 그려져 앞차와 겹쳐 보인다)
            t.laneF = usable
            val target = min(maxLane, kotlin.math.floor(usable + 1e-6).toInt().coerceAtLeast(0))
            if (t.targetLane > target) t.targetLane = target
            if (!t.changing) {
                t.changing = true
                t.changePrep = 0.5
                t.originLane = target
                t.reservedLane = target
                t.forcedMerge = true
                t.holdTime = 0.0
            }
            return
        }
        if (t.targetLane > maxLane) t.targetLane = maxLane
        if (t.changing || t.cooldown > 0.0) return
        maybeChangeLane(t)
    }

    /**
     * [atS] 지점에서 차폭 [widthM] 인 차가 도로를 벗어나지 않고 있을 수 있는 최대 차선 위치.
     * 차선 중심이 도로 반폭 - 차폭/2 를 넘지 않도록 식을 풀면 lanes - 0.5 - width/(2·차선폭) 이다.
     */
    fun usableLaneF(atS: Double, widthM: Double): Double {
        val lanes = track.lanesAt(atS)
        val w = track.laneWidthM.coerceAtLeast(0.1)
        return (lanes - 0.5 - widthM / (2.0 * w)).coerceAtLeast(0.0)
    }

    /** 차선 변경 애니메이션. 옆 차선에 붙어 오는 차가 있으면 그 자리에서 기다린다. */
    private fun animateLane(t: TrafficVehicle, dt: Double) {
        if (!t.changing) return
        t.changePrep -= dt
        if (t.changePrep > 0.0) return
        val diff = t.targetLane - t.laneF
        if (abs(diff) < 1e-6) {
            finishLaneChange(t)
            return
        }
        // 합류가 아닌 차선 변경은 움직이는 방향의 차로 띠가 비었을 때만 횡이동한다.
        if (!t.forcedMerge && !laneStepClear(t)) {
            t.holdTime += dt
            // 오래 막히면 원래 차선으로 돌아가 다시 기다린다(차선 사이에 걸친 채 겹치는 것 방지).
            if (t.holdTime > LANE_CHANGE_HOLD_MAX && abs(t.laneF - t.originLane) > 0.05) {
                // 복귀할 때도 깜빡이가 한 번 더 보이도록 준비 시간을 다시 준다.
                t.targetLane = t.originLane
                t.changePrep = LANE_CHANGE_PREP
                t.cooldown = 1.2
                t.holdTime = 0.0
                t.reservedLane = -1
            }
            return
        }
        t.holdTime = 0.0
        val step = LANE_CHANGE_RATE * dt
        if (abs(diff) <= step) {
            t.laneF = t.targetLane.toDouble()
            finishLaneChange(t)
        } else {
            t.laneF += sign(diff) * step
        }
    }

    private fun finishLaneChange(t: TrafficVehicle) {
        t.changing = false
        t.forcedMerge = false
        t.reservedLane = -1
        t.originLane = t.targetLane
        t.changePrep = 0.0
        t.cooldown = 2.5 + rnd.nextDouble() * 4.0
    }

    /**
     * 차선 변경 중인 차가 옆 차선으로 조금 더 나아가도 되는지.
     * 지금 횡위치 기준으로 한 발 앞선 위치에서 차체 상자가 겹칠 차가 있는지 본다.
     */
    private fun laneStepClear(t: TrafficVehicle): Boolean {
        val dir = sign(t.targetLane - t.laneF)
        if (abs(dir) < 0.5) return true
        val probe = latOf(t, t.s) + track.laneWidthM * 0.35 * dir
        for (o in traffic) {
            if (o.id == t.id) continue
            if (!sameBand(probe, t.kind.widthM, latOf(o), o.kind.widthM)) continue
            val gap = abs(o.s - t.s) - (t.kind.lengthM + o.kind.lengthM) / 2.0
            // 바로 앞뒤에 붙은 차가 있으면 횡이동을 멈춘다.
            if (gap < 2.0) return false
            // v0.9.6: 앞차뿐 아니라 뒤에서 빠르게 따라붙는 차도 본다. 예전 식은
            // o.s > t.s 일 때만 검사해, 뒤차가 차선 변경 중인 차를 그대로 밀고
            // 들어오는 경우를 놓쳤다.
            val closing = if (o.s > t.s) t.speed - o.speed else o.speed - t.speed
            if (closing > 0.5 && gap / closing < 0.9) return false
        }
        return true
    }

    /** 앞차를 추종해 속도를 정하고 전진한다. */
    private fun advanceTraffic(dt: Double) {
        for (t in traffic) {
            t.prevS = t.s
            val before = t.speed
            t.speed = followSpeed(t, dt)
            // v0.6.0: 실제로 감속 중이면 후미등을 밝힌다(뒤에서 보는 재미·경고)
            t.braking = t.speed < before - 0.02 || t.speed < 1.0
            t.s += t.speed * dt
        }
    }

    /** 같은 차로 띠의 가장 가까운 앞차(내 차도 포함). */
    private fun followLeader(t: TrafficVehicle): Ahead? {
        val tLat = latOf(t)
        var best: Ahead? = null
        for (o in traffic) {
            if (o.id == t.id) continue
            val ds = o.s - t.s
            if (ds <= 0.0 || ds > 200.0) continue
            if (!sameBand(tLat, t.kind.widthM, latOf(o), o.kind.widthM)) continue
            val gap = ds - (t.kind.lengthM + o.kind.lengthM) / 2.0
            if (best == null || gap < best.gap) best = Ahead(gap, o.speed)
        }
        // 내 차도 앞차다: 교통 차량이 내 차를 뚫고 지나가지 않게 한다.
        val dsPlayer = s - t.s
        if (dsPlayer > 0.0 && dsPlayer <= 200.0 &&
            sameBand(tLat, t.kind.widthM, lateral, car.widthM)
        ) {
            val gap = dsPlayer - (t.kind.lengthM + car.lengthM) / 2.0
            if (best == null || gap < best.gap) best = Ahead(gap, speed)
        }
        return best
    }

    /**
     * 앞차와의 간격으로 이번 프레임 목표 속도를 구한다.
     * v² = v앞² + 2·a·(여유거리) 로 "부딪히지 않고 따라잡을 수 있는 속도"를 계산한다.
     */
    private fun followSpeed(t: TrafficVehicle, dt: Double): Double {
        val leader = followLeader(t)
        val wanted = if (leader == null) {
            t.cruiseSpeed
        } else {
            val stopGap = CAR_FOLLOW_STOP_GAP + t.speed * CAR_FOLLOW_HEADWAY
            if (leader.gap <= stopGap) {
                leader.speed
            } else {
                val free = leader.gap - stopGap
                min(t.cruiseSpeed, sqrt(leader.speed * leader.speed + 2.0 * TRAFFIC_BRAKE * free))
            }
        }
        return when {
            t.speed < wanted - 0.01 -> min(wanted, t.speed + TRAFFIC_ACCEL * dt)
            t.speed > wanted + 0.01 -> max(wanted, t.speed - TRAFFIC_BRAKE * 1.15 * dt)
            else -> wanted
        }
    }

    /**
     * v0.6.0: 교통 차량끼리 차체 상자가 겹치면 뒤차를 앞차 뒤로 밀어낸다(하드 분리).
     * 추종 로직이 먼저 간격을 벌리므로 여기까지 오는 경우는 드물지만, 차선 변경·합류·
     * 프레임 점프처럼 예측이 어긋난 순간에도 겹침이 남지 않게 하는 최종 안전장치다.
     */
    private fun enforceTrafficSeparation() {
        if (traffic.size < 2) return
        repeat(SEPARATION_PASSES) {
            val order = traffic.sortedBy { it.s }
            var moved = false
            // v0.9.6: 정렬 순서의 이웃 쌍만 보면, 사이에 다른 차선 차가 끼어 있는
            // 같은 차로 두 차의 겹침을 놓친다(A·C 같은 차로, B 다른 차선에서 s 순서
            // A<B<C). 닿을 수 있는 거리 안의 모든 쌍을 검사한다(차량 최대 28대라
            // O(n^2) 여도 프레임 비용은 무시할 수준).
            for (i in order.indices) {
                val rear = order[i]
                for (j in i + 1 until order.size) {
                    val front = order[j]
                    val halfSum = (rear.kind.lengthM + front.kind.lengthM) / 2.0 + SEPARATION_MARGIN
                    val ds = front.s - rear.s
                    if (ds >= halfSum) {
                        // 더 앞의 차는 차체 길이가 최대여도 닿지 않으면 중단.
                        if (ds >= MAX_TRAFFIC_HALF_SUM) break
                        continue
                    }
                    if (!sameBand(latOf(rear), rear.kind.widthM, latOf(front), front.kind.widthM)) continue
                    rear.s = front.s - halfSum
                    if (rear.speed > front.speed) rear.speed = front.speed
                    separationPushes++
                    moved = true
                }
            }
            if (!moved) return
        }
    }

    /** 이 차선 [atS] 지점에 새 차를 놓아도 되는지(앞뒤 간격·차선 변경 예약까지 본다). */
    private fun laneClearForSpawn(lane: Int, atS: Double, kind: TrafficKind, speed: Double): Boolean {
        val lat = track.laneCenterAt(lane.toDouble(), atS)
        val need = SPAWN_MIN_GAP + speed * SPAWN_HEADWAY
        for (o in traffic) {
            val band = sameBand(lat, kind.widthM, latOf(o), o.kind.widthM) ||
                (o.reservedLane == lane && abs(o.s - atS) < need * 2.0) ||
                (o.targetLane == lane && o.changing && abs(o.s - atS) < need * 2.0)
            if (!band) continue
            val gap = abs(o.s - atS) - (kind.lengthM + o.kind.lengthM) / 2.0
            if (gap < need) return false
        }
        return true
    }

    private fun spawnOne(atS: Double): Boolean {
        if (atS > s + 1200.0) return false
        val lanes = track.laneCountAt(atS).coerceAtLeast(1)
        // v0.8.0: 11종 차종을 가중치로 고른다(무거운 화물차가 승용차보다 드물게 나온다).
        val kind = TrafficKind.forRoll(rnd.nextInt(TrafficKind.totalWeight))
        val base = kind.speedMin + rnd.nextDouble() * (kind.speedMax - kind.speedMin)
        val rushFactor = if (trafficLevel == TrafficLevel.RUSH) 0.82 else 1.0
        val v = base * rushFactor
        // 차선 하나를 무작위로 고른 뒤, 그 자리가 막혀 있으면 다른 차선을 차례로 살핀다.
        val start = rnd.nextInt(lanes)
        for (k in 0 until lanes) {
            val lane = (start + k) % lanes
            if (!laneClearForSpawn(lane, atS, kind, v)) continue
            traffic.add(
                TrafficVehicle(
                    id = nextId++,
                    s = atS,
                    laneF = lane.toDouble(),
                    targetLane = lane,
                    speed = v,
                    kind = kind,
                    colorSeed = rnd.nextInt(97),
                )
            )
            return true
        }
        return false
    }

    /** 후보 차선으로 지금 옮겨도 되는지(앞뒤 간격 + 뒤에서 따라오는 차의 접근 시간). */
    private fun laneChangeSafe(t: TrafficVehicle, cand: Int): Boolean {
        val targetLat = track.laneCenterAt(cand.toDouble(), t.s)
        for (o in traffic) {
            if (o.id == t.id) continue
            val band = sameBand(targetLat, t.kind.widthM, latOf(o), o.kind.widthM)
            val reserved = o.reservedLane == cand && abs(o.s - t.s) < 60.0
            if (!band && !reserved) continue
            val ds = o.s - t.s
            val gap = abs(ds) - (t.kind.lengthM + o.kind.lengthM) / 2.0
            val minGap = max(LANE_CHANGE_MIN_GAP, t.speed * LANE_CHANGE_HEADWAY)
            if (gap < minGap) return false
            // 뒤에서 빠르게 따라오는 차가 있으면 그 차가 닿기 전에 끝낼 수 없으므로 포기한다.
            val closing = if (ds >= 0.0) t.speed - o.speed else o.speed - t.speed
            if (closing > 0.5 && gap / closing < LANE_CHANGE_TIME_GAP) return false
        }
        return true
    }

    private fun maybeChangeLane(t: TrafficVehicle) {
        val lanes = track.laneCountAt(t.s).coerceAtLeast(1)
        if (lanes < 2) return
        val rushBonus = if (trafficLevel == TrafficLevel.RUSH) 0.09 else 0.0
        val chance = 0.08 + rushBonus
        // 앞차가 느리면 비켜서려는 성향
        val blocked = traffic.any {
            it.id != t.id && abs(it.laneF - t.laneF) < 0.6 && it.s > t.s &&
                it.s - t.s < 55.0 && it.speed < t.speed - 1.0
        }
        if (rnd.nextDouble() > (if (blocked) chance + 0.35 else chance)) {
            t.cooldown = 1.0
            return
        }
        val candidates = listOf(t.targetLane - 1, t.targetLane + 1)
            .filter { it in 0 until lanes }
            .filter { laneChangeSafe(t, it) }
            .filter { cand -> abs(track.laneCenterAt(cand.toDouble(), t.s) - latOf(t)) > 1e-6 }
        if (candidates.isEmpty()) {
            t.cooldown = 1.0
            return
        }
        val cand = candidates[rnd.nextInt(candidates.size)]
        t.originLane = t.targetLane
        t.targetLane = cand
        t.changing = true
        t.changePrep = LANE_CHANGE_PREP
        t.reservedLane = cand
        t.forcedMerge = false
        t.holdTime = 0.0
    }

    // ------------------------------------------------------------------ 충돌/추월

    private fun checkInteractions(oldS: Double) {
        var contacted = false
        for (t in traffic) {
            val lat = lateralOfLane(t.laneF)
            val dLat = lateral - lat
            val halfSumS = (car.lengthM + t.kind.lengthM) / 2.0
            val halfSumLat = (car.widthM + t.kind.widthM) / 2.0

            // ---- 연속(swept) 충돌 판정 -------------------------------------------------
            // 프레임 시작·끝의 상대 거리만 보면, 후방에서 빠르게 따라붙는 차가 한 프레임 사이로
            // 내 차를 뚫고 지나가 충돌 없이 겹쳐 보이는 버그가 생긴다. 두 점이 모두 떨어져 있어도
            // 부호가 뒤집혔으면(뚫고 지나감) 접촉으로 본다.
            val relStart = t.prevS - oldS
            val relEnd = t.s - s
            val sGap = min(abs(relStart), abs(relEnd))
            val crossed = (relStart < 0.0 && relEnd > 0.0) || (relStart > 0.0 && relEnd < 0.0)
            val touchingS = sGap < halfSumS || crossed
            if (touchingS && abs(dLat) < halfSumLat) {
                // v0.6.0: 겹침은 내구도·무적과 상관없이 항상 물리적으로 풀어 둔다.
                // (예전에는 무적 0.9초 동안 판정만 건너뛰어 두 차가 겹친 채로 지나가는 일이 있었다)
                if (resolveContact(t, halfSumS, halfSumLat)) contacted = true
                if (invuln > 0.0) continue
                val closing = max(0.0, speed - t.speed)
                // 프레임 시작에 뒤에 있던 차가 따라붙어 닿았다면 후방 추돌이다
                // (프레임 사이로 뚫고 나와 앞에 있게 된 경우 포함).
                if (relStart < 0.0) {
                    // ---- 후방 추돌: 뒤차가 더 빨리 따라붙어 내 차를 밀어낸다.
                    val rearClosing = max(0.0, t.speed - speed)
                    damage((4.0 + rearClosing * 0.34 + closing * 0.10) / car.durability)
                    speed = max(speed, min(t.speed * 1.04, car.topSpeedMps))
                    lateralVel += sign(if (dLat == 0.0) 1.0 else dLat) * 1.9
                    rearEnds++
                    event(EventKind.COLLISION, "${t.kind.label}에 뒤에서 추돌!")
                } else {
                    // ---- 앞차 추돌
                    damage((5.0 + closing * 0.30) / car.durability)
                    speed = min(speed, t.speed * 0.55 + 2.0)
                    lateralVel += sign(if (dLat == 0.0) 1.0 else dLat) * 2.4
                    event(EventKind.COLLISION, "${t.kind.label}와 충돌!")
                }
                collisions++
                combo = 0
                comboTimeout = 0.0
                invuln = 0.9
                shake = 1.0
                continue
            }

            // 이번 프레임에 우리가 앞질렀는가?
            if (relStart > 0.0 && relEnd <= 0.0) {
                val gap = abs(dLat) - halfSumLat
                if (gap in -0.05..0.95) {
                    nearMisses++
                    combo = min(combo + 1, 30)
                    bestCombo = max(bestCombo, combo)
                    comboTimeout = 5.0
                    // 카이 패시브: 추월 직후 니트로 충전이 25% 빠르다.
                    nitro = min(1.0, nitro + (0.12 + min(0.05 * combo, 0.25)) * driver.nitroMul)
                    // 세라 패시브: 추월 코인 보너스 1.5배(기본 2회당 1코인).
                    coinCredit += 0.5 * driver.nearMissCoinMul
                    event(EventKind.NEAR_MISS, if (combo > 1) "아슬아슬 추월 ×$combo" else "아슬아슬 추월!")
                }
            }
        }
        // 내 차를 밀어낸 뒤 교통 차량끼리 다시 붙었을 수 있으니 한 번 더 벌려 둔다.
        if (contacted) {
            enforceTrafficSeparation()
            resolveAllContacts()
        }
    }

    /** 내 차와 겹쳐 있는 교통 차량을 모두 찾아 밀어낸다(프레임 안에서 두 번 돌려 확실히 풀어 준다). */
    private fun resolveAllContacts() {
        for (t in traffic) {
            val halfSumS = (car.lengthM + t.kind.lengthM) / 2.0
            val halfSumLat = (car.widthM + t.kind.widthM) / 2.0
            resolveContact(t, halfSumS, halfSumLat)
        }
    }

    /**
     * v0.6.0: 내 차와 교통 차량의 차체 상자가 겹쳐 있으면 최소 침투축으로 밀어 없앤다.
     *
     * 종방향으로 조금만 겹쳤으면 앞뒤로, 옆으로 조금만 겹쳤으면 좌우로 민다(최소 이동 거리).
     * 앞뒤 접촉에서 교통 차량이 앞이면 내 차를 그 차 뒤로 물리고, 뒤면 그 차를 내 차 뒤로
     * 물린다. 옆 접촉은 내 차만 옆으로 비켜 세운다.
     *
     * @return 실제로 겹쳐 있어 자리를 옮겼으면 true
     */
    private fun resolveContact(t: TrafficVehicle, halfSumS: Double, halfSumLat: Double): Boolean {
        val dS = t.s - s
        val overlapS = halfSumS - abs(dS)
        if (overlapS <= 0.0) return false
        val lat = lateralOfLane(t.laneF)
        val dLat = lateral - lat
        val overlapLat = halfSumLat - abs(dLat)
        if (overlapLat <= 0.0) return false
        if (overlapS <= overlapLat) {
            if (dS >= 0.0) {
                // 교통 차량이 앞: 내 차를 그 차 범퍼 뒤로 물린다(그 차를 밀면 앞차와 또 겹친다).
                s = max(0.0, t.s - halfSumS - SEPARATION_MARGIN)
            } else {
                // 교통 차량이 뒤: 그 차를 내 차 범퍼 뒤로 물리고 속도를 맞춘다.
                t.s = s - halfSumS - SEPARATION_MARGIN
                if (t.speed > speed) t.speed = speed
            }
        } else {
            // 옆으로 스친 접촉: 내 차를 차 옆으로 밀어낸다(차선·주행 거리는 유지).
            val side = if (dLat >= 0.0) 1.0 else -1.0
            val want = lat + side * (halfSumLat + SEPARATION_MARGIN)
            val limit = playableHalfWidthAt(s)
            lateral = want.coerceIn(-limit, limit)
            if (side * lateralVel < 0.0) lateralVel = 0.0
        }
        return true
    }

    private fun damage(amount: Double) {
        hp -= amount
        if (hp <= 0.0) {
            hp = 0.0
            status = RaceStatus.TOWING
            towTimer = 2.2
            event(EventKind.TOW, "내구도 0 · 긴급 견인 중")
        }
    }

    // ------------------------------------------------------------------ 아이템

    private fun updateItems(dt: Double, oldS: Double = s) {
        // v0.9.6: 결승선 너머에는 아이템을 깔지 않는다(빠져나가는 구간에서 주울 수 없는
        // 아이템이 보이던 문제).
        while (itemCursor < min(s + 900.0, track.finishS - 20.0)) {
            val lane = rnd.nextInt(track.laneCountAt(itemCursor).coerceAtLeast(1))
            val lat = lateralOfLane(lane.toDouble(), itemCursor)
            val roll = rnd.nextInt(100)
            // 눈·비·강풍에서는 그립을 되살려 주는 스노우 타이어가 조금 더 자주 나온다.
            val snowBand = if (weatherNow == WeatherType.CLEAR) 41 else 45
            when {
                roll < 8 -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.REPAIR))
                roll < 16 -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.TURBO))
                roll < 24 -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.ADAS))
                roll < 30 -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.FSD))
                roll < 37 -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.MAGNET))
                roll < snowBand -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.SNOW_TIRE))
                roll < 85 -> {
                    repeat(3) { i ->
                        items.add(RoadItem(nextId++, itemCursor + i * 9.0, lat, ItemType.COIN))
                    }
                }
            }
            itemCursor += 140.0 + rnd.nextDouble() * 120.0
        }
        items.removeAll { it.s < s - 60.0 }
        if (magnetTimer > 0.0) pullItems(dt)
        val it2 = items.iterator()
        while (it2.hasNext()) {
            val item = it2.next()
            // v0.9.6: 연속(swept) 판정 — 프레임 사이 이동 구간(oldS..s)과 아이템
            // 판정 구간이 겹치면 줍는다. 저프레임(20fps)·고속에서 아이템을 뛰어넘어
            // 못 줍던 문제를 막는다.
            val lo = min(oldS, s) - 4.5
            val hi = max(oldS, s) + 4.5
            if (item.s in lo..hi && abs(item.lateral - lateral) < 2.0) {
                applyItemEffect(item.type)
                it2.remove()
            }
        }
    }

    /**
     * v0.4.0: 자석 — 반경(종방향 ±[MAGNET_RANGE_S]m, 횡방향 ±[MAGNET_RANGE_LAT]m) 안의
     * 도로 아이템을 내 차 쪽으로 끌어당긴다.
     */
    private fun pullItems(dt: Double) {
        val stepS = MAGNET_PULL_S * dt
        val stepLat = MAGNET_PULL_LAT * dt
        for (item in items) {
            val ds = item.s - s
            if (abs(ds) > MAGNET_RANGE_S) continue
            val dl = item.lateral - lateral
            if (abs(dl) > MAGNET_RANGE_LAT) continue
            if (abs(ds) > 1e-6) item.s -= sign(ds) * min(abs(ds), stepS)
            if (abs(dl) > 1e-6) item.lateral -= sign(dl) * min(abs(dl), stepLat)
        }
    }

    /**
     * v0.4.0: 보유(정비소 구매) 아이템을 주행 중 즉시 사용한다. 도로에서 먹은 것과 같은 효과다.
     * 주행 중(RUNNING)이 아니면 쓰지 않고 false 를 돌려준다.
     */
    fun activateItem(type: ItemType): Boolean {
        if (status != RaceStatus.RUNNING) return false
        applyItemEffect(type)
        return true
    }

    /** 도로 픽업·퀵 슬롯 사용 공통 효과. */
    private fun applyItemEffect(type: ItemType) {
        when (type) {
            ItemType.COIN -> {
                coinItems++
                nitro = min(1.0, nitro + 0.06 * driver.nitroMul)
                event(EventKind.COIN, "코인 +1")
            }
            ItemType.REPAIR -> {
                // 레나 패시브: 수리 효율 +30%, 최대 내구도 +30%.
                val heal = 25.0 * driver.durabilityMul
                hp = min(maxHp, hp + heal)
                event(EventKind.REPAIR, "수리 +${heal.roundToInt()}")
            }
            ItemType.TURBO -> {
                nitro = min(1.0, nitro + 0.4)
                event(EventKind.TURBO, "터보 게이지 +40%")
            }
            ItemType.ADAS -> {
                adasTimer = max(adasTimer, ItemShop.effectSeconds(type))
                event(EventKind.ASSIST, "🛡 반자율 보조 ${ItemShop.effectSeconds(type).roundToInt()}초")
            }
            ItemType.FSD -> {
                fsdTimer = max(fsdTimer, ItemShop.effectSeconds(type))
                fsdLaneTarget = Double.NaN
                fsdLaneCooldown = 0.0
                event(EventKind.ASSIST, "🤖 자율주행 ${ItemShop.effectSeconds(type).roundToInt()}초")
            }
            ItemType.SNOW_TIRE -> {
                snowTireTimer = max(snowTireTimer, ItemShop.effectSeconds(type))
                event(EventKind.ASSIST, "❄ 스노우 타이어 ${ItemShop.effectSeconds(type).roundToInt()}초")
            }
            ItemType.MAGNET -> {
                magnetTimer = max(magnetTimer, ItemShop.effectSeconds(type))
                event(EventKind.ASSIST, "🧲 자석 ${ItemShop.effectSeconds(type).roundToInt()}초")
            }
        }
    }

    // ------------------------------------------------------------------ 보조 주행

    /** 앞차의 여유 거리(범퍼 사이)와 속도. */
    private class Ahead(val gap: Double, val speed: Double)

    /** 내 차와 같은 차선(횡 오차 [laneTol]m 이내)에서 가장 가까운 앞차. */
    private fun nearestAhead(laneTol: Double, maxGap: Double): Ahead? {
        var best: Ahead? = null
        for (t in traffic) {
            if (abs(lateralOfLane(t.laneF) - lateral) > laneTol) continue
            val gap = t.s - s - (car.lengthM + t.kind.lengthM) / 2.0
            if (gap < -1.0 || gap > maxGap) continue
            if (best == null || gap < best.gap) best = Ahead(gap, t.speed)
        }
        return best
    }

    /**
     * 반자율이 유지해야 하는 속도 상한. 충돌 없이 세울 수 있는 거리(v² = 2as)로 계산해
     * 앞차 속도 + 남은 여유거리에서 낼 수 있는 속도를 넘지 않게 한다.
     */
    private fun adasSpeedLimit(grip: Double): Double {
        val ahead = nearestAhead(ADAS_LANE_TOL, 120.0) ?: return Double.POSITIVE_INFINITY
        val free = (ahead.gap - ADAS_MIN_GAP).coerceAtLeast(0.0)
        // v0.9.6: v^2 = v앞^2 + 2a·여유거리. 예전의 v앞 + sqrt(2a·여유)는 앞차가
        // 빠를수록 상한을 과대평가했다(앞차 30m/s·여유 10m에서 52.8 vs 올바른 37.7).
        return sqrt(ahead.speed * ahead.speed + 2.0 * ADAS_BRAKE * grip * free)
    }

    /** [lane] 차선에서 앞이 트여 있는 거리(m). 옆에 붙은 차가 있으면 0. */
    private fun laneClearance(lane: Int): Double {
        val latC = track.laneCenterAt(lane.toDouble(), s)
        var clear = 220.0
        for (t in traffic) {
            if (abs(track.laneCenterAt(t.laneF, t.s) - latC) > 1.8) continue
            val gap = t.s - s - (car.lengthM + t.kind.lengthM) / 2.0
            // 바로 옆·뒤에 붙어 있으면 그 차선으로 지금 들어갈 수 없다.
            if (gap in -14.0..12.0) return 0.0
            if (gap <= -1.0) continue
            if (t.speed < speed - 1.5) clear = min(clear, gap)
        }
        return clear
    }

    private fun laneBlocked(lane: Int): Boolean = laneClearance(lane) < FSD_LANE_BLOCK_M

    /** FSD 차선 선택. 막힌 차선이면 가장 멀리 트인 옆 차선으로 옮긴다(0.5초마다 갱신). */
    private fun updateFsdPlan(dt: Double) {
        fsdLaneCooldown = max(0.0, fsdLaneCooldown - dt)
        val lanes = track.laneCountAt(s).coerceAtLeast(1)
        val planned = if (fsdLaneTarget.isNaN()) null else fsdLaneTarget.roundToInt().coerceIn(0, lanes - 1)
        if (fsdLaneCooldown > 0.0 && planned != null) return
        // 계획한 차선이 아직 트여 있으면 그대로 유지한다.
        // (차선 변경 중에 현재 횡위치로 차선을 다시 계산하면 두 차선 사이를 왔다갔다 하게 된다)
        if (planned != null && !laneBlocked(planned)) {
            fsdLaneTarget = planned.toDouble()
            fsdLaneCooldown = 0.5
            return
        }
        val half = track.halfWidthAt(s)
        val cur = ((lateral + half) / track.laneWidthM - 0.5).roundToInt().coerceIn(0, lanes - 1)
        val target = if (!laneBlocked(cur)) {
            cur
        } else {
            val free = listOf(cur - 1, cur + 1)
                .filter { it in 0 until lanes }
                .filter { !laneBlocked(it) }
            free.maxByOrNull { laneClearance(it) } ?: cur
        }
        fsdLaneTarget = target.toDouble()
        fsdLaneCooldown = 0.5
    }

    /** 목표 차선 중심에서 현재 횡위치까지의 오차를 조향 입력으로 바꾼다. */
    private fun fsdSteerInput(steerCap: Double): Double {
        val desired = if (fsdLaneTarget.isNaN()) lateral else track.laneCenterAt(fsdLaneTarget, s)
        val err = desired - lateral
        val wantVel = (err * 1.1).coerceIn(-5.5, 5.5)
        return (wantVel / steerCap.coerceAtLeast(1e-6)).coerceIn(-1.0, 1.0)
    }

    /** FSD 목표 차선의 앞차와 곡선 권장 속도에 맞춘 속도 상한. */
    private fun fsdSpeedLimit(grip: Double): Double {
        val lane = if (fsdLaneTarget.isNaN()) return Double.POSITIVE_INFINITY else fsdLaneTarget
        val latC = track.laneCenterAt(lane, s)
        var limit = Double.POSITIVE_INFINITY
        for (t in traffic) {
            if (abs(track.laneCenterAt(t.laneF, t.s) - latC) > 1.8) continue
            val gap = t.s - s - (car.lengthM + t.kind.lengthM) / 2.0
            if (gap <= -1.0 || gap > 140.0) continue
            val free = (gap - FSD_MIN_GAP).coerceAtLeast(0.0)
            // v0.9.6: ADAS 와 같은 이유로 v^2 = v앞^2 + 2a·여유거리로 계산한다.
            limit = min(limit, sqrt(t.speed * t.speed + 2.0 * 14.0 * grip * free))
        }
        return limit
    }

    private fun event(kind: EventKind, text: String) {
        lastEventKind = kind
        lastEvent = text
        lastEventAt = elapsed
    }

    /** 화면 흔들림·파티클용: 지금 속도에서 예상되는 횡가속 비율(0~1+). */
    fun curveLoad(): Double {
        val k = abs(track.poseAt(s).curvature)
        return (speed * speed * k) / (LAT_GRIP * effectiveGrip)
    }

    fun stoppingDistance(): Double {
        val decel = BRAKE_DECEL * effectiveGrip
        return speed * speed / (2 * decel)
    }

    fun recommendedSpeedForAhead(lookAheadM: Double = 220.0): Double {
        var limit = Double.POSITIVE_INFINITY
        var d = 0.0
        var ss = s
        // v0.9.6: 곡선까지의 거리만큼 제동 여유를 준다(v^2 = v곡선^2 + 2a·거리).
        // 예전에는 200m 앞 곡선의 속도를 지금 속도로 강제해 FSD 가 한참 전부터
        // 답답하게 감속했다.
        val brake = 10.0 * effectiveGrip
        while (d < lookAheadM && ss < track.length) {
            val k = abs(track.poseAt(ss).curvature)
            if (k > 1e-5) {
                val vCurve = sqrt(LAT_GRIP * effectiveGrip / k)
                val v = sqrt(vCurve * vCurve + 2.0 * brake * d)
                limit = min(limit, v)
            }
            d += 15.0
            ss += 15.0
        }
        return limit
    }
}
