package com.highwaydash.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.game.DailyRecord
import com.highwaydash.app.game.formatTime
import com.highwaydash.app.ui.theme.Hd

/**
 * v0.9.1 기록 탭 — 상단 '기록' 버튼으로만 열리던 창을 탭으로 옮겼다.
 * 코스 최고 기록과 일일 챌린지 기록을 한 번에 훑는다.
 */
@Composable
internal fun RecordsScreen(
    records: List<RaceRecord>,
    daily: List<DailyRecord>,
    totalRuns: Long,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("기록", color = Hd.Text, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text("지금까지 ${totalRuns}회 주행 · 코스별 자동 저장", color = Hd.Muted, fontSize = 11.sp)
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                SectionLabel("🏁 코스 최고 기록", Hd.Amber)
            }
            if (records.isEmpty()) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Hd.Surface)
                            .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
                            .padding(16.dp),
                    ) {
                        Text("아직 기록이 없습니다", color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Black)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "주행 탭에서 코스를 고르고 완주하면 여기에 최고 기록이 쌓입니다.",
                            color = Hd.Muted,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            items(records) { r ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Hd.Surface)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${r.fromName} → ${r.toName}",
                            color = Hd.Text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${r.trackLabel} · ${r.carName}" + (if (r.hasGhost) " · 👻 고스트" else ""),
                            color = Hd.Muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatTime(r.timeSeconds), color = Hd.Amber, fontSize = 18.sp, fontWeight = FontWeight.Black)
                        Text("${r.grade}등급 · 추월 ${r.nearMisses}", color = Hd.Muted, fontSize = 11.sp)
                    }
                }
            }

            if (daily.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(6.dp))
                    SectionLabel("🗓 일일 챌린지 기록", Hd.Violet)
                }
                items(daily) { d ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Hd.Surface)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(d.dateKey, color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "${d.routeLabel} · ${d.carName}",
                                color = Hd.Muted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatTime(d.timeSeconds), color = Hd.Violet, fontSize = 18.sp, fontWeight = FontWeight.Black)
                            Text("${d.grade} · ${d.attempts}회 도전", color = Hd.Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
