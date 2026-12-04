package com.highwaydash.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.DailyChallenge
import com.highwaydash.app.game.DailyRecord
import com.highwaydash.app.game.DriverSpec
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.Hazards
import com.highwaydash.app.game.ResultCalculator
import com.highwaydash.app.game.TireType
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.game.formatTime
import com.highwaydash.app.route.CourseSet
import com.highwaydash.app.route.DifficultyGrade
import com.highwaydash.app.route.Place
import com.highwaydash.app.route.PresetPlaces
import com.highwaydash.app.route.RouteSource
import com.highwaydash.app.route.SavedRoute
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.theme.Hd
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * v0.9.1 홈 = 주행 허브.
 *
 * 예전에는 구간·빠른 구간·저장 구간·챌린지·코스 찾기·지도·코스 카드·주행 버튼이 위아래로 길게
 * 쌓여 있어 "달리기까지" 여러 번 스크롤해야 했다. 이제는
 *   ① 출발 → 도착, ② 코스 3개(지도 + 카드), ③ 내 차·드라이버, ④ 조건(날씨·교통·고스트)
 * 를 한 화면에 놓고, 아래에 붙박이 [주행 시작] 버튼을 둔다. 길게 설명하던 글과 설정은
 * 상단 아이콘(🎵 도움말 ⓘ)으로 여는 시트로 옮겼다.
 */
@Composable
internal fun HomeScreen(
    from: Place,
    to: Place,
    courseSet: CourseSet?,
    loading: Boolean,
    error: String?,
    selectedId: String?,
    totalRuns: Long,
    car: CarSpec,
    driver: DriverSpec,
    tuning: Tuning,
    tire: TireType,
    weather: WeatherType,
    traffic: TrafficLevel,
    ghostOn: Boolean,
    ghostTime: Double?,
    bestTime: Double?,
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
    onGarage: () -> Unit,
    onDriver: () -> Unit,
    onOpenBgm: () -> Unit,
    onOpenConditions: () -> Unit,
    onOpenHelp: () -> Unit,
    daily: DailyChallenge,
    dailyBest: DailyRecord?,
    dailyStreak: Int,
    dailyLoading: Boolean,
    onDailyStart: () -> Unit,
) {
    val courses = courseSet?.courses.orEmpty()
    val selectedTrack = courses.firstOrNull { it.id == selectedId } ?: courses.firstOrNull()
    val hasCourses = courses.isNotEmpty()
    val cta = HomeCta.action(loading, hasCourses)

    Column(Modifier.fillMaxSize()) {
        // ---- 상단: 이름 + 퀵 아이콘 (설정은 시트로)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("하이웨이 대시", color = Hd.Text, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text(
                    "실제 도로 · 실제 차선 드라이브",
                    color = Hd.Muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
            TopIconButton("🎵", "BGM", onOpenBgm)
            Spacer(Modifier.width(6.dp))
            TopIconButton("ⓘ", "도움말", onOpenHelp)
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 2.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- ① 어디서 어디로
            item {
                RouteCard(
                    from = from,
                    to = to,
                    onPickFrom = onPickFrom,
                    onPickTo = onPickTo,
                    onSwap = onSwap,
                )
            }

            // ---- ② 코스 3개 (지도 + 한 줄 카드)
            item {
                when {
                    loading -> LoadingCoursesCard()
                    !hasCourses -> NoCoursesCard(error)
                    else -> CourseBlock(
                        set = courseSet!!,
                        selected = selectedTrack,
                        selectedId = selectedId,
                        weather = weather,
                        onSelectCourse = onSelectCourse,
                        onFind = onFind,
                    )
                }
            }

            if (error != null && hasCourses) {
                item { Text(error, color = Hd.Red, fontSize = 12.sp) }
            }

            // ---- ③ 지금 고른 차와 드라이버 (한눈에)
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    SelectionTile(
                        title = "내 차",
                        value = car.name,
                        sub = "튜닝 ${(tuning.rating * 100).roundToInt()}% · ${tire.label}",
                        onClick = onGarage,
                        modifier = Modifier.weight(1f),
                        accent = Hd.Cyan,
                    ) {
                        CarArtwork(car, Modifier.size(34.dp, 48.dp))
                    }
                    SelectionTile(
                        title = "드라이버",
                        value = driver.name,
                        sub = "${driver.passive.icon} ${driver.passive.label}",
                        onClick = onDriver,
                        modifier = Modifier.weight(1f),
                        accent = driver.accent,
                    ) {
                        DriverAvatar(driver, 38.dp)
                    }
                }
            }

            // ---- ④ 조건: 날씨·교통·고스트 (누르면 시트)
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ConditionTile(
                        icon = weather.icon,
                        label = "날씨",
                        value = weather.label,
                        onClick = onOpenConditions,
                        modifier = Modifier.weight(1f),
                    )
                    ConditionTile(
                        icon = if (traffic == TrafficLevel.RUSH) "🚗" else "🛣",
                        label = "교통",
                        value = traffic.label,
                        onClick = onOpenConditions,
                        modifier = Modifier.weight(1f),
                    )
                    ConditionTile(
                        icon = "👻",
                        label = "고스트",
                        value = when {
                            ghostTime == null -> "없음"
                            ghostOn -> "켜짐"
                            else -> "꺼짐"
                        },
                        onClick = onOpenConditions,
                        modifier = Modifier.weight(1f),
                        accent = if (ghostOn && ghostTime != null) Hd.Cyan else Hd.Muted,
                    )
                }
            }

            // ---- ⑤ 오늘의 챌린지
            item {
                DailyCard(
                    daily = daily,
                    best = dailyBest,
                    streak = dailyStreak,
                    loading = dailyLoading,
                    onStart = onDailyStart,
                )
            }

            // ---- ⑥ 빠른 구간
            item {
                Column {
                    SectionLabel("빠른 구간")
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PresetPlaces.routes) { pair ->
                            val (a, b) = pair
                            val on = a.name == from.name && b.name == to.name
                            ChipButton(
                                text = "${a.name} → ${b.name}",
                                selected = on,
                                onClick = { onQuickRoute(a, b) },
                            )
                        }
                    }
                }
            }

            // ---- ⑦ 내 저장 구간
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("내 저장 구간", modifier = Modifier.weight(1f))
                        ChipButton(
                            text = "＋ 현재 구간 저장",
                            selected = canSaveCurrent,
                            onClick = { if (canSaveCurrent) onSaveCurrent() },
                            height = 42.dp,
                            color = Hd.Green,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (savedRoutes.isEmpty()) {
                        Text(
                            "출발·도착을 고른 뒤 ‘현재 구간 저장’을 누르면 여기에 쌓입니다.",
                            color = Hd.Muted,
                            fontSize = 11.sp,
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(savedRoutes) { r ->
                                val on = r.fromName == from.name && r.toName == to.name &&
                                    approxSame(r.fromLat, from.lat) && approxSame(r.toLat, to.lat)
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (on) Hd.Green.copy(alpha = 0.14f) else Hd.Surface2)
                                        .border(1.dp, if (on) Hd.Green else Hd.Stroke, RoundedCornerShape(14.dp))
                                        .clickable { onOpenSaved(r) }
                                        .padding(start = 12.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(
                                            r.label,
                                            color = if (on) Hd.Green else Hd.Text,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                        if (r.distanceLabel.isNotBlank()) {
                                            Text(r.distanceLabel, color = Hd.Muted, fontSize = 9.sp)
                                        }
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Box(
                                        Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .clickable { onDeleteSaved(r) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("✕", color = Hd.Muted, fontSize = 12.sp, fontWeight = FontWeight.Black)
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

            item {
                Text(
                    "기록은 코스별로 자동 저장됩니다 · 지금까지 ${totalRuns}회 주행",
                    color = Hd.Muted,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                )
            }
        }

        // ---- 붙박이 큰 버튼: 무엇을 누르면 되는지 늘 같은 자리에
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 8.dp)
        ) {
            Text(
                HomeCta.caption(
                    hasCourses = hasCourses,
                    courseLabel = selectedTrack?.label,
                    distanceKm = selectedTrack?.let { NumFmt.fixed(it.length / 1000.0, 1) + "km" },
                    gradeLabel = selectedTrack?.let { "난이도 " + it.difficulty.grade.label },
                    bestTime = bestTime?.let { formatTime(it) },
                ),
                color = Hd.Muted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            PrimaryButton(
                text = HomeCta.label(loading, hasCourses) + if (cta == HomeCtaAction.START_RACE) "  ▶" else "",
                onClick = {
                    when (cta) {
                        HomeCtaAction.START_RACE -> onStart()
                        HomeCtaAction.LOAD_COURSES -> onFind()
                        HomeCtaAction.NONE -> Unit
                    }
                },
                enabled = HomeCta.enabled(loading),
                color = if (hasCourses) Hd.Green else Hd.Cyan,
            )
        }
    }
}

// ------------------------------------------------------------------ 조각들

@Composable
private fun RouteCard(
    from: Place,
    to: Place,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onSwap: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(22.dp))
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            PlaceLine("출발", from, Hd.Green, onPickFrom)
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hd.Stroke))
            PlaceLine("도착", to, Hd.Red, onPickTo)
        }
        Spacer(Modifier.width(6.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Hd.Surface2)
                    .border(1.dp, Hd.Stroke, RoundedCornerShape(16.dp))
                    .clickable { onSwap() },
                contentAlignment = Alignment.Center,
            ) {
                Text("⇅", color = Hd.Cyan, fontSize = 22.sp, fontWeight = FontWeight.Black)
            }
            Text("바꾸기", color = Hd.Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PlaceLine(label: String, place: Place, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 50.dp, height = 28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(color.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                place.name,
                color = Hd.Text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
        Text("변경 ›", color = Hd.Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LoadingCoursesCard() {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("경로를 계산하고 있습니다", color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Black)
            Text("실제 도로에서 코스 3개를 만드는 중…", color = Hd.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NoCoursesCard(error: String?) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        Text("아직 코스가 없습니다", color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(4.dp))
        Text(
            "출발·도착을 확인한 뒤 아래 ‘코스 찾기’를 누르면 실제 도로에서 코스 3개를 만듭니다.",
            color = Hd.Muted,
            fontSize = 12.sp,
        )
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = Hd.Red, fontSize = 12.sp)
        }
    }
}

@Composable
private fun CourseBlock(
    set: CourseSet,
    selected: Track?,
    selectedId: String?,
    weather: WeatherType,
    onSelectCourse: (Track) -> Unit,
    onFind: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("코스", color = Hd.Cyan, fontSize = 13.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(6.dp))
            InfoChip(
                text = if (set.source == RouteSource.LIVE) "실시간" else "내장",
                color = if (set.source == RouteSource.LIVE) Hd.Green else Hd.Amber,
            )
            Spacer(Modifier.weight(1f))
            ChipButton(text = "↻ 다시 찾기", selected = false, onClick = onFind, height = 42.dp)
        }
        Spacer(Modifier.height(8.dp))
        CourseMapPreview(
            courses = set.courses,
            selectedId = selected?.id ?: selectedId,
            height = 150.dp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            set.courses.forEachIndexed { index, track ->
                CourseChoiceCard(
                    track = track,
                    index = index,
                    selected = track.id == selected?.id,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectCourse(track) },
                )
            }
        }
        if (selected != null) {
            Spacer(Modifier.height(8.dp))
            SelectedCourseDetail(selected)
            // v0.5.0 돌발 구간 예고 — 예전 준비 화면에 있던 안내를 홈으로 옮겼다.
            val hazards = Hazards.forTrack(selected.id, selected.length, weather)
            if (hazards.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "돌발 구간: " + hazards.joinToString("  ") {
                        "${it.kind.icon} ${it.kind.label} " +
                            NumFmt.fixed(it.startS / 1000.0, 1) + "km"
                    },
                    color = Hd.Amber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CourseChoiceCard(
    track: Track,
    index: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tint = courseColors[index % courseColors.size]
    Column(
        modifier = modifier
            .heightIn(min = 82.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) Hd.Surface2 else Hd.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) tint else Hd.Stroke, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(track.label, color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            if (selected) Text("✓", color = tint, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            track.difficulty.grade.label,
            color = when (track.difficulty.grade) {
                DifficultyGrade.HARD -> Hd.Red
                DifficultyGrade.NORMAL -> Hd.Amber
                DifficultyGrade.EASY -> Hd.Green
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.Black,
        )
        Spacer(Modifier.weight(1f))
        Text(
            NumFmt.fixed(track.length / 1000.0, 1) + "km",
            color = Hd.Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun SelectedCourseDetail(track: Track) {
    val par = remember(track.id) {
        ResultCalculator.parSeconds(track, Garage.cars[1], WeatherType.CLEAR)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                NumFmt.fixed(track.length / 1000.0, 1) + "km · 예상 " + formatTime(par),
                color = Hd.Text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "차선 ${track.laneRangeLabel} · 곡선 ${track.difficulty.turnPerKmDeg.roundToInt()}°/km · 제한 ${NumFmt.int(track.meanSpeedKmh)}km/h",
                color = Hd.Muted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GradeBadge(track.difficulty.grade)
    }
}

@Composable
private fun ConditionTile(
    icon: String,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Hd.Text,
) {
    Column(
        modifier = modifier
            .heightIn(min = 62.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 15.sp)
            Spacer(Modifier.width(5.dp))
            Text(label, color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(value, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
private fun DailyCard(
    daily: DailyChallenge,
    best: DailyRecord?,
    streak: Int,
    loading: Boolean,
    onStart: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1A1030), Color(0xFF0B1620))))
            .border(1.dp, Hd.Violet.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🗓 오늘의 챌린지", color = Hd.Violet, fontSize = 13.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            InfoChip(text = daily.dateKey, color = Hd.Muted)
        }
        Spacer(Modifier.height(6.dp))
        Text(daily.routeLabel, color = Hd.Text, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Text(
            "${daily.courseLabel} · ${daily.carName} · ${daily.conditionLabel}",
            color = Hd.Muted,
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (best != null) {
                "내 기록 ${formatTime(best.timeSeconds)} · ${best.grade}등급" +
                    (if (streak > 1) " · ${streak}일 연속" else "")
            } else {
                "하루에 한 번, 같은 조건으로 겨루는 코스입니다"
            },
            color = if (best != null) Hd.Amber else Hd.Muted,
            fontSize = 11.sp,
            fontWeight = if (best != null) FontWeight.Bold else FontWeight.Normal,
        )
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (loading) Brush.horizontalGradient(listOf(Hd.Surface2, Hd.Surface2))
                    else Brush.horizontalGradient(listOf(Hd.Violet, Hd.Cyan))
                )
                .then(if (loading) Modifier else Modifier.clickable { onStart() }),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (loading) "코스 준비 중…" else "오늘의 챌린지 도전",
                color = if (loading) Hd.Muted else Color(0xFF06111A),
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}

/** 두 좌표가 저장 식별자 기준(약 1m)으로 같은지. */
private fun approxSame(a: Double, b: Double): Boolean = abs(a - b) < 1e-5
