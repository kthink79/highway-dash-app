package com.highwaydash.app.game

import kotlin.math.roundToInt

/**
 * v0.8.0 계기판 속도 표시.
 *
 * 예전 HUD 는 프레임 카운터가 4번 돌 때마다(≈15Hz) 한 번만 다시 그려져서, 브레이크를
 * 밟거나 가속해도 숫자가 최대 0.27초 늦게 따라왔다. 게다가 표시값을 따로 붙잡아 두는
 * 구조라 실제 속도와 어긋나 보이는 순간이 있었다.
 *
 * 지금은 매 프레임 들어온 속도를 **가공 없이** 그대로 표시값으로 삼는다(스무딩·지연 0).
 * 화면 쪽에서는 값이 바뀔 때만 컴포즈 상태를 갱신해 60Hz 로 숫자가 따라온다.
 */
class Speedometer(initialSpeedMps: Double = 0.0) {

    /** 마지막으로 받은 속도(m/s). */
    var shownMps: Double = initialSpeedMps
        private set

    /** 표시용 정수 km/h. */
    var shownKmh: Int = kmhOf(initialSpeedMps)
        private set

    /** 이번 프레임 속도를 반영한다. 반올림한 km/h 가 바뀌었으면 true. */
    fun sample(speedMps: Double): Boolean {
        shownMps = speedMps
        val kmh = kmhOf(speedMps)
        if (kmh == shownKmh) return false
        shownKmh = kmh
        return true
    }

    companion object {
        fun kmhOf(speedMps: Double): Int = (speedMps * 3.6).roundToInt()
    }
}

/** HUD 갱신 주기(프레임 단위). 화면과 테스트가 같은 값을 본다. */
object HudCadence {
    /** 속도계: 매 프레임 표본(지연 없음). */
    const val SPEED_SAMPLE_FRAMES = 1

    /**
     * 룸미러·미니맵 캔버스: 2프레임마다(60fps 기기에서 30Hz).
     * v0.7.0 은 4프레임(15Hz)이라 바늘이 눈에 띄게 끊겼다.
     */
    const val CANVAS_TICK_FRAMES = 2

    fun shouldTickCanvas(frame: Long): Boolean = frame % CANVAS_TICK_FRAMES == 0L

    fun shouldSampleSpeed(frame: Long): Boolean = frame % SPEED_SAMPLE_FRAMES == 0L
}
