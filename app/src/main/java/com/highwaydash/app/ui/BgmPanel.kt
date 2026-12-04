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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.audio.BgmPlayer
import com.highwaydash.app.audio.BgmTracks
import com.highwaydash.app.ui.theme.Hd

/**
 * v0.9.1: 드라이브 BGM 플레이어 UI.
 *
 * 준비 화면(=홈의 🎵 시트)에서는 곡 목록까지, 주행 중 일시정지 메뉴에서는 [compact] 로
 * 재생·이전·다음·셔플만 보여 준다. 버튼은 44dp 이상으로 키워 손가락으로 정확히 누른다.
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
            .background(if (compact) Hd.Surface2 else Hd.Surface2)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "🎵 ${player.track.title}",
                    color = Hd.Text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${player.track.icon} ${player.track.mood} · ${if (player.playing) "재생 중" else "멈춤"}",
                    color = if (player.playing) Hd.Cyan else Hd.Muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            BgmButton(
                label = "🔀",
                tintColor = Hd.Violet,
                active = player.shuffle,
            ) { player.setShuffleMode(!player.shuffle) }
            Spacer(Modifier.width(6.dp))
            BgmButton("⏮") { player.previous() }
            Spacer(Modifier.width(6.dp))
            BgmButton(if (player.playing) "⏸" else "▶", tintColor = Hd.Cyan) { player.toggle() }
            Spacer(Modifier.width(6.dp))
            BgmButton("⏭") { player.next() }
        }

        if (!compact) {
            Spacer(Modifier.height(12.dp))
            Text("곡 선택", color = Hd.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 1.dp),
            ) {
                items(BgmTracks.list) { t ->
                    val index = BgmTracks.list.indexOf(t)
                    val current = index == player.currentIndex
                    Row(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (current) Hd.Cyan.copy(alpha = 0.18f) else Hd.Surface)
                            .border(1.dp, if (current) Hd.Cyan else Hd.Stroke, RoundedCornerShape(12.dp))
                            .clickable { player.select(index) }
                            .padding(horizontal = 12.dp),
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
                Spacer(Modifier.height(8.dp))
                Text(player.error ?: "", color = Hd.Amber, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun BgmButton(
    label: String,
    tintColor: Color? = null,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = tintColor ?: if (active) Hd.Cyan else Hd.Text
    Box(
        Modifier
            .size(44.dp)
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
