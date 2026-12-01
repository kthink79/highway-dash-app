package com.highwaydash.app.audio

import kotlin.random.Random

/**
 * v0.7.0: 드라이브 테마 BGM 한 곡.
 *
 * 파일은 `assets/bgm/` 안에 들어 있고, 앱과 함께 설치되므로 네트워크 없이 재생된다.
 */
data class BgmTrack(
    val id: String,
    val title: String,
    val mood: String,
    val asset: String,
) {
    val icon: String
        get() = when (id) {
            "sunny" -> "☀️"
            "turbo" -> "🔥"
            "rainy" -> "🌧"
            "golden" -> "🌅"
            "midnight" -> "🌃"
            else -> "🎵"
        }
}

/** 탑재된 5곡. 순서가 플레이리스트 순서다. */
object BgmTracks {
    val list: List<BgmTrack> = listOf(
        BgmTrack("sunny", "햇살 고속도로", "맑은 낮의 크루즈", "bgm/bgm_1_sunny_highway.mp3"),
        BgmTrack("turbo", "터보 러시", "질주하는 신스 드라이브", "bgm/bgm_2_turbo_rush.mp3"),
        BgmTrack("rainy", "빗방울 윈드실드", "비 오는 밤의 로파이", "bgm/bgm_3_rainy_windshield.mp3"),
        BgmTrack("golden", "골든 아워", "노을빛 해안도로", "bgm/bgm_4_golden_hour.mp3"),
        BgmTrack("midnight", "미드나잇 네온", "심야 도심 네온", "bgm/bgm_5_midnight_neon.mp3"),
    )

    fun byId(id: String): BgmTrack? = list.firstOrNull { it.id == id }
}

/**
 * v0.7.0: 재생 순서 계산(순수 함수).
 *
 * - 순차 재생: 다음 곡
 * - 셔플: 바로 앞 곡만 피하고 무작위
 * - [shuffleOrder]: 셔플 큐(현재 곡을 먼저 두고 나머지를 섞는다)
 */
object BgmPlaylist {

    fun nextIndex(current: Int, size: Int, shuffle: Boolean, seed: Long = 0L): Int {
        if (size <= 0) return 0
        if (size == 1) return 0
        if (!shuffle) return (current + 1) % size
        var n = Random(seed).nextInt(size)
        // 같은 곡이 연달아 나오면 한 칸 옮긴다.
        if (n == current) n = (n + 1) % size
        return n
    }

    /**
     * 셔플 큐: 현재 곡을 맨 앞에 두고 나머지 곡을 섞는다.
     * 곡 수보다 [seed] 가 같으면 같은 순서가 나온다(테스트에서 고정).
     */
    fun shuffleOrder(size: Int, current: Int, seed: Long = 0L): List<Int> {
        if (size <= 0) return emptyList()
        val rest = (0 until size).filter { it != current }.shuffled(Random(seed))
        return listOf(current.coerceIn(0, size - 1)) + rest
    }
}
