package com.highwaydash.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.WheelStyle
import com.highwaydash.app.route.DifficultyGrade
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.theme.Hd
import kotlin.math.max
import kotlin.math.min

val courseColors = listOf(Hd.Cyan, Hd.Amber, Hd.Violet)

@Composable
fun ScreenBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF070B14), Color(0xFF0B1524), Color(0xFF0A1018))
                )
            )
    ) { content() }
}

@Composable
fun SectionTitle(title: String, sub: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = androidx.compose.material3.MaterialTheme.typography.headlineMedium, color = Hd.Text)
            if (sub != null) {
                Text(sub, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = Hd.Muted)
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun InfoChip(text: String, color: Color = Hd.Cyan, filled: Boolean = false) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) color.copy(alpha = 0.22f) else Color.Transparent)
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(50))
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun GradeBadge(grade: DifficultyGrade, large: Boolean = false) {
    val color = when (grade) {
        DifficultyGrade.HARD -> Hd.Red
        DifficultyGrade.NORMAL -> Hd.Amber
        DifficultyGrade.EASY -> Hd.Green
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(if (large) 16.dp else 12.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.5.dp, color.copy(alpha = 0.75f), RoundedCornerShape(if (large) 16.dp else 12.dp))
            .padding(horizontal = if (large) 18.dp else 12.dp, vertical = if (large) 8.dp else 4.dp)
    ) {
        Text("난이도", color = color.copy(alpha = 0.8f), fontSize = if (large) 11.sp else 9.sp, fontWeight = FontWeight.Bold)
        Text(
            grade.label,
            color = color,
            fontSize = if (large) 26.sp else 18.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
fun ResultGradeBadge(grade: String) {
    val color = when (grade) {
        "S" -> Hd.Amber
        "A" -> Hd.Cyan
        "B" -> Hd.Green
        "C" -> Hd.Muted
        else -> Hd.Red
    }
    Box(
        modifier = Modifier
            .size(112.dp)
            .clip(RoundedCornerShape(56.dp))
            .background(color.copy(alpha = 0.12f))
            .border(3.dp, color, RoundedCornerShape(56.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(grade, color = color, fontSize = if (grade.length > 1) 30.sp else 54.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
fun StatBar(label: String, value: Float, color: Color, valueText: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Hd.Muted, fontSize = 12.sp, modifier = Modifier.size(width = 52.dp, height = 18.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Hd.Stroke)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(value.coerceIn(0f, 1f))
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
        if (valueText != null) {
            Spacer(Modifier.size(8.dp))
            Text(valueText, color = Hd.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** 3개 코스를 한눈에 비교하는 지도 프리뷰. */
@Composable
fun CourseMapPreview(
    courses: List<Track>,
    selectedId: String?,
    modifier: Modifier = Modifier,
    height: Dp = 210.dp,
    onSelect: ((Track) -> Unit)? = null,
) {
    if (courses.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text("경로 없음", color = Hd.Muted)
        }
        return
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF0A1424))
            .border(1.dp, Hd.Stroke, RoundedCornerShape(20.dp))
    ) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val all = courses.flatMap { it.points }
            val minX = all.minOf { it.x }
            val maxX = all.maxOf { it.x }
            val minY = all.minOf { it.y }
            val maxY = all.maxOf { it.y }
            val spanX = max(1.0, maxX - minX)
            val spanY = max(1.0, maxY - minY)
            val padPx = 26f
            val scale = min(
                (size.width - padPx * 2) / spanX.toFloat(),
                (size.height - padPx * 2) / spanY.toFloat(),
            )
            val offX = (size.width - spanX.toFloat() * scale) / 2f
            val offY = (size.height - spanY.toFloat() * scale) / 2f

            fun px(x: Double, y: Double): Offset = Offset(
                offX + (x - minX).toFloat() * scale,
                size.height - offY - (y - minY).toFloat() * scale,
            )

            // 격자
            val grid = 62f
            var gx = 0f
            while (gx < size.width) {
                drawLine(Color(0xFF14213A), Offset(gx, 0f), Offset(gx, size.height), 1f)
                gx += grid
            }
            var gy = 0f
            while (gy < size.height) {
                drawLine(Color(0xFF14213A), Offset(0f, gy), Offset(size.width, gy), 1f)
                gy += grid
            }

            courses.forEachIndexed { index, track ->
                val color = courseColors[index % courseColors.size]
                val selected = track.id == selectedId
                val path = Path()
                var i = 0
                while (i < track.points.size) {
                    val p = track.points[i]
                    val o = px(p.x, p.y)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                    i += max(1, track.points.size / 220)
                }
                if (selected) {
                    drawPath(path, color.copy(alpha = 0.20f), style = Stroke(width = 13f, cap = StrokeCap.Round))
                }
                drawPath(
                    path,
                    color.copy(alpha = if (selected) 1f else 0.38f),
                    style = Stroke(width = if (selected) 5.5f else 2.6f, cap = StrokeCap.Round),
                )

                val start = px(track.points.first().x, track.points.first().y)
                val end = px(track.points.last().x, track.points.last().y)
                drawCircle(if (selected) color else color.copy(alpha = 0.5f), 8f, start)
                drawCircle(Color(0xFF06121C), 3.5f, start)
                drawCircle(if (selected) Color.White else Color.White.copy(alpha = 0.5f), 8f, end)
                drawCircle(color, 4f, end)
            }
        }
        // 범례
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            courses.forEachIndexed { index, t ->
                InfoChip(
                    text = "${t.label} ${t.difficulty.grade.label}",
                    color = if (t.id == selectedId) courseColors[index % courseColors.size] else courseColors[index % courseColors.size].copy(alpha = 0.6f),
                    filled = t.id == selectedId,
                )
            }
        }
        Row(
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "● 출발  ⚑ 도착",
                color = Hd.Muted,
                fontSize = 11.sp,
            )
        }
    }
}

/** 차량 카드용 탑다운 일러스트. */
@Composable
fun CarArtwork(car: CarSpec, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bodyW = when (car.body) {
            BodyStyle.HATCH -> w * 0.50f
            BodyStyle.COUPE -> w * 0.55f
            BodyStyle.SUV -> w * 0.58f
            BodyStyle.MUSCLE -> w * 0.60f
            BodyStyle.SUPER -> w * 0.62f
            BodyStyle.OFFROAD -> w * 0.60f
            BodyStyle.CLASSIC -> w * 0.56f
            BodyStyle.EV_GT -> w * 0.58f
            BodyStyle.RACER -> w * 0.64f
        }
        val bodyH = when (car.body) {
            BodyStyle.HATCH -> h * 0.74f
            BodyStyle.COUPE -> h * 0.86f
            BodyStyle.SUV -> h * 0.88f
            BodyStyle.MUSCLE -> h * 0.84f
            BodyStyle.SUPER -> h * 0.90f
            BodyStyle.OFFROAD -> h * 0.88f
            BodyStyle.CLASSIC -> h * 0.86f
            BodyStyle.EV_GT -> h * 0.88f
            BodyStyle.RACER -> h * 0.92f
        }
        val left = (w - bodyW) / 2f
        val top = (h - bodyH) / 2f
        val corner = CornerRadius(bodyW * 0.26f, bodyW * 0.26f)

        // 바퀴
        val wheelW = bodyW * 0.16f
        val wheelH = bodyH * 0.15f
        listOf(top + bodyH * 0.10f, top + bodyH * 0.72f).forEach { wy ->
            drawRoundRect(
                Color(0xFF0B1220),
                Offset(left - wheelW * 0.55f, wy),
                Size(wheelW, wheelH),
                CornerRadius(3f, 3f),
            )
            drawRoundRect(
                Color(0xFF0B1220),
                Offset(left + bodyW - wheelW * 0.45f, wy),
                Size(wheelW, wheelH),
                CornerRadius(3f, 3f),
            )
        }

        // 그림자 + 차체
        drawRoundRect(
            Color(0x66000000),
            Offset(left + 2f, top + 5f),
            Size(bodyW, bodyH),
            corner,
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(car.bodyColor, car.accentColor),
                start = Offset(left, top),
                end = Offset(left + bodyW, top + bodyH),
            ),
            topLeft = Offset(left, top),
            size = Size(bodyW, bodyH),
            cornerRadius = corner,
        )

        // 앞유리
        val glassTop = top + bodyH * 0.20f
        val glassH = bodyH * 0.16f
        drawRoundRect(
            Color(0xFF0B1220).copy(alpha = 0.85f),
            Offset(left + bodyW * 0.13f, glassTop),
            Size(bodyW * 0.74f, glassH),
            CornerRadius(6f, 6f),
        )
        // 뒷유리
        drawRoundRect(
            Color(0xFF0B1220).copy(alpha = 0.75f),
            Offset(left + bodyW * 0.15f, top + bodyH * 0.66f),
            Size(bodyW * 0.70f, glassH * 0.85f),
            CornerRadius(6f, 6f),
        )
        // 지붕 라인
        drawRoundRect(
            Color.White.copy(alpha = 0.16f),
            Offset(left + bodyW * 0.20f, top + bodyH * 0.38f),
            Size(bodyW * 0.60f, bodyH * 0.26f),
            CornerRadius(6f, 6f),
        )
        // 헤드라이트
        val lampW = bodyW * 0.20f
        val lampH = bodyH * 0.045f
        drawRoundRect(
            Color(0xFFFFF7C2),
            Offset(left + bodyW * 0.10f, top + bodyH * 0.03f),
            Size(lampW, lampH),
            CornerRadius(3f, 3f),
        )
        drawRoundRect(
            Color(0xFFFFF7C2),
            Offset(left + bodyW * 0.70f, top + bodyH * 0.03f),
            Size(lampW, lampH),
            CornerRadius(3f, 3f),
        )
        // 후미등
        drawRoundRect(
            Color(0xFFFF4D4D),
            Offset(left + bodyW * 0.10f, top + bodyH * 0.925f),
            Size(lampW, lampH),
            CornerRadius(3f, 3f),
        )
        drawRoundRect(
            Color(0xFFFF4D4D),
            Offset(left + bodyW * 0.70f, top + bodyH * 0.925f),
            Size(lampW, lampH),
            CornerRadius(3f, 3f),
        )
    }
}

/**
 * v0.9.2: 차고 상단 차량 카드용 **입체(3/4) 썸네일**.
 *
 * 도색([paint])을 그대로 입히고, 차종(해치백·쿠페·SUV·머슬카)의 비율 차이가 한눈에
 * 보이게 그린다. 기하 계산은 [CarArt3D](순수 Kotlin·단위 테스트 대상)가 맡고 여기서는
 * 색·그라데이션·그림자만 입힌다.
 *
 * 그리는 순서: 바닥 그림자 → 바퀴(차체에 가려 윗부분이 숨는다) → 차체 → 유리 →
 * 앞면·헤드라이트·그릴 → 미등 → 스포일러·데칼 → 네온 언더글로우.
 */
@Composable
fun CarArtwork3D(
    car: CarSpec,
    paint: PaintSpec,
    modifier: Modifier = Modifier,
) {
    val body = paint.bodyColor
    val light = lerp(body, Color.White, 0.38f)
    val deep = lerp(body, Color(0xFF05070C), 0.45f)
    val accent = car.accentColor
    val art = CarArt3D.of(car.body, paint.spoiler, paint.decal)
    val glow = if (paint.hasGlow) paint.glowColor else null

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun off(p: CarArt3D.Pt) = Offset(p.x * w, p.y * h)
        fun pathOf(pts: List<CarArt3D.Pt>) = Path().apply {
            pts.forEachIndexed { i, p ->
                val o = off(p)
                if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
            }
            close()
        }

        // ---- 바닥 그림자
        drawOval(
            color = Color(0x5A000000),
            topLeft = Offset(w * 0.06f, h * 0.80f),
            size = Size(w * 0.90f, h * 0.17f),
        )
        // ---- 네온 언더글로우(고르면 차 밑이 빛난다)
        if (glow != null) {
            drawOval(
                color = glow.copy(alpha = 0.55f),
                topLeft = Offset(w * 0.12f, h * 0.84f),
                size = Size(w * 0.78f, h * 0.12f),
            )
        }

        // ---- 지붕·보닛 위면(밝은 띠): 위에서 살짝 내려다본 느낌
        art.part(CarArt3D.Part.TOP_BAND)?.let {
            drawPath(
                pathOf(it.points),
                brush = Brush.verticalGradient(
                    listOf(lerp(light, Color.White, 0.25f), light),
                    startY = 0f,
                    endY = h * 0.62f,
                ),
            )
        }

        // ---- 측면 차체: 위는 하이라이트, 아래는 그림자
        art.part(CarArt3D.Part.SIDE)?.let {
            val b = it.bounds
            drawPath(
                pathOf(it.points),
                brush = Brush.verticalGradient(
                    colors = listOf(light, body, lerp(body, accent, 0.35f), deep),
                    startY = b[1] * h,
                    endY = h * 0.90f,
                ),
            )
            // 차체 테두리 — 어두운 배경에서도 실루엣이 떠 보이게
            drawPath(
                pathOf(it.points),
                color = lerp(deep, Color.Black, 0.35f).copy(alpha = 0.85f),
                style = Stroke(width = max(1f, h * 0.022f)),
            )
        }

        // ---- 바퀴: 바퀴집(어두운 테) → 타이어 → 림 → 허브
        val rimTint = when (paint.wheels) {
            WheelStyle.SPORT -> Color(0xFFB9C4D6)
            WheelStyle.MESH -> Color(0xFF8FA0BA)
            WheelStyle.DEEP_DISH -> Color(0xFFE2E8F2)
            WheelStyle.TURBINE -> Color(0xFFC7D2E2)
        }
        for ((i, wheel) in art.wheels.withIndex()) {
            val rx = wheel.r * h * 1.06f
            val ry = wheel.r * h
            val c = Offset(wheel.cx * w, wheel.cy * h)
            // 바퀴집 그림자 — 차체에 파인 홈처럼 보이게
            drawOval(
                color = lerp(deep, Color.Black, 0.45f),
                topLeft = Offset(c.x - rx * 1.22f, c.y - ry * 1.22f),
                size = Size(rx * 2.44f, ry * 2.44f),
            )
            drawOval(
                color = Color(0xFF0D1017),
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2f, ry * 2f),
            )
            drawOval(
                color = rimTint.copy(alpha = if (i == 0) 0.78f else 0.92f),
                topLeft = Offset(c.x - rx * 0.56f, c.y - ry * 0.56f),
                size = Size(rx * 1.12f, ry * 1.12f),
            )
            drawOval(
                color = Color(0xFF06090E),
                topLeft = Offset(c.x - rx * 0.26f, c.y - ry * 0.26f),
                size = Size(rx * 0.52f, ry * 0.52f),
            )
        }

        // ---- 옆 유리창 + 반사광
        art.part(CarArt3D.Part.GLASS)?.let {
            drawPath(pathOf(it.points), color = Color(0xFF101A2A))
            drawPath(
                pathOf(it.points),
                color = Color(0xFF7FD3F5).copy(alpha = 0.20f),
                style = Stroke(width = max(1f, h * 0.018f)),
            )
        }
        art.part(CarArt3D.Part.GLASS_SHINE)?.let {
            drawPath(pathOf(it.points), color = Color.White.copy(alpha = 0.22f))
        }

        // ---- 앞면 페이시아 · 헤드라이트 · 그릴
        art.part(CarArt3D.Part.FRONT)?.let {
            drawPath(pathOf(it.points), color = lerp(body, Color.Black, 0.22f))
        }
        art.part(CarArt3D.Part.HEADLIGHT)?.let {
            drawPath(pathOf(it.points), color = Color(0xFFFFF6C8))
        }
        art.part(CarArt3D.Part.GRILLE)?.let {
            drawPath(pathOf(it.points), color = Color(0xFF0A0D14))
        }

        // ---- 뒤 미등
        art.part(CarArt3D.Part.TAILLIGHT)?.let {
            drawPath(pathOf(it.points), color = Color(0xFFFF4D5E))
        }

        // ---- 스포일러 · 데칼
        art.part(CarArt3D.Part.SPOILER)?.let {
            drawPath(pathOf(it.points), color = lerp(deep, Color.Black, 0.30f))
        }
        art.part(CarArt3D.Part.STRIPE)?.let {
            drawPath(pathOf(it.points), color = Color.White.copy(alpha = 0.78f))
        }
    }
}

/**
 * v0.9.4: **전역 BGM 온/오프 스위치**.
 *
 * 어느 메뉴(주행·차고·드라이버·기록)에서든 같은 모양으로 보이는 한 칸짜리 스위치다.
 *  - 한 번 누르면 켜고 끈다([BgmPlayer.toggleEnabled]) — 곡을 고르지 않아도 된다.
 *  - 길게 누르면 곡 목록(BGM 시트)이 열린다.
 *  - 켜짐/꺼짐·곡 이름은 플레이어 상태를 그대로 읽으므로, 곡을 바꾸거나 일시정지해도
 *    모든 화면의 스위치가 같이 바뀐다.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BgmToggleButton(
    player: BgmPlayer,
    modifier: Modifier = Modifier,
    onOpenList: (() -> Unit)? = null,
    compact: Boolean = true,
) {
    val on = player.enabled
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) Hd.Cyan.copy(alpha = 0.14f) else Hd.Bg2)
            .combinedClickable(
                onClick = { player.toggleEnabled() },
                onLongClick = onOpenList,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (on) "🎵" else "🔇", fontSize = if (compact) 20.sp else 22.sp, maxLines = 1)
            Text(
                if (on) "BGM 켬" else "BGM 끔",
                color = if (on) Hd.Cyan else Hd.Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
        }
    }
}

/**
 * v0.9.1: 상단 아이콘 버튼(BGM·도움말). 44dp 터치 영역을 지킨다.
 */
@Composable
fun TopIconButton(
    icon: String,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Hd.Cyan.copy(alpha = 0.18f) else Hd.Surface)
            .border(1.dp, if (active) Hd.Cyan else Hd.Stroke, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .size(width = 54.dp, height = 46.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, fontSize = 17.sp, maxLines = 1)
        Text(
            label,
            color = if (active) Hd.Cyan else Hd.Muted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * v0.9.1: 한 번에 고르는 둥근 칩. 높이 42dp 로 손가락이 편하게, 글자는 13sp 이상.
 */
@Composable
fun ChipButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Hd.Cyan,
    height: Dp = 42.dp,
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(if (selected) color.copy(alpha = 0.18f) else Hd.Surface2)
            .border(1.dp, if (selected) color else Hd.Stroke, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) color else Hd.Text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** 작은 섹션 제목 — 큰 제목 없이 한 줄로 구역을 나눈다. */
@Composable
fun SectionLabel(text: String, color: Color = Hd.Muted, modifier: Modifier = Modifier) {
    Text(
        text,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier,
    )
}

/** 홈의 차량·드라이버 타일처럼 "지금 고른 것"을 한 장으로 보여 주는 카드. */
@Composable
fun SelectionTile(
    title: String,
    value: String,
    sub: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Hd.Cyan,
    leading: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .heightIn(min = 84.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(
                value,
                color = Hd.Text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                sub,
                color = accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Text("›", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
fun StatPill(label: String, value: String, color: Color = Hd.Text) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Hd.Surface2)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}
