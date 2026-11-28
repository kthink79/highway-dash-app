package com.highwaydash.app.ui

import android.content.Context
import com.highwaydash.app.route.Place
import com.highwaydash.app.route.SavedRoute
import com.highwaydash.app.route.SavedRouteCodec
import com.highwaydash.app.route.SavedRoutes

/**
 * v0.4.0: 사용자가 등록한 구간을 SharedPreferences 에 보관한다.
 * 실제 저장/조회는 [SavedRoutes]·[SavedRouteCodec] 의 순수 로직에 맡기고,
 * 이 클래스는 파일 한 칸을 읽고 쓰는 일만 한다(그래서 목록 로직은 JVM 테스트로 검증된다).
 */
class SavedRouteStore(context: Context) {

    private val prefs = context.getSharedPreferences("highway_dash", Context.MODE_PRIVATE)

    fun all(): List<SavedRoute> = SavedRouteCodec.decode(prefs.getString(KEY, null))

    /** 현재 출발·도착을 저장한다. 이미 있는 구간이면 거리·시각만 갱신된다. */
    fun save(from: Place, to: Place, distanceMeters: Double = 0.0, now: Long = System.currentTimeMillis()): List<SavedRoute> {
        val before = all()
        if (!SavedRoutes.canSave(from, to)) return before
        val next = SavedRoutes.upsert(before, SavedRoutes.of(from, to, distanceMeters, now))
        write(next)
        return next
    }

    fun remove(id: String): List<SavedRoute> {
        val next = SavedRoutes.remove(all(), id)
        write(next)
        return next
    }

    private fun write(list: List<SavedRoute>) {
        prefs.edit().putString(KEY, SavedRouteCodec.encode(list)).apply()
    }

    companion object {
        private const val KEY = "saved_routes_v1"
    }
}
