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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.MaterialTheme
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
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.game.CarPalette
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.DailyChallenge
import com.highwaydash.app.game.DailyChallenges
import com.highwaydash.app.game.DailyRecord
import com.highwaydash.app.game.DriverRoster
import com.highwaydash.app.game.DriverSpec
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.GarageState
import com.highwaydash.app.game.GhostRun
import com.highwaydash.app.game.Hazards
import com.highwaydash.app.game.ItemShop
import com.highwaydash.app.game.ItemType
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.PlateRules
import com.highwaydash.app.game.ProfileFrame
import com.highwaydash.app.game.RaceResult
import com.highwaydash.app.game.ResultCalculator
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TireType
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.TunePart
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.WheelStyle
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.game.formatTime
import com.highwaydash.app.route.CourseSet
import com.highwaydash.app.route.DifficultyGrade
import com.highwaydash.app.route.DriveWorld
import com.highwaydash.app.route.Place
import com.highwaydash.app.route.PresetPlaces
import com.highwaydash.app.route.RouteRepository
import com.highwaydash.app.route.SavedRoute
import com.highwaydash.app.route.SavedRoutes
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.theme.Hd
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.highwaydash.app.core.NumFmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.LocalDate

private enum class SearchTarget { FROM, TO }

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

    var screen by remember { mutableStateOf(Screen.HOME) }
    var from by remember { mutableStateOf(PresetPlaces.byName("강남역") ?: PresetPlaces.list[0]) }
    var to by remember { mutableStateOf(PresetPlaces.byName("판교") ?: PresetPlaces.list[1]) }
    var courseSet by remember { mutableStateOf<CourseSet?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchTarget by remember { mutableStateOf<SearchTarget?>(null) }
    var showRecords by remember { mutableStateOf(false) }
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
    val tuning: Tuning = garage.tuningFor(car.id)
    val paint: PaintSpec = garage.paintFor(car.id)

    // 날짜가 바뀌었거나 앱으로 돌아왔을 때 오늘의 챌린지를 새로 계산한다.
    fun refreshDaily() {
        dailyChallenge = DailyChallenges.today()
        dailyRecords = store.dailyRecords()
    }

    fun loadCourses(onReady: (() -> Unit)? = null) {
        loading = true
        error = null
        courseSet = null
        scope.launch {
            val set = runCatching { repo.findCourses(from, to) }
                .getOrElse { e ->
                    error = "경로를 불러오지 못했습니다: ${e.message}"
                    null
                }
            if (set != null) {
                courseSet = set
                selectedId = set.courses.firstOrNull()?.id
                onReady?.invoke()
            }
            loading = false
        }
    }

    /** 일반 구간을 고르면 일일 챌린지 모드에서 벗어난다. */
    fun leaveDaily() {
        dailyKey = null
    }

    val overlayOpen = searchTarget != null || showRecords || deleteTarget != null

    // ---- v0.5.0 시스템 뒤로가기: 주행 중에는 일시정지 메뉴, 그 밖에는 홈으로.
    BackHandler(enabled = screen != Screen.HOME || overlayOpen) {
        when (BackRules.decide(screen, overlayOpen)) {
            BackAction.DISMISS_OVERLAY -> when {
                deleteTarget != null -> deleteTarget = null
                searchTarget != null -> searchTarget = null
                showRecords -> showRecords = false
                else -> Unit
            }
            BackAction.PAUSE_RACE -> racePauseSignal++
            BackAction.GO_HOME -> {
                showRecords = false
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
            // v0.7.0: 앱이 화면에서 벗어나면 BGM 도 멈춘다(사용자가 다시 누를 때까지).
            if (event == Lifecycle.Event.ON_STOP) bgm.pause()
            if (event == Lifecycle.Event.ON_RESUME) refreshDaily()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val selectedTrack: Track? = courseSet?.courses?.firstOrNull { it.id == selectedId }

    Box(Modifier.fillMaxSize().background(Hd.Bg)) {
        when (screen) {
            Screen.HOME -> HomeScreen(
                from = from,
                to = to,
                courseSet = courseSet,
                loading = loading,
                error = error,
                selectedId = selectedId,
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
                onStart = { if (selectedTrack != null) screen = Screen.PREP },
                onShowRecords = { showRecords = true },
                totalRuns = store.totalRuns(),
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
                    loadCourses {
                        val courses = courseSet?.courses.orEmpty()
                        if (courses.isEmpty()) {
                            dailyKey = null
                            error = "오늘의 챌린지 코스를 만들지 못했습니다. 잠시 후 다시 시도해 주세요."
                        } else {
                            selectedId = courses.getOrNull(target.courseIndex)?.id ?: courses.first().id
                            screen = Screen.PREP
                        }
                    }
                },
            )

            Screen.PREP -> {
                val track = selectedTrack
                if (track == null) {
                    MissingCourse { screen = Screen.HOME }
                } else {
                    PrepScreen(
                        track = track,
                        car = car,
                        weather = weather,
                        traffic = traffic,
                        best = store.best(track.id),
                        driver = driver,
                        tuning = tuning,
                        paint = paint,
                        bgm = bgm,
                        coins = garage.coins,
                        tire = garage.tireFor(car.id),
                        bestGhost = store.bestGhost(track.id),
                        timeAttack = timeAttack && dailyKey == null,
                        onTimeAttack = { timeAttack = it },
                        daily = dailyChallenge.takeIf { dailyKey != null },
                        onCar = {
                            car = it
                            store.saveLastCar(it.id)
                        },
                        onWeather = { weather = it },
                        onTraffic = { traffic = it },
                        onDriver = { screen = Screen.DRIVER },
                        onGarage = { screen = Screen.GARAGE },
                        onBack = {
                            leaveDaily()
                            screen = Screen.HOME
                        },
                        onStart = {
                            runKey++
                            screen = Screen.RACE
                        },
                    )
                }
            }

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
                        onExit = { screen = Screen.PREP },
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
                onBack = { screen = Screen.PREP },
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
                onBack = { screen = Screen.PREP },
            )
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

        if (showRecords) {
            RecordsOverlay(
                records = store.all(),
                daily = dailyRecords,
                onDismiss = { showRecords = false },
            )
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

@Composable
private fun MissingCourse(onHome: () -> Unit) {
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
private fun PrimaryButton(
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
private fun GhostButton(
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

// --------------------------------------------------------------------- 홈

@Composable
private fun HomeScreen(
    from: Place,
    to: Place,
    courseSet: CourseSet?,
    loading: Boolean,
    error: String?,
    selectedId: String?,
    totalRuns: Long,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onSwap: () -> Unit,
    onQuickRoute: (Place, Place) -> Unit,
    savedRoutes: List<SavedRoute>,
    canSaveCurrent: Boolean,
    savedMessage: String?,
    onSaveCurrent: () -> Unit,
    onOpenSaved: (SavedRoute) -> Unit,
    onDeleteSaved: (SavedRoute) -> Unit,
    onFind: () -> Unit,
    onSelectCourse: (Track) -> Unit,
    onStart: () -> Unit,
    onShowRecords: () -> Unit,
    daily: DailyChallenge,
    dailyBest: DailyRecord?,
    dailyStreak: Int,
    dailyLoading: Boolean,
    onDailyStart: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Hd.Cyan, Hd.Violet))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("🏎", fontSize = 22.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("하이웨이 대시", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Hd.Text)
                    Text(
                        "실제 도로·실제 차선 · OpenGL 3D 레이싱 · v0.7.0",
                        fontSize = 12.sp,
                        color = Hd.Muted,
                    )
                }
                GhostButton(text = "기록", onClick = onShowRecords)
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Hd.Surface)
                    .border(1.dp, Hd.Stroke, RoundedCornerShape(22.dp))
                    .padding(16.dp),
            ) {
                Text("01  구간 선택", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                PlaceRow("출발", from, Hd.Green, onPickFrom)
                Box(Modifier.fillMaxWidth().height(1.dp).background(Hd.Stroke).padding(vertical = 0.dp))
                PlaceRow("도착", to, Hd.Red, onPickTo)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(text = "⇅ 출발·도착 바꾸기", onClick = onSwap, modifier = Modifier.weight(1f))
                    GhostButton(text = "지도 검색", onClick = onPickFrom, modifier = Modifier.weight(1f))
                }
            }
        }

        item {
            Text("빠른 구간", color = Hd.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PresetPlaces.routes) { pair ->
                    val (a, b) = pair
                    val selected = a.name == from.name && b.name == to.name
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) Hd.Cyan.copy(alpha = 0.18f) else Hd.Surface2)
                            .border(1.dp, if (selected) Hd.Cyan else Hd.Stroke, RoundedCornerShape(50))
                            .clickable { onQuickRoute(a, b) }
                            .padding(horizontal = 13.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "${a.name} → ${b.name}",
                            color = if (selected) Hd.Cyan else Hd.Text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // ---- v0.4.0 내 저장 구간: 사용자가 등록한 출발·도착을 다시 불러오거나 지운다.
        item {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "내 저장 구간",
                        color = Hd.Muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (canSaveCurrent) Hd.Green.copy(alpha = 0.18f) else Hd.Surface2)
                            .border(
                                1.dp,
                                if (canSaveCurrent) Hd.Green else Hd.Stroke,
                                RoundedCornerShape(50),
                            )
                            .clickable { if (canSaveCurrent) onSaveCurrent() }
                            .padding(horizontal = 13.dp, vertical = 8.dp)
                    ) {
                        Text(
                            "＋ 현재 구간 저장",
                            color = if (canSaveCurrent) Hd.Green else Hd.Muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (savedRoutes.isEmpty()) {
                    Text(
                        "아직 저장한 구간이 없습니다 · 위에서 출발·도착을 고른 뒤 ‘현재 구간 저장’을 누르면 여기에 쌓입니다.",
                        color = Hd.Muted,
                        fontSize = 11.sp,
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(savedRoutes) { r ->
                            val selected = r.fromName == from.name && r.toName == to.name &&
                                approxSame(r.fromLat, from.lat) && approxSame(r.toLat, to.lat)
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) Hd.Green.copy(alpha = 0.16f) else Hd.Surface2)
                                    .border(
                                        1.dp,
                                        if (selected) Hd.Green else Hd.Stroke,
                                        RoundedCornerShape(14.dp),
                                    )
                                    .clickable { onOpenSaved(r) }
                                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        r.label,
                                        color = if (selected) Hd.Green else Hd.Text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (r.distanceLabel.isNotBlank()) {
                                        Text(r.distanceLabel, color = Hd.Muted, fontSize = 9.sp)
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .clickable { onDeleteSaved(r) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("✕", color = Hd.Muted, fontSize = 11.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    }
                }
                if (savedMessage != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(savedMessage, color = Hd.Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // ---- v0.5.0 오늘의 챌린지: 날짜로 고정된 코스·차량·날씨·교통
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF1A1030), Color(0xFF0B1620))))
                    .border(1.dp, Hd.Violet.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🗓 오늘의 챌린지", color = Hd.Violet, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    InfoChip(
                        text = daily.dateKey.substringAfter('-', daily.dateKey),
                        color = Hd.Muted,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(daily.routeLabel, color = Hd.Text, fontSize = 19.sp, fontWeight = FontWeight.Black)
                Text(
                    "${daily.courseLabel} · ${daily.carName} · ${daily.conditionLabel}",
                    color = Hd.Muted,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(6.dp))
                if (dailyBest != null) {
                    Text(
                        "내 기록 ${formatTime(dailyBest.timeSeconds)} · ${dailyBest.grade}등급" +
                            (if (dailyStreak > 1) " · ${dailyStreak}일 연속" else ""),
                        color = Hd.Amber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Text(
                        "아직 오늘 기록이 없습니다 · 하루에 한 번, 같은 조건으로 겨루는 코스입니다",
                        color = Hd.Muted,
                        fontSize = 11.sp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (dailyLoading) Brush.horizontalGradient(listOf(Hd.Surface2, Hd.Surface2))
                            else Brush.horizontalGradient(listOf(Hd.Violet, Hd.Cyan))
                        )
                        .then(if (dailyLoading) Modifier else Modifier.clickable { onDailyStart() }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (dailyLoading) "코스 준비 중…" else "오늘의 챌린지 도전",
                        color = if (dailyLoading) Hd.Muted else Color(0xFF06111A),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }

        item {
            PrimaryButton(
                text = when {
                    loading -> "경로 계산 중…"
                    courseSet == null -> "실제 도로로 코스 찾기"
                    else -> "경로 다시 찾기"
                },
                onClick = onFind,
                enabled = !loading,
            )
        }

        if (error != null) {
            item {
                Text(error, color = Hd.Red, fontSize = 13.sp)
            }
        }

        courseSet?.let { set ->
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${set.fromName} → ${set.toName}",
                            color = Hd.Text,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        InfoChip(
                            text = if (set.source == com.highwaydash.app.route.RouteSource.LIVE) "실시간" else "내장",
                            color = if (set.source == com.highwaydash.app.route.RouteSource.LIVE) Hd.Green else Hd.Amber,
                        )
                    }
                    Text(set.note, color = Hd.Muted, fontSize = 12.sp)
                }
            }

            item {
                CourseMapPreview(
                    courses = set.courses,
                    selectedId = selectedId,
                    height = 220.dp,
                )
            }

            items(set.courses) { track ->
                CourseCard(
                    track = track,
                    selected = track.id == selectedId,
                    onClick = { onSelectCourse(track) },
                )
            }

            item {
                PrimaryButton(
                    text = if (set.courses.isEmpty()) "코스 없음" else "이 코스로 달리기  →",
                    onClick = onStart,
                    enabled = set.courses.isNotEmpty(),
                )
            }
            item {
                Text(
                    "주행 기록은 코스별로 자동 저장됩니다 · 지금까지 ${totalRuns}회 주행",
                    color = Hd.Muted,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (courseSet == null && !loading) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Hd.Surface)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("플레이 방법", color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("· 출발·도착을 고르면 실제 도로에서 코스 1·2·3이 만들어집니다.", color = Hd.Muted, fontSize = 12.sp)
                    Text("· 코스별 난이도(상·중·하)와 거리·차선 수를 비교해 고르세요.", color = Hd.Muted, fontSize = 12.sp)
                    Text("· 좌우 터치로 차선을 바꾸고, 차량 사이를 스치면 니트로가 충전됩니다.", color = Hd.Muted, fontSize = 12.sp)
                    Text("· 차선이 넓어지거나 줄어드는 구간은 표지판과 노면 화살표로 안내됩니다.", color = Hd.Muted, fontSize = 12.sp)
                    Text("· 드라이버 패시브와 차고 튜닝으로 차를 키우고, 코인으로 성능을 올리세요.", color = Hd.Muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PlaceRow(label: String, place: Place, color: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 46.dp, height = 26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(color.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(place.name, color = Hd.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            if (place.detail.isNotBlank()) {
                Text(
                    place.detail,
                    color = Hd.Muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text("변경 ›", color = Hd.Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CourseCard(track: Track, selected: Boolean, onClick: () -> Unit) {
    val gradeColor = when (track.difficulty.grade) {
        DifficultyGrade.HARD -> Hd.Red
        DifficultyGrade.NORMAL -> Hd.Amber
        DifficultyGrade.EASY -> Hd.Green
    }
    val par = remember(track.id) {
        ResultCalculator.parSeconds(track, Garage.cars[1], WeatherType.CLEAR)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) Hd.Surface2 else Hd.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) Hd.Cyan else Hd.Stroke, RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(track.label, color = Hd.Text, fontSize = 17.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(8.dp))
                InfoChip(text = track.roadClass.label, color = Hd.Violet)
                Spacer(Modifier.width(6.dp))
                InfoChip(text = track.laneRangeLabel, color = Hd.Muted)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                NumFmt.fixed(track.length / 1000.0, 1) + "km · 예상 " + formatTime(par) +
                    " · 최소회전 " + NumFmt.int(track.difficulty.minRadiusM) + "m",
                color = Hd.Muted,
                fontSize = 12.sp,
            )
            Text(
                "곡선 ${track.difficulty.turnPerKmDeg.roundToInt()}°/km · 평균 제한 " +
                    NumFmt.int(track.meanSpeedKmh) + "km/h",
                color = Hd.Muted,
                fontSize = 11.sp,
            )
        }
        GradeBadge(grade = track.difficulty.grade)
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (selected) Hd.Cyan else Hd.Stroke),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Text("✓", color = Color(0xFF04131A), fontSize = 13.sp, fontWeight = FontWeight.Black)
        }
    }
}

// --------------------------------------------------------------------- 준비

@Composable
private fun PrepScreen(
    track: Track,
    car: CarSpec,
    weather: WeatherType,
    traffic: TrafficLevel,
    best: RaceRecord?,
    driver: DriverSpec,
    tuning: Tuning,
    paint: PaintSpec,
    /** v0.7.0: 드라이브 BGM 플레이어. */
    bgm: BgmPlayer? = null,
    coins: Int,
    tire: TireType,
    bestGhost: GhostRun?,
    timeAttack: Boolean,
    onTimeAttack: (Boolean) -> Unit,
    daily: DailyChallenge?,
    onCar: (CarSpec) -> Unit,
    onWeather: (WeatherType) -> Unit,
    onTraffic: (TrafficLevel) -> Unit,
    onDriver: () -> Unit,
    onGarage: () -> Unit,
    onBack: () -> Unit,
    onStart: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostButton("←", onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("레이스 준비", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Hd.Text)
                Text("${track.fromName} → ${track.toName} · ${track.label}", color = Hd.Muted, fontSize = 12.sp)
            }
            GradeBadge(track.difficulty.grade)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatPill("거리", NumFmt.fixed(track.length / 1000.0, 1) + "km", Hd.Cyan)
            StatPill("차선", track.laneRangeLabel, Hd.Text)
            StatPill("도로", track.roadClass.label, Hd.Violet)
            StatPill("최고기록", best?.let { formatTime(it.timeSeconds) } ?: "—", Hd.Amber)
        }

        // ---- v0.5.0 일일 챌린지 고정 조건 안내
        if (daily != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF1A1030))
                    .border(1.dp, Hd.Violet.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
            ) {
                Text("🗓 일일 챌린지 · ${daily.dateKey}", color = Hd.Violet, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(4.dp))
                Text(
                    "${daily.courseLabel} · ${car.name} · ${daily.conditionLabel} · 교통 ${traffic.label}",
                    color = Hd.Text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "오늘의 조건은 고정입니다 (차량·날씨·교통 변경 불가). 기록은 날짜별로 따로 남습니다.",
                    color = Hd.Muted,
                    fontSize = 11.sp,
                )
            }
        }

        // ---- v0.5.0 타임 어택 · 베스트 런 고스트
        if (daily == null) {
            val hazardPreview = Hazards.forTrack(track.id, track.length, weather)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (timeAttack && bestGhost != null) Hd.Surface2 else Hd.Surface)
                    .border(
                        1.dp,
                        if (timeAttack && bestGhost != null) Hd.Cyan.copy(alpha = 0.7f) else Hd.Stroke,
                        RoundedCornerShape(18.dp),
                    )
                    .clickable(enabled = bestGhost != null) { onTimeAttack(!timeAttack) }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("👻 타임 어택 · 베스트 런 고스트", color = Hd.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (bestGhost != null) {
                            "${formatTime(bestGhost.timeSeconds)} · ${bestGhost.carName} 고스트와 함께 달립니다"
                        } else {
                            "이 코스 기록을 세우면 다음 주행부터 내 고스트가 함께 달립니다"
                        },
                        color = Hd.Muted,
                        fontSize = 11.sp,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (bestGhost == null) Hd.Surface2
                            else if (timeAttack) Hd.Cyan.copy(alpha = 0.22f) else Hd.Surface
                        )
                        .border(
                            1.dp,
                            if (timeAttack && bestGhost != null) Hd.Cyan else Hd.Stroke,
                            RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        if (bestGhost == null) "없음" else if (timeAttack) "켜짐" else "꺼짐",
                        color = if (bestGhost == null) Hd.Muted else if (timeAttack) Hd.Cyan else Hd.Muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
            if (hazardPreview.isNotEmpty()) {
                Text(
                    "돌발 구간: " + hazardPreview.joinToString("  ") {
                        "${it.kind.icon} ${it.kind.label} ${(it.startS / 1000.0).let { km -> NumFmt.fixed(km, 1) }}km"
                    },
                    color = Hd.Amber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // ---- v0.7.0 드라이브 BGM (5곡 선택·셔플)
        if (bgm != null) {
            BgmPanel(bgm)
        }

        // 02 드라이버 · 차고
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Hd.Surface)
                    .border(1.dp, driver.accent, RoundedCornerShape(18.dp))
                    .clickable { onDriver() }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DriverAvatar(driver, 46.dp)
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text("드라이버", color = Hd.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text(driver.name, color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Black)
                    Text(
                        "${driver.passive.icon} ${driver.passive.label}",
                        color = driver.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text("›", color = driver.accent, fontSize = 20.sp, fontWeight = FontWeight.Black)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Hd.Surface)
                    .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
                    .clickable { onGarage() }
                    .padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(paint.bodyColor)
                            .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("내 차고", color = Hd.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("🪙 $coins", color = Hd.Amber, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.height(4.dp))
                Text(car.name, color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Black)
                Text(
                    "튜닝 ${(tuning.rating * 100).roundToInt()}% · ${tire.label}",
                    color = Hd.Cyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        if (daily == null) {
        Text("03  차량 선택", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        for (row in Garage.cars.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { c ->
                    CarCard(c, c.id == car.id, Modifier.weight(1f)) { onCar(c) }
                }
            }
        }

        Text("04  날씨", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        for (row in WeatherType.entries.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { w ->
                    WeatherCard(w, w == weather, Modifier.weight(1f)) { onWeather(w) }
                }
            }
        }

        Text("05  교통량", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            TrafficLevel.entries.forEach { t ->
                val selected = t == traffic
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) Hd.Amber.copy(alpha = 0.16f) else Hd.Surface)
                        .border(1.5.dp, if (selected) Hd.Amber else Hd.Stroke, RoundedCornerShape(16.dp))
                        .clickable { onTraffic(t) }
                        .padding(12.dp),
                ) {
                    Text(t.label, color = if (selected) Hd.Amber else Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(t.desc, color = Hd.Muted, fontSize = 11.sp)
                }
            }
        }
        } // if (daily == null) 차량·날씨·교통 선택 영역

        Spacer(Modifier.height(4.dp))
        PrimaryButton(if (daily != null) "챌린지 출발  ▶" else "출발  ▶", onStart, color = Hd.Green)
        Text(
            "좌우 터치·드래그로 조향 · 아래 버튼으로 제동/니트로 · 곡선에서는 미리 감속",
            color = Hd.Muted,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun CarCard(car: CarSpec, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) Hd.Surface2 else Hd.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) Hd.Cyan else Hd.Stroke, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CarArtwork(car, Modifier.size(46.dp, 62.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(car.name, color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("${car.topSpeedKmh}km/h", color = Hd.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        StatBar("가속", (car.accel / 10.0).toFloat(), Hd.Green)
        StatBar("조향", ((car.handling - 0.7) / 0.5).toFloat(), Hd.Cyan)
        StatBar("내구", ((car.durability - 0.7) / 0.6).toFloat(), Hd.Amber)
        Spacer(Modifier.height(6.dp))
        Text(car.tagline, color = Hd.Muted, fontSize = 10.sp, maxLines = 2)
    }
}

@Composable
private fun WeatherCard(w: WeatherType, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Hd.Cyan.copy(alpha = 0.12f) else Hd.Surface)
            .border(1.5.dp, if (selected) Hd.Cyan else Hd.Stroke, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(w.icon, fontSize = 22.sp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(w.label, color = if (selected) Hd.Cyan else Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(w.desc, color = Hd.Muted, fontSize = 10.sp, maxLines = 2)
        }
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
        Column(Modifier.fillMaxSize().padding(20.dp)) {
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

// --------------------------------------------------------------------- 기록

@Composable
private fun RecordsOverlay(records: List<RaceRecord>, daily: List<DailyRecord>, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xEE050A12))) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("코스 기록", color = Hd.Text, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                GhostButton("닫기", onDismiss)
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (daily.isNotEmpty()) {
                    item {
                        Text("🗓 일일 챌린지 기록", color = Hd.Violet, fontSize = 13.sp, fontWeight = FontWeight.Black)
                    }
                    items(daily) { d ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Hd.Surface)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(d.dateKey, color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text("${d.routeLabel} · ${d.carName}", color = Hd.Muted, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(formatTime(d.timeSeconds), color = Hd.Violet, fontSize = 17.sp, fontWeight = FontWeight.Black)
                                Text("${d.grade} · ${d.attempts}회 도전", color = Hd.Muted, fontSize = 11.sp)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(4.dp)) }
                }
                item {
                    Text("🏁 코스 최고 기록", color = Hd.Amber, fontSize = 13.sp, fontWeight = FontWeight.Black)
                }
                if (records.isEmpty()) {
                    item {
                        Text("아직 기록이 없습니다. 첫 주행을 완주해 보세요.", color = Hd.Muted, fontSize = 14.sp)
                    }
                }
                items(records) { r ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Hd.Surface)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.fromName} → ${r.toName}", color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "${r.trackLabel} · ${r.carName}" + (if (r.hasGhost) " · 👻 고스트" else ""),
                                color = Hd.Muted,
                                fontSize = 11.sp,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatTime(r.timeSeconds), color = Hd.Amber, fontSize = 17.sp, fontWeight = FontWeight.Black)
                            Text("${r.grade} · 추월 ${r.nearMisses}", color = Hd.Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------------- 드라이버 선택

@Composable
private fun DriverSelectScreen(
    garage: GarageState,
    onEquip: (String) -> Unit,
    onFrame: (String, ProfileFrame) -> Unit,
    onTitle: (String, String) -> Unit,
    onVisor: (String, Int) -> Unit,
    onBack: () -> Unit,
) {
    val equipped = DriverRoster.byId(garage.driverId)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostButton("←", onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("드라이버", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Hd.Text)
                Text("패시브 스킬과 꾸미기", color = Hd.Muted, fontSize = 12.sp)
            }
            Text("🪙 ${garage.coins}", color = Hd.Amber, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }

        for (d in DriverRoster.all) {
            val selected = d.id == equipped.id
            val frame = garage.frameFor(d.id)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(if (selected) Hd.Surface2 else Hd.Surface)
                    .border(
                        if (selected) 2.dp else 1.dp,
                        if (selected) d.accent else Hd.Stroke,
                        RoundedCornerShape(22.dp),
                    )
                    .clickable { onEquip(d.id) }
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(88.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(d.accent.copy(alpha = 0.2f))
                            .border(2.dp, frame.accent, RoundedCornerShape(18.dp))
                    ) {
                        DriverAvatar(d, 88.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.name, color = Hd.Text, fontSize = 19.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.width(6.dp))
                            Text(d.romanized, color = d.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            if (selected) {
                                InfoChip("장착 중", d.accent, filled = true)
                            }
                        }
                        Text(d.role, color = Hd.Muted, fontSize = 11.sp)
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(d.accent.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                "${d.passive.icon} ${d.passiveText}",
                                color = d.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(d.bio, color = Hd.Muted, fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                Text("\u201C${d.quoteStart}\u201D", color = d.accent.copy(alpha = 0.9f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (selected) {
                    Spacer(Modifier.height(10.dp))
                    Text("프로필 프레임", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (f in ProfileFrame.entries) {
                            val on = frame == f
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (on) f.accent.copy(alpha = 0.25f) else Hd.Bg)
                                    .border(1.dp, if (on) f.accent else Hd.Stroke, RoundedCornerShape(8.dp))
                                    .clickable { onFrame(d.id, f) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(f.label, color = if (on) f.accent else Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("칭호", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (t in DriverRoster.titles.take(4)) {
                            val on = garage.titleFor(d.id) == t
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (on) Hd.Cyan.copy(alpha = 0.2f) else Hd.Bg)
                                    .border(1.dp, if (on) Hd.Cyan else Hd.Stroke, RoundedCornerShape(8.dp))
                                    .clickable { onTitle(d.id, t) }
                                    .padding(horizontal = 7.dp, vertical = 5.dp)
                            ) {
                                Text(t, color = if (on) Hd.Cyan else Hd.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("헬멧 바이저", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((i, v) in GarageState.visorColors.withIndex()) {
                            val on = garage.visorFor(d.id) == i
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(v.second)
                                    .border(if (on) 3.dp else 1.dp, if (on) Hd.Text else Hd.Stroke, CircleShape)
                                    .clickable { onVisor(d.id, i) }
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

// --------------------------------------------------------------------- 차고

@Composable
private fun GarageScreen(
    garage: GarageState,
    selectedCar: CarSpec,
    onSelectCar: (CarSpec) -> Unit,
    onChange: (GarageState) -> Unit,
    onBack: () -> Unit,
) {
    val paint = garage.paintFor(selectedCar.id)
    val tuning = garage.tuningFor(selectedCar.id)
    var plateText by remember(selectedCar.id, paint.plate) { mutableStateOf(paint.plate) }
    val tunedCar = com.highwaydash.app.game.TuningMath.apply(selectedCar, tuning)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostButton("←", onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("내 차고", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Hd.Text)
                Text("성능 튜닝 · 타이어 · 정비소 · 외관 꾸미기", color = Hd.Muted, fontSize = 12.sp)
            }
            Text("🪙 ${garage.coins}", color = Hd.Amber, fontSize = 15.sp, fontWeight = FontWeight.Black)
        }

        // 차량 선택
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Garage.cars) { c ->
                val on = c.id == selectedCar.id
                Column(
                    Modifier
                        .width(120.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (on) Hd.Surface2 else Hd.Surface)
                        .border(if (on) 2.dp else 1.dp, if (on) Hd.Cyan else Hd.Stroke, RoundedCornerShape(16.dp))
                        .clickable { onSelectCar(c) }
                        .padding(10.dp),
                ) {
                    CarArtwork(c, Modifier.size(38.dp, 50.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(c.name, color = Hd.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "튜닝 ${(garage.tuningFor(c.id).rating * 100).roundToInt()}%",
                        color = Hd.Muted,
                        fontSize = 9.sp,
                    )
                }
            }
        }

        // 현재 차량 요약(색·번호판)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Hd.Surface)
                .border(1.dp, paint.bodyColor, RoundedCornerShape(20.dp))
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(paint.bodyColor)
                        .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(selectedCar.name, color = Hd.Text, fontSize = 17.sp, fontWeight = FontWeight.Black)
                    Text(
                        "최고 ${tunedCar.topSpeedKmh}km/h · 가속 " + NumFmt.fixed(tunedCar.accel, 1) +
                            " · 조향 " + NumFmt.fixed(tunedCar.handling, 2) +
                            " · 내구 " + NumFmt.fixed(tunedCar.durability, 2),
                        color = Hd.Muted,
                        fontSize = 10.sp,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${paint.plate}", color = Hd.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(CarPalette.bodyName(paint.bodyIndex), color = Hd.Cyan, fontSize = 9.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Hd.Bg)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(tuning.rating.toFloat().coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(Brush.horizontalGradient(listOf(Hd.Cyan, Hd.Violet)))
                )
            }
            if (paint.hasGlow) {
                Spacer(Modifier.height(6.dp))
                Text("네온 언더글로우 · ${CarPalette.glowName(paint.glowIndex)}", color = paint.glowColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        Text("타이어", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        val equippedTire = garage.tireFor(selectedCar.id)
        for (t in TireType.entries) {
            val owned = garage.hasTire(t)
            val on = equippedTire == t
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (on) Hd.Surface2 else Hd.Surface)
                    .border(if (on) 1.5.dp else 1.dp, if (on) Hd.Cyan else Hd.Stroke, RoundedCornerShape(16.dp))
                    .clickable {
                        if (!on) garage.buyTire(selectedCar.id, t)?.let { onChange(it) }
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t.label,
                            color = if (on) Hd.Text else Hd.Muted,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (on) {
                            Spacer(Modifier.width(6.dp))
                            InfoChip("장착", Hd.Cyan)
                        }
                    }
                    Text(t.desc, color = Hd.Muted, fontSize = 10.sp)
                }
                Spacer(Modifier.width(8.dp))
                when {
                    !owned -> {
                        val affordable = garage.coins >= t.price
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (affordable) Hd.Amber else Hd.Surface2)
                                .clickable {
                                    if (affordable) garage.buyTire(selectedCar.id, t)?.let { onChange(it) }
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                        ) {
                            Text(
                                "${t.price} CR",
                                color = if (affordable) Color(0xFF1A1206) else Hd.Muted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                    }
                    on -> InfoChip("장착 중", Hd.Green)
                    else -> InfoChip("장착", Hd.Muted)
                }
            }
        }

        // ---- v0.4.0 정비소: 주행 보조 아이템 1개씩 구매 → 주행 중 퀵 슬롯으로 사용
        Text("정비소 · 주행 보조 아이템", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(
            "코인으로 1개씩 삽니다 · 주행 화면 하단 퀵 슬롯을 누르면 바로 발동",
            color = Hd.Muted,
            fontSize = 10.sp,
        )
        for (type in ItemShop.items) {
            val have = garage.countOf(type)
            val price = ItemShop.price(type)
            val affordable = garage.coins >= price
            val tint = Color(type.color)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Hd.Surface)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(tint.copy(alpha = 0.18f))
                        .border(1.dp, tint.copy(alpha = 0.8f), RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(type.icon, fontSize = 16.sp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${type.label}  ×$have",
                        color = Hd.Text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(ItemShop.effectText(type), color = Hd.Muted, fontSize = 10.sp)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (affordable) Hd.Amber else Hd.Surface2)
                        .clickable { if (affordable) garage.buyItem(type)?.let { onChange(it) } }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        "+1  $price CR",
                        color = if (affordable) Color(0xFF1A1206) else Hd.Muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }

        Text("성능 튜닝", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        for (part in TunePart.entries) {
            val level = tuning.level(part)
            val price = tuning.upgradePrice(part)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Hd.Surface)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(part.label, color = Hd.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        Text(part.effect, color = Hd.Muted, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (i in 1..part.maxLevel) {
                            Box(
                                Modifier
                                    .width(26.dp)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (i <= level) Hd.Cyan else Hd.Bg)
                            )
                        }
                    }
                }
                Text("Lv.$level", color = Hd.Text, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(8.dp))
                if (price != null) {
                    val affordable = garage.coins >= price
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (affordable) Hd.Amber else Hd.Surface2)
                            .clickable {
                                if (affordable) {
                                    garage.buyUpgrade(selectedCar.id, part)?.let { onChange(it) }
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        Text(
                            "$price CR",
                            color = if (affordable) Color(0xFF1A1206) else Hd.Muted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                } else {
                    InfoChip("MAX", Hd.Green)
                }
            }
        }

        Text("외관 꾸미기", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        // 바디 컬러 8종
        Text("바디 컬러", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for ((i, c) in CarPalette.bodies.take(4).withIndex()) {
                BodySwatch(c.first, c.second, paint.bodyIndex == i, Modifier.weight(1f)) {
                    onChange(garage.withPaint(selectedCar.id, paint.copy(bodyIndex = i)))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for ((i, c) in CarPalette.bodies.drop(4).withIndex()) {
                BodySwatch(c.first, c.second, paint.bodyIndex == i + 4, Modifier.weight(1f)) {
                    onChange(garage.withPaint(selectedCar.id, paint.copy(bodyIndex = i + 4)))
                }
            }
        }

        // 데칼
        Text("레이싱 데칼", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in Decal.entries) {
                ChoiceChip(d.label, paint.decal == d) {
                    onChange(garage.withPaint(selectedCar.id, paint.copy(decal = d)))
                }
            }
        }
        // 스포일러
        Text("리어 스포일러", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (s in Spoiler.entries) {
                ChoiceChip(s.label, paint.spoiler == s) {
                    onChange(garage.withPaint(selectedCar.id, paint.copy(spoiler = s)))
                }
            }
        }
        // 휠
        Text("휠 스타일", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (w in WheelStyle.entries) {
                ChoiceChip(w.label, paint.wheels == w) {
                    onChange(garage.withPaint(selectedCar.id, paint.copy(wheels = w)))
                }
            }
        }
        // 네온
        Text("네온 언더글로우", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((i, g) in CarPalette.glows.withIndex()) {
                val on = paint.glowIndex == i
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (i == 0) Hd.Surface2 else g.second)
                        .border(if (on) 3.dp else 1.dp, if (on) Hd.Text else Hd.Stroke, CircleShape)
                        .clickable {
                            onChange(garage.withPaint(selectedCar.id, paint.copy(glowIndex = i)))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (i == 0) Text("✕", color = Hd.Muted, fontSize = 10.sp)
                }
            }
        }
        // 번호판
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = plateText,
                onValueChange = { plateText = it.take(PlateRules.MAX_LEN) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("커스텀 번호판", color = Hd.Muted, fontSize = 10.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Hd.Cyan,
                    unfocusedBorderColor = Hd.Stroke,
                    focusedTextColor = Hd.Text,
                    unfocusedTextColor = Hd.Text,
                    cursorColor = Hd.Cyan,
                ),
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.width(8.dp))
            GhostButton(text = "적용", onClick = {
                onChange(
                    garage.withPaint(
                        selectedCar.id,
                        paint.copy(plate = PlateRules.sanitize(plateText)),
                    )
                )
            })
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "튜닝·외관·타이어·아이템은 즉시 저장되어 다음 주행의 3D 차량과 룸미러에 반영됩니다.",
            color = Hd.Muted,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun BodySwatch(name: String, color: Color, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Hd.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) color else Hd.Stroke, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(color)
                .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(8.dp))
        )
        Spacer(Modifier.height(4.dp))
        Text(name, color = if (selected) Hd.Text else Hd.Muted, fontSize = 8.sp, maxLines = 1)
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Hd.Cyan.copy(alpha = 0.2f) else Hd.Surface)
            .border(1.dp, if (selected) Hd.Cyan else Hd.Stroke, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Text(label, color = if (selected) Hd.Cyan else Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

/** 두 좌표가 저장 식별자 기준(약 1m)으로 같은지. */
private fun approxSame(a: Double, b: Double): Boolean = abs(a - b) < 1e-5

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
