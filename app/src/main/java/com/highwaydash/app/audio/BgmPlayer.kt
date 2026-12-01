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
 * v0.7.0: 앱에 탑재된 5곡 BGM 플레이어.
 *
 * - 곡을 직접 고르거나 셔플로 이어 들을 수 있다.
 * - 한 곡이 끝나면 자동으로 다음 곡(셔플이면 섞인 순서)으로 넘어간다.
 * - 화면이 사라지거나 앱이 백그라운드로 가면 [pause] 로 멈춘다([release] 는 앱 종료 시).
 *
 * 실제 재생은 [MediaPlayer] 가 하고, 이 클래스는 Compose 가 구독하는 상태
 * ([currentIndex], [playing], [shuffle])를 들고 있다.
 */
class BgmPlayer(private val context: Context) {

    var currentIndex by mutableStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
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

    // ------------------------------------------------------------------ 재생

    /** [index] 곡(없으면 현재 곡)을 처음부터 재생한다. */
    fun play(index: Int? = null) {
        val target = (index ?: currentIndex).coerceIn(0, BgmTracks.list.lastIndex)
        currentIndex = target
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

    fun pause() {
        try {
            player?.pause()
        } catch (t: Throwable) {
            Log.w(TAG, "BGM 일시정지 실패", t)
        }
        playing = false
    }

    /** 재생/일시정지 토글. 멈춰 있으면 이어서 재생한다. */
    fun toggle() {
        if (playing) {
            pause()
        } else {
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
            play(currentIndex)
        }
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

    // ------------------------------------------------------------------ 정리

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
