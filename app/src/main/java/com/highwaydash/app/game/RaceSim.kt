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

enum class EventKind { NONE, NEAR_MISS, COLLISION, COIN, REPAIR, TURBO, WALL, TOW, LANE }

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

enum class ItemType(val label: String) { COIN("코인"), REPAIR("수리"), TURBO("터보") }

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
) {
    companion object {
        /** 곡선에서 버틸 수 있는 횡가속(아케이드 값). v = sqrt(GRIP*R). */
        const val LAT_GRIP = 22.0
        const val STEER_BASE = 6.8
        const val DENSITY_BASE = 14
    }

    private val rnd = Random(seed)
    private var windPhase = rnd.nextDouble() * 2 * PI

    /** 튜닝이 적용된 실제 차량 성능. UI·결과도 이 값을 쓴다. */
    val tuning: Tuning = tuning
    val car: CarSpec = TuningMath.apply(baseCar, tuning)

    /** 레나 패시브를 반영한 최대 내구도(기본 100, +30%면 130). */
    val maxHp: Double = 100.0 * driver.durabilityMul

    /** 드라이버 패시브까지 반영한 현재 노면 접지력. 테스트·HUD 검증용. */
    val effectiveGrip: Double
        get() = weather.grip * car.handling * car.grip * (1.0 + driver.gripBonusFor(weather))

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
        val grip = effectiveGrip

        // ---- 종방향 (자동 가속 + 브레이크/니트로)
        var vMax = car.topSpeedMps
        nitroActive = input.nitro && nitro > 0.001 && speed > 4.0
        if (nitroActive) {
            nitro = max(0.0, nitro - dt * 0.34 * car.nitroDrain)
            vMax *= 1.0 + 0.12 * car.nitroBoost
        }
        val tractionFactor = 0.72 + 0.28 * grip
        var accel = car.accel * tractionFactor * (1.0 - (speed / vMax) * (speed / vMax)) * (1.0 - 0.92 * input.brake)
        if (nitroActive) accel += 7.8 * car.nitroBoost
        if (input.brake > 0.0) accel -= 11.5 * grip * input.brake
        accel -= 0.22
        speed = (speed + accel * dt).coerceIn(0.0, vMax)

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
        windNow = if (weather.windAccel > 0.0) {
            weather.windAccel * sin(2 * PI * (elapsed / 4.6 + windPhase))
        } else 0.0
        lateralVel += windNow * dt

        // ---- 조향
        val steerCap = STEER_BASE * car.handling * grip *
            (0.45 + 0.55 * (speed / 45.0).coerceIn(0.0, 1.0))
        val target = input.steer.coerceIn(-1.0, 1.0) * steerCap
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
        updateItems()
        checkInteractions(oldS)

        topSpeed = max(topSpeed, speed)
        if (comboTimeout > 0.0) {
            comboTimeout -= dt
            if (comboTimeout <= 0.0) combo = 0
        }

        if (s >= track.length) {
            s = track.length
            status = RaceStatus.FINISHED
            event(EventKind.NONE, "결승선 통과")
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

    private fun updateItems() {
        while (itemCursor < s + 900.0) {
            val lane = rnd.nextInt(track.laneCountAt(itemCursor).coerceAtLeast(1))
            val lat = lateralOfLane(lane.toDouble(), itemCursor)
            val roll = rnd.nextInt(100)
            when {
                roll < 8 -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.REPAIR))
                roll < 20 -> items.add(RoadItem(nextId++, itemCursor, lat, ItemType.TURBO))
                roll < 75 -> {
                    repeat(3) { i ->
                        items.add(RoadItem(nextId++, itemCursor + i * 9.0, lat, ItemType.COIN))
                    }
                }
            }
            itemCursor += 140.0 + rnd.nextDouble() * 120.0
        }
        items.removeAll { it.s < s - 60.0 }
        val it2 = items.iterator()
        while (it2.hasNext()) {
            val item = it2.next()
            if (abs(item.s - s) < 4.5 && abs(item.lateral - lateral) < 2.0) {
                when (item.type) {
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
                }
                it2.remove()
            }
        }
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
