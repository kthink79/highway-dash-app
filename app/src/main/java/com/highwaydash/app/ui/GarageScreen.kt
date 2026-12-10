package com.highwaydash.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.highwaydash.app.core.NumFmt
import com.highwaydash.app.game.CarPalette
import com.highwaydash.app.game.CarSpec
import com.highwaydash.app.game.Decal
import com.highwaydash.app.game.Garage
import com.highwaydash.app.game.GarageState
import com.highwaydash.app.game.ItemShop
import com.highwaydash.app.game.PaintSpec
import com.highwaydash.app.game.PlateRules
import com.highwaydash.app.game.Spoiler
import com.highwaydash.app.game.TireType
import com.highwaydash.app.game.TunePart
import com.highwaydash.app.game.Tuning
import com.highwaydash.app.game.TuningMath
import com.highwaydash.app.game.WheelStyle
import com.highwaydash.app.gl.GarageGlView
import com.highwaydash.app.ui.theme.Hd
import kotlin.math.roundToInt

/** v0.9.1: 차고 안의 세 구역 — 길게 한 화면에 쌓지 않고 골라서 본다. */
internal enum class GarageTab(val label: String) {
    TUNE("튜닝"),
    GEAR("장비"),
    STYLE("외관"),
}

/**
 * v0.9.1 차고 탭.
 *
 * 예전 준비 화면 아래에 11종 차량 카드가 2열로 6줄, 날씨 카드, 교통 카드, 튜닝, 타이어, 아이템,
 * 외관이 한 줄로 이어져 스크롤이 매우 길었다. 이제 차량은 위 가로 목록에서 고르고,
 * 튜닝·장비·외관은 세 구역 버튼으로 나눠 한 화면씩 본다. 기능·가격·동작은 그대로다.
 */
@Composable
internal fun GarageScreen(
    garage: GarageState,
    selectedCar: CarSpec,
    onSelectCar: (CarSpec) -> Unit,
    onChange: (GarageState) -> Unit,
) {
    val paint = garage.paintFor(selectedCar.id)
    val tuning = garage.tuningFor(selectedCar.id)
    var tab by remember { mutableStateOf(GarageTab.TUNE) }
    var plateText by remember(selectedCar.id, paint.plate) { mutableStateOf(paint.plate) }
    val tunedCar = TuningMath.apply(selectedCar, tuning)

    Column(Modifier.fillMaxSize()) {
        // ---- 제목 + 코인
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("내 차고", color = Hd.Text, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text("성능 튜닝 · 장비 · 외관", color = Hd.Muted, fontSize = 11.sp)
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

        // ---- 차량 고르기 (가로)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
        ) {
            items(Garage.cars) { c ->
                val on = c.id == selectedCar.id
                Column(
                    Modifier
                        .width(102.dp)
                        .heightIn(min = 104.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (on) Hd.Surface2 else Hd.Surface)
                        .border(if (on) 2.dp else 1.dp, if (on) Hd.Cyan else Hd.Stroke, RoundedCornerShape(16.dp))
                        .clickable { onSelectCar(c) }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // v0.9.2: 탑뷰 2D → 3/4 입체 썸네일(도색·스포일러·데칼 반영)
                    CarArtwork3D(
                        car = c,
                        paint = garage.paintFor(c.id),
                        modifier = Modifier.width(90.dp).height(50.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        c.name,
                        color = if (on) Hd.Cyan else Hd.Text,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "튜닝 ${(garage.tuningFor(c.id).rating * 100).roundToInt()}%",
                        color = Hd.Muted,
                        fontSize = 9.sp,
                    )
                }
            }
        }

        // ---- v0.9.3: 쇼룸 턴테이블 — 고른 차를 3/4 각도로 천천히 돌려 보여 준다.
        //      스크롤 영역 **밖**에 둔다: GL 표면(SurfaceView)은 부모의 클립을 따르지 않아
        //      스크롤로 영역을 벗어나면 다른 카드 위에 떠 보이기 때문이다. 색·외관을 바꿀 때
        //      바로 위에서 차가 같이 바뀌는 장점도 있다.
        GarageShowroom(car = selectedCar, paint = paint, tuning = tuning)

        // ---- 구역 탭
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            for (t in GarageTab.entries) {
                ChipButton(
                    text = t.label,
                    selected = t == tab,
                    onClick = { tab = t },
                    modifier = Modifier.weight(1f),
                    height = 44.dp,
                )
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ---- 현재 차량 요약(색·번호판·튜닝 게이지) — 세 구역 모두 위에 보인다
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Hd.Surface)
                    .border(1.dp, paint.bodyColor, RoundedCornerShape(20.dp))
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(paint.bodyColor)
                            .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(selectedCar.name, color = Hd.Text, fontSize = 17.sp, fontWeight = FontWeight.Black)
                        Text(
                            "최고 ${tunedCar.topSpeedKmh}km/h · 가속 " + NumFmt.fixed(tunedCar.accel, 1) +
                                " · 조향 " + NumFmt.fixed(tunedCar.handling, 2) +
                                " · 내구 " + NumFmt.fixed(tunedCar.durability, 2),
                            color = Hd.Muted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(paint.plate, color = Hd.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(CarPalette.bodyName(paint.bodyIndex), color = Hd.Cyan, fontSize = 9.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Hd.Bg)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(tuning.rating.toFloat().coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(Brush.horizontalGradient(listOf(Hd.Cyan, Hd.Violet)))
                    )
                }
                if (paint.hasGlow) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "네온 언더글로우 · ${CarPalette.glowName(paint.glowIndex)}",
                        color = paint.glowColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            when (tab) {
                GarageTab.TUNE -> TuneSection(garage, selectedCar, tuning, onChange)
                GarageTab.GEAR -> GearSection(garage, selectedCar, onChange)
                GarageTab.STYLE -> StyleSection(
                    garage = garage,
                    car = selectedCar,
                    plateText = plateText,
                    onPlateChange = { plateText = it.take(PlateRules.MAX_LEN) },
                    onApplyPlate = {
                        onChange(
                            garage.withPaint(
                                selectedCar.id,
                                garage.paintFor(selectedCar.id).copy(plate = PlateRules.sanitize(plateText)),
                            )
                        )
                    },
                    onChange = onChange,
                )
            }

            Text(
                "바꾸면 바로 저장되어 다음 주행의 3D 차량과 룸미러에 반영됩니다.",
                color = Hd.Muted,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp),
            )
        }
    }
}

/**
 * v0.9.3: 차고 쇼룸 — 고른 차를 **실제 주행 3D 메시 그대로** 3/4 각도에서 천천히 돌린다.
 *
 * 사용자 피드백(2026-12-07): "차고에서 차량 모습이 측면이 아니라 대각, 측면이 같이 보이면
 * 더 좋을 거 같은데 아니면 느리게 회전을 하는 것도 좋겠어".
 * 주행 화면과 같은 GL 메시·셰이더를 쓰므로 도색·데칼·스포일러·튜닝 외형이 그대로 보이고,
 * 26초에 한 바퀴 천천히 돈다.
 * GL 을 쓸 수 없는 기기에서는 같은 자리에 2D 입체 그림([CarArtwork3D])을 보여 준다.
 */
@Composable
private fun GarageShowroom(car: CarSpec, paint: PaintSpec, tuning: Tuning) {
    var glFailed by remember { mutableStateOf(false) }
    var appliedCarId by remember { mutableStateOf<String?>(null) }
    var appliedPaint by remember { mutableStateOf<PaintSpec?>(null) }
    var appliedTuning by remember { mutableStateOf<Tuning?>(null) }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Hd.Surface)
            .border(1.dp, paint.bodyColor.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(8.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .fillMaxWidth()
                    // 카드 비를 고정해 기기 폭이 달라도 차가 같은 비율로 보인다(세로 크롭 방지).
                    .aspectRatio(1.9f)
                    .background(Color(0xFF070B12)),
                contentAlignment = Alignment.Center,
            ) {
                if (glFailed) {
                    CarArtwork3D(
                        car = car,
                        paint = paint,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1.9f).padding(horizontal = 10.dp),
                    )
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val view = runCatching { GarageGlView(ctx) }.getOrNull()
                            if (view == null) {
                                val holder = android.view.View(ctx)
                                holder.post { glFailed = true }
                                holder
                            } else {
                                view.onFailure = { glFailed = true }
                                runCatching { view.setCar(car, paint, tuning) }
                                    .onFailure { glFailed = true }
                                appliedCarId = car.id
                                appliedPaint = paint
                                appliedTuning = tuning
                                view
                            }
                        },
                        update = { v ->
                            if (v is GarageGlView &&
                                (appliedCarId != car.id || appliedPaint != paint || appliedTuning != tuning)
                            ) {
                                v.setCar(car, paint, tuning)
                                appliedCarId = car.id
                                appliedPaint = paint
                                appliedTuning = tuning
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("360° 쇼룸", color = Hd.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(8.dp))
                Text(
                    "앞면·옆면이 함께 보이는 3/4 각도로 천천히 회전",
                    color = Hd.Muted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TuneSection(
    garage: GarageState,
    selectedCar: CarSpec,
    tuning: com.highwaydash.app.game.Tuning,
    onChange: (GarageState) -> Unit,
) {
    SectionLabel("성능 튜닝", Hd.Cyan)
    for (part in TunePart.entries) {
        val level = tuning.level(part)
        val price = tuning.upgradePrice(part)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Hd.Surface)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(part.label, color = Hd.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(part.effect, color = Hd.Muted, fontSize = 10.sp, maxLines = 1)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 1..part.maxLevel) {
                        Box(
                            Modifier
                                .width(28.dp)
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (i <= level) Hd.Cyan else Hd.Bg)
                        )
                    }
                }
            }
            Text("Lv.$level", color = Hd.Text, fontSize = 13.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(8.dp))
            if (price != null) {
                val affordable = garage.coins >= price
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (affordable) Hd.Amber else Hd.Surface2)
                        .clickable {
                            if (affordable) garage.buyUpgrade(selectedCar.id, part)?.let { onChange(it) }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        "$price CR",
                        color = if (affordable) Color(0xFF1A1206) else Hd.Muted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            } else {
                InfoChip("MAX", Hd.Green)
            }
        }
    }
}

@Composable
private fun GearSection(
    garage: GarageState,
    selectedCar: CarSpec,
    onChange: (GarageState) -> Unit,
) {
    SectionLabel("타이어", Hd.Cyan)
    val equippedTire = garage.tireFor(selectedCar.id)
    for (t in TireType.entries) {
        val owned = garage.hasTire(t)
        val on = equippedTire == t
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (on) Hd.Surface2 else Hd.Surface)
                .border(if (on) 1.5.dp else 1.dp, if (on) Hd.Cyan else Hd.Stroke, RoundedCornerShape(16.dp))
                .clickable {
                    if (!on) garage.buyTire(selectedCar.id, t)?.let { onChange(it) }
                }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        t.label,
                        color = if (on) Hd.Text else Hd.Muted,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (on) {
                        Spacer(Modifier.width(6.dp))
                        InfoChip("장착", Hd.Cyan)
                    }
                }
                Text(t.desc, color = Hd.Muted, fontSize = 10.sp)
            }
            Spacer(Modifier.width(8.dp))
            when {
                !owned -> {
                    val affordable = garage.coins >= t.price
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (affordable) Hd.Amber else Hd.Surface2)
                            .clickable {
                                if (affordable) garage.buyTire(selectedCar.id, t)?.let { onChange(it) }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            "${t.price} CR",
                            color = if (affordable) Color(0xFF1A1206) else Hd.Muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
                on -> InfoChip("장착 중", Hd.Green)
                else -> InfoChip("장착", Hd.Muted)
            }
        }
    }

    Spacer(Modifier.height(4.dp))
    SectionLabel("정비소 · 주행 보조 아이템", Hd.Cyan)
    Text(
        "코인으로 1개씩 삽니다 · 주행 화면 아래 퀵 슬롯을 누르면 바로 발동",
        color = Hd.Muted,
        fontSize = 10.sp,
    )
    for (type in ItemShop.items) {
        val have = garage.countOf(type)
        val price = ItemShop.price(type)
        val affordable = garage.coins >= price
        val tint = Color(type.color)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Hd.Surface)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tint.copy(alpha = 0.18f))
                    .border(1.dp, tint.copy(alpha = 0.8f), RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(type.icon, fontSize = 16.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${type.label}  ×$have",
                    color = Hd.Text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(ItemShop.effectText(type), color = Hd.Muted, fontSize = 10.sp)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (affordable) Hd.Amber else Hd.Surface2)
                    .clickable { if (affordable) garage.buyItem(type)?.let { onChange(it) } }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(
                    "+1  $price CR",
                    color = if (affordable) Color(0xFF1A1206) else Hd.Muted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

@Composable
private fun StyleSection(
    garage: GarageState,
    car: CarSpec,
    plateText: String,
    onPlateChange: (String) -> Unit,
    onApplyPlate: () -> Unit,
    onChange: (GarageState) -> Unit,
) {
    val paint = garage.paintFor(car.id)

    SectionLabel("바디 컬러", Hd.Cyan)
    CarPalette.bodies.chunked(4).forEachIndexed { rowIdx, row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            row.forEachIndexed { colIdx, c ->
                val index = rowIdx * 4 + colIdx
                BodySwatch(
                    name = c.first,
                    color = c.second,
                    selected = paint.bodyIndex == index,
                    modifier = Modifier.weight(1f),
                ) {
                    onChange(garage.withPaint(car.id, paint.copy(bodyIndex = index)))
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

    SectionLabel("레이싱 데칼", Hd.Muted)
    // v0.9.4: 데칼 7종 — 한 줄에 3개씩 두 줄로 접는다(가로 잘림 방지)
    Decal.entries.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            for (d in row) {
                ChoiceChip(d.label, paint.decal == d) {
                    onChange(garage.withPaint(car.id, paint.copy(decal = d)))
                }
            }
        }
    }
    SectionLabel("리어 스포일러·에어로", Hd.Muted)
    Spoiler.entries.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            for (s in row) {
                ChoiceChip(s.label, paint.spoiler == s) {
                    onChange(garage.withPaint(car.id, paint.copy(spoiler = s)))
                }
            }
        }
    }
    SectionLabel("휠 스타일", Hd.Muted)
    WheelStyle.entries.chunked(4).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            for (w in row) {
                ChoiceChip(w.label, paint.wheels == w) {
                    onChange(garage.withPaint(car.id, paint.copy(wheels = w)))
                }
            }
        }
    }

    SectionLabel("네온 언더글로우·라이트 톤", Hd.Muted)
    CarPalette.glows.withIndex().chunked(5).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for ((i, g) in row) {
                val on = paint.glowIndex == i
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (i == 0) Hd.Surface2 else g.second)
                        .border(if (on) 3.dp else 1.dp, if (on) Hd.Text else Hd.Stroke, CircleShape)
                        .clickable { onChange(garage.withPaint(car.id, paint.copy(glowIndex = i))) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (i == 0) Text("✕", color = Hd.Muted, fontSize = 12.sp)
                }
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = plateText,
            onValueChange = onPlateChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            label = { Text("커스텀 번호판", color = Hd.Muted, fontSize = 11.sp) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Hd.Cyan,
                unfocusedBorderColor = Hd.Stroke,
                focusedTextColor = Hd.Text,
                unfocusedTextColor = Hd.Text,
                cursorColor = Hd.Cyan,
            ),
            shape = RoundedCornerShape(12.dp),
        )
        Spacer(Modifier.width(8.dp))
        GhostButton(text = "적용", onClick = onApplyPlate)
    }
}

@Composable
private fun BodySwatch(name: String, color: Color, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Hd.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) color else Hd.Stroke, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(color)
                .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(8.dp))
        )
        Spacer(Modifier.height(4.dp))
        Text(name, color = if (selected) Hd.Text else Hd.Muted, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Hd.Cyan.copy(alpha = 0.2f) else Hd.Surface)
            .border(1.dp, if (selected) Hd.Cyan else Hd.Stroke, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) Hd.Cyan else Hd.Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
