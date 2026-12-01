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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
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
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.audio.BgmTracks
import com.highwaydash.app.ui.theme.Hd

/**
 * v0.7.0: 드라이브 BGM 플레이어 UI.
 *
 * 준비 화면에서는 곡 목록까지, 경기 중 일시정지 메뉴에서는 [compact] 로
 * 재생·이전·다음·셔플만 보여 준다.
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
            .background(Hd.Surface)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("🎵 드라이브 BGM", color = Hd.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${player.track.icon} ${player.track.title} · ${player.track.mood}",
                    color = if (player.playing) Hd.Cyan else Hd.Muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            // 셔플
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (player.shuffle) Hd.Violet.copy(alpha = 0.22f) else Hd.Surface2)
                    .border(1.dp, if (player.shuffle) Hd.Violet else Hd.Stroke, RoundedCornerShape(12.dp))
                    .clickable { player.setShuffleMode(!player.shuffle) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(
                    "🔀 셔플",
                    color = if (player.shuffle) Hd.Violet else Hd.Muted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                )
            }
            Spacer(Modifier.width(6.dp))
            // 이전 · 재생 · 다음
            BgmButton("⏮") { player.previous() }
            Spacer(Modifier.width(5.dp))
            BgmButton(if (player.playing) "⏸" else "▶", accent = true) { player.toggle() }
            Spacer(Modifier.width(5.dp))
            BgmButton("⏭") { player.next() }
        }

        if (!compact) {
            Spacer(Modifier.height(10.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 1.dp),
            ) {
                items(BgmTracks.list) { t ->
                    val index = BgmTracks.list.indexOf(t)
                    val current = index == player.currentIndex
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (current) Hd.Cyan.copy(alpha = 0.18f) else Hd.Surface2)
                            .border(1.dp, if (current) Hd.Cyan else Hd.Stroke, RoundedCornerShape(12.dp))
                            .clickable { player.select(index) }
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(t.icon, fontSize = 13.sp)
                        Spacer(Modifier.width(5.dp))
                        Text(
                            t.title,
                            color = if (current) Hd.Cyan else Hd.Text,
                            fontSize = 12.sp,
                            fontWeight = if (current) FontWeight.Black else FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (player.error != null) {
                Spacer(Modifier.height(6.dp))
                Text(player.error ?: "", color = Hd.Amber, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun BgmButton(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (accent) Hd.Cyan.copy(alpha = 0.20f) else Hd.Surface2)
            .border(1.dp, if (accent) Hd.Cyan else Hd.Stroke, RoundedCornerShape(11.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (accent) Hd.Cyan else Hd.Text, fontSize = 13.sp)
    }
}
