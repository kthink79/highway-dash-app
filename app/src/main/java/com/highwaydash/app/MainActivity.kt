package com.highwaydash.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.highwaydash.app.ui.HighwayDashApp
import com.highwaydash.app.ui.theme.Hd
import com.highwaydash.app.ui.theme.HighwayDashTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 지난 실행이 예외로 끝났다면 그 요약이 여기에 담긴다(정상 실행이면 null).
        val pendingCrash = CrashReporter.pending(this)
        setContent {
            HighwayDashTheme {
                Box(Modifier.fillMaxSize().background(Hd.Bg).systemBarsPadding()) {
                    HighwayDashApp()
                    var crash by remember { mutableStateOf(pendingCrash) }
                    crash?.let { info ->
                        CrashReportOverlay(
                            info = info,
                            onClose = {
                                CrashReporter.clear(this@MainActivity)
                                crash = null
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 지난 실행의 비정상 종료 요약(v0.3.4).
 *
 * 사용자가 원인 없이 "그냥 종료"만 겪지 않도록, 저장해 둔 크래시 요약을 보여 주고
 * "복사" 로 클립보드에 담거나 "닫기" 로 지울 수 있게 한다. 정상 실행에서는 뜨지 않는다.
 */
@Composable
private fun CrashReportOverlay(info: CrashInfo, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xD9050A12)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Hd.Surface)
                .border(1.dp, Hd.Stroke, RoundedCornerShape(18.dp))
                .padding(18.dp),
        ) {
            Text(
                "지난 실행이 비정상 종료되었습니다",
                color = Hd.Text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Black,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "같은 문제를 고칠 수 있도록 아래 내용을 복사해 보내 주세요.",
                color = Hd.Muted,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(12.dp))

            MetaRow("시각", if (info.at.isBlank()) "-" else info.at)
            MetaRow("버전", if (info.version.isBlank()) "-" else info.version)
            MetaRow("스레드", info.thread.ifBlank { "-" })
            Text(
                info.headline(),
                color = Hd.Red,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 190.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Hd.Bg2)
                    .border(1.dp, Hd.Stroke, RoundedCornerShape(10.dp))
                    .padding(10.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    info.stack.ifBlank { info.summary() },
                    color = Hd.Muted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 14.sp,
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Hd.Cyan)
                        .clickable {
                            clipboard.setText(AnnotatedString(info.summary()))
                            copied = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (copied) "복사됨" else "복사",
                        color = Color(0xFF04131A),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Box(
                    Modifier
                        .width(110.dp)
                        .height(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Hd.Surface2)
                        .border(1.dp, Hd.Stroke, RoundedCornerShape(14.dp))
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("닫기", color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(Modifier.padding(vertical = 1.dp)) {
        Text(label, color = Hd.Muted, fontSize = 11.sp, modifier = Modifier.width(44.dp))
        Text(
            value,
            color = Hd.Text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
