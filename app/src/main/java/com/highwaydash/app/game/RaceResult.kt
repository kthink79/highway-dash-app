package com.highwaydash.app.game

import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.route.Track
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 완주(또는 견인 종료) 후 결과. */
data class RaceResult(
    val trackId: String,
    val trackLabel: String,
    val fromName: String,
    val toName: String,
    val carId: String,
    val carName: String,
    val weather: WeatherType,
    val traffic: TrafficLevel,
    val timeSeconds: Double,
    val penaltySeconds: Double,
    val parSeconds: Double,
    val avgSpeedKmh: Double,
    val topSpeedKmh: Double,
    val nearMisses: Int,
    val bestCombo: Int,
    val collisions: Int,
    val coins: Int,
    val tows: Int,
    val distanceMeters: Double,
    val grade: String,
    val score: Int,
    val finished: Boolean,
    val recordedAt: Long,
    /** v0.3.0: 주행한 드라이버·튜닝. 결과 화면과 기록에 남긴다. */
    val driverId: String = "",
    val driverName: String = "",
    val tuningSummary: String = "",
    val laneSummary: String = "",
    /** v0.5.0: 고스트(베스트 런)와의 결승 시간 차이(초). 양수면 고스트보다 느리다. */
    val ghostDelta: Double? = null,
    /** v0.5.0: 코스에 나타난 돌발 기상·야간 구간 요약("⛈ 돌발 폭우 · 🌃 야간 터널"). */
    val hazardSummary: String = "",
    /** v0.5.0: 일일 챌린지 기록이면 그 날짜 키("2026-11-29"), 일반 주행이면 null. */
    val dailyKey: String? = null,
)

object ResultCalculator {
    private const val PAR_GRIP = 18.0

    /**
     * 이상적인 주행(곡률 한계까지 가속)으로 달렸을 때의 기준 시간.
     *
     * v0.9.6: (1) 결승선 너머 빠져나가는 구간(runout)은 기준 시간에서 뺀다.
     * (2) 차량 핸들링·그립, 타이어, 드라이버 패시브를 반영한다(예전에는 날씨만
     * 봐서 스노우 타이어를 끼면 등급이 공짜로 쉬워졌다). (3) 비포장 구간의
     * 최고속도·그립 저하를 반영한다(예전에는 모래길 코스에서 S/A 가 사실상
     * 불가능했다).
     */
    fun parSeconds(
        track: Track,
        car: CarSpec,
        weather: WeatherType,
        tire: TireType = TireType.ALL_SEASON,
        driver: DriverSpec = DriverRoster.NONE,
    ): Double {
        val baseGrip = PAR_GRIP * TireMath.weatherGrip(tire, weather) *
            car.handling * car.grip * (1.0 + driver.gripBonusFor(weather))
        val vmax = car.topSpeedMps * 0.95
        var t = 0.0
        for (i in 1 until track.points.size) {
            val from = track.points[i - 1].s
            if (from >= track.finishS) break
            val ds = min(track.points[i].s, track.finishS) - from
            if (ds <= 0.0) continue
            val surface = track.surfaceAt(from)
            val grip = baseGrip * surface.grip
            val k = abs(track.points[i].curvature)
            val vCurve = if (k > 1e-5) sqrt(grip / k) else 1e9
            val v = min(vmax * surface.speedFactor, max(13.0, vCurve))
            t += ds / v
        }
        return t
    }

    fun grade(time: Double, par: Double, collisions: Int, tows: Int, finished: Boolean): String {
        if (!finished) return "DNF"
        val ratio = if (par <= 0.0) 1.0 else time / par
        return when {
            ratio <= 1.03 && collisions <= 2 && tows == 0 -> "S"
            ratio <= 1.16 && collisions <= 6 -> "A"
            ratio <= 1.38 -> "B"
            else -> "C"
        }
    }

    fun score(
        nearMisses: Int,
        bestCombo: Int,
        coins: Int,
        collisions: Int,
        traffic: TrafficLevel,
        nearMissMul: Double = 1.0,
    ): Int {
        val base = (nearMisses * 120.0 * nearMissMul) + bestCombo * 40 + coins * 25 - collisions * 150
        return max(0, (base * (if (traffic == TrafficLevel.RUSH) 1.6 else 1.0)).toInt())
    }

    fun from(
        sim: RaceSim,
        recordedAt: Long = System.currentTimeMillis(),
        ghostDelta: Double? = null,
        dailyKey: String? = null,
    ): RaceResult {
        val track = sim.track
        val par = parSeconds(track, sim.car, sim.weather, sim.tire, sim.driver)
        val time = sim.totalTime
        // v0.9.0: 평균 속도는 결승선까지의 거리로 계산한다(결승선 이후 빠져나간 거리는 뺀다).
        val racedS = min(sim.s, track.finishS)
        val avg = if (time <= 0.0) 0.0 else (racedS / time) * 3.6
        val finished = sim.status == RaceStatus.FINISHED
        val grade = grade(time, par, sim.collisions, sim.tows, finished)
        return RaceResult(
            trackId = track.id,
            trackLabel = track.label,
            fromName = track.fromName,
            toName = track.toName,
            carId = sim.car.id,
            carName = sim.car.name,
            weather = sim.weather,
            traffic = sim.trafficLevel,
            timeSeconds = time,
            penaltySeconds = sim.penaltySeconds,
            parSeconds = par,
            avgSpeedKmh = avg,
            topSpeedKmh = sim.topSpeed * 3.6,
            nearMisses = sim.nearMisses,
            bestCombo = sim.bestCombo,
            collisions = sim.collisions,
            coins = sim.coins,
            tows = sim.tows,
            distanceMeters = racedS,
            grade = grade,
            score = score(
                sim.nearMisses,
                sim.bestCombo,
                sim.coins,
                sim.collisions,
                sim.trafficLevel,
                nearMissMul = sim.driver.nearMissCoinMul,
            ),
            finished = finished,
            recordedAt = recordedAt,
            driverId = sim.driver.id,
            driverName = sim.driver.name,
            tuningSummary = sim.tuning.summary,
            laneSummary = track.laneRangeLabel,
            ghostDelta = ghostDelta,
            hazardSummary = sim.hazards.joinToString(" · ") { "${it.kind.icon} ${it.kind.label}" },
            dailyKey = dailyKey,
        )
    }
}

fun formatTime(seconds: Double): String = NumFmt.clock(seconds)
