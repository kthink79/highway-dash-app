package com.highwaydash.app.game

import kotlin.math.max
import kotlin.math.min

/**
 * v0.5.0 돌발 기상 · 야간 주행 이벤트.
 *
 * 코스의 특정 구간(s)에 폭우·눈보라·야간 터널이 나타나도록 미리 계획한다. 계획은 코스 ID 로
 * 결정되므로 같은 코스는 늘 같은 자리에서 같은 이벤트가 나고(연습·타임 어택 공정성), 코스가
 * 다르면 다른 조합이 나온다. 순수 Kotlin 이라 JVM 단위 테스트로 검증한다.
 *
 * 체감 효용:
 *  - 폭우/눈보라: [gripMul] 만큼 노면 접지력이 떨어져 곡선에서 밀린다.
 *    → 스노우 타이어(차고 장착 또는 픽업)를 쓰면 패널티가 사라지고 오히려 조금 좋아진다.
 *  - 야간 터널: [night] 구간은 시야([visibilityMul])가 크게 떨어진다.
 *    → 헤드라이트를 켜야 시야가 돌아오고, 반자율(ADAS)·자율주행(FSD)은 앞차 간격을
 *      접지력에 맞춰 유지해 어두운 구간에서도 추돌을 줄여 준다.
 */
enum class HazardKind(
    val label: String,
    val icon: String,
    /** 이 구간에서 노면 접지력에 곱하는 값(1.0 = 패널티 없음). */
    val gripMul: Double,
    /** 이 구간에서 시야에 곱하는 값(1.0 = 평소). */
    val visibilityMul: Double,
    /** 화면·대기 효과에 쓸 날씨(야간 터널은 기존 날씨를 유지한다). */
    val weather: WeatherType?,
    /** 밤/터널처럼 어두운 구간인지. */
    val night: Boolean,
    val desc: String,
) {
    STORM(
        label = "돌발 폭우",
        icon = "⛈",
        gripMul = 0.68,
        visibilityMul = 0.62,
        weather = WeatherType.RAIN,
        night = false,
        desc = "물웅덩이·시야 저하 · 스노우 타이어가 그립을 지켜 줍니다",
    ),
    BLIZZARD(
        label = "눈보라",
        icon = "🌨",
        gripMul = 0.50,
        visibilityMul = 0.48,
        weather = WeatherType.SNOW,
        night = false,
        desc = "적설·화이트아웃 · 스노우 타이어 없이는 크게 미끄러집니다",
    ),
    NIGHT_TUNNEL(
        label = "야간 터널",
        icon = "🌃",
        gripMul = 1.00,
        visibilityMul = 0.42,
        weather = null,
        night = true,
        desc = "조명이 끊긴 터널 · 헤드라이트와 반자율 주행이 힘을 씁니다",
    ),
}

/** 한 코스에서 [startS]~[endS] 구간에 나타나는 돌발 이벤트. */
data class Hazard(
    val kind: HazardKind,
    val startS: Double,
    val endS: Double,
) {
    val lengthM: Double get() = (endS - startS).coerceAtLeast(0.0)

    fun contains(s: Double): Boolean = s >= startS && s <= endS

    /** 구간까지 남은 거리(m). 이미 지났으면 0, 구간 안이면 0. */
    fun distanceTo(s: Double): Double = (startS - s).coerceAtLeast(0.0)

    fun remaining(s: Double): Double = (endS - s).coerceAtLeast(0.0)
}

object Hazards {

    /** 이벤트가 나지 않는 아주 짧은 코스 기준(m). */
    const val MIN_TRACK_M = 900.0

    /** 코스 끝에서 이벤트가 끝나도록 남기는 여유(m). */
    const val TAIL_MARGIN_M = 120.0

    /** 코스 앞부분에서 첫 이벤트가 시작될 수 있는 최소 지점(m). */
    const val HEAD_MARGIN_M = 180.0

    /** 두 이벤트 사이 최소 간격(m). */
    const val MIN_GAP_M = 260.0

    /**
     * 코스 길이 [trackLengthM] 와 [seed] 로 이벤트 계획을 만든다.
     *  - 900m 미만: 이벤트 없음(짧은 코스는 원래 날씨만).
     *  - 900~2600m: 1개(코스 45% 지점).
     *  - 2600m 이상: 2개(32%·66% 지점).
     * 기본 날씨가 비·눈이면 그에 맞는 이벤트를 먼저 넣어 날씨가 갑자기 뒤집히지 않게 한다.
     */
    fun plan(trackLengthM: Double, seed: Long, baseWeather: WeatherType): List<Hazard> {
        if (!trackLengthM.isFinite() || trackLengthM < MIN_TRACK_M) return emptyList()
        val count = if (trackLengthM >= 2600.0) 2 else 1
        val kinds = kindOrder(seed, baseWeather, count)
        val usable = max(MIN_TRACK_M, trackLengthM - TAIL_MARGIN_M)
        val out = ArrayList<Hazard>(count)
        for (i in 0 until count) {
            val fraction = if (count == 1) 0.45 else if (i == 0) 0.32 else 0.66
            val len = if (count == 1) {
                (usable * 0.16).coerceIn(420.0, 760.0)
            } else {
                (usable * 0.19).coerceIn(520.0, 880.0)
            }
            var start = usable * fraction
            start = start.coerceIn(HEAD_MARGIN_M, max(HEAD_MARGIN_M, usable - len))
            // 앞 이벤트와 너무 붙지 않게 민다.
            val prev = out.lastOrNull()
            if (prev != null) {
                val minStart = prev.endS + MIN_GAP_M
                if (start < minStart) start = min(minStart, max(HEAD_MARGIN_M, usable - len))
            }
            var end = min(start + len, trackLengthM - 40.0)
            if (end - start < 260.0) continue
            if (prev != null && start < prev.endS + MIN_GAP_M) continue
            out.add(Hazard(kinds[i % kinds.size], start, end))
        }
        return out
    }

    /** 코스 ID 로 계획을 만든다(같은 코스 = 같은 계획). */
    fun forTrack(trackId: String, trackLengthM: Double, baseWeather: WeatherType): List<Hazard> =
        plan(trackLengthM, trackId.hashCode().toLong(), baseWeather)

    /** [s] 지점에 걸린 이벤트. 없으면 null. */
    fun at(plan: List<Hazard>, s: Double): Hazard? =
        plan.firstOrNull { it.contains(s) }

    /** [s] 앞으로 가장 가까운 이벤트(지금 구간 안이면 그 구간). */
    fun next(plan: List<Hazard>, s: Double): Hazard? =
        plan.firstOrNull { it.endS >= s }

    /**
     * 이벤트 종류 순서. [count] 개를 뽑는다.
     * 기본 날씨가 비/눈이면 같은 성격의 이벤트를 맨 앞에 두고, 나머지는 시드로 섞는다.
     */
    fun kindOrder(seed: Long, baseWeather: WeatherType, count: Int): List<HazardKind> {
        val all = listOf(HazardKind.STORM, HazardKind.BLIZZARD, HazardKind.NIGHT_TUNNEL)
        val rotate = Math.floorMod(seed, all.size.toLong()).toInt()
        val rotated = all.drop(rotate) + all.take(rotate)
        val preferred = when (baseWeather) {
            WeatherType.RAIN -> HazardKind.STORM
            WeatherType.SNOW -> HazardKind.BLIZZARD
            else -> null
        }
        val ordered = if (preferred != null && rotated.contains(preferred)) {
            listOf(preferred) + rotated.filter { it != preferred }
        } else {
            rotated
        }
        return ordered.take(count.coerceIn(1, all.size))
    }

    /** 헤드라이트를 켜야 하는 구간인지(야간 터널). */
    fun needsHeadlights(plan: List<Hazard>, s: Double): Boolean =
        at(plan, s)?.kind?.night == true
}
