package com.highwaydash.app.ui

import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.Spoiler

/**
 * v0.9.2: 내 차고 상단 차량 목록의 **입체(3/4) 썸네일** 기하.
 *
 * v0.9.1 까지는 위에서 내려다본 2D 평면 그림(탑뷰)이라 카드마다 "차를 위에서 본 사각형"만
 * 보였고, 차종(해치백·쿠페·SUV·머슬카)의 차이도 도색도 잘 읽히지 않았다. v0.9.2 부터는
 * **앞을 오른쪽으로 두고 비스듬히 본 3/4 시점**으로 그린다.
 *
 * 입체감을 만드는 네 가지:
 *  1. 원근 스큐([project]) — 먼 쪽(뒤)은 작게, 가까운 쪽(앞)은 크게. 차체가 화면 안에서 기울어 보인다.
 *  2. 지붕·보닛 위면([CarArt.topBand]) — 위에서 살짝 내려다본 밝은 띠가 차체에 두께를 준다.
 *  3. 측면 셰이딩 — 위(하이라이트) → 아래(그림자) 세로 그라데이션.
 *  4. 앞면(페이시아)·헤드라이트·그릴·휠(타이어+림)·바닥 그림자.
 *
 * 좌표는 모두 0~1 정규화 값이다(x: 뒤 0 → 앞 1, y: 위 0 → 아래 1). Compose 를 쓰지 않는
 * 순수 Kotlin 이라 차종별 실루엣을 JVM 단위 테스트로 고정한다.
 */
object CarArt3D {

    /** 정규화 좌표 한 점. */
    data class Pt(val x: Float, val y: Float)

    /** 바퀴 하나 — 중심과 반지름(정규화 y 기준). */
    data class Wheel(val cx: Float, val cy: Float, val r: Float)

    /** 그리는 순서대로 나열한 조각. */
    enum class Part {
        /** 지붕·보닛 위면(밝은 띠) */
        TOP_BAND,

        /** 측면 차체(본체) */
        SIDE,

        /** 옆 유리창 (앞·뒤 한 줄) */
        GLASS,

        /** 유리 위 반사광 */
        GLASS_SHINE,

        /** 앞면 페이시아 */
        FRONT,

        /** 헤드라이트 */
        HEADLIGHT,

        /** 그릴 */
        GRILLE,

        /** 뒤쪽 미등 */
        TAILLIGHT,

        /** 리어 윙 스포일러 */
        SPOILER,

        /** 데칼 스트라이프 */
        STRIPE,
    }

    data class Poly(val part: Part, val points: List<Pt>) {
        val bounds: FloatArray
            get() {
                var minX = Float.MAX_VALUE
                var minY = Float.MAX_VALUE
                var maxX = -Float.MAX_VALUE
                var maxY = -Float.MAX_VALUE
                for (p in points) {
                    if (p.x < minX) minX = p.x
                    if (p.y < minY) minY = p.y
                    if (p.x > maxX) maxX = p.x
                    if (p.y > maxY) maxY = p.y
                }
                return floatArrayOf(minX, minY, maxX, maxY)
            }
    }

    /** 차 한 대의 입체 그림 — 조각 목록 + 바퀴. */
    data class Art(val polys: List<Poly>, val wheels: List<Wheel>) {

        fun part(part: Part): Poly? = polys.firstOrNull { it.part == part }

        /** 차체(측면) 실루엣의 위 끝 — 차종별 높이 비교용. */
        val topY: Float get() = part(Part.SIDE)?.bounds?.get(1) ?: 1f

        /** 차체가 뻗은 앞 끝 — 차종별 길이 비교용. */
        val noseX: Float get() = part(Part.SIDE)?.bounds?.get(2) ?: 0f
    }

    // ------------------------------------------------------------------ 차종 프로파일

    /**
     * 차종별 측면 실루엣 값(원근 스큐 전, 정규화 좌표).
     *  - roofY: 지붕 높이(작을수록 높다)
     *  - roofFront/roofRear: 지붕 앞·뒤 위치
     *  - beltY: 벨트라인(유리 아래) 높이
     *  - nose/tail: 앞·뒤 끝 위치
     *  - bottomY: 차체 아래(록커) 높이
     *  - wheelR/wheelFront/wheelRear: 바퀴 반지름과 앞·뒤 위치
     *  - glassInset: 유리 안쪽 여백
     */
    private data class Profile(
        val roofY: Float,
        val roofFront: Float,
        val roofRear: Float,
        val beltY: Float,
        val nose: Float,
        val tail: Float,
        val bottomY: Float,
        val wheelR: Float,
        val wheelFront: Float,
        val wheelRear: Float,
        val glassInset: Float,
    )

    private val HATCH = Profile(
        roofY = 0.17f, roofFront = 0.58f, roofRear = 0.15f, beltY = 0.45f,
        nose = 0.94f, tail = 0.05f, bottomY = 0.72f,
        wheelR = 0.215f, wheelFront = 0.720f, wheelRear = 0.240f, glassInset = 0.030f,
    )

    private val COUPE = Profile(
        roofY = 0.21f, roofFront = 0.55f, roofRear = 0.24f, beltY = 0.45f,
        nose = 0.97f, tail = 0.04f, bottomY = 0.74f,
        wheelR = 0.200f, wheelFront = 0.750f, wheelRear = 0.250f, glassInset = 0.028f,
    )

    private val SUV = Profile(
        roofY = 0.12f, roofFront = 0.60f, roofRear = 0.13f, beltY = 0.42f,
        nose = 0.92f, tail = 0.06f, bottomY = 0.68f,
        wheelR = 0.235f, wheelFront = 0.720f, wheelRear = 0.220f, glassInset = 0.032f,
    )

    private val MUSCLE = Profile(
        roofY = 0.18f, roofFront = 0.56f, roofRear = 0.30f, beltY = 0.46f,
        nose = 0.98f, tail = 0.03f, bottomY = 0.75f,
        wheelR = 0.225f, wheelFront = 0.760f, wheelRear = 0.260f, glassInset = 0.026f,
    )

    // ---- v0.9.4 신규 5종: 같은 3/4 시점에서도 한눈에 구분되는 실루엣

    /** 슈퍼카: 아주 낮은 지붕이 뒤로 밀린 미드십 실루엣 + 긴 앞코. */
    private val SUPER = Profile(
        roofY = 0.25f, roofFront = 0.50f, roofRear = 0.34f, beltY = 0.48f,
        nose = 1.00f, tail = 0.02f, bottomY = 0.77f,
        wheelR = 0.218f, wheelFront = 0.780f, wheelRear = 0.250f, glassInset = 0.022f,
    )

    /** 오프로드 4x4/픽업: 높은 지붕과 큰 바퀴, 짧은 캐빈 뒤로 적재함이 남는다. */
    private val OFFROAD = Profile(
        roofY = 0.10f, roofFront = 0.58f, roofRear = 0.28f, beltY = 0.40f,
        nose = 0.93f, tail = 0.04f, bottomY = 0.66f,
        wheelR = 0.255f, wheelFront = 0.735f, wheelRear = 0.215f, glassInset = 0.034f,
    )

    /** 빈티지 쿠페: 둥글고 높은 캐빈, 짧은 앞코의 클래식 비율. */
    private val CLASSIC = Profile(
        roofY = 0.15f, roofFront = 0.52f, roofRear = 0.32f, beltY = 0.44f,
        nose = 0.95f, tail = 0.05f, bottomY = 0.74f,
        wheelR = 0.205f, wheelFront = 0.735f, wheelRear = 0.245f, glassInset = 0.030f,
    )

    /** 전기 GT: 완만한 패스트백 지붕과 긴 보닛, 짧은 오버행. */
    private val EV_GT = Profile(
        roofY = 0.20f, roofFront = 0.54f, roofRear = 0.24f, beltY = 0.45f,
        nose = 0.98f, tail = 0.03f, bottomY = 0.76f,
        wheelR = 0.205f, wheelFront = 0.765f, wheelRear = 0.245f, glassInset = 0.024f,
    )

    /** 트랙 레이서: 껍질만 남긴 듯 앞뒤로 길게 뻗은 낮은 차체 + 큰 바퀴. */
    private val RACER = Profile(
        roofY = 0.32f, roofFront = 0.60f, roofRear = 0.40f, beltY = 0.52f,
        nose = 1.00f, tail = 0.015f, bottomY = 0.80f,
        wheelR = 0.250f, wheelFront = 0.800f, wheelRear = 0.225f, glassInset = 0.016f,
    )

    private fun profile(style: BodyStyle): Profile = when (style) {
        BodyStyle.HATCH -> HATCH
        BodyStyle.COUPE -> COUPE
        BodyStyle.SUV -> SUV
        BodyStyle.MUSCLE -> MUSCLE
        BodyStyle.SUPER -> SUPER
        BodyStyle.OFFROAD -> OFFROAD
        BodyStyle.CLASSIC -> CLASSIC
        BodyStyle.EV_GT -> EV_GT
        BodyStyle.RACER -> RACER
    }

    // ------------------------------------------------------------------ 원근

    /**
     * 뒤(0)를 16% 작게, 앞(1)을 100% 로 키우고 뒤를 살짝 위로 올린다.
     * 이 한 번의 변환이 "비스듬히 본" 느낌의 뼈대다.
     */
    fun project(p: Pt): Pt {
        val t = p.x.coerceIn(0f, 1f)
        val scale = 0.84f + 0.16f * t
        val cy = 0.56f
        val y = cy + (p.y - cy) * scale - (1f - t) * 0.030f
        val x = 0.035f + p.x * 0.925f
        return Pt(x, y)
    }

    private fun poly(part: Part, vararg pts: Pt): Poly = Poly(part, pts.map { project(it) })

    // ------------------------------------------------------------------ 만들기

    /** 차 한 대의 입체 그림. 스포일러·데칼은 고른 외관에 따라 덧붙는다. */
    fun of(
        style: BodyStyle,
        spoiler: Spoiler = Spoiler.NONE,
        decal: Decal = Decal.NONE,
    ): Art {
        val p = profile(style)
        val out = ArrayList<Poly>(12)

        // ---- ① 지붕·보닛 위면: 위쪽 테두리를 살짝 띄운 밝은 띠
        val ridge = listOf(
            Pt(p.tail, p.beltY - 0.02f),
            Pt(p.roofRear - 0.07f, p.beltY - 0.02f),
            Pt(p.roofRear, p.roofY),
            Pt(p.roofFront, p.roofY),
            Pt(p.roofFront + 0.07f, p.beltY - 0.055f),
            Pt(p.nose - 0.035f, p.beltY - 0.035f),
            Pt(p.nose + 0.005f, p.beltY + 0.03f),
        )
        val lifted = ridge.map { Pt(it.x + 0.010f, it.y - 0.062f) }
        out.add(poly(Part.TOP_BAND, *(lifted + ridge.asReversed()).toTypedArray()))

        // ---- ② 측면 차체
        out.add(
            poly(
                Part.SIDE,
                Pt(p.tail, p.beltY - 0.02f),
                Pt(p.tail + 0.010f, p.bottomY + 0.02f),
                Pt(p.tail + 0.120f, p.bottomY + 0.05f),
                Pt(p.nose - 0.100f, p.bottomY + 0.05f),
                Pt(p.nose - 0.008f, p.bottomY + 0.02f),
                Pt(p.nose + 0.008f, p.beltY + 0.04f),
                Pt(p.nose - 0.040f, p.beltY - 0.040f),
                Pt(p.roofFront + 0.070f, p.beltY - 0.060f),
                Pt(p.roofFront, p.roofY),
                Pt(p.roofRear, p.roofY),
                Pt(p.roofRear - 0.070f, p.beltY - 0.020f),
            )
        )

        // ---- ③ 옆 유리창: 지붕 아래 한 줄(앞·뒤를 B 필러로 나눈다)
        val glassTop = p.roofY + p.glassInset
        val glassBottom = p.beltY - 0.070f
        out.add(
            poly(
                Part.GLASS,
                Pt(p.roofRear + 0.030f, glassTop),
                Pt(p.roofFront - 0.020f, glassTop),
                Pt(p.roofFront - 0.010f, glassTop + 0.004f),
                Pt(p.roofFront + 0.055f, glassBottom),
                Pt(p.roofRear - 0.050f, glassBottom - 0.010f),
            )
        )
        // 반사광 — 유리 앞쪽을 비스듬히 가로지르는 밝은 조각
        out.add(
            poly(
                Part.GLASS_SHINE,
                Pt(p.roofFront - 0.130f, glassTop + 0.010f),
                Pt(p.roofFront - 0.075f, glassTop + 0.010f),
                Pt(p.roofFront - 0.020f, glassBottom - 0.008f),
                Pt(p.roofFront - 0.075f, glassBottom - 0.008f),
            )
        )

        // ---- ④ 앞면(페이시아) · 헤드라이트 · 그릴
        out.add(
            poly(
                Part.FRONT,
                Pt(p.nose - 0.040f, p.beltY - 0.040f),
                Pt(p.nose + 0.008f, p.beltY + 0.040f),
                Pt(p.nose - 0.008f, p.bottomY + 0.02f),
                Pt(p.nose - 0.075f, p.bottomY + 0.04f),
            )
        )
        out.add(
            poly(
                Part.HEADLIGHT,
                Pt(p.nose - 0.095f, p.beltY - 0.010f),
                Pt(p.nose - 0.005f, p.beltY + 0.002f),
                Pt(p.nose - 0.012f, p.beltY + 0.030f),
                Pt(p.nose - 0.100f, p.beltY + 0.020f),
            )
        )
        out.add(
            poly(
                Part.GRILLE,
                Pt(p.nose - 0.090f, p.beltY + 0.060f),
                Pt(p.nose - 0.010f, p.beltY + 0.045f),
                Pt(p.nose - 0.020f, p.beltY + 0.085f),
                Pt(p.nose - 0.095f, p.beltY + 0.095f),
            )
        )

        // ---- ⑤ 뒤 미등
        out.add(
            poly(
                Part.TAILLIGHT,
                Pt(p.tail + 0.004f, p.beltY + 0.020f),
                Pt(p.tail + 0.055f, p.beltY + 0.014f),
                Pt(p.tail + 0.058f, p.beltY + 0.048f),
                Pt(p.tail + 0.006f, p.beltY + 0.054f),
            )
        )

        // ---- ⑥ 데칼 스트라이프
        if (decal != Decal.NONE) {
            val t0 = if (decal == Decal.CHECKER) 0.018f else 0.026f
            out.add(
                poly(
                    Part.STRIPE,
                    Pt(p.tail + 0.045f, p.beltY + 0.055f),
                    Pt(p.nose - 0.060f, p.beltY + 0.010f),
                    Pt(p.nose - 0.060f, p.beltY + 0.010f + t0),
                    Pt(p.tail + 0.045f, p.beltY + 0.055f + t0),
                )
            )
        }

        // ---- ⑦ 리어 윙 스포일러
        if (spoiler != Spoiler.NONE) {
            val lift = if (spoiler == Spoiler.GT_WING) 0.075f else 0.030f
            val reach = if (spoiler == Spoiler.GT_WING) 0.115f else 0.075f
            out.add(
                poly(
                    Part.SPOILER,
                    Pt(p.tail + 0.010f, p.beltY - 0.055f),
                    Pt(p.tail + reach, p.beltY - 0.070f),
                    Pt(p.tail + reach - 0.010f, p.beltY - 0.070f - lift),
                    Pt(p.tail + 0.006f, p.beltY - 0.055f - lift),
                )
            )
        }

        // ---- 바퀴 (뒤는 작고 앞은 크다 — 원근). 차체 위에 그려 바퀴집이 파인 것처럼 보인다.
        val groundY = 0.970f
        val wheels = listOf(
            Wheel(p.wheelRear, groundY - p.wheelR, p.wheelR * 0.94f),
            Wheel(p.wheelFront, groundY - p.wheelR, p.wheelR),
        ).map { w ->
            val c = project(Pt(w.cx, w.cy))
            Wheel(c.x, c.y, w.r * 0.92f)
        }

        return Art(out, wheels)
    }
}
