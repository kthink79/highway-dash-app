package com.highwaydash.app.audio

import kotlin.random.Random

/**
 * 드라이브 테마 BGM 한 곡.
 *
 * 파일은 `assets/bgm/` 안에 들어 있고, 앱과 함께 설치되므로 네트워크 없이 재생된다.
 */
data class BgmTrack(
    val id: String,
    val title: String,
    val mood: String,
    val asset: String,
    /** 곡 길이(초). 목록에 "1:32" 처럼 보여 준다. 모르면 0. */
    val seconds: Int = 0,
) {
    val icon: String
        get() = when (id) {
            "sunny" -> "☀️"
            "turbo" -> "🔥"
            "rainy" -> "🌧"
            "golden" -> "🌅"
            "midnight" -> "🌃"
            "summer_night" -> "💖"
            "highteen" -> "🎸"
            "cyber_neon" -> "🌆"
            "citypop" -> "🌴"
            "eurobeat" -> "🏁"
            else -> "🎵"
        }

    /** "1:32" — 목록에서 곡 길이를 짧게. 0 이면 빈 문자열. */
    val lengthLabel: String
        get() = if (seconds <= 0) "" else "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/**
 * 탑재된 곡 목록. **순서가 플레이리스트 순서**다.
 *
 * v0.9.4: 5곡 → 10곡. 앞의 5곡은 v0.7.0 부터 있던 테마이고, 뒤의 5곡은 v0.9.4 에
 * 추가한 드라이빙 트랙(K-POP 걸그룹·하이틴 팝록·사이버 신스·시티팝·유로비트)이다.
 * 곡을 더 넣을 때는 이 목록에 한 줄만 추가하면 플레이어·셔플·차고/일시정지 UI 가
 * 모두 자동으로 따라온다(모두 [list].size 를 쓴다).
 */
object BgmTracks {
    val list: List<BgmTrack> = listOf(
        // ---- v0.7.0 기본 5곡
        BgmTrack("sunny", "햇살 고속도로", "맑은 낮의 크루즈", "bgm/bgm_1_sunny_highway.mp3", 177),
        BgmTrack("turbo", "터보 러시", "질주하는 신스 드라이브", "bgm/bgm_2_turbo_rush.mp3", 173),
        BgmTrack("rainy", "빗방울 윈드실드", "비 오는 밤의 로파이", "bgm/bgm_3_rainy_windshield.mp3", 178),
        BgmTrack("golden", "골든 아워", "노을빛 해안도로", "bgm/bgm_4_golden_hour.mp3", 179),
        BgmTrack("midnight", "미드나잇 네온", "심야 도심 네온", "bgm/bgm_5_midnight_neon.mp3", 179),

        // ---- v0.9.4 추가 5곡
        // v0.9.5: 미드템포(105/108 BPM)로 다시 부른 풀버전(3:01 / 2:41)으로 교체
        BgmTrack("summer_night", "여름밤 드라이브", "K-POP 걸그룹 · 미드템포 105 BPM", "bgm/bgm_6_kpop_girlgroup_summer_night.mp3", 181),
        BgmTrack("highteen", "질주 하이틴", "K-POP 팝 록 · 미드템포 108 BPM", "bgm/bgm_7_kpop_highteen_drive.mp3", 161),
        BgmTrack("cyber_neon", "사이버 네온 나이트", "신스웨이브 · 미드나잇 하이웨이", "bgm/bgm_8_cyber_neon_drive.mp3", 95),
        BgmTrack("citypop", "선셋 시티팝 크루즈", "시티팝 · 노을 해안도로", "bgm/bgm_9_citypop_sunset.mp3", 93),
        BgmTrack("eurobeat", "유로비트 터보 체이스", "유로비트 · 추격전 질주", "bgm/bgm_10_eurobeat_turbo.mp3", 97),
    )

    fun byId(id: String?): BgmTrack? = list.firstOrNull { it.id == id }

    /** v0.9.4: 저장된 곡 id 로 재생 위치를 찾는다. 곡 목록이 바뀌어 없으면 [fallback]. */
    fun indexOf(id: String?, fallback: Int = 0): Int {
        val found = list.indexOfFirst { it.id == id }
        return if (found >= 0) found else fallback.coerceIn(0, list.lastIndex.coerceAtLeast(0))
    }

    /** BGM 시트 부제 — "10곡 · 셔플 …" 처럼 곡 수가 바뀌어도 맞는다. */
    val countLabel: String get() = "${list.size}곡"
}

/**
 * 재생 순서 계산(순수 함수).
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

/**
 * v0.9.4: BGM 온/오프·곡·셔플 설정(순수 데이터).
 *
 * "어느 메뉴에서나 온/오프"가 메뉴를 옮기거나 앱을 다시 켜도 그대로 남아야 하므로
 * SharedPreferences 한 칸에 [encode] 로 저장한다. 안드로이드에 의존하지 않는 순수
 * 객체라 JVM 테스트로 왕복·기본값·곡 목록 변화를 고정한다.
 *
 * @param enabled 사용자가 BGM 을 켜 두었는지(저장된 값이 없으면 **켜짐**이 기본 —
 *   주행 게임은 들어오자마자 음악이 나오는 편이 자연스럽다).
 */
data class BgmSettings(
    val enabled: Boolean = true,
    val trackId: String = BgmTracks.list.first().id,
    val shuffle: Boolean = false,
) {
    val trackIndex: Int get() = BgmTracks.indexOf(trackId)

    fun encode(): String = "${if (enabled) 1 else 0}|$trackId|${if (shuffle) 1 else 0}"

    /** [index] 곡으로 바꾼 설정. */
    fun withTrack(index: Int): BgmSettings {
        val i = index.coerceIn(0, BgmTracks.list.lastIndex.coerceAtLeast(0))
        return copy(trackId = BgmTracks.list[i].id)
    }

    companion object {
        val DEFAULT = BgmSettings()

        /**
         * 저장 문자열 해석. 비었거나 깨졌으면 [DEFAULT], 곡 id 가 사라졌으면 첫 곡.
         * (곡을 추가·삭제해도 앱이 죽거나 엉뚱한 곡에서 시작하지 않는다)
         */
        fun decode(raw: String?): BgmSettings {
            if (raw.isNullOrBlank()) return DEFAULT
            val p = raw.split('|')
            val enabled = when (p.getOrNull(0)?.trim()) {
                "1" -> true
                "0" -> false
                else -> DEFAULT.enabled
            }
            val shuffle = p.getOrNull(2)?.trim() == "1"
            val id = p.getOrNull(1)?.trim().orEmpty()
            return BgmSettings(
                enabled = enabled,
                trackId = BgmTracks.byId(id)?.id ?: DEFAULT.trackId,
                shuffle = shuffle,
            )
        }
    }
}
