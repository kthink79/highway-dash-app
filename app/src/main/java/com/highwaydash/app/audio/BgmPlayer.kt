package com.highwaydash.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Random

/**
 * 앱에 탑재된 10곡 BGM 플레이어.
 *
 * - 곡을 직접 고르거나 셔플로 이어 들을 수 있다.
 * - 한 곡이 끝나면 자동으로 다음 곡(셔플이면 섞인 순서)으로 넘어간다.
 * - **온/오프는 어느 화면에서든 1탭**([toggleEnabled]). 그 상태와 마지막 곡·셔플은
 *   [BgmSettings] 로 저장되어 메뉴를 옮기거나 앱을 다시 켜도 그대로다(v0.9.4).
 * - [pause] 는 백그라운드 전환처럼 잠깐 멈추는 것이고, 사용자가 끈 것([setOn])과 다르다.
 *   잠깐 멈춘 경우 [resumeIfEnabled] 로 이어서 튼다.
 *
 * 실제 재생은 [MediaPlayer] 가 하고, 이 클래스는 Compose 가 구독하는 상태
 * ([currentIndex], [playing], [shuffle], [enabled])를 들고 있다.
 */
class BgmPlayer(private val context: Context) {

    /** v0.9.4: 저장된 설정(켜짐/곡/셔플). 앱을 다시 켜면 여기서 복원한다. */
    private var settings: BgmSettings = BgmStore(context).load()

    var currentIndex by mutableStateOf(settings.trackIndex)
        private set
    var playing by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(settings.shuffle)
        private set

    /** 사용자가 BGM 을 켜 두었는지. 끄면 앱을 다시 켜도 꺼진 채로 시작한다. */
    var enabled by mutableStateOf(settings.enabled)
        private set

    /** 셔플 큐(현재 곡부터 이어질 순서). 셔플을 끄면 비운다. */
    private var queue: List<Int> = emptyList()
    private var queuePos = 0

    private var player: MediaPlayer? = null
    private var lastError: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    val track: BgmTrack get() = BgmTracks.list[currentIndex.coerceIn(0, BgmTracks.list.lastIndex)]
    val trackCount: Int get() = BgmTracks.list.size

    /** 마지막 오류(재생 실패 시 화면에서 안내). 정상이면 null. */
    val error: String? get() = lastError

    /** 버튼에 쓰는 짧은 문구 — 어느 메뉴에서나 같은 규칙. */
    val onOffLabel: String get() = if (enabled && playing) "BGM 켬" else "BGM 끔"

    // ------------------------------------------------------------------ 켜기/끄기

    /**
     * v0.9.4: BGM 온/오프(전역). 메뉴·차고·기록·주행 HUD 어디서 눌러도 이 함수를 쓴다.
     * 상태는 즉시 저장되어 화면을 옮기거나 앱을 새로 켜도 유지된다.
     */
    fun setOn(on: Boolean) {
        enabled = on
        save()
        if (on) {
            play(currentIndex, markEnabled = false)
        } else {
            pause()
        }
    }

    /** 온/오프 1탭 토글. */
    fun toggleEnabled() {
        setOn(!enabled)
    }

    /** 앱이 시작될 때 한 번 — 켜 둔 상태였으면 이어서 재생한다. */
    fun restore() {
        if (enabled) play(currentIndex, markEnabled = false)
    }

    /** 백그라운드에서 돌아왔을 때 — 사용자가 끈 게 아니면 이어서 튼다. */
    fun resumeIfEnabled() {
        if (enabled && !playing) play(currentIndex, markEnabled = false)
    }

    // ------------------------------------------------------------------ 재생

    /** [index] 곡(없으면 현재 곡)을 처음부터 재생한다. 곡을 고르면 BGM 은 켜진다. */
    fun play(index: Int? = null, markEnabled: Boolean = true) {
        val target = (index ?: currentIndex).coerceIn(0, BgmTracks.list.lastIndex)
        currentIndex = target
        if (markEnabled) {
            enabled = true
            save()
        }
        releasePlayer()
        if (shuffle) {
            queue = BgmPlaylist.shuffleOrder(BgmTracks.list.size, target, System.nanoTime())
            queuePos = 0
        }
        try {
            val mp = MediaPlayer()
            context.assets.openFd(BgmTracks.list[target].asset).use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.isLooping = false
            mp.setVolume(0.85f, 0.85f)
            mp.setOnCompletionListener { onTrackCompleted() }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "BGM 오류 what=$what extra=$extra")
                lastError = "BGM 을 재생하지 못했습니다"
                playing = false
                releasePlayer()
                true
            }
            mp.prepare()
            mp.start()
            player = mp
            playing = true
            lastError = null
        } catch (t: Throwable) {
            Log.e(TAG, "BGM 재생 실패", t)
            lastError = "BGM 을 재생하지 못했습니다"
            playing = false
            releasePlayer()
        }
    }

    /** 잠깐 멈춤(백그라운드·화면 전환). 켜 둔 설정은 그대로 둔다. */
    fun pause() {
        try {
            player?.pause()
        } catch (t: Throwable) {
            Log.w(TAG, "BGM 일시정지 실패", t)
        }
        playing = false
    }

    /** 재생/일시정지 토글 — 사용자가 직접 누른 것이므로 온/오프 설정도 함께 바뀐다. */
    fun toggle() {
        if (playing) {
            setOn(false)
            return
        }
        if (!enabled) {
            setOn(true)
            return
        }
        val mp = player
        if (mp != null) {
            try {
                mp.start()
                playing = true
                return
            } catch (t: Throwable) {
                Log.w(TAG, "BGM 이어 재생 실패 — 처음부터", t)
            }
        }
        play(currentIndex, markEnabled = false)
    }

    /** 다음 곡. [auto] 면 한 곡이 끝나서 넘어가는 경우다. */
    fun next(auto: Boolean = false) {
        val size = BgmTracks.list.size
        if (size <= 1) {
            play(currentIndex)
            return
        }
        val target = if (shuffle) {
            nextShuffled()
        } else {
            (currentIndex + 1) % size
        }
        // 곡이 끝나 자동으로 넘어갈 때는 사용자가 끈 상태라면 재생하지 않는다.
        if (auto && !enabled) {
            currentIndex = target
            return
        }
        play(target)
    }

    fun previous() {
        val size = BgmTracks.list.size
        if (size <= 1) return
        val target = if (shuffle && queue.isNotEmpty()) {
            queuePos = (queuePos - 1 + queue.size) % queue.size
            queue[queuePos]
        } else {
            (currentIndex - 1 + size) % size
        }
        play(target)
    }

    /** 곡을 직접 고른다(재생 중이 아니어도 재생을 시작한다). */
    fun select(index: Int) {
        if (index == currentIndex && playing) return
        play(index)
    }

    /** 셔플 켜고 끄기. 켜면 지금 곡부터 새 순서로 이어진다. */
    fun setShuffleMode(on: Boolean) {
        shuffle = on
        save()
        if (on) {
            queue = BgmPlaylist.shuffleOrder(BgmTracks.list.size, currentIndex, System.nanoTime())
            queuePos = 0
        } else {
            queue = emptyList()
            queuePos = 0
        }
    }

    private fun nextShuffled(): Int {
        if (queue.isEmpty() || queue.size != BgmTracks.list.size) {
            // 곡이 바뀌었거나 큐가 없으면 다시 섞는다.
            queue = BgmPlaylist.shuffleOrder(BgmTracks.list.size, currentIndex, Random().nextLong())
            queuePos = 0
        }
        queuePos = (queuePos + 1) % queue.size
        return queue[queuePos]
    }

    private fun onTrackCompleted() {
        // 콜백 안에서 곧바로 플레이어를 해제하면 기기에 따라 예외가 날 수 있어,
        // 메인 스레드로 미뤄 다음 곡을 준비한다. 실패해도 앱이 멈추지 않게 조용히 넘어간다.
        mainHandler.post { next(auto = true) }
    }

    // ------------------------------------------------------------------ 저장/정리

    /** 지금 상태를 저장한다(켜짐·곡·셔플). */
    private fun save() {
        settings = BgmSettings(enabled = enabled, trackId = track.id, shuffle = shuffle)
        BgmStore(context).save(settings)
    }

    private fun releasePlayer() {
        val mp = player ?: return
        player = null
        try {
            mp.setOnCompletionListener(null)
            mp.setOnErrorListener(null)
            mp.reset()
        } catch (t: Throwable) {
            Log.w(TAG, "BGM 정리 실패", t)
        } finally {
            try {
                mp.release()
            } catch (_: Throwable) {
            }
        }
    }

    /** 앱이 끝날 때 호출한다. */
    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        releasePlayer()
        playing = false
    }

    private companion object {
        const val TAG = "BgmPlayer"
    }
}

/**
 * v0.9.4: BGM 설정 저장소(SharedPreferences 한 칸).
 *
 * 설정값 해석은 순수 객체 [BgmSettings] 가 한다 — 여기서는 읽고 쓰기만.
 */
class BgmStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): BgmSettings = BgmSettings.decode(prefs.getString(KEY, null))

    fun save(settings: BgmSettings) {
        prefs.edit().putString(KEY, settings.encode()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val PREFS = "highway_dash_bgm"
        const val KEY = "bgm_settings"
    }
}
