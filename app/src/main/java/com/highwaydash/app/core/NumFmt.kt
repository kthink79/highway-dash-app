package com.highwaydash.app.core

import java.util.Locale

/**
 * v0.5.0: 숫자 포맷을 한 곳에 모은다.
 *
 * 저장 문자열(기록·구간·고스트)과 식별자 좌표 키는 기기 언어와 무관하게 **항상 '.' 소수점**을 써야
 * 한다. 예전에는 `"%.5f".format(v)` 가 기기 기본 Locale 을 따라가서, 소수점을 ',' 로 쓰는 기기
 * (독일·프랑스 등)에서는 저장된 좌표를 다시 읽을 때 `toDouble()` 이 실패해 기록·구간이 사라졌다.
 * 화면 표시도 같은 포맷을 써서 기기 언어가 바뀌어도 숫자가 일관되게 보이게 한다.
 */
object NumFmt {

    /** 기계용(저장·전송·식별자) 숫자 로케일. */
    val MACHINE: Locale = Locale.US

    /** 소수점 [decimals] 자리 고정 표기. 유한하지 않은 값은 "0". */
    fun fixed(value: Double, decimals: Int): String {
        if (!value.isFinite()) return "0"
        return String.format(MACHINE, "%.${decimals.coerceIn(0, 8)}f", value)
    }

    /** 정수 표기(반올림). */
    fun int(value: Double): String {
        if (!value.isFinite()) return "0"
        return String.format(MACHINE, "%.0f", value)
    }

    /** 분:초.1 표기(완주 시간 등). */
    fun clock(seconds: Double): String {
        val total = if (seconds.isFinite()) seconds.coerceAtLeast(0.0) else 0.0
        val m = (total / 60).toInt()
        val s = total % 60
        return if (m > 0) String.format(MACHINE, "%d:%04.1f", m, s) else String.format(MACHINE, "%.1f초", s)
    }
}
