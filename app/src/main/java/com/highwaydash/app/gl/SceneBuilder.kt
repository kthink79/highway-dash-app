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
    private val SHOULDER = floatArrayOf(0.088f, 0.092f, 0.101f)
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
    private val STEEL_DARK = floatArrayOf(0.34f, 0.36f, 0.39f)
    private val SIGN_YELLOW = floatArrayOf(1.0f, 0.82f, 0.10f)
    private val LAMP_POLE = floatArrayOf(0.30f, 0.32f, 0.35f)
    private val LAMP_HOUSING = floatArrayOf(0.13f, 0.14f, 0.16f)
    // v0.7.0: 비포장 노면 색(흙·자갈·모래).
    private val DIRT_ROAD = floatArrayOf(0.315f, 0.223f, 0.128f)
    private val GRAVEL_ROAD = floatArrayOf(0.275f, 0.258f, 0.232f)
    private val SAND_ROAD = floatArrayOf(0.455f, 0.386f, 0.262f)
    private val DIRT_SHOULDER = floatArrayOf(0.245f, 0.180f, 0.105f)
    private val SAND_SHOULDER = floatArrayOf(0.395f, 0.335f, 0.225f)
    // v0.7.0: 해변·암벽 색.
    private val SAND_BEACH = floatArrayOf(0.52f, 0.45f, 0.30f)
    private val FOAM = floatArrayOf(0.86f, 0.90f, 0.90f)
    private val ROCK = floatArrayOf(0.185f, 0.175f, 0.170f)
    private val ROCK_LIGHT = floatArrayOf(0.255f, 0.240f, 0.228f)
    private val SNOW = floatArrayOf(0.86f, 0.89f, 0.93f)
    // v0.9.0: 지형 구체화·그림자용 색/상수
    private val LAWN = floatArrayOf(0.115f, 0.235f, 0.115f)
    private val LAWN_DARK = floatArrayOf(0.085f, 0.185f, 0.095f)
    private val BUSH = floatArrayOf(0.07f, 0.155f, 0.085f)
    private val PALM_LEAF = floatArrayOf(0.10f, 0.26f, 0.12f)
    private val ROCK_MID = floatArrayOf(0.215f, 0.205f, 0.198f)
    private val SHADOW_COLOR = floatArrayOf(0.015f, 0.020f, 0.030f)
    private val SHADOW_Y = 0.135f
    private const val SHADOW_LEN_PER_M = 0.78
    private val SHADOW_DIR_X = 0.42f
    private val SHADOW_DIR_Z = 0.91f

    class Scene(
        val road: GlMesh,
        val scenery: GlMesh,
        val glows: GlowMesh,
        /** v0.9.0: 정적 방향성 그림자(가로수·건물·방음벽이 길게 드리우는 그림자). */
        val shadows: GlMesh = GlMesh(FloatArray(0)),
        /** v0.9.0: 상단 안내판 위치. 근접 통과 순간 글자판을 건너뛰는 데 쓴다. */
        val gantryS: List<Double> = emptyList(),
        /** v0.7.0: 실제 지역명이 적힌 안내판(텍스처는 렌더러가 만든다). */
        val signage: List<SignPlacement> = emptyList(),
    ) {
        /** 정적 메시를 GPU 버퍼로 올린다. upload() 를 건너뛰면 vbo 가 0 이라 아무것도 그려지지 않는다. */
        fun upload() {
            road.upload()
            scenery.upload()
            glows.upload()
            if (shadows.vertexCount > 0) shadows.upload()
        }

        fun release() {
            road.release()
            scenery.release()
            glows.release()
            shadows.release()
        }
    }

    fun build(track: Track, scenery: SceneryProfile): Scene {
        val road = MeshBuilder(220_000)
        val props = MeshBuilder(400_000)
        val shadowB = MeshBuilder(24_000)
        val glows = GlowBuilder(20_000)
        val signs = ArrayList<SignPlacement>()
        val gantries = ArrayList<Double>()

        buildRoad(track, road)
        buildMarkings(track, road)
        buildRoadSurfaceDetail(track, road)
        buildGuardrails(track, road)
        buildRailReflectors(track, road)
        buildLaneSigns(track, road)
        buildGantries(track, road, signs, gantries)
        buildDistanceMarkers(track, road, signs)
        buildScenery(track, scenery, props, glows, shadowB)
        buildTunnels(track, scenery, props)
        buildStartFinish(track, road)

        return Scene(
            road = GlMesh(road.build()),
            scenery = GlMesh(props.build()),
            glows = GlowMesh(glows.build()),
            shadows = GlMesh(shadowB.build()),
            gantryS = gantries,
            signage = signs,
        )
    }

    /**
     * v0.9.0: 물체 하나가 노면에 드리우는 정적 그림자.
     *
     * 태양 방향([SHADOW_DIR_X]/[SHADOW_DIR_Z])으로 [height]m 높이만큼 늘어난 사다리꼴을
     * 노면 바로 위에 깐다. FLAG_SHADOW 정점은 렌더러가 알파 혼합으로 그리므로
     * 도로·가드레일 위에서도 자연스럽게 어두워진다.
     */
    private fun addGroundShadow(
        sb: MeshBuilder,
        x: Double, z: Double,
        radius: Double,
        height: Double,
    ) {
        if (height < 0.4) return
        val len = height * SHADOW_LEN_PER_M
        val ax = SHADOW_DIR_X.toDouble() * len
        val az = SHADOW_DIR_Z.toDouble() * len
        val px = -SHADOW_DIR_Z.toDouble()
        val pz = SHADOW_DIR_X.toDouble()
        val nearW = radius.coerceAtLeast(0.5)
        val farW = nearW * 0.70
        sb.quad(
            floatArrayOf((x - px * nearW).toFloat(), SHADOW_Y, (z - pz * nearW).toFloat()),
            floatArrayOf((x + px * nearW).toFloat(), SHADOW_Y, (z + pz * nearW).toFloat()),
            floatArrayOf((x + ax + px * farW).toFloat(), SHADOW_Y, (z + az + pz * farW).toFloat()),
            floatArrayOf((x + ax - px * farW).toFloat(), SHADOW_Y, (z + az - pz * farW).toFloat()),
            0f, 1f, 0f,
            SHADOW_COLOR[0], SHADOW_COLOR[1], SHADOW_COLOR[2], GlFormat.FLAG_SHADOW,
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
        var step = 0
        while (s < len) {
            val s2 = (s + ROAD_STEP).coerceAtMost(len)
            val h1 = track.halfWidthAt(s)
            val h2 = track.halfWidthAt(s2)
            // v0.7.0: OSM surface 에 따라 아스팔트·흰·자갈·모래 노면을 바꾼다.
            val surf = track.surfaceAt(s)
            val roadColor = when (surf) {
                com.highwaydash.app.route.RoadSurface.PAVED -> ASPHALT
                com.highwaydash.app.route.RoadSurface.DIRT -> DIRT_ROAD
                com.highwaydash.app.route.RoadSurface.GRAVEL -> GRAVEL_ROAD
                com.highwaydash.app.route.RoadSurface.SAND -> SAND_ROAD
            }
            val shoulderColor = when (surf) {
                com.highwaydash.app.route.RoadSurface.PAVED -> SHOULDER
                com.highwaydash.app.route.RoadSurface.DIRT -> DIRT_SHOULDER
                com.highwaydash.app.route.RoadSurface.GRAVEL -> floatArrayOf(0.22f, 0.21f, 0.19f)
                com.highwaydash.app.route.RoadSurface.SAND -> SAND_SHOULDER
            }
            // 비포장은 젖은 아스팔트 광택(FLAG_ASPHALT)을 쓰지 않는다.
            val roadFlag = if (surf.unpaved) GlFormat.FLAG_MATTE else GlFormat.FLAG_ASPHALT
            // 횡단 5열: 바깥어깨·차도끝·중앙·차도끝·바깥어깨 (가운데가 살짝 높은 크라운)
            val lat1 = doubleArrayOf(-h1 - 1.05, -h1, -h1 / 2, 0.0, h1 / 2, h1, h1 + 1.05)
            val lat2 = doubleArrayOf(-h2 - 1.05, -h2, -h2 / 2, 0.0, h2 / 2, h2, h2 + 1.05)
            for (i in 0 until 6) {
                val isShoulder = i == 0 || i == 5
                val isEdgeCol = i == 1 || i == 5
                val color = if (isShoulder || isEdgeCol) shoulderColor else roadColor
                val flag = if (isShoulder) GlFormat.FLAG_MATTE else roadFlag
                // v0.6.0: 타일마다 미세한 밝기 차이를 준다 — 큰 면이 민숭민숭해 보이지 않고,
                //  3 0~4 m 단위의 보수 흔적이 노면에 자연스럽게 섞인다(별도 메시 없이 색만 바꾸므로
                //  깊이 겨합이 생기지 않는다).
                val tone = tileTone(step, i, isShoulder)
                val y1 = crown(lat1[i], h1)
                val y2 = crown(lat2[i], h2)
                val p0 = world(track, s, lat1[i], y1)
                val p1 = world(track, s, lat1[i + 1], y1)
                val p2 = world(track, s2, lat2[i + 1], y2)
                val p3 = world(track, s2, lat2[i], y2)
                b.quad(
                    p0, p3, p2, p1, 0f, 1f, 0f,
                    color[0] * tone, color[1] * tone, color[2] * tone, flag,
                )
            }
            s = s2
            step++
        }
    }

    /**
     * 노면 타일 밝기 계수(0.86~1.10). 위치 해시로 결정되므로 같은 코스는 항상 같은 얼룩이 된다.
     * 아주 가끔(약 6%) 보수한 아스팔트처럼 더 어두운 타일을 섞는다.
     */
    private fun tileTone(step: Int, column: Int, isShoulder: Boolean): Float {
        var h = step * 374761393 + column * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        val u = ((h xor (h ushr 16)) and 0x7fffffff) / 2147483647.0
        // v0.9.0: 타일 명암 차이를 줄여 노면을 더 매끈하게(참고 화면의 고른 아스팔트).
        val base = 0.975 + u * 0.055
        if (isShoulder) return base.toFloat()
        // 3~5 타일 길이로 이어지는 큰 얼룩(보수 흔적)
        val patch = (h ushr 7) and 0x1F
        val dark = if (patch < 2) 0.92 else 1.0
        return (base * dark).toFloat()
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
            // v0.7.0: 비포장 구간에는 차선·중심선을 긋지 않고, 바뀌 지나간 바퀴 자욱만 남긴다.
            val surf = track.surfaceAt(s)
            if (surf.unpaved) {
                addWheelRuts(track, b, s, s2, surf)
                s = s2
                continue
            }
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
            if (track.unpavedAt(arrowAt)) continue
            val laneIdx = kotlin.math.floor(t.fromLanes).toInt() - 1
            addMergeArrow(track, b, arrowAt, laneIdx)
            addMergeArrow(track, b, arrowAt + 22.0, laneIdx)
        }
    }

    /**
     * v0.7.0: 비포장 노면의 바퀴 자욱 — 차선 대신 양쪽 바뀌 지나간 자리에
     * 조금 더 어두운 흙띠를 깐다(모래는 음영이 더 진하게).
     */
    private fun addWheelRuts(track: Track, b: MeshBuilder, s1: Double, s2: Double, surf: com.highwaydash.app.route.RoadSurface) {
        val base = when (surf) {
            com.highwaydash.app.route.RoadSurface.SAND -> 0.80f
            com.highwaydash.app.route.RoadSurface.GRAVEL -> 0.92f
            else -> 0.86f
        }
        val rut = floatArrayOf(0.13f * base, 0.10f * base, 0.07f * base)
        for (frac in doubleArrayOf(-0.55, -0.18, 0.18, 0.55)) {
            val lat1 = track.halfWidthAt(s1) * frac
            val lat2 = track.halfWidthAt(s2) * frac
            addGroundBand(
                track, b, s1, s2, lat1, 0.42,
                paintY(track, s1, lat1, 0.006f), rut, GlFormat.FLAG_MATTE,
            )
            if (lat2 != lat1) { /* 두 폭이 달라지는 구간은 다음 타일이 이어 그린다 */ }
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
        /** 노면 크라운 위로 띄우는 높이(m). 예전에는 이 값을 절대 y 로 써서
         *  가운데가 솟은 노면(크라운 10cm)에 차선이 묻혀 보이지 않았다(v0.9.0). */
        lift: Float,
    ) {
        val half1 = track.halfWidthAt(s1)
        val half2 = track.halfWidthAt(s2)
        if (kotlin.math.abs(off1) > half1 - 0.05 && kotlin.math.abs(off2) > half2 - 0.05) return
        // 차선은 노면 크라운을 따라가야 도로 위에 선명하게 얹힌다.
        val y1 = paintY(track, s1, off1, lift)
        val y2 = paintY(track, s2, off2, lift)
        val p0 = world(track, s1, off1 - width, y1)
        val p1 = world(track, s1, off1 + width, y1)
        val p2 = world(track, s2, off2 + width, y2)
        val p3 = world(track, s2, off2 - width, y2)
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

    // ---------------------------------------------------------------- 노면 디테일

    /**
     * v0.6.0: 아스팔트 이음매 — 90m 간격으로 길게 이어지는 가는 타르 선.
     *
     * 노면 위에 얇게 깔린 별도 메시는 16-bit 깊이 버퍼에서 먼 거리에 깜박일 수 있어
     * 폭을 좁게(7cm) 두고 차선 도색과 같은 높이로 올린다. 넓은 얼룩은
     * [tileTone] 으로 노면 타일 색을 직접 바꿔 표현한다(깊이 겨합 없음).
     */
    private fun buildRoadSurfaceDetail(track: Track, b: MeshBuilder) {
        val len = track.length
        val tarColor = floatArrayOf(0.028f, 0.031f, 0.038f)
        var s = 60.0
        var seed = 0x1F35
        while (s < len) {
            val lanes = track.laneCountAt(s).coerceAtLeast(1)
            val lane = seed % lanes
            seed = seed * 1103515245 + 12345
            val half = track.halfWidthAt(s)
            val lat = track.laneCenterAt(lane.toDouble(), s)
            if (abs(lat) + 0.2 < half - 0.15) {
                addGroundBand(
                    track, b, s, s + 7.0 + ((seed ushr 8) % 9),
                    lat, 0.07, paintY(track, s, lat, 0.030f), tarColor, GlFormat.FLAG_MATTE,
                )
            }
            s += 70.0 + ((seed ushr 12) % 60)
        }
    }

    /** 같은 횡위치의 두 지점 사이에 노면과 나란한 띠 하나를 붙인다. */
    private fun addGroundBand(
        track: Track,
        b: MeshBuilder,
        s1: Double,
        s2: Double,
        lat: Double,
        halfWidth: Double,
        y: Float,
        color: FloatArray,
        flag: Float,
    ) {
        val p0 = world(track, s1, lat - halfWidth, y)
        val p1 = world(track, s1, lat + halfWidth, y)
        val p2 = world(track, s2, lat + halfWidth, y)
        val p3 = world(track, s2, lat - halfWidth, y)
        b.quad(p0, p3, p2, p1, 0f, 1f, 0f, color[0], color[1], color[2], flag)
    }

    // ---------------------------------------------------------------- 가드레일

    private fun buildGuardrails(track: Track, b: MeshBuilder) {
        val len = track.length
        var s = 0.0
        while (s < len) {
            val s2 = (s + 4.0).coerceAtMost(len)
            val half1 = track.halfWidthAt(s) + Track.GUARDRAIL_OFFSET_M
            val half2 = track.halfWidthAt(s2) + Track.GUARDRAIL_OFFSET_M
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
            val half = track.halfWidthAt(ps) + Track.GUARDRAIL_OFFSET_M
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

    /**
     * v0.6.0: 가드레일 반사판 — 24m 간격으로 진행 방향을 향한 주황 발광판.
     * 밤·비 오는 날 가드레일 선이 끊기지 않고 이어져 보인다(정적 메시라 비용 없음).
     */
    private fun buildRailReflectors(track: Track, b: MeshBuilder) {
        var s = 24.0
        while (s < track.length) {
            val half = track.halfWidthAt(s) + Track.GUARDRAIL_OFFSET_M
            val f = forward(track, s)
            for (side in intArrayOf(-1, 1)) {
                val c = world(track, s, side * half, 0.74f)
                val w = 0.085f
                val x0 = c[0] - f[0] * w
                val z0 = c[2] - f[2] * w
                val x1 = c[0] + f[0] * w
                val z1 = c[2] + f[2] * w
                b.quad(
                    floatArrayOf(x0, c[1] - w, z0), floatArrayOf(x1, c[1] - w, z1),
                    floatArrayOf(x1, c[1] + w, z1), floatArrayOf(x0, c[1] + w, z0),
                    -f[0], 0f, -f[2], 1.0f, 0.52f, 0.14f, GlFormat.FLAG_EMISSIVE,
                )
            }
            s += 24.0
        }
    }

    /**
     * v0.6.0: 고속도로식 상단 안내판(게이트러리) — 1.4km 간격으로 차도 위를 가로지른다.
     * 기둥·가로보·녹색 안내판·흰 태두리로 원거리 스케일을 잡아 준다.
     * v0.7.0: 판 위에 실제 노선·다음 목적지·남은 거리 문구를 텍스처로 올린다([buildSignPanels]).
     */
    private fun buildGantries(
        track: Track,
        b: MeshBuilder,
        signs: MutableList<SignPlacement>,
        gantries: MutableList<Double> = ArrayList(),
    ) {
        var s = 700.0
        while (s < track.length - 100.0) {
            val half = track.halfWidthAt(s) + 1.6
            val l = world(track, s, -half, 0f)
            val r = world(track, s, half, 0f)
            // v0.9.0: 안내판을 10m 높이로 올렸다. 예전(V=6.8m, 판 아래끝 4.1m)에는 판이 카메라
            //         높이(4.3~4.9m)와 겹쳐 하단을 지나가는 순간 화면이 판으로 덮였고,
            //         판 아래끝을 7.6m 로 두어 시야를 가리지 않게 한다.
            b.box(l[0], 5.2f, l[2], 0.36f, 10.4f, 0.36f, STEEL[0], STEEL[1], STEEL[2])
            b.box(r[0], 5.2f, r[2], 0.36f, 10.4f, 0.36f, STEEL[0], STEEL[1], STEEL[2])
            // 기둥 밑동(콘크리트)
            b.box(l[0], 0.45f, l[2], 0.62f, 0.9f, 0.62f, CONCRETE[0], CONCRETE[1], CONCRETE[2])
            b.box(r[0], 0.45f, r[2], 0.62f, 0.9f, 0.62f, CONCRETE[0], CONCRETE[1], CONCRETE[2])
            val rt = right(track, s)
            val mid = world(track, s, 0.0, 10.0f)
            val span = (half * 2).toFloat()
            b.box(mid[0], 9.95f, mid[2], rt[0] * span, 0.42f, rt[2] * span, STEEL[0], STEEL[1], STEEL[2])
            // 트러스(가로보 아래 얇은 받침대) — 판이 공중에 뜨지 않게 한다.
            b.box(mid[0], 9.55f, mid[2], rt[0] * span * 0.98f, 0.14f, rt[2] * span * 0.98f, STEEL[0] * 0.9f, STEEL[1] * 0.9f, STEEL[2] * 0.9f)
            // 녹색 안내판(진행 방향 쪽면) + 흰 태두리
            val f = forward(track, s)
            val bw = (half * 0.55).toFloat()
            val bh = 1.28f
            val cy = 8.85f
            val bc = world(track, s, 0.0, cy)
            fun board(dw: Float, dh: Float, yc: Float, zOff: Float, col: FloatArray, flag: Float) {
                val ox = f[0] * zOff
                val oz = f[2] * zOff
                b.quad(
                    floatArrayOf(bc[0] - rt[0] * dw + ox, yc - dh, bc[2] - rt[2] * dw + oz),
                    floatArrayOf(bc[0] + rt[0] * dw + ox, yc - dh, bc[2] + rt[2] * dw + oz),
                    floatArrayOf(bc[0] + rt[0] * dw + ox, yc + dh, bc[2] + rt[2] * dw + oz),
                    floatArrayOf(bc[0] - rt[0] * dw + ox, yc + dh, bc[2] - rt[2] * dw + oz),
                    -f[0], 0f, -f[2], col[0], col[1], col[2], flag,
                )
            }
            board(bw, bh, cy, 0.06f, floatArrayOf(0.035f, 0.20f, 0.10f), GlFormat.FLAG_EMISSIVE)
            board(bw, 0.05f, cy + bh, 0.05f, floatArrayOf(0.86f, 0.90f, 0.92f), GlFormat.FLAG_EMISSIVE)
            board(bw, 0.05f, cy - bh, 0.05f, floatArrayOf(0.86f, 0.90f, 0.92f), GlFormat.FLAG_EMISSIVE)

            // v0.7.0: 실제 지역명이 적힌 판(그린 텍스처)을 앞면에 붙인다.
            val spec = SignCopy.panelFor(track, s)
            if (spec != null) {
                addSignPanel(spec, bc, rt, f, bw * 0.97f, bh * 0.90f, 0.16f, signs)
            }
            gantries.add(s)
            s += 1400.0
        }
    }

    /**
     * v0.7.0: 오른쪽 어깨 이정표 — 2.2km 간격의 작은 초록판에 다음 목적지와 남은 거리를 적는다.
     * 영문으로 치면 "다음 출구 3.2km" 표지와 같은 역할이다.
     */
    private fun buildDistanceMarkers(track: Track, b: MeshBuilder, signs: MutableList<SignPlacement>) {
        var s = 1200.0
        while (s < track.length - 200.0) {
            val spec = SignCopy.markerFor(track, s)
            if (spec != null) {
                val half = track.halfWidthAt(s)
                val base = world(track, s, half + 2.3, 0f)
                b.box(base[0], 1.15f, base[2], 0.14f, 2.3f, 0.14f, STEEL[0], STEEL[1], STEEL[2])
                val rt = right(track, s)
                val f = forward(track, s)
                val center = world(track, s, half + 2.3, 2.45f)
                val pw = 1.55f
                val ph = 0.52f
                // 판 뒤면(얇은 판) — 앞면 텍스처 뒤에서 비치는 것을 막는다.
                val backOff = 0.04f
                b.quad(
                    floatArrayOf(center[0] - rt[0] * pw + f[0] * backOff, 2.45f - ph, center[2] - rt[2] * pw + f[2] * backOff),
                    floatArrayOf(center[0] + rt[0] * pw + f[0] * backOff, 2.45f - ph, center[2] + rt[2] * pw + f[2] * backOff),
                    floatArrayOf(center[0] + rt[0] * pw + f[0] * backOff, 2.45f + ph, center[2] + rt[2] * pw + f[2] * backOff),
                    floatArrayOf(center[0] - rt[0] * pw + f[0] * backOff, 2.45f + ph, center[2] - rt[2] * pw + f[2] * backOff),
                    f[0], 0f, f[2], 0.10f, 0.30f, 0.16f, GlFormat.FLAG_MATTE,
                )
                addSignPanel(spec, center, rt, f, pw, ph * 0.92f, 0.09f, signs)
            }
            s += 2200.0
        }
    }

    /** 안내판 앞면 네 꼭짓점을 만들어 [SignPlacement] 로 넘긴다. */
    private fun addSignPanel(
        spec: SignPanelSpec,
        center: FloatArray,
        rt: FloatArray,
        f: FloatArray,
        halfW: Float,
        halfH: Float,
        towardDriver: Float,
        out: MutableList<SignPlacement>,
    ) {
        // 진행 방향(+f)의 반대쪽으로 밀어야 운전자(뒤에서 오는 쪽)에게 보인다.
        val ox = -f[0] * towardDriver
        val oz = -f[2] * towardDriver
        val cx = center[0] + ox
        val cz = center[2] + oz
        val yc = center[1]
        val p0 = floatArrayOf(cx - rt[0] * halfW, yc - halfH, cz - rt[2] * halfW)
        val p1 = floatArrayOf(cx + rt[0] * halfW, yc - halfH, cz + rt[2] * halfW)
        val p2 = floatArrayOf(cx + rt[0] * halfW, yc + halfH, cz + rt[2] * halfW)
        val p3 = floatArrayOf(cx - rt[0] * halfW, yc + halfH, cz - rt[2] * halfW)
        out.add(
            SignPlacement(
                spec = spec,
                corners = arrayOf(p0, p1, p2, p3),
                normal = floatArrayOf(-f[0], 0f, -f[2]),
            )
        )
    }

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
        // 출발/결승 체커 라인 (v0.9.0: 결승선은 트랙 끝에서 130m 앞 — 통과 후 빠져나갈 길을 남긴다)
        for (lineS in listOf(0.0, track.finishS)) {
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
        sb: MeshBuilder,
    ) {
        val len = track.length
        // 구간별 지형에 따라 오브젝트를 배치한다.
        for (zone in scenery.zones) {
            when (zone.kind) {
                SceneryKind.CITY_CORE, SceneryKind.CITY_EDGE, SceneryKind.INDUSTRIAL ->
                    buildCity(track, zone.fromS, zone.toS, zone.seed, zone.kind, b, glows, sb)
                SceneryKind.FOREST -> buildForest(track, zone.fromS, zone.toS, zone.seed, b, sb)
                SceneryKind.MOUNTAIN -> {
                    buildForest(track, zone.fromS, zone.toS, zone.seed, b, sb)
                    buildCliffs(track, zone.fromS, zone.toS, zone.seed, b)
                    buildRidge(track, zone.fromS, zone.toS, zone.seed, 420.0, b)
                    // v0.9.0: 먼 산맥 한 겹 더 — 능선이 겹쳐 보여야 산이 깊어 보인다.
                    buildRidge(track, zone.fromS, zone.toS, zone.seed + 77, 760.0, b)
                }
                SceneryKind.PLAIN -> buildPlain(track, zone.fromS, zone.toS, zone.seed, b, sb)
                SceneryKind.RIVER ->
                    buildWater(track, zone.fromS, zone.toS, zone.waterSide, b)
                SceneryKind.COAST ->
                    buildCoast(track, zone.fromS, zone.toS, zone.waterSide, zone.seed, b, sb)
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
            // v0.9.0: 가로등 그림자가 도로 위로 길게 누운다(참고 화면의 방향성 그림자)
            addGroundShadow(sb, base[0].toDouble(), base[2].toDouble(), 0.45, 7.6)
            s += 60.0
        }
        // v0.9.0: 가로수 — 도로 양쪽에 일정 간격으로 키 큰 나무를 세워 프레임을 만든다.
        buildStreetTrees(track, scenery, b, sb)
        // 방음벽 — 도로 접선(yaw)을 따라 이어지는 연속 메시
        for (span in scenery.barriers) {
            buildSoundBarrier(track, span.fromS, span.toS, b, sb)
        }
    }

    /**
     * v0.9.0: 가로수.
     *
     * 도로 양쪽 5~9m 지점에 46m 간격으로 활엽수를 심고, 도심에서는 가로수(작은 나무),
     * 해안은 야자수로 바꿔 구간 성격이 수목만 보아도 드러나게 한다.
     */
    private fun buildStreetTrees(track: Track, scenery: SceneryProfile, b: MeshBuilder, sb: MeshBuilder) {
        var s = 34.0
        var i = 0
        while (s < track.length - 20.0) {
            val kind = scenery.zoneAt(s).kind
            val coast = kind == SceneryKind.COAST
            val city = kind == SceneryKind.CITY_CORE || kind == SceneryKind.CITY_EDGE ||
                kind == SceneryKind.INDUSTRIAL
            if (coast || kind != SceneryKind.BRIDGE) {
                for (side in intArrayOf(-1, 1)) {
                    val r = SceneryHash.unit(0x5A3 + i * 13, side + 5)
                    if (r < 0.22) continue
                    val half = track.halfWidthAt(s)
                    val lat = side * (half + 5.2 + r * 3.6)
                    val p = world(track, s, lat, 0f)
                    val h = (if (city) 4.6 else 6.4) + r * 2.6
                    if (coast) {
                        buildPalm(b, p[0], p[2], h.toFloat() * 1.15f, (1.1 + r * 0.5).toFloat())
                    } else {
                        buildBroadleaf(b, p[0], p[2], h.toFloat(), (1.3 + r * 1.1).toFloat(), if (i % 2 == 0) TREE else TREE_DARK)
                    }
                    addGroundShadow(sb, p[0].toDouble(), p[2].toDouble(), 1.6, h)
                }
            }
            s += 46.0
            i++
        }
    }

    /**
     * v0.9.0: 방음벽.
     *
     * 예전에는 월드 Z축에 고정된 박스(길이 15.2m)를 8m 간격으로 놓아, 커브나 동서 방향 도로에서
     * 벽의 길이 방향이 도로와 어긋나 도로를 가로질렀다(야간 화면를 덮은 검은 판의 원인).
     * 지금은 4m 마디마다 도로 접선을 따라 이어지는 다각형 띠로 만든다.
     */
    private fun buildSoundBarrier(track: Track, from: Double, to: Double, b: MeshBuilder, sb: MeshBuilder) {
        val step = 4.0
        val height = 4.2f
        val off = 2.1
        val wall = floatArrayOf(0.155f, 0.180f, 0.220f)
        val cap = floatArrayOf(0.36f, 0.38f, 0.42f)
        for (side in intArrayOf(-1, 1)) {
            var s = from
            while (s < to) {
                val s2 = (s + step).coerceAtMost(to)
                val lat1 = side * (track.halfWidthAt(s) + off)
                val lat2 = side * (track.halfWidthAt(s2) + off)
                val a0 = world(track, s, lat1, 0.0f)
                val a1 = world(track, s2, lat2, 0.0f)
                val t0 = world(track, s, lat1, height)
                val t1 = world(track, s2, lat2, height)
                val n = right(track, s)
                val nx = -n[0] * side
                val nz = -n[2] * side
                // 도로 쪽 면
                b.quad(a0, a1, t1, t0, nx, 0f, nz, wall[0], wall[1], wall[2], GlFormat.FLAG_MATTE)
                // 판 두께(0.16m) — 위 모서리와 바깥 면을 덮어 얇은 종이처럼 보이지 않게 한다.
                val ox = nx * 0.16f
                val oz = nz * 0.16f
                val b0 = floatArrayOf(a0[0] + ox, a0[1], a0[2] + oz)
                val b1 = floatArrayOf(a1[0] + ox, a1[1], a1[2] + oz)
                val bt0 = floatArrayOf(t0[0] + ox, t0[1], t0[2] + oz)
                val bt1 = floatArrayOf(t1[0] + ox, t1[1], t1[2] + oz)
                b.quad(b1, b0, bt0, bt1, -nx, 0f, -nz, wall[0] * 0.9f, wall[1] * 0.9f, wall[2] * 0.9f, GlFormat.FLAG_MATTE)
                b.quad(t0, t1, bt1, bt0, 0f, 1f, 0f, cap[0], cap[1], cap[2], GlFormat.FLAG_MATTE)
                // 콘크리트 하단(0.7m) + 반사 띠
                b.quad(a0, a1, floatArrayOf(t0[0], 0.7f, t0[2]), floatArrayOf(a0[0], 0.7f, a0[2]), nx, 0f, nz, CONCRETE[0], CONCRETE[1], CONCRETE[2], GlFormat.FLAG_MATTE)
                s = s2
            }
            // 기둥(4m 간격) + 그림자
            var ps = from
            while (ps < to) {
                val lat = side * (track.halfWidthAt(ps) + off)
                val p = world(track, ps, lat, 0f)
                b.box(p[0], 2.25f, p[2], 0.20f, 4.5f, 0.22f, cap[0] * 0.8f, cap[1] * 0.8f, cap[2] * 0.8f)
                addGroundShadow(sb, p[0].toDouble(), p[2].toDouble(), 0.5, 4.4)
                ps += step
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
        sb: MeshBuilder,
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
                // v0.9.0: 건물 디테일 — 하단 상가층·옥상 태두리·층단(고층)·모서리 기둥
                val fw = w.toFloat()
                val fd = d.toFloat()
                val fh = height.toFloat()
                // 하단 상가/로비(어두운 유리 띠이자 몰딩)
                b.box(p[0], 3.0f, p[2], fw * 1.04f, 6.0f, fd * 1.04f, BUILDING_FAR[0] * 1.3f, BUILDING_FAR[1] * 1.3f, BUILDING_FAR[2] * 1.3f, GlFormat.FLAG_BUILDING)
                // 옥상 태두리(파라펫)
                b.box(p[0], fh - 0.4f, p[2], fw * 1.02f, 0.8f, fd * 1.02f, BUILDING[0] * 1.35f, BUILDING[1] * 1.35f, BUILDING[2] * 1.35f, GlFormat.FLAG_MATTE)
                // 모서리 기둥(건물 외곽을 세로로 잡아 입체감)
                for (sx in intArrayOf(-1, 1)) {
                    for (sz in intArrayOf(-1, 1)) {
                        b.box(
                            p[0] + sx * fw * 0.49f, fh * 0.5f, p[2] + sz * fd * 0.49f,
                            fw * 0.06f, fh, fd * 0.06f,
                            BUILDING[0] * 1.5f, BUILDING[1] * 1.5f, BUILDING[2] * 1.5f, GlFormat.FLAG_MATTE,
                        )
                    }
                }
                // 고층은 층단(setback)을 두어 스카이라인이 계단처럼 보이게 한다.
                if (height > 46.0) {
                    val tierH = fh * 0.28f
                    b.box(p[0], fh + tierH * 0.5f, p[2], fw * 0.62f, tierH, fd * 0.62f, BUILDING[0] * 1.1f, BUILDING[1] * 1.1f, BUILDING[2] * 1.1f, GlFormat.FLAG_BUILDING)
                    b.box(p[0], fh + tierH + 0.5f, p[2], fw * 0.64f, 0.5f, fd * 0.64f, BUILDING[0] * 1.4f, BUILDING[1] * 1.4f, BUILDING[2] * 1.4f, GlFormat.FLAG_MATTE)
                }
                // 옥상 설비(에어컨·물탱크·안테나) — 평평한 지붕이 비어 보이지 않게
                val rr = SceneryHash.unit(seed + idx * 5 + 3, side + 31)
                b.box(p[0] + (rr - 0.5).toFloat() * fw * 0.5f, fh + 0.9f, p[2] + 0.6f, fw * 0.16f, 1.8f, fd * 0.16f, STEEL_DARK[0], STEEL_DARK[1], STEEL_DARK[2])
                if (rr > 0.45) {
                    cylinder(b, p[0] - fw * 0.22f, fh, p[2] - fd * 0.20f, fw * 0.09f, fh + 2.6f, fw * 0.09f, 8, STEEL)
                } else {
                    b.box(p[0] - fw * 0.24f, fh + 1.2f, p[2] - fd * 0.22f, fw * 0.22f, 2.4f, fd * 0.22f, CONCRETE[0] * 0.8f, CONCRETE[1] * 0.8f, CONCRETE[2] * 0.8f)
                }
                if (rr > 0.78) {
                    cylinder(b, p[0] + fw * 0.18f, fh, p[2] + fd * 0.18f, 0.09f, fh + 7.0f, 0.05f, 6, LAMP_POLE)
                }
                // 건물 그림자(도로 가까운 것만 노면에 길게 드리운다)
                if (dist < 120.0) {
                    addGroundShadow(sb, p[0].toDouble(), p[2].toDouble(), (w * 0.42).coerceAtLeast(3.0), height * 0.55)
                }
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
        // v0.6.0: 먼 스카이라인 — 도로 양쪽 300~800m 뒤에 큰 건물 실루엣을 세워
        // 지평선이 비어 보이지 않게 한다(원근감·도시감이 살아난다).
        if (kind == SceneryKind.CITY_CORE || kind == SceneryKind.CITY_EDGE) {
            var fs = from + 40.0
            var fi = 0
            while (fs < to) {
                for (side in intArrayOf(-1, 1)) {
                    val r = SceneryHash.unit(seed + 401 + fi * 3, side + 17)
                    val r2 = SceneryHash.unit(seed + 733 + fi * 5, side + 23)
                    val dist = 300.0 + r * 480.0
                    val lat = side * (track.halfWidthAt(fs) + dist)
                    val p = world(track, fs, lat, 0f)
                    val h = 30.0 + r2 * (if (kind == SceneryKind.CITY_CORE) 110.0 else 50.0)
                    val w = 36.0 + r * 54.0
                    b.box(
                        p[0], (h / 2).toFloat(), p[2],
                        w.toFloat(), h.toFloat(), w.toFloat(),
                        BUILDING_FAR[0], BUILDING_FAR[1], BUILDING_FAR[2], GlFormat.FLAG_BUILDING,
                    )
                }
                fs += 240.0
                fi++
            }
        }
    }

    private fun buildForest(track: Track, from: Double, to: Double, seed: Int, b: MeshBuilder, sb: MeshBuilder) {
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
                // v0.7.0: 침엽수와 활엽수를 섞어 숲이 단조롭지 않게 한다.
                if (r > 0.60) {
                    buildBroadleaf(b, p[0], p[2], h * 0.92f, (1.6 + r * 1.9).toFloat(), color)
                } else {
                    buildTree(b, p[0], p[2], h, (1.4 + r * 1.5).toFloat(), color)
                }
                if (lat < 60.0) addGroundShadow(sb, p[0].toDouble(), p[2].toDouble(), 1.8, h.toDouble())

                // v0.9.0: 숲을 두 겹으로 — 안쪽에는 키 큰 침엽수를 한 그루 더 세워
                //          뒤로 갈수록 빽빽해지는 숲의 깊이를 만든다.
                val r2 = SceneryHash.unit(seed + i * 9 + 1, side + 41)
                if (r2 > 0.32) {
                    val lat2 = side * (track.halfWidthAt(s) + 26.0 + r2 * 72.0)
                    val q = world(track, s + 7.0, lat2, 0f)
                    val h2 = (8.0 + r2 * 9.0).toFloat()
                    buildTree(b, q[0], q[2], h2, (1.6 + r2 * 1.7).toFloat(), if (r2 > 0.6) TREE else TREE_DARK)
                }
                // 길가 덤불·바위(숲 가장자리 디테일)
                val r3 = SceneryHash.unit(seed + i * 3 + 7, side + 13)
                if (r3 > 0.55) {
                    val lat3 = side * (track.halfWidthAt(s) + 3.4 + r3 * 2.2)
                    val q = world(track, s + 4.0, lat3, 0f)
                    buildBush(b, q[0], q[2], (0.8 + r3 * 0.7).toFloat())
                } else if (r3 < 0.14) {
                    val lat3 = side * (track.halfWidthAt(s) + 4.0 + r3 * 8.0)
                    val q = world(track, s + 2.0, lat3, 0f)
                    buildRock(b, q[0], q[2], (0.9 + r3 * 3.0).toFloat())
                }
            }
            s += 22.0
            i++
        }
    }

    /**
     * v0.7.0: 활엽수 — 줄기 위에 둥근 잎 풍성함을 두 개의 마름모 덩어리로 표현한다.
     * 침엽수(원뿔 3단)와 실루엣이 달라 숲의 결이 살아난다.
     */
    private fun buildBroadleaf(b: MeshBuilder, x: Float, z: Float, height: Float, width: Float, color: FloatArray) {
        cylinder(b, x, 0f, z, 0.22f, height * 0.55f, 0.12f, 6, TRUNK)
        val cy = height * 0.66f
        diamond(b, x, cy, z, width, height * 0.42f, color)
        diamond(
            b, x + width * 0.45f, cy - height * 0.10f, z + width * 0.35f,
            width * 0.68f, height * 0.30f,
            floatArrayOf(color[0] * 1.12f, color[1] * 1.10f, color[2] * 1.05f),
        )
        diamond(
            b, x - width * 0.40f, cy - height * 0.13f, z - width * 0.30f,
            width * 0.60f, height * 0.26f,
            floatArrayOf(color[0] * 0.88f, color[1] * 0.92f, color[2] * 0.88f),
        )
    }

    /** 8면 마름모 덩어리(활엽수 잎). */
    private fun diamond(b: MeshBuilder, cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, color: FloatArray) {
        val top = floatArrayOf(cx, cy + ry, cz)
        val bottom = floatArrayOf(cx, cy - ry, cz)
        val ring = Array(6) { k ->
            val a = 2.0 * Math.PI * k / 6.0
            floatArrayOf(cx + (cos(a) * rx).toFloat(), cy, cz + (sin(a) * rx).toFloat())
        }
        for (k in 0 until 6) {
            val p0 = ring[k]
            val p1 = ring[(k + 1) % 6]
            val nx = (p0[0] + p1[0]) / 2f - cx
            val nz = (p0[2] + p1[2]) / 2f - cz
            b.triangle(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], top[0], top[1], top[2],
                nx, ry * 0.7f, nz, color[0], color[1], color[2], GlFormat.FLAG_MATTE)
            b.triangle(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], bottom[0], bottom[1], bottom[2],
                nx, -ry * 0.5f, nz, color[0] * 0.9f, color[1] * 0.9f, color[2] * 0.9f, GlFormat.FLAG_MATTE)
        }
    }

    /**
     * v0.7.0: 해안 구간 — 바다·모래사장·파도(흰 거품선).
     * 도로 오른쪽(또는 왼쪽)에 모래 띠를 깔고 그 너머로 수면이 이어진다.
     */
    private fun buildCoast(
        track: Track,
        from: Double,
        to: Double,
        waterSide: Int,
        seed: Int,
        b: MeshBuilder,
        sb: MeshBuilder,
    ) {
        buildWater(track, from, to, waterSide, b)
        if (waterSide == 0) return
        val sides = if (waterSide == 2) intArrayOf(-1, 1) else intArrayOf(waterSide)
        for (side in sides) {
            var s = from
            while (s < to) {
                val s2 = (s + 40.0).coerceAtMost(to)
                val h1 = track.halfWidthAt(s) + 1.8
                val h2 = track.halfWidthAt(s2) + 1.8
                // 모래사장(도로 어물에서 바다 쪽으로 넓어지는 띠)
                val p0 = world(track, s, side * h1, 0.02f)
                val p1 = world(track, s, side * (h1 + 9.5), 0.02f)
                val p2 = world(track, s2, side * (h2 + 9.5), 0.02f)
                val p3 = world(track, s2, side * h2, 0.02f)
                b.quad(p0, p3, p2, p1, 0f, 1f, 0f, SAND_BEACH[0], SAND_BEACH[1], SAND_BEACH[2], GlFormat.FLAG_MATTE)
                // 파도 거품선 — 40m 중 아래 16m 만 보이게 해 파도가 일렁이는 느낌을 준다.
                val wavePhase = (s / 40.0).toInt()
                if ((wavePhase + side + seed) % 3 != 0) {
                    val f1 = world(track, s, side * (h1 + 9.6), 0.05f)
                    val f2 = world(track, s, side * (h1 + 11.2), 0.05f)
                    val f3 = world(track, s2, side * (h2 + 11.2), 0.05f)
                    val f4 = world(track, s2, side * (h2 + 9.6), 0.05f)
                    b.quad(f1, f4, f3, f2, 0f, 1f, 0f, FOAM[0], FOAM[1], FOAM[2], GlFormat.FLAG_EMISSIVE)
                }
                // v0.9.0: 해안 바위(물가에 흘어진 큰 돌) — 참고 화면의 바위 비탈과 같은 질감
                for (k in 0 until 2) {
                    val rr = SceneryHash.unit(seed + s.toInt() * 3 + k, side + 51)
                    if (rr < 0.55) continue
                    val rlat = side * (h1 + 1.2 + rr * 7.0)
                    val rq = world(track, s + 8.0 + k * 14.0, rlat, 0.02f)
                    buildRock(b, rq[0], rq[2], (0.8 + rr * 2.2).toFloat())
                }
                s = s2
            }
        }
        // v0.9.0: 해안 야자수 — 물가 쪽에 드문드문 세워 이국적인 해안을 만든다.
        var ps = from + 40.0
        var pi = 0
        while (ps < to) {
            for (side in sides) {
                val r = SceneryHash.unit(seed + 900 + pi * 7, side + 3)
                if (r < 0.42) continue
                val p = world(track, ps, side * (track.halfWidthAt(ps) + 4.0 + r * 4.5), 0.02f)
                buildPalm(b, p[0], p[2], (5.2 + r * 2.6).toFloat(), (1.0 + r * 0.5).toFloat())
                addGroundShadow(sb, p[0].toDouble(), p[2].toDouble(), 1.4, 6.0)
            }
            ps += 64.0
            pi++
        }
    }

    /** v0.9.0: 야자수 — 기운 줄기 + 줄기 끝에서 퍼지는 7장의 잎. */
    private fun buildPalm(b: MeshBuilder, x: Float, z: Float, height: Float, spread: Float) {
        val lean = spread * 0.55f
        var prev = floatArrayOf(x, 0f, z)
        val segs = 4
        for (k in 1..segs) {
            val t = k.toFloat() / segs
            val cur = floatArrayOf(
                x + lean * t * t,
                height * t,
                z + lean * 0.35f * t * t,
            )
            tubeSegment(b, prev, cur, 0.16f - 0.02f * k, 0.16f - 0.02f * (k + 1), 6, TRUNK)
            prev = cur
        }
        val top = prev
        val leaves = 7
        for (k in 0 until leaves) {
            val a = 2.0 * Math.PI * k / leaves
            val tipX = top[0] + (cos(a) * spread * 2.1).toFloat()
            val tipZ = top[2] + (sin(a) * spread * 2.1).toFloat()
            val midX = top[0] + (cos(a) * spread * 1.1).toFloat()
            val midZ = top[2] + (sin(a) * spread * 1.1).toFloat()
            val midY = top[1] + 0.35f
            val tipY = top[1] - 0.55f
            b.triangle(top[0], top[1], top[2], midX, midY, midZ, tipX, tipY, tipZ, 0f, 1f, 0f, PALM_LEAF[0], PALM_LEAF[1], PALM_LEAF[2], GlFormat.FLAG_MATTE)
            b.triangle(top[0], top[1], top[2], tipX, tipY, tipZ, midX, midY - 0.22f, midZ, 0f, 1f, 0f, PALM_LEAF[0] * 0.85f, PALM_LEAF[1] * 0.9f, PALM_LEAF[2] * 0.85f, GlFormat.FLAG_MATTE)
        }
        // 줄기 끝 코코넛 다발
        for (k in 0 until 3) {
            val a = 2.0 * Math.PI * k / 3.0 + 0.6
            b.box(
                top[0] + (cos(a) * 0.35).toFloat(), top[1] - 0.35f, top[2] + (sin(a) * 0.35).toFloat(),
                0.28f, 0.28f, 0.28f, TRUNK[0] * 0.8f, TRUNK[1] * 0.8f, TRUNK[2] * 0.8f,
            )
        }
    }

    /** v0.9.0: 길가 덤불 — 작은 잎 덩이 세 개를 모아 만든 풀섬. */
    private fun buildBush(b: MeshBuilder, x: Float, z: Float, size: Float) {
        diamond(b, x, size * 0.55f, z, size, size * 0.55f, BUSH)
        diamond(b, x + size * 0.5f, size * 0.40f, z + size * 0.3f, size * 0.7f, size * 0.40f, floatArrayOf(BUSH[0] * 1.15f, BUSH[1] * 1.12f, BUSH[2] * 1.15f))
        diamond(b, x - size * 0.45f, size * 0.35f, z - size * 0.25f, size * 0.6f, size * 0.34f, floatArrayOf(BUSH[0] * 0.9f, BUSH[1] * 0.92f, BUSH[2] * 0.9f))
    }

    /** v0.9.0: 바위·자갈 — 여러 면이 보이는 다면체(로폴리). */
    private fun buildRock(b: MeshBuilder, x: Float, z: Float, size: Float) {
        val col = if (size > 1.8f) ROCK_MID else ROCK
        val topY = size * 0.72f
        val ring = 5
        for (k in 0 until ring) {
            val a0 = 2.0 * Math.PI * k / ring
            val a1 = 2.0 * Math.PI * (k + 1) / ring
            val x0 = x + (cos(a0) * size).toFloat()
            val z0 = z + (sin(a0) * size).toFloat()
            val x1 = x + (cos(a1) * size).toFloat()
            val z1 = z + (sin(a1) * size).toFloat()
            val nx = (cos((a0 + a1) / 2.0) * 0.8).toFloat()
            val nz = (sin((a0 + a1) / 2.0) * 0.8).toFloat()
            b.triangle(x0, 0f, z0, x1, 0f, z1, x, topY, z, nx, 0.75f, nz, col[0], col[1], col[2], GlFormat.FLAG_MATTE)
        }
    }

    /**
     * v0.7.0: 산악 구간의 암벽 — 도로에서 120~200m 떨어진 곳에 솟은 바위 비탈을 세운다.
     * 멀리 깔린 능선([buildRidge])만 있을 때보다 "산이 바로 옆에 있다"는 느낌을 준다.
     */
    private fun buildCliffs(track: Track, from: Double, to: Double, seed: Int, b: MeshBuilder) {
        var s = from + 40.0
        var i = 0
        while (s < to) {
            for (side in intArrayOf(-1, 1)) {
                val r = SceneryHash.unit(seed + 211 + i * 7, side + 3)
                if (r < 0.35) continue
                val dist = 120.0 + r * 80.0
                val lat = side * (track.halfWidthAt(s) + dist)
                val p = world(track, s, lat, 0f)
                val h = (24.0 + r * 46.0).toFloat()
                val w = (14.0 + r * 20.0).toFloat()
                val col = if (r > 0.65) ROCK_LIGHT else ROCK
                val nx = -side * 0.6f
                val tipX = p[0] + (SceneryHash.signed(seed + i, side) * w * 0.6).toFloat()
                val tipZ = p[2] + (SceneryHash.signed(seed + i + 5, side) * w * 0.6).toFloat()
                b.triangle(p[0] - w, 0f, p[2] - w * 0.5f, p[0] + w, 0f, p[2] - w * 0.5f, tipX, h, tipZ,
                    nx, 0.35f, -0.5f, col[0], col[1], col[2], GlFormat.FLAG_MATTE)
                b.triangle(p[0] - w, 0f, p[2] + w * 0.5f, p[0] + w, 0f, p[2] + w * 0.5f, tipX, h * 0.86f, tipZ,
                    nx, 0.35f, 0.5f, col[0] * 0.9f, col[1] * 0.9f, col[2] * 0.9f, GlFormat.FLAG_MATTE)
            }
            s += 95.0
            i++
        }
    }

    private fun buildPlain(track: Track, from: Double, to: Double, seed: Int, b: MeshBuilder, sb: MeshBuilder) {
        // 평야: 낮은 풀밭 경계와 드문 나무 + 이랑진 밭
        var s = from
        var i = 0
        while (s < to) {
            // v0.9.0: 밭 이랑 — 60m 마디마다 색이 다른 농지 띠를 깔아 평야가 비지 않게 한다.
            val s2 = (s + 60.0).coerceAtMost(to)
            for (side in intArrayOf(-1, 1)) {
                val band = SceneryHash.unit(seed + i * 11, side + 61)
                val col = if (band > 0.5) LAWN else LAWN_DARK
                val h1 = track.halfWidthAt(s) + 12.0
                val h2 = track.halfWidthAt(s2) + 12.0
                val p0 = world(track, s, side * h1, 0.02f)
                val p1 = world(track, s, side * (h1 + 150.0), 0.02f)
                val p2 = world(track, s2, side * (h2 + 150.0), 0.02f)
                val p3 = world(track, s2, side * h2, 0.02f)
                b.quad(p0, p3, p2, p1, 0f, 1f, 0f, col[0], col[1], col[2], GlFormat.FLAG_MATTE)
            }
            if (i % 3 == 0) {
                for (side in intArrayOf(-1, 1)) {
                    val r = SceneryHash.unit(seed + i * 3, side + 11)
                    val lat = side * (track.halfWidthAt(s) + 20.0 + r * 90.0)
                    val p = world(track, s, lat, 0f)
                    if (r > 0.55) {
                        val h = (4.5 + r * 4.5).toFloat()
                        buildTree(b, p[0], p[2], h, 1.9f, TREE)
                        if (lat < 60.0) addGroundShadow(sb, p[0].toDouble(), p[2].toDouble(), 1.6, h.toDouble())
                    } else {
                        // 건초 더미(바랜 노란 원통)
                        cylinder(b, p[0], 0f, p[2], 1.1f, 1.5f, 1.1f, 8, floatArrayOf(0.52f, 0.44f, 0.18f))
                    }
                }
            }
            s = s2
            i++
        }
        // v0.9.0: 길가 목책 — 평야 구간의 도로 경계를 만든다.
        var fs = from + 20.0
        while (fs < to) {
            for (side in intArrayOf(-1, 1)) {
                val half = track.halfWidthAt(fs) + 9.0
                val p = world(track, fs, side * half, 0.5f)
                b.box(p[0], 0.5f, p[2], 0.10f, 1.0f, 0.10f, TRUNK[0] * 1.4f, TRUNK[1] * 1.4f, TRUNK[2] * 1.4f)
            }
            fs += 8.0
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
                // v0.9.0: 먼 물은 더 어둡게(수심) — 한 색으로 퍼진 면이 평면으로 보이지 않게 한다.
                val d0 = world(track, s, side * (h1 + 60.0), -2.55f)
                val d1 = world(track, s, side * (h1 + 520.0), -2.55f)
                val d2 = world(track, s2, side * (h2 + 520.0), -2.55f)
                val d3 = world(track, s2, side * (h2 + 60.0), -2.55f)
                b.quad(d0, d3, d2, d1, 0f, 1f, 0f, WATER[0] * 0.72f, WATER[1] * 0.78f, WATER[2] * 0.82f, GlFormat.FLAG_WATER)
                // 얕은 물(물가) 띠 — 밝은 청록
                val e0 = world(track, s, side * h1, -2.58f)
                val e1 = world(track, s, side * (h1 + 14.0), -2.58f)
                val e2 = world(track, s2, side * (h2 + 14.0), -2.58f)
                val e3 = world(track, s2, side * h2, -2.58f)
                b.quad(e0, e3, e2, e1, 0f, 1f, 0f, WATER[0] * 1.8f, WATER[1] * 1.6f, WATER[2] * 1.35f, GlFormat.FLAG_WATER)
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
        // 먼 산맥일수록 흐리게(안개에 잠긴 느낌) — 거리에 따른 색 계수
        val tint = (1.05 - (distance - 400.0) / 900.0).coerceIn(0.62, 1.1)
        var s = from
        var i = 0
        var prev: FloatArray? = null
        var prevPeak = 0f
        while (s <= to) {
            val peak = (110.0 + SceneryHash.unit(seed + i, 13) * 190.0).toFloat() *
                (if (distance > 600.0) 1.25f else 1f)
            val p = world(track, s, distance, 0f)
            if (prev != null) {
                // 두 봉우리를 잇는 삼각형 지형
                b.triangle(prev[0], 0f, prev[2], p[0], 0f, p[2], p[0], peak, p[2], 0f, 0.4f, -0.6f, MOUNTAIN[0] * tint.toFloat(), MOUNTAIN[1] * tint.toFloat(), MOUNTAIN[2] * tint.toFloat(), GlFormat.FLAG_MATTE)
                b.triangle(prev[0], 0f, prev[2], p[0], peak, p[2], prev[0], prevPeak, prev[2], 0f, 0.4f, -0.6f, MOUNTAIN[0] * 1.2f * tint.toFloat(), MOUNTAIN[1] * 1.2f * tint.toFloat(), MOUNTAIN[2] * 1.2f * tint.toFloat(), GlFormat.FLAG_MATTE)
                // v0.7.0: 높은 봉우리에는 눈을 얹어 원경의 스케일을 살린다.
                if (peak > 235f) {
                    b.triangle(
                        p[0] - 9f, peak - 16f, p[2], p[0] + 9f, peak - 16f, p[2], p[0], peak, p[2],
                        0f, 0.6f, -0.8f, SNOW[0], SNOW[1], SNOW[2], GlFormat.FLAG_MATTE,
                    )
                }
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
            // v0.9.0: 입구·출구 포털 — 터널이 지면에 뚫린 구멍이 아니라 구조물로 보이게 한다.
            for ((portalS, dir) in listOf(tunnel.fromS to 1.0, tunnel.toS to -1.0)) {
                val half = track.halfWidthAt(portalS) + 2.4
                val c = world(track, portalS, 0.0, 4.6f)
                val r = right(track, portalS)
                b.box(c[0], 8.2f, c[2], r[0] * (half * 2.3).toFloat(), 1.6f, r[2] * (half * 2.3).toFloat(), CONCRETE[0], CONCRETE[1], CONCRETE[2])
                for (side in intArrayOf(-1, 1)) {
                    val p = world(track, portalS + dir * 1.2, side * half, 4.0f)
                    b.box(p[0], 4.0f, p[2], 1.6f, 8.0f, 2.2f, CONCRETE[0] * 0.85f, CONCRETE[1] * 0.85f, CONCRETE[2] * 0.85f)
                }
            }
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
        // v0.6.0: 노면에 깔리는 따뜻한 빛 웅덩이(램프 아래 도로가 밝아진다)
        val toRoad = right(track, s)
        val poolLat = half * 0.45
        val pc = world(track, s, poolLat, 0.065f)
        val f = forward(track, s)
        val pl = 9.5f
        val pw = 3.6f
        glows.radialQuad(
            floatArrayOf(pc[0] - f[0] * pl - toRoad[0] * pw, 0.065f, pc[2] - f[2] * pl - toRoad[2] * pw),
            floatArrayOf(pc[0] + f[0] * pl - toRoad[0] * pw, 0.065f, pc[2] + f[2] * pl - toRoad[2] * pw),
            floatArrayOf(pc[0] + f[0] * pl + toRoad[0] * pw, 0.065f, pc[2] + f[2] * pl + toRoad[2] * pw),
            floatArrayOf(pc[0] - f[0] * pl + toRoad[0] * pw, 0.065f, pc[2] - f[2] * pl + toRoad[2] * pw),
            0.95f, 0.74f, 0.42f, 0.10f,
        )
    }

    private fun normalise(x: Float, y: Float, z: Float): FloatArray {
        val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
        return floatArrayOf(x / l, y / l, z / l)
    }
}
