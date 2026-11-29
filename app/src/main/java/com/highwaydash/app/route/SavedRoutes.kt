package com.highwaydash.app.route

import com.highwaydash.app.core.NumFmt
import kotlin.math.abs

/**
 * v0.4.0: 사용자가 직접 고른(등록한) 출발·도착 구간. 앱을 껐다 켜도 남는다.
 *
 * 좌표를 5자리(약 1m)로 반올림한 [key]를 식별자로 써서, 같은 구간을 다시 저장하면
 * 새 항목이 생기지 않고 기존 항목이 갱신된다.
 */
data class SavedRoute(
    val fromName: String,
    val fromLat: Double,
    val fromLon: Double,
    val toName: String,
    val toLat: Double,
    val toLon: Double,
    /** 마지막으로 코스를 만들었을 때의 거리(m). 아직 모르면 0. */
    val distanceMeters: Double = 0.0,
    /** 저장(갱신) 시각. 최근 것이 목록 위로 온다. */
    val savedAt: Long = 0L,
) {
    val id: String get() = key

    val from: Place get() = Place(fromName, fromLat, fromLon)
    val to: Place get() = Place(toName, toLat, toLon)

    /** "강남역 → 판교" */
    val label: String get() = "$fromName → $toName"

    val key: String
        get() = "${fromLat.round5()},${fromLon.round5()}->${toLat.round5()},${toLon.round5()}"

    val distanceLabel: String
        get() = if (distanceMeters >= 100.0) NumFmt.fixed(distanceMeters / 1000.0, 1) + "km" else ""
}

private fun Double.round5(): String = NumFmt.fixed(this, 5)

/**
 * 저장 목록을 다루는 순수 로직(안드로이드에 의존하지 않아 JVM 테스트로 검증한다).
 *  - 같은 구간은 중복 저장하지 않고 갱신한다.
 *  - 출발·도착이 같은 지점이면 저장하지 않는다.
 *  - 최근 저장 구간이 위로 오도록 정렬하고, 최대 [MAX]개까지만 남긴다.
 */
object SavedRoutes {

    /** 저장해 둘 수 있는 최대 구간 수. */
    const val MAX = 30

    /** 출발과 도착이 사실상 같은 지점인지(약 1m 이내). */
    fun isSamePlace(from: Place, to: Place): Boolean =
        abs(from.lat - to.lat) < 1e-5 && abs(from.lon - to.lon) < 1e-5

    /** 저장할 수 있는 구간인지. */
    fun canSave(from: Place, to: Place): Boolean =
        !isSamePlace(from, to) && isFinitePlace(from) && isFinitePlace(to)

    fun isFinitePlace(p: Place): Boolean =
        p.lat.isFinite() && p.lon.isFinite() &&
            p.lat in -90.0..90.0 && p.lon in -180.0..180.0

    /** 현재 선택을 저장 항목으로 만든다. */
    fun of(from: Place, to: Place, distanceMeters: Double = 0.0, now: Long = 0L): SavedRoute =
        SavedRoute(
            fromName = from.name.ifBlank { "출발" },
            fromLat = from.lat,
            fromLon = from.lon,
            toName = to.name.ifBlank { "도착" },
            toLat = to.lat,
            toLon = to.lon,
            distanceMeters = if (distanceMeters.isFinite()) distanceMeters.coerceAtLeast(0.0) else 0.0,
            savedAt = now,
        )

    /** 같은 구간이면 갱신, 아니면 맨 앞에 추가. 목록은 최근 순으로 정리한다. */
    fun upsert(existing: List<SavedRoute>, route: SavedRoute): List<SavedRoute> {
        if (!isFinitePlace(route.from) || !isFinitePlace(route.to)) return sanitize(existing)
        val without = existing.filter { it.id != route.id }
        return sanitize(listOf(route) + without)
    }

    fun remove(existing: List<SavedRoute>, id: String): List<SavedRoute> =
        sanitize(existing.filter { it.id != id })

    /** 무효 항목 제거 → 중복 제거(최근 것 유지) → 최근 순 정렬 → 개수 제한. */
    fun sanitize(list: List<SavedRoute>): List<SavedRoute> {
        val seen = HashSet<String>()
        val out = ArrayList<SavedRoute>(list.size)
        for (r in list) {
            if (!isFinitePlace(r.from) || !isFinitePlace(r.to)) continue
            if (isSamePlace(r.from, r.to)) continue
            if (!seen.add(r.id)) continue
            out.add(r)
        }
        return out.sortedByDescending { it.savedAt }.take(MAX)
    }
}

/**
 * [SavedRoute] 목록 <-> 문자열. SharedPreferences 한 칸에 담는다(앱의 다른 저장소와 같은 방식).
 * 형식: 머리줄 "v|1", 이후 한 줄에 한 구간 "route|출발|위도|경도|도착|위도|경도|거리|저장시각".
 * 이름에 구분자가 들어오면 공백으로 바꿔 줄이 깨지지 않게 한다.
 */
object SavedRouteCodec {

    private const val VERSION = 1
    private const val SEP = '|'

    fun encode(list: List<SavedRoute>): String {
        val sb = StringBuilder()
        sb.append("v").append(SEP).append(VERSION)
        for (r in list) {
            sb.append('\n')
                .append("route").append(SEP)
                .append(clean(r.fromName)).append(SEP)
                .append(fmt(r.fromLat)).append(SEP)
                .append(fmt(r.fromLon)).append(SEP)
                .append(clean(r.toName)).append(SEP)
                .append(fmt(r.toLat)).append(SEP)
                .append(fmt(r.toLon)).append(SEP)
                .append(fmt(r.distanceMeters)).append(SEP)
                .append(r.savedAt)
        }
        return sb.toString()
    }

    fun decode(raw: String?): List<SavedRoute> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<SavedRoute>()
        for (line in raw.split('\n')) {
            val p = line.split(SEP)
            if (p.size < 9 || p[0] != "route") continue
            val fromLat = p[2].toDoubleOrNull() ?: continue
            val fromLon = p[3].toDoubleOrNull() ?: continue
            val toLat = p[5].toDoubleOrNull() ?: continue
            val toLon = p[6].toDoubleOrNull() ?: continue
            out.add(
                SavedRoute(
                    fromName = p[1],
                    fromLat = fromLat,
                    fromLon = fromLon,
                    toName = p[4],
                    toLat = toLat,
                    toLon = toLon,
                    distanceMeters = p[7].toDoubleOrNull() ?: 0.0,
                    savedAt = p[8].toLongOrNull() ?: 0L,
                )
            )
        }
        return SavedRoutes.sanitize(out)
    }

    private fun clean(s: String): String = s.replace('\n', ' ').replace(SEP, ' ').trim()

    private fun fmt(v: Double): String = if (v.isFinite()) NumFmt.fixed(v, 5) else "0"
}
