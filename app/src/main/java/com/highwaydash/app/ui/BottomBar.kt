package com.highwaydash.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.ui.theme.Hd

/**
 * v0.9.1: 하단 탭 4개(주행 · 차고 · 드라이버 · 기록).
 *
 * 흩어져 있던 기록·튜닝·드라이버 진입을 손이 닿는 곳에 모으고, 어디서든 한 번에 오간다.
 * 시스템 내비게이션 바(navigationBarsPadding)에 버튼이 가리지 않도록 아래 여백을 비운다.
 */
@Composable
internal fun BottomBar(
    current: MainTab,
    onSelect: (MainTab) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Hd.Bg2)
            .navigationBarsPadding()
    ) {
        Column(Modifier.fillMaxWidth().height(1.dp).background(Hd.Stroke)) {}
        Row(
            Modifier
                .fillMaxWidth()
                .height(66.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (tab in MainTab.entries) {
                val on = tab == current
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (on) Hd.Cyan.copy(alpha = 0.12f) else Hd.Bg2)
                        .clickable { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(tab.icon, fontSize = if (on) 22.sp else 20.sp, maxLines = 1)
                    Text(
                        tab.label,
                        color = if (on) Hd.Cyan else Hd.Muted,
                        fontSize = 11.sp,
                        fontWeight = if (on) FontWeight.Black else FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
