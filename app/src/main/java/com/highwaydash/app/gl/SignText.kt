package com.highwaydash.app.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.highwaydash.app.route.Track
import kotlin.math.roundToInt

/**
 * v0.7.0: 고속도로 안내판에 그릴 문구.
 *
 * [title] 은 다음 목적지(IC/JC/지역명), [subtitle] 은 현재 노선과 남은 거리다.
 * 순수 함수([SignCopy])와 그리기([SignAtlasBuilder])를 나눠, 문구 규칙은 단위 테스트로
 * 검증하고 그리기는 GL 스레드에서만 하도록 한다.
 */
data class SignPanelSpec(
    val title: String,
    val subtitle: String,
    /** 색 구분: true 면 출구(녹색), false 면 이정표(파란색). */
    val green: Boolean = true,
) {
    /** 같은 문구는 아틀라스 한 칸을 함께 쓴다. */
    val key: String get() = "$green|$title|$subtitle"
}

/** 안내판 하나의 월드 위치. corners 는 (좌하, 우하, 우상, 좌상) 순서. */
data class SignPlacement(
    val spec: SignPanelSpec,
    val corners: Array<FloatArray>,
    val normal: FloatArray,
)

object SignCopy {

    /** m 단위 거리를 안내판 표기로: 1km 미만은 10m 단위, 그 위는 0.1km 단위. */
    fun distance(meters: Double): String {
        val m = meters.coerceAtLeast(0.0)
        return if (m < 1000.0) {
            "${((m / 10.0).roundToInt() * 10)}m"
        } else {
            val km = m / 1000.0
            val whole = km.toInt()
            val tenth = ((km - whole) * 10.0).roundToInt()
            if (tenth >= 10) "${whole + 1}km" else "$whole.${tenth}km"
        }
    }

    /**
     * [s] 지점의 안내판 문구. 앞쪽 6km 안에 표지가 없으면 출발·도착 이름으로
     * 남은 거리를 보여 준다. 안내판을 세울 수 없는 아주 짧은 코스는 null.
     */
    fun panelFor(track: Track, s: Double): SignPanelSpec? {
        if (track.length < 300.0) return null
        if (s < 120.0 || s > track.length - 120.0) return null
        val next = track.signAhead(s, maxAhead = 6000.0)
        val road = track.roadName.ifBlank { track.roadClass.label }
        if (next != null) {
            return SignPanelSpec(
                title = "▲ ${next.title}",
                subtitle = "$road · ${distance(next.s - s)} 남음",
                green = true,
            )
        }
        // 표지가 없으면 도착지까지 남은 거리를 보여 준다.
        // v0.9.0: 결승선은 트랙 끝 130m 앞이므로 남은 거리도 결승선 기준으로 적는다.
        val remaining = track.finishS - s
        return SignPanelSpec(
            title = "▲ ${track.toName}",
            subtitle = "$road · ${distance(remaining)} 남음",
            green = true,
        )
    }

    /** 노선·차로 안내용 이정표 문구(오른쪽 어깨에 세운다). */
    fun markerFor(track: Track, s: Double): SignPanelSpec? {
        if (track.length < 400.0) return null
        if (s < 150.0 || s > track.length - 150.0) return null
        val next = track.signAhead(s, maxAhead = 12000.0) ?: return null
        return SignPanelSpec(
            title = next.title,
            subtitle = "다음 목적지 · ${distance(next.s - s)}",
            green = false,
        )
    }

    /** 아틀라스 한 칸의 텍스트 레이아웃(테스트·그리기 공용). */
    fun lines(spec: SignPanelSpec): List<String> = listOf(spec.title, spec.subtitle)
}

/**
 * 안내판 그림을 한 장의 아틀라스에 모아 그린다.
 *
 * 안내판마다 텍스처를 만들면 8MB 이상 GPU 메모리를 쓰고 생성 비용도 크다.
 * 1024×1024 한 장에 512×128 칸 16개를 담고, 같은 문구는 한 칸을 함께 쓴다.
 */
object SignAtlasBuilder {

    const val CELL_W = 512
    const val CELL_H = 128
    const val PAGE = 1024
    private const val COLS = PAGE / CELL_W
    private const val ROWS = PAGE / CELL_H
    const val CELLS_PER_PAGE = COLS * ROWS

    /** 한 페이지의 그림과 칸 배치. uv 는 (u0, v0, u1, v1) = (좌, 위, 우, 아래). */
    class Page(val bitmap: Bitmap, val cells: Map<String, FloatArray>)

    fun build(specs: List<SignPanelSpec>): List<Page> {
        val unique = ArrayList<SignPanelSpec>()
        val seen = HashSet<String>()
        for (s in specs) {
            if (seen.add(s.key)) unique.add(s)
            if (unique.size >= CELLS_PER_PAGE * 4) break
        }
        if (unique.isEmpty()) return emptyList()
        val pages = ArrayList<Page>()
        var index = 0
        while (index < unique.size) {
            val bitmap = Bitmap.createBitmap(PAGE, PAGE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)
            val cells = HashMap<String, FloatArray>()
            for (slot in 0 until CELLS_PER_PAGE) {
                if (index >= unique.size) break
                val spec = unique[index++]
                val col = slot % COLS
                val row = slot / COLS
                val left = col * CELL_W
                val top = row * CELL_H
                drawCell(canvas, spec, left.toFloat(), top.toFloat())
                cells[spec.key] = floatArrayOf(
                    left.toFloat() / PAGE,
                    top.toFloat() / PAGE,
                    (left + CELL_W).toFloat() / PAGE,
                    (top + CELL_H).toFloat() / PAGE,
                )
            }
            pages.add(Page(bitmap, cells))
        }
        return pages
    }

    private fun drawCell(canvas: Canvas, spec: SignPanelSpec, left: Float, top: Float) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.color = if (spec.green) Color.rgb(9, 92, 46) else Color.rgb(16, 54, 112)
        canvas.drawRect(left, top, left + CELL_W, top + CELL_H, bg)

        val border = Paint(Paint.ANTI_ALIAS_FLAG)
        border.style = Paint.Style.STROKE
        border.strokeWidth = 5f
        border.color = Color.rgb(236, 244, 236)
        canvas.drawRect(left + 8f, top + 8f, left + CELL_W - 8f, top + CELL_H - 8f, border)

        val title = Paint(Paint.ANTI_ALIAS_FLAG)
        title.color = Color.WHITE
        title.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        title.textSize = 56f
        drawFitted(canvas, spec.title, left + 26f, CELL_W - 52f, top + 72f, title)

        val sub = Paint(Paint.ANTI_ALIAS_FLAG)
        sub.color = Color.rgb(214, 236, 216)
        sub.typeface = Typeface.DEFAULT
        sub.textSize = 30f
        drawFitted(canvas, spec.subtitle, left + 26f, CELL_W - 52f, top + 110f, sub)
    }

    private fun drawFitted(canvas: Canvas, text: String, x: Float, maxWidth: Float, baseline: Float, paint: Paint) {
        if (text.isBlank()) return
        val w = paint.measureText(text)
        val scale = if (w > maxWidth && w > 0f) (maxWidth / w).coerceIn(0.45f, 1f) else 1f
        val old = paint.textScaleX
        paint.textScaleX = scale
        canvas.drawText(text, x, baseline, paint)
        paint.textScaleX = old
    }
}
