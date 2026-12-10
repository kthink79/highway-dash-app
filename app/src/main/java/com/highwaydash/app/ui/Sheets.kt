package com.highwaydash.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.audio.BgmTracks
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.ui.theme.Hd

/**
 * v0.9.1: 홈에서 여는 바텀 시트.
 *
 * 준비 화면에 늘어서 있던 설정(날씨·교통·고스트)·BGM·플레이 방법을 필요할 때만 펼친다.
 * 시트는 화면 아래에서 올라오고, 바깥을 누르거나 뒤로가기로 닫는다.
 */
@Composable
internal fun AppBottomSheet(
    title: String,
    sub: String? = null,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3050A12))
            .clickable { onDismiss() },
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Hd.Surface)
                .border(1.dp, Hd.Stroke, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                // 시트 안을 눌렀을 때는 닫히지 않게 터치만 소비한다.
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 18.dp),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(44.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Hd.Stroke)
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Hd.Text, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    if (sub != null) {
                        Text(sub, color = Hd.Muted, fontSize = 12.sp)
                    }
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Hd.Surface2)
                        .border(1.dp, Hd.Stroke, CircleShape)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

/**
 * 주행 조건 시트 — 날씨 · 교통량 · 타임 어택(고스트).
 * 일일 챌린지 중에는 조건이 고정이라 바꿀 수 없다는 것만 알려 준다.
 */
@Composable
internal fun ConditionsSheet(
    weather: WeatherType,
    traffic: TrafficLevel,
    timeAttack: Boolean,
    hasGhost: Boolean,
    locked: Boolean,
    onWeather: (WeatherType) -> Unit,
    onTraffic: (TrafficLevel) -> Unit,
    onTimeAttack: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AppBottomSheet(
        title = "주행 조건",
        sub = if (locked) "오늘의 챌린지는 조건이 고정입니다" else "다음 주행부터 적용됩니다",
        onDismiss = onDismiss,
    ) {
        SectionLabel("날씨", Hd.Cyan)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for (w in WeatherType.entries) {
                val on = w == weather
                Column(
                    Modifier
                        .weight(1f)
                        .height(76.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (on) Hd.Cyan.copy(alpha = 0.14f) else Hd.Surface2)
                        .border(1.5.dp, if (on) Hd.Cyan else Hd.Stroke, RoundedCornerShape(16.dp))
                        .clickable(enabled = !locked) { onWeather(w) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(w.icon, fontSize = 22.sp)
                    Text(
                        w.label,
                        color = if (on) Hd.Cyan else Hd.Text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("교통량", Hd.Cyan)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for (t in TrafficLevel.entries) {
                val on = t == traffic
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 70.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (on) Hd.Amber.copy(alpha = 0.14f) else Hd.Surface2)
                        .border(1.5.dp, if (on) Hd.Amber else Hd.Stroke, RoundedCornerShape(16.dp))
                        .clickable(enabled = !locked) { onTraffic(t) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Text(
                        t.label,
                        color = if (on) Hd.Amber else Hd.Text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                    Text(
                        if (t == TrafficLevel.RUSH) "차량 2배 · 점수 ×1.6" else "기본 교통량",
                        color = Hd.Muted,
                        fontSize = 11.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("타임 어택", Hd.Cyan)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Hd.Surface2)
                .border(1.dp, Hd.Stroke, RoundedCornerShape(16.dp))
                .clickable(enabled = !locked && hasGhost) { onTimeAttack(!timeAttack) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("👻 베스트 런 고스트", color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (hasGhost) "내 최고 기록의 차와 함께 달립니다"
                    else "이 코스 기록을 세우면 다음 주행부터 고스트가 함께 달립니다",
                    color = Hd.Muted,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (timeAttack && hasGhost) Hd.Cyan.copy(alpha = 0.22f) else Hd.Surface)
                    .border(1.dp, if (timeAttack && hasGhost) Hd.Cyan else Hd.Stroke, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    if (!hasGhost) "없음" else if (timeAttack) "켜짐" else "꺼짐",
                    color = if (timeAttack && hasGhost) Hd.Cyan else Hd.Muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

/** BGM 시트 — 곡 목록까지 한 번에 고른다. */
@Composable
internal fun BgmSheet(player: BgmPlayer, onDismiss: () -> Unit) {
    AppBottomSheet(
        title = "드라이브 BGM",
        sub = "${BgmTracks.countLabel} · 셔플 · 어디서나 켜고 끄기 · 주행 중에도 바꿀 수 있습니다",
        onDismiss = onDismiss,
    ) {
        BgmPanel(player)
    }
}

/** 플레이 방법 — 예전 준비 화면 아래쪽의 긴 설명 글은 여기로 모았다. */
@Composable
internal fun HelpSheet(onDismiss: () -> Unit) {
    AppBottomSheet(
        title = "플레이 방법",
        sub = "한 번 읽으면 바로 달릴 수 있습니다",
        onDismiss = onDismiss,
    ) {
        val rows = listOf(
            "🏁" to "출발·도착을 고르면 실제 도로에서 코스 1·2·3이 만들어집니다.",
            "🗺" to "코스는 난이도(상·중·하)와 거리·차선 수로 비교해 고르세요.",
            "👆" to "화면을 좌우로 드래그하거나 아래 좌·우 버튼으로 조향합니다(자동 가속).",
            "⚡" to "차량 사이를 스치면 니트로가 충전됩니다. 제동은 아래 BRAKE 버튼.",
            "🪙" to "코인으로 차고에서 성능을 올리고, 정비소 아이템을 사 두면 주행 중 한 번에 씁니다.",
            "🛣" to "차선이 늘거나 줄어드는 구간은 표지판과 노면 화살표로 안내됩니다.",
            "👻" to "타임 어택에서 내 최고 기록의 고스트와 함께 달릴 수 있습니다.",
            "🗓" to "오늘의 챌린지는 하루 한 번, 같은 조건으로 겨루는 코스입니다.",
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((icon, text) in rows) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(icon, fontSize = 15.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(text, color = Hd.Text, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "하이웨이 대시 v0.9.4 · 실제 도로 경로 · OpenGL 3D 레이싱",
            color = Hd.Muted,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
