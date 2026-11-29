package com.highwaydash.app.game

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
) {
    SEDAN("승용차", 4.5, 1.85, 30.0, 44.0),
    SUV("SUV", 4.9, 1.95, 28.0, 41.0),
    VAN("밴", 5.5, 2.00, 26.0, 37.0),
    TRUCK("화물차", 9.0, 2.40, 24.0, 33.0),
    BUS("버스", 11.5, 2.50, 23.0, 31.0),
}

class TrafficVehicle(
    val id: Int,
    var s: Double,
    var laneF: Double,
    var targetLane: Int,
    var speed: Double,
    val kind: TrafficKind,
    val colorSeed: Int,
) {
    var changing = false
    var changePrep = 0.0
    var cooldown: Double = 2.0 + (colorSeed % 5)
    val blinkerOn: Boolean get() = changing && changePrep <= 0.45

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

        // ---- v0.4.0 자석
        const val MAGNET_RANGE_S = 18.0
        const val MAGNET_RANGE_LAT = 6.0
        const val MAGNET_PULL_S = 26.0
        const val MAGNET_PULL_LAT = 26.0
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
                TireMath.handlingMul(tire, w)
        }

    var status: RaceStatus = RaceStatus.RUNNING
        private set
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

    val traffic = ArrayList<TrafficVehicle>()
    val items = ArrayList<RoadItem>()

    init {
        if (trafficEnabled) {
            repeat(targetTraffic()) { spawnOne(80.0 + it * 70.0) }
        }
    }

    val progress: Double get() = (s / track.length).coerceIn(0.0, 1.0)
    val remaining: Double get() = (track.length - s).coerceAtLeast(0.0)
    val speedKmh: Double get() = speed * 3.6

    /** 현재 위치의 실제 차선 수(테이퍼 구간에서는 소수). */
    val lanesNow: Double get() = track.lanesAt(s)

    /** 현재 위치의 주행 가능 반폭(m). 차선이 넓어지면 같이 넓어진다. */
    val playableHalfWidth: Double get() = playableHalfWidthAt(s)

    fun playableHalfWidthAt(atS: Double): Double =
        track.halfWidthAt(atS) - car.widthM / 2.0 - 0.25

    val totalTime: Double get() = elapsed + penaltySeconds

    fun lateralOfLane(laneF: Double, atS: Double = s): Double =
        track.laneCenterAt(laneF, atS)

    private fun targetTraffic(): Int = (DENSITY_BASE * trafficLevel.density).toInt()

    // ------------------------------------------------------------------ 진행

    fun step(dt: Double, input: Input = Input()) {
        if (dt <= 0.0) return
        shake = max(0.0, shake - dt * 4.0)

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
                hp = 45.0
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
        nitroActive = input.nitro && nitro > 0.001 && speed > 4.0
        if (nitroActive) {
            nitro = max(0.0, nitro - dt * 0.34 * car.nitroDrain)
            vMax *= 1.0 + 0.12 * car.nitroBoost
        }
        // v0.4.0 보조 주행: 반자율(안전거리)·자율주행(곡선 권장속도·목표 차선 앞차)이
        // 이번 프레임의 속도 상한을 낮춘다. 상한에 닿으면 더 밟지 않고, 넘으면 비상 제동한다.
        var assistCap = vMax
        if (adasTimer > 0.0) assistCap = min(assistCap, adasSpeedLimit(grip))
        if (fsdAuto) {
            assistCap = min(assistCap, min(recommendedSpeedForAhead(200.0), fsdSpeedLimit(grip)))
        }
        // v0.5.0: 헤드라이트 없이 어두운 구간을 달리면 앞이 보이지 않아 속도를 낼 수 없다.
        if (visibilityNow < 0.5) assistCap = min(assistCap, car.topSpeedMps * LOW_VIS_SPEED_CAP)
        val tractionFactor = 0.72 + 0.28 * grip
        var accel = car.accel * TireMath.accelMul(tire, weatherNow) * tractionFactor *
            (1.0 - (speed / vMax) * (speed / vMax)) * (1.0 - 0.92 * input.brake)
        if (nitroActive) accel += 7.8 * car.nitroBoost
        if (input.brake > 0.0) accel -= 11.5 * grip * input.brake
        accel -= 0.22
        // 보조 상한에 닿아 있으면 가속하지 않는다(밟아서 다시 넘지 않게).
        if (speed >= assistCap && accel > 0.0) accel = 0.0
        speed = (speed + accel * dt).coerceIn(0.0, vMax)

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
            lateralVel -= sign(k) * excess * dt * 0.9
            speed = max(0.0, speed - excess * 0.35 * dt)
        }

        // ---- 측풍
        windNow = if (weatherNow.windAccel > 0.0) {
            weatherNow.windAccel * sin(2 * PI * (elapsed / 4.6 + windPhase))
        } else 0.0
        lateralVel += windNow * dt

        // ---- 조향
        val steerCap = STEER_BASE * car.handling * grip *
            (0.45 + 0.55 * (speed / 45.0).coerceIn(0.0, 1.0))
        val steerCmd = if (fsdAuto) fsdSteerInput(steerCap) else input.steer.coerceIn(-1.0, 1.0)
        assistSteer = if (fsdAuto) steerCmd else 0.0
        val target = steerCmd * steerCap
        lateralVel += (target - lateralVel) * min(1.0, dt * 10.0 * grip)
        lateral += lateralVel * dt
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
        updateItems(dt)
        checkInteractions(oldS)

        topSpeed = max(topSpeed, speed)
        if (comboTimeout > 0.0) {
            comboTimeout -= dt
            if (comboTimeout <= 0.0) combo = 0
        }

        // ---- v0.5.0 타임 어택 고스트: 일정 간격으로 궤적을 남긴다.
        if (collectGhost && GhostRecorder.shouldSample(lastGhostT, elapsed)) {
            lastGhostT = elapsed
            trajectory.add(GhostSample(elapsed, s, lateral))
        }

        if (s >= track.length) {
            s = track.length
            status = RaceStatus.FINISHED
            event(EventKind.NONE, "결승선 통과")
        }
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

    private fun updateTraffic(dt: Double, oldS: Double) {
        val target = targetTraffic()
        for (t in traffic) {
            t.prevS = t.s
            t.s += t.speed * dt
            t.cooldown -= dt
            // 차선이 줄어드는 구간에서는 남은 차로로 합류한다(도로 폭도 같이 줄어든다).
            val maxLane = (track.laneCountAt(t.s) - 1).coerceAtLeast(0)
            if (t.targetLane > maxLane) t.targetLane = maxLane
            if (t.laneF > maxLane + 1e-6) {
                t.laneF = max(maxLane.toDouble(), t.laneF - 0.9 * dt)
                if (!t.changing) {
                    t.changing = true
                    t.changePrep = 0.35
                    t.targetLane = maxLane
                }
            }
            if (!t.changing && t.cooldown <= 0.0) {
                maybeChangeLane(t)
            }
            if (t.changing) {
                t.changePrep -= dt
                if (t.changePrep <= 0.0) {
                    val diff = t.targetLane - t.laneF
                    val step = 0.55 * dt
                    if (abs(diff) <= step) {
                        t.laneF = t.targetLane.toDouble()
                        t.changing = false
                        t.cooldown = 2.5 + rnd.nextDouble() * 4.0
                    } else {
                        t.laneF += sign(diff) * step
                    }
                }
            }
        }
        traffic.removeAll { it.s < oldS - 120.0 || it.s > oldS + 1600.0 }

        // 앞쪽에 차량을 계속 채워 넣는다.
        if (trafficEnabled) {
            var guard = 0
            while (traffic.size < target && guard < 40) {
                guard++
                spawnCursor = max(spawnCursor, oldS + 160.0)
                if (!spawnOne(spawnCursor)) break
                spawnCursor += 24.0 + rnd.nextDouble() * 40.0
            }
            spawnCursor = max(spawnCursor, oldS + 120.0)
        }
    }

    private fun spawnOne(atS: Double): Boolean {
        if (atS > s + 1200.0) return false
        val lanes = track.laneCountAt(atS).coerceAtLeast(1)
        val lane = rnd.nextInt(lanes)
        // 같은 차선에 겹치는 차가 있으면 건너뛴다.
        for (t in traffic) {
            if (abs(t.laneF - lane) < 1.0 && abs(t.s - atS) < 34.0) return false
        }
        val kind = when (rnd.nextInt(100)) {
            in 0..41 -> TrafficKind.SEDAN
            in 42..63 -> TrafficKind.SUV
            in 64..79 -> TrafficKind.VAN
            in 80..92 -> TrafficKind.TRUCK
            else -> TrafficKind.BUS
        }
        val base = kind.speedMin + rnd.nextDouble() * (kind.speedMax - kind.speedMin)
        val rushFactor = if (trafficLevel == TrafficLevel.RUSH) 0.82 else 1.0
        val v = base * rushFactor
        traffic.add(
            TrafficVehicle(
                id = nextId++,
                s = atS + rnd.nextDouble() * 10.0,
                laneF = lane.toDouble(),
                targetLane = lane,
                speed = v,
                kind = kind,
                colorSeed = rnd.nextInt(97),
            )
        )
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
            .filter { cand -> traffic.none { o -> o.id != t.id && abs(o.laneF - cand) < 0.8 && abs(o.s - t.s) < 26.0 } }
        if (candidates.isEmpty()) {
            t.cooldown = 1.0
            return
        }
        t.targetLane = candidates[rnd.nextInt(candidates.size)]
        t.changing = true
        t.changePrep = 1.0
    }

    // ------------------------------------------------------------------ 충돌/추월

    private fun checkInteractions(oldS: Double) {
        val carLat = lateral
        for (t in traffic) {
            val lat = lateralOfLane(t.laneF)
            val dLat = carLat - lat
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

    private fun updateItems(dt: Double) {
        while (itemCursor < s + 900.0) {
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
            if (abs(item.s - s) < 4.5 && abs(item.lateral - lateral) < 2.0) {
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
        val ahead = nearestAhead(ADAS_LANE_TOL, 120.0) ?: return car.topSpeedMps
        val free = (ahead.gap - ADAS_MIN_GAP).coerceAtLeast(0.0)
        return min(car.topSpeedMps, ahead.speed + sqrt(2.0 * ADAS_BRAKE * grip * free))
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
        val lane = if (fsdLaneTarget.isNaN()) return car.topSpeedMps else fsdLaneTarget
        val latC = track.laneCenterAt(lane, s)
        var limit = car.topSpeedMps
        for (t in traffic) {
            if (abs(track.laneCenterAt(t.laneF, t.s) - latC) > 1.8) continue
            val gap = t.s - s - (car.lengthM + t.kind.lengthM) / 2.0
            if (gap <= -1.0 || gap > 140.0) continue
            val free = (gap - FSD_MIN_GAP).coerceAtLeast(0.0)
            limit = min(limit, t.speed + sqrt(2.0 * 14.0 * grip * free))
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
        val decel = 11.5 * effectiveGrip
        return speed * speed / (2 * decel)
    }

    fun recommendedSpeedForAhead(lookAheadM: Double = 220.0): Double {
        var limit = car.topSpeedMps
        var d = 0.0
        var ss = s
        while (d < lookAheadM && ss < track.length) {
            val k = abs(track.poseAt(ss).curvature)
            if (k > 1e-5) {
                val v = sqrt(LAT_GRIP * effectiveGrip / k)
                limit = min(limit, v)
            }
            d += 15.0
            ss += 15.0
        }
        return limit
    }
}
