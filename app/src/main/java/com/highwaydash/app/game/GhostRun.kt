package com.highwaydash.app.game

import com.highwaydash.app.core.NumFmt
import kotlin.math.abs

/**
 * v0.5.0 타임 어택 · 베스트 런 고스트.
 *
 * 최고 기록을 낸 주행의 궤적을 (경과 시간 t, 진행 거리 s, 횡 오프셋 lateral) 표본으로 남겨 두고,
 * 타임 어택에서 내 베스트 차량을 반투명 고스트로 같은 구간에 함께 달리게 한다.
 * 순수 Kotlin 이라 JVM 단위 테스트로 보간·저장 문자열 왕복을 검증한다.
 */
data class GhostSample(
    val t: Double,
    val s: Double,
    val lateral: Double,
)

/** 한 코스의 베스트 런 궤적. [samples] 는 t 오름차순이다. */
data class GhostRun(
    val trackId: String,
    val carId: String,
    val carName: String,
    val timeSeconds: Double,
    val samples: List<GhostSample>,
    /** 기록을 낸 주행의 날짜(표시용). 없으면 0. */
    val recordedAt: Long = 0L,
) {
    val valid: Boolean get() = samples.size >= 2 && timeSeconds > 0.0

    /**
     * 경과 [t] 초일 때 고스트의 위치. 표본 사이는 선형 보간하고, 범위를 벗어나면
     * 처음·끝 표본으로 고정한다(고스트가 트랙 밖으로 나가지 않게).
     */
    fun poseAt(t: Double): GhostSample? {
        if (samples.isEmpty()) return null
        if (!t.isFinite()) return samples.first()
        if (t <= samples.first().t) return samples.first()
        if (t >= samples.last().t) return samples.last()
        val i = indexBefore(t)
        val a = samples[i]
        val b = samples[i + 1]
        val span = (b.t - a.t)
        val f = if (span <= 1e-9) 0.0 else ((t - a.t) / span).coerceIn(0.0, 1.0)
        return GhostSample(
            t = t,
            s = a.s + (b.s - a.s) * f,
            lateral = a.lateral + (b.lateral - a.lateral) * f,
        )
    }

    fun sAt(t: Double): Double = poseAt(t)?.s ?: 0.0

    fun lateralAt(t: Double): Double = poseAt(t)?.lateral ?: 0.0

    /**
     * 고스트가 진행 거리 [s] 에 도달한 시각(초). 고스트가 아직 그 지점에 오지 않았으면 null.
     * 내가 지금 있는 위치를 고스트가 몇 초에 지났는지와 비교해 앞서는지/뒤처지는지를 보여 준다.
     */
    fun timeAtS(s: Double): Double? {
        if (samples.isEmpty()) return null
        if (s <= samples.first().s) return samples.first().t
        if (s > samples.last().s) return null
        // v0.9.6: 견인으로 s 가 뒤로 점프한 궤적은 s 가 단조가 아니라 이진 탐색이
        // 어긋난다. 그 경우 같은 지점을 '마지막으로' 지난 시각을 선형 탐색으로 찾는다
        // (다시 달려 통과한 시각이 총기록과 비교할 올바른 기준이다).
        if (!monotonicS) {
            var found: Double? = null
            for (i in 0 until samples.size - 1) {
                val a = samples[i]
                val b = samples[i + 1]
                if (s in minOf(a.s, b.s)..maxOf(a.s, b.s)) {
                    val span = b.s - a.s
                    val f = if (abs(span) <= 1e-9) 0.0 else ((s - a.s) / span).coerceIn(0.0, 1.0)
                    found = a.t + (b.t - a.t) * f
                }
            }
            return found
        }
        val i = indexBeforeS(s)
        val a = samples[i]
        val b = samples[i + 1]
        val span = b.s - a.s
        val f = if (span <= 1e-9) 0.0 else ((s - a.s) / span).coerceIn(0.0, 1.0)
        return a.t + (b.t - a.t) * f
    }

    /** 표본 거리 s 가 단조 증가하는지(견인 점프가 있으면 false). */
    private val monotonicS: Boolean =
        samples.zipWithNext().all { (a, b) -> b.s >= a.s - 1e-9 }

    /**
     * 같은 진행 거리에서 내 시간과 고스트 시간의 차이(초).
     * 양수면 내가 느리다(고스트보다 뒤처짐), 음수면 내가 앞선다.
     */
    fun deltaAt(myElapsed: Double, myS: Double): Double? {
        val g = timeAtS(myS) ?: return null
        return myElapsed - g
    }

    /** 결승선 도착 시간 차이. 양수면 고스트보다 느리다. */
    fun finishDelta(myTimeSeconds: Double): Double = myTimeSeconds - timeSeconds

    private fun indexBefore(t: Double): Int {
        var lo = 0
        var hi = samples.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (samples[mid].t <= t) lo = mid else hi = mid
        }
        return lo.coerceIn(0, samples.size - 2)
    }

    private fun indexBeforeS(s: Double): Int {
        var lo = 0
        var hi = samples.size - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) / 2
            if (samples[mid].s <= s) lo = mid else hi = mid
        }
        return lo.coerceIn(0, samples.size - 2)
    }
}

/** 주행 중 궤적 표본을 모으는 규칙. */
object GhostRecorder {

    /** 표본 간격(초). 0.2초면 60초 주행에 약 300개 — 저장 문자열이 10KB 안쪽이다. */
    const val INTERVAL = 0.2

    /** 마지막 표본 이후 [INTERVAL] 이상 지났으면 찍는다. */
    fun shouldSample(lastT: Double, t: Double): Boolean =
        lastT < 0.0 || t - lastT >= INTERVAL

    /** 시뮬레이션이 모은 표본으로 고스트 기록을 만든다. 표본이 2개 미만이면 null. */
    fun of(
        trackId: String,
        carId: String,
        carName: String,
        timeSeconds: Double,
        samples: List<GhostSample>,
        recordedAt: Long = 0L,
    ): GhostRun? {
        if (samples.size < 2 || !timeSeconds.isFinite() || timeSeconds <= 0.0) return null
        val sorted = samples.sortedBy { it.t }
        return GhostRun(
            trackId = trackId,
            carId = carId,
            carName = carName,
            timeSeconds = timeSeconds,
            samples = sorted,
            recordedAt = recordedAt,
        )
    }
}

/**
 * 고스트 기록 <-> 문자열. SharedPreferences 한 칸에 "키|값" 으로 담는다.
 *
 * 형식: `v1|trackId|carId|carName|기록초|표본수` 이후 한 줄에 표본 `t,s,lateral`.
 * 숫자는 기기 언어와 무관하게 '.' 소수점으로 쓴다([NumFmt]).
 */
object GhostCodec {

    private const val VERSION = 1
    private const val SEP = '|'
    const val MAX_SAMPLES = 4000

    fun encode(run: GhostRun): String {
        val sb = StringBuilder()
        sb.append('v').append(VERSION).append(SEP)
            .append(clean(run.trackId)).append(SEP)
            .append(clean(run.carId)).append(SEP)
            .append(clean(run.carName)).append(SEP)
            .append(NumFmt.fixed(run.timeSeconds, 2)).append(SEP)
            .append(run.samples.size)
        for (s in run.samples) {
            sb.append('\n')
                .append(NumFmt.fixed(s.t, 2)).append(',')
                .append(NumFmt.fixed(s.s, 1)).append(',')
                .append(NumFmt.fixed(s.lateral, 2))
        }
        return sb.toString()
    }

    fun decode(raw: String?): GhostRun? {
        if (raw.isNullOrBlank()) return null
        val lines = raw.split('\n')
        val head = lines.firstOrNull()?.split(SEP) ?: return null
        if (head.size < 6 || head[0] != "v$VERSION") return null
        val time = head[4].toDoubleOrNull() ?: return null
        val samples = ArrayList<GhostSample>(minOf(lines.size - 1, MAX_SAMPLES))
        for (i in 1 until lines.size) {
            if (samples.size >= MAX_SAMPLES) break
            val p = lines[i].split(',')
            if (p.size != 3) continue
            val t = p[0].toDoubleOrNull() ?: continue
            val s = p[1].toDoubleOrNull() ?: continue
            val lat = p[2].toDoubleOrNull() ?: continue
            if (!t.isFinite() || !s.isFinite() || !lat.isFinite()) continue
            samples.add(GhostSample(t, s, lat))
        }
        return GhostRecorder.of(
            trackId = head[1],
            carId = head[2],
            carName = head[3],
            timeSeconds = time,
            samples = samples,
        )
    }

    private fun clean(s: String): String = s.replace('\n', ' ').replace(SEP, ' ').trim()

    /** 두 좌표가 같은지(테스트·디버그용). */
    fun approximatelyEqual(a: GhostRun?, b: GhostRun?): Boolean {
        if (a == null || b == null) return a == b
        if (a.trackId != b.trackId || a.carId != b.carId) return false
        if (abs(a.timeSeconds - b.timeSeconds) > 0.05) return false
        if (a.samples.size != b.samples.size) return false
        for (i in a.samples.indices) {
            if (abs(a.samples[i].t - b.samples[i].t) > 0.05) return false
            if (abs(a.samples[i].s - b.samples[i].s) > 0.6) return false
            if (abs(a.samples[i].lateral - b.samples[i].lateral) > 0.6) return false
        }
        return true
    }
}
