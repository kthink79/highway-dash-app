package com.highwaydash.app.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.audio.BgmTracks
import com.highwaydash.app.ui.theme.Hd

/**
 * 드라이브 BGM 플레이어 UI.
 *
 * v0.9.1: 준비 화면(=홈의 🎵 시트)에서는 곡 목록까지, 주행 중 일시정지 메뉴에서는 [compact] 로
 * 재생·이전·다음·셔플만 보여 준다. 버튼은 44dp 이상으로 키워 손가락으로 정확히 누른다.
 *
 * v0.9.4: 10곡으로 늘어 곡 목록을 **두 줄 카드**로 바꿔 모든 곡이 스크롤 없이 보이게 했고,
 * 맨 위에 온/오프 스위치를 두어 시트 안에서도 한 번에 끌 수 있다.
 */
@Composable
fun BgmPanel(
    player: BgmPlayer,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Hd.Surface2)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        // ---- 온/오프 스위치 + 지금 곡
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (player.enabled) Hd.Cyan.copy(alpha = 0.22f) else Hd.Surface)
                    .border(1.5.dp, if (player.enabled) Hd.Cyan else Hd.Stroke, CircleShape)
                    .clickable { player.toggleEnabled() },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (player.enabled) "🎵" else "🔇", fontSize = 20.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    player.track.title,
                    color = Hd.Text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (player.enabled) {
                        "${player.track.icon} ${player.track.mood} · 재생 중"
                    } else {
                        "BGM 꺼짐 · 위 버튼으로 켜기"
                    },
                    color = if (player.enabled) Hd.Cyan else Hd.Muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // ---- 조작: 한 줄을 꽉 채우는 네 버퉤(높이 44dp 이상, 폭 균등)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            BgmButton("🔀", tintColor = Hd.Violet, active = player.shuffle, modifier = Modifier.weight(1f)) {
                player.setShuffleMode(!player.shuffle)
            }
            BgmButton("⏮", modifier = Modifier.weight(1f)) { player.previous() }
            BgmButton(
                if (player.playing) "⏸" else "▶",
                tintColor = Hd.Cyan,
                modifier = Modifier.weight(1f),
            ) { player.toggle() }
            BgmButton("⏭", modifier = Modifier.weight(1f)) { player.next() }
        }

        if (!compact) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("곡 선택", color = Hd.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text(
                    "${BgmTracks.countLabel} · 길게 눌러도 켜고 끕니다",
                    color = Hd.Muted.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(6.dp))
            // v0.9.4: 10곡이 한눈에 — 두 칸씩 줄을 맞춘 카드
            for (row in BgmTracks.list.indices.chunked(2)) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (index in row) {
                        val t = BgmTracks.list[index]
                        val current = index == player.currentIndex
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (current) Hd.Cyan.copy(alpha = 0.18f) else Hd.Surface)
                                .border(1.dp, if (current) Hd.Cyan else Hd.Stroke, RoundedCornerShape(12.dp))
                                .clickable { player.select(index) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(t.icon, fontSize = 13.sp)
                            Spacer(Modifier.width(5.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.title,
                                    color = if (current) Hd.Cyan else Hd.Text,
                                    fontSize = 12.sp,
                                    fontWeight = if (current) FontWeight.Black else FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (t.lengthLabel.isNotEmpty()) {
                                    Text(t.lengthLabel, color = Hd.Muted, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (player.error != null) {
                Spacer(Modifier.height(2.dp))
                Text(player.error ?: "", color = Hd.Amber, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun BgmButton(
    label: String,
    modifier: Modifier = Modifier,
    tintColor: Color? = null,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = tintColor ?: if (active) Hd.Cyan else Hd.Text
    Box(
        modifier
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(
                when {
                    active -> tint.copy(alpha = 0.24f)
                    tintColor != null -> tint.copy(alpha = 0.16f)
                    else -> Hd.Surface
                }
            )
            .border(1.dp, if (active || tintColor != null) tint else Hd.Stroke, RoundedCornerShape(13.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Black)
    }
}
