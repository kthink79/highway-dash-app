package com.highwaydash.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.game.CarSpec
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
        }
        val bodyH = when (car.body) {
            BodyStyle.HATCH -> h * 0.74f
            BodyStyle.COUPE -> h * 0.86f
            BodyStyle.SUV -> h * 0.88f
            BodyStyle.MUSCLE -> h * 0.84f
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
