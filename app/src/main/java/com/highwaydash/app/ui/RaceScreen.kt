package com.highwaydash.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.EventKind
import com.highwaydash.app.game.Input
import com.highwaydash.app.game.RaceSim
import com.highwaydash.app.game.RaceStatus
import com.highwaydash.app.game.ResultCalculator
import com.highwaydash.app.game.TrafficLevel
import com.highwaydash.app.game.WeatherType
import com.highwaydash.app.game.formatTime
import com.highwaydash.app.route.Track
import com.highwaydash.app.ui.render.drawRaceScene
import com.highwaydash.app.ui.theme.Hd
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun RaceScreen(
    course: Track,
    car: CarSpec,
    weather: WeatherType,
    traffic: TrafficLevel,
    runKey: Int,
    onFinish: (com.highwaydash.app.game.RaceResult) -> Unit,
    onExit: () -> Unit,
) {
    val sim = remember(runKey) { RaceSim(course, car, weather, traffic, seed = System.nanoTime()) }
    val textMeasurer = rememberTextMeasurer()

    var frame by remember { mutableLongStateOf(0L) }
    var hudTick by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    var steerHold by remember { mutableDoubleStateOf(0.0) }
    var dragSteer by remember { mutableDoubleStateOf(0.0) }
    var brakeHold by remember { mutableDoubleStateOf(0.0) }
    var nitroHold by remember { mutableStateOf(false) }

    LaunchedEffect(runKey) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                var dt = (now - last) / 1_000_000_000.0
                last = now
                if (dt > 0.05) dt = 0.05
                if (!paused && !finished) {
                    val steer = (steerHold + dragSteer).coerceIn(-1.0, 1.0)
                    sim.step(dt, Input(steer = steer, brake = brakeHold, nitro = nitroHold))
                }
                frame++
                if (sim.status == RaceStatus.FINISHED) finished = true
                if (frame % 4 == 0L) hudTick++
            }
        }
    }

    LaunchedEffect(finished) {
        if (finished) {
            delay(1700)
            onFinish(ResultCalculator.from(sim))
        }
    }

    Box(Modifier.fillMaxSize().background(Hd.Bg)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // 화면 폭의 11%를 끌면 풀 조향. 좌우 버튼과 비슷한 반응 속도를 낸다.
                    val maxAcc = (size.width * 0.11f).coerceAtLeast(1f)
                    var acc = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            acc = 0f
                            dragSteer = 0.0
                        },
                        onDragEnd = { dragSteer = 0.0 },
                        onDragCancel = { dragSteer = 0.0 },
                        onHorizontalDrag = { change, amount ->
                            // 누적치를 ±maxAcc로 묶어 반대 방향으로 돌리면 즉시 반응한다.
                            acc = (acc + amount).coerceIn(-maxAcc, maxAcc)
                            dragSteer = (acc / maxAcc).coerceIn(-1f, 1f).toDouble()
                            change.consume()
                        },
                    )
                }
        ) {
            frame
            drawRaceScene(sim, sim.elapsed, textMeasurer)
        }

        // ---------------- 상단 HUD
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "${sim.speedKmh.roundToInt()}",
                            color = Hd.Text,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("km/h", color = Hd.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        InfoChip(text = "${weather.icon} ${weather.label}", color = Hd.Cyan)
                        InfoChip(
                            text = if (traffic == TrafficLevel.RUSH) "러쉬아워" else "한산",
                            color = if (traffic == TrafficLevel.RUSH) Hd.Amber else Hd.Muted,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(formatTime(sim.totalTime), color = Hd.Text, fontSize = 16.sp, fontWeight = FontWeight.Black)
                            Text("경과", color = Hd.Muted, fontSize = 9.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Hd.Surface.copy(alpha = 0.75f))
                                .border(1.dp, Hd.Stroke, RoundedCornerShape(13.dp))
                                .pointerInput(Unit) { detectTapGestures { paused = !paused } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (paused) "▶" else "❚❚", color = Hd.Text, fontSize = 15.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    MiniRadar(sim, hudTick, Modifier.width(96.dp).height(112.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            ProgressBar(sim.progress, sim.remaining, course)
        }

        // ---------------- 중앙 이벤트
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 150.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val showEvent = sim.elapsed - sim.lastEventAt < 1.3
            if (showEvent) {
                val color = when (sim.lastEventKind) {
                    EventKind.NEAR_MISS -> Hd.Cyan
                    EventKind.COLLISION -> Hd.Red
                    EventKind.WALL -> Hd.Red
                    EventKind.TOW -> Hd.Amber
                    EventKind.COIN -> Hd.Amber
                    EventKind.REPAIR -> Hd.Green
                    EventKind.TURBO -> Hd.Cyan
                    EventKind.NONE -> Hd.Text
                }
                Text(
                    sim.lastEvent,
                    color = color,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                )
            }
            if (sim.combo >= 2) {
                Spacer(Modifier.height(4.dp))
                Text("콤보 ×${sim.combo}", color = Hd.Violet, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            if (sim.status == RaceStatus.TOWING) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "긴급 견인 중… +10초",
                    color = Hd.Amber,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                )
            } else if (sim.curveLoad() > 1.05 && sim.speed > 18) {
                Spacer(Modifier.height(10.dp))
                Text("곡선 감속!", color = Hd.Red, fontSize = 17.sp, fontWeight = FontWeight.Black)
            }
        }

        // ---------------- 하단 계기 + 조작
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HudBar("내구도", (sim.hp / 100.0).toFloat(), if (sim.hp > 40) Hd.Green else Hd.Red, "${sim.hp.roundToInt()}%", Modifier.weight(1f))
                HudBar("니트로", sim.nitro.toFloat(), Hd.Cyan, "${(sim.nitro * 100).roundToInt()}%", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().height(88.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HoldButton("◀", "좌", Hd.Cyan, Modifier.weight(1f)) { steerHold = if (it) -1.0 else 0.0 }
                HoldButton("제동", "BRAKE", Hd.Red, Modifier.width(74.dp)) { brakeHold = if (it) 1.0 else 0.0 }
                HoldButton(
                    "니트로",
                    if (sim.nitro > 0.05) "BOOST" else "충전",
                    if (sim.nitro > 0.05) Hd.Violet else Hd.Muted,
                    Modifier.width(78.dp),
                ) { nitroHold = it }
                HoldButton("▶", "우", Hd.Cyan, Modifier.weight(1f)) { steerHold = if (it) 1.0 else 0.0 }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "화면을 좌우로 드래그해도 조향됩니다 · 자동 가속",
                color = Hd.Muted.copy(alpha = 0.8f),
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (abs(steerHold) > 0 || abs(dragSteer) > 0.05) {
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(120.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Hd.Stroke)
                ) {
                    val s = (steerHold + dragSteer).coerceIn(-1.0, 1.0)
                    Box(
                        Modifier
                            .fillMaxWidth(0.5f)
                            .fillMaxHeight()
                            .padding(start = if (s < 0) 0.dp else (60 + s * 60).dp)
                            .background(Hd.Cyan)
                    )
                }
            }
        }

        // ---------------- 일시정지
        if (paused && !finished) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xCC050A12)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("일시정지", color = Hd.Text, fontSize = 28.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${course.fromName} → ${course.toName} · ${course.label}",
                        color = Hd.Muted,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(20.dp))
                    PrimaryButton2("계속 달리기", { paused = false }, Hd.Green)
                    Spacer(Modifier.height(10.dp))
                    GhostButton2("레이스 준비로 돌아가기", onExit)
                }
            }
        }

        // ---------------- 완주 연출
        if (finished) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xB3050A12)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("결승선 통과", color = Hd.Text, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(8.dp))
                    Text(formatTime(sim.totalTime), color = Hd.Amber, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(6.dp))
                    Text("결과 정리 중…", color = Hd.Muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun MiniRadar(sim: RaceSim, tick: Int, modifier: Modifier = Modifier) {
    val range = 280.0
    Canvas(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xB3050A12))
            .border(1.dp, Hd.Stroke, RoundedCornerShape(12.dp))
    ) {
        tick // 매 틱마다 다시 그린다
        val lanes = sim.track.lanes
        val laneW = size.width / lanes
        for (l in 1 until lanes) {
            drawLine(
                Hd.Stroke.copy(alpha = 0.8f),
                Offset(laneW * l, 0f),
                Offset(laneW * l, size.height),
                1f,
            )
        }
        // 거리 기준선
        for (q in 1..2) {
            val y = size.height * (1f - q / 3f)
            drawLine(Hd.Stroke.copy(alpha = 0.45f), Offset(0f, y), Offset(size.width, y), 1f)
        }
        for (t in sim.traffic) {
            val d = t.s - sim.s
            if (d < -4.0 || d > range) continue
            val y = size.height * (1f - (d / range)).toFloat()
            val x = laneW * (t.laneF.toFloat() + 0.5f)
            val c = when (t.kind) {
                com.highwaydash.app.game.TrafficKind.TRUCK,
                com.highwaydash.app.game.TrafficKind.BUS -> Hd.Amber
                com.highwaydash.app.game.TrafficKind.VAN -> Hd.Violet
                else -> Hd.Text
            }
            drawCircle(c.copy(alpha = 0.85f), 2.6.dp.toPx(), Offset(x, y))
        }
        // 플레이어
        val px = laneW * ((sim.lateral / sim.track.laneWidthM).toFloat() + lanes / 2f)
        drawCircle(Hd.Cyan, 3.4.dp.toPx(), Offset(px.coerceIn(3f, size.width - 3f), size.height - 8f))
        drawRect(Hd.Cyan.copy(alpha = 0.35f), Offset(0f, size.height - 2f), Size(size.width, 2f))
    }
}

@Composable
private fun ProgressBar(progress: Double, remaining: Double, course: Track) {
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0x99000000))
                .border(1.dp, Hd.Stroke.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.toFloat().coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Hd.Cyan, Hd.Green)))
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(course.fromName, color = Hd.Muted, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "남은 ${"%.1f".format(remaining / 1000.0)}km / 총 ${"%.1f".format(course.length / 1000.0)}km",
                color = Hd.Text,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(course.toName, color = Hd.Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun HudBar(label: String, value: Float, color: Color, valueText: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Hd.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(valueText, color = Hd.Text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0x99000000))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(value.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(color)
            )
        }
    }
}

@Composable
private fun HoldButton(
    label: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier,
    onHold: (Boolean) -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.5.dp, color.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onHold(true)
                        tryAwaitRelease()
                        onHold(false)
                    }
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = color, fontSize = if (label.length > 1) 17.sp else 26.sp, fontWeight = FontWeight.Black)
            Text(sub, color = color.copy(alpha = 0.75f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PrimaryButton2(text: String, onClick: () -> Unit, color: Color) {
    Box(
        modifier = Modifier
            .width(220.dp)
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(color)
            .pointerInput(Unit) { detectTapGestures { onClick() } },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color(0xFF04131A), fontSize = 16.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun GhostButton2(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(220.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Hd.Surface2)
            .border(1.dp, Hd.Stroke, RoundedCornerShape(14.dp))
            .pointerInput(Unit) { detectTapGestures { onClick() } },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Hd.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
