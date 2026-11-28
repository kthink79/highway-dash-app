package com.highwaydash.app.ui

import android.content.Context
import com.highwaydash.app.game.CoinRules
import com.highwaydash.app.game.GarageCodec
import com.highwaydash.app.game.GarageState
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
)

/** 코스별 최고 기록 저장. SharedPreferences 한 곳에 "키|값" 줄로 보관한다. */
class RecordStore(context: Context) {

    private val prefs = context.getSharedPreferences("highway_dash", Context.MODE_PRIVATE)

    fun best(trackId: String): RaceRecord? = decode(prefs.getString(key(trackId), null))

    fun save(result: RaceResult): Boolean {
        if (!result.finished) return false
        val prev = best(result.trackId)
        val isBest = prev == null || result.timeSeconds < prev.timeSeconds
        if (isBest) {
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
                    )
                )
            ).apply()
        }
        prefs.edit().putLong("totalRuns", prefs.getLong("totalRuns", 0L) + 1).apply()
        return isBest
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

    private fun key(trackId: String) = "rec_$trackId"

    private fun encode(r: RaceRecord): String = listOf(
        r.trackId, r.trackLabel, r.fromName, r.toName,
        "%.2f".format(r.timeSeconds), r.grade, r.nearMisses.toString(),
        r.carName, r.score.toString(), r.recordedAt.toString(),
        r.driverName,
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
            )
        }.getOrNull()
    }

    companion object {
        private const val KEY_GARAGE = "garage_v3"
    }
}
