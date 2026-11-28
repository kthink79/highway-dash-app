package com.highwaydash.app

import androidx.compose.ui.unit.Constraints
import com.highwaydash.app.ui.render.TEXT_MAX_WIDTH_PX_LIMIT
import com.highwaydash.app.ui.render.TEXT_WIDTH_UNBOUNDED
import com.highwaydash.app.ui.render.clampTextMaxWidthPx
import com.highwaydash.app.ui.render.textMeasureConstraints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.3.5 회귀 테스트: 미니맵 HUD 텍스트를 그리다 앱이 죽던 크래시를 막는다.
 *
 * 실기기 스택트레이스:
 * ```
 * java.lang.IllegalArgumentException: Can't represent a size of 1000000 in Constraints
 *     at androidx.compose.ui.unit.Constraints$Companion.bitsNeedForSize(Constraints.kt:403)
 *     at com.highwaydash.app.ui.render.NavMapRendererKt.drawSmallText-RFMEUTM(NavMapRenderer.kt:344)
 * ```
 * 원인: v0.3.4 의 `drawSmallText` 기본 `maxWidth` 가 `1_000_000f` 이고, 그대로
 * `Constraints(maxWidth = 1_000_000)` 을 만들면 Compose 가 폭·높이를 비트로 묶는 제약
 * (최대 표현 크기 262,143 미만)을 넘어 생성 시점에 IllegalArgumentException 으로 죽었다.
 *
 * Robolectric 없이 순수 JVM 테스트에서 `androidx.compose.ui.unit.Constraints` 를 직접 호출해
 * 실제 예외 여부까지 검증한다.
 */
class TextConstraintsTest {

    // ---- 재현: 클램프가 없으면 실제로 예외가 난다 ----

    @Test
    fun `클램프 없이 1_000_000 폭을 넣으면 Constraints 가 예외를 던진다`() {
        assertThrows(IllegalArgumentException::class.java) {
            Constraints(maxWidth = 1_000_000)
        }
    }

    // ---- 클램프 함수 ----

    @Test
    fun `1_000_000f 는 상한으로 클램프된다`() {
        assertEquals(TEXT_MAX_WIDTH_PX_LIMIT, clampTextMaxWidthPx(1_000_000f))
    }

    @Test
    fun `무한대와 NaN 은 무제한 값이 된다`() {
        assertEquals(TEXT_WIDTH_UNBOUNDED, clampTextMaxWidthPx(Float.POSITIVE_INFINITY))
        assertEquals(TEXT_WIDTH_UNBOUNDED, clampTextMaxWidthPx(Float.NEGATIVE_INFINITY))
        assertEquals(TEXT_WIDTH_UNBOUNDED, clampTextMaxWidthPx(Float.NaN))
    }

    @Test
    fun `음수와 0 은 1 로 올라간다`() {
        assertEquals(1, clampTextMaxWidthPx(-5f))
        assertEquals(1, clampTextMaxWidthPx(0f))
        assertEquals(1, clampTextMaxWidthPx(-Float.MAX_VALUE))
    }

    @Test
    fun `정상 폭은 그대로 정수화된다`() {
        assertEquals(120, clampTextMaxWidthPx(120f))
        assertEquals(120, clampTextMaxWidthPx(120.7f))
        assertEquals(TEXT_MAX_WIDTH_PX_LIMIT, clampTextMaxWidthPx(65_535f))
        assertEquals(TEXT_MAX_WIDTH_PX_LIMIT, clampTextMaxWidthPx(65_536f))
    }

    @Test
    fun `Float 최대값도 상한 안으로 들어온다`() {
        assertEquals(TEXT_MAX_WIDTH_PX_LIMIT, clampTextMaxWidthPx(Float.MAX_VALUE))
    }

    // ---- 실제로 쓰는 제약 만들기 ----

    @Test
    fun `예전 크래시 입력으로도 제약이 예외 없이 만들어진다`() {
        val constraints = textMeasureConstraints(1_000_000f)
        assertEquals(TEXT_MAX_WIDTH_PX_LIMIT, constraints.maxWidth)
        assertTrue("유한 폭이어야 한다", constraints.hasBoundedWidth)
    }

    @Test
    fun `무제한 입력은 Constraints 기본값과 같다`() {
        val unbounded = textMeasureConstraints(Float.POSITIVE_INFINITY)
        assertEquals(Constraints(), unbounded)
        assertFalse("무제한이어야 한다", unbounded.hasBoundedWidth)
        assertEquals(TEXT_WIDTH_UNBOUNDED, unbounded.maxWidth)
        assertEquals(Constraints(), textMeasureConstraints(Float.NaN))
    }

    @Test
    fun `어떤 이상한 폭이 들어와도 Compose 허용 범위 안이다`() {
        val nasty = listOf(
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            Float.NaN,
            Float.MAX_VALUE,
            -Float.MAX_VALUE,
            Float.MIN_VALUE,
            -0f,
            -1f,
            -5f,
            0f,
            1f,
            359.5f,
            1_000_000f,
            262_143f,
            Int.MAX_VALUE.toFloat(),
            65_535f,
            65_536f,
        )
        for (value in nasty) {
            val constraints = textMeasureConstraints(value)
            // 여기까지 왔다는 것 자체가 생성 시 예외가 없었다는 뜻이다.
            assertTrue(
                "폭 $value → ${constraints.maxWidth} 가 허용 범위를 벗어났다",
                constraints.maxWidth == Constraints.Infinity ||
                    constraints.maxWidth in 0..262_142,
            )
            assertTrue("높이도 안전해야 한다: $value", constraints.maxHeight >= 0)
        }
    }

    @Test
    fun `클램프 결과를 그대로 Constraints 에 넣어도 항상 통과한다`() {
        val nasty = listOf(
            Float.POSITIVE_INFINITY,
            Float.NaN,
            -5f,
            120f,
            1_000_000f,
            Float.MAX_VALUE,
        )
        for (value in nasty) {
            val px = clampTextMaxWidthPx(value)
            val constraints = if (px == TEXT_WIDTH_UNBOUNDED) {
                Constraints()
            } else {
                Constraints(maxWidth = px)
            }
            assertTrue(
                "폭 $value → $px",
                constraints.maxWidth == Constraints.Infinity || constraints.maxWidth in 1..TEXT_MAX_WIDTH_PX_LIMIT,
            )
        }
    }
}
