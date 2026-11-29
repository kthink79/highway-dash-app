package com.highwaydash.app.ui

import android.content.Context
import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.game.CoinRules
import com.highwaydash.app.game.DailyRecord
import com.highwaydash.app.game.DailyRecordCodec
import com.highwaydash.app.game.GarageCodec
import com.highwaydash.app.game.GarageState
import com.highwaydash.app.game.GhostCodec
import com.highwaydash.app.game.GhostRun
import com.highwaydash.app.game.RaceResult

data class RaceRecord(
    val trackId: String,
    val trackLabel: String,
    val fromName: String,
    val toName: String,
    val timeSeconds: Double,
    val grade: String,
    val nearMisses: Int,
    val carName: String,
    val score: Int,
    val recordedAt: Long,
    /** v0.3.0: 주행한 드라이버. 기록 카드에 표시한다. */
    val driverName: String = "",
    /** v0.5.0: 이 기록을 세운 주행에 함께 저장된 고스트 궤적이 있는지. */
    val hasGhost: Boolean = false,
)

/** 코스별 최고 기록 저장. SharedPreferences 한 곳에 "키|값" 줄로 보관한다. */
class RecordStore(context: Context) {

    private val prefs = context.getSharedPreferences("highway_dash", Context.MODE_PRIVATE)

    fun best(trackId: String): RaceRecord? = decode(prefs.getString(key(trackId), null))

    /** v0.5.0: 코스 최고 기록의 주행 궤적(타임 어택 고스트). 없으면 null. */
    fun bestGhost(trackId: String): GhostRun? = GhostCodec.decode(prefs.getString(ghostKey(trackId), null))

    /**
     * 주행 결과를 저장한다. 최고 기록이면 [ghost] 궤적도 함께 저장해 다음 타임 어택에서 고스트로 달린다.
     * @return 이번 주행이 코스 최고 기록을 갈아치웠는지
     */
    fun save(result: RaceResult, ghost: GhostRun? = null): Boolean {
        if (!result.finished) return false
        val prev = best(result.trackId)
        val isBest = prev == null || result.timeSeconds < prev.timeSeconds
        if (isBest) {
            val stored = ghost?.takeIf { it.valid && it.trackId == result.trackId }
            prefs.edit().putString(
                key(result.trackId),
                encode(
                    RaceRecord(
                        trackId = result.trackId,
                        trackLabel = result.trackLabel,
                        fromName = result.fromName,
                        toName = result.toName,
                        timeSeconds = result.timeSeconds,
                        grade = result.grade,
                        nearMisses = result.nearMisses,
                        carName = result.carName,
                        score = result.score,
                        recordedAt = result.recordedAt,
                        driverName = result.driverName,
                        hasGhost = stored != null,
                    )
                )
            ).apply()
            if (stored != null) {
                prefs.edit().putString(ghostKey(result.trackId), GhostCodec.encode(stored)).apply()
            } else {
                prefs.edit().remove(ghostKey(result.trackId)).apply()
            }
        }
        prefs.edit().putLong("totalRuns", prefs.getLong("totalRuns", 0L) + 1).apply()
        return isBest
    }

    /** v0.5.0: 고스트 기록을 직접 지운다(고스트가 이상하게 저장됐을 때). */
    fun clearGhost(trackId: String) {
        prefs.edit().remove(ghostKey(trackId)).apply()
    }

    fun all(): List<RaceRecord> = prefs.all
        .filterKeys { it.startsWith("rec_") }
        .values
        .mapNotNull { it as? String }
        .mapNotNull { decode(it) }
        .sortedByDescending { it.recordedAt }

    fun totalRuns(): Long = prefs.getLong("totalRuns", 0L)

    fun lastCarId(): String? = prefs.getString("lastCar", null)

    fun saveLastCar(id: String) {
        prefs.edit().putString("lastCar", id).apply()
    }

    // ---------------------------------------------------------------- v0.3.0 코인·차고

    /** 영구 저장된 코인·튜닝·외관·드라이버 상태. */
    fun garage(): GarageState = GarageCodec.decode(prefs.getString(KEY_GARAGE, null))

    fun saveGarage(state: GarageState) {
        prefs.edit().putString(KEY_GARAGE, GarageCodec.encode(state)).apply()
    }

    /** 주행 결과로 코인을 지급하고 갱신된 상태를 돌려준다. */
    fun awardRun(result: RaceResult): Pair<GarageState, Int> {
        val next = garage()
        val reward = CoinRules.runReward(result)
        val updated = next.award(reward)
        saveGarage(updated)
        return updated to reward
    }

    // ---------------------------------------------------------------- v0.5.0 일일 챌린지

    fun dailyRecords(): List<DailyRecord> = DailyRecordCodec.decode(prefs.getString(KEY_DAILY, null))

    fun dailyBest(dateKey: String): DailyRecord? =
        DailyRecordCodec.bestOf(dailyRecords(), dateKey)

    /** 오늘의 챌린지 기록을 저장한다. @return 이번 주행이 그날 최고 기록이었는지 */
    fun saveDaily(result: RaceResult): Boolean {
        val key = result.dailyKey ?: return false
        if (!result.finished) return false
        val (next, improved) = DailyRecordCodec.record(
            dailyRecords(),
            DailyRecord(
                dateKey = key,
                timeSeconds = result.timeSeconds,
                grade = result.grade,
                carName = result.carName,
                routeLabel = "${result.fromName} → ${result.toName}",
                recordedAt = result.recordedAt,
            ),
        )
        prefs.edit().putString(KEY_DAILY, DailyRecordCodec.encode(next)).apply()
        return improved
    }

    fun dailyStreak(todayEpochDay: Long): Int = DailyRecordCodec.streak(dailyRecords(), todayEpochDay)

    private fun key(trackId: String) = "rec_$trackId"

    private fun ghostKey(trackId: String) = "gh_$trackId"

    private fun encode(r: RaceRecord): String = listOf(
        r.trackId, r.trackLabel, r.fromName, r.toName,
        NumFmt.fixed(r.timeSeconds, 2), r.grade, r.nearMisses.toString(),
        r.carName, r.score.toString(), r.recordedAt.toString(),
        r.driverName, if (r.hasGhost) "1" else "0",
    ).joinToString("\u0001")

    private fun decode(raw: String?): RaceRecord? {
        if (raw == null) return null
        val p = raw.split('\u0001')
        if (p.size < 10) return null
        return runCatching {
            RaceRecord(
                trackId = p[0],
                trackLabel = p[1],
                fromName = p[2],
                toName = p[3],
                timeSeconds = p[4].toDouble(),
                grade = p[5],
                nearMisses = p[6].toInt(),
                carName = p[7],
                score = p[8].toInt(),
                recordedAt = p[9].toLong(),
                driverName = p.getOrNull(10) ?: "",
                hasGhost = p.getOrNull(11) == "1",
            )
        }.getOrNull()
    }

    companion object {
        private const val KEY_GARAGE = "garage_v3"
        private const val KEY_DAILY = "daily_records_v1"
    }
}
