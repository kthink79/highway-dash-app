package com.highwaydash.app.gl

import com.highwaydash.app.route.SceneryHash
import com.highwaydash.app.route.SceneryKind
import com.highwaydash.app.route.SceneryProfile
import com.highwaydash.app.route.Track
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 정적 장면(도로·차선·가드레일·표지판·주변 경치)을 GL 메시로 만든다.
 *
 * 월드 좌표: x = 트랙 x(동), z = 트랙 y(북), y = 높이. 차량·카메라도 같은 좌표계를 쓴다.
 * 노면 폭·차선 배치는 모두 [Track.halfWidthAt]/[Track.lanesAt]을 쓰므로, 차선이
 * 넓어지고 좁아지는 구간이 메시에 그대로 반영된다.
 */
object SceneBuilder {

    private const val ROAD_STEP = 4.0

    // 색(선형 RGB 근사)
    private val ASPHALT = floatArrayOf(0.062f, 0.070f, 0.086f)
    private val SHOULDER = floatArrayOf(0.115f, 0.120f, 0.132f)
    private val CURB = floatArrayOf(0.32f, 0.33f, 0.35f)
    private val LINE_WHITE = floatArrayOf(0.92f, 0.93f, 0.88f)
    private val LINE_YELLOW = floatArrayOf(0.95f, 0.76f, 0.16f)
    private val RAIL = floatArrayOf(0.52f, 0.55f, 0.60f)
    private val CONCRETE = floatArrayOf(0.30f, 0.31f, 0.33f)
    private val BUILDING = floatArrayOf(0.14f, 0.16f, 0.21f)
    private val BUILDING_FAR = floatArrayOf(0.10f, 0.12f, 0.17f)
    private val TREE = floatArrayOf(0.075f, 0.17f, 0.10f)
    private val TREE_DARK = floatArrayOf(0.05f, 0.12f, 0.075f)
    private val TRUNK = floatArrayOf(0.16f, 0.12f, 0.09f)
    private val MOUNTAIN = floatArrayOf(0.055f, 0.075f, 0.105f)
    private val WATER = floatArrayOf(0.035f, 0.075f, 0.115f)
    private val STEEL = floatArrayOf(0.62f, 0.66f, 0.72f)
    private val SIGN_YELLOW = floatArrayOf(1.0f, 0.82f, 0.10f)
    private val LAMP_POLE = floatArrayOf(0.30f, 0.32f, 0.35f)
    private val LAMP_HOUSING = floatArrayOf(0.13f, 0.14f, 0.16f)

    class Scene(
        val road: GlMesh,
        val scenery: GlMesh,
        val glows: GlowMesh,
    ) {
        /** 정적 메시를 GPU 버퍼로 올린다. upload() 를 건너뛰면 vbo 가 0 이라 아무것도 그려지지 않는다. */
        fun upload() {
            road.upload()
            scenery.upload()
            glows.upload()
        }

        fun release() {
            road.release()
            scenery.release()
            glows.release()
        }
    }

    fun build(track: Track, scenery: SceneryProfile): Scene {
        val road = MeshBuilder(220_000)
        val props = MeshBuilder(400_000)
        val glows = GlowBuilder(20_000)

        buildRoad(track, road)
        buildMarkings(track, road)
        buildGuardrails(track, road)
        buildLaneSigns(track, road)
        buildScenery(track, scenery, props, glows)
        buildTunnels(track, scenery, props)
        buildStartFinish(track, road)

        return Scene(
            road = GlMesh(road.build()),
            scenery = GlMesh(props.build()),
            glows = GlowMesh(glows.build()),
        )
    }

    // ---------------------------------------------------------------- 좌표

    /**
     * (s, lateral, 높이) -> 월드 좌표. lateral + = 진행 방향 오른쪽.
     *
     * 좌표 규약(그리고 화면 오른쪽과의 관계)은 [ViewRig] 한 곳에만 적혀 있다. 도로·차선·
     * 가드레일·가로등·표지판·경치가 모두 이 함수를 거치므로, 플레이어·교통 차량·아이템과
     * 같은 월드에 놓인다.
     */
    fun world(track: Track, s: Double, lateral: Double, y: Float = 0f): FloatArray {
        val p = track.poseAt(s)
        return floatArrayOf(
            ViewRig.worldX(p, lateral).toFloat(),
            y,
            ViewRig.worldZ(p, lateral).toFloat(),
        )
    }

    /** 지점 s 에서 진행 방향 오른쪽 단위 벡터. */
    fun right(track: Track, s: Double): FloatArray {
        val h = track.poseAt(s).heading
        return floatArrayOf(ViewRig.rightX(h).toFloat(), 0f, ViewRig.rightZ(h).toFloat())
    }

    /** 지점 s 에서 진행 방향 단위 벡터. */
    fun forward(track: Track, s: Double): FloatArray {
        val h = track.poseAt(s).heading
        return floatArrayOf(ViewRig.forwardX(h).toFloat(), 0f, ViewRig.forwardZ(h).toFloat())
    }

    // ---------------------------------------------------------------- 노면

    private fun buildRoad(track: Track, b: MeshBuilder) {
        val len = track.length
        var s = 0.0
        while (s < len) {
            val s2 = (s + ROAD_STEP).coerceAtMost(len)
            val h1 = track.halfWidthAt(s)
            val h2 = track.halfWidthAt(s2)
            // 횡단 5열: 바깥어깨·차도끝·중앙·차도끝·바깥어깨 (가운데가 살짝 높은 크라운)
            val lat1 = doubleArrayOf(-h1 - 1.05, -h1, -h1 / 2, 0.0, h1 / 2, h1, h1 + 1.05)
            val lat2 = doubleArrayOf(-h2 - 1.05, -h2, -h2 / 2, 0.0, h2 / 2, h2, h2 + 1.05)
            for (i in 0 until 6) {
                val isShoulder = i == 0 || i == 5
                val isEdgeCol = i == 1 || i == 5
                val color = if (isShoulder || isEdgeCol) SHOULDER else ASPHALT
                val flag = if (isShoulder) GlFormat.FLAG_MATTE else GlFormat.FLAG_ASPHALT
                val y1 = crown(lat1[i], h1)
                val y2 = crown(lat2[i], h2)
                val p0 = world(track, s, lat1[i], y1)
                val p1 = world(track, s, lat1[i + 1], y1)
                val p2 = world(track, s2, lat2[i + 1], y2)
                val p3 = world(track, s2, lat2[i], y2)
                b.quad(p0, p3, p2, p1, 0f, 1f, 0f, color[0], color[1], color[2], flag)
            }
            s = s2
        }
    }

    private fun crown(lat: Double, half: Double): Float {
        val t = if (half < 0.1) 0.0 else (lat / half).coerceIn(-1.0, 1.0)
        return (0.09 * (1.0 - t * t) + 0.01).toFloat()
    }

    /** 노면 높이 + 살짝 위. 차선·화살표가 도로 크라운에 묻히지 않게 한다. */
    private fun paintY(track: Track, s: Double, lat: Double, lift: Float = 0.028f): Float {
        val half = track.halfWidthAt(s)
        return crown(lat, half) + lift
    }

    // ---------------------------------------------------------------- 차선

    private fun buildMarkings(track: Track, b: MeshBuilder) {
        val len = track.length
        var s = 0.0
        while (s < len) {
            val s2 = (s + ROAD_STEP).coerceAtMost(len)
            val h1 = track.halfWidthAt(s)
            val h2 = track.halfWidthAt(s2)
            val lanes1 = track.lanesAt(s)
            val lanes2 = track.lanesAt(s2)
            val dashOn = (s % 9.0) < 3.4
            // 차선 경계 점선(흰색)
            if (dashOn) {
                val n1 = kotlin.math.ceil(lanes1).toInt()
                val n2 = kotlin.math.ceil(lanes2).toInt()
                val count = maxOf(n1, n2) - 1
                for (i in 1..count) {
                    val off1 = -h1 + track.laneWidthM * i
                    val off2 = -h2 + track.laneWidthM * i
                    if (off1 > h1 - 0.35 || off2 > h2 - 0.35) continue
                    addStripe(track, b, s, s2, off1, off2, 0.075, LINE_WHITE, 0.03f)
                }
            }
            // 가장자리 실선
            addStripe(track, b, s, s2, -h1 + 0.28, -h2 + 0.28, 0.085, LINE_WHITE, 0.028f)
            addStripe(track, b, s, s2, h1 - 0.28, h2 - 0.28, 0.085, LINE_WHITE, 0.028f)
            // 중앙 구분선(같은 방향 6차로 도로라 흰색 이중선으로 긋는다)
            addStripe(track, b, s, s2, -0.16, -0.16, 0.055, LINE_WHITE, 0.03f)
            addStripe(track, b, s, s2, 0.16, 0.16, 0.055, LINE_WHITE, 0.03f)
            s = s2
        }

        // 합류 화살표: 차선이 줄어드는 구간에서 사라지는 차로에 그린다.
        for (t in track.laneProfile.transitions) {
            if (!t.narrows) continue
            val arrowAt = (t.s - t.taperM).coerceAtLeast(0.0)
            val laneIdx = kotlin.math.floor(t.fromLanes).toInt() - 1
            addMergeArrow(track, b, arrowAt, laneIdx)
            addMergeArrow(track, b, arrowAt + 22.0, laneIdx)
        }
    }

    private fun addStripe(
        track: Track,
        b: MeshBuilder,
        s1: Double,
        s2: Double,
        off1: Double,
        off2: Double,
        width: Double,
        color: FloatArray,
        y: Float,
    ) {
        val half1 = track.halfWidthAt(s1)
        val half2 = track.halfWidthAt(s2)
        if (kotlin.math.abs(off1) > half1 - 0.05 && kotlin.math.abs(off2) > half2 - 0.05) return
        val p0 = world(track, s1, off1 - width, y)
        val p1 = world(track, s1, off1 + width, y)
        val p2 = world(track, s2, off2 + width, y)
        val p3 = world(track, s2, off2 - width, y)
        b.quad(p0, p3, p2, p1, 0f, 1f, 0f, color[0], color[1], color[2], GlFormat.FLAG_EMISSIVE)
    }

    /** 노면 합류 화살표(차로가 사라지는 방향으로 꺾이는 셰브론). */
    private fun addMergeArrow(track: Track, b: MeshBuilder, s: Double, laneIdx: Int) {
        if (laneIdx < 0) return
        val half = track.halfWidthAt(s)
        val laneCenter = -half + track.laneWidthM * (laneIdx + 0.5)
        val shaftStart = s
        val shaftEnd = s + 9.0
        addStripe(track, b, shaftStart, shaftEnd, laneCenter, laneCenter, 0.16, LINE_WHITE, 0.03f)
        // 화살촉: 왼쪽으로 꺾이는 두 개의 짧은 선
        val yc = paintY(track, shaftEnd, laneCenter, 0.03f)
        val tip = world(track, shaftEnd, laneCenter, yc)
        val l1 = world(track, shaftEnd - 4.0, laneCenter - 1.1, yc)
        val l2 = world(track, shaftEnd - 5.6, laneCenter - 0.85, yc)
        val l3 = world(track, shaftEnd - 3.9, laneCenter - 0.55, yc)
        b.quad(tip, l2, l1, l3, 0f, 1f, 0f, LINE_WHITE[0], LINE_WHITE[1], LINE_WHITE[2], GlFormat.FLAG_EMISSIVE)
        val r1 = world(track, shaftEnd - 4.0, laneCenter + 1.1, yc)
        val r2 = world(track, shaftEnd - 5.6, laneCenter + 0.85, yc)
        val r3 = world(track, shaftEnd - 3.9, laneCenter + 0.55, yc)
        b.quad(tip, r3, r1, r2, 0f, 1f, 0f, LINE_WHITE[0], LINE_WHITE[1], LINE_WHITE[2], GlFormat.FLAG_EMISSIVE)
    }

    // ---------------------------------------------------------------- 가드레일

    private fun buildGuardrails(track: Track, b: MeshBuilder) {
        val len = track.length
        var s = 0.0
        while (s < len) {
            val s2 = (s + 4.0).coerceAtMost(len)
            val half1 = track.halfWidthAt(s) + 1.15
            val half2 = track.halfWidthAt(s2) + 1.15
            for (side in intArrayOf(-1, 1)) {
                // 빔(위아래 두 줄)
                addRailBeam(track, b, s, s2, side * half1, side * half2, 0.82f, 0.66f)
                addRailBeam(track, b, s, s2, side * half1, side * half2, 0.58f, 0.42f)
            }
            s = s2
        }
        // 기둥
        var ps = 0.0
        while (ps < len) {
            val half = track.halfWidthAt(ps) + 1.15
            for (side in intArrayOf(-1, 1)) {
                val p = world(track, ps, side * half, 0.32f)
                b.box(p[0], p[1], p[2], 0.12f, 0.64f, 0.12f, RAIL[0], RAIL[1], RAIL[2])
            }
            ps += 12.0
        }
    }

    private fun addRailBeam(
        track: Track,
        b: MeshBuilder,
        s1: Double,
        s2: Double,
        off1: Double,
        off2: Double,
        y: Float,
        h: Float,
    ) {
        val a = world(track, s1, off1, y)
        val c = world(track, s2, off2, y)
        val a2 = world(track, s1, off1, y + h)
        val c2 = world(track, s2, off2, y + h)
        val r1 = right(track, s1)
        val nx = -r1[0] * (if (off1 > 0) 1f else -1f)
        val nz = -r1[2] * (if (off1 > 0) 1f else -1f)
        b.quad(a, c, c2, a2, nx, 0f, nz, RAIL[0], RAIL[1], RAIL[2], GlFormat.FLAG_MATTE)
    }

    // ---------------------------------------------------------------- 표지판

    private fun buildLaneSigns(track: Track, b: MeshBuilder) {
        for (t in track.laneProfile.transitions) {
            val s = t.signAtS
            val half = track.halfWidthAt(s)
            val side = if (t.narrows) 1.0 else -1.0
            val base = world(track, s, side * (half + 2.8), 0f)
            // 기둥
            b.box(base[0], 1.55f, base[2], 0.12f, 3.1f, 0.12f, STEEL[0], STEEL[1], STEEL[2])
            // 다이아몬드 표지판(노란색) — 수직 사각형 두 개를 45도로 세운 형태
            val cx = base[0]
            val cy = 3.1f
            val cz = base[2]
            val s1 = 0.78f
            val pts = arrayOf(
                floatArrayOf(cx, cy + s1, cz),
                floatArrayOf(cx + s1 * 0.7f, cy, cz),
                floatArrayOf(cx, cy - s1, cz),
                floatArrayOf(cx - s1 * 0.7f, cy, cz),
            )
            // 앞뒤 양면
            for (dir in intArrayOf(-1, 1)) {
                val zoff = dir * 0.03f
                val fwd = forward(track, s)
                val ox = fwd[0] * zoff
                val oz = fwd[2] * zoff
                val q = pts.map { floatArrayOf(it[0] + ox, it[1], it[2] + oz) }.toTypedArray()
                val nx = fwd[0] * dir
                val nz = fwd[2] * dir
                b.quad(q[0], q[1], q[2], q[3], nx, 0f, nz, SIGN_YELLOW[0], SIGN_YELLOW[1], SIGN_YELLOW[2], GlFormat.FLAG_EMISSIVE)
                // 검은 셰브론 3개(합류 표시)
                for (k in 0..2) {
                    val yy = cy + 0.42f - k * 0.42f
                    val w = 0.40f
                    val hh = 0.12f
                    val zz = oz + dir * 0.01f
                    b.triangle(
                        cx - w + ox, yy + hh, cz + zz,
                        cx + ox, yy - hh, cz + zz,
                        cx + w + ox, yy + hh, cz + zz,
                        nx, 0f, nz, 0.03f, 0.03f, 0.03f, GlFormat.FLAG_MATTE,
                    )
                }
            }
        }
    }

    private fun buildStartFinish(track: Track, b: MeshBuilder) {
        // 출발/결승 체커 라인
        for (lineS in listOf(0.0, track.length - 1.2)) {
            val half = track.halfWidthAt(lineS)
            val cells = 14
            val w = (half * 2) / cells
            for (i in 0 until cells) {
                val lat = -half + w * (i + 0.5)
                val color = if ((i / 2) % 2 == 0) LINE_WHITE else floatArrayOf(0.05f, 0.05f, 0.06f)
                addStripe(track, b, lineS, lineS + 1.2, lat, lat, w * 0.5, color, 0.032f)
            }
        }
    }

    // ---------------------------------------------------------------- 경치

    private fun buildScenery(
        track: Track,
        scenery: SceneryProfile,
        b: MeshBuilder,
        glows: GlowBuilder,
    ) {
        val len = track.length
        // 구간별 지형에 따라 오브젝트를 배치한다.
        for (zone in scenery.zones) {
            when (zone.kind) {
                SceneryKind.CITY_CORE, SceneryKind.CITY_EDGE, SceneryKind.INDUSTRIAL ->
                    buildCity(track, zone.fromS, zone.toS, zone.seed, zone.kind, b, glows)
                SceneryKind.FOREST -> buildForest(track, zone.fromS, zone.toS, zone.seed, b)
                SceneryKind.MOUNTAIN -> {
                    buildForest(track, zone.fromS, zone.toS, zone.seed, b)
                    buildRidge(track, zone.fromS, zone.toS, zone.seed, 420.0, b)
                }
                SceneryKind.PLAIN -> buildPlain(track, zone.fromS, zone.toS, zone.seed, b)
                SceneryKind.RIVER, SceneryKind.COAST ->
                    buildWater(track, zone.fromS, zone.toS, zone.waterSide, b)
                SceneryKind.BRIDGE -> {
                    buildWater(track, zone.fromS, zone.toS, 2, b)
                    buildBridge(track, zone.fromS, zone.toS, zone.seed, b, glows)
                }
            }
        }
        // 가로등(모든 구간 공통, 60m 간격) — 기둥 + 곡선 암 + 램프 하우징
        var s = 20.0
        while (s < len) {
            val half = track.halfWidthAt(s)
            val base = world(track, s, half + 2.4, 0f)
            buildStreetLamp(b, track, s, base[0], base[2], half, glows)
            s += 60.0
        }
        // 방음벽
        for (span in scenery.barriers) {
            var bs = span.fromS
            while (bs < span.toS) {
                val half = track.halfWidthAt(bs) + 1.7
                for (side in intArrayOf(-1, 1)) {
                    val p = world(track, bs, side * half, 2.0f)
                    b.box(p[0], 2.0f, p[2], 0.14f, 4.0f, 7.6f, 0.16f, 0.19f, 0.23f)
                }
                bs += 8.0
            }
        }
    }

    private fun buildCity(
        track: Track,
        from: Double,
        to: Double,
        seed: Int,
        kind: SceneryKind,
        b: MeshBuilder,
        glows: GlowBuilder,
    ) {
        var s = from + 15.0
        var idx = 0
        while (s < to) {
            for (side in intArrayOf(-1, 1)) {
                val r = SceneryHash.unit(seed + idx * 7, side + 2)
                val r2 = SceneryHash.unit(seed + idx * 11, 5)
                val dist = if (kind == SceneryKind.CITY_CORE) 28.0 + r * 95.0 else 45.0 + r * 130.0
                val height = when (kind) {
                    SceneryKind.CITY_CORE -> 22.0 + r2 * 78.0
                    SceneryKind.INDUSTRIAL -> 8.0 + r2 * 26.0
                    else -> 12.0 + r2 * 34.0
                }
                if (r2 < 0.12) continue
                val half = track.halfWidthAt(s)
                val lat = side * (half + 8.0 + dist)
                val p = world(track, s, lat, 0f)
                val w = 12.0 + r2 * 22.0
                val d = 12.0 + r * 18.0
                b.box(p[0], (height / 2).toFloat(), p[2], w.toFloat(), height.toFloat(), d.toFloat(), BUILDING[0], BUILDING[1], BUILDING[2], GlFormat.FLAG_BUILDING)
                // 옥상 항공등
                if (height > 55.0) {
                    b.box(p[0], height.toFloat() + 1.2f, p[2], 0.5f, 1.2f, 0.5f, 1.0f, 0.15f, 0.12f, GlFormat.FLAG_EMISSIVE)
                    glowCross(glows, p[0], height.toFloat() + 1.6f, p[2], 1.5f, 1.0f, 0.16f, 0.12f, 0.20f)
                }
                // 네온 간판(도심 근접 건물)
                if (kind == SceneryKind.CITY_CORE && r > 0.55 && height > 24.0) {
                    val sy = (10.0 + r * 16.0).toFloat()
                    val faceLat = lat - side * (w / 2 + 0.4)
                    val sp = world(track, s, faceLat, sy)
                    val f = forward(track, s)
                    val halfW = 2.4f
                    val halfH = 1.1f
                    val c0 = floatArrayOf(sp[0] - f[0] * halfW, sy - halfH, sp[2] - f[2] * halfW)
                    val c1 = floatArrayOf(sp[0] + f[0] * halfW, sy - halfH, sp[2] + f[2] * halfW)
                    val c2 = floatArrayOf(sp[0] + f[0] * halfW, sy + halfH, sp[2] + f[2] * halfW)
                    val c3 = floatArrayOf(sp[0] - f[0] * halfW, sy + halfH, sp[2] - f[2] * halfW)
                    val hue = SceneryHash.unit(seed + idx * 3, 9)
                    val cr = if (hue < 0.33) 1.0f else 0.25f
                    val cg = if (hue in 0.33..0.66) 1.0f else 0.35f
                    val cb = if (hue > 0.66) 1.0f else 0.85f
                    val n = right(track, s)
                    b.quad(c0, c1, c2, c3, -n[0] * side, 0f, -n[2] * side, cr, cg, cb, GlFormat.FLAG_EMISSIVE)
                    glowCross(glows, sp[0], sp[1], sp[2], 2.4f, cr, cg, cb * 0.8f, 0.18f)
                }
            }
            s += if (kind == SceneryKind.CITY_CORE) 46.0 else 70.0
            idx++
        }
        // 육교 아치: 1100m 간격
        var os = from + 600.0
        while (os < to) {
            val half = track.halfWidthAt(os) + 6.0
            val c = world(track, os, 0.0, 7.4f)
            val r = right(track, os)
            val span = (half * 2).toFloat()
            b.box(c[0], 7.4f, c[2], r[0] * span, 1.1f, r[2] * span, CONCRETE[0], CONCRETE[1], CONCRETE[2])
            for (side in intArrayOf(-1, 1)) {
                val p = world(track, os, side * (half + 1.5), 3.4f)
                b.box(p[0], 3.4f, p[2], 1.1f, 6.8f, 1.1f, CONCRETE[0], CONCRETE[1], CONCRETE[2])
            }
            os += 1100.0
        }
    }

    private fun buildForest(track: Track, from: Double, to: Double, seed: Int, b: MeshBuilder) {
        var s = from
        var i = 0
        while (s < to) {
            for (side in intArrayOf(-1, 1)) {
                val r = SceneryHash.unit(seed + i * 5, side + 7)
                if (r < 0.25) continue
                val lat = side * (track.halfWidthAt(s) + 6.0 + r * 46.0)
                val p = world(track, s, lat, 0f)
                val h = (5.0 + r * 7.0).toFloat()
                val color = if (i % 2 == 0) TREE else TREE_DARK
                buildTree(b, p[0], p[2], h, (1.4 + r * 1.5).toFloat(), color)
            }
            s += 17.0
            i++
        }
    }

    private fun buildPlain(track: Track, from: Double, to: Double, seed: Int, b: MeshBuilder) {
        // 평야: 낮은 풀밭 경계와 드문 나무
        var s = from
        var i = 0
        while (s < to) {
            if (i % 3 == 0) {
                for (side in intArrayOf(-1, 1)) {
                    val r = SceneryHash.unit(seed + i * 3, side + 11)
                    val lat = side * (track.halfWidthAt(s) + 20.0 + r * 90.0)
                    val p = world(track, s, lat, 0f)
                    if (r > 0.55) {
                        val h = (4.5 + r * 4.5).toFloat()
                        buildTree(b, p[0], p[2], h, 1.9f, TREE)
                    } else {
                        b.box(p[0], 0.35f, p[2], 6.0f, 0.7f, 6.0f, 0.20f, 0.19f, 0.12f)
                    }
                }
            }
            s += 30.0
            i++
        }
    }

    private fun buildWater(track: Track, from: Double, to: Double, waterSide: Int, b: MeshBuilder) {
        if (waterSide == 0) return
        val sides = if (waterSide == 2) intArrayOf(-1, 1) else intArrayOf(waterSide)
        for (side in sides) {
            var s = from
            while (s < to) {
                val s2 = (s + 90.0).coerceAtMost(to)
                val h1 = track.halfWidthAt(s) + 6.0
                val h2 = track.halfWidthAt(s2) + 6.0
                val p0 = world(track, s, side * h1, -2.6f)
                val p1 = world(track, s, side * (h1 + 520.0), -2.6f)
                val p2 = world(track, s2, side * (h2 + 520.0), -2.6f)
                val p3 = world(track, s2, side * h2, -2.6f)
                b.quad(p0, p3, p2, p1, 0f, 1f, 0f, WATER[0], WATER[1], WATER[2], GlFormat.FLAG_WATER)
                s = s2
            }
        }
    }

    private fun buildBridge(
        track: Track,
        from: Double,
        to: Double,
        seed: Int,
        b: MeshBuilder,
        glows: GlowBuilder,
    ) {
        var s = from + 40.0
        while (s < to) {
            val half = track.halfWidthAt(s)
            for (side in intArrayOf(-1, 1)) {
                val p = world(track, s, side * (half + 5.0), 0f)
                // 사장교 주탑
                b.box(p[0], 18f, p[2], 1.6f, 36f, 1.6f, CONCRETE[0], CONCRETE[1], CONCRETE[2])
                b.box(p[0], 35.5f, p[2], 3.2f, 1.0f, 3.2f, CONCRETE[0], CONCRETE[1], CONCRETE[2])
                glowCross(glows, p[0], 37.5f, p[2], 2.8f, 1.0f, 0.35f, 0.25f, 0.16f)
                // 케이블(얇은 사각형) — 주탑에서 좌우로 늘어진다
                for (k in 1..6) {
                    val d = k * 10.0
                    for (dir in intArrayOf(-1, 1)) {
                        val s2 = (s + dir * d).coerceIn(from, to)
                        val edge = world(track, s2, side * (track.halfWidthAt(s2) + 0.8), 0.4f)
                        val topY = 34f - k * 0.6f
                        b.box(
                            (p[0] + edge[0]) / 2f, (topY + 0.4f) / 2f, (p[2] + edge[2]) / 2f,
                            0.12f, (topY - 0.4f), 0.12f,
                            STEEL[0], STEEL[1], STEEL[2],
                        )
                    }
                }
            }
            s += 130.0
        }
    }

    private fun buildRidge(track: Track, from: Double, to: Double, seed: Int, distance: Double, b: MeshBuilder) {
        var s = from
        var i = 0
        var prev: FloatArray? = null
        var prevPeak = 0f
        while (s <= to) {
            val peak = (110.0 + SceneryHash.unit(seed + i, 13) * 190.0).toFloat()
            val p = world(track, s, distance, 0f)
            if (prev != null) {
                // 두 봉우리를 잇는 삼각형 지형
                b.triangle(prev[0], 0f, prev[2], p[0], 0f, p[2], p[0], peak, p[2], 0f, 0.4f, -0.6f, MOUNTAIN[0], MOUNTAIN[1], MOUNTAIN[2], GlFormat.FLAG_MATTE)
                b.triangle(prev[0], 0f, prev[2], p[0], peak, p[2], prev[0], prevPeak, prev[2], 0f, 0.4f, -0.6f, MOUNTAIN[0] * 1.2f, MOUNTAIN[1] * 1.2f, MOUNTAIN[2] * 1.2f, GlFormat.FLAG_MATTE)
            }
            prev = p
            prevPeak = peak
            s += 80.0
            i++
        }
    }

    // ---------------------------------------------------------------- 터널

    private fun buildTunnels(track: Track, scenery: SceneryProfile, b: MeshBuilder) {
        for (tunnel in scenery.tunnels) {
            var s = tunnel.fromS
            while (s < tunnel.toS) {
                val half = track.halfWidthAt(s) + 1.4
                for (side in intArrayOf(-1, 1)) {
                    val p = world(track, s, side * half, 3.2f)
                    b.box(p[0], 3.2f, p[2], 0.5f, 6.4f, 4.2f, 0.20f, 0.21f, 0.23f)
                }
                // 천장 + 연속 조명 스트립
                val c = world(track, s, 0.0, 6.3f)
                val r = right(track, s)
                b.box(c[0], 6.35f, c[2], r[0] * (half * 2).toFloat(), 0.35f, r[2] * (half * 2).toFloat(), 0.16f, 0.17f, 0.19f)
                if ((s.toInt() / 9) % 2 == 0) {
                    val lp = world(track, s, 0.0, 6.1f)
                    b.box(lp[0], 6.05f, lp[2], 1.0f, 0.1f, 0.24f, 1.0f, 0.95f, 0.78f, GlFormat.FLAG_EMISSIVE)
                }
                s += 5.0
            }
        }
    }

    // ---------------------------------------------------------------- 빛무리

    /** 카메라 방향과 무관하게 보이도록 서로 수직인 두 장 + 지면 반사를 원형 감쇠로 그린다. */
    private fun glowCross(
        g: GlowBuilder,
        x: Float, y: Float, z: Float,
        size: Float,
        r: Float, gcol: Float, b: Float,
        alpha: Float = 0.22f,
    ) {
        // 수직면 1
        g.radialQuad(
            floatArrayOf(x - size, y - size, z), floatArrayOf(x + size, y - size, z),
            floatArrayOf(x + size, y + size, z), floatArrayOf(x - size, y + size, z),
            r, gcol, b, alpha,
        )
        // 수직면 2
        g.radialQuad(
            floatArrayOf(x, y - size, z - size), floatArrayOf(x, y - size, z + size),
            floatArrayOf(x, y + size, z + size), floatArrayOf(x, y + size, z - size),
            r, gcol, b, alpha,
        )
        // 지면 반사(납작한 타원)
        g.radialQuad(
            floatArrayOf(x - size * 1.2f, 0.05f, z - size * 1.2f), floatArrayOf(x + size * 1.2f, 0.05f, z - size * 1.2f),
            floatArrayOf(x + size * 1.2f, 0.05f, z + size * 1.2f), floatArrayOf(x - size * 1.2f, 0.05f, z + size * 1.2f),
            r, gcol, b, alpha * 0.45f,
        )
    }

    // ---------------------------------------------------------------- 나무·기둥

    /** 8~10각 원뿔 2~3단으로 만든 부드러운 나무. */
    private fun buildTree(
        b: MeshBuilder,
        x: Float, z: Float,
        height: Float,
        width: Float,
        color: FloatArray,
    ) {
        cylinder(b, x, 0f, z, 0.20f, height * 0.52f, 0.11f, 6, TRUNK)
        val tiers = 3
        for (k in 0 until tiers) {
            val baseY = height * (0.30f + 0.185f * k)
            val radius = width * (1f - 0.24f * k)
            val ch = height * (0.52f - 0.06f * k)
            val c = if (k % 2 == 0) color else floatArrayOf(color[0] * 0.86f, color[1] * 0.88f, color[2] * 0.86f)
            cone(b, x, baseY, z, radius, ch, 9, c)
        }
    }

    /** 위로 좁아지는 원뿔. 측면 법선을 방사 방향 + 기울기로 주어 각이 지지 않는다. */
    private fun cone(
        b: MeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        radius: Float, height: Float,
        segs: Int,
        color: FloatArray,
    ) {
        val slope = radius / height.coerceAtLeast(0.01f)
        val tipY = baseY + height
        for (j in 0 until segs) {
            val a0 = 2.0 * Math.PI * j / segs
            val a1 = 2.0 * Math.PI * (j + 1) / segs
            val am = (a0 + a1) * 0.5
            val x0 = cx + (cos(a0) * radius).toFloat()
            val z0 = cz + (sin(a0) * radius).toFloat()
            val x1 = cx + (cos(a1) * radius).toFloat()
            val z1 = cz + (sin(a1) * radius).toFloat()
            val n0 = normalise(cos(a0).toFloat(), slope, sin(a0).toFloat())
            val n1 = normalise(cos(a1).toFloat(), slope, sin(a1).toFloat())
            val nm = normalise(cos(am).toFloat(), slope, sin(am).toFloat())
            b.vertex(x0, baseY, z0, n0[0], n0[1], n0[2], color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(x1, baseY, z1, n1[0], n1[1], n1[2], color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(cx, tipY, cz, nm[0], nm[1], nm[2], color[0], color[1], color[2], GlFormat.FLAG_MATTE)
        }
    }

    /** 수직 원통(나무 줄기·가로등 기둥). */
    private fun cylinder(
        b: MeshBuilder,
        cx: Float, y0: Float, cz: Float,
        r0: Float, y1: Float, r1: Float,
        segs: Int,
        color: FloatArray,
    ) {
        for (j in 0 until segs) {
            val a0 = 2.0 * Math.PI * j / segs
            val a1 = 2.0 * Math.PI * (j + 1) / segs
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            b.vertex(cx + c0 * r0, y0, cz + s0 * r0, c0, 0f, s0, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(cx + c1 * r0, y0, cz + s1 * r0, c1, 0f, s1, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(cx + c1 * r1, y1, cz + s1 * r1, c1, 0f, s1, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(cx + c0 * r0, y0, cz + s0 * r0, c0, 0f, s0, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(cx + c1 * r1, y1, cz + s1 * r1, c1, 0f, s1, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(cx + c0 * r1, y1, cz + s0 * r1, c0, 0f, s0, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
        }
    }

    /** 두 점 사이의 원통 조각(가로등 곡선 암). */
    private fun tubeSegment(
        b: MeshBuilder,
        p0: FloatArray, p1: FloatArray,
        r0: Float, r1: Float,
        segs: Int,
        color: FloatArray,
    ) {
        val ax = p1[0] - p0[0]
        val ay = p1[1] - p0[1]
        val az = p1[2] - p0[2]
        val len = sqrt(ax * ax + ay * ay + az * az)
        if (len < 1e-5f) return
        val tx = ax / len
        val ty = ay / len
        val tz = az / len
        var ux: Float
        var uy: Float
        var uz: Float
        if (abs(ty) < 0.9f) {
            ux = -tz
            uy = 0f
            uz = tx
        } else {
            ux = 1f
            uy = 0f
            uz = 0f
        }
        val ul = sqrt(ux * ux + uy * uy + uz * uz)
        ux /= ul; uy /= ul; uz /= ul
        val vx = ty * uz - tz * uy
        val vy = tz * ux - tx * uz
        val vz = tx * uy - ty * ux
        for (j in 0 until segs) {
            val a0 = 2.0 * Math.PI * j / segs
            val a1 = 2.0 * Math.PI * (j + 1) / segs
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            val n0x = ux * c0 + vx * s0
            val n0y = uy * c0 + vy * s0
            val n0z = uz * c0 + vz * s0
            val n1x = ux * c1 + vx * s1
            val n1y = uy * c1 + vy * s1
            val n1z = uz * c1 + vz * s1
            b.vertex(p0[0] + n0x * r0, p0[1] + n0y * r0, p0[2] + n0z * r0, n0x, n0y, n0z, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(p0[0] + n1x * r0, p0[1] + n1y * r0, p0[2] + n1z * r0, n1x, n1y, n1z, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(p1[0] + n1x * r1, p1[1] + n1y * r1, p1[2] + n1z * r1, n1x, n1y, n1z, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(p0[0] + n0x * r0, p0[1] + n0y * r0, p0[2] + n0z * r0, n0x, n0y, n0z, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(p1[0] + n1x * r1, p1[1] + n1y * r1, p1[2] + n1z * r1, n1x, n1y, n1z, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.vertex(p1[0] + n0x * r1, p1[1] + n0y * r1, p1[2] + n0z * r1, n0x, n0y, n0z, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
        }
    }

    /** 가로등: 기둥 + 도로 쪽으로 휘는 곡선 암 + 아래를 향한 램프 하우징. */
    private fun buildStreetLamp(
        b: MeshBuilder,
        track: Track,
        s: Double,
        poleX: Float,
        poleZ: Float,
        half: Double,
        glows: GlowBuilder,
    ) {
        val poleH = 7.7f
        cylinder(b, poleX, 0f, poleZ, 0.13f, poleH, 0.085f, 8, LAMP_POLE)
        // 곡선 암: 사분원을 따라 도로 위로 뻗은 뒤 살짝 내려온다.
        val r = right(track, s)
        val toRoadX = -r[0]
        val toRoadZ = -r[2]
        val segs = 5
        var prev = floatArrayOf(poleX, poleH, poleZ)
        val armLen = 2.0f
        val rise = 0.85f
        for (k in 1..segs) {
            val t = k.toFloat() / segs
            val ang = (t * Math.PI * 0.5)
            val d = armLen * sin(ang.toDouble()).toFloat()
            val dy = rise * (1f - cos(ang.toDouble()).toFloat())
            val cur = floatArrayOf(poleX + toRoadX * d, poleH + dy, poleZ + toRoadZ * d)
            tubeSegment(b, prev, cur, 0.075f - 0.004f * k, 0.075f - 0.004f * (k + 1), 6, LAMP_POLE)
            prev = cur
        }
        // 램프 하우징(아래를 향한 납작한 상자) + 발광 렌즈
        val hx = prev[0]
        val hy = prev[1]
        val hz = prev[2]
        b.box(hx, hy - 0.08f, hz, 0.46f, 0.14f, 0.90f, LAMP_HOUSING[0], LAMP_HOUSING[1], LAMP_HOUSING[2], GlFormat.FLAG_MATTE)
        b.box(hx, hy - 0.15f, hz, 0.34f, 0.03f, 0.74f, 1.0f, 0.92f, 0.72f, GlFormat.FLAG_EMISSIVE)
        // 빛무리(작고 부드러운 원형)
        glowCross(glows, hx, hy - 0.20f, hz, 0.80f, 0.95f, 0.78f, 0.52f, 0.42f)
        glowCross(glows, hx, hy - 0.22f, hz, 2.10f, 0.95f, 0.76f, 0.48f, 0.16f)
    }

    private fun normalise(x: Float, y: Float, z: Float): FloatArray {
        val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
        return floatArrayOf(x / l, y / l, z / l)
    }
}
