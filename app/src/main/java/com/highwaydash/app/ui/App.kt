package com.highwaydash.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.game.DailyChallenge
import com.highwaydash.app.game.DailyChallenges
import com.highwaydash.app.game.DailyRecord
import com.highwaydash.app.game.DriverRoster
import com.highwaydash.app.game.DriverSpec
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.ProfileFrame
import com.highwaydash.app.game.RaceResult
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.game.formatTime
import com.highwaydash.app.route.CourseSet
import com.highwaydash.app.route.DriveWorld
import com.highwaydash.app.route.Place
import com.highwaydash.app.route.PresetPlaces
import com.highwaydash.app.route.RouteRepository
import com.highwaydash.app.route.SavedRoute
import com.highwaydash.app.route.SavedRoutes
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.theme.Hd
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate

private enum class SearchTarget { FROM, TO }

/**
 * v0.9.1: 메뉴 구조를 네 탭(주행 · 차고 · 드라이버 · 기록)으로 정리했다.
 *
 * 예전에는 홈 → 준비 → 주행으로 두 번 들어가야 했고, 준비 화면에는 차량 11종·날씨·교통·BGM·
 * 튜닝이 한 줄로 길게 쌓여 있었다. 이제 홈에서 경로·코스·차·드라이버·조건을 한 화면에 보고
 * [주행 시작] 한 번으로 달린다. 설정은 🎵·ⓘ 시트로, 차고·드라이버·기록은 하단 탭으로 옮겼다.
 */
@Composable
fun HighwayDashApp() {
    val context = LocalContext.current
    val repo = remember { RouteRepository() }
    val store = remember { RecordStore(context) }
    val savedRouteStore = remember { SavedRouteStore(context) }
    val scope = rememberCoroutineScope()
    // v0.7.0: 앱에 탑재한 드라이브 BGM 플레이어(화면을 떠나도 재생 상태를 유지한다).
    val bgm = remember { BgmPlayer(context) }
    DisposableEffect(Unit) {
        onDispose { bgm.release() }
    }
    // v0.9.4: 지난번에 켜 둔 상태였으면 앱을 열자마자 이어서 튼다(끄고 나갔으면 꺼진 채).
    LaunchedEffect(Unit) { bgm.restore() }

    var screen by remember { mutableStateOf(Screen.HOME) }
    var from by remember { mutableStateOf(PresetPlaces.byName("강남역") ?: PresetPlaces.list[0]) }
    var to by remember { mutableStateOf(PresetPlaces.byName("판교") ?: PresetPlaces.list[1]) }
    var courseSet by remember { mutableStateOf<CourseSet?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchTarget by remember { mutableStateOf<SearchTarget?>(null) }
    // v0.9.1: 홈 위에 겹쳐 여는 시트(설정·BGM·도움말)
    var sheet by remember { mutableStateOf<AppSheet?>(null) }
    var car by remember { mutableStateOf(Garage.byId(store.lastCarId())) }
    var weather by remember { mutableStateOf(WeatherType.CLEAR) }
    var traffic by remember { mutableStateOf(TrafficLevel.NORMAL) }
    var result by remember { mutableStateOf<RaceResult?>(null) }
    var newRecord by remember { mutableStateOf(false) }
    var runKey by remember { mutableStateOf(0) }
    var garage by remember { mutableStateOf(store.garage()) }
    var lastReward by remember { mutableStateOf(0) }
    // v0.4.0: 사용자가 등록한 구간 목록(SharedPreferences 에 저장됨)
    var savedRoutes by remember { mutableStateOf(savedRouteStore.all()) }
    var savedFlash by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<SavedRoute?>(null) }

    // ---- v0.5.0: 타임 어택 고스트 · 일일 챌린지 · 뒤로가기 일시정지
    var timeAttack by remember { mutableStateOf(true) }
    var racePauseSignal by remember { mutableStateOf(0) }
    var dailyChallenge by remember { mutableStateOf(DailyChallenges.today()) }
    var dailyKey by remember { mutableStateOf<String?>(null) }
    var dailyRecords by remember { mutableStateOf(store.dailyRecords()) }

    val driver: DriverSpec = DriverRoster.byId(garage.driverId)
    val tuning = garage.tuningFor(car.id)
    val paint = garage.paintFor(car.id)

    // 날짜가 바뀌었거나 앱으로 돌아왔을 때 오늘의 챌린지를 새로 계산한다.
    fun refreshDaily() {
        dailyChallenge = DailyChallenges.today()
        dailyRecords = store.dailyRecords()
    }

    // v0.9.6: 코스 로딩 경합 방지. 예전에는 요청을 연달아 보내면 먼저 보낸 느린
    // 요청이 나중 결과를 덮어쓰고, loading 도 먼저 꺼졌다. 이전 작업을 취소하고,
    // 출발/도착은 호출 시점 값으로 고정하며, 완료 콜백에는 상태(courseSet)를 다시
    // 읽지 않고 결과 자체를 넘긴다.
    var loadJob by remember { mutableStateOf<Job?>(null) }

    fun loadCourses(onReady: ((CourseSet) -> Unit)? = null) {
        val fromAtCall = from
        val toAtCall = to
        loading = true
        error = null
        courseSet = null
        loadJob?.cancel()
        loadJob = scope.launch {
            val set = runCatching { repo.findCourses(fromAtCall, toAtCall) }
                .getOrElse { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    error = "경로를 불러오지 못했습니다: ${e.message}"
                    null
                }
            if (set != null) {
                courseSet = set
                selectedId = set.courses.firstOrNull()?.id
                onReady?.invoke(set)
            }
            loading = false
        }
    }

    /** 일반 구간을 고르면 일일 챌린지 모드에서 벗어난다. */
    fun leaveDaily() {
        dailyKey = null
    }

    val overlayOpen = searchTarget != null || sheet != null || deleteTarget != null

    // ---- v0.5.0 시스템 뒤로가기: 주행 중에는 일시정지 메뉴, 그 밖에는 홈으로.
    BackHandler(enabled = screen != Screen.HOME || overlayOpen) {
        when (BackRules.decide(screen, overlayOpen)) {
            BackAction.DISMISS_OVERLAY -> when {
                deleteTarget != null -> deleteTarget = null
                searchTarget != null -> searchTarget = null
                sheet != null -> sheet = null
                else -> Unit
            }
            BackAction.PAUSE_RACE -> racePauseSignal++
            BackAction.GO_HOME -> {
                sheet = null
                searchTarget = null
                deleteTarget = null
                screen = Screen.HOME
            }
        }
    }

    // ---- v0.5.0 앱이 백그라운드로 가면(ON_STOP) 주행을 자동으로 멈춘다.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, screen) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && screen == Screen.RACE) {
                racePauseSignal++
            }
            if (event == Lifecycle.Event.ON_STOP) bgm.pause()
            // v0.9.4: 돌아오면(사용자가 끈 게 아니면) BGM 을 이어서 튼다.
            if (event == Lifecycle.Event.ON_RESUME) bgm.resumeIfEnabled()
            if (event == Lifecycle.Event.ON_RESUME) refreshDaily()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val selectedTrack: Track? = courseSet?.courses?.firstOrNull { it.id == selectedId }
        ?: courseSet?.courses?.firstOrNull()
    val currentTab = MainTab.of(screen)

    Box(
        Modifier
            .fillMaxSize()
            .background(Hd.Bg)
            // 상태 표시줄만 비우고, 내비게이션 바는 화면마다 필요한 곳에서 비운다
            // (레이스 3D 화면은 내비게이션 바 뒤까지 채워 몰입감을 살린다).
            .statusBarsPadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        from = from,
                        to = to,
                        courseSet = courseSet,
                        loading = loading,
                        error = error,
                        selectedId = selectedId,
                        totalRuns = store.totalRuns(),
                        car = car,
                        driver = driver,
                        tuning = tuning,
                        tire = garage.tireFor(car.id),
                        weather = weather,
                        traffic = traffic,
                        ghostOn = timeAttack && dailyKey == null,
                        ghostTime = selectedTrack
                            ?.let { store.bestGhost(it.id)?.timeSeconds }
                            ?.takeIf { timeAttack && dailyKey == null },
                        bestTime = selectedTrack?.let { store.best(it.id)?.timeSeconds },
                        onPickFrom = { searchTarget = SearchTarget.FROM },
                        onPickTo = { searchTarget = SearchTarget.TO },
                        onSwap = {
                            val f = from
                            from = to
                            to = f
                            courseSet = null
                            leaveDaily()
                        },
                        onQuickRoute = { a, b ->
                            from = a
                            to = b
                            leaveDaily()
                            loadCourses()
                        },
                        savedRoutes = savedRoutes,
                        canSaveCurrent = SavedRoutes.canSave(from, to),
                        savedMessage = savedFlash,
                        onSaveCurrent = {
                            savedRoutes = savedRouteStore.save(
                                from, to,
                                courseSet?.courses?.firstOrNull()?.length ?: 0.0,
                            )
                            savedFlash = "내 구간에 저장했습니다"
                        },
                        onOpenSaved = { r ->
                            from = r.from
                            to = r.to
                            courseSet = null
                            leaveDaily()
                            loadCourses()
                        },
                        onDeleteSaved = { r -> deleteTarget = r },
                        onFind = {
                            leaveDaily()
                            loadCourses()
                        },
                        onSelectCourse = { selectedId = it.id },
                        onStart = {
                            if (selectedTrack != null) {
                                runKey++
                                screen = Screen.RACE
                            }
                        },
                        onGarage = { screen = Screen.GARAGE },
                        onDriver = { screen = Screen.DRIVER },
                        onOpenBgm = { sheet = AppSheet.BGM },
                        onOpenConditions = { sheet = AppSheet.CONDITIONS },
                        onOpenHelp = { sheet = AppSheet.HELP },
                        // ---- v0.5.0 일일 챌린지
                        daily = dailyChallenge,
                        dailyBest = dailyRecords.firstOrNull { it.dateKey == dailyChallenge.dateKey },
                        dailyStreak = store.dailyStreak(LocalDate.now().toEpochDay()),
                        dailyLoading = loading,
                        onDailyStart = {
                            val target = dailyChallenge
                            from = target.from
                            to = target.to
                            car = Garage.byId(target.carId)
                            store.saveLastCar(car.id)
                            weather = target.weather
                            traffic = target.traffic
                            dailyKey = target.dateKey
                            loadCourses { set ->
                                val courses = set.courses
                                if (courses.isEmpty()) {
                                    dailyKey = null
                                    error = "오늘의 챌린지 코스를 만들지 못했습니다. 잠시 후 다시 시도해 주세요."
                                } else {
                                    selectedId = courses.getOrNull(target.courseIndex)?.id ?: courses.first().id
                                    runKey++
                                    screen = Screen.RACE
                                }
                            }
                        },
                    )

                    Screen.GARAGE -> GarageScreen(
                        garage = garage,
                        selectedCar = car,
                        onSelectCar = {
                            car = it
                            store.saveLastCar(it.id)
                        },
                        onChange = {
                            garage = it
                            store.saveGarage(it)
                        },
                    )

                    Screen.DRIVER -> DriverSelectScreen(
                        garage = garage,
                        onEquip = { id ->
                            garage = garage.withDriver(id)
                            store.saveGarage(garage)
                        },
                        onFrame = { id, f ->
                            garage = garage.withFrame(id, f)
                            store.saveGarage(garage)
                        },
                        onTitle = { id, t ->
                            garage = garage.withTitle(id, t)
                            store.saveGarage(garage)
                        },
                        onVisor = { id, v ->
                            garage = garage.withVisor(id, v)
                            store.saveGarage(garage)
                        },
                    )

                    Screen.RECORDS -> RecordsScreen(
                        records = store.all(),
                        daily = dailyRecords,
                        totalRuns = store.totalRuns(),
                    )

                    Screen.RACE -> {
                        val track = selectedTrack
                        if (track == null) {
                            MissingCourse { screen = Screen.HOME }
                        } else {
                            // 이번 주행의 고스트는 시작 시점의 최고 기록으로 고정한다(주행 중에 바뀌지 않게).
                            val ghostRun = remember(runKey, timeAttack, dailyKey, track.id) {
                                if (timeAttack && dailyKey == null) store.bestGhost(track.id) else null
                            }
                            RaceScreen(
                                course = track,
                                car = car,
                                weather = weather,
                                traffic = traffic,
                                driver = driver,
                                tuning = tuning,
                                paint = paint,
                                bgm = bgm,
                                runKey = runKey,
                                tire = garage.tireFor(car.id),
                                stock = garage.ownedItems,
                                onUseItem = { type ->
                                    garage.useItem(type)?.let {
                                        garage = it
                                        store.saveGarage(it)
                                    }
                                },
                                // v0.5.0: 타임 어택이면 코스 베스트 런을 고스트로 함께 달린다.
                                ghost = ghostRun,
                                dailyKey = dailyKey,
                                pauseSignal = racePauseSignal,
                                onFinish = { r, ghostRun ->
                                    result = r
                                    newRecord = store.save(r, ghostRun)
                                    if (r.dailyKey != null) {
                                        store.saveDaily(r)
                                        dailyRecords = store.dailyRecords()
                                    }
                                    val (updated, reward) = store.awardRun(r)
                                    garage = updated
                                    lastReward = reward
                                    screen = Screen.RESULT
                                },
                                onExit = { screen = Screen.HOME },
                            )
                        }
                    }

                    Screen.RESULT -> {
                        val r = result
                        if (r == null) {
                            MissingCourse { screen = Screen.HOME }
                        } else {
                            ResultScreen(
                                result = r,
                                newRecord = newRecord,
                                best = store.best(r.trackId),
                                driver = driver,
                                reward = lastReward,
                                dailyBest = r.dailyKey?.let { key -> dailyRecords.firstOrNull { it.dateKey == key } },
                                onRetry = {
                                    runKey++
                                    screen = Screen.RACE
                                },
                                onGarage = { screen = Screen.GARAGE },
                                onHome = {
                                    leaveDaily()
                                    screen = Screen.HOME
                                },
                            )
                        }
                    }
                }
            }

            // ---- 하단 탭 (주행·결과 화면에서는 감춘다) + 오른쪽 BGM 스위치
            if (currentTab != null) {
                BottomBar(
                    current = currentTab,
                    onSelect = { screen = MainTab.screenOf(it) },
                    bgm = bgm,
                    onOpenBgm = { sheet = AppSheet.BGM },
                )
            }
        }

        searchTarget?.let { target ->
            SearchOverlay(
                title = if (target == SearchTarget.FROM) "출발지 선택" else "도착지 선택",
                current = if (target == SearchTarget.FROM) from else to,
                repo = repo,
                onPick = { place ->
                    if (target == SearchTarget.FROM) from = place else to = place
                    courseSet = null
                    searchTarget = null
                },
                // v0.7.0: 해외 드라이브 명소 — 출발·도착을 한 번에 정하고 바로 경로를 찾는다.
                onPickSpot = { a, b ->
                    from = a
                    to = b
                    courseSet = null
                    searchTarget = null
                    leaveDaily()
                    loadCourses()
                },
                onDismiss = { searchTarget = null },
            )
        }

        // ---- v0.9.1 시트: 설정·BGM·도움말
        sheet?.let { open ->
            when (open) {
                AppSheet.BGM -> BgmSheet(bgm) { sheet = null }
                AppSheet.CONDITIONS -> ConditionsSheet(
                    weather = weather,
                    traffic = traffic,
                    timeAttack = timeAttack && dailyKey == null,
                    hasGhost = selectedTrack?.let { store.bestGhost(it.id) } != null,
                    locked = dailyKey != null,
                    onWeather = { weather = it },
                    onTraffic = { traffic = it },
                    onTimeAttack = { timeAttack = it },
                    onDismiss = { sheet = null },
                )
                AppSheet.HELP -> HelpSheet { sheet = null }
            }
        }

        // v0.4.0: 저장 구간 삭제 확인 — 한 번 더 물어보고 지운다.
        deleteTarget?.let { target ->
            ConfirmDialog(
                title = "저장 구간 삭제",
                message = "${target.label} 구간을 내 저장 목록에서 지웁니다.\n주행 기록과 코인은 그대로 남습니다.",
                confirmLabel = "삭제",
                confirmColor = Hd.Red,
                onConfirm = {
                    savedRoutes = savedRouteStore.remove(target.id)
                    savedFlash = "저장 구간을 지웠습니다"
                    deleteTarget = null
                },
                onDismiss = { deleteTarget = null },
            )
        }

        // 저장/삭제 알림은 2초 뒤 스스로 사라진다.
        LaunchedEffect(savedFlash) {
            if (savedFlash != null) {
                delay(2000)
                savedFlash = null
            }
        }
    }
}

// --------------------------------------------------------------------- 공통

@Composable
internal fun MissingCourse(onHome: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("코스를 먼저 선택해 주세요.", color = Hd.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        PrimaryButton("코스 고르러 가기", onHome)
    }
}

// --------------------------------------------------------------------- 공통

@Composable
internal fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color = Hd.Cyan,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (enabled) Brush.horizontalGradient(listOf(color, color.copy(alpha = 0.72f)))
                else Brush.horizontalGradient(listOf(Hd.Surface2, Hd.Surface2))
            )
            .then(if (enabled) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) Color(0xFF04131A) else Hd.Muted,
            fontSize = 17.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
internal fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Hd.Text,
) {
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Hd.Surface2)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

// --------------------------------------------------------------------- 결과

@Composable
private fun ResultScreen(
    result: RaceResult,
    newRecord: Boolean,
    best: RaceRecord?,
    driver: DriverSpec,
    reward: Int,
    dailyBest: DailyRecord?,
    onRetry: () -> Unit,
    onGarage: () -> Unit,
    onHome: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(10.dp))
        DriverAvatar(driver, 76.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            if (result.finished) "완주!" else "주행 종료",
            color = Hd.Text,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
        )
        Text(
            "${result.fromName} → ${result.toName} · ${result.carName} · ${result.driverName}",
            color = Hd.Muted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        if (result.finished && driver.quoteFinish.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "\u201C${driver.quoteFinish}\u201D",
                color = driver.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(16.dp))
        ResultGradeBadge(result.grade)
        if (newRecord && result.finished) {
            Spacer(Modifier.height(10.dp))
            InfoChip("🏅 코스 신기록", Hd.Amber, filled = true)
        }
        if (result.dailyKey != null) {
            Spacer(Modifier.height(10.dp))
            InfoChip("🗓 일일 챌린지 ${result.dailyKey}", Hd.Violet, filled = true)
        }
        Spacer(Modifier.height(20.dp))
        Text(formatTime(result.timeSeconds), color = Hd.Text, fontSize = 44.sp, fontWeight = FontWeight.Black)
        Text(
            "기준 ${formatTime(result.parSeconds)} · 페널티 +${NumFmt.int(result.penaltySeconds)}초",
            color = Hd.Muted,
            fontSize = 12.sp,
        )
        // v0.5.0 타임 어택: 고스트와의 결승 차이
        val ghostDelta = result.ghostDelta
        if (ghostDelta != null) {
            Spacer(Modifier.height(8.dp))
            val ahead = ghostDelta < 0.0
            InfoChip(
                text = if (ahead) "👻 고스트보다 ${NumFmt.fixed(-ghostDelta, 1)}초 빠름"
                else "👻 고스트보다 ${NumFmt.fixed(ghostDelta, 1)}초 느림",
                color = if (ahead) Hd.Green else Hd.Red,
                filled = true,
            )
        }
        Spacer(Modifier.height(16.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Hd.Surface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ResultRow("평균 속도", NumFmt.int(result.avgSpeedKmh) + " km/h")
            ResultRow("최고 속도", NumFmt.int(result.topSpeedKmh) + " km/h")
            ResultRow("아슬아슬 추월", "${result.nearMisses}회 (최대 콤보 ${result.bestCombo})", Hd.Cyan)
            ResultRow("충돌", "${result.collisions}회", if (result.collisions > 5) Hd.Red else Hd.Text)
            ResultRow("코인", "${result.coins}개", Hd.Amber)
            ResultRow("긴급 견인", "${result.tows}회", if (result.tows > 0) Hd.Red else Hd.Text)
            ResultRow("점수", "${result.score}", Hd.Violet)
            ResultRow("차선 구성", result.laneSummary, Hd.Cyan)
            if (result.hazardSummary.isNotBlank()) {
                ResultRow("돌발 구간", result.hazardSummary, Hd.Amber)
            }
            ResultRow("획득 코인", "+${result.coins} CR", Hd.Amber)
            if (reward > 0) {
                ResultRow("주행 보상", "+$reward CR", Hd.Amber)
            }
            if (best != null) {
                ResultRow("코스 최고 기록", formatTime(best.timeSeconds), Hd.Amber)
            }
            if (dailyBest != null) {
                ResultRow("오늘의 챌린지 기록", formatTime(dailyBest.timeSeconds), Hd.Violet)
            }
        }

        Spacer(Modifier.height(16.dp))
        if (result.grade == "S") {
            Text("완벽한 주행입니다. 곡선 감속과 추월 타이밍이 모두 정확했습니다.", color = Hd.Amber, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
        }
        PrimaryButton("다시 달리기  ↻", onRetry, color = Hd.Green)
        Spacer(Modifier.height(10.dp))
        GhostButton("차고에서 튜닝하기", onGarage, modifier = Modifier.fillMaxWidth(), color = Hd.Amber)
        Spacer(Modifier.height(8.dp))
        GhostButton("코스 다시 고르기", onHome, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun ResultRow(label: String, value: String, valueColor: Color = Hd.Text) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Hd.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = valueColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

// --------------------------------------------------------------------- 검색

@Composable
private fun SearchOverlay(
    title: String,
    current: Place,
    repo: RouteRepository,
    onPick: (Place) -> Unit,
    onPickSpot: (Place, Place) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // v0.7.0: 국가 필터 — 전 세계(국가 무관) 또는 특정 국가 안에서만 찾는다.
    var country by remember { mutableStateOf(DriveWorld.allCountries) }
    val scope = rememberCoroutineScope()

    fun search() {
        if (query.isBlank()) return
        loading = true
        failed = false
        scope.launch {
            val r = runCatching { repo.searchPlaces(query, country.code) }.getOrNull()
            failed = r == null
            results = r ?: emptyList()
            loading = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xEE050A12))) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Hd.Text, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                GhostButton("닫기", onDismiss)
            }
            Spacer(Modifier.height(6.dp))
            Text("현재: ${current.name}", color = Hd.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            // ---- 국가 선택 (전 세계 + 주요 국가)
            Text("검색 국가", color = Hd.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                item {
                    CountryChip(DriveWorld.allCountries.label, country.code == null) {
                        country = DriveWorld.allCountries
                    }
                }
                items(DriveWorld.countries) { c ->
                    CountryChip(c.label, country.code == c.code) { country = c }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        if (country.code == null) "도시·지명 검색 (예: 교토, Nice, Amalfi)"
                        else "${country.name} 안에서 검색 (예: 도쿄, 오사카)",
                        color = Hd.Muted,
                        fontSize = 14.sp,
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Hd.Cyan,
                    unfocusedBorderColor = Hd.Stroke,
                    focusedTextColor = Hd.Text,
                    unfocusedTextColor = Hd.Text,
                    cursorColor = Hd.Cyan,
                ),
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(
                    text = if (loading) "검색 중…" else if (country.code == null) "🌏 전 세계 검색" else "${country.flag} ${country.name} 검색",
                    onClick = { search() },
                    enabled = !loading && query.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
            }
            if (failed) {
                Spacer(Modifier.height(8.dp))
                Text("검색에 실패했습니다. 아래 빠른 선택을 이용하세요.", color = Hd.Amber, fontSize = 12.sp)
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (results.isNotEmpty()) {
                    item {
                        Text(
                            "검색 결과 · ${if (country.code == null) "전 세계" else country.name}",
                            color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                    items(results) { p ->
                        PlaceResultRow(p) { onPick(p) }
                    }
                }
                // v0.7.0: 해외 인기 드라이브 명소 프리셋(국가를 고르면 그 나라만)
                val spots = DriveWorld.spots.filter { country.code == null || it.countryCode == country.code }
                if (spots.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text("🌏 해외 드라이브 명소", color = Hd.Violet, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    items(spots) { spot ->
                        DriveSpotRow(spot) { onPickSpot(spot.from, spot.to) }
                    }
                }
                item { Text("빠른 선택", color = Hd.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                items(PresetPlaces.list) { p ->
                    PlaceResultRow(p) { onPick(p) }
                }
            }
        }
    }
}

@Composable
private fun CountryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Hd.Cyan.copy(alpha = 0.20f) else Hd.Surface2)
            .border(1.dp, if (selected) Hd.Cyan else Hd.Stroke, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) Hd.Cyan else Hd.Text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun DriveSpotRow(spot: com.highwaydash.app.route.DriveSpot, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Violet.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(spot.name, color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                "${spot.country} · ${spot.from.name} → ${spot.to.name}",
                color = Hd.Violet, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            )
            Text(spot.note, color = Hd.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("코스", color = Hd.Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PlaceResultRow(place: Place, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(place.name, color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (place.displayDetail.isNotBlank()) {
                Text(place.displayDetail, color = Hd.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text("선택", color = Hd.Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** v0.4.0: 되돌리기 어려운 동작(저장 구간 삭제)을 한 번 더 확인하는 창. */
@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    confirmColor: Color,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC050A12))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(28.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Hd.Surface)
                .border(1.dp, Hd.Stroke, RoundedCornerShape(22.dp))
                .clickable { }
                .padding(18.dp),
        ) {
            Text(title, color = Hd.Text, fontSize = 18.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(8.dp))
            Text(message, color = Hd.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton(text = "취소", onClick = onDismiss, modifier = Modifier.weight(1f))
                GhostButton(text = confirmLabel, onClick = onConfirm, modifier = Modifier.weight(1f), color = confirmColor)
            }
        }
    }
}
