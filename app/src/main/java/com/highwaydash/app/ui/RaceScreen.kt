package com.highwaydash.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.DriverSpec
import com.highwaydash.app.game.EventKind
import com.highwaydash.app.game.GhostRecorder
import com.highwaydash.app.game.GhostRun
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.ItemShop
import com.highwaydash.app.game.ItemType
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.ResultCalculator
import com.highwaydash.app.game.Speedometer
import com.highwaydash.app.game.HudCadence
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TireType
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.game.formatTime
import com.highwaydash.app.gl.GhostSnapshot
import com.highwaydash.app.gl.GlFrameState
import com.highwaydash.app.gl.HighwayGlView
import com.highwaydash.app.gl.ItemSnapshot
import com.highwaydash.app.gl.TrafficSnapshot
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.render.drawNavMap
import com.highwaydash.app.ui.render.drawRaceScene
import com.highwaydash.app.ui.render.drawRearView
import com.highwaydash.app.ui.theme.Hd
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun RaceScreen(
    course: Track,
    car: CarSpec,
    weather: WeatherType,
    traffic: TrafficLevel,
    driver: DriverSpec,
    tuning: Tuning,
    paint: PaintSpec,
    runKey: Int,
    /** v0.4.0: 차고에서 장착한 타이어. */
    tire: TireType = TireType.ALL_SEASON,
    /** v0.4.0: 정비소에서 사 둔 보조 아이템 재고(퀵 슬롯에 ×N 으로 보인다). */
    stock: Map<ItemType, Int> = emptyMap(),
    /** 아이템 1개 사용 요청(재고 −1 저장은 호출한 쪽이 한다). */
    onUseItem: (ItemType) -> Unit = {},
    /** v0.5.0: 타임 어택 베스트 런 고스트(있으면 함께 달린다). */
    ghost: GhostRun? = null,
    /** v0.5.0: 일일 챌린지 날짜 키(결과에 남긴다). */
    dailyKey: String? = null,
    /** v0.5.0: 뒤로가기·백그라운드 전환에서 올라오는 일시정지 신호(값이 바뀌면 멈춘다). */
    pauseSignal: Int = 0,
    /** v0.7.0: 일시정지 메뉴에서 쓸 드라이브 BGM 플레이어. */
    bgm: BgmPlayer? = null,
    onFinish: (com.highwaydash.app.game.RaceResult, GhostRun?) -> Unit,
    onExit: () -> Unit,
) {
    val sim = remember(runKey) {
        RaceSim(
            course, car, weather, traffic,
            seed = System.nanoTime(), driver = driver, tuning = tuning, tire = tire,
            // v0.5.0: 이번 주행 궤적을 모아 최고 기록이면 고스트로 저장한다.
            collectGhost = true,
        )
    }
    val textMeasurer = rememberTextMeasurer()
    val context = LocalContext.current

    var frame by remember { mutableLongStateOf(0L) }
    var hudTick by remember { mutableIntStateOf(0) }
    // v0.8.0: 속도계는 매 프레임 표본을 그대로 보여 준다(스무딩·지연 없음).
    // 값이 바뀌었을 때만 컴포즈 상태를 갱신해 숫자가 15Hz 가 아니라 화면 주기로 따라온다.
    val speedo = remember(runKey) { Speedometer(sim.speed) }
    var hudSpeedKmh by remember(runKey) { mutableIntStateOf(speedo.shownKmh) }
    var paused by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var glView by remember { mutableStateOf<HighwayGlView?>(null) }
    var glFailed by remember { mutableStateOf(false) }
    var sceneReady by remember(runKey) { mutableStateOf(false) }
    // v0.9.2: 1인칭 ↔ 3인칭 시점. 기본은 3인칭이고, 마지막 선택을 앱이 켜져 있는 동안 기억한다.
    var firstPerson by remember(runKey) {
        mutableStateOf(CameraMode.lastFirstPerson)
    }
    fun toggleView() {
        firstPerson = CameraMode.next(firstPerson)
        CameraMode.lastFirstPerson = firstPerson
    }

    LaunchedEffect(runKey) {
        // GL 스레드가 도로·경치 메시를 만드는 동안 짧게 안내(실제 첫 프레임까지 수백 ms~2s)
        delay(1600)
        sceneReady = true
    }

    // v0.9.6: 좌/우 버튼을 따로 기억한다. 예전에는 steerHold 하나를 공유해
    // 양쪽을 동시에 누른 상태에서 한쪽을 떼면 다른 쪽을 누르고 있어도 조향이 0이 됐다.
    var leftHold by remember { mutableStateOf(false) }
    var rightHold by remember { mutableStateOf(false) }
    var dragSteer by remember { mutableDoubleStateOf(0.0) }
    var brakeHold by remember { mutableDoubleStateOf(0.0) }
    var nitroHold by remember { mutableStateOf(false) }
    val appliedPaint = remember { arrayOfNulls<PaintSpec>(1) }

    // ---- v0.5.0 뒤로가기·앱 백그라운드 → 주행을 닫지 않고 일시정지 메뉴로
    // (이미 지나간 신호로 새 주행이 시작하자마자 멈추지 않도록, 이번 주행의 마지막 신호를 기억한다)
    var handledPauseSignal by remember(runKey) { mutableIntStateOf(pauseSignal) }
    LaunchedEffect(pauseSignal) {
        if (pauseSignal != handledPauseSignal) {
            handledPauseSignal = pauseSignal
            if (!finished) paused = true
        }
    }

    LaunchedEffect(runKey) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                var dt = (now - last) / 1_000_000_000.0
                last = now
                if (dt > 0.05) dt = 0.05
                if (!paused && !finished && (sceneReady || glFailed)) {
                    val buttonSteer = (if (rightHold) 1.0 else 0.0) -
                        (if (leftHold) 1.0 else 0.0)
                    val steer = (buttonSteer + dragSteer).coerceIn(-1.0, 1.0)
                    // v0.9.6: 프레임이 길어지면(저프레임·일시 멈춤 복귀) 1/60초 단위로
                    // 나눠 시뮬레이션한다. 한 번에 0.05초를 밀면 고속에서 5m씩 점프해
                    // 충돌·아이템·차선 변경 판정이 프레임률에 따라 달라졌다.
                    val steps = kotlin.math.ceil(dt / (1.0 / 60.0)).toInt().coerceIn(1, 3)
                    val subDt = dt / steps
                    repeat(steps) {
                        sim.step(subDt, Input(steer = steer, brake = brakeHold, nitro = nitroHold))
                    }
                }
                // v0.8.0: 이번 프레임 속도를 바로 계기판에 올린다(가감속이 즉시 보인다).
                if (HudCadence.shouldSampleSpeed(frame) && speedo.sample(sim.speed) &&
                    hudSpeedKmh != speedo.shownKmh
                ) {
                    hudSpeedKmh = speedo.shownKmh
                }
                frame++
                // v0.5.0 고스트(베스트 런) 위치: 지난 최고 기록의 시간대별 위치를 그대로 따라간다.
                // v0.9.6: 고스트 표본은 페널티 포함 totalTime 축이다.
                val ghostPose = ghost?.poseAt(sim.totalTime)
                // OpenGL 렌더러에 이번 프레임 상태를 넘긴다(불변 스냅샷).
                glView?.pushState(
                    GlFrameState(
                        s = sim.s,
                        lateral = sim.lateral,
                        speedKmh = sim.speedKmh,
                        nitro = sim.nitro,
                        nitroActive = sim.nitroActive,
                        braking = brakeHold > 0.15 || sim.speed < 2.0,
                        elapsed = sim.elapsed,
                        // 돌발 폭우·눈보라·야간 터널이 걸린 구간은 그 날씨로 그린다.
                        weather = sim.weatherNow,
                        traffic = sim.traffic.map {
                            // v0.6.0: 실제 감속 중인 차는 후미등(제동등)을 밝힌다
                            TrafficSnapshot(it.s, it.laneF, it.kind, it.colorSeed, it.braking)
                        },
                        items = sim.items.map { ItemSnapshot(it.s, it.lateral, it.type) },
                        shake = sim.shake,
                        curveLoad = sim.curveLoad(),
                        status = sim.status,
                        ghost = ghostPose?.let { GhostSnapshot(it.s, it.lateral, ghost.carId) },
                        night = sim.nightNow,
                        headlights = sim.headlightsOn,
                        // v0.9.2: 운전석 시점이면 렌더러가 카메라를 차 안으로 옮기고 내 차를 숨긴다.
                        firstPerson = firstPerson,
                    )
                )
                // v0.9.0: 결승선을 지나 빠져나가는 주행이 끝났을 때만 결과 화면으로 넘긴다.
                if (sim.finishSettled) finished = true
                // v0.8.0: 룸미러·미니맵 캔버스는 2프레임(60fps 기기에서 30Hz)마다 갱신한다
                // (v0.7.0 은 4프레임 = 15Hz 라 바늘이 눈에 띄게 끊겼다).
                if (HudCadence.shouldTickCanvas(frame)) hudTick++
            }
        }
    }

    LaunchedEffect(finished) {
        if (finished) {
            // v0.9.0: 결승선 이후 ~1.8초는 이미 차가 달려 빠져나갔다. 남은 전환만 짧게 둔다.
            delay(700)
            val result = ResultCalculator.from(
                sim,
                ghostDelta = ghost?.finishDelta(sim.totalTime),
                dailyKey = dailyKey,
            )
            val run = GhostRecorder.of(
                trackId = course.id,
                carId = sim.car.id,
                carName = sim.car.name,
                timeSeconds = sim.totalTime,
                samples = sim.trajectory,
            )
            onFinish(result, run)
        }
    }

    Box(Modifier.fillMaxSize()) {
        // ---------- OpenGL ES 2.0 3D 장면
        if (!glFailed) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    // 뷰 생성 자체가 실패해도(EGL 초기화 예외 등) 앱을 죽이지 않고 2D 로 넘긴다.
                    val view = runCatching { HighwayGlView(ctx) }.getOrNull()
                    if (view == null) {
                        val placeholder = android.view.View(ctx)
                        placeholder.post { glFailed = true }
                        placeholder
                    } else {
                        view.onFailure = { glFailed = true }
                        runCatching { view.setScene(course, car, paint, tuning) }
                            .onFailure { glFailed = true }
                        appliedPaint[0] = paint
                        glView = view
                        view
                    }
                },
                update = { view ->
                    if (view is HighwayGlView && appliedPaint[0] != paint) {
                        view.setPaint(paint)
                        appliedPaint[0] = paint
                    }
                },
            )
        } else {
            // GL을 쓸 수 없는 기기: 기존 Compose 캔버스 렌더러로 그대로 플레이
            Canvas(Modifier.fillMaxSize().background(Hd.Bg)) {
                frame
                val ghostPose = ghost?.poseAt(sim.totalTime)
                drawRaceScene(
                    sim, sim.elapsed, textMeasurer,
                    ghostS = ghostPose?.s,
                    ghostLateral = ghostPose?.lateral ?: 0.0,
                    firstPerson = firstPerson,
                )
            }
        }

        // ---------- 터치 조향(화면 어디를 좌우로 끌어도 조향)
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    val maxAcc = (size.width * 0.11f).coerceAtLeast(1f)
                    var acc = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            acc = 0f
                            dragSteer = 0.0
                        },
                        onDragEnd = { dragSteer = 0.0 },
                        onDragCancel = { dragSteer = 0.0 },
                        onHorizontalDrag = { change, amount ->
                            acc = (acc + amount).coerceIn(-maxAcc, maxAcc)
                            dragSteer = (acc / maxAcc).coerceIn(-1f, 1f).toDouble()
                            change.consume()
                        },
                    )
                }
        )

        // ---------- 3D 메시 준비 안내
        if (!glFailed && !sceneReady) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xE6050A12)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("3D 서킷을 준비하고 있습니다", color = Hd.Text, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "OpenGL ES 2.0 · 도로·경치 메시 생성 중",
                        color = Hd.Muted,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier
                            .width(180.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Hd.Stroke)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.7f)
                                .fillMaxHeight()
                                .background(Brush.horizontalGradient(listOf(Hd.Cyan, Hd.Violet)))
                        )
                    }
                }
            }
        }

        // ---------------- 상단 HUD — 속도 · 룸미러 · 경과 (한 줄)
        // v0.9.1: 드라이버 PiP 카드를 빼고 속도를 키웠다. 날씨·차선·노면·야간·돌발·고스트·보조
        // 배지는 아래 한 줄로 합쳐 시야를 가리지 않게 했다(넘치면 옆으로 밀린다).
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp)
        ) {
            val hudW = LocalConfiguration.current.screenWidthDp
            val compact = hudW < 350
            val mirrorW = if (compact) 104.dp else 124.dp
            val mirrorH = if (compact) 34.dp else 40.dp
            val speedSp = if (compact) 30 else 36
            Row(verticalAlignment = Alignment.CenterVertically) {
                // ---- 왼쪽: 속도
                Column(Modifier.weight(1f)) {
                    Text(
                        "$hudSpeedKmh",
                        color = Hd.Text,
                        fontSize = speedSp.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                    Text("km/h", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                // ---- 가운데: 후방 룸미러
                Box(
                    Modifier
                        .width(mirrorW)
                        .height(mirrorH)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Hd.Stroke.copy(alpha = 0.8f), RoundedCornerShape(10.dp)),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        frame
                        drawRearView(sim, sim.elapsed, hudTick, paint)
                    }
                }
                // ---- 오른쪽: 경과 + 일시정지
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                formatTime(sim.totalTime),
                                color = Hd.Text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                            )
                            Text("경과", color = Hd.Muted, fontSize = 9.sp)
                        }
                        Spacer(Modifier.width(7.dp))
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Hd.Surface.copy(alpha = 0.75f))
                                .border(1.dp, Hd.Stroke, RoundedCornerShape(13.dp))
                                .pointerInput(Unit) { detectTapGestures { paused = !paused } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (paused) "▶" else "❚❚", color = Hd.Text, fontSize = 14.sp)
                        }
                    }
                }
            }

            // ---- 한 줄 요약 배지 (날씨 · 차선 · 노면 · 야간 · 돌발 · 고스트 · 보조)
            Spacer(Modifier.height(7.dp))
            val hazardNow = sim.hazardNow
            val ghostDelta = ghost?.deltaAt(sim.totalTime, sim.s)
            val chips = RaceHud.chips(
                weatherIcon = sim.weatherNow.icon,
                weatherLabel = sim.weatherNow.label,
                lanes = sim.lanesNow.roundToInt(),
                baseLanes = sim.track.lanes,
                unpaved = sim.unpavedNow,
                surfaceIcon = sim.surfaceNow.icon,
                surfaceLabel = sim.surfaceNow.label,
                night = sim.nightNow,
                headlightsOn = sim.headlightsOn,
                hazardText = hazardNow?.let {
                    "${it.kind.icon} ${it.kind.label} " + NumFmt.int(it.remaining(sim.s)) + "m"
                },
                ghostText = ghostDelta?.let { d ->
                    if (d <= 0.0) "👻 " + NumFmt.fixed(-d, 1) + "초 앞섬"
                    else "👻 " + NumFmt.fixed(d, 1) + "초 뒤짐"
                },
                ghostAhead = (ghostDelta ?: 0.0) <= 0.0,
                assists = activeAssistBadges(sim).map { it.first },
                // v0.9.4: 주행 중에도 HUD 한 줄에서 1탭으로 BGM 온/오프
                bgmOn = bgm?.enabled,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (chip in chips) {
                    HudChip(
                        chip = chip,
                        onClick = when (chip.tone) {
                            RaceHud.Tone.NIGHT -> { { sim.toggleHeadlights() } }
                            RaceHud.Tone.BGM -> bgm?.let { p -> { p.toggleEnabled() } }
                            else -> null
                        },
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            ProgressBar(sim.progress, sim.remaining, course)
        }

        // ---------------- 우상단 내비 미니맵 (상단 HUD 아래, 조금 작고 반투명하게)
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 132.dp, end = 12.dp),
        ) {
            Canvas(Modifier.width(96.dp).height(124.dp)) {
                hudTick
                drawNavMap(sim, textMeasurer, hudTick)
            }
        }

        // ---------------- 중앙 이벤트 / 차선 안내
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 136.dp, end = 108.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val nextLane = sim.track.laneTransitionNear(sim.s, 260.0)
            if (nextLane != null && !finished) {
                val dist = (nextLane.s - sim.s).coerceAtLeast(0.0)
                val laneText = if (nextLane.narrows) {
                    "차선 감소 ${nextLane.fromLanes.roundToInt()}→${nextLane.toLanes.roundToInt()} · ${dist.roundToInt()}m"
                } else {
                    "차선 증가 ${nextLane.fromLanes.roundToInt()}→${nextLane.toLanes.roundToInt()} · ${dist.roundToInt()}m"
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (nextLane.narrows) Color(0x99B45309) else Color(0x991D4ED8)
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        laneText,
                        color = Color(0xFFFFF7E6),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            val showEvent = sim.elapsed - sim.lastEventAt < 1.3
            if (showEvent) {
                val color = when (sim.lastEventKind) {
                    EventKind.NEAR_MISS -> Hd.Cyan
                    EventKind.COLLISION -> Hd.Red
                    EventKind.WALL -> Hd.Red
                    EventKind.TOW -> Hd.Amber
                    EventKind.COIN -> Hd.Amber
                    EventKind.REPAIR -> Hd.Green
                    EventKind.TURBO -> Hd.Cyan
                    EventKind.LANE -> Hd.Amber
                    EventKind.ASSIST -> Hd.Violet
                    EventKind.HAZARD -> Hd.Amber
                    EventKind.NONE -> Hd.Text
                }
                Text(
                    sim.lastEvent,
                    color = color,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                )
            }
            if (sim.combo >= 2) {
                Spacer(Modifier.height(4.dp))
                Text("콤보 ×${sim.combo}", color = Hd.Violet, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            if (sim.status == RaceStatus.TOWING) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "긴급 견인 중… +10초",
                    color = Hd.Amber,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                )
            } else if (sim.curveLoad() > 1.05 && sim.speed > 18) {
                Spacer(Modifier.height(10.dp))
                Text("곡선 감속!", color = Hd.Red, fontSize = 17.sp, fontWeight = FontWeight.Black)
            }
        }

        // ---------------- 하단 계기 + 조작 (내비게이션 바 위)
        // v0.9.1: 아이템 → 상태 띠(드라이버·코인·추월·내구·니트로) → 조작 버튼 순서로 세 줄만 둔다.
        // 길게 설명하던 안내 문구와 조향 게이지는 뺐다(도움말 시트에 정리).
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp)
        ) {
            // ---- v0.4.0 보유 아이템 퀵 슬롯: 터치 한 번으로 즉시 발동, ×N 은 남은 개수
            val slots = ItemShop.items.filter { (stock[it] ?: 0) > 0 }
            if (slots.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (type in slots) {
                        val n = stock[type] ?: 0
                        val tint = Color(type.color)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x99060A12))
                                .border(1.2.dp, tint.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                                .pointerInput(type, n, paused, finished) {
                                    detectTapGestures {
                                        if (!paused && !finished && n > 0 &&
                                            sim.activateItem(type)
                                        ) {
                                            onUseItem(type)
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(type.icon, fontSize = 11.sp, maxLines = 1)
                                    Text(
                                        " ×$n",
                                        color = tint,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 1,
                                    )
                                }
                                Text(
                                    ItemShop.shortLabel(type),
                                    color = Hd.Text,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // ---- 상태 띠: 드라이버 · 코인 · 추월 · 내구 · 니트로
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x99060A12))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DriverAvatar(driver, 30.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${driver.name} · ${driver.passive.icon} ${driver.passiveText}",
                        color = driver.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "코인 ${sim.coins} · 추월 ${sim.nearMisses}",
                        color = Hd.Muted,
                        fontSize = 10.sp,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.width(104.dp)) {
                    MiniGauge(
                        "내구",
                        (sim.hp / sim.maxHp).toFloat(),
                        if (sim.hp > sim.maxHp * 0.4) Hd.Green else Hd.Red,
                    )
                    Spacer(Modifier.height(5.dp))
                    MiniGauge("니트로", sim.nitro.toFloat(), Hd.Cyan)
                }
                // v0.9.2: 1인칭 ↔ 3인칭 시점 전환 — 한 손으로 누를 수 있게 엄지 근처(하단 띠)에 둔다.
                Spacer(Modifier.width(8.dp))
                ViewToggleButton(firstPerson, ::toggleView)
            }
            Spacer(Modifier.height(10.dp))

            // ---- 조작 버튼 (좌 · 제동 · 니트로 · 우)
            Row(
                Modifier.fillMaxWidth().height(84.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HoldButton("◀", "좌", Hd.Cyan, Modifier.weight(1f)) { leftHold = it }
                HoldButton("제동", "BRAKE", Hd.Red, Modifier.width(74.dp)) { brakeHold = if (it) 1.0 else 0.0 }
                HoldButton(
                    "니트로",
                    if (sim.nitro > 0.05) "BOOST" else "충전",
                    if (sim.nitro > 0.05) Hd.Violet else Hd.Muted,
                    Modifier.width(78.dp),
                ) { nitroHold = it }
                HoldButton("▶", "우", Hd.Cyan, Modifier.weight(1f)) { rightHold = it }
            }
        }


        // ---------------- 일시정지
        if (paused && !finished) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xCC050A12))
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 20.dp),
                ) {
                    Text("일시정지", color = Hd.Text, fontSize = 28.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${course.fromName} → ${course.toName} · ${course.label}",
                        color = Hd.Muted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(20.dp))
                    PrimaryButton2("계속 달리기", { paused = false }, Hd.Green)
                    Spacer(Modifier.height(10.dp))
                    GhostButton2("레이스 준비로 돌아가기", onExit)
                    // v0.7.0: 달리는 동안에도 곡을 바꿀 수 있게 일시정지 메뉴에 BGM 조작을 둔다.
                    if (bgm != null) {
                        Spacer(Modifier.height(14.dp))
                        BgmPanel(
                            player = bgm,
                            compact = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                        )
                    }
                }
            }
        }

        // ---------------- 완주 연출
        if (finished) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xB3050A12)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DriverAvatar(driver, 84.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("결승선 통과", color = Hd.Text, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(8.dp))
                    Text(formatTime(sim.totalTime), color = Hd.Amber, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "\u201C${driver.quoteFinish}\u201D",
                        color = driver.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 28.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("결과 정리 중…", color = Hd.Muted, fontSize = 13.sp)
                }
            }
        }
    }
}

/**
 * v0.3.6: 탑승 중인 드라이버를 보여 주는 좌상단 작은 화면(PiP) 카드.
 *
 * 드라이버 선택 화면·하단 계기와 같은 초상화 리소스([DriverSpec.portrait])를 쓰고,
 * 둥근 사각 프레임 + 이니셜 대체 + 이름 띠 + 패시브 배지로 작은 크기에서도 누가 타고
 * 있는지 한눈에 보이게 한다. 리소스가 없으면(무명 드라이버) 이니셜로 대체한다.
 */
@Composable
fun DriverPipCard(driver: DriverSpec, size: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val resId = remember(driver.portrait) {
        if (driver.portrait.isBlank()) 0
        else context.resources.getIdentifier(driver.portrait, "drawable", context.packageName)
    }
    val radius = size * 0.24f
    val shape = RoundedCornerShape(radius)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(driver.accent.copy(alpha = 0.22f))
            .border(1.5.dp, driver.accent.copy(alpha = 0.9f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (resId != 0) {
            Image(
                painter = painterResource(id = resId),
                contentDescription = "${driver.name} 탑승 중",
                contentScale = ContentScale.Crop,
                // 초상화(2:3)의 얼굴이 위쪽에 있어 정사각 크롭은 위쪽을 기준으로 잡는다.
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                driver.name.take(1),
                color = driver.accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
            )
        }
        // 이름 띠(아래쪽 그라데이션 + 이름)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(size * 0.42f)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xE6000000)),
                    )
                )
        )
        Text(
            driver.name,
            color = Hd.Text,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 1.dp),
            textAlign = TextAlign.Center,
        )
        // 패시브 배지(오른쪽 위)
        if (driver.hasPassive) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(Color(0xCC000000))
                    .border(1.dp, driver.accent.copy(alpha = 0.9f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(driver.passive.icon, color = driver.accent, fontSize = 7.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

/** 드라이버 초상화(원형 프레임). 리소스가 없으면 이니셜로 대체한다. */
@Composable
fun DriverAvatar(driver: DriverSpec, size: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val resId = remember(driver.portrait) {
        if (driver.portrait.isBlank()) 0
        else context.resources.getIdentifier(driver.portrait, "drawable", context.packageName)
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(driver.accent.copy(alpha = 0.25f))
            .border(2.dp, driver.accent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (resId != 0) {
            Image(
                painter = painterResource(id = resId),
                contentDescription = driver.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            Text(driver.name.take(1), color = driver.accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun ProgressBar(progress: Double, remaining: Double, course: Track) {
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0x99000000))
                .border(1.dp, Hd.Stroke.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.safeFraction())
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Hd.Cyan, Hd.Green)))
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(course.fromName, color = Hd.Muted, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "남은 " + NumFmt.fixed(remaining / 1000.0, 1) + "km / 총 " +
                    NumFmt.fixed(course.length / 1000.0, 1) + "km",
                color = Hd.Text,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(course.toName, color = Hd.Muted, fontSize = 10.sp)
        }
    }
}

/**
 * v0.9.1: 주행 중 상태 띠 안의 작은 게이지(내구도·니트로) — 폭 104dp 안에 두 줄로 들어간다.
 */
@Composable
private fun MiniGauge(label: String, value: Float, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Hd.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0x99000000))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(value.safeFraction())
                    .fillMaxHeight()
                    .background(color)
            )
        }
    }
}

/**
 * v0.9.1: 상단 한 줄 배지. 색은 [RaceHud.Tone] 으로만 정한다.
 * 야간 배지는 눌러서 헤드라이트를 켜고 끌 수 있다(onClick 이 있을 때만).
 */
@Composable
private fun HudChip(chip: RaceHud.Chip, onClick: (() -> Unit)? = null) {
    val tint = when (chip.tone) {
        // v0.9.4: BGM 스위치 — 켜짐이면 시안, 꺼짐이면 회색
        RaceHud.Tone.BGM -> if (chip.text.startsWith("🎵")) Hd.Cyan else Hd.Muted
        RaceHud.Tone.WEATHER -> Hd.Cyan
        RaceHud.Tone.LANES -> Hd.Muted
        RaceHud.Tone.LANES_WIDE -> Hd.Green
        RaceHud.Tone.SURFACE -> Hd.Amber
        RaceHud.Tone.NIGHT -> Hd.Amber
        RaceHud.Tone.HAZARD -> Hd.Amber
        RaceHud.Tone.AHEAD -> Hd.Green
        RaceHud.Tone.BEHIND -> Hd.Red
        RaceHud.Tone.ASSIST -> Hd.Violet
    }
    Box(
        Modifier
            .heightIn(min = 28.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0x99060A12))
            .border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.pointerInput(chip.text) { detectTapGestures { onClick() } } else Modifier)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            chip.text,
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * v0.9.2: 주행 중 1인칭/3인칭 시점 토글. 44dp 터치 영역을 지키고, 지금 시점을 글자로 보여 준다.
 */
@Composable
private fun ViewToggleButton(firstPerson: Boolean, onToggle: () -> Unit) {
    val tint = if (firstPerson) Hd.Violet else Hd.Cyan
    Box(
        modifier = Modifier
            .width(46.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (firstPerson) tint.copy(alpha = 0.22f) else Color(0x66060A12))
            .border(1.2.dp, tint.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
            .pointerInput(firstPerson) { detectTapGestures { onToggle() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("📷", fontSize = 13.sp, maxLines = 1)
            Text(
                CameraMode.shortLabel(firstPerson),
                color = tint,
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HoldButton(
    label: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier,
    onHold: (Boolean) -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.5.dp, color.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onHold(true)
                        tryAwaitRelease()
                        onHold(false)
                    }
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = color, fontSize = if (label.length > 1) 17.sp else 26.sp, fontWeight = FontWeight.Black)
            Text(sub, color = color.copy(alpha = 0.75f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PrimaryButton2(text: String, onClick: () -> Unit, color: Color) {
    Box(
        modifier = Modifier
            .width(220.dp)
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(color)
            .pointerInput(Unit) { detectTapGestures { onClick() } },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color(0xFF04131A), fontSize = 16.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun GhostButton2(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(220.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Hd.Surface2)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(14.dp))
            .pointerInput(Unit) { detectTapGestures { onClick() } },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Hd.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * v0.3.4: 레이아웃 비율(fillMaxWidth)에 NaN·무한대가 들어가면 Compose 가 예외로 죽는다.
 * 계기·진행률 계산이 어떤 이유로든 유한하지 않은 값을 내면 0 으로 그린다.
 */
private fun Double.safeFraction(): Float = if (isFinite()) toFloat().coerceIn(0f, 1f) else 0f

/**
 * v0.4.0: 상단 HUD 에 올릴 활성 보조 기능 배지. 아이콘·이름·남은 초를 돌려준다.
 * (배지가 4개여도 한 줄에 들어가는 길이로만 만든다.)
 */
private fun activeAssistBadges(sim: RaceSim): List<Pair<String, androidx.compose.ui.graphics.Color>> {
    val out = ArrayList<Pair<String, androidx.compose.ui.graphics.Color>>(4)
    if (sim.adasTimer > 0.0) out.add("🛡 반자율 ${ceil(sim.adasTimer).toInt()}s" to Hd.Cyan)
    if (sim.fsdTimer > 0.0) out.add("🤖 FSD ${ceil(sim.fsdTimer).toInt()}s" to Hd.Violet)
    if (sim.snowTireTimer > 0.0) out.add("❄ 스노우 ${ceil(sim.snowTireTimer).toInt()}s" to Color(0xFF7DD3FC))
    if (sim.magnetTimer > 0.0) out.add("🧲 자석 ${ceil(sim.magnetTimer).toInt()}s" to Color(0xFFFB7185))
    return out
}

private fun Float.safeFraction(): Float = if (isFinite()) coerceIn(0f, 1f) else 0f
