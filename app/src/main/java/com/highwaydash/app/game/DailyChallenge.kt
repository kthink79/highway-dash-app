package com.highwaydash.app.game

import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.route.Place
import com.highwaydash.app.route.PresetPlaces
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * v0.5.0 일일 챌린지 코스.
 *
 * 날짜(epoch day) 하나로 출발·도착 구간, 코스 번호, 차량, 날씨, 교통량이 모두 고정된다.
 * 같은 날에는 누가 언제 달려도 같은 조건이라 순위 비교가 가능하고, 날이 바뀌면 조건이 바뀐다.
 * 안드로이드에 의존하지 않아 JVM 단위 테스트로 검증한다.
 */
data class DailyChallenge(
    val dateKey: String,
    val from: Place,
    val to: Place,
    /** 0·1·2 → 코스 1·2·3 */
    val courseIndex: Int,
    val carId: String,
    val carName: String,
    val weather: WeatherType,
    val traffic: TrafficLevel,
    val seed: Long,
) {
    val routeLabel: String get() = "${from.name} → ${to.name}"
    val courseLabel: String get() = "코스 ${courseIndex + 1}"
    val conditionLabel: String get() = "${weather.icon} ${weather.label} · ${traffic.label}"
}

object DailyChallenges {

    const val COURSE_COUNT = 3

    /** 날짜 키("2026-11-29"). */
    fun dateKey(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).toString()

    fun epochDay(date: LocalDate): Long = date.toEpochDay()

    /** 기기 시간대 기준 오늘의 챌린지. */
    fun today(nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): DailyChallenge =
        forEpochDay(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().toEpochDay())

    fun forDate(date: LocalDate): DailyChallenge = forEpochDay(date.toEpochDay())

    fun forEpochDay(epochDay: Long): DailyChallenge {
        val routes = PresetPlaces.routes
        if (routes.isEmpty()) {
            // 프리셋이 비어 있는 비정상 상황에서도 앱이 죽지 않게.
            val a = PresetPlaces.byName("강남역") ?: Place("출발", 37.4979, 127.0276)
            val b = PresetPlaces.byName("판교") ?: Place("도착", 37.3948, 127.1112)
            return DailyChallenge(
                dateKey = dateKey(epochDay), from = a, to = b, courseIndex = 0,
                carId = Garage.cars[0].id, carName = Garage.cars[0].name,
                weather = WeatherType.CLEAR, traffic = TrafficLevel.NORMAL,
                seed = epochDay,
            )
        }
        val h = mix(epochDay)
        val route = routes[index(h, 1, routes.size)]
        val courseIndex = index(h, 3, COURSE_COUNT)
        val car = Garage.cars[index(h, 11, Garage.cars.size)]
        val weather = WeatherType.entries[index(h, 101, WeatherType.entries.size)]
        val traffic = TrafficLevel.entries[index(h, 1009, TrafficLevel.entries.size)]
        return DailyChallenge(
            dateKey = dateKey(epochDay),
            from = route.first,
            to = route.second,
            courseIndex = courseIndex,
            carId = car.id,
            carName = car.name,
            weather = weather,
            traffic = traffic,
            seed = h,
        )
    }

    /**
     * 날짜를 고르게 섞는 해시(SplitMix64). 연속된 날짜가 이웃한 선택을 하지 않도록
     * 한 번 더 비선형 변환을 한다.
     */
    fun mix(epochDay: Long): Long {
        var z = epochDay * -7046029254386353131L + 1442695040888963407L
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }

    private fun index(hash: Long, divisor: Int, size: Int): Int =
        Math.floorMod(hash / divisor, size.toLong()).toInt()
}

/** 일일 챌린지에 남기는 기록 한 줄. */
data class DailyRecord(
    val dateKey: String,
    val timeSeconds: Double,
    val grade: String,
    val carName: String,
    val routeLabel: String,
    val attempts: Int = 1,
    val recordedAt: Long = 0L,
)

/**
 * [DailyRecord] 목록 <-> 문자열(SharedPreferences 한 칸).
 * 형식: 첫 줄 `v1`, 이후 한 줄에 `daily|날짜|초|등급|차량|구간|시도|시각`.
 */
object DailyRecordCodec {

    private const val VERSION = 1
    private const val SEP = '|'
    const val MAX = 120

    fun encode(list: List<DailyRecord>): String {
        val sb = StringBuilder("v").append(VERSION)
        for (r in sanitize(list)) {
            sb.append('\n')
                .append("daily").append(SEP)
                .append(clean(r.dateKey)).append(SEP)
                .append(NumFmt.fixed(r.timeSeconds, 2)).append(SEP)
                .append(clean(r.grade)).append(SEP)
                .append(clean(r.carName)).append(SEP)
                .append(clean(r.routeLabel)).append(SEP)
                .append(r.attempts).append(SEP)
                .append(r.recordedAt)
        }
        return sb.toString()
    }

    fun decode(raw: String?): List<DailyRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        val lines = raw.split('\n')
        if (lines.firstOrNull() != "v$VERSION") return emptyList()
        val out = ArrayList<DailyRecord>()
        for (i in 1 until lines.size) {
            val p = lines[i].split(SEP)
            if (p.size < 8 || p[0] != "daily") continue
            val time = p[2].toDoubleOrNull() ?: continue
            out.add(
                DailyRecord(
                    dateKey = p[1],
                    timeSeconds = time,
                    grade = p[3],
                    carName = p[4],
                    routeLabel = p[5],
                    attempts = p[6].toIntOrNull() ?: 1,
                    recordedAt = p[7].toLongOrNull() ?: 0L,
                )
            )
        }
        return sanitize(out)
    }

    /** 같은 날짜는 하나만(가장 좋은 기록), 최근 날짜가 위로. */
    fun sanitize(list: List<DailyRecord>): List<DailyRecord> {
        val best = LinkedHashMap<String, DailyRecord>()
        for (r in list) {
            if (r.dateKey.isBlank() || !r.timeSeconds.isFinite() || r.timeSeconds <= 0.0) continue
            val prev = best[r.dateKey]
            best[r.dateKey] = if (prev == null || r.timeSeconds < prev.timeSeconds) {
                r.copy(attempts = maxOf(r.attempts, prev?.attempts ?: 1))
            } else {
                prev.copy(attempts = maxOf(prev.attempts, r.attempts))
            }
        }
        return best.values.sortedByDescending { it.dateKey }.take(MAX)
    }

    /**
     * 오늘 기록을 갱신한다. 이미 더 좋은 기록이 있으면 시간은 그대로 두고 시도 횟수만 올린다.
     * @return (갱신된 목록, 오늘 기록이 최고 기록을 갈아치웠는지)
     */
    fun record(list: List<DailyRecord>, record: DailyRecord): Pair<List<DailyRecord>, Boolean> {
        val prev = list.firstOrNull { it.dateKey == record.dateKey }
        val improved = prev == null || record.timeSeconds < prev.timeSeconds
        // 더 느린 기록이면 기존 기록(시간·등급·차량)을 그대로 두고 시도 횟수만 올린다.
        val base = if (improved) record else prev!!
        val merged = base.copy(attempts = (prev?.attempts ?: 0) + 1)
        val next = sanitize(list.filter { it.dateKey != record.dateKey } + merged)
        return next to improved
    }

    fun bestOf(list: List<DailyRecord>, dateKey: String): DailyRecord? =
        list.firstOrNull { it.dateKey == dateKey }

    fun streak(list: List<DailyRecord>, todayEpochDay: Long): Int {
        val days = list.mapNotNull { record ->
            runCatching { LocalDate.parse(record.dateKey).toEpochDay() }.getOrNull()
        }.toHashSet()
        var d = todayEpochDay
        if (!days.contains(d)) d -= 1
        var n = 0
        while (days.contains(d)) {
            n++
            d -= 1
        }
        return n
    }

    private fun clean(s: String): String = s.replace('\n', ' ').replace(SEP, ' ').trim()
}
