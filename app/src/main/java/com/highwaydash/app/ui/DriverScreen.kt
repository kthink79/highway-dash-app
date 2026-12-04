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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import com.highwaydash.app.game.DriverRoster
import com.highwaydash.app.game.DriverSpec
import com.highwaydash.app.game.GarageState
import com.highwaydash.app.game.ProfileFrame
import com.highwaydash.app.ui.theme.Hd

/**
 * v0.9.1 드라이버 탭.
 *
 * 예전에는 드라이버마다 긴 소개·대사·꾸미기 판을 모두 펼쳐 두어 11명을 훑기 어려웠다.
 * 이제 한 줄 카드로 이름·역할·패시브만 보여 주고, 장착한 드라이버만 꾸미기(프레임·칭호·바이저)를
 * 펼친다. 장착은 카드 안 버튼 한 번으로 된다.
 */
@Composable
internal fun DriverSelectScreen(
    garage: GarageState,
    onEquip: (String) -> Unit,
    onFrame: (String, ProfileFrame) -> Unit,
    onTitle: (String, String) -> Unit,
    onVisor: (String, Int) -> Unit,
) {
    val equipped = DriverRoster.byId(garage.driverId)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("드라이버", color = Hd.Text, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text("패시브 스킬과 꾸미기", color = Hd.Muted, fontSize = 11.sp)
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Hd.Amber.copy(alpha = 0.16f))
                    .border(1.dp, Hd.Amber.copy(alpha = 0.7f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text("🪙 ${garage.coins}", color = Hd.Amber, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(DriverRoster.all) { d ->
                DriverCard(
                    d = d,
                    selected = d.id == equipped.id,
                    garage = garage,
                    onEquip = onEquip,
                    onFrame = onFrame,
                    onTitle = onTitle,
                    onVisor = onVisor,
                )
            }
        }
    }
}

@Composable
private fun DriverCard(
    d: DriverSpec,
    selected: Boolean,
    garage: GarageState,
    onEquip: (String) -> Unit,
    onFrame: (String, ProfileFrame) -> Unit,
    onTitle: (String, String) -> Unit,
    onVisor: (String, Int) -> Unit,
) {
    val frame = garage.frameFor(d.id)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) Hd.Surface2 else Hd.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) d.accent else Hd.Stroke, RoundedCornerShape(20.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(d.accent.copy(alpha = 0.2f))
                    .border(2.dp, frame.accent, RoundedCornerShape(16.dp))
            ) {
                DriverAvatar(d, 64.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name, color = Hd.Text, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1)
                    Spacer(Modifier.width(5.dp))
                    Text(d.romanized, color = d.accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Text(d.role, color = Hd.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(d.accent.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "${d.passive.icon} ${d.passiveText}",
                            color = d.accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            if (selected) {
                InfoChip("장착 중", d.accent, filled = true)
            } else {
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Hd.Surface)
                        .border(1.dp, d.accent, RoundedCornerShape(14.dp))
                        .clickable { onEquip(d.id) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("장착", color = d.accent, fontSize = 13.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        if (selected) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hd.Stroke))
            Spacer(Modifier.height(10.dp))
            Text("프로필 프레임", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in ProfileFrame.entries) {
                    val on = frame == f
                    Box(
                        Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) f.accent.copy(alpha = 0.25f) else Hd.Bg)
                            .border(1.dp, if (on) f.accent else Hd.Stroke, RoundedCornerShape(10.dp))
                            .clickable { onFrame(d.id, f) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            f.label,
                            color = if (on) f.accent else Hd.Muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("칭호", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (t in DriverRoster.titles.take(4)) {
                    val on = garage.titleFor(d.id) == t
                    Box(
                        Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) Hd.Cyan.copy(alpha = 0.2f) else Hd.Bg)
                            .border(1.dp, if (on) Hd.Cyan else Hd.Stroke, RoundedCornerShape(10.dp))
                            .clickable { onTitle(d.id, t) }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            t,
                            color = if (on) Hd.Cyan else Hd.Muted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("헬멧 바이저", color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((i, v) in GarageState.visorColors.withIndex()) {
                    val on = garage.visorFor(d.id) == i
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .clickable { onVisor(d.id, i) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(v.second)
                                .border(if (on) 3.dp else 1.dp, if (on) Hd.Text else Hd.Stroke, CircleShape)
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(6.dp))
            Text(
                "\u201C${d.quoteStart}\u201D",
                color = d.accent.copy(alpha = 0.85f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
